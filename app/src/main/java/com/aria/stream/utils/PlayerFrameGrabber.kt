package com.aria.stream.utils

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Copies the frame the player is showing right now.
 *
 * A downloaded DASH episode is an .mpd plus separate chunks, so nothing can open
 * it as a video file and read a frame at a time offset — which is why the old
 * preview stayed empty. The player itself already holds the decoded picture, so
 * the frame is copied straight off its surface instead.
 */
object PlayerFrameGrabber {

    private const val TARGET_WIDTH = 320
    private const val TIMEOUT_MS = 900L

    suspend fun grab(surfaceView: SurfaceView?): Bitmap? {
        if (surfaceView == null) return null
        return withContext(Dispatchers.Default) {
            val width = surfaceView.width
            val height = surfaceView.height
            if (width <= 0 || height <= 0) return@withContext null
            val full = try {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            } catch (_: Throwable) {
                return@withContext null
            }
            val latch = CountDownLatch(1)
            var ok = false
            withContext(Dispatchers.Main) {
                try {
                    PixelCopy.request(
                        surfaceView,
                        full,
                        { result -> ok = result == PixelCopy.SUCCESS; latch.countDown() },
                        Handler(Looper.getMainLooper())
                    )
                } catch (_: Throwable) {
                    latch.countDown()
                }
            }
            val finished = try {
                latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                false
            }
            if (!finished || !ok) {
                full.recycle()
                return@withContext null
            }
            if (width <= TARGET_WIDTH) {
                full
            } else {
                val scaledHeight = (height * TARGET_WIDTH / width).coerceAtLeast(1)
                Bitmap.createScaledBitmap(full, TARGET_WIDTH, scaledHeight, true)
                    .also { if (it !== full) full.recycle() }
            }
        }
    }
}
