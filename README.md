# SimpleLauncher

A drawer-less, iPhone-style Android launcher (Kotlin + Jetpack Compose).

- All apps live on the home screen in a single vertically scrolling grid (7 rows visible on screen, the rest below).
- Long press → icons jiggle (edit mode); drag an icon with your finger and the others slide aside to make room.
- While dragging, the list scrolls automatically when you reach the top/bottom edge of the screen.
- When the list is at the top, swipe down anywhere → the notification shade opens. The Home button scrolls the list back to the top.
- In edit mode, the "−" at the top left of an icon → the system uninstall confirmation opens; once confirmed, the app is fully uninstalled and removed from the home screen.
- Newly installed apps are automatically added to the last empty slot. Chrome-installed web apps (WebAPKs) are real apps and show up the same way.
- **Pinned shortcuts:** Chrome's "Add to Home screen" (and "Install app" for sites that don't get a WebAPK), and any app's "add shortcut to home screen", are accepted and placed in the last empty slot. They can be dragged, reordered and put into folders like apps. In edit mode (or from the long-press menu, "Remove from home"), the "−" only removes the shortcut from the home screen and unpins it; nothing is uninstalled. Shortcuts whose app is uninstalled, or that the app withdraws, disappear automatically. This only works while this launcher is the default Home app (Android only lets the default launcher receive, read and open pinned shortcuts).
- To leave edit mode: tap an empty spot, or press Back or Home.
- **Folders:** in edit mode, drag an app onto the exact center of another app (the target grows), release → a folder is created and opens so you can name it. Dropping onto an existing folder adds the app to it.
- Tap a folder → it opens; tap the name at the top to rename it. Inside, long press and drag → reorder; drag out of the panel and hold for a moment → the folder closes and the app keeps following the same finger on the home screen (drop it into a slot, onto an app to make a folder, or onto another folder); releasing it outside the panel right away also takes it out of the folder. In edit mode, a folder's "−" button dissolves the folder (the apps are not uninstalled).
- **Weather strip:** thin, row-wide strip at the very top; monochrome icon + text (temperature, condition, high/low, UV index, wind, city). Data comes from Open-Meteo (no key needed) using approximate location. Tap for the hourly forecast (↻ in its header refreshes now); asks for permission if it hasn't been granted.
- **Prayer times:** below the weather strip, the next prayer time and the time remaining, or (setting) all five of the day's times in one row with the next one highlighted. Times are fetched from Aladhan for today and tomorrow using the chosen calculation method (default Diyanet, method 13); they are refetched when the day changes, the location moves by more than 5 km, or the method is changed.
- **Home screen settings:** long-press any top row (weather, prayer times, a bank row, the market table), the page dots under the strip, or an empty spot on the home screen (below the icons). From there:
  - each top row (Weather, Prayer times, Bank balances, Markets) can be turned off and on independently; hidden rows don't fetch anything (no location lookup if both weather and prayer times are off). If every row is off, a single dim dot remains where the page dots were — long-press it (or an empty spot) to get the settings back;
  - weather units: °C / °F and km/h / mph;
  - prayer times: display (next only / all five) and calculation method (Diyanet, MWL, ISNA, Umm al-Qura, Egyptian, Karachi, Tehran, Gulf, Kuwait, Qatar, Singapore, France UOIF, Russia, Moonsighting, Dubai, JAKIM, Tunisia, Algeria, Kemenag, Morocco, Portugal, Jordan, Jafari);
  - hide bank balances (same switch as in the bank thresholds dialog).
  Settings are stored in the `home_settings` shared preferences (the prayer row is off until turned on here).
- All text uses JetBrains Mono (SIL OFL license: `licenses/JetBrainsMono-OFL.txt`).
- The layout (order and folders) is stored on the device and backed up to the cloud (see below).

## Cloud backup

