package com.aistudio.cinemios.fxtyr.data.social

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestore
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

/** A published MovieBox match for one TMDB title. */
data class OverrideRecommendation(
    val id: String,
    val tmdbId: String,
    val mediaType: String,
    val title: String,
    val posterPath: String?,
    val mb: String,
    val mbs: Int?,
    val mbo: Int?,
    val description: String,
    val authorUid: String,
    val authorName: String,
    val createdAt: Long,
    val applyCount: Int
)

/** The like state of one show for the signed-in user. */
data class ShowLikeState(
    val liked: Boolean,
    val count: Int
)

/**
 * Everything the app keeps in Cloud Firestore, in one place.
 *
 * The security rules allow exactly these writes and nothing else:
 * - `users/{uid}` (own display name and photo only)
 * - one like document per account plus a `likeCount` move of exactly one
 * - `overrides` created by their author, edited or deleted by that author only,
 *   with `applyCount` bumped by exactly one by anyone signed in
 * - the per-user daily publish counter
 */
object SocialRepository {

    private const val USERS = "users"
    private const val SHOWS = "shows"
    private const val OVERRIDES = "overrides"
    private const val LIKES = "likes"
    private const val LIMITS = "limits"
    private const val PUBLISH_LIMIT_DOC = "publish"

    const val MAX_DESCRIPTION = 200
    const val DAILY_PUBLISH_LIMIT = 5
    private const val DAY_MILLIS = 24L * 60L * 60L * 1000L

    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    private val uid: String? get() = FirebaseAuth.getInstance().currentUser?.uid

    fun mediaKey(mediaType: String, tmdbId: String): String = "${mediaType}_$tmdbId"

    fun isSignedIn(): Boolean = uid != null

    // ---------------------------------------------------------------- profile

