package com.aria.stream

import com.aria.stream.data.local.PlaybackPositionStore
import org.junit.Assert.assertEquals
import org.junit.Test

/** A finished work restarts instead of resuming inside its own tail. */
class PlaybackPositionStoreTest {

    @Test
    fun positionInsideLastFiveSecondsRestarts() {
        assertEquals(0L, PlaybackPositionStore.resumePositionMs(3_596_000L, 3_600_000L))
        assertEquals(0L, PlaybackPositionStore.resumePositionMs(3_600_000L, 3_600_000L))
        assertEquals(0L, PlaybackPositionStore.resumePositionMs(3_700_000L, 3_600_000L))
    }

    @Test
    fun positionPastNinetyFivePercentRestarts() {
        // 96% of a long film is still minutes from the end; finished.
        assertEquals(0L, PlaybackPositionStore.resumePositionMs(3_456_000L, 3_600_000L))
        assertEquals(0L, PlaybackPositionStore.resumePositionMs(3_420_000L, 3_600_000L))
    }

    @Test
    fun ordinaryPositionResumesWhereItStopped() {
        assertEquals(1_800_000L, PlaybackPositionStore.resumePositionMs(1_800_000L, 3_600_000L))
        assertEquals(3_419_000L, PlaybackPositionStore.resumePositionMs(3_419_000L, 3_600_000L))
    }

    @Test
    fun unknownDurationKeepsThePosition() {
        assertEquals(50_000L, PlaybackPositionStore.resumePositionMs(50_000L, 0L))
        assertEquals(50_000L, PlaybackPositionStore.resumePositionMs(50_000L, -1L))
        assertEquals(0L, PlaybackPositionStore.resumePositionMs(0L, 3_600_000L))
        assertEquals(0L, PlaybackPositionStore.resumePositionMs(-5L, 3_600_000L))
    }
}
