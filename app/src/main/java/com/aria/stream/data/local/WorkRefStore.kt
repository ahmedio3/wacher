package com.aria.stream.data.local

import android.content.Context
import com.aria.stream.utils.CrashReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Durable description of one work (title), keyed by its parent id.
 *
 * Extension and MAL works have no page the app can reopen from the id
 * alone: an `ext_<hash>` parent id says nothing about which provider
 * or detail url it came from, and a MAL work needs the provider that
 * last played it. This store keeps that description — never stream
 * links, which expire — so lists, history, statistics and a player
 * reopened after process death can find their way back to the work
 * and re-resolve fresh links through the same provider.
 */
object WorkRefStore {

    private val _refs = MutableStateFlow<Map<String, WorkRefEntity>>(emptyMap())
    val refs: StateFlow<Map<String, WorkRefEntity>> = _refs.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    /** The saved description for [parentId], or null when none was kept. */
    suspend fun get(context: Context, parentId: String): WorkRefEntity? {
        if (parentId.isBlank()) return null
        _refs.value[parentId]?.let { return it }
        val row = try {
            MovieDatabase.getDatabase(context).localDataDao.workRef(parentId)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException
            ) throw e
            CrashReporter.nonFatal(e, "work ref read")
            null
        }
        if (row != null) _refs.value = _refs.value + (parentId to row)
        return row
    }

    /**
     * Merges [ref] over whatever is already saved: a non-blank field
     * wins, a blank one keeps the older value. A detail-page load
     * (provider + url) and a later playback (last provider + episode)
     * each write only what they know, and neither erases the other.
     */
    suspend fun put(context: Context, ref: WorkRefEntity) {
        if (ref.parentId.isBlank()) return
        mutex.withLock {
            val dao = MovieDatabase.getDatabase(context).localDataDao
            val existing = _refs.value[ref.parentId] ?: dao.workRef(ref.parentId)
            val merged = merge(existing, ref)
            dao.upsertWorkRef(merged)
            _refs.value = _refs.value + (merged.parentId to merged)
        }
    }

    /** Fire-and-forget [put] for UI call sites that must not wait on Room. */
    fun putAsync(context: Context, ref: WorkRefEntity) {
        if (ref.parentId.isBlank()) return
        val app = context.applicationContext
        scope.launch {
            try {
                put(app, ref)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException
                ) throw e
                CrashReporter.nonFatal(e, "work ref write")
            }
        }
    }

    internal fun merge(existing: WorkRefEntity?, incoming: WorkRefEntity): WorkRefEntity {
        if (existing == null) {
            return incoming.copy(updatedAt = System.currentTimeMillis())
        }
        fun pick(new: String, old: String): String = new.ifBlank { old }
        return WorkRefEntity(
            parentId = incoming.parentId,
            kind = pick(incoming.kind, existing.kind),
            providerName = pick(incoming.providerName, existing.providerName),
            detailUrl = pick(incoming.detailUrl, existing.detailUrl),
            malId = if (incoming.malId > 0) incoming.malId else existing.malId,
            title = pick(incoming.title, existing.title),
            posterUrl = pick(incoming.posterUrl, existing.posterUrl),
            mediaType = pick(incoming.mediaType, existing.mediaType),
            lastProvider = pick(incoming.lastProvider, existing.lastProvider),
            group = pick(incoming.group, existing.group),
            extensionLabel = pick(incoming.extensionLabel, existing.extensionLabel),
            lastSeason = if (incoming.lastSeason > 0) incoming.lastSeason else existing.lastSeason,
            lastEpisode = if (incoming.lastEpisode > 0) incoming.lastEpisode else existing.lastEpisode,
            updatedAt = System.currentTimeMillis()
        )
    }
}
