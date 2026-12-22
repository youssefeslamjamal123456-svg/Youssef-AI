package com.example.data

import com.example.model.GameGenre
import com.example.model.SavedGame
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class GameRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("يجب تسجيل الدخول بحساب Google أولاً.")

    private fun gamesCollection(userId: String) =
        db.collection("users").document(userId).collection("games")

    fun observeGames(userId: String): Flow<List<SavedGame>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch." }
        val path = "users/$uid/games"
        emitAll(
            gamesCollection(uid)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SavedGame::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<SavedGame> { it.favorite }
                            .thenByDescending { it.updatedAt?.seconds ?: 0L }
                            .thenByDescending { it.updatedAt?.nanoseconds ?: 0 }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveNewGame(
        title: String,
        prompt: String,
        genre: GameGenre,
        htmlCode: String,
        modelUsed: String?
    ): Result<SavedGame> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/games"
        return try {
            val uid = requireUserId()
            val safeTitle = title.trim().ifBlank { "لعبة جديدة" }.take(120)
            val safePrompt = prompt.trim().ifBlank { safeTitle }.take(1000)
            val safeHtml = htmlCode.trim().take(200000)
            require(safeHtml.length >= 20) { "كود اللعبة غير مكتمل." }

            val docRef = gamesCollection(uid).document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "prompt" to safePrompt,
                "genre" to genre.id,
                "htmlCode" to safeHtml,
                "favorite" to false,
                "playCount" to 0L,
                "modelUsed" to modelUsed?.take(80),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            docRef.set(payload).await()
            Result.success(
                SavedGame(
                    id = docRef.id,
                    userId = uid,
                    title = safeTitle,
                    prompt = safePrompt,
                    genre = genre.id,
                    htmlCode = safeHtml,
                    favorite = false,
                    playCount = 0L,
                    modelUsed = modelUsed?.take(80)
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateGameCode(
        gameId: String,
        title: String,
        prompt: String,
        genre: GameGenre,
        htmlCode: String,
        modelUsed: String?
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/games/$gameId"
        return try {
            val uid = requireUserId()
            require(gameId.isNotBlank()) { "Game ID cannot be blank." }
            val safeTitle = title.trim().ifBlank { "لعبة جديدة" }.take(120)
            val safePrompt = prompt.trim().ifBlank { safeTitle }.take(1000)
            val safeHtml = htmlCode.trim().take(200000)
            require(safeHtml.length >= 20) { "كود اللعبة غير مكتمل." }

            val docRef = gamesCollection(uid).document(gameId)
            docPath = docRef.path

            val payload = mutableMapOf<String, Any>(
                "title" to safeTitle,
                "prompt" to safePrompt,
                "genre" to genre.id,
                "htmlCode" to safeHtml,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!modelUsed.isNullOrBlank()) {
                payload["modelUsed"] = modelUsed.take(80)
            }
            docRef.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun renameOrFavoriteGame(
        gameId: String,
        title: String,
        favorite: Boolean
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/games/$gameId"
        return try {
            val uid = requireUserId()
            require(gameId.isNotBlank()) { "Game ID cannot be blank." }
            val safeTitle = title.trim().ifBlank { "لعبة جديدة" }.take(120)
            val docRef = gamesCollection(uid).document(gameId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "title" to safeTitle,
                    "favorite" to favorite,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun incrementPlayCount(gameId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/games/$gameId"
        return try {
            val uid = requireUserId()
            require(gameId.isNotBlank()) { "Game ID cannot be blank." }
            val docRef = gamesCollection(uid).document(gameId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "playCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteGame(gameId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/games/$gameId"
        return try {
            val uid = requireUserId()
            require(gameId.isNotBlank()) { "Game ID cannot be blank." }
            val docRef = gamesCollection(uid).document(gameId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
