package com.example.simplelauncher

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.key
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val bannerText = TextStyle(
    fontFamily = LauncherFont,
    color = Color.White,
    fontSize = 13.sp,
    shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 4f),
)

/** Thin, row-wide weather strip at the very top of the home screen: just a monochrome icon and text. */
@Composable
fun WeatherBanner(
    weather: Weather?,
    status: WeatherStatus,
    units: WeatherUnits,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tap by rememberUpdatedState(onClick)
    val longPress by rememberUpdatedState(onLongPress)
    Row(
        modifier = modifier.pointerInput(Unit) { detectTapGestures(onTap = { tap() }, onLongPress = { longPress() }) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (weather != null) {
            WeatherGlyph(
                code = weather.code,
                isDay = weather.isDay,
                color = Color.White,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            WrappingParts(
                parts = listOf(
                    "${units.temp(weather.temp)}°",
                    "↑${units.temp(weather.high)}° ↓${units.temp(weather.low)}°",
                    "UV ${weather.uv}",
                    "${units.wind(weather.wind)} ${units.windUnit}",
                ),
                modifier = Modifier.weight(1f),
            )
            weather.place?.let {
                BasicText(
                    text = it,
                    modifier = Modifier.padding(start = 8.dp),
                    maxLines = 1,
                    style = bannerText,
                )
            }
        } else {
            BasicText(
                text = when (status) {
                    WeatherStatus.NeedsPermission -> "Tap to allow location for weather"
                    WeatherStatus.Failed -> "Couldn't load weather · tap to retry"
                    else -> "Loading weather…"
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = bannerText,
            )
        }
    }
}

private const val SEPARATOR = " · "

/**
 * Joins the parts with " · "; if they don't fit, wraps only at separators and no separator dot is left
 * at the end of a line (the separator at a break is replaced with a line break after the first draw).
 */
@Composable
private fun WrappingParts(parts: List<String>, modifier: Modifier = Modifier) {
    // Spaces inside parts are non-breaking, so a part like "8 km/h" is never split in two.
    val safeParts = parts.map { it.replace(' ', '\u00A0') }
    var breaks by remember(safeParts) { mutableStateOf(emptySet<Int>()) }

    val separatorStarts = IntArray(safeParts.size)
    val text = buildString {
        safeParts.forEachIndexed { i, part ->
            if (i > 0) {
                separatorStarts[i] = length
                append(if (i in breaks) "\n" else SEPARATOR)
            }
            append(part)
        }
    }

    BasicText(
        text = text,
        modifier = modifier,
        style = bannerText,
        onTextLayout = { layout ->
            val found = breaks.toMutableSet()
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                for (i in 1 until safeParts.size) {
                    if (i in breaks) continue
                    val start = separatorStarts[i]
                    if (end > start && end <= start + SEPARATOR.length) found += i
                }
            }
            if (found != breaks) breaks = found
        },
    )
}

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")

/**
 * Below the weather strip: the next prayer time and the time remaining until it, or ([allTimes]) all five of the
 * day's times in one row with the next one highlighted. Long press calls [onLongPress] (settings).
 */
@Composable
fun PrayerCountdown(
    schedule: PrayerSchedule?,
    needsPermission: Boolean,
    allTimes: Boolean,
    onStale: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val longPress by rememberUpdatedState(onLongPress)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            // Seconds aren't shown; updating at the start of each minute is enough (times fall on whole minutes).
            delay(60_000 - System.currentTimeMillis() % 60_000)
            now = System.currentTimeMillis()
        }
    }
    val next = schedule?.next(now)

    // We've run out of times (the day rolled over or it hasn't refreshed in a long time): request a refresh.
    LaunchedEffect(schedule, next == null) {
        if (schedule != null && next == null) onStale()
    }

    Row(
        modifier = modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { longPress() }) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (next != null && allTimes) {
            // The day of the next prayer: today until Isha, then tomorrow's five.
            val zone = ZoneId.systemDefault()
            val day = Instant.ofEpochMilli(next.at).atZone(zone).toLocalDate()
            val dayTimes = schedule?.times.orEmpty().filter { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == day }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (t in dayTimes) {
                    val color = when {
                        t == next -> Color.White
                        t.at <= now -> Color.White.copy(alpha = 0.4f)
                        else -> Color.White.copy(alpha = 0.7f)
                    }
                    BasicText(
                        text = "${t.name.first()} " + Instant.ofEpochMilli(t.at).atZone(zone).format(clockFormat),
                        maxLines = 1,
                        style = bannerText.copy(color = color),
                    )
                }
            }
        } else if (next != null) {
            val time = Instant.ofEpochMilli(next.at).atZone(ZoneId.systemDefault()).format(clockFormat)
            BasicText(
                text = "${next.name} $time",
                modifier = Modifier.weight(1f),
                maxLines = 1,
                style = bannerText,
            )
            BasicText(
                text = "in ${countdownText(next.at - now)}",
                maxLines = 1,
                style = bannerText,
            )
        } else {
            BasicText(
                text = if (needsPermission) "Location needed for prayer times" else "Loading prayer times…",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = bannerText,
            )
        }
    }
}