    /** Mirrors the display name and photo so other accounts can show them. */
    suspend fun syncProfile() {
        val current = uid ?: return
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val data = mapOf(
            "displayName" to (user.displayName?.takeIf { it.isNotBlank() } ?: "مستخدم"),
            "photoUrl" to user.photoUrl?.toString(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        db.collection(USERS).document(current).set(data, com.google.firebase.firestore.SetOptions.merge()).await()
    }

    // ------------------------------------------------------------------ likes

    suspend fun loadLikeState(mediaKey: String): ShowLikeState {
        val current = uid
        val liked = if (current == null) {
            false
        } else {
            db.collection(SHOWS).document(mediaKey).collection(LIKES).document(current).get().await().exists()
        }
        val count = db.collection(SHOWS).document(mediaKey).collection(LIKES)
            .count()
            .get(AggregateSource.SERVER)
            .await()
            .count
            .toInt()
        return ShowLikeState(liked = liked, count = count)
    }

    /**
     * Adds or removes the signed-in user's like and moves the ordering counter by
     * exactly one in the same batch, which is what the rules allow.
     */
    suspend fun setLiked(
        mediaKey: String,
        tmdbId: String,
        mediaType: String,
        title: String,
        posterPath: String?,
        liked: Boolean
    ) {
        val current = uid ?: throw IllegalStateException("سجّل الدخول الأول")
        val user = FirebaseAuth.getInstance().currentUser
        val showRef = db.collection(SHOWS).document(mediaKey)
        val likeRef = showRef.collection(LIKES).document(current)
        val existing = showRef.get().await()

        val batch = db.batch()
        if (liked) {
            if (existing.exists()) {
                val counter = (existing.getLong("likeCount") ?: 0L) + 1L
                batch.update(showRef, mapOf("likeCount" to counter, "updatedAt" to FieldValue.serverTimestamp()))
            } else {
                batch.set(
                    showRef,
                    mapOf(
                        "tmdbId" to tmdbId,
                        "mediaType" to mediaType,
                        "title" to title,
                        "posterPath" to posterPath,
                        "likeCount" to 1L,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.set(
                likeRef,
                mapOf(
                    "uid" to current,
                    "displayName" to (user?.displayName?.takeIf { it.isNotBlank() } ?: "مستخدم"),
                    "photoUrl" to user?.photoUrl?.toString(),
                    "likedAt" to FieldValue.serverTimestamp()
                )
            )
        } else {
            batch.delete(likeRef)
            if (existing.exists()) {
                val counter = ((existing.getLong("likeCount") ?: 1L) - 1L).coerceAtLeast(0L)
                if (counter <= 0L) {
                    // No likes left, so the show leaves the ordering collection
                    // entirely instead of lingering at zero.
                    batch.delete(showRef)
                } else {
                    batch.update(showRef, mapOf("likeCount" to counter, "updatedAt" to FieldValue.serverTimestamp()))
                }
            }
        }
        try {
            batch.commit().await()
        } catch (e: FirebaseFirestoreException) {
            // The deployed rules may not allow deleting a show document yet. Keep
            // the unlike working by leaving the counter at zero, which the list
            // query now filters out anyway.
            if (liked || e.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            val fallback = db.batch()
            fallback.delete(likeRef)
            if (existing.exists()) {
                fallback.update(showRef, mapOf("likeCount" to 0L, "updatedAt" to FieldValue.serverTimestamp()))
            }
            fallback.commit().await()
        }
    }

    suspend fun loadLikers(mediaKey: String, limit: Long = 50, after: DocumentSnapshot? = null): LikerPage {
        var query = db.collection(SHOWS).document(mediaKey).collection(LIKES)
            .orderBy("likedAt", com.google.firebase.firestore.Query.Direction.DESCENDING)
            .limit(limit)
        if (after != null) query = query.startAfter(after)
        val snapshot = query.get().await()
        val items = snapshot.documents.mapNotNull { doc ->
            val name = doc.getString("displayName")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            LikerProfile(
                uid = doc.getString("uid") ?: doc.id,
                displayName = name,
                photoUrl = doc.getString("photoUrl"),
                likedAt = doc.getTimestamp("likedAt")?.toDate()?.time ?: 0L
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
            .orderBy("likeCount", com.google.firebase.firestore.Query.Direction.DESCENDING)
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

    // --------------------------------------------------------------- overrides

    suspend fun loadRecentOverrides(limit: Long = 40): List<OverrideRecommendation> {
        val snapshot = db.collection(OVERRIDES)
            .orderBy("createdAt", com.google.firebase.firestore.Query.Direction.DESCENDING)
            .limit(limit)
            .get()
            .await()
        return snapshot.documents.mapNotNull { it.toRecommendation() }
    }

    private fun DocumentSnapshot.toRecommendation(): OverrideRecommendation? {
        val tmdbId = getString("tmdbId")?.takeIf { it.isNotBlank() } ?: return null
        val mb = getString("mb")?.takeIf { it.isNotBlank() } ?: return null
        val authorUid = getString("authorUid") ?: return null
        return OverrideRecommendation(
            id = id,
            tmdbId = tmdbId,
            mediaType = getString("mediaType") ?: "movie",
            title = getString("title") ?: "",
            posterPath = getString("posterPath"),
            mb = mb,
            mbs = getLong("mbs")?.toInt(),
            mbo = getLong("mbo")?.toInt(),
            description = getString("description").orEmpty(),
            authorUid = authorUid,
            authorName = getString("authorName")?.takeIf { it.isNotBlank() } ?: "مستخدم",
            createdAt = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
            applyCount = (getLong("applyCount") ?: 0L).toInt()
        )
    }

    /**
     * Publishes a match for everyone. The daily counter is written in the same
     * batch, which is how the rules enforce the per-account limit.
     */
    suspend fun publishOverride(
        tmdbId: String,
        mediaType: String,
        title: String,
        posterPath: String?,
        mb: String,
        mbs: Int?,
        mbo: Int?,
        description: String
    ) {
        val current = uid ?: throw IllegalStateException("سجّل الدخول الأول")
        val user = FirebaseAuth.getInstance().currentUser
        val trimmed = description.trim()
        require(trimmed.length <= MAX_DESCRIPTION) { "الوصف أطول من $MAX_DESCRIPTION حرف" }

        val limitRef = db.collection(USERS).document(current).collection(LIMITS).document(PUBLISH_LIMIT_DOC)
        val limitDoc = limitRef.get().await()
        val windowStart = limitDoc.getTimestamp("windowStart")?.toDate()?.time ?: 0L
        val used = (limitDoc.getLong("count") ?: 0L).toInt()
        val freshWindow = !limitDoc.exists() || (System.currentTimeMillis() - windowStart) >= DAY_MILLIS
        if (!freshWindow && used >= DAILY_PUBLISH_LIMIT) {
            throw IllegalStateException("وصلت للحد الأقصى ($DAILY_PUBLISH_LIMIT نشرات في اليوم)، جرّب بكرة")
        }

        val batch = db.batch()
        if (freshWindow) {
            batch.set(limitRef, mapOf("count" to 1L, "windowStart" to FieldValue.serverTimestamp()))
        } else {
            batch.update(limitRef, mapOf("count" to (used + 1).toLong()))
        }

        val docRef = db.collection(OVERRIDES).document()
        batch.set(
            docRef,
            mapOf(
                "tmdbId" to tmdbId,
                "mediaType" to mediaType,
                "title" to title,
                "posterPath" to posterPath,
                "mb" to mb,
                "mbs" to mbs,
                "mbo" to mbo,
                "description" to trimmed,
                "authorUid" to current,
                "authorName" to (user?.displayName?.takeIf { it.isNotBlank() } ?: "مستخدم"),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
                "applyCount" to 0L
            )
        )
        batch.commit().await()
    }

    suspend fun updateOverrideDescription(id: String, description: String) {
        val trimmed = description.trim()
        require(trimmed.length <= MAX_DESCRIPTION) { "الوصف أطول من $MAX_DESCRIPTION حرف" }
        db.collection(OVERRIDES).document(id).update(
            mapOf("description" to trimmed, "updatedAt" to FieldValue.serverTimestamp())
        ).await()
    }

    suspend fun deleteOverride(id: String) {
        db.collection(OVERRIDES).document(id).delete().await()
    }

    /** Counts one use of a published match. Rules allow a move of exactly one. */
    suspend fun incrementApplyCount(id: String) {
        val doc = db.collection(OVERRIDES).document(id).get().await()
        val current = (doc.getLong("applyCount") ?: 0L)
        db.collection(OVERRIDES).document(id).update("applyCount", current + 1L).await()
    }

    /** How many publishes the signed-in account has left today. */
    suspend fun remainingPublishesToday(): Int {
        val current = uid ?: return 0
        val doc = db.collection(USERS).document(current).collection(LIMITS).document(PUBLISH_LIMIT_DOC).get().await()
        val windowStart = doc.getTimestamp("windowStart")?.toDate()?.time ?: 0L
        val used = (doc.getLong("count") ?: 0L).toInt()
        val freshWindow = !doc.exists() || (System.currentTimeMillis() - windowStart) >= DAY_MILLIS
        return if (freshWindow) DAILY_PUBLISH_LIMIT else (DAILY_PUBLISH_LIMIT - used).coerceAtLeast(0)
    }
}
