package com.aria.stream.utils

/**
 * Keeps one download's displayed total size and progress calm (1.4.4).
 *
 * A DASH download has no single file whose length can be read up front:
 * its total is an estimate, and re-estimating it from every finished
 * segment made the number jump up and down every second while the
 * downloaded bytes grew steadily. This tracker is the shared guard every
 * source passes through before anything is shown or stored:
 *
 * - The first credible total locks and is shown for the whole download.
 *   Later estimates, however different, are ignored.
 * - The lock is corrected at most once, and only when the downloaded
 *   bytes themselves prove it wrong by passing it; then the new
 *   estimate takes over quietly. Past that, the total simply catches up
 *   to what is on disk instead of creeping.
 * - While no total is known the total stays 0, which the rows render as
 *   "جاري حساب الحجم" beside the downloaded bytes, never as a made-up
 *   number.
 * - Progress and downloaded bytes never go backwards.
 */
class DownloadProgressTracker(initialTotal: Long = 0L) {

    data class Display(val progress: Int, val downloadedBytes: Long, val totalBytes: Long)

    private var lockedTotal: Long = initialTotal.coerceAtLeast(0L)
    private var corrected: Boolean = false
    private var maxProgress: Int = 0
    private var maxDownloaded: Long = 0L

    @Synchronized
    fun update(downloadedBytes: Long, candidateTotal: Long, candidateProgress: Int): Display {
        val downloaded = maxOf(maxDownloaded, downloadedBytes.coerceAtLeast(0L))
        maxDownloaded = downloaded

        if (lockedTotal <= 0L && candidateTotal > 0L) {
            lockedTotal = candidateTotal
        }
        if (lockedTotal > 0L && downloaded > lockedTotal) {
            // The bytes on disk proved the locked total wrong. One quiet
            // correction to a fresh estimate that still covers them;
            // after that the total just follows the disk.
            lockedTotal = if (!corrected && candidateTotal > downloaded) {
                corrected = true
                candidateTotal
            } else {
                downloaded
            }
        }

        val rawProgress = if (lockedTotal > 0L) {
            ((downloaded.toDouble() / lockedTotal.toDouble()) * 100).toInt()
        } else {
            candidateProgress
        }
        val progress = maxOf(maxProgress, rawProgress.coerceIn(0, 99))
        maxProgress = progress
        return Display(progress, downloaded, lockedTotal)
    }
}