The layout and settings are synced with Android Backup Service to the phone's Google account (no server of our own):
a key/value `BackupAgent` (`LauncherBackupAgent` in `CloudBackup.kt`). Every change to the layout or a setting calls
`BackupManager.dataChanged()`; Android then uploads on its own schedule (usually within a few hours). The home screen
settings have a **Cloud backup → Back up now** row that requests an upload; `adb shell bmgr backupnow com.example.simplelauncher`
forces one immediately.

- **Synced** (shared preferences): `layout` (order, folders, pinned shortcut entries), `home_settings` (row toggles,
  weather units, prayer display and method, hide balances), `markets` (market list), `bank_list` (which banks are
  shown), `bank_thresholds` (color thresholds).
- **Not synced:** bank consents/sessions (`bank`, `bank_<name>`), cached weather and prayer times (they contain the
  location), the location-permission flag (`ui`), shortcut icons. After a restore, reconnect each bank from its row.
  `res/xml/backup_rules.xml` and `res/xml/data_extraction_rules.xml` only allow the synced files, as a safety net.
- **Restore** happens automatically when the app is installed again on a phone signed in to the same Google account,
  but only if the APK is signed with the **same key**. Debug builds use `~/.android/debug.keystore` on the build
  machine: keep a copy of that file somewhere safe, otherwise a reinstall from a new machine can't restore.
  On first launch after a restore, uninstalled apps are dropped from the layout and newly installed ones are appended.

## Running

1. In Android Studio, use **Open** on the `SimpleLauncher` folder and wait for the Gradle sync to finish.
2. On a Pixel 9a, enable Developer options → USB debugging, connect the phone, and press **Run**.
3. On the phone: Settings → Apps → Default apps → **Home app** → "Launcher".
   (A chooser may also appear when you press the Home button.)

To go back to the old launcher, pick Pixel Launcher in the same place.

## Settings

Change the grid size with `COLUMNS` and `ROWS` at the top of `HomeScreen.kt` (currently 5x7).

## Known limitations

No widgets, icon packs or work profile apps. Pinned shortcuts need this launcher to be the default Home app; while it isn't, they still show (with their saved icon) but can't be opened. Shortcuts pinned to another launcher before switching are not imported.

## Bank balances (Enable Banking)

Below the prayer time, shows one balance row per bank via Enable Banking (PSD2, read-only)
(default: Revolut, Wise). If a bank has more than one account (on Revolut/Wise each currency is a separate account),
they are all shown side by side on the same row (`Wise €310.55 · $45.00`); accounts with a zero balance are hidden.

Tapping a bank row opens a menu (long-pressing it opens the home screen settings):
- **Connect / Reconnect**: opens the bank's consent page if not connected or if the consent has expired.
- **Thresholds**: per-currency color thresholds and hiding balances.
- **Refresh**: refreshes that bank right away.
- **Add account**: pick one of the banks supported by Enable Banking and add it; the consent page opens immediately.
- **Remove**: removes the bank from the home screen, revokes the consent at Enable Banking and deletes its records
  (requires two taps).

If no banks are left, a "+ Add bank account" row appears in their place. Balances refresh automatically at most once
every 6 hours (PSD2 allows 4 fetches per account per day while the user is not present).

One-time setup:

1. Create an account at https://enablebanking.com, then Control Panel → **Applications** → new application:
   - Environment: **Production**
   - Redirect URL: `https://localhost/callback` (it never loads; the launcher intercepts it)
   - Generate the key in the browser and download the `.pem` file.
2. In the application, use **Activate by linking accounts** to link the bank accounts you want to show (the free
   restricted mode only allows accounts linked here; banks you add later from the launcher must also be linked here).
3. Put the `.pem` file at `secrets/enablebanking.pem`, copy `secrets.properties.example` to
   `secrets.properties` and put the application ID in `ENABLE_BANKING_APP_ID`.
   The banks shown on first launch are selected with `ENABLE_BANKING_ASPSPS` (default `Revolut,Wise`).
   Both are in `.gitignore` and never get committed.
4. Rebuild and install; on the home screen, tap each bank's row and grant consent with **Connect**.

When the consent expires (after at most 180 days) the row says "access expired"; re-authorize with **Reconnect** from the menu.
