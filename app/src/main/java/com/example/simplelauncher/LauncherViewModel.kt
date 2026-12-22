package com.example.simplelauncher

import android.app.Application
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.UserHandle
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class LauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = AppRepository(application)
    private val locationSource = LocationSource(application)
    private val weatherRepo = WeatherRepository(application)
    private val prayerRepo = PrayerRepository(application)
    private val bankHiddenPrefs = BankRepository.hiddenPrefs(application)
    private val homePrefs = application.getSharedPreferences("home_settings", android.content.Context.MODE_PRIVATE)

    /** Which of the top rows are shown (long-press a row, or an empty spot on the home screen, for the settings). */
    var showWeather by mutableStateOf(homePrefs.getBoolean(KEY_SHOW_WEATHER, true))
        private set
    var showPrayer by mutableStateOf(homePrefs.getBoolean(KEY_SHOW_PRAYER, false))
        private set
    var showBanks by mutableStateOf(homePrefs.getBoolean(KEY_SHOW_BANKS, true))
        private set
    var showMarkets by mutableStateOf(homePrefs.getBoolean(KEY_SHOW_MARKETS, true))
        private set

    /** Prayer row: all five of the day's times instead of only the next one with a countdown. */
    var prayerAllTimes by mutableStateOf(homePrefs.getBoolean(KEY_PRAYER_ALL, false))
        private set

    var weatherUnits by mutableStateOf(
        WeatherUnits(
            fahrenheit = homePrefs.getBoolean(KEY_FAHRENHEIT, false),
            mph = homePrefs.getBoolean(KEY_MPH, false),
        ),
    )
        private set

    var prayerMethod by mutableIntStateOf(prayerRepo.method)
        private set

    fun setRowVisible(row: HomeRow, visible: Boolean) {
        val key = when (row) {
            HomeRow.Weather -> KEY_SHOW_WEATHER.also { showWeather = visible }
            HomeRow.Prayer -> KEY_SHOW_PRAYER.also { showPrayer = visible }
            HomeRow.Banks -> KEY_SHOW_BANKS.also { showBanks = visible }
            HomeRow.Markets -> KEY_SHOW_MARKETS.also { showMarkets = visible }
        }
        homePrefs.edit().putBoolean(key, visible).apply()
        LauncherBackupAgent.changed(getApplication())
        // Hidden rows aren't refreshed; catch up as soon as one is shown again (each refresh still throttles itself).
        if (visible) {
            when (row) {
                HomeRow.Weather, HomeRow.Prayer -> refreshWeather()
                HomeRow.Banks -> refreshBank()
                HomeRow.Markets -> refreshMarkets()
            }
        }
    }

    fun changePrayerAllTimes(all: Boolean) {
        prayerAllTimes = all
        homePrefs.edit().putBoolean(KEY_PRAYER_ALL, all).apply()
        LauncherBackupAgent.changed(getApplication())
    }

    fun changeWeatherUnits(units: WeatherUnits) {
        weatherUnits = units
        homePrefs.edit().putBoolean(KEY_FAHRENHEIT, units.fahrenheit).putBoolean(KEY_MPH, units.mph).apply()
        LauncherBackupAgent.changed(getApplication())
    }

    /** Switches the calculation method: the old times are dropped and refetched right away. */
    fun changePrayerMethod(method: Int) {
        if (method == prayerMethod) return
        prayerRepo.method = method
        prayerMethod = method
        prayers = null
        // A fetch in flight would still use the old method; restart it.
        weatherJob?.cancel()
        weatherJob = null
        refreshWeather()
    }

    /**
     * Home screen order: a flat list (package name or folder key).
     * Page and cell positions are computed from this list.
     */
    val order = mutableStateListOf<String>()

    /** Folder key → folder. Apps inside a folder are not also listed in [order]. */
    val folders = mutableStateMapOf<String, Folder>()

    var weather by mutableStateOf(weatherRepo.cached())
        private set

    var weatherStatus by mutableStateOf(WeatherStatus.Loading)
        private set

    private val marketRepo = MarketRepository(application)

    /** Inflation and market performance table. */
    var markets by mutableStateOf(marketRepo.cached()?.let(marketRepo::arrange))
        private set
    private var marketJob: Job? = null

    /** Refreshes market data at most once every [MARKET_TTL_MS]; [force] means the user asked for it. */
    fun refreshMarkets(force: Boolean = false) {
        if (!showMarkets) return
        if (marketJob?.isActive == true) return
        val last = markets
        if (!force && last != null && System.currentTimeMillis() - last.fetchedAt < MARKET_TTL_MS) return
        marketJob = viewModelScope.launch {
            try {
                markets = marketRepo.fetch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "could not fetch market data", e)
            }
        }
    }

    /** Removes a table row from the list. */
    fun removeMarket(label: String) {
        marketRepo.saveItems(marketRepo.items().filterNot { it.label == label })
        markets = marketRepo.arrange(markets)
    }

    /** Moves a row up (-1) or down (+1) by [delta]. */
    fun moveMarket(label: String, delta: Int) {
        val items = marketRepo.items().toMutableList()
        val from = items.indexOfFirst { it.label == label }
        val to = from + delta
        if (from < 0 || to !in items.indices) return
        items.add(to, items.removeAt(from))
        marketRepo.saveItems(items)
        markets = marketRepo.arrange(markets)
    }

    suspend fun searchSymbols(query: String): List<SymbolResult> = marketRepo.search(query)

    fun removedMarketDefaults(): List<MarketItem> = marketRepo.removedDefaults()

    /** Appends a Yahoo symbol to the end of the list. */
    fun addMarketSymbol(symbol: String) = addMarket(marketRepo.yahooItem(symbol))

    /** Appends a row to the end of the list and fetches only its data. */
    fun addMarket(item: MarketItem) {
        if (marketRepo.items().any { it.label == item.label }) return
        marketRepo.saveItems(marketRepo.items() + item)
        markets = marketRepo.arrange(markets)
        viewModelScope.launch {
            try {
                markets = marketRepo.fetchOne(item)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "could not fetch ${item.label} data", e)
            }
        }
    }

    var prayers by mutableStateOf(prayerRepo.cached()?.takeIf { it.method == prayerRepo.method })
        private set

    /** Banks shown stacked on the home screen; can be added and removed from the menu. */
    val banks = mutableStateListOf<BankSlot>().apply {
        BankRepository.loadBankList(application).forEach { add(newSlot(it)) }
    }

    // Stored with the home settings (synced); the old copy in the "bank" file (not synced) is the fallback.
    var bankHidden by mutableStateOf(
        homePrefs.getBoolean(KEY_BANK_HIDDEN, bankHiddenPrefs.getBoolean(BankRepository.KEY_HIDDEN, false)),
    )
        private set

    var apps by mutableStateOf<Map<String, AppEntry>>(emptyMap())
        private set

    /** Incremented when Home is pressed; the UI returns to the first page and exits edit mode. */
    var homeSignal by mutableIntStateOf(0)
        private set

    private var refreshJob: Job? = null
    private var weatherJob: Job? = null

    private var loaded = false

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageAdded(packageName: String, user: UserHandle) {
            repo.invalidate(packageName)
            refresh()
        }

        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            repo.invalidate(packageName)
            refresh()
        }

        override fun onPackageChanged(packageName: String, user: UserHandle) {
            repo.invalidate(packageName)
            refresh()
        }

        override fun onPackagesAvailable(
            packageNames: Array<out String>,
            user: UserHandle,
            replacing: Boolean,
        ) {
            packageNames.forEach { repo.invalidate(it) }
            refresh()
        }

        override fun onShortcutsChanged(
            packageName: String,
            shortcuts: MutableList<ShortcutInfo>,
            user: UserHandle,
        ) {
            if (repo.hasPinned(packageName)) refresh()
        }

        override fun onPackagesUnavailable(
            packageNames: Array<out String>,
            user: UserHandle,
            replacing: Boolean,
        ) {
            refresh()
        }
    }

    init {
        repo.register(callback)
        AppRepository.onPinnedChanged = { refresh() }
        refresh()
        refreshWeather()
        refreshBank()
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            // Apps (by package name) + pinned shortcuts (by "shortcut:pkg/id"); both are home screen items.
            val installed = withContext(Dispatchers.Default) {
                val appsOnly = repo.loadInstalled()
                appsOnly + repo.loadPinned(appsOnly)
            }
            val savedOrder = if (loaded) order.toList() else repo.loadOrder()
            val savedFolders = if (loaded) folders.toMap() else repo.loadFolders()
            loaded = true

            // Drop uninstalled apps from folders; remove folders left empty.
            val inFolder = HashSet<String>()
            val cleanFolders = LinkedHashMap<String, Folder>()
            for ((key, folder) in savedFolders) {
                val kept = folder.apps.filter { it in installed && inFolder.add(it) }
                if (kept.isNotEmpty()) cleanFolders[key] = folder.copy(apps = kept)
            }

            // Drop uninstalled apps, append newly installed ones (starts alphabetical on first launch).
            val kept = savedOrder.filter {
                if (isFolderKey(it)) it in cleanFolders else it in installed && it !in inFolder
            }.distinct()
            val keptSet = kept.toSet()
            val orphanFolders = cleanFolders.keys.filter { it !in keptSet }
            val added = installed.values
                .filter { it.key !in keptSet && it.key !in inFolder }
                .sortedBy { it.label.lowercase() }
                .map { it.key }
            val merged = kept + orphanFolders + added

            apps = installed
            if (cleanFolders != folders.toMap()) {
                folders.clear()
                folders.putAll(cleanFolders)
            }
            if (merged != order.toList()) {
                order.clear()
                order.addAll(merged)
            }
            save()
        }
    }

    /** Moves the dragged app to its new position in the list; the others slide aside to make room. */
    fun move(pkg: String, toIndex: Int) {
        val from = order.indexOf(pkg)
        if (from < 0 || order.isEmpty()) return
        val to = toIndex.coerceIn(0, order.lastIndex)
        if (from == to) return
        order.removeAt(from)
        order.add(to, pkg)
    }

    fun commitOrder() = save()

    /**
     * Drops the dragged app onto the target: if the target is a folder it is added to it,
     * if it's an app a new folder is created from the two. Returns the new folder's key.
     */
    fun merge(dragKey: String, targetKey: String): String? {
        if (isFolderKey(dragKey) || dragKey == targetKey || dragKey !in order) return null
        val targetIndex = order.indexOf(targetKey)
        if (targetIndex < 0) return null

        if (isFolderKey(targetKey)) {
            val folder = folders[targetKey] ?: return null
            folders[targetKey] = folder.copy(apps = folder.apps + dragKey)
            order.remove(dragKey)
            save()
            return null
        }

        val key = FOLDER_PREFIX + System.currentTimeMillis()
        folders[key] = Folder(DEFAULT_FOLDER_NAME, listOf(targetKey, dragKey))
        order[targetIndex] = key
        order.remove(dragKey)
        save()
        return key
    }

    /** Moves an app dragged inside a folder to its new position; call [commitOrder] to save. */
    fun moveInFolder(key: String, pkg: String, toIndex: Int) {
        val folder = folders[key] ?: return
        val from = folder.apps.indexOf(pkg)
        if (from < 0) return
        val to = toIndex.coerceIn(0, folder.apps.lastIndex)
        if (from == to) return
        val apps = folder.apps.toMutableList()
        apps.removeAt(from)
        apps.add(to, pkg)
        folders[key] = folder.copy(apps = apps)
    }

    fun renameFolder(key: String, name: String) {
        val folder = folders[key] ?: return
        folders[key] = folder.copy(name = name)
        save()
    }

    /** Removes the app from the folder and places it right after the folder on the home screen. */
    fun removeFromFolder(key: String, pkg: String) {
        val folder = folders[key] ?: return
        val rest = folder.apps - pkg
        val index = order.indexOf(key)
        if (rest.isEmpty()) {
            folders.remove(key)
            if (index >= 0) order[index] = pkg else order.add(pkg)
        } else {
            folders[key] = folder.copy(apps = rest)
            order.add(if (index >= 0) index + 1 else order.size, pkg)
        }
        save()
    }

    /** Dissolves the folder; its apps take the folder's place, in order. */
    fun dissolveFolder(key: String) {
        val folder = folders.remove(key) ?: return
        val index = order.indexOf(key)
        if (index >= 0) {
            order.removeAt(index)
            order.addAll(index, folder.apps)
        } else {
            order.addAll(folder.apps)
        }
        save()
    }

    fun launch(key: String) {
        val entry = apps[key] ?: return
        if (entry.shortcutId != null) repo.launchPinned(entry) else repo.launch(entry)
    }

    /** Removes a pinned shortcut from the home screen (or its folder) and unpins it; nothing is uninstalled. */
    fun removeShortcut(key: String) {
        if (!isShortcutKey(key)) return
        order.remove(key)
        for ((folderKey, folder) in folders.toMap()) {
            if (key !in folder.apps) continue
            val rest = folder.apps - key
            if (rest.isEmpty()) {
                folders.remove(folderKey)
                order.remove(folderKey)
            } else {
                folders[folderKey] = folder.copy(apps = rest)
            }
        }
        apps = apps - key
        save()
        viewModelScope.launch(Dispatchers.IO) { repo.removePinned(key) }
    }

    /** Shortcuts for the long-press menu; read in the background since it involves IPC and icon loading. */
    suspend fun shortcuts(pkg: String): List<AppShortcut> {
        val entry = apps[pkg] ?: return emptyList()
        return withContext(Dispatchers.IO) { repo.shortcuts(entry) }
    }

    fun startShortcut(shortcut: AppShortcut) = repo.startShortcut(shortcut)

    fun openAppInfo(key: String) {
        (apps[packageOfKey(key)] ?: apps[key])?.let { repo.openAppInfo(it) }
    }

    /**
     * Gets the location and refreshes the weather and prayer times. Without [force], does nothing if the weather is
     * recent enough and the prayer times are for today. If the location changed, prayer times are refetched.
     */
    fun refreshWeather(force: Boolean = false) {
        // Hidden rows: no location lookup and no network.
        val wantWeather = showWeather
        val wantPrayer = showPrayer
        if (!wantWeather && !wantPrayer) return
        if (!locationSource.hasPermission()) {
            weatherStatus = WeatherStatus.NeedsPermission
            return
        }
        if (weatherJob?.isActive == true) return
        val now = System.currentTimeMillis()
        val last = weather
        val weatherFresh = !wantWeather || (!force && last != null && now - last.fetchedAt < WEATHER_TTL_MS)
        val schedule = prayers
        val prayersFresh = !wantPrayer || (
            !force && schedule != null && schedule.method == prayerMethod &&
                schedule.day == LocalDate.now().toString() && schedule.next(now) != null
            )
        if (weatherFresh && prayersFresh) {
            weatherStatus = WeatherStatus.Ok
            return
        }
        weatherJob = viewModelScope.launch {
            if (!weatherFresh) weatherStatus = WeatherStatus.Loading
            val loc = locationSource.current()
            if (loc == null) {
                if (!weatherFresh) weatherStatus = WeatherStatus.Failed
                return@launch
            }
            if (!weatherFresh) {
                weatherStatus = try {
                    weather = weatherRepo.fetch(loc)
                    WeatherStatus.Ok
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    WeatherStatus.Failed
                }
            }
            if (!wantPrayer) return@launch
            val current = prayers
            val method = prayerMethod
            if (force || current == null || !prayerRepo.isFresh(current, loc) ||
                current.next(System.currentTimeMillis()) == null
            ) {
                try {
                    val fetched = prayerRepo.fetch(loc, method)
                    if (method == prayerMethod) prayers = fetched
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The old times keep being shown; retried on the next refresh.
                }
            }
        }
    }

    /**
     * Refreshes the balances of all banks. Since PSD2 allows 4 fetches per day while the user is not present,
     * without [force] it fetches at most once every 6 hours. [force] is always the user's own request
     * (long press, retry, new connection), so the request is marked as "user present" so that it
     * doesn't count against the bank's limit.
     */
    fun refreshBank(force: Boolean = false) {
        if (!showBanks) return
        banks.forEach { refreshBank(it, force) }
    }

    fun refreshBank(slot: BankSlot, force: Boolean = false) {
        val repo = slot.repo
        slot.status = when {
            !repo.configured -> BankStatus.NotConfigured
            !repo.hasSession() -> BankStatus.NotConnected
            repo.sessionExpired() -> BankStatus.Expired
            else -> {
                if (slot.job?.isActive == true) return
                val last = slot.balance
                if (!force && last != null && System.currentTimeMillis() - last.fetchedAt < BANK_TTL_MS) {
                    BankStatus.Ok
                } else {
                    slot.job = viewModelScope.launch {
                        slot.status = BankStatus.Loading
                        slot.status = try {
                            slot.balance = repo.fetchBalance(psuPresent = force)
                            BankStatus.Ok
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: BankSessionExpired) {
                            BankStatus.Expired
                        } catch (e: Exception) {
                            Log.w(TAG, "could not fetch ${repo.bank} balance", e)
                            BankStatus.Failed
                        }
                    }
                    BankStatus.Loading
                }
            }
        }
    }

    /** Prepares the bank consent page URL; once ready it is opened via [onUrl]. */
    fun connectBank(slot: BankSlot, onUrl: (url: String, redirect: String) -> Unit) {
        val repo = slot.repo
        if (!repo.configured) return
        slot.job?.cancel()
        slot.job = viewModelScope.launch {
            slot.status = BankStatus.Loading
            try {
                onUrl(repo.startAuth(), repo.redirectUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "could not start ${repo.bank} consent", e)
                slot.status = BankStatus.Failed
            }
        }
    }

    /** When the consent page sets up the session (even if the launcher is open at the time), fetch that bank's balance right away. */
    private fun newSlot(bank: String): BankSlot {
        val slot = BankSlot(BankRepository(getApplication(), bank))
        slot.unwatch = slot.repo.onSessionChanged { refreshBank(slot, force = true) }
        return slot
    }

    private fun saveBankList() = BankRepository.saveBankList(getApplication(), banks.map { it.name })

    /** Appends a new bank to the list (returns the existing one if present); consent to connect is started separately. */
    fun addBank(bank: String): BankSlot {
        banks.firstOrNull { it.name == bank }?.let { return it }
        val slot = newSlot(bank)
        banks.add(slot)
        saveBankList()
        refreshBank(slot)
        return slot
    }

    /** Removes the bank from the list, revokes its consent, and deletes its balance and threshold records. */
    fun removeBank(slot: BankSlot) {
        slot.job?.cancel()
        slot.unwatch?.invoke()
        banks.remove(slot)
        saveBankList()
        thresholds.keys.filter { it.startsWith("${slot.name}|") }.forEach { key ->
            thresholds.remove(key)
            thresholdPrefs.edit().remove(key).apply()
        }
        viewModelScope.launch {
            try {
                slot.repo.disconnect()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "could not remove ${slot.name}", e)
            }
        }
    }

    /** Banks supported by Enable Banking for the "Add" list (excluding ones already added). */
    suspend fun availableBanks(): List<String> {
        val repo = banks.firstOrNull()?.repo ?: BankRepository(getApplication(), "")
        val added = banks.map { it.name }.toSet()
        return repo.availableBanks().filterNot { it in added }
    }

    /** Asks the system to upload the synced settings and layout to the Google account soon. */
    fun backupNow() = LauncherBackupAgent.changed(getApplication())

    fun toggleBankHidden() {
        bankHidden = !bankHidden
        bankHiddenPrefs.edit().putBoolean(BankRepository.KEY_HIDDEN, bankHidden).apply()
        homePrefs.edit().putBoolean(KEY_BANK_HIDDEN, bankHidden).apply()
        LauncherBackupAgent.changed(getApplication())
    }

    private val thresholdPrefs = application.getSharedPreferences("bank_thresholds", android.content.Context.MODE_PRIVATE)

    /** Color thresholds per bank + currency; key is "Bank|EUR". */
    val thresholds = mutableStateMapOf<String, Thresholds>().apply {
        for ((key, raw) in thresholdPrefs.all) {
            val json = runCatching { org.json.JSONObject(raw as String) }.getOrNull() ?: continue
            fun num(name: String) = json.optString(name).takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()
            put(key, Thresholds(num("red"), num("yellow"), num("green")))
        }
    }

    fun thresholdsFor(bank: String, currency: String): Thresholds = thresholds["$bank|$currency"] ?: Thresholds()

    fun setThresholds(bank: String, currency: String, value: Thresholds) {
        val key = "$bank|$currency"
        if (value.isEmpty) {
            thresholds.remove(key)
            thresholdPrefs.edit().remove(key).apply()
            LauncherBackupAgent.changed(getApplication())
            return
        }
        thresholds[key] = value
        val json = org.json.JSONObject()
        value.red?.let { json.put("red", it.toPlainString()) }
        value.yellow?.let { json.put("yellow", it.toPlainString()) }
        value.green?.let { json.put("green", it.toPlainString()) }
        thresholdPrefs.edit().putString(key, json.toString()).apply()
        LauncherBackupAgent.changed(getApplication())
    }

    private fun save() {
        repo.saveLayout(order.toList(), folders.toMap())
    }

    fun onHomePressed() {
        homeSignal++
    }

    override fun onCleared() {
        repo.unregister(callback)
        AppRepository.onPinnedChanged = null
        banks.forEach { it.unwatch?.invoke() }
    }

    private companion object {
        const val TAG = "SimpleLauncher"
        const val KEY_SHOW_WEATHER = "showWeather"
        const val KEY_SHOW_PRAYER = "showPrayer"
        const val KEY_SHOW_BANKS = "showBanks"
        const val KEY_SHOW_MARKETS = "showMarkets"
        const val KEY_PRAYER_ALL = "prayerAllTimes"
        const val KEY_FAHRENHEIT = "fahrenheit"
        const val KEY_MPH = "mph"
        const val KEY_BANK_HIDDEN = "bankHidden"
        const val DEFAULT_FOLDER_NAME = "Folder"
        const val WEATHER_TTL_MS = 20 * 60 * 1000L
        const val BANK_TTL_MS = 6 * 60 * 60 * 1000L
        const val MARKET_TTL_MS = 3 * 60 * 60 * 1000L
    }
}

/** The rows at the top of the home screen that can be hidden. */
enum class HomeRow { Weather, Prayer, Banks, Markets }

/** State of a bank row on the home screen. */
class BankSlot(val repo: BankRepository) {
    val name: String get() = repo.bank
    var balance by mutableStateOf(repo.cached())
        internal set
    var status by mutableStateOf(BankStatus.Loading)
        internal set
    internal var job: Job? = null
    internal var unwatch: (() -> Unit)? = null
}
