package com.statesave.app.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

class SnapshotRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(),
) {
    suspend fun ensureSignedIn(): String {
        val current = auth.currentUser
        if (current != null) return current.uid
        return auth.signInAnonymously().await().user?.uid
            ?: throw IllegalStateException("Anonymous sign-in returned no user ID.")
    }

    suspend fun getIdToken(forceRefresh: Boolean = false): String {
        ensureSignedIn()
        val user = auth.currentUser
            ?: throw IllegalStateException("Not signed in.")
        return user.getIdToken(forceRefresh).await().token
            ?: throw IllegalStateException("Unable to read Firebase ID token.")
    }

    private fun snapshotsCollection(uid: String) =
        firestore.collection("users").document(uid).collection("snapshots")

    suspend fun listSnapshots(limit: Long = 20L): List<Snapshot> {
        val uid = ensureSignedIn()
        val result = snapshotsCollection(uid)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(limit)
            .get()
            .await()
        return result.documents.mapNotNull { it.toSnapshot() }
    }

    suspend fun createSnapshot(draft: SnapshotDraft): Snapshot {
        val uid = ensureSignedIn()
        val docRef = snapshotsCollection(uid).document()
        val payload = SnapshotSchema.toFirestoreCreateMap(draft, FieldValue.serverTimestamp())
        docRef.set(payload).await()
        val saved = docRef.get().await()
        return saved.toSnapshot()
            ?: Snapshot(
                id = docRef.id,
                title = draft.title,
                summary = draft.summary,
                completed = draft.completed,
                inProgress = draft.inProgress,
                materials = draft.materials,
                nextSteps = draft.nextSteps,
                unknowns = draft.unknowns,
                model = draft.model,
                schemaVersion = 1,
                language = draft.language,
                userEdited = draft.userEdited,
                userNotes = draft.userNotes,
                createdAtMillis = System.currentTimeMillis(),
                updatedAtMillis = System.currentTimeMillis(),
            )
    }

    suspend fun updateSnapshot(snapshotId: String, draft: SnapshotDraft): Snapshot {
        val uid = ensureSignedIn()
        val docRef = snapshotsCollection(uid).document(snapshotId)
        val payload = SnapshotSchema.toFirestoreUpdateMap(draft, FieldValue.serverTimestamp())
        docRef.update(payload).await()
        val saved = docRef.get().await()
        return saved.toSnapshot()
            ?: throw IllegalStateException("Updated snapshot could not be reloaded.")
    }

    suspend fun deleteSnapshot(snapshotId: String) {
        val uid = ensureSignedIn()
        snapshotsCollection(uid).document(snapshotId).delete().await()
    }

    private fun DocumentSnapshot.toSnapshot(): Snapshot? {
        val data = data ?: return null
        val title = (data["title"] as? String)?.trim().orEmpty()
        val summary = (data["summary"] as? String)?.trim().orEmpty()
        if (title.isEmpty() || summary.isEmpty()) return null
        return Snapshot(
            id = id,
            title = title,
            summary = summary,
            completed = SnapshotSchema.parseEvidenceList(data["completed"]),
            inProgress = SnapshotSchema.parseStringList(data["inProgress"]),
            materials = SnapshotSchema.parseStringList(data["materials"]),
            nextSteps = SnapshotSchema.parseStringList(data["nextSteps"]),
            unknowns = SnapshotSchema.parseStringList(data["unknowns"]),
            model = (data["model"] as? String) ?: "gemini-4-hydrogen",
            schemaVersion = (data["schemaVersion"] as? Long)?.toInt() ?: 1,
            language = (data["language"] as? String) ?: "en",
            userEdited = (data["userEdited"] as? Boolean) ?: false,
            userNotes = (data["userNotes"] as? String) ?: "",
            createdAtMillis = getTimestamp("createdAt")?.toDate()?.time,
            updatedAtMillis = getTimestamp("updatedAt")?.toDate()?.time,
        )
    }
}
