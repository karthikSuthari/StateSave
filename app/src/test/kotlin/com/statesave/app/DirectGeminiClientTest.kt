package com.statesave.app

import com.statesave.app.data.DirectGeminiClient
import com.statesave.app.data.LocalKeyStore
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DirectGeminiClientTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun sanitizeModelOrderRejectsPaidModelsAndDeduplicates() {
        val result = LocalKeyStore.sanitizeModelOrder(
            "gemini-4-carbon, gemini-3.5-flash-lite, gemini-4-neon, gemini-3.8-flash, gemini-3.5-flash-lite, gemini-4-argon",
        )
        assertEquals(listOf("gemini-3.5-flash-lite", "gemini-3.8-flash"), result)
        assertFalse(result.any { it.contains("carbon") || it.contains("neon") || it.contains("argon") })
    }

    @Test
    fun sanitizeModelOrderDefaultsWhenEmptyOrAllPaid() {
        assertEquals(LocalKeyStore.FREE_TIER_MODELS, LocalKeyStore.sanitizeModelOrder(""))
        assertEquals(LocalKeyStore.FREE_TIER_MODELS, LocalKeyStore.sanitizeModelOrder("gemini-4-carbon,gemini-4-neon"))
    }

    @Test
    fun maskApiKeyHidesMiddleCharacters() {
        assertNull(LocalKeyStore.maskApiKey("   "))
        assertEquals("AIza••••9x2Q", LocalKeyStore.maskApiKey("AIzaSyDummyKey1234569x2Q"))
        assertEquals("••••56", LocalKeyStore.maskApiKey("123456"))
    }

    @Test
    fun extractTextFromInteractionStripsMarkdownFences() {
        val raw = """
            {
              "steps": [
                { "type": "thinking", "content": [{ "type": "text", "text": "ignore me" }] },
                { "type": "model_output", "content": [{ "type": "text", "text": "```json\n{\"title\":\"Test\"}\n```" }] }
              ]
            }
        """.trimIndent()
        assertEquals("{\"title\":\"Test\"}", DirectGeminiClient.extractTextFromInteraction(raw, json))
    }
}
