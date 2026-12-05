package com.example.data

import android.content.Context
import com.example.R
import com.google.android.gms.tasks.Task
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { e ->
        if (cont.isActive) cont.resumeWithException(e)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel()
    }
}

class HanaFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUid: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        if (expectedUid != null) {
            check(uid == expectedUid) { "Signed-in user changed; refusing cross-user access." }
        }
        return uid
    }

    fun observeProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val toLog = fsErr ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(userId: String, displayName: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().awaitResult()
            if (!existing.exists()) {
                val safeName = displayName.trim().ifBlank { "Friend" }.take(80)
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "preferredLanguage" to PreferredLanguage.BILINGUAL.code,
                    "themeMode" to ThemeMode.DARK.code,
                    "voiceSpeed" to 1.0,
                    "voiceVolume" to 0.95,
                    "autoSpeakReplies" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).awaitResult()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProfilePreferences(
        userId: String,
        displayName: String? = null,
        preferredLanguage: PreferredLanguage? = null,
        themeMode: ThemeMode? = null,
        voiceSpeed: Double? = null,
        voiceVolume: Double? = null,
        autoSpeakReplies: Boolean? = null
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val updates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            displayName?.let { updates["displayName"] = it.trim().ifBlank { "Friend" }.take(80) }
            preferredLanguage?.let { updates["preferredLanguage"] = it.code }
            themeMode?.let { updates["themeMode"] = it.code }
            voiceSpeed?.let { updates["voiceSpeed"] = it.coerceIn(0.5, 2.0) }
            voiceVolume?.let { updates["voiceVolume"] = it.coerceIn(0.0, 1.0) }
            autoSpeakReplies?.let { updates["autoSpeakReplies"] = it }

            db.collection("users").document(uid).update(updates).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeSessions(userId: String): Flow<List<ChatSession>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/sessions"
        emitAll(
            db.collection("users").document(uid).collection("sessions")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val toLog = fsErr ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createSession(userId: String, title: String = "New Chat"): Result<String> {
        val path = "users/$userId/sessions"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid).collection("sessions").document()
            val safeTitle = title.trim().ifBlank { "New Chat" }.take(120)
            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "lastMessagePreview" to "",
                "messageCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).awaitResult()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun renameSession(userId: String, sessionId: String, newTitle: String): Result<Unit> {
        val path = "users/$userId/sessions/$sessionId"
        return try {
            val uid = requireUserId(userId)
            require(sessionId.isNotBlank()) { "Session ID cannot be blank." }
            val safeTitle = newTitle.trim().ifBlank { "Untitled Chat" }.take(120)
            db.collection("users").document(uid).collection("sessions").document(sessionId)
                .update(
                    mapOf(
                        "title" to safeTitle,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSession(userId: String, sessionId: String): Result<Unit> {
        val path = "users/$userId/sessions/$sessionId"
        return try {
            val uid = requireUserId(userId)
            require(sessionId.isNotBlank()) { "Session ID cannot be blank." }
            val sessionRef = db.collection("users").document(uid).collection("sessions").document(sessionId)
            val msgSnapshots = sessionRef.collection("messages").get().awaitResult()
            // Batch delete messages then delete parent session
            val chunks = msgSnapshots.documents.chunked(400)
            for (chunk in chunks) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().awaitResult()
            }
            sessionRef.delete().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeMessages(userId: String, sessionId: String): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId(userId)
        require(sessionId.isNotBlank()) { "Session ID cannot be blank." }
        val path = "users/$uid/sessions/$sessionId/messages"
        emitAll(
            db.collection("users").document(uid)
                .collection("sessions").document(sessionId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val toLog = fsErr ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addMessage(
        userId: String,
        sessionId: String,
        role: String,
        content: String,
        mood: HanaMood = HanaMood.IDLE,
        hasImageAttachment: Boolean = false,
        hasGeneratedImage: Boolean = false,
        localImagePath: String? = null,
        sessionTitleOverride: String? = null
    ): Result<String> {
        val path = "users/$userId/sessions/$sessionId/messages"
        return try {
            val uid = requireUserId(userId)
            require(sessionId.isNotBlank()) { "Session ID cannot be blank." }
            val sessionRef = db.collection("users").document(uid).collection("sessions").document(sessionId)
            val msgRef = sessionRef.collection("messages").document()
            val safeContent = content.take(32000)
            val safePreview = safeContent.replace('\n', ' ').trim().take(280)
                .ifBlank { if (hasGeneratedImage) "Generated an image" else if (hasImageAttachment) "Sent an image" else "" }

            val payload = mapOf(
                "userId" to uid,
                "sessionId" to sessionId,
                "role" to if (role == "hana") "hana" else "user",
                "content" to safeContent,
                "mood" to mood.name,
                "hasImageAttachment" to hasImageAttachment,
                "hasGeneratedImage" to hasGeneratedImage,
                "localImagePath" to localImagePath?.take(512),
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            msgRef.set(payload).awaitResult()

            val sessionUpdates = mutableMapOf<String, Any>(
                "lastMessagePreview" to safePreview,
                "messageCount" to FieldValue.increment(1L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!sessionTitleOverride.isNullOrBlank()) {
                sessionUpdates["title"] = sessionTitleOverride.trim().take(120)
            }
            sessionRef.update(sessionUpdates).awaitResult()

            Result.success(msgRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateMessage(
        userId: String,
        sessionId: String,
        messageId: String,
        content: String,
        mood: HanaMood,
        hasGeneratedImage: Boolean = false,
        localImagePath: String? = null
    ): Result<Unit> {
        val path = "users/$userId/sessions/$sessionId/messages/$messageId"
        return try {
            val uid = requireUserId(userId)
            val sessionRef = db.collection("users").document(uid).collection("sessions").document(sessionId)
            val msgRef = sessionRef.collection("messages").document(messageId)
            val safeContent = content.take(32000)

            val updates = mutableMapOf<String, Any>(
                "content" to safeContent,
                "mood" to mood.name,
                "hasGeneratedImage" to hasGeneratedImage
            )
            if (localImagePath != null) {
                updates["localImagePath"] = localImagePath.take(512)
            }
            msgRef.update(updates).awaitResult()

            val safePreview = safeContent.replace('\n', ' ').trim().take(280)
                .ifBlank { if (hasGeneratedImage) "Generated an image" else "" }
            sessionRef.update(
                mapOf(
                    "lastMessagePreview" to safePreview,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(userId: String, sessionId: String, messageId: String): Result<Unit> {
        val path = "users/$userId/sessions/$sessionId/messages/$messageId"
        return try {
            val uid = requireUserId(userId)
            db.collection("users").document(uid)
                .collection("sessions").document(sessionId)
                .collection("messages").document(messageId)
                .delete()
                .awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeMemories(userId: String): Flow<List<MemoryFact>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/memories"
        emitAll(
            db.collection("users").document(uid).collection("memories")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(MemoryFact::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val toLog = fsErr ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addMemory(
        userId: String,
        fact: String,
        category: String = "personal"
    ): Result<Unit> {
        val path = "users/$userId/memories"
        return try {
            val uid = requireUserId(userId)
            val cleanFact = fact.trim().take(500)
            require(cleanFact.isNotEmpty()) { "Memory fact cannot be empty." }
            val safeCategory = if (category in setOf("preference", "personal", "relationship", "general")) {
                category
            } else "general"
            val docRef = db.collection("users").document(uid).collection("memories").document()
            val payload = mapOf(
                "userId" to uid,
                "fact" to cleanFact,
                "category" to safeCategory,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit> {
        val path = "users/$userId/memories/$memoryId"
        return try {
            val uid = requireUserId(userId)
            db.collection("users").document(uid).collection("memories").document(memoryId)
                .delete()
                .awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
