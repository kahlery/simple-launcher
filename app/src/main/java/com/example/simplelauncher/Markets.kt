package com.example.simplelauncher

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** Periods in the performance table (months). */
val PERF_PERIODS = listOf(1, 3, 6, 12, 24, 36)

/**
 * One row: [values] is the percentage change for each period (null if no data), [price] the current price.
 * In [inflation] rows the value is the cumulative price increase over that period (12 months = annual inflation);
 * instead of a price, the month the data belongs to ([asOf]) is shown.
 */
@Immutable
data class PerfRow(
    val label: String,
    val values: List<Double?>,
    val inflation: Boolean,
    val price: Double? = null,
    val asOf: YearMonth? = null,
)

@Immutable
data class MarketData(val rows: List<PerfRow>, val fetchedAt: Long)

/** Where a row's data comes from. */
sealed interface Source {
    /** Yahoo Finance daily closes. */
    data class Yahoo(val symbol: String) : Source

    /** Ratio of two Yahoo series (e.g. gold USD / EURUSD = gold EUR). */
    data class Ratio(val numerator: String, val denominator: String) : Source

    /** Eurostat HICP (monthly index). */
    data class Eurostat(val geo: String) : Source

    /** FRED series (monthly index, CSV). */
    data class Fred(val series: String) : Source
}

/** Definition of a table row: display name and data source. */
@Immutable
data class MarketItem(val label: String, val source: Source)

/** A result from Yahoo search (the "Add" list). */
@Immutable
data class SymbolResult(val symbol: String, val name: String, val exchange: String, val type: String)

private typealias Item = MarketItem

/** The list on first launch; the user adds and removes from the menu. Removed ones are offered again in the "Add" list. */
private val DEFAULT_ITEMS = listOf(
    Item("CNDX", Source.Yahoo("CNDX.L")),
    Item("USIRYY", Source.Fred("CPIAUCNS")),
    Item("DEIRYY", Source.Eurostat("DE")),
    Item("TRIRYY", Source.Eurostat("TR")),
    Item("XAUEUR", Source.Ratio("GC=F", "EURUSD=X")),
    Item("USDTRY", Source.Yahoo("USDTRY=X")),
    Item("EURTRY", Source.Yahoo("EURTRY=X")),
)

/** Date-ordered price/index series; [latest] is the most recent value. */
private class Series(val points: List<Pair<LocalDate, Double>>, val latest: Double, val latestDate: LocalDate) {
    /** The last value on or before [date]. */
    fun at(date: LocalDate): Double? = points.lastOrNull { !it.first.isAfter(date) }?.second
}

/**
 * Fetches market and inflation data and computes 1–36 month performance. Key-free
 * sources: Yahoo Finance (prices), Eurostat (DE/TR HICP), FRED (US CPI).
 */
class MarketRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("markets", Context.MODE_PRIVATE)

    /** Rows shown in the table, in this order. */
    fun items(): List<MarketItem> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return DEFAULT_ITEMS
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val a = o.getString("a")
                val source = when (o.getString("type")) {
                    "yahoo" -> Source.Yahoo(a)
                    "ratio" -> Source.Ratio(a, o.getString("b"))
                    "eurostat" -> Source.Eurostat(a)
                    "fred" -> Source.Fred(a)
                    else -> null
                }
                source?.let { MarketItem(o.getString("label"), it) }
            }.filterNotNull()
        }.getOrDefault(DEFAULT_ITEMS)
    }

    fun saveItems(items: List<MarketItem>) {
        val arr = JSONArray(
            items.map { item ->
                val o = JSONObject().put("label", item.label)
                when (val s = item.source) {
                    is Source.Yahoo -> o.put("type", "yahoo").put("a", s.symbol)
                    is Source.Ratio -> o.put("type", "ratio").put("a", s.numerator).put("b", s.denominator)
                    is Source.Eurostat -> o.put("type", "eurostat").put("a", s.geo)
                    is Source.Fred -> o.put("type", "fred").put("a", s.series)
                }
            },
        )
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply()
        LauncherBackupAgent.changed(context)
    }

    /** Built-in rows removed from the list (inflation, gold, FX rates…); they can be re-added under "Add". */
    fun removedDefaults(): List<MarketItem> {
        val shown = items().map { it.label }.toSet()
        return DEFAULT_ITEMS.filterNot { it.label in shown }
    }

    /** Turns a Yahoo symbol into a row; the name is the symbol without its exchange suffix (EIMI.L → EIMI), or the full symbol on a clash. */
    fun yahooItem(symbol: String): MarketItem {
        val short = symbol.substringBefore('.').substringBefore('=').ifEmpty { symbol }
        val taken = items().map { it.label }.toSet()
        return MarketItem(if (short in taken) symbol else short, Source.Yahoo(symbol))
    }

    /** Symbol/name search on Yahoo (stocks, ETFs, funds, currencies, commodities, indices, crypto). */
    suspend fun search(query: String): List<SymbolResult> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val url = "https://query1.finance.yahoo.com/v1/finance/search?quotesCount=12&newsCount=0&q=" +
            java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val quotes = JSONObject(get(url, userAgent = "Mozilla/5.0")).optJSONArray("quotes") ?: return@withContext emptyList()
        List(quotes.length()) { quotes.getJSONObject(it) }
            .filter { it.has("symbol") && it.optString("quoteType") != "OPTION" }
            .map {
                SymbolResult(
                    symbol = it.getString("symbol"),
                    name = it.optString("shortname").ifEmpty { it.optString("longname") }.trim(),
                    exchange = it.optString("exchDisp"),
                    type = it.optString("typeDisp").ifEmpty { it.optString("quoteType") },
                )
            }
    }

    /**
     * Arranges cached data by the row list: removed rows are dropped, newly added ones
     * (with no data yet) show as empty rows.
     */
    fun arrange(data: MarketData?): MarketData {
        val rows = data?.rows?.associateBy { it.label }.orEmpty()
        return MarketData(
            items().map { rows[it.label] ?: PerfRow(it.label, PERF_PERIODS.map { null }, it.source.isInflation) },
            data?.fetchedAt ?: 0,
        )
    }

    /** Fetches a single row and merges it into the cached data (so a newly added row doesn't refetch the whole table). */
    suspend fun fetchOne(item: MarketItem): MarketData = withContext(Dispatchers.IO) {
        val symbols = when (val s = item.source) {
            is Source.Yahoo -> listOf(s.symbol)
            is Source.Ratio -> listOf(s.numerator, s.denominator)
            else -> emptyList()
        }
        val yahoo = symbols.associateWith { runCatching { yahooSeries(it) }.getOrNull() }
        val row = compute(item, yahoo) ?: error("could not fetch ${item.label} data")
        val current = cached() ?: MarketData(emptyList(), System.currentTimeMillis())
        val merged = current.copy(rows = current.rows.filterNot { it.label == row.label } + row)
        prefs.edit().putString(KEY_DATA, toJson(merged).toString()).apply()
        arrange(merged)
    }

    fun cached(): MarketData? {
        val raw = prefs.getString(KEY_DATA, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            val rows = json.getJSONArray("rows")
            MarketData(
                List(rows.length()) { i ->
                    val r = rows.getJSONObject(i)
                    val vals = r.getJSONArray("values")
                    PerfRow(
                        r.getString("label"),
                        List(vals.length()) { j -> if (vals.isNull(j)) null else vals.getDouble(j) },
                        r.getBoolean("inflation"),
                        r.optDouble("price").takeIf { !it.isNaN() },
                        r.optString("asOf").takeIf { it.isNotEmpty() }?.let { runCatching { YearMonth.parse(it) }.getOrNull() },
                    )
                },
                json.getLong("fetchedAt"),
            )
        }.getOrNull()
    }

    /**
     * Fetches all rows in parallel. If a source fails, that row keeps its cached value;
     * if none arrive, throws an error.
     */
    suspend fun fetch(): MarketData = withContext(Dispatchers.IO) {
        val items = items()
        if (items.isEmpty()) return@withContext MarketData(emptyList(), System.currentTimeMillis())
        val old = cached()?.rows?.associateBy { it.label }.orEmpty()
        val yahoo = HashMap<String, Series?>()
        val symbols = items.flatMap {
            when (val s = it.source) {
                is Source.Yahoo -> listOf(s.symbol)
                is Source.Ratio -> listOf(s.numerator, s.denominator)
                else -> emptyList()
            }
        }.distinct()
        val fresh = coroutineScope {
            val loaded = symbols.map { sym -> async { sym to runCatching { yahooSeries(sym) }.getOrNull() } }.awaitAll()
            yahoo.putAll(loaded)
            items.map { item -> async { item to runCatching { compute(item, yahoo) }.getOrNull() } }.awaitAll()
        }
        if (fresh.all { it.second == null }) error("could not fetch market data")
        val rows = fresh.map { (item, row) ->
            row ?: old[item.label] ?: PerfRow(item.label, PERF_PERIODS.map { null }, item.source.isInflation)
        }
        val data = MarketData(rows, System.currentTimeMillis())
        prefs.edit().putString(KEY_DATA, toJson(data).toString()).apply()
        data
    }

    private fun compute(item: Item, yahoo: Map<String, Series?>): PerfRow? {
        val source = item.source
        var price: Double? = null
        var asOf: YearMonth? = null
        val values: List<Double?> = when (source) {
            is Source.Yahoo -> {
                val s = yahoo[source.symbol] ?: return null
                price = s.latest
                PERF_PERIODS.map { m -> s.at(s.latestDate.minusMonths(m.toLong()))?.let { pct(s.latest, it) } }
            }
            is Source.Ratio -> {
                val num = yahoo[source.numerator] ?: return null
                val den = yahoo[source.denominator] ?: return null
                val now = num.latest / den.latest
                price = now
                val today = maxOf(num.latestDate, den.latestDate)
                PERF_PERIODS.map { m ->
                    val d = today.minusMonths(m.toLong())
                    val n = num.at(d)
                    val e = den.at(d)
                    if (n != null && e != null) pct(now, n / e) else null
                }
            }
            is Source.Eurostat -> eurostat(source.geo).also { asOf = it.keys.maxOrNull() }.let(::monthly)
            is Source.Fred -> fred(source.series).also { asOf = it.keys.maxOrNull() }.let(::monthly)
        }
        if (values.all { it == null }) return null
        return PerfRow(item.label, values, source.isInflation, price, asOf)
    }

    /** Compares the latest month of a monthly index with N months earlier (if a month is missing, the closest earlier one). */
    private fun monthly(index: Map<YearMonth, Double>): List<Double?> {
        if (index.isEmpty()) return PERF_PERIODS.map { null }
        val last = index.keys.max()
        val now = index.getValue(last)
        return PERF_PERIODS.map { m ->
            val target = last.minusMonths(m.toLong())
            index.entries.filter { it.key <= target }.maxByOrNull { it.key }
                ?.takeIf { it.key >= target.minusMonths(2) }
                ?.let { pct(now, it.value) }
        }
    }

    private fun yahooSeries(symbol: String): Series {
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/" +
            java.net.URLEncoder.encode(symbol, "UTF-8") + "?range=5y&interval=1d"
        // Yahoo returns "Too Many Requests" to Android's default user agent; we need to look like a browser.
        val result = JSONObject(get(url, userAgent = "Mozilla/5.0")).getJSONObject("chart").getJSONArray("result").getJSONObject(0)
        val stamps = result.getJSONArray("timestamp")
        val closes = result.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).getJSONArray("close")
        val points = ArrayList<Pair<LocalDate, Double>>(stamps.length())
        for (i in 0 until stamps.length()) {
            if (closes.isNull(i)) continue
            val date = Instant.ofEpochSecond(stamps.getLong(i)).atOffset(ZoneOffset.UTC).toLocalDate()
            points += date to closes.getDouble(i)
        }
        val meta = result.getJSONObject("meta")
        val latest = meta.optDouble("regularMarketPrice").takeIf { !it.isNaN() } ?: points.last().second
        val latestDate = meta.optLong("regularMarketTime").takeIf { it > 0 }
            ?.let { Instant.ofEpochSecond(it).atOffset(ZoneOffset.UTC).toLocalDate() }
            ?: points.last().first
        return Series(points, latest, latestDate)
    }

    private fun eurostat(geo: String): Map<YearMonth, Double> {
        val since = YearMonth.now().minusMonths(42)
        val url = "https://ec.europa.eu/eurostat/api/dissemination/statistics/1.0/data/prc_hicp_minr" +
            "?format=JSON&geo=$geo&coicop18=TOTAL&unit=I15&sinceTimePeriod=$since"
        val json = JSONObject(get(url))
        val times = json.getJSONObject("dimension").getJSONObject("time").getJSONObject("category").getJSONObject("index")
        val byPos = HashMap<Int, YearMonth>()
        for (key in times.keys()) byPos[times.getInt(key)] = YearMonth.parse(key)
        val values = json.getJSONObject("value")
        val result = HashMap<YearMonth, Double>()
        for (key in values.keys()) {
            val month = byPos[key.toInt()] ?: continue
            result[month] = values.getDouble(key)
        }
        return result
    }

    private fun fred(series: String): Map<YearMonth, Double> {
        val since = YearMonth.now().minusMonths(42).atDay(1)
        val csv = get("https://fred.stlouisfed.org/graph/fredgraph.csv?id=$series&cosd=$since")
        val result = HashMap<YearMonth, Double>()
        for (line in csv.lineSequence().drop(1)) {
            val parts = line.split(",")
            if (parts.size < 2) continue
            // Unpublished months come back empty (e.g. October 2025); they are skipped.
            val value = parts[1].trim().toDoubleOrNull() ?: continue
            result[YearMonth.from(LocalDate.parse(parts[0].trim()))] = value
        }
        return result
    }

    /** FRED (Akamai), on the other hand, blocks the "Mozilla/5.0" user agent; the default one works there. */
    private fun get(url: String, userAgent: String? = null): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            userAgent?.let { conn.setRequestProperty("User-Agent", it) }
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code $url")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun toJson(data: MarketData) = JSONObject()
        .put("fetchedAt", data.fetchedAt)
        .put(
            "rows",
            JSONArray(
                data.rows.map { r ->
                    JSONObject()
                        .put("label", r.label)
                        .put("inflation", r.inflation)
                        .put("values", JSONArray(r.values.map { it ?: JSONObject.NULL }))
                        .put("price", r.price ?: JSONObject.NULL)
                        .put("asOf", r.asOf?.toString() ?: JSONObject.NULL)
                },
            ),
        )

    private companion object {
        const val KEY_DATA = "data"
        const val KEY_ITEMS = "items"
    }
}

private val Source.isInflation: Boolean get() = this is Source.Eurostat || this is Source.Fred

private fun pct(now: Double, then: Double): Double? = if (then == 0.0) null else (now / then - 1) * 100
