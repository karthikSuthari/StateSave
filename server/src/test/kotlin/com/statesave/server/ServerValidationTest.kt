package com.statesave.server

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerValidationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun normalizesAudioMp4ToM4a() {
        assertEquals("audio/m4a", SnapshotValidation.normalizeAudioMime("audio/mp4", "note.m4a"))
        assertEquals("audio/m4a", SnapshotValidation.normalizeAudioMime("audio/x-m4a", null))
        assertEquals("audio/m4a", SnapshotValidation.normalizeAudioMime("application/octet-stream", "sample.m4a"))
        assertEquals("audio/wav", SnapshotValidation.normalizeAudioMime("audio/x-wav", "sample.wav"))
        assertNull(SnapshotValidation.normalizeAudioMime("video/mp4", "clip.mp4"))
    }

    @Test
    fun normalizesImageMimes() {
        assertEquals("image/jpeg", SnapshotValidation.normalizeImageMime("image/jpg", null))
        assertEquals("image/jpeg", SnapshotValidation.normalizeImageMime("image/jpeg; charset=utf-8", null))
        assertEquals("image/png", SnapshotValidation.normalizeImageMime(null, "board.png"))
        assertNull(SnapshotValidation.normalizeImageMime("application/pdf", "doc.pdf"))
    }

    @Test
    fun extractsJsonFromInteractionsSteps() {
        val raw = """
            {
              "steps": [
                { "type": "thought", "content": [{ "type": "text", "text": "thinking..." }] },
                {
                  "type": "model_output",
                  "content": [
                    { "type": "text", "text": "```json\n{\"title\":\"Pasta check\",\"summary\":\"Unopened bag\"}\n```" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val extracted = SnapshotValidation.extractTextFromInteraction(raw, json)
        assertEquals("""{"title":"Pasta check","summary":"Unopened bag"}""", extracted)
    }

    @Test
    fun clampsListsAndLengthsToFirestoreBounds() {
        val huge = "x".repeat(800)
        val draft = SnapshotDraft(
            title = "t".repeat(250),
            summary = "s".repeat(2500),
            completed = List(60) { EvidenceItem(task = huge, source = "invalid", evidence = huge) },
            materials = List(120) { "m".repeat(300) },
            nextSteps = List(60) { huge },
            unknowns = listOf("  ", "Bag appears unopened while voice claims boiled"),
        )
        val clamped = SnapshotValidation.validateAndClampDraft(draft, "gemini-4-hydrogen", "en")
        assertEquals(200, clamped.title.length)
        assertEquals(2000, clamped.summary.length)
        assertEquals(50, clamped.completed.size)
        assertEquals(500, clamped.completed.first().task.length)
        assertEquals("user", clamped.completed.first().source)
        assertEquals(100, clamped.materials.size)
        assertEquals(200, clamped.materials.first().length)
        assertEquals(50, clamped.nextSteps.size)
        assertEquals(1, clamped.unknowns.size)
        assertTrue(clamped.unknowns.first().contains("unopened"))
        assertNotNull(clamped.schemaVersion)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankTitle() {
        SnapshotValidation.validateAndClampDraft(
            SnapshotDraft(title = "   ", summary = "Valid summary"),
            "gemini-4-hydrogen",
            "en",
        )
    }

    @Test
    fun normalizesTypedNote() {
        assertNull(SnapshotValidation.normalizeTypedNote(null))
        assertNull(SnapshotValidation.normalizeTypedNote("   "))
        assertEquals("Placed board", SnapshotValidation.normalizeTypedNote("  Placed board  "))
        assertEquals(1000, SnapshotValidation.normalizeTypedNote("n".repeat(1500))?.length)
    }

    @Test
    fun normalizesPreviousState() {
        assertNull(SnapshotValidation.normalizePreviousState(""))
        assertEquals("v1 summary", SnapshotValidation.normalizePreviousState("  v1 summary  "))
        assertEquals(2000, SnapshotValidation.normalizePreviousState("p".repeat(2500))?.length)
    }

    @Test
    fun validatesResumeQuestionAndAnswer() {
        assertNull(SnapshotValidation.normalizeQuestion("   "))
        assertEquals(400, SnapshotValidation.normalizeQuestion("q".repeat(500))?.length)
        val validated = SnapshotValidation.validateResumeAnswer(
            ResumeAnswer(answer = "  Not confirmed yet.  ", grounded = false, citations = listOf("unknown: sensor", "  ")),
        )
        assertEquals("Not confirmed yet.", validated.answer)
        assertEquals(1, validated.citations.size)
    }

    @Test
    fun clampsAndFiltersVisualHighlights() {
        val draft = SnapshotDraft(
            title = "Pasta check",
            summary = "Bag sealed",
            highlights = listOf(
                VisualHighlight("Sealed bag", listOf(100, 200, 600, 700), "contradiction", 5),
                VisualHighlight("Inverted box", listOf(500, 200, 100, 700), "evidence", 0),
                VisualHighlight("Wrong size", listOf(100, 200), "evidence", 0),
                VisualHighlight("Out of range", listOf(-50, -10, 1200, 1300), "weird", -2),
            ),
        )
        val clamped = SnapshotValidation.validateAndClampDraft(draft, "gemini-3.5-flash-lite", "en", photoCount = 2)
        assertEquals(2, clamped.highlights.size)
        assertEquals(1, clamped.highlights[0].photoIndex)
        assertEquals("contradiction", clamped.highlights[0].kind)
        assertEquals(listOf(0, 0, 1000, 1000), clamped.highlights[1].box_2d)
        assertEquals("evidence", clamped.highlights[1].kind)
        assertEquals(0, clamped.highlights[1].photoIndex)
    }
}
