@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.aria.stream.data.remote.aniapi

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException
import kotlin.math.min

/**
 * Reads one logical stream through bounded HTTP range requests.
 *
 * The ani-api proxy on Vercel runs as a serverless function with a
 * 60-second ceiling: one open-ended request for a whole episode gets
 * killed mid-playback on a slow connection. Capping every request at
 * [CHUNK_BYTES] and reopening at the next offset presents the extractor
 * with the same continuous stream while no single function invocation
 * has to outlive its ceiling. A chunk that ends early or drops is
 * resumed at the exact byte it reached, not restarted.
 */
class ChunkedProxyDataSource(
    private val upstreamFactory: DataSource.Factory
) : DataSource {

    class Factory(
        private val upstreamFactory: DataSource.Factory
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            ChunkedProxyDataSource(upstreamFactory)
    }

    private var transferListener: TransferListener? = null
    private var spec: DataSpec? = null
    private var upstream: DataSource? = null

    /** Absolute offset of the next byte to deliver. */
    private var nextPosition = 0L

    /** Bytes left in the logical stream, or [C.LENGTH_UNSET]. */
    private var remaining = C.LENGTH_UNSET.toLong()

    /** Bytes left in the current chunk, or [C.LENGTH_UNSET]. */
    private var chunkRemaining = C.LENGTH_UNSET.toLong()

    /** Bytes the current chunk has delivered, for resume decisions. */
    private var chunkBytesRead = 0L

    /** Consecutive chunk failures without a single byte of progress. */
    private var emptyFailures = 0

    override fun addTransferListener(transferListener: TransferListener) {
        this.transferListener = transferListener
        upstream?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        closeUpstream()
        spec = dataSpec
        nextPosition = dataSpec.position
        remaining = dataSpec.length
        emptyFailures = 0
        val chunkLength = openChunk()
        // Report the logical length, not the chunk's: the extractor
        // sizes the stream from this. Content-Range carries the total
        // even when this chunk is only its first slice.
        val total = contentRangeTotal()
        var logical = remaining
        if (total != null) {
            val fromPosition = total - dataSpec.position
            logical = if (logical == C.LENGTH_UNSET.toLong()) {
                fromPosition
            } else {
                min(logical, fromPosition)
            }
        } else if (chunkLength != C.LENGTH_UNSET.toLong() &&
            chunkLength < CHUNK_BYTES
        ) {
            // A short first chunk with no total means the whole stream.
            logical = chunkLength
        }
        if (logical != C.LENGTH_UNSET.toLong()) remaining = logical
        return logical
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            if (upstream == null) {
                try {
                    openChunk()
                } catch (e: HttpDataSource.InvalidResponseCodeException) {
                    // Past the end of a stream whose total was unknown.
                    if (e.responseCode == 416 && nextPosition > 0) {
                        return C.RESULT_END_OF_INPUT
                    }
                    throw e
                }
            }
            val toRead = if (chunkRemaining == C.LENGTH_UNSET.toLong()) {
                length
            } else {
                min(length.toLong(), chunkRemaining).toInt()
            }
            if (toRead == 0) {
                closeUpstream()
                continue
            }
            val bytes = try {
                upstream!!.read(buffer, offset, toRead)
            } catch (e: IOException) {
                // A dropped chunk resumes where it stopped. Only a
                // chunk that never delivers a byte is a real failure,
                // and even that gets one more chance.
                val progressed = chunkBytesRead > 0
                closeUpstream()
                if (progressed) {
                    emptyFailures = 0
                    continue
                }
                if (++emptyFailures <= 1) continue
                throw e
            }
            if (bytes == C.RESULT_END_OF_INPUT) {
                val progressed = chunkBytesRead > 0
                val expectedMore = chunkRemaining > 0 ||
                    remaining == C.LENGTH_UNSET.toLong()
                closeUpstream()
                if (!expectedMore) return C.RESULT_END_OF_INPUT
                // Premature EOF (the function ceiling, a cut socket):
                // reopen at the next byte instead of ending the episode.
                if (progressed) {
                    emptyFailures = 0
                    continue
                }
                if (++emptyFailures <= 1) continue
                return C.RESULT_END_OF_INPUT
            }
            nextPosition += bytes
            chunkBytesRead += bytes
            emptyFailures = 0
            if (remaining != C.LENGTH_UNSET.toLong()) remaining -= bytes
            if (chunkRemaining != C.LENGTH_UNSET.toLong()) {
                chunkRemaining -= bytes
            }
            return bytes
        }
    }

    override fun getUri(): Uri? = upstream?.uri ?: spec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        upstream?.responseHeaders ?: emptyMap()

    override fun close() {
        closeUpstream()
        spec = null
    }

    /** Opens the next bounded range at [nextPosition]. */
    private fun openChunk(): Long {
        val base = spec ?: throw IOException("open() was not called")
        val chunkLength = if (remaining == C.LENGTH_UNSET.toLong()) {
            CHUNK_BYTES
        } else {
            min(CHUNK_BYTES, remaining)
        }
        val chunkSpec = DataSpec.Builder()
            .setUri(base.uri)
            .setPosition(nextPosition)
            .setLength(chunkLength)
            .setKey(base.key)
            .setFlags(base.flags)
            .setHttpRequestHeaders(base.httpRequestHeaders)
            .setHttpMethod(base.httpMethod)
            .setHttpBody(base.httpBody)
            .build()
        val source = upstreamFactory.createDataSource()
        transferListener?.let { source.addTransferListener(it) }
        upstream = source
        chunkBytesRead = 0
        val opened = source.open(chunkSpec)
        chunkRemaining = if (opened == C.LENGTH_UNSET.toLong()) {
            chunkLength
        } else {
            min(opened, chunkLength)
        }
        return opened
    }

    private fun contentRangeTotal(): Long? {
        val headers = upstream?.responseHeaders ?: return null
        val value = headers.entries
            .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
            ?.value?.firstOrNull() ?: return null
        return value.substringAfterLast('/', "").toLongOrNull()
    }

    private fun closeUpstream() {
        try {
            upstream?.close()
        } catch (_: IOException) {
            // Closing a dead chunk must not mask the read that follows.
        }
        upstream = null
        chunkRemaining = C.LENGTH_UNSET.toLong()
    }

    private companion object {
        /** 4 MiB: seconds of 720p, far inside the function ceiling. */
        const val CHUNK_BYTES = 4L * 1024 * 1024
    }
}
