package com.aria.stream.data.social

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/** One like row shown in the "who liked this" sheet. */
data class LikerProfile(
    val uid: String,
    val displayName: String,
    val photoUrl: String?,
    val likedAt: Long
)

/** A page of likers plus the cursor needed for the next page. */
data class LikerPage(
    val items: List<LikerProfile>,
    val cursor: DocumentSnapshot?
)

/** One row of the "most liked" list. */
data class TopLikedShow(
    val mediaKey: String,
    val tmdbId: String,
    val mediaType: String,
    val title: String,
    val posterPath: String?,
    val likeCount: Int
)

/** The like state of one show for the signed-in user. */
data class ShowLikeState(
    val liked: Boolean,
    val count: Int
)

/** One title in a user's own like mirror, under users/{uid}/likedShows. */
data class LikedShowDoc(
    val mediaKey: String,
    val tmdbId: String,
    val mediaType: String,
    val title: String,
    val posterPath: String,
    val likedAt: Long
)

/**
 * Everything the app keeps in Cloud Firestore, in one place.
 *
 * The security rules allow exactly these writes and nothing else:
 * - `users/{uid}` (own display name and photo only) and `users/{uid}/likedShows`
 * - one like document per account, and a `likeCount` move of exactly one
 *
 * The display name lives only in `users/{uid}`. A like document carries the
 * account id and when it happened, never a copy of the name, so a renamed
 * account shows its current name everywhere.
 */
object SocialRepository {

    private const val USERS = "users"
    private const val SHOWS = "shows"
    private const val LIKES = "likes"
    private const val LIKED_SHOWS = "likedShows"
    private const val WATCH_STATS = "watchStats"
    private const val STATS_DOC = "summary"
    private const val CONTINUE_DOC = "continueWatching"

    /** Names and photos already fetched, so a likers list is one query per page. */
    private val profileCache = com.aria.stream.utils.BoundedCache<String, Pair<String?, String?>>(128)

    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    private val uid: String? get() = FirebaseAuth.getInstance().currentUser?.uid

    fun mediaKey(mediaType: String, tmdbId: String): String = "${mediaType}_$tmdbId"

    /**
     * The like key for any work, from its parent id: TMDB keeps
     * tv_<id>/movie_<id>, MAL is tv_mal<id>, an extension work
     * tv_ext_<hash>, MovieBox tv_mb<subject>. One namespace per origin,
     * so ids from different catalogs never collide.
     */
    fun mediaKeyForWork(mediaType: String, workId: String): String = when {
        workId.startsWith("ext_mal") ->
            "${mediaType}_mal${workId.removePrefix("ext_mal")}"
        workId.startsWith("mb_") -> "${mediaType}_mb${workId.removePrefix("mb_")}"
        else -> mediaKey(mediaType, workId)
    }

    fun isSignedIn(): Boolean = uid != null

    // ---------------------------------------------------------------- profile

    /** Mirrors the display name and photo so other accounts can show them. */
    @Volatile private var lastSyncedProfile: String? = null

    suspend fun syncProfile() {
        val current = uid ?: return
        val user = FirebaseAuth.getInstance().currentUser ?: return
        // Settings calls this on every entry; a Firestore write each
        // time is pure repeated cost. Sync once per process unless
        // the name or photo actually changed.
        val signature = "$current|${user.displayName}|${user.photoUrl}"
        if (signature == lastSyncedProfile) return
        val data = mapOf(
            "displayName" to (user.displayName?.takeIf { it.isNotBlank() } ?: "مستخدم"),
            "photoUrl" to user.photoUrl?.toString(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        db.collection(USERS).document(current).set(data, SetOptions.merge()).await()
        lastSyncedProfile = signature
        profileCache[current] = data["displayName"] as String? to user.photoUrl?.toString()
    }

    // ------------------------------------------------------------------ likes

    /**
     * Live like state of one show: whether this account liked it and how many
     * accounts did. Reads the counter straight off the show document instead of
     * running an aggregate count every time a page opens.
     */
    fun observeLikeState(mediaKey: String): Flow<ShowLikeState> = callbackFlow {
        val current = uid
        var liked = false
        var count = 0
        val showRef = db.collection(SHOWS).document(mediaKey)

        val likeRegistration = current?.let { account ->
            showRef.collection(LIKES).document(account)
                .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, _ ->
                    liked = snapshot?.exists() == true
                    trySend(ShowLikeState(liked, count))
                }
        }
        val showRegistration = showRef.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, _ ->
            count = (snapshot?.getLong("likeCount") ?: 0L).toInt()
            trySend(ShowLikeState(liked, count))
        }
        awaitClose {
            likeRegistration?.remove()
            showRegistration.remove()
        }
    }

