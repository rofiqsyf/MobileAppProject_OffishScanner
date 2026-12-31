package com.offish.app.engine.cv

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

/**
 * High-throughput multi-core row-strip execution engine for 12MP+ document image processing.
 *
 * Hardened with:
 * - Worker-thread re-entrancy guard (prevents nested pool starvation/deadlock)
 * - Uninterruptible worker latch drain before re-asserting `Thread.interrupt()` so zero background
 *   bitmap/buffer writes remain in flight if the calling thread is interrupted.
 */
internal object ParallelPixelEngine {

    private const val WORKER_PREFIX = "OffishPixelWorker-"
    val workerCount: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)

    private val threadCounter = AtomicInteger(1)

    private val executor = Executors.newFixedThreadPool(workerCount - 1) { runnable ->
        Thread(runnable, "$WORKER_PREFIX${threadCounter.getAndIncrement()}").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY
        }
    }

    fun runRowStrips(
        startRow: Int,
        endRowExclusive: Int,
        minRowsPerStrip: Int = 48,
        action: (yStart: Int, yEnd: Int) -> Unit
    ) {
        val totalRows = endRowExclusive - startRow
        if (totalRows <= 0) return

        // Re-entrancy guard: if already on a pixel worker thread, execute inline
        if (Thread.currentThread().name.startsWith(WORKER_PREFIX)) {
            action(startRow, endRowExclusive)
            return
        }

        val maxStrips = totalRows / minRowsPerStrip.coerceAtLeast(1)
        val stripCount = min(workerCount, maxStrips)
        if (stripCount <= 1) {
            action(startRow, endRowExclusive)
            return
        }

        val rowsPerStrip = (totalRows + stripCount - 1) / stripCount
        val latch = CountDownLatch(stripCount - 1)
        val errorRef = AtomicReference<Throwable?>(null)

        for (s in 0 until stripCount - 1) {
            val y0 = startRow + s * rowsPerStrip
            val y1 = min(y0 + rowsPerStrip, endRowExclusive)
            if (y0 >= y1) {
                latch.countDown()
                continue
            }
            try {
                executor.execute {
                    try {
                        action(y0, y1)
                    } catch (t: Throwable) {
                        errorRef.compareAndSet(null, t)
                    } finally {
                        latch.countDown()
                    }
                }
            } catch (t: Throwable) {
                errorRef.compareAndSet(null, t)
                latch.countDown()
            }
        }

        val lastY0 = startRow + (stripCount - 1) * rowsPerStrip
        if (lastY0 < endRowExclusive) {
            try {
                action(lastY0, endRowExclusive)
            } catch (t: Throwable) {
                errorRef.compareAndSet(null, t)
            }
        }

        // Drain all workers uninterruptibly so no worker mutates shared buffers/bitmaps after exit
        var interrupted = false
        while (true) {
            try {
                latch.await()
                break
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt()
            throw InterruptedException("ParallelPixelEngine interrupted after draining active workers.")
        }

        errorRef.get()?.let { throw it }
    }
}
