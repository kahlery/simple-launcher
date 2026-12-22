package com.example.simplelauncher

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap
import android.os.Process
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class AppEntry(
    val packageName: String,
    val label: String,
    val component: ComponentName,
    val icon: ImageBitmap,
    /** Set for a pinned shortcut (e.g. Chrome's "Add to Home screen"); null for an app. */
    val shortcutId: String? = null,
) {
    /** The key used in the home screen order / folders. */
    val key: String get() = shortcutId?.let { shortcutKey(packageName, it) } ?: packageName
}

/** An app shortcut shown in the long-press menu (e.g. "New message"). */
@Immutable
data class AppShortcut(
    val label: String,
    val icon: ImageBitmap?,
    val info: ShortcutInfo,
)

@Immutable
data class Folder(
    val name: String,
    val apps: List<String>,
)

/** Folders are stored in the home screen order with this prefix; package names can't contain ':', so there are no clashes. */
const val FOLDER_PREFIX = "folder:"

fun isFolderKey(key: String) = key.startsWith(FOLDER_PREFIX)

/**
 * Pinned shortcuts are stored as "shortcut:<package>/<id>"; package names contain neither ':' nor '/',
 * so the first '/' after the prefix separates the package from the (free-form) shortcut id.
 */
const val SHORTCUT_PREFIX = "shortcut:"

fun isShortcutKey(key: String) = key.startsWith(SHORTCUT_PREFIX)

fun shortcutKey(pkg: String, id: String) = "$SHORTCUT_PREFIX$pkg/$id"

/** Package of a shortcut key, or the key itself for an app. */
fun packageOfKey(key: String): String =
    if (isShortcutKey(key)) key.removePrefix(SHORTCUT_PREFIX).substringBefore('/') else key

/** A pinned shortcut as stored on the device. */
internal data class PinnedRecord(val pkg: String, val id: String, val label: String) {
    val key get() = shortcutKey(pkg, id)
}

/**
 * Reads installed apps; stores the home screen order (list of package names / folder keys) and the folders.
 */
class AppRepository(private val context: Context) {

    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val prefs = context.getSharedPreferences("layout", Context.MODE_PRIVATE)
    private val user = Process.myUserHandle()
    private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

    fun loadInstalled(): Map<String, AppEntry> {
        val result = LinkedHashMap<String, AppEntry>()
        for (info in launcherApps.getActivityList(null, user)) {
            val pkg = info.componentName.packageName
            if (pkg == context.packageName || pkg in result) continue
            val icon = iconCache.getOrPut(pkg) {
                roundedIcon(info.getIcon(0), ICON_PX).asImageBitmap()
            }
            result[pkg] = AppEntry(pkg, info.label.toString(), info.componentName, icon)
        }
        return result
    }

    fun invalidate(pkg: String) {
        iconCache.remove(pkg)
    }

    // ---- Pinned shortcuts (Chrome "Add to Home screen", "Install app" for non-WebAPK sites, etc.) ----

    private val shortcutIconDir = File(context.filesDir, "shortcut_icons")

