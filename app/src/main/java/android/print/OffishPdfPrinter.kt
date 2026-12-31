package android.print

import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Headless silent PrintDocumentAdapter driver for exporting rendered WebView DOM directly
 * to a local PDF file without opening Android's interactive system Print Dialog.
 *
 * Propagates external [CancellationSignal]s, guarantees single-shot callback & `onFinish()`
 * execution, and cleans up partial 0-byte files on failure or cancellation.
 */
object OffishPdfPrinter {

    interface Callback {
        fun onSuccess(outputFile: File)
        fun onError(message: String)
    }

    fun printToPdf(
        adapter: PrintDocumentAdapter,
        attributes: PrintAttributes,
        outputFile: File,
        cancellationSignal: CancellationSignal = CancellationSignal(),
        callback: Callback
    ) {
        val terminated = AtomicBoolean(false)

        fun failAndCleanup(msg: String) {
            if (terminated.compareAndSet(false, true)) {
                safeFinish(adapter)
                try { if (outputFile.exists()) outputFile.delete() } catch (_: Throwable) { }
                callback.onError(msg)
            }
        }

        if (cancellationSignal.isCanceled) {
            failAndCleanup("Pencetakan PDF dibatalkan sebelum dimulai.")
            return
        }

        try {
            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) {
                outputFile.delete()
            }
            outputFile.createNewFile()

            adapter.onStart()
            adapter.onLayout(
                null,
                attributes,
                cancellationSignal,
                object : PrintDocumentAdapter.LayoutResultCallback() {
                    override fun onLayoutFinished(info: PrintDocumentInfo?, changed: Boolean) {
                        if (cancellationSignal.isCanceled || terminated.get()) {
                            failAndCleanup("Penyusunan halaman PDF dibatalkan.")
                            return
                        }
                        writeDocument(adapter, outputFile, cancellationSignal, terminated, ::failAndCleanup, callback)
                    }

                    override fun onLayoutFailed(error: CharSequence?) {
                        failAndCleanup(error?.toString() ?: "Gagal menyusun tata letak halaman PDF.")
                    }

                    override fun onLayoutCancelled() {
                        failAndCleanup("Penyusunan halaman PDF dibatalkan.")
                    }
                },
                null
            )
        } catch (t: Throwable) {
            failAndCleanup(t.message ?: "Kesalahan saat menyiapkan pencetak PDF.")
        }
    }

    private fun writeDocument(
        adapter: PrintDocumentAdapter,
        outputFile: File,
        cancellationSignal: CancellationSignal,
        terminated: AtomicBoolean,
        failAndCleanup: (String) -> Unit,
        callback: Callback
    ) {
        val pfd: ParcelFileDescriptor = try {
            ParcelFileDescriptor.open(
                outputFile,
                ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE or
                    ParcelFileDescriptor.MODE_READ_WRITE
            )
        } catch (t: Throwable) {
            failAndCleanup(t.message ?: "Gagal membuka berkas keluaran PDF.")
            return
        }

        try {
            adapter.onWrite(
                arrayOf(PageRange.ALL_PAGES),
                pfd,
                cancellationSignal,
                object : PrintDocumentAdapter.WriteResultCallback() {
                    override fun onWriteFinished(pages: Array<out PageRange>?) {
                        closeQuietly(pfd)
                        if (cancellationSignal.isCanceled) {
                            failAndCleanup("Penulisan berkas PDF dibatalkan.")
                        } else if (terminated.compareAndSet(false, true)) {
                            safeFinish(adapter)
                            callback.onSuccess(outputFile)
                        }
                    }

                    override fun onWriteFailed(error: CharSequence?) {
                        closeQuietly(pfd)
                        failAndCleanup(error?.toString() ?: "Gagal menulis aliran berkas PDF.")
                    }

                    override fun onWriteCancelled() {
                        closeQuietly(pfd)
                        failAndCleanup("Penulisan berkas PDF dibatalkan.")
                    }
                }
            )
        } catch (t: Throwable) {
            closeQuietly(pfd)
            failAndCleanup(t.message ?: "Kesalahan saat menulis PDF.")
        }
    }

    private fun closeQuietly(pfd: ParcelFileDescriptor) {
        try { pfd.close() } catch (_: Throwable) { }
    }

    private fun safeFinish(adapter: PrintDocumentAdapter) {
        try { adapter.onFinish() } catch (_: Throwable) { }
    }
}
