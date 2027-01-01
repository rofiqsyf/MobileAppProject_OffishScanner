package com.offish.app.engine.word

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.print.OffishPdfPrinter
import android.print.PrintAttributes
import android.util.Base64
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.offish.app.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.ceil

/**
 * High-fidelity 100% offline Word (.docx) -> Vector PDF engine powered by Android's built-in
 * Chromium Blink/Skia engine + `docx-preview` + bundled MS Office metric-compatible TrueType fonts.
 *
 * Hardened against renderer OOM (`onRenderProcessGone`), asset/JS load failures, coroutine
 * cancellation during `postDelayed` / `PrintDocumentAdapter` execution, and sub-pixel pagination drift.
 */
internal object WebViewDocxToPdfEngine {

    private const val CHUNK_BYTES = 256 * 1024
    private const val TIMEOUT_MS = 35_000L
    private val wholeDocDrawEnabled = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun convertBlocking(
        context: Context,
        docxFile: File,
        outputPdfFile: File,
        onProgress: ((Int) -> Unit)? = null
    ): WordToPdfResult? {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return null
        }
        if (!docxFile.exists() || docxFile.length() <= 0L || docxFile.length() > 30L * 1024L * 1024L) {
            return null
        }
        return try {
            runBlocking {
                withTimeoutOrNull(TIMEOUT_MS) {
                    convertSuspend(context.applicationContext, docxFile, outputPdfFile, onProgress)
                }
            }
        } catch (_: Throwable) {
            try { if (outputPdfFile.exists() && outputPdfFile.length() == 0L) outputPdfFile.delete() } catch (_: Throwable) { }
            null
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun convertSuspend(
        appContext: Context,
        docxFile: File,
        outputPdfFile: File,
        onProgress: ((Int) -> Unit)?
    ): WordToPdfResult? {
        var rawBytes: ByteArray? = withContext(Dispatchers.IO) { docxFile.readBytes() }
        if (rawBytes == null || rawBytes.isEmpty()) return null
        onProgress?.invoke(18)

        var webViewRef: WebView? = null
        val printCancelSignal = CancellationSignal()
        var pendingPrintRunnable: Runnable? = null

        try {
            // Phase 1: Create offscreen WebView, load local offline template, and render .docx DOM
            val pageSizePt: Pair<Float, Float>? = withContext(Dispatchers.Main) {
                if (wholeDocDrawEnabled.compareAndSet(false, true)) {
                    try { WebView.enableSlowWholeDocumentDraw() } catch (_: Throwable) { }
                }

                val wv = WebView(appContext)
                webViewRef = wv

                wv.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                wv.settings.apply {
                    javaScriptEnabled = true
                    allowFileAccess = true
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = true
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    allowContentAccess = false
                    blockNetworkLoads = true
                    blockNetworkImage = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    domStorageEnabled = false
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        safeBrowsingEnabled = false
                    }
                }

                val widthSpec = View.MeasureSpec.makeMeasureSpec(794, View.MeasureSpec.EXACTLY)
                val heightSpec = View.MeasureSpec.makeMeasureSpec(1123, View.MeasureSpec.EXACTLY)
                wv.measure(widthSpec, heightSpec)
                wv.layout(0, 0, 794, 1123)

                suspendCancellableCoroutine<Pair<Float, Float>?> { cont ->
                    val completed = AtomicBoolean(false)
                    fun finishPhase1(result: Pair<Float, Float>?) {
                        if (completed.compareAndSet(false, true) && cont.isActive) {
                            cont.resume(result)
                        }
                    }

                    val bridge = object {
                        @JavascriptInterface
                        fun onRendered(widthPt: Float, heightPt: Float) {
                            val safeW = widthPt.takeIf { it in 144f..2000f } ?: 595.3f
                            val safeH = heightPt.takeIf { it in 144f..3000f } ?: 841.9f
                            finishPhase1(safeW to safeH)
                        }

                        @JavascriptInterface
                        fun onRenderError(error: String?) {
                            finishPhase1(null)
                        }
                    }

                    val feedStarted = AtomicBoolean(false)
                    wv.addJavascriptInterface(bridge, "OffishBridge")
                    wv.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            // Ignore duplicate or non-target onPageFinished callbacks once feeding has started
                            if (!feedStarted.compareAndSet(false, true)) return
                            val bytesToFeed = rawBytes
                            rawBytes = null // Release Kotlin heap reference immediately after feeding
                            if (view == null || completed.get() || bytesToFeed == null) {
                                finishPhase1(null)
                                return
                            }
                            onProgress?.invoke(38)
                            feedChunksAndTriggerRender(view, bytesToFeed) {
                                finishPhase1(null)
                            }
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            if (request == null || request.isForMainFrame) {
                                finishPhase1(null)
                            }
                        }

                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: RenderProcessGoneDetail?
                        ): Boolean {
                            // Returning true prevents Android OS from killing our app on renderer OOM!
                            webViewRef = null
                            try { view?.destroy() } catch (_: Throwable) { }
                            finishPhase1(null)
                            return true
                        }
                    }

                    wv.loadUrl("file:///android_asset/docx_engine/docx_renderer.html")
                }
            }
            rawBytes = null
            if (pageSizePt == null) return null

            onProgress?.invoke(72)

            // Phase 2: Headless silent vector PDF export via PrintDocumentAdapter
            val printedOk = withContext(Dispatchers.Main) {
                val wv = webViewRef ?: return@withContext false
                val (wPt, hPt) = pageSizePt
                // Use ceil so MediaSize in mils is never 0.004pt shorter than CSS section height
                val wMils = ceil((wPt / 72.0) * 1000.0).toInt().coerceIn(2000, 30000)
                val hMils = ceil((hPt / 72.0) * 1000.0).toInt().coerceIn(2000, 40000)
                val isPortrait = hMils >= wMils
                val mediaSize = if (isPortrait) {
                    PrintAttributes.MediaSize("OFFISH_DOCX", "DOCX", wMils, hMils)
                } else {
                    PrintAttributes.MediaSize("OFFISH_DOCX_LAND", "DOCX_LAND", hMils, wMils).asLandscape()
                }

                val attrs = PrintAttributes.Builder()
                    .setMediaSize(mediaSize)
                    .setResolution(PrintAttributes.Resolution("offish_pdf", "Offish Vector PDF", 300, 300))
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build()

                suspendCancellableCoroutine<Boolean> { cont ->
                    val finished = AtomicBoolean(false)
                    val runnable = Runnable {
                        if (!cont.isActive || finished.get() || printCancelSignal.isCanceled) return@Runnable
                        val activeWv = webViewRef ?: run {
                            if (finished.compareAndSet(false, true) && cont.isActive) cont.resume(false)
                            return@Runnable
                        }
                        try {
                            val adapter = activeWv.createPrintDocumentAdapter("Offish_${docxFile.nameWithoutExtension}")
                            OffishPdfPrinter.printToPdf(
                                adapter = adapter,
                                attributes = attrs,
                                outputFile = outputPdfFile,
                                cancellationSignal = printCancelSignal,
                                callback = object : OffishPdfPrinter.Callback {
                                    override fun onSuccess(outputFile: File) {
                                        if (finished.compareAndSet(false, true) && cont.isActive) {
                                            cont.resume(true)
                                        }
                                    }

                                    override fun onError(message: String) {
                                        if (finished.compareAndSet(false, true) && cont.isActive) {
                                            cont.resume(false)
                                        }
                                    }
                                }
                            )
                        } catch (_: Throwable) {
                            if (finished.compareAndSet(false, true) && cont.isActive) {
                                cont.resume(false)
                            }
                        }
                    }
                    pendingPrintRunnable = runnable
                    cont.invokeOnCancellation {
                        mainHandler.removeCallbacks(runnable)
                        try { printCancelSignal.cancel() } catch (_: Throwable) { }
                    }
                    mainHandler.postDelayed(runnable, 40L)
                }
            }

            if (!printedOk) {
                try { if (outputPdfFile.exists()) outputPdfFile.delete() } catch (_: Throwable) { }
                return null
            }

            val verifiedPageCount = withContext(Dispatchers.IO) {
                if (!outputPdfFile.exists() || outputPdfFile.length() < 128L) 0
                else FileUtils.getPdfPageCount(outputPdfFile)
            }
            if (verifiedPageCount <= 0) {
                try { outputPdfFile.delete() } catch (_: Throwable) { }
                return null
            }

            onProgress?.invoke(100)
            return WordToPdfResult(
                outputFile = outputPdfFile,
                pageCount = verifiedPageCount,
                warnings = emptyList()
            )
        } finally {
            try { printCancelSignal.cancel() } catch (_: Throwable) { }
            withContext(NonCancellable + Dispatchers.Main) {
                pendingPrintRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingPrintRunnable = null
                webViewRef?.let { wv ->
                    try {
                        wv.stopLoading()
                        wv.removeJavascriptInterface("OffishBridge")
                        wv.webViewClient = WebViewClient()
                        wv.loadUrl("about:blank")
                        wv.destroy()
                    } catch (_: Throwable) { }
                }
                webViewRef = null
            }
        }
    }

    private fun feedChunksAndTriggerRender(
        webView: WebView,
        bytes: ByteArray,
        onError: () -> Unit
    ) {
        try {
            webView.evaluateJavascript("typeof window.offishResetChunks === 'function' ? (window.offishResetChunks(), 'OK') : 'ERR'") { initRes ->
                if (initRes != "\"OK\"") {
                    onError()
                    return@evaluateJavascript
                }
                try {
                    var offset = 0
                    while (offset < bytes.size) {
                        val end = minOf(offset + CHUNK_BYTES, bytes.size)
                        val slice = bytes.copyOfRange(offset, end)
                        val b64 = Base64.encodeToString(slice, Base64.NO_WRAP)
                        webView.evaluateJavascript("window.offishAppendChunk('$b64');", null)
                        offset = end
                    }
                    webView.evaluateJavascript(
                        "typeof window.offishRenderDocx === 'function' ? (window.offishRenderDocx(), 'OK') : 'ERR'"
                    ) { renderRes ->
                        if (renderRes != "\"OK\"") {
                            onError()
                        }
                    }
                } catch (_: Throwable) {
                    onError()
                }
            }
        } catch (_: Throwable) {
            onError()
        }
    }
}
