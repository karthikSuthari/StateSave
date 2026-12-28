package com.statesave.app

import com.statesave.app.data.EvidenceItem
import com.statesave.app.data.SnapshotDraft
import com.statesave.app.data.SnapshotSchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotModelsTest {
    private val sentinel = object {}

    @Test
    fun createMapMatchesExactFirestoreRulesAllowlist() {
        val draft = SnapshotDraft(
            title = "Arduino sensor bench",
            summary = "Board wired; sensor loose.",
            completed = listOf(EvidenceItem("Board placed", "image", "Visible on bench")),
            inProgress = listOf("Connecting sensor"),
            materials = listOf("Arduino", "Breadboard"),
            nextSteps = listOf("Connect signal wire"),
            unknowns = listOf("Testing status unconfirmed"),
            language = "en",
            userEdited = false,
            userNotes = "",
        )
        val map = SnapshotSchema.toFirestoreCreateMap(draft, sentinel)
        val expectedKeys = setOf(
            "title", "summary", "completed", "inProgress", "materials", "nextSteps",
            "unknowns", "createdAt", "updatedAt", "schemaVersion", "model",
            "language", "userEdited", "userNotes",
        )
        assertEquals(expectedKeys, map.keys)
        assertEquals(1L, map["schemaVersion"])
        assertEquals(sentinel, map["createdAt"])
        assertEquals(sentinel, map["updatedAt"])
        assertFalse(map.containsKey("uid"))
        assertFalse(map.containsKey("id"))
    }

    @Test
    fun updateMapOmitsImmutableCreatedAtAndSchemaVersion() {
        val draft = SnapshotDraft(
            title = "Shelf assembly",
            summary = "Side panels up.",
        )
        val map = SnapshotSchema.toFirestoreUpdateMap(draft, sentinel)
        assertFalse(map.containsKey("createdAt"))
        assertFalse(map.containsKey("schemaVersion"))
        assertEquals(true, map["userEdited"])
        assertEquals(sentinel, map["updatedAt"])
    }

    @Test
    fun sanitizeEnforcesBoundsOnEveryListElement() {
        val longText = "a".repeat(700)
        val draft = SnapshotDraft(
            title = "t".repeat(300),
            summary = "s".repeat(2500),
            completed = List(55) { EvidenceItem(longText, "weird", longText) },
            materials = List(110) { "m".repeat(250) },
            inProgress = List(55) { longText },
            nextSteps = List(55) { longText },
            unknowns = List(55) { longText },
            userNotes = "n".repeat(2500),
        )
        val clean = SnapshotSchema.sanitizeDraft(draft)
        assertEquals(200, clean.title.length)
        assertEquals(2000, clean.summary.length)
        assertEquals(2000, clean.userNotes.length)
        assertEquals(50, clean.completed.size)
        assertTrue(clean.completed.all { it.task.length <= 500 && it.evidence.length <= 500 && it.source == "user" })
        assertEquals(100, clean.materials.size)
        assertTrue(clean.materials.all { it.length <= 200 })
        assertEquals(50, clean.inProgress.size)
        assertEquals(50, clean.nextSteps.size)
        assertEquals(50, clean.unknowns.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankTitleRejected() {
        SnapshotSchema.sanitizeDraft(SnapshotDraft(title = "  ", summary = "Valid"))
    }

    @Test
    fun highlightsExcludedFromFirestoreMapsAndValidated() {
        val draft = SnapshotDraft(
            title = "Pasta check",
            summary = "Bag sealed",
            highlights = listOf(
                com.statesave.app.data.VisualHighlight("Bag", listOf(100, 200, 600, 800), "contradiction", 0),
                com.statesave.app.data.VisualHighlight("Bad", listOf(500, 500, 100, 100), "evidence", 0),
                com.statesave.app.data.VisualHighlight("Clamped", listOf(-10, -20, 1200, 1500), "unknown", 9),
            ),
        )
        val clean = SnapshotSchema.sanitizeDraft(draft)
        assertEquals(2, clean.highlights.size)
        assertEquals(listOf(0, 0, 1000, 1000), clean.highlights[1].box_2d)
        assertEquals(2, clean.highlights[1].photoIndex)

        val createMap = SnapshotSchema.toFirestoreCreateMap(draft, sentinel)
        val updateMap = SnapshotSchema.toFirestoreUpdateMap(draft, sentinel)
        assertFalse(createMap.containsKey("highlights"))
        assertFalse(updateMap.containsKey("highlights"))
    }
}
