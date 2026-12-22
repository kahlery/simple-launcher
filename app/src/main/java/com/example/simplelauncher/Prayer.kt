package com.example.simplelauncher

import android.content.Context
import android.location.Location
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Immutable
data class PrayerTime(
    val name: String,
    val at: Long,
)

/** Today's and tomorrow's prayer times; also stores which location and day they were fetched for. */
@Immutable
data class PrayerSchedule(
    val lat: Double,
    val lon: Double,
    val day: String,
    val times: List<PrayerTime>,
    /** Aladhan calculation method the times were computed with. */
    val method: Int = DEFAULT_PRAYER_METHOD,
) {
    fun next(now: Long): PrayerTime? = times.firstOrNull { it.at > now }
}

/**
 * Fetches prayer times from Aladhan (no API key needed) using the chosen calculation method (Diyanet by default).
 * A service is used instead of a local calculation because at high latitudes Fajr/Isha can't be computed by formula in summer.
 */
class PrayerRepository(private val context: Context) {

    // Cached times (with the location they were fetched for); stays on the device.
    private val prefs = context.getSharedPreferences("prayer", Context.MODE_PRIVATE)
    // The method is a setting, kept with the other home settings so it is included in the cloud backup.
    private val settings = context.getSharedPreferences("home_settings", Context.MODE_PRIVATE)

    fun cached(): PrayerSchedule? {
        val raw = prefs.getString(KEY, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val arr = o.getJSONArray("times")
            PrayerSchedule(
                lat = o.getDouble("lat"),
                lon = o.getDouble("lon"),
                day = o.getString("day"),
                times = List(arr.length()) {
                    val t = arr.getJSONObject(it)
                    PrayerTime(t.getString("name"), t.getLong("at"))
                },
                method = o.optInt("method", DEFAULT_PRAYER_METHOD),
            )
        }.getOrNull()
    }

    /** The chosen Aladhan calculation method. */
    var method: Int
        get() = settings.getInt(KEY_SETTINGS_METHOD, prefs.getInt(KEY_METHOD, DEFAULT_PRAYER_METHOD))
        set(value) {
            settings.edit().putInt(KEY_SETTINGS_METHOD, value).apply()
            // The cached times belong to the old method; drop them so they are never shown or reused.
            prefs.edit().remove(KEY_METHOD).remove(KEY).apply()
            LauncherBackupAgent.changed(context)
        }

    /** No need to refetch if it was fetched today, with the same method and at roughly the same place. */
    fun isFresh(schedule: PrayerSchedule, loc: Location): Boolean {
        if (schedule.method != method) return false
        if (schedule.day != LocalDate.now().toString()) return false
        val distance = FloatArray(1)
        Location.distanceBetween(schedule.lat, schedule.lon, loc.latitude, loc.longitude, distance)
        return distance[0] < MAX_DISTANCE_M
    }

    suspend fun fetch(loc: Location, method: Int): PrayerSchedule = withContext(Dispatchers.IO) {
        val today = LocalDate.now()
        val times = listOf(today, today.plusDays(1)).flatMap { fetchDay(it, loc, method) }.sortedBy { it.at }
        val schedule = PrayerSchedule(loc.latitude, loc.longitude, today.toString(), times, method)
        // The method may have been changed while fetching; don't overwrite the cache with stale times.
        if (method == this@PrayerRepository.method) save(schedule)
        schedule
    }

    private fun fetchDay(date: LocalDate, loc: Location, method: Int): List<PrayerTime> {
        val url = URL(
            String.format(
                Locale.US,
                "https://api.aladhan.com/v1/timings/%s?latitude=%.4f&longitude=%.4f&method=%d&iso8601=true",
                date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy")),
                loc.latitude,
                loc.longitude,
                method,
            ),
        )
        val conn = url.openConnection() as HttpURLConnection
        val body = try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val timings = JSONObject(body).getJSONObject("data").getJSONObject("timings")
        return PRAYERS.map { (key, name) ->
            PrayerTime(name, OffsetDateTime.parse(timings.getString(key)).toInstant().toEpochMilli())
        }
    }

    private fun save(s: PrayerSchedule) {
        val arr = JSONArray()
        s.times.forEach { arr.put(JSONObject().put("name", it.name).put("at", it.at)) }
        val o = JSONObject()
            .put("lat", s.lat)
            .put("lon", s.lon)
            .put("day", s.day)
            .put("method", s.method)
            .put("times", arr)
        prefs.edit().putString(KEY, o.toString()).apply()
    }

    private companion object {
        const val KEY = "schedule_en"
        const val KEY_METHOD = "method" // legacy location of the setting, read as a fallback
        const val KEY_SETTINGS_METHOD = "prayerMethod"
        const val MAX_DISTANCE_M = 5_000f

        // Sunrise is omitted since it is not a prayer time.
        val PRAYERS = listOf(
            "Fajr" to "Fajr",
            "Dhuhr" to "Dhuhr",
            "Asr" to "Asr",
            "Maghrib" to "Maghrib",
            "Isha" to "Isha",
        )
    }
}

const val DEFAULT_PRAYER_METHOD = 13

/** Aladhan calculation methods (id → name), in the order they are offered in the settings. */
val PRAYER_METHODS: List<Pair<Int, String>> = listOf(
    13 to "Diyanet (Turkey)",
    3 to "Muslim World League",
    2 to "ISNA (North America)",
    4 to "Umm al-Qura (Makkah)",
    5 to "Egyptian Authority",
    1 to "Karachi (Islamic Sciences)",
    7 to "Tehran (Geophysics)",
    8 to "Gulf Region",
    9 to "Kuwait",
    10 to "Qatar",
    11 to "Singapore (MUIS)",
    12 to "France (UOIF)",
    14 to "Russia (Spiritual Admin.)",
    15 to "Moonsighting Committee",
    16 to "Dubai",
    17 to "Malaysia (JAKIM)",
    18 to "Tunisia",
    19 to "Algeria",
    20 to "Indonesia (Kemenag)",
    21 to "Morocco",
    22 to "Portugal (Lisbon)",
    23 to "Jordan",
    0 to "Shia Ithna-Ashari (Jafari)",
)

fun prayerMethodName(id: Int): String = PRAYER_METHODS.firstOrNull { it.first == id }?.second ?: "Method $id"
