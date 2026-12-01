/* SPDX-License-Identifier: MIT
 * Copyright (C) 2026 Jigokuraku01
 */
package org.sovagrid.android

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Offline xterm.js screen. SSH credentials and host key verification never enter this WebView. */
class TerminalSurface(
    context: Context,
    private val onInput: (String) -> Unit,
    private val onResize: (Int, Int) -> Unit,
    private val onReady: () -> Unit,
    private val onFailure: () -> Unit
) : WebView(context) {
    private val closed = AtomicBoolean(false)
    private val scheduled = AtomicBoolean(false)
    private val output = ArrayBlockingQueue<String>(128)
    private var pageReady = false
    private var writeInFlight = false
    private var loadFailed = false
    @Volatile private var inputEpoch = 0L
    @Volatile private var inputEnabled = false
    private var nativeInput: TerminalInput? = null
    private var applicationCursor = false
    private val readyTimeout = Runnable { if (!pageReady) failLoading() }

    val isReady: Boolean get() = pageReady && !loadFailed && !closed.get()

    init {
        setBackgroundColor(if (AppTheme.isDark(context)) Color.rgb(16, 28, 43) else Color.rgb(245, 248, 252))
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        val assets = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.blockNetworkLoads = true
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val uri = request.url
                return if (uri.scheme == "https" && uri.host == "appassets.androidplatform.net" &&
                    uri.encodedPath?.startsWith("/assets/terminal/") == true) {
                    assets.shouldInterceptRequest(uri)
                } else {
                    WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                failLoading()
                return true
            }
        }
        addJavascriptInterface(Bridge(), "AndroidTerminal")
        loadUrl("https://appassets.androidplatform.net/assets/terminal/index.html")
        postDelayed(readyTimeout, 15000)
    }

    fun setInputEnabled(enabled: Boolean) {
        if (enabled == inputEnabled) return
        inputEnabled = enabled
        inputEpoch++
        val epoch = inputEpoch
        nativeInput = if (enabled) TerminalInput(this,
            { inputEnabled && inputEpoch == epoch && isReady }, onInput, { applicationCursor }) else null
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).restartInput(this)
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val input = nativeInput ?: return null
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
            EditorInfo.IME_ACTION_NONE
        outAttrs.initialSelStart = 0
        outAttrs.initialSelEnd = 0
        return input.connection()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handled = super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP && inputEnabled) focusTerminal()
        return handled
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        nativeInput?.key(event) == true || super.dispatchKeyEvent(event)

    private fun failLoading() {
        if (closed.get() || loadFailed) return
        loadFailed = true
        pageReady = false
        removeCallbacks(readyTimeout)
        onFailure()
    }

    /** Backpressure keeps a fast command from filling the Android UI queue. */
    fun enqueueFromReader(text: String) {
        while (!closed.get()) {
            try {
                if (output.offer(text, 250, TimeUnit.MILLISECONDS)) {
                    scheduleDrain()
                    return
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    fun writeLocal(text: String) {
        if (closed.get()) return
        if (output.offer(text)) scheduleDrain()
    }

    fun paste(text: String) {
        if (!inputEnabled || !isReady || text.length > 16_384) return
        evaluateJavascript("window.sovaPaste(${JSONObject.quote(text)})", null)
    }

    fun focusTerminal() {
        if (!inputEnabled || !isReady) return
        requestFocus()
        evaluateJavascript("window.sovaFocus()") {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun scheduleDrain() {
        if (scheduled.compareAndSet(false, true)) {
            post {
                scheduled.set(false)
                drain()
            }
        }
    }

    private fun drain() {
        if (closed.get() || !pageReady || writeInFlight) return
        val chunk = output.poll() ?: return
        writeInFlight = true
        evaluateJavascript("window.sovaWrite(${JSONObject.quote(chunk)})", null)
    }

    fun closeSurface() {
        if (!closed.compareAndSet(false, true)) return
        setInputEnabled(false)
        removeCallbacks(readyTimeout)
        output.clear()
        removeJavascriptInterface("AndroidTerminal")
        stopLoading()
        (parent as? ViewGroup)?.removeView(this)
        destroy()
    }

    private inner class Bridge {
        @JavascriptInterface fun ready(columns: Int, rows: Int) {
            post {
                if (closed.get()) return@post
                if (loadFailed) return@post
                removeCallbacks(readyTimeout)
                pageReady = true
                evaluateJavascript("window.sovaTheme(${AppTheme.isDark(context)})", null)
                contentDescription = "SSH-терминал: $columns столбцов, $rows строк"
                if (columns in 2..500 && rows in 2..300) onResize(columns, rows)
                onReady()
                drain()
            }
        }

        @JavascriptInterface fun failed() { post { failLoading() } }

        @JavascriptInterface fun resize(columns: Int, rows: Int) {
            post {
                if (!closed.get() && columns in 2..500 && rows in 2..300) {
                    contentDescription = "SSH-терминал: $columns столбцов, $rows строк"
                    onResize(columns, rows)
                }
            }
        }

        @JavascriptInterface fun cursorMode(application: Boolean) {
            post { if (!closed.get()) applicationCursor = application }
        }

        @JavascriptInterface fun input(data: String) {
            if (data.length > 32_768) return
            val epoch = inputEpoch
            post { if (inputEnabled && inputEpoch == epoch && isReady) onInput(data) }
        }

        @JavascriptInterface fun drained() {
            post {
                if (closed.get()) return@post
                writeInFlight = false
                drain()
            }
        }
    }
}