/** 1h 23m, or 23m if under an hour; minutes round up and hit exactly 0 at the prayer time. */
private fun countdownText(millis: Long): String {
    val total = (millis + 59_999) / 60_000
    val h = total / 60
    val m = total % 60
    return if (h > 0) String.format(Locale.US, "%dh %02dm", h, m) else "${m}m"
}

/**
 * Below the prayer time: the N26 balance. If not connected, says what to do.
 * Tap → hide/show (if connected) or connect, long press → refresh now.
 */
/** Threshold colors: shades readable on a dark background. */
val BALANCE_RED = Color(0xFFFF5449)
val BALANCE_YELLOW = Color(0xFFFFC94D)
val BALANCE_GREEN = Color(0xFF5BD47A)

fun BalanceLevel.color(): Color = when (this) {
    BalanceLevel.Red -> BALANCE_RED
    BalanceLevel.Yellow -> BALANCE_YELLOW
    BalanceLevel.Green -> BALANCE_GREEN
}

/**
 * A bank's row: its name and the balances of all its accounts. Each amount is colored by its [levelOf] threshold
 * (when hidden, the color is hidden too).
 */
@Composable
fun BankRow(
    label: String,
    balance: BankBalance?,
    status: BankStatus,
    hidden: Boolean,
    levelOf: (Money) -> BalanceLevel?,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tap by rememberUpdatedState(onTap)
    val longPress by rememberUpdatedState(onLongPress)
    val connected = status != BankStatus.NotConfigured && status != BankStatus.NotConnected &&
        status != BankStatus.Expired

    Row(
        modifier = modifier.pointerInput(Unit) {
            detectTapGestures(onTap = { tap() }, onLongPress = { longPress() })
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (balance != null && connected) {
            Crossfade(targetState = hidden, modifier = Modifier.weight(1f), label = "bankHidden") { isHidden ->
                val text = buildAnnotatedString {
                    append(label)
                    append(' ')
                    balance.amounts.forEachIndexed { i, m ->
                        if (i > 0) append(" · ")
                        val level = if (isHidden) null else levelOf(m)
                        if (level != null) {
                            withStyle(SpanStyle(color = level.color())) { append(money(m)) }
                        } else {
                            append(if (isHidden) hiddenMoney(m.currency) else money(m))
                        }
                    }
                }
                BasicText(
                    text = text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = bannerText,
                )
            }
            val updated = Instant.ofEpochMilli(balance.fetchedAt).atZone(ZoneId.systemDefault()).format(clockFormat)
            BasicText(
                text = when (status) {
                    BankStatus.Loading -> "updating…"
                    BankStatus.Failed -> "offline · $updated"
                    else -> updated
                },
                maxLines = 1,
                style = bannerText,
            )
        } else {
            BasicText(
                text = "${label.trimEnd()} · " + when (status) {
                    BankStatus.NotConfigured -> "add Enable Banking keys"
                    BankStatus.NotConnected -> "tap to connect"
                    BankStatus.Expired -> "access expired, tap to reconnect"
                    BankStatus.Failed -> "couldn't connect, tap to retry"
                    else -> "loading…"
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = bannerText,
            )
        }
    }
}

fun money(b: Money): String = runCatching {
    NumberFormat.getCurrencyInstance(Locale.US)
        .apply { currency = Currency.getInstance(b.currency) }
        .format(BigDecimal(b.amount))
}.getOrDefault("${b.amount} ${b.currency}")

private fun hiddenMoney(currency: String): String =
    runCatching { Currency.getInstance(currency).getSymbol(Locale.US) }.getOrDefault(currency) + " ••••"

/** Clear sky (WMO 0). */
const val CLEAR_SKY = 0

/**
 * Monochrome line-drawn weather icon; every WMO code has its own icon.
 * Precipitation type is shown by a mark (drizzle short dash, rain long dash, snow star, snow grains dot,
 * hail hollow circle, freezing ice star), and intensity by the number of marks.
 * Showers (80–86) are distinguished by the sun/moon peeking out from behind the cloud.
 */
@Composable
fun WeatherGlyph(code: Int, isDay: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val s = size.minDimension
        val stroke = Stroke(width = s * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val thin = Stroke(width = s * 0.065f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        fun sky(c: Offset, r: Float) = if (isDay) sun(c, r, color, stroke) else moon(c, r * 1.5f, color, stroke)

        // In precipitation icons the cloud sits on top and the marks go below it.
        fun rainCloud() = cloud(0f, s * 0.66f, s, color, stroke)

        // Showers: the sun/moon peeks out from behind the cloud.
        fun showerCloud() {
            sky(Offset(s * 0.3f, s * 0.27f), s * 0.11f)
            cloud(s * 0.14f, s * 0.68f, s * 0.86f, color, stroke, erase = true)
        }

        fun drops(xs: List<Float>, len: Float = 0.18f) {
            for (x in xs) line(color, s * x, s * 0.78f, s * (x - 0.06f), s * (0.78f + len), thin)
        }

        fun dashes(xs: List<Float>) {
            xs.forEachIndexed { i, x ->
                val y = if (i % 2 == 0) 0.8f else 0.9f
                line(color, s * x, s * y, s * (x - 0.03f), s * (y + 0.06f), thin)
            }
        }

        fun flakes(xs: List<Float>) {
            xs.forEachIndexed { i, x -> flake(Offset(s * x, s * (if (i % 2 == 0) 0.84f else 0.88f)), s * 0.09f, color, thin) }
        }

        fun ice(x: Float) = flake(Offset(s * x, s * 0.86f), s * 0.08f, color, thin)

        when (code) {
            0 -> if (isDay) sun(Offset(s / 2, s / 2), s * 0.2f, color, stroke)
            else moon(Offset(s / 2, s / 2), s * 0.32f, color, stroke)

            // Mostly clear: big sun/moon, small cloud in the corner.
            1 -> {
                sky(Offset(s * 0.4f, s * 0.4f), s * 0.16f)
                cloud(s * 0.42f, s * 0.96f, s * 0.58f, color, stroke, erase = true)
            }

            // Partly cloudy: sun/moon behind the cloud.
            2 -> {
                sky(Offset(s * 0.36f, s * 0.36f), s * 0.13f)
                cloud(s * 0.18f, s * 0.9f, s * 0.82f, color, stroke, erase = true)
            }

            // Overcast: two stacked clouds.
            3 -> {
                cloud(s * 0.24f, s * 0.6f, s * 0.76f, color, stroke)
                cloud(0f, s * 0.9f, s * 0.84f, color, stroke, erase = true)
            }

            45 -> {
                line(color, s * 0.15f, s * 0.3f, s * 0.85f, s * 0.3f, stroke)
                line(color, s * 0.25f, s * 0.5f, s * 0.9f, s * 0.5f, stroke)
                line(color, s * 0.1f, s * 0.7f, s * 0.75f, s * 0.7f, stroke)
            }

            // Depositing rime fog: fog lines + ice star.
            48 -> {
                line(color, s * 0.08f, s * 0.36f, s * 0.6f, s * 0.36f, stroke)
                line(color, s * 0.16f, s * 0.56f, s * 0.92f, s * 0.56f, stroke)
                line(color, s * 0.08f, s * 0.76f, s * 0.7f, s * 0.76f, stroke)
                flake(Offset(s * 0.82f, s * 0.24f), s * 0.11f, color, thin)
            }

            51 -> { rainCloud(); dashes(listOf(0.4f, 0.64f)) }
            53 -> { rainCloud(); dashes(listOf(0.3f, 0.5f, 0.7f)) }
            55 -> { rainCloud(); dashes(listOf(0.22f, 0.38f, 0.54f, 0.7f, 0.86f)) }
            56 -> { rainCloud(); dashes(listOf(0.36f)); ice(0.64f) }
            57 -> { rainCloud(); dashes(listOf(0.28f, 0.48f)); ice(0.72f) }

            61 -> { rainCloud(); drops(listOf(0.42f, 0.66f), len = 0.13f) }
            63 -> { rainCloud(); drops(listOf(0.32f, 0.52f, 0.72f)) }
            65 -> { rainCloud(); drops(listOf(0.24f, 0.4f, 0.56f, 0.72f, 0.88f), len = 0.21f) }
            66 -> { rainCloud(); drops(listOf(0.38f), len = 0.15f); ice(0.66f) }
            67 -> { rainCloud(); drops(listOf(0.28f, 0.46f)); ice(0.72f) }

            71 -> { rainCloud(); flakes(listOf(0.5f)) }
            73 -> { rainCloud(); flakes(listOf(0.36f, 0.64f)) }
            75 -> { rainCloud(); flakes(listOf(0.26f, 0.5f, 0.74f)) }

            // Snow grains (graupel): small filled dots.
            77 -> {
                rainCloud()
                for ((x, y) in listOf(0.34f to 0.8f, 0.54f to 0.92f, 0.74f to 0.8f, 0.44f to 0.98f)) {
                    drawCircle(color, radius = s * 0.04f, center = Offset(s * x, s * y))
                }
            }

            80 -> { showerCloud(); drops(listOf(0.5f), len = 0.13f) }
            81 -> { showerCloud(); drops(listOf(0.4f, 0.64f)) }
            82 -> { showerCloud(); drops(listOf(0.32f, 0.5f, 0.68f, 0.86f), len = 0.21f) }
            85 -> { showerCloud(); flakes(listOf(0.54f)) }
            86 -> { showerCloud(); flakes(listOf(0.4f, 0.7f)) }

            95, 96, 99 -> {
                rainCloud()
                val bolt = Path().apply {
                    moveTo(s * 0.56f, s * 0.7f)
                    lineTo(s * 0.44f, s * 0.86f)
                    lineTo(s * 0.58f, s * 0.86f)
                    lineTo(s * 0.46f, s * 0.99f)
                }
                drawPath(bolt, color, style = stroke)
                // Hail: hollow circles; 96 light, 99 heavy.
                val hail = when (code) {
                    96 -> listOf(0.78f to 0.84f)
                    99 -> listOf(0.24f to 0.84f, 0.78f to 0.84f)
                    else -> emptyList()
                }
                for ((x, y) in hail) drawCircle(color, radius = s * 0.07f, center = Offset(s * x, s * y), style = thin)
            }

            // Unknown code: plain cloud.
            else -> cloud(0f, s * 0.82f, s, color, stroke)
        }
    }
}

private fun DrawScope.line(color: Color, x1: Float, y1: Float, x2: Float, y2: Float, stroke: Stroke) {
    drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = stroke.width, cap = StrokeCap.Round)
}

private fun DrawScope.sun(c: Offset, r: Float, color: Color, stroke: Stroke) {
    drawCircle(color, radius = r, center = c, style = stroke)
    for (i in 0 until 8) {
        val a = i * PI.toFloat() / 4
        val dir = Offset(cos(a), sin(a))
        line(color, c.x + dir.x * r * 1.5f, c.y + dir.y * r * 1.5f, c.x + dir.x * r * 2.1f, c.y + dir.y * r * 2.1f, stroke)
    }
}

/** Six-armed snow/ice star. */
private fun DrawScope.flake(c: Offset, r: Float, color: Color, stroke: Stroke) {
    for (i in 0 until 3) {
        val a = i * PI.toFloat() / 3 + PI.toFloat() / 2
        val dx = cos(a) * r
        val dy = sin(a) * r
        line(color, c.x - dx, c.y - dy, c.x + dx, c.y + dy, stroke)
    }
}

private fun DrawScope.moon(c: Offset, r: Float, color: Color, stroke: Stroke) {
    val outer = Path().apply { addOval(Rect(c, r)) }
    val bite = Path().apply { addOval(Rect(Offset(c.x + r * 0.55f, c.y - r * 0.4f), r * 0.85f)) }
    drawPath(Path.combine(PathOperation.Difference, outer, bite), color, style = stroke)
}

/** A cloud made of three circles and a base; [erase] clears what's behind it (e.g. the sun). */
private fun DrawScope.cloud(
    left: Float,
    bottom: Float,
    w: Float,
    color: Color,
    stroke: Stroke,
    erase: Boolean = false,
) {
    fun oval(cx: Float, cyFromBottom: Float, r: Float) =
        Path().apply { addOval(Rect(Offset(left + cx * w, bottom - cyFromBottom * w), r * w)) }

    var path = oval(0.28f, 0.2f, 0.2f)
    for (part in listOf(
        oval(0.5f, 0.32f, 0.26f),
        oval(0.74f, 0.18f, 0.18f),
        Path().apply { addRect(Rect(left + 0.28f * w, bottom - 0.3f * w, left + 0.74f * w, bottom)) },
    )) {
        path = Path.combine(PathOperation.Union, path, part)
    }
    if (erase) drawPath(path, Color.Black, blendMode = BlendMode.Clear)
    drawPath(path, color, style = stroke)
}

/**
 * Inflation and market performance table: each row shows the 1–36 month percentage change. Market rows are
 * green when up and red when down; inflation rows (cumulative price increase over the same period) are neutral.
 * Tapping a row calls [onRowTap] (menu), long pressing calls [onLongPress] (refresh now).
 */
@Composable
fun PerformanceTable(
    data: MarketData?,
    scroll: ScrollState,
    rowHeight: Dp,
    onRowTap: (label: String, bounds: Rect) -> Unit,
    onAdd: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val longPress by rememberUpdatedState(onLongPress)
    val rowTap by rememberUpdatedState(onRowTap)
    Column(modifier = modifier) {
        // The header stays put; rows scroll beneath it if they don't fit the strip's height.
        PerfLine(
            label = "",
            price = "now" to PERF_DIM,
            cells = PERF_PERIODS.map { "${it}m" to PERF_DIM },
            height = rowHeight,
            modifier = Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { longPress() }) },
        )
        if (data == null) {
            BasicText(text = "Loading markets…", style = perfText.copy(color = PERF_DIM))
            return@Column
        }
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            if (data.rows.isEmpty()) {
                BasicText(
                    text = "+ Add symbol",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .pointerInput(Unit) { detectTapGestures(onTap = { onAdd() }) }
                        .padding(vertical = 5.dp),
                    style = perfText.copy(color = PERF_DIM),
                )
            }
            for (row in data.rows) {
                key(row.label) {
                    var bounds by remember { mutableStateOf(Rect.Zero) }
                    PerfLine(
                        modifier = Modifier
                            .onGloballyPositioned { bounds = it.boundsInRoot() }
                            .pointerInput(row.label) {
                                detectTapGestures(onTap = { rowTap(row.label, bounds) }, onLongPress = { longPress() })
                            },
                        label = row.label,
                        // Inflation has no price; the month the data belongs to is shown instead (so you can see how current it is).
                        price = if (row.inflation) {
                            (row.asOf?.month?.getDisplayName(java.time.format.TextStyle.SHORT, Locale.US) ?: "–") to PERF_DIM
                        } else {
                            formatPrice(row.price) to Color.White
                        },
                        cells = row.values.map { v ->
                            val color = when {
                                v == null -> PERF_DIM
                                row.inflation -> PERF_NEUTRAL
                                v > 0.05 -> BALANCE_GREEN
                                v < -0.05 -> BALANCE_RED
                                else -> Color.White
                            }
                            formatPct(v) to color
                        },
                        height = rowHeight,
                    )
                }
            }
        }
    }
}

