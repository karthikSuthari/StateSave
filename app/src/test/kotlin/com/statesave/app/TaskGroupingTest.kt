package com.statesave.app

import com.statesave.app.data.AnalyzeClient
import com.statesave.app.data.Snapshot
import com.statesave.app.data.buildTaskChains
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskGroupingTest {
    private fun snap(id: String, title: String, updated: Long) = Snapshot(
        id = id,
        title = title,
        summary = "Summary $id",
        completed = emptyList(),
        inProgress = emptyList(),
        materials = emptyList(),
        nextSteps = emptyList(),
        unknowns = emptyList(),
        model = "gemini-3.5-flash-lite",
        schemaVersion = 1,
        language = "en",
        userEdited = false,
        userNotes = "",
        createdAtMillis = updated,
        updatedAtMillis = updated,
    )

    @Test
    fun groupsCheckpointChainUnderSingleCard() {
        val v1 = snap("s1", "Arduino v1", 1000L)
        val v2 = snap("s2", "Arduino v2", 2000L)
        val v3 = snap("s3", "Arduino v3", 3000L)
        val other = snap("p1", "Pasta", 1500L)

        val chains = buildTaskChains(
            snapshots = listOf(v2, other, v3, v1),
            parentIds = mapOf("s2" to "s1", "s3" to "s2"),
        )
        assertEquals(2, chains.size)
        assertEquals("s1", chains[0].rootId)
        assertEquals(listOf("s1", "s2", "s3"), chains[0].orderedCheckpoints.map { it.id })
        assertEquals("s3", chains[0].latest.id)
        assertEquals("p1", chains[1].rootId)
    }

    @Test
    fun handlesDeletedParentAndCyclesSafely() {
        val orphan = snap("c1", "Orphan", 1000L)
        val a = snap("a", "A", 2000L)
        val b = snap("b", "B", 3000L)
        val chains = buildTaskChains(
            snapshots = listOf(orphan, a, b),
            parentIds = mapOf("c1" to "deleted_id", "a" to "b", "b" to "a"),
        )
        assertEquals(2, chains.size)
        assertEquals("c1", chains[1].rootId)
        assertEquals(2, chains[0].orderedCheckpoints.size)
    }

    @Test
    fun validatesAndNormalizesRuntimeServerUrls() {
        assertEquals("http://192.168.137.1:8080/", AnalyzeClient.normalizeBaseUrl("http://192.168.137.1:8080"))
        assertEquals("https://relay.example.com/", AnalyzeClient.normalizeBaseUrl("  https://relay.example.com/  "))
        assertNull(AnalyzeClient.normalizeBaseUrl("ftp://bad"))
        assertNull(AnalyzeClient.normalizeBaseUrl("not a url"))
    }
}