    /** Whether we may read/launch/pin shortcuts: only true while we are the default home app. */
    fun hasShortcutPermission(): Boolean = runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)

    private fun loadRecords(): List<PinnedRecord> {
        val raw = prefs.getString(KEY_SHORTCUTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) {
                val o = arr.getJSONObject(it)
                PinnedRecord(o.getString("pkg"), o.getString("id"), o.optString("label"))
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRecords(records: List<PinnedRecord>) {
        val arr = JSONArray()
        records.forEach { arr.put(JSONObject().put("pkg", it.pkg).put("id", it.id).put("label", it.label)) }
        prefs.edit().putString(KEY_SHORTCUTS, arr.toString()).apply()
        LauncherBackupAgent.changed(context)
    }

    private fun iconFile(key: String) =
        File(shortcutIconDir, UUID.nameUUIDFromBytes(key.toByteArray()).toString() + ".png")

    /** Shortcut icon with the same rounded-square treatment as app icons; cached in memory and on disk. */
    private fun shortcutIcon(key: String, info: ShortcutInfo?): ImageBitmap? {
        iconCache[key]?.let { return it }
        val file = iconFile(key)
        val bitmap = info?.let {
            runCatching {
                launcherApps.getShortcutIconDrawable(it, context.resources.displayMetrics.densityDpi)
                    ?.let { d -> roundedIcon(d, ICON_PX) }
            }.getOrNull()
        }?.also { bmp ->
            runCatching {
                shortcutIconDir.mkdirs()
                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        } ?: runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
        return bitmap?.asImageBitmap()?.also { iconCache[key] = it }
    }

    /** Pinned shortcuts with the given ids that still exist (pinned/dynamic/manifest), or null if we can't ask. */
    private fun queryShortcuts(pkg: String, ids: List<String>): Map<String, ShortcutInfo>? {
        if (!hasShortcutPermission()) return null
        return try {
            val query = LauncherApps.ShortcutQuery()
                .setPackage(pkg)
                .setShortcutIds(ids)
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST,
                )
            launcherApps.getShortcuts(query, user).orEmpty().associateBy { it.id }
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalStateException) {
            null // user locked etc.
        }
    }

    private fun isPackageInstalled(pkg: String, installed: Map<String, AppEntry>): Boolean =
        pkg in installed || runCatching { launcherApps.isPackageEnabled(pkg, user) }.getOrDefault(false)

    /**
     * Pinned shortcuts as home screen entries (keyed by [AppEntry.key]). Drops those whose app is gone or that
     * the app no longer reports; when we can't query (not the default home app) the stored ones are kept as they are.
     */
    fun loadPinned(installed: Map<String, AppEntry>): Map<String, AppEntry> = synchronized(LOCK) {
        val records = loadRecords()
        val kept = ArrayList<PinnedRecord>()
        val result = LinkedHashMap<String, AppEntry>()
        for ((pkg, group) in records.groupBy { it.pkg }) {
            if (!isPackageInstalled(pkg, installed)) {
                group.forEach { forgetIcon(it.key) }
                continue
            }
            val live = queryShortcuts(pkg, group.map { it.id })
            for (record in group) {
                val info = live?.get(record.id)
                if (live != null && info == null) {
                    forgetIcon(record.key) // the app removed it
                    continue
                }
                val label = info?.let { (it.shortLabel ?: it.longLabel)?.toString() }?.takeIf { it.isNotBlank() } ?: record.label
                val icon = shortcutIcon(record.key, info) ?: installed[pkg]?.icon ?: continue
                val component = installed[pkg]?.component ?: info?.activity ?: ComponentName(pkg, "")
                val updated = record.copy(label = label)
                kept += updated
                result[updated.key] = AppEntry(pkg, label, component, icon, record.id)
            }
        }
        if (kept != records) saveRecords(kept)
        result
    }

    /** Stores a shortcut just accepted from a pin request; returns its key. */
    fun addPinned(info: ShortcutInfo): String = synchronized(LOCK) {
        val key = shortcutKey(info.`package`, info.id)
        iconCache.remove(key)
        shortcutIcon(key, info)
        val label = (info.shortLabel ?: info.longLabel)?.toString().orEmpty()
        val records = loadRecords().filterNot { it.key == key } + PinnedRecord(info.`package`, info.id, label)
        saveRecords(records)
        key
    }

    /** Forgets the pinned shortcut and unpins it (keeps the other pinned shortcuts of that app pinned). */
    fun removePinned(key: String) {
        synchronized(LOCK) { removePinnedLocked(key) }
    }

    private fun removePinnedLocked(key: String) {
        val records = loadRecords()
        val record = records.firstOrNull { it.key == key } ?: return
        val rest = records - record
        saveRecords(rest)
        forgetIcon(key)
        if (hasShortcutPermission()) {
            runCatching {
                launcherApps.pinShortcuts(record.pkg, rest.filter { it.pkg == record.pkg }.map { it.id }, user)
            }
        }
    }

    fun hasPinned(pkg: String): Boolean = loadRecords().any { it.pkg == pkg }

    private fun forgetIcon(key: String) {
        iconCache.remove(key)
        runCatching { iconFile(key).delete() }
    }

    fun launchPinned(entry: AppEntry) {
        val id = entry.shortcutId ?: return
        try {
            launcherApps.startShortcut(entry.packageName, id, null, null, user)
        } catch (e: Exception) {
            // Not the default home app, or the shortcut was disabled/removed.
            Toast.makeText(context, "Can't open this shortcut", Toast.LENGTH_SHORT).show()
        }
    }

    fun launch(entry: AppEntry) {
        launcherApps.startMainActivity(entry.component, user, null, null)
    }

    /**
     * The app's static and dynamic shortcuts (at most [MAX_SHORTCUTS]). Only the default launcher can
     * read them; if we aren't, or on error, returns an empty list.
     */
    fun shortcuts(entry: AppEntry): List<AppShortcut> = runCatching {
        if (entry.shortcutId != null) return emptyList()
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(entry.packageName)
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC,
            )
        val density = context.resources.displayMetrics.densityDpi
        launcherApps.getShortcuts(query, user).orEmpty()
            .filter { it.isEnabled && (it.activity == null || it.activity == entry.component) }
            // Manifest-declared first, then dynamic; each group in its own order.
            .sortedWith(compareBy<ShortcutInfo>({ !it.isDeclaredInManifest }, { it.rank }))
            .take(MAX_SHORTCUTS)
            .map { info ->
                val label = (info.shortLabel ?: info.longLabel)?.toString().orEmpty()
                val icon = runCatching {
                    launcherApps.getShortcutIconDrawable(info, density)?.toBitmap(SHORTCUT_ICON_PX, SHORTCUT_ICON_PX)?.asImageBitmap()
                }.getOrNull()
                AppShortcut(label, icon, info)
            }
    }.getOrDefault(emptyList())

    fun startShortcut(shortcut: AppShortcut) {
        runCatching { launcherApps.startShortcut(shortcut.info, null, null) }
    }

    fun openAppInfo(entry: AppEntry) {
        launcherApps.startAppDetailsActivity(entry.component, user, null, null)
    }

    fun loadOrder(): List<String> =
        prefs.getString(KEY_ORDER, "").orEmpty().split("\n").filter { it.isNotBlank() }

    fun loadFolders(): Map<String, Folder> {
        val raw = prefs.getString(KEY_FOLDERS, null) ?: return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            val result = LinkedHashMap<String, Folder>()
            for (key in json.keys()) {
                val obj = json.getJSONObject(key)
                val arr = obj.getJSONArray("apps")
                result[key] = Folder(obj.optString("name"), List(arr.length()) { arr.getString(it) })
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun saveLayout(order: List<String>, folders: Map<String, Folder>) {
        val json = JSONObject()
        for ((key, folder) in folders) {
            json.put(key, JSONObject().put("name", folder.name).put("apps", JSONArray(folder.apps)))
        }
        prefs.edit()
            .putString(KEY_ORDER, order.joinToString("\n"))
            .putString(KEY_FOLDERS, json.toString())
            .apply()
        LauncherBackupAgent.changed(context)
    }

    fun register(callback: LauncherApps.Callback) {
        launcherApps.registerCallback(callback)
    }

    fun unregister(callback: LauncherApps.Callback) {
        launcherApps.unregisterCallback(callback)
    }

    companion object {
        private val LOCK = Any()

        /** Called (on the main thread) after a shortcut is pinned, so a live home screen picks it up right away. */
        @Volatile
        var onPinnedChanged: (() -> Unit)? = null

        private const val KEY_SHORTCUTS = "pinned_shortcuts"
        private const val KEY_ORDER = "order"
        private const val KEY_FOLDERS = "folders"
        private const val ICON_PX = 192
        private const val SHORTCUT_ICON_PX = 96
        private const val MAX_SHORTCUTS = 4
    }
}
