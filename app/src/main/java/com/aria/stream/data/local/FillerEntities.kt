package com.aria.stream.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One episode of an anime, classified by animefillerlist.com. The episode number
 * is absolute across the whole series, which is how that site numbers them.
 */
@Entity(tableName = "filler_episodes", primaryKeys = ["tmdbId", "absoluteEpisode"])
data class FillerEpisodeEntity(
    val tmdbId: Int,
    val absoluteEpisode: Int,
    val kind: String
)

/**
 * One row per show the app has looked up, including the shows that site does not
 * track (slug is empty then). It exists so a show is asked about once and a show
 * with no data keeps looking exactly like it did before.
 */
@Entity(tableName = "filler_shows")
data class FillerShowEntity(
    @PrimaryKey val tmdbId: Int,
    val slug: String,
    val fetchedAt: Long
)