    /**
     * Adds or removes the signed-in account's like, moves the ordering counter by
     * exactly one and keeps the account's own mirror in step, all in a single
     * transaction so two fast taps cannot double count.
     */
    suspend fun setLiked(
        mediaKey: String,
        tmdbId: String,
        mediaType: String,
        title: String,
        posterPath: String?,
        liked: Boolean
    ) {
        val current = uid ?: throw IllegalStateException("سجّل الدخول أولًا")
        val showRef = db.collection(SHOWS).document(mediaKey)
        val likeRef = showRef.collection(LIKES).document(current)
        val mirrorRef = db.collection(USERS).document(current)
            .collection(LIKED_SHOWS).document(mediaKey)

        try {
            db.runTransaction { transaction ->
                val showSnapshot = transaction.get(showRef)
                val likeSnapshot = transaction.get(likeRef)
                val currentCount = showSnapshot.getLong("likeCount") ?: 0L

                if (liked) {
                    // Already liked (stale UI, second device): refresh
                    // metadata only, never count the same like twice.
                    val alreadyLiked = likeSnapshot.exists()
                    transaction.set(
                        showRef,
                        mapOf(
                            "tmdbId" to tmdbId,
                            "mediaType" to mediaType,
                            "title" to title,
                            "posterPath" to posterPath,
                            "likeCount" to
                                currentCount + if (alreadyLiked) 0L else 1L,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    )
                    transaction.set(
                        likeRef,
                        mapOf(
                            "uid" to current,
                            "likedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    transaction.set(
                        mirrorRef,
                        mapOf(
                            "tmdbId" to tmdbId,
                            "mediaType" to mediaType,
                            "title" to title,
                            "posterPath" to posterPath,
                            "likedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    val hadLike = likeSnapshot.exists()
                    if (hadLike) transaction.delete(likeRef)
                    transaction.delete(mirrorRef)
                    val next = (currentCount - if (hadLike) 1L else 0L).coerceAtLeast(0L)
                    if (next <= 0L) {
                        // No likes left, so the show leaves the ordering
                        // collection instead of lingering at zero.
                        if (showSnapshot.exists()) transaction.delete(showRef)
                    } else {
                        transaction.update(
                            showRef,
                            mapOf("likeCount" to next, "updatedAt" to FieldValue.serverTimestamp())
                        )
                    }
                }
                null
            }.await()
        } catch (e: FirebaseFirestoreException) {
            // Older rules may not allow deleting the show document. Keep the
            // unlike working by leaving the counter at zero; the list query
            // filters zero rows out anyway.
            if (liked || e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            val fallback = db.batch()
            fallback.delete(likeRef)
            fallback.delete(mirrorRef)
            fallback.set(
                showRef,
                mapOf("likeCount" to 0L, "updatedAt" to FieldValue.serverTimestamp()),
                SetOptions.merge()
            )
            fallback.commit().await()
        }
    }

    /** The signed-in account's mirrored likes, live, from the local cache first. */
    fun observeLikedShows(accountUid: String): Flow<List<LikedShowDoc>> = callbackFlow {
        val registration = db.collection(USERS).document(accountUid)
            .collection(LIKED_SHOWS)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, _ ->
                if (snapshot == null) return@addSnapshotListener
                val rows = snapshot.documents.mapNotNull { doc ->
                    val tmdbId = doc.getString("tmdbId") ?: return@mapNotNull null
                    LikedShowDoc(
                        mediaKey = doc.id,
                        tmdbId = tmdbId,
                        mediaType = doc.getString("mediaType") ?: "movie",
                        title = doc.getString("title") ?: "",
                        posterPath = doc.getString("posterPath") ?: "",
                        likedAt = doc.getTimestamp("likedAt")?.toDate()?.time ?: 0L
                    )
                }.sortedByDescending { it.likedAt }
                trySend(rows)
            }
        awaitClose { registration.remove() }
    }

    /** Uploads likes recorded before the mirror existed. Safe to call twice. */
    suspend fun migrateLikes(accountUid: String, rows: List<LikedShowDoc>) {
        if (rows.isEmpty()) return
        val existing = db.collection(USERS).document(accountUid)
            .collection(LIKED_SHOWS).limit(1).get().await()
        if (!existing.isEmpty) return
        val batch = db.batch()
        rows.forEach { row ->
            batch.set(
                db.collection(USERS).document(accountUid).collection(LIKED_SHOWS).document(row.mediaKey),
                mapOf(
                    "tmdbId" to row.tmdbId,
                    "mediaType" to row.mediaType,
                    "title" to row.title,
                    "posterPath" to row.posterPath,
                    "likedAt" to com.google.firebase.Timestamp(java.util.Date(row.likedAt))
                )
            )
        }
        batch.commit().await()
    }

    /**
     * A page of the accounts that liked a show. The names are read from
     * `users/{uid}` in batches of ten, so a renamed account always shows its
     * current name.
     */
    suspend fun loadLikers(
        mediaKey: String,
        limit: Long = 50,
        after: DocumentSnapshot? = null
    ): LikerPage {
        var query = db.collection(SHOWS).document(mediaKey).collection(LIKES)
            .orderBy("likedAt", Query.Direction.DESCENDING)
            .limit(limit)
        if (after != null) query = query.startAfter(after)
        val snapshot = query.get().await()

        val rows = snapshot.documents.map { doc ->
            (doc.getString("uid") ?: doc.id) to (doc.getTimestamp("likedAt")?.toDate()?.time ?: 0L)
        }
        val unknown = rows.map { it.first }.filterNot { profileCache.containsKey(it) }
        unknown.chunked(10).forEach { chunk ->
            val profiles = db.collection(USERS)
                .whereIn(FieldPath.documentId(), chunk)
                .get()
                .await()
            profiles.documents.forEach { doc ->
                profileCache[doc.id] = doc.getString("displayName") to doc.getString("photoUrl")
            }
            chunk.forEach { id -> if (!profileCache.containsKey(id)) profileCache[id] = null to null }
        }

        val items = rows.map { (accountUid, likedAt) ->
            val profile = profileCache[accountUid]
            LikerProfile(
                uid = accountUid,
                displayName = profile?.first?.takeIf { it.isNotBlank() } ?: "مستخدم",
                photoUrl = profile?.second,
                likedAt = likedAt
            )
        }
        return LikerPage(items = items, cursor = snapshot.documents.lastOrNull())
    }

    // -------------------------------------------------------------- top liked

    suspend fun loadTopLiked(limit: Long = 30): List<TopLikedShow> {
        // Only shows that still have a like. A row whose count dropped to zero is
        // not a "most liked" show, and without this filter old zero rows would
        // keep a place in the list forever.
        val snapshot = db.collection(SHOWS)
            .whereGreaterThan("likeCount", 0L)
            .orderBy("likeCount", Query.Direction.DESCENDING)
            .limit(limit)
            .get()
            .await()
        return snapshot.documents.mapNotNull { doc ->
            val title = doc.getString("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            TopLikedShow(
                mediaKey = doc.id,
                tmdbId = doc.getString("tmdbId") ?: return@mapNotNull null,
                mediaType = doc.getString("mediaType") ?: "movie",
                title = title,
                posterPath = doc.getString("posterPath"),
                likeCount = (doc.getLong("likeCount") ?: 0L).toInt()
            )
        }
    }

    // ------------------------------------------------------------- watch stats

    /**
     * The whole statistics blob is one document, so a sync is a single write and
     * a fresh install can read its history back in one read. Rules allow this
     * only for the owning account.
     */
    suspend fun pushWatchStats(json: String): Boolean {
        val user = FirebaseAuth.getInstance().currentUser ?: return false
        return try {
            db.collection(USERS).document(user.uid)
                .collection(WATCH_STATS).document(STATS_DOC)
                .set(
                    mapOf("json" to json, "updatedAt" to System.currentTimeMillis()),
                    SetOptions.merge()
                )
                .await()
            true
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            false
        }
    }

    // ------------------------------------------------------- continue watching

    /**
     * The continue-watching shelf lives as one document beside the stats
     * summary, inside the same owner-only collection the rules already
     * allow, so no rules change is needed for it to sync. The JSON carries
     * the items plus deletion tombstones; merging is the store's job.
     */
    suspend fun pushContinueWatching(json: String): Boolean {
        val user = FirebaseAuth.getInstance().currentUser ?: return false
        return try {
            db.collection(USERS).document(user.uid)
                .collection(WATCH_STATS).document(CONTINUE_DOC)
                .set(
                    mapOf("json" to json, "updatedAt" to System.currentTimeMillis()),
                    SetOptions.merge()
                )
                .await()
            true
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            false
        }
    }

    suspend fun pullContinueWatching(): String? {
        val user = FirebaseAuth.getInstance().currentUser ?: return null
        return try {
            val doc = db.collection(USERS).document(user.uid)
                .collection(WATCH_STATS).document(CONTINUE_DOC)
                .get()
                .await()
            doc.getString("json")?.takeIf { it.isNotBlank() }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null
        }
    }

    /** Live shelf document, so a second device sees changes as they land. */
    fun observeContinueWatching(accountUid: String): Flow<String?> = callbackFlow {
        val registration = db.collection(USERS).document(accountUid)
            .collection(WATCH_STATS).document(CONTINUE_DOC)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, _ ->
                trySend(snapshot?.getString("json")?.takeIf { it.isNotBlank() })
            }
        awaitClose { registration.remove() }
    }

    suspend fun pullWatchStats(): String? {
        val user = FirebaseAuth.getInstance().currentUser ?: return null
        return try {
            val doc = db.collection(USERS).document(user.uid)
                .collection(WATCH_STATS).document(STATS_DOC)
                .get()
                .await()
            doc.getString("json")?.takeIf { it.isNotBlank() }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null
        }
    }
}
