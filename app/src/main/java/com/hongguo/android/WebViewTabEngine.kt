// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import com.hongguo.api.playback.UpstreamVideoTab
import com.hongguo.api.util.Json
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One isolated, never-attached WebView per evaluation. All waits and asset reads are off the UI thread. */
internal class WebViewTabEngine(private val context: Context) : UpstreamVideoTab.Engine {
    private val main = Handler(Looper.getMainLooper())
    private val script by lazy {
        context.assets.open("UpstreamVideoTab.js").bufferedReader().use { it.readText() }
    }

    override fun evaluate(arguments: String, deadlineNanos: Long): String? {
        if (Looper.myLooper() == main.looper) return null
        val code = """
            (function() {
              try {
                globalThis.__hgTabRandom = n => hgBytes.random(n);
                globalThis.__hgTabMD5 = s => hgBytes.md5(s);
                $script
                return globalThis.hgUpstreamVideoTab.apply(null, $arguments);
              } catch (_) { return ""; }
            })()
        """
        if (System.nanoTime() >= deadlineNanos || Thread.currentThread().isInterrupted) return null
        val done = CountDownLatch(1)
        val closed = AtomicBoolean(false)
        var output: String? = null
        var view: WebView? = null // Only accessed on the main thread.
        val launch = Runnable {
            if (closed.get() || System.nanoTime() >= deadlineNanos) return@Runnable
            try {
                val browser = WebView(context)
                view = browser
                if (closed.get()) return@Runnable
                evaluateLocal(browser, code, closed) { result ->
                    if (!closed.get()) {
                        output = result
                        done.countDown()
                    }
                }
            } catch (_: Exception) {
                done.countDown()
            } catch (_: LinkageError) {
                done.countDown()
            }
        }
        if (!main.post(launch)) return null
        try {
            if (!done.await(deadlineNanos - System.nanoTime(), TimeUnit.NANOSECONDS)) return null
            val value = output ?: return null
            return if (value.length <= 65536) Json.parse(value) as? String else null
        } finally {
            closed.set(true)
            main.removeCallbacks(launch)
            main.post { view?.destroy() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun evaluateLocal(view: WebView, code: String, closed: AtomicBoolean, finish: (String?) -> Unit) {
        with(view.settings) {
            blockNetworkLoads = true
            blockNetworkImage = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            setGeolocationEnabled(false)
            javaScriptEnabled = true
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage?) = true
        }
        view.webViewClient = object : WebViewClient() {
            private var started = false
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                finish(null)
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (started || closed.get()) return
                started = true
                try {
                    view.evaluateJavascript(code, finish)
                } catch (_: Exception) {
                    finish(null)
                }
            }
        }
        view.addJavascriptInterface(Bytes(), "hgBytes")
        // An opaque origin activates the two bridge methods without loading a file or remote page.
        val blank = """<meta http-equiv="Content-Security-Policy" content="default-src 'none'; base-uri 'none'; form-action 'none'">"""
        view.loadDataWithBaseURL(null, blank, "text/html", "UTF-8", null)
    }

    @Keep
    internal class Bytes {
        private val generator by lazy { SecureRandom() }

        @JavascriptInterface
        fun random(count: Int): String {
            if (count !in 1..4096) return ""
            return Base64.getEncoder().encodeToString(ByteArray(count).also(generator::nextBytes))
        }

        @JavascriptInterface
        fun md5(data: String?): String {
            if (data == null || data.length > 87384) return ""
            val bytes = try { Base64.getDecoder().decode(data) } catch (_: IllegalArgumentException) { return "" }
            if (bytes.size > 65536) return ""
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("MD5").digest(bytes))
        }
    }
}
