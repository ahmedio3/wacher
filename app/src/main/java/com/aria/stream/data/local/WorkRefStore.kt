package com.aria.stream.data.local

import android.content.Context
import com.aria.stream.utils.CrashReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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

    /**
     * Writes handed to [putAsync] that Room has not stored yet, keyed
     * by parent id and updated synchronously on the caller's thread.
     * A card tap saves the ref and immediately asks to open the work;
     * without this the open raced the IO write, found nothing on the
     * first tap of every extension work, and only worked from the
     * second tap once the write had landed.
     */
    private val pending = MutableStateFlow<Map<String, WorkRefEntity>>(emptyMap())

    /** The saved description for [parentId], or null when none was kept. */
    suspend fun get(context: Context, parentId: String): WorkRefEntity? {
        if (parentId.isBlank()) return null
        val cached = _refs.value[parentId]
        val pendingRef = pending.value[parentId]
        if (cached != null && pendingRef == null) return cached
        val row = try {
            MovieDatabase.getDatabase(context).localDataDao.workRef(parentId)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException
            ) throw e
            CrashReporter.nonFatal(e, "work ref read")
            null
        }
        if (row != null && pendingRef == null) {
            _refs.value = _refs.value + (parentId to row)
        }
        return visibleRef(row, cached, pendingRef)
    }

    /**
     * What a reader sees: the stored row, then the in-memory cache,
     * then a write still on its way to Room, each merging over the
     * last so a pending provider/url is visible at once and blank
     * fields keep whatever was already known.
     */
    internal fun visibleRef(
        row: WorkRefEntity?,
        cached: WorkRefEntity?,
        pendingRef: WorkRefEntity?,
    ): WorkRefEntity? {
        var visible = row
        if (cached != null) visible = merge(visible, cached)
        if (pendingRef != null) visible = merge(visible, pendingRef)
        return visible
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
            val stored = _refs.value[ref.parentId] ?: dao.workRef(ref.parentId)
            // A newer pending write for the same work must not be
            // erased by this one landing after it was handed over.
            val pendingRef = pending.value[ref.parentId]
                ?.takeIf { it != ref }
            val existing = if (pendingRef != null) {
                merge(stored, pendingRef)
            } else {
                stored
            }
            val merged = merge(existing, ref)
            dao.upsertWorkRef(merged)
            _refs.value = _refs.value + (merged.parentId to merged)
            pending.update { current ->
                if (current[ref.parentId] == ref) {
                    current - ref.parentId
                } else {
                    current
                }
            }
        }
    }

    /** Fire-and-forget [put] for UI call sites that must not wait on Room. */
    fun putAsync(context: Context, ref: WorkRefEntity) {
        if (ref.parentId.isBlank()) return
        // Visible to get() from this instant, before Room writes it:
        // the tap that saves a work is usually the tap that opens it.
        pending.update { it + (ref.parentId to ref) }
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
