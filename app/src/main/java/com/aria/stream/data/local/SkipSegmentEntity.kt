package com.aria.stream.data.local

import androidx.room.Entity

/**
 * The opening, recap and credits of one episode, kept on the device so a
 * downloaded episode can be skipped with no network at all. A film stores
 * season 0 / episode 0.
 */
@Entity(tableName = "skip_segments", primaryKeys = ["tmdbId", "season", "episode"])
data class SkipSegmentEntity(
    val tmdbId: Int,
    val season: Int,
    val episode: Int,
    val introStart: Long?,
    val introEnd: Long?,
    val recapStart: Long?,
    val recapEnd: Long?,
    val creditsStart: Long?,
    val creditsEnd: Long?,
    val fetchedAt: Long
)