private val PERF_DIM = Color.White.copy(alpha = 0.45f)
private val PERF_NEUTRAL = Color.White.copy(alpha = 0.75f)

// The table is one point smaller than the strip so the price column fits too.
private val perfText = bannerText.copy(fontSize = 12.sp)

@Composable
private fun PerfLine(
    label: String,
    price: Pair<String, Color>,
    cells: List<Pair<String, Color>>,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text = label, modifier = Modifier.weight(1.3f), maxLines = 1, style = perfText)
        BasicText(
            text = price.first,
            modifier = Modifier.weight(1.3f),
            maxLines = 1,
            style = perfText.copy(color = price.second, textAlign = TextAlign.End),
        )
        for ((text, color) in cells) {
            BasicText(
                text = text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                style = perfText.copy(color = color, textAlign = TextAlign.End),
            )
        }
    }
}

/** Current price, at most ~5 digits: 1,591 · 337.0 · 50.21 · 1.123 */
private fun formatPrice(v: Double?): String {
    if (v == null) return "–"
    val a = kotlin.math.abs(v)
    return when {
        a >= 1000 -> String.format(Locale.US, "%,.0f", v)
        a >= 100 -> String.format(Locale.US, "%.1f", v)
        a >= 10 -> String.format(Locale.US, "%.2f", v)
        else -> String.format(Locale.US, "%.3f", v)
    }
}

/** Short percentage: one decimal below 10, integer above, "k" for 1000 and up (signed, without %). */
private fun formatPct(v: Double?): String {
    if (v == null) return "–"
    val sign = if (v > 0) "+" else if (v < 0) "-" else ""
    val a = kotlin.math.abs(v)
    return sign + when {
        a >= 1000 -> String.format(Locale.US, "%.1fk", a / 1000)
        a >= 10 -> String.format(Locale.US, "%.0f", a)
        else -> String.format(Locale.US, "%.1f", a)
    }
}
