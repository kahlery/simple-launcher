package com.example.simplelauncher

import android.app.Activity
import android.content.pm.LauncherApps
import android.os.Bundle
import android.util.Log
import android.widget.Toast

/**
 * Receives pin requests (Chrome's "Add to Home screen" / "Install app" for sites that don't get a WebAPK,
 * or any app calling ShortcutManager.requestPinShortcut). Android only sends these to the default home app.
 * The request is accepted right away (the requesting app has already asked the user) and the shortcut is
 * added to the end of the home screen. No UI of its own.
 */
class PinShortcutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launcherApps = getSystemService(LauncherApps::class.java)
        val request = runCatching { launcherApps.getPinItemRequest(intent) }.getOrNull()
        val info = request?.shortcutInfo
        if (request != null && info != null && request.isValid &&
            request.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT
        ) {
            val accepted = runCatching { request.accept() }
                .onFailure { Log.w(TAG, "could not accept pin request", it) }
                .getOrDefault(false)
            if (accepted) {
                AppRepository(applicationContext).addPinned(info)
                AppRepository.onPinnedChanged?.invoke()
                Toast.makeText(this, "Added to home screen", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    private companion object {
        const val TAG = "SimpleLauncher"
    }
}
