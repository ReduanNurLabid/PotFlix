package com.potflix.data.remote

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.potflix.data.local.entity.LocalMovieEntity
import com.potflix.domain.model.Movie
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FirebaseSyncManager @Inject constructor() {
    private val auth = FirebaseAuth.getInstance()
    private val firestore = FirebaseFirestore.getInstance()

    suspend fun initAuth() {
        if (auth.currentUser == null) {
            try {
                auth.signInAnonymously().await()
                Log.d("FirebaseSyncManager", "Signed in anonymously: ${auth.currentUser?.uid}")
            } catch (e: Exception) {
                if (e.message?.contains("restricted to administrators", ignoreCase = true) == true) {
                    Log.w("FirebaseSyncManager", "Anonymous auth is disabled in Firebase Console. Enable it in Firebase Console > Authentication > Sign-in method if anonymous sync is desired.")
                } else {
                    Log.w("FirebaseSyncManager", "Anonymous auth not available: ${e.localizedMessage}")
                }
            }
        }
    }

    suspend fun signUp(email: String, password: String): Result<Unit> {
        return try {
            val currentUser = auth.currentUser
            if (currentUser != null && currentUser.isAnonymous) {
                val credential = com.google.firebase.auth.EmailAuthProvider.getCredential(email, password)
                currentUser.linkWithCredential(credential).await()
            } else {
                auth.createUserWithEmailAndPassword(email, password).await()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun login(email: String, password: String): Result<Unit> {
        return try {
            auth.signInWithEmailAndPassword(email, password).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    val isUserLoggedIn: Boolean
        get() = auth.currentUser?.let { !it.isAnonymous } == true

    /** Signed in with the old email/password method and not yet moved to Google. */
    val needsGoogleMigration: Boolean
        get() = auth.currentUser?.let { u ->
            !u.isAnonymous &&
                u.providerData.any { it.providerId == "password" } &&
                u.providerData.none { it.providerId == "google.com" }
        } == true

    /**
     * Signs in with a Google ID token.
     *
     * Guests and old email/password users are *linked* to Google instead of replaced, so they
     * keep the same Firebase UID and therefore their synced history/watchlist. Email/password
     * is then removed from the account (that method is being retired). If this Google account
     * already belongs to another PotFlix user, we simply sign in to that one.
     */
    suspend fun signInWithGoogle(idToken: String): Result<Unit> {
        val credential = com.google.firebase.auth.GoogleAuthProvider.getCredential(idToken, null)
        return try {
            val current = auth.currentUser
            val shouldLink = current != null &&
                current.providerData.none { it.providerId == "google.com" } &&
                (current.isAnonymous || current.providerData.any { it.providerId == "password" })
            if (shouldLink) {
                try {
                    val linked = current!!.linkWithCredential(credential).await().user
                    if (linked?.providerData?.any { it.providerId == "password" } == true) {
                        try { linked.unlink("password").await() } catch (e: Exception) {
                            Log.w("FirebaseSyncManager", "Could not remove password provider", e)
                        }
                    }
                } catch (e: com.google.firebase.auth.FirebaseAuthUserCollisionException) {
                    auth.signInWithCredential(credential).await()
                }
            } else {
                auth.signInWithCredential(credential).await()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun sendPasswordResetEmail(email: String): Result<Unit> {
        return try {
            auth.sendPasswordResetEmail(email.trim()).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loginAsGuest(): Result<Unit> {
        return try {
            if (auth.currentUser == null) {
                initAuth()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun logout() {
        auth.signOut()
        initAuth() // Fallback to anonymous immediately
    }

    val currentUserEmail: kotlinx.coroutines.flow.Flow<String?> = kotlinx.coroutines.flow.callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            if (user != null && !user.isAnonymous) {
                trySend(user.email)
            } else {
                trySend(null)
            }
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    private fun getUserId(): String? = auth.currentUser?.uid

    /** Signed-in user's id (null when signed out). */
    val currentUid: String? get() = auth.currentUser?.uid

    /**
     * Uploads the given history entries (merged into the cloud document, one field per title).
     * Pass only entries that changed: uploading the whole list overwrote newer progress the
     * desktop app had written for other titles.
     */
    fun syncWatchHistory(history: List<Movie>) {
        val uid = getUserId() ?: return
        if (history.isEmpty()) return

        val data = history.associate { movie ->
            movie.url.hashCode().toString() to mapOf(
                "title" to movie.title,
                "url" to movie.url,
                "poster" to movie.poster,
                "playbackPosition" to movie.playbackPosition,
                "duration" to movie.duration,
                "lastPlayedStreamUrl" to movie.lastPlayedStreamUrl,
                "isWatched" to movie.isWatched,
                "timestamp" to (movie.updatedAt ?: 0L)
            )
        }

        firestore.collection("users").document(uid).collection("data").document("history")
            .set(data, SetOptions.merge())
            .addOnFailureListener { e -> Log.e("FirebaseSyncManager", "Failed to sync history", e) }
    }

    /** Deletes one title from the cloud history (a merge-upload can't remove fields). */
    fun removeHistoryEntry(url: String) {
        val uid = getUserId() ?: return
        firestore.collection("users").document(uid).collection("data").document("history")
            .update(url.hashCode().toString(), com.google.firebase.firestore.FieldValue.delete())
            .addOnFailureListener { e -> Log.w("FirebaseSyncManager", "Failed to remove history entry", e) }
    }

    fun syncWatchlist(watchlist: List<LocalMovieEntity>) {
        val uid = getUserId() ?: return
        
        val data = watchlist.associate { movie ->
            movie.url.hashCode().toString() to mapOf(
                "title" to movie.title,
                "url" to movie.url,
                "poster" to movie.poster,
                "timestamp" to movie.timestamp
            )
        }
        
        // Overwrite the entire "watchlist" document
        firestore.collection("users").document(uid).collection("data").document("watchlist")
            .set(data)
            .addOnFailureListener { e -> Log.e("FirebaseSyncManager", "Failed to sync watchlist", e) }
    }

    /**
     * Shares a TMDB fix with everyone. One vote per signed-in user per title (doc id
     * "<keyHash>_<uid>"), so nobody can overwrite someone else's vote and the most-voted match
     * wins on every device (see CommunityCorrections). Guests can't vote: returns false.
     */
    fun suggestTmdbCorrection(
        originalTitle: String,
        url: String,
        correctedTmdbId: Long,
        correctedTitle: String,
        type: String,
        posterUrl: String? = null,
        overview: String? = null,
        rating: Double? = null
    ): Boolean {
        val user = auth.currentUser
        if (user == null || user.isAnonymous) return false
        val key = CommunityCorrections.keyForUrl(url) ?: return false

        val data = mapOf(
            "key" to key,
            "url" to url,
            "originalTitle" to originalTitle,
            "suggestedTmdbId" to correctedTmdbId,
            "suggestedTitle" to correctedTitle,
            "type" to type,
            "poster" to posterUrl,
            "overview" to overview,
            "rating" to rating,
            "submittedBy" to user.uid,
            "timestamp" to com.google.firebase.firestore.FieldValue.serverTimestamp()
        )

        firestore.collection("community_corrections")
            .document("${CommunityCorrections.hash(key)}_${user.uid}")
            .set(data)
            .addOnSuccessListener { Log.d("FirebaseSyncManager", "Community TMDB correction submitted") }
            .addOnFailureListener { e -> Log.e("FirebaseSyncManager", "Failed to submit TMDB correction", e) }
        return true
    }

    /**
     * Downloads this account's synced history and watchlist (each entry as a field map), or
     * null for guests. Before this existed, sync was upload-only and a reinstall lost everything.
     */
    suspend fun fetchCloudData(): Pair<List<Map<String, Any?>>, List<Map<String, Any?>>>? {
        val user = auth.currentUser ?: return null
        if (user.isAnonymous) return null
        val base = firestore.collection("users").document(user.uid).collection("data")
        fun entries(doc: com.google.firebase.firestore.DocumentSnapshot): List<Map<String, Any?>> =
            doc.data?.values?.mapNotNull { v ->
                @Suppress("UNCHECKED_CAST")
                (v as? Map<String, Any?>)?.takeIf { (it["url"] as? String).isNullOrBlank().not() }
            } ?: emptyList()
        return try {
            entries(base.document("history").get().await()) to entries(base.document("watchlist").get().await())
        } catch (e: Exception) {
            Log.w("FirebaseSyncManager", "Cloud restore failed: ${e.message}")
            null
        }
    }

    /** Raw access for CommunityCorrections' incremental download. */
    internal fun communityCorrections() = firestore.collection("community_corrections")
}
