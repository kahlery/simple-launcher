package com.example.simplelauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Shows the bank's consent page. After consent, the bank navigates to the registered redirect URL;
 * that URL is intercepted before it ever loads and the session is set up here.
 *
 * Runs in its own task: when the bank asks for consent in its own app, the page stays open even if
 * the user goes back to the home screen, and completes in the background once consent arrives.
 */
class BankAuthActivity : Activity() {

    private val scope = MainScope()
    private var done = false
    private var bank = ""
    private var redirect = ""
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIntent(intent)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (redirect.isNotEmpty() && url.toString().startsWith(redirect)) {
                    complete(url)
                    return true
                }
                // If the bank wants consent in its own app (intent://, n26:// etc.), open that.
                if (url.scheme != "http" && url.scheme != "https") {
                    runCatching {
                        startActivity(
                            if (url.scheme == "intent") Intent.parseUri(url.toString(), Intent.URI_INTENT_SCHEME)
                            else Intent(Intent.ACTION_VIEW, url),
                        )
                    }
                    return true
                }
                return false
            }
        }
        setContentView(web)
        if (savedInstanceState == null) web.loadUrl(intent.getStringExtra(EXTRA_URL).orEmpty())
    }

    /** If another bank is connected while the page is open, switch to its consent on the same screen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val url = intent.getStringExtra(EXTRA_URL) ?: return
        setIntent(intent)
        readIntent(intent)
        done = false
        web.loadUrl(url)
    }

    private fun readIntent(intent: Intent) {
        bank = intent.getStringExtra(EXTRA_BANK).orEmpty()
        redirect = intent.getStringExtra(EXTRA_REDIRECT).orEmpty()
        pending = bank
    }

    private fun complete(url: Uri) {
        if (done) return
        done = true
        val bank = bank
        val code = url.getQueryParameter("code")
        if (code == null) {
            Log.w(TAG, "$bank consent returned without a code: ${url.getQueryParameter("error")}")
            finish()
            return
        }
        scope.launch {
            try {
                BankRepository(applicationContext, bank).completeAuth(code, url.getQueryParameter("state"))
            } catch (e: Exception) {
                Log.w(TAG, "$bank session could not be opened", e)
            }
            // Return to the home screen; the launcher fetches the balance once it sees the session.
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName))
            finish()
        }
    }

    override fun onDestroy() {
        if (pending == bank) pending = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SimpleLauncher"
        private const val EXTRA_URL = "url"
        private const val EXTRA_REDIRECT = "redirect"
        private const val EXTRA_BANK = "bank"

        /** The bank whose consent page is open; for the same bank it is brought to front instead of opening a new one. */
        var pending: String? = null
            private set

        fun intent(context: Context, bank: String, url: String, redirect: String) =
            resume(context)
                .putExtra(EXTRA_BANK, bank)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_REDIRECT, redirect)

        fun resume(context: Context) =
            Intent(context, BankAuthActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
