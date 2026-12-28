package com.statesave.server

import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.toByteArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private class SimpleRateLimiter(
    private val maxPerMinute: Int = 10,
) {
    private val buckets = ConcurrentHashMap<String, ArrayDeque<Long>>()

    fun allow(key: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val windowStart = nowMs - 60_000L
        val deque = buckets.computeIfAbsent(key) { ArrayDeque() }
        synchronized(deque) {
            while (deque.isNotEmpty() && deque.first() < windowStart) {
                deque.removeFirst()
            }
            if (deque.size >= maxPerMinute) return false
            deque.addLast(nowMs)
            return true
        }
    }
}

private fun loadDotEnv(): Map<String, String> {
    val candidates = listOf(File(".env"), File("../.env"))
    val envFile = candidates.firstOrNull { it.isFile } ?: return emptyMap()
    val result = mutableMapOf<String, String>()
    envFile.forEachLine { raw ->
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) return@forEachLine
        val idx = line.indexOf('=')
        if (idx <= 0) return@forEachLine
        val key = line.substring(0, idx).trim()
        val value = line.substring(idx + 1).trim().removeSurrounding("\"").removeSurrounding("'")
        result[key] = value
    }
    return result
}

private fun envOrDot(dotEnv: Map<String, String>, key: String, default: String = ""): String =
    System.getenv(key)?.takeIf { it.isNotBlank() }
        ?: dotEnv[key]?.takeIf { it.isNotBlank() }
        ?: default

fun main() {
    val dotEnv = loadDotEnv()
    val apiKey = envOrDot(dotEnv, "GEMINI_API_KEY")
    val model = envOrDot(dotEnv, "GEMINI_MODEL", "gemini-4-hydrogen")
    val thinkingLevel = envOrDot(dotEnv, "GEMINI_THINKING_LEVEL", "medium")
    val apiUrl = envOrDot(
        dotEnv,
        "GEMINI_API_BASE_URL",
        "https://generativelanguage.googleapis.com/v1/interactions",
    )
    val projectId = envOrDot(dotEnv, "GOOGLE_CLOUD_PROJECT", "statesave-hyd-2026")
    val port = envOrDot(dotEnv, "PORT", "8080").toIntOrNull() ?: 8080
    val devSkipAuth = envOrDot(dotEnv, "DEV_SKIP_AUTH", "false").equals("true", ignoreCase = true)

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val geminiClient = GeminiClient(
        apiKey = apiKey,
        model = model,
        thinkingLevel = thinkingLevel,
        apiUrl = apiUrl,
        json = json,
    )
    val tokenVerifier = FirebaseTokenVerifier(projectId = projectId, json = json)
    val rateLimiter = SimpleRateLimiter(maxPerMinute = 10)

    println(
        "StateSave relay starting on 0.0.0.0:$port | model=$model | thinking=$thinkingLevel | " +
            "configured=${geminiClient.isConfigured} | devSkipAuth=$devSkipAuth",
    )
    if (devSkipAuth) {
        println("WARNING: DEV_SKIP_AUTH=true — only use for isolated local fixture tests.")
    }

    embeddedServer(CIO, host = "0.0.0.0", port = port) {
        install(ContentNegotiation) {
            json(json)
        }
        install(StatusPages) {
            exception<Throwable> { call, cause ->
                println("ERROR route=${call.request.local.uri} type=${cause::class.simpleName}")
                call.respond(
                    HttpStatusCode.InternalServerError,
                    ApiError(
                        error = "Unexpected server error. Please retry.",
                        code = "INTERNAL_ERROR",
                        retryable = true,
                    ),
                )
            }
        }

        routing {
            get("/api/health") {
                call.respond(
                    HttpStatusCode.OK,
                    HealthResponse(
                        status = "ok",
                        model = model,
                        configured = geminiClient.isConfigured,
                    ),
                )
            }

            post("/api/analyze") {
                val startMs = System.currentTimeMillis()
                val uid = if (devSkipAuth) {
                    "dev-local-test"
                } else {
                    val authHeader = call.request.header("Authorization").orEmpty()
                    if (!authHeader.startsWith("Bearer ")) {
                        call.respond(
                            HttpStatusCode.Unauthorized,
                            ApiError("Missing Firebase ID token.", "UNAUTHORIZED", retryable = false),
                        )
                        return@post
                    }
                    val token = authHeader.removePrefix("Bearer ").trim()
                    try {
                        withContext(Dispatchers.IO) { tokenVerifier.verify(token) }
                    } catch (e: TokenVerificationException) {
                        println("AUTH_FAIL reason=${e.message}")
                        call.respond(
                            HttpStatusCode.Unauthorized,
                            ApiError("Invalid or expired sign-in token.", "UNAUTHORIZED", retryable = true),
                        )
                        return@post
                    }
                }

                if (!rateLimiter.allow(uid)) {
                    call.respond(
                        HttpStatusCode.TooManyRequests,
                        ApiError("Too many requests. Please wait a minute and retry.", "RATE_LIMITED", retryable = true),
                    )
                    return@post
                }

                val multipart = call.receiveMultipart(formFieldLimit = SnapshotValidation.MAX_TOTAL_PHOTO_BYTES + 65_536L)
                val photos = mutableListOf<Pair<ByteArray, String>>()
                var totalPhotoBytes = 0
                var audioBytes: ByteArray? = null
                var audioMime: String? = null
                var typedNote: String? = null
                var previousState: String? = null
                var language = "en"
                var validationError: String? = null

                multipart.forEachPart { part ->
                    try {
                        when (part) {
                            is PartData.FormItem -> {
                                when (part.name) {
                                    "language" -> language = SnapshotValidation.normalizeLanguage(part.value)
                                    "note" -> typedNote = SnapshotValidation.normalizeTypedNote(part.value)
                                    "previousState" -> previousState = SnapshotValidation.normalizePreviousState(part.value)
                                }
                            }
                            is PartData.FileItem -> {
                                when (part.name) {
                                    "photo" -> {
                                        val bytes = part.provider().toByteArray()
                                        if (photos.size >= SnapshotValidation.MAX_PHOTOS) {
                                            validationError = "At most ${SnapshotValidation.MAX_PHOTOS} photos are allowed."
                                        } else if (bytes.size > SnapshotValidation.MAX_PHOTO_BYTES) {
                                            validationError = "Each photo must be 3 MB or smaller."
                                        } else if (totalPhotoBytes + bytes.size > SnapshotValidation.MAX_TOTAL_PHOTO_BYTES) {
                                            validationError = "Combined photos exceed 6 MB limit."
                                        } else if (bytes.isNotEmpty()) {
                                            val mime = SnapshotValidation.normalizeImageMime(
                                                part.contentType?.toString(),
                                                part.originalFileName,
                                            )
                                            if (mime == null) {
                                                validationError = "Unsupported photo format. Use JPEG, PNG, or WebP."
                                            } else {
                                                photos.add(bytes to mime)
                                                totalPhotoBytes += bytes.size
                                            }
                                        }
                                    }
                                    "audio" -> {
                                        val bytes = part.provider().toByteArray()
                                        if (bytes.size > SnapshotValidation.MAX_AUDIO_BYTES) {
                                            validationError = "Audio exceeds 2 MB limit (max ~15 seconds)."
                                        } else if (bytes.isNotEmpty()) {
                                            val mime = SnapshotValidation.normalizeAudioMime(
                                                part.contentType?.toString(),
                                                part.originalFileName,
                                            )
                                            if (mime == null) {
                                                validationError = "Unsupported audio format. Use M4A, WAV, AAC, or MP3."
                                            } else {
                                                audioBytes = bytes
                                                audioMime = mime
                                            }
                                        }
                                    }
                                }
                            }
                            else -> Unit
                        }
                    } finally {
                        part.dispose()
                    }
                }

                if (validationError != null) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiError(validationError!!, "INVALID_INPUT", retryable = false),
                    )
                    return@post
                }
                if (photos.isEmpty()) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ApiError("At least one photo is required to analyze.", "MISSING_PHOTO", retryable = false),
                    )
                    return@post
                }

                try {
                    val draft = withContext(Dispatchers.IO) {
                        geminiClient.analyze(
                            photos = photos,
                            audioBytes = audioBytes,
                            audioMime = audioMime,
                            typedNote = typedNote,
                            previousState = previousState,
                            language = language,
                        )
                    }
                    val elapsedMs = System.currentTimeMillis() - startMs
                    println(
                        "POST /api/analyze 200 ${elapsedMs}ms photos=${photos.size}(${totalPhotoBytes}B) " +
                            "audio=${audioBytes?.size ?: 0}B noteLen=${typedNote?.length ?: 0} " +
                            "hasPrev=${previousState != null} " +
                            "completed=${draft.completed.size} unknowns=${draft.unknowns.size} " +
                            "highlights=${draft.highlights.size}",
                    )
                    call.respond(HttpStatusCode.OK, draft)
                } catch (e: GeminiException) {
                    val elapsedMs = System.currentTimeMillis() - startMs
                    println("POST /api/analyze ${e.httpStatus} ${elapsedMs}ms code=${e.errorCode}")
                    call.respond(
                        HttpStatusCode.fromValue(e.httpStatus),
                        ApiError(e.message, e.errorCode, e.retryable),
                    )
                }
            }

            post("/api/resume") {
                val startMs = System.currentTimeMillis()
                val uid = if (devSkipAuth) {
                    "dev-local-test"
                } else {
                    val authHeader = call.request.header("Authorization").orEmpty()
                    if (!authHeader.startsWith("Bearer ")) {
                        call.respond(
                            HttpStatusCode.Unauthorized,
                            ApiError("Missing Firebase ID token.", "UNAUTHORIZED", retryable = false),
                        )
                        return@post
                    }
                    val token = authHeader.removePrefix("Bearer ").trim()
                    try {
                        withContext(Dispatchers.IO) { tokenVerifier.verify(token) }
                    } catch (e: TokenVerificationException) {
                        println("AUTH_FAIL route=/api/resume reason=${e.message}")
                        call.respond(
                            HttpStatusCode.Unauthorized,
                            ApiError("Invalid or expired sign-in token.", "UNAUTHORIZED", retryable = true),
                        )
                        return@post
                    }
                }

                if (!rateLimiter.allow(uid)) {
                    call.respond(
                        HttpStatusCode.TooManyRequests,
                        ApiError("Too many requests. Please wait a minute and retry.", "RATE_LIMITED", retryable = true),
                    )
                    return@post
                }

                val multipart = call.receiveMultipart(formFieldLimit = SnapshotValidation.MAX_AUDIO_BYTES + 65_536L)
                var snapshotContext: String? = null
                var question: String? = null
                var audioBytes: ByteArray? = null
                var audioMime: String? = null
                var language = "en"
                var validationError: String? = null

                multipart.forEachPart { part ->
                    try {
                        when (part) {
                            is PartData.FormItem -> when (part.name) {
                                "snapshotContext" -> snapshotContext = SnapshotValidation.normalizePreviousState(part.value)
                                "question" -> question = SnapshotValidation.normalizeQuestion(part.value)
                                "language" -> language = SnapshotValidation.normalizeLanguage(part.value)
                            }
                            is PartData.FileItem -> if (part.name == "audio") {
                                val bytes = part.provider().toByteArray()
                                if (bytes.size > SnapshotValidation.MAX_AUDIO_BYTES) {
                                    validationError = "Audio question exceeds 2 MB limit."
                                } else if (bytes.isNotEmpty()) {
                                    val mime = SnapshotValidation.normalizeAudioMime(
                                        part.contentType?.toString(),
                                        part.originalFileName,
                                    )
                                    if (mime == null) {
                                        validationError = "Unsupported audio format."
                                    } else {
                                        audioBytes = bytes
                                        audioMime = mime
                                    }
                                }
                            }
                            else -> Unit
                        }
                    } finally {
                        part.dispose()
                    }
                }

                if (validationError != null) {
                    call.respond(HttpStatusCode.BadRequest, ApiError(validationError!!, "INVALID_INPUT", retryable = false))
                    return@post
                }
                val validContext = snapshotContext
                if (validContext.isNullOrBlank()) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("Saved snapshot context is required.", "MISSING_CONTEXT", retryable = false))
                    return@post
                }
                if (question.isNullOrBlank() && (audioBytes == null || audioBytes!!.isEmpty())) {
                    call.respond(HttpStatusCode.BadRequest, ApiError("Type or record a question first.", "MISSING_QUESTION", retryable = false))
                    return@post
                }

                try {
                    val answer = withContext(Dispatchers.IO) {
                        geminiClient.answerResumeQuestion(
                            snapshotContext = validContext,
                            question = question,
                            audioBytes = audioBytes,
                            audioMime = audioMime,
                            language = language,
                        )
                    }
                    val elapsedMs = System.currentTimeMillis() - startMs
                    println(
                        "POST /api/resume 200 ${elapsedMs}ms lang=$language " +
                            "audio=${audioBytes?.size ?: 0}B qLen=${question?.length ?: 0} grounded=${answer.grounded}",
                    )
                    call.respond(HttpStatusCode.OK, answer)
                } catch (e: GeminiException) {
                    val elapsedMs = System.currentTimeMillis() - startMs
                    println("POST /api/resume ${e.httpStatus} ${elapsedMs}ms code=${e.errorCode}")
                    call.respond(
                        HttpStatusCode.fromValue(e.httpStatus),
                        ApiError(e.message, e.errorCode, e.retryable),
                    )
                }
            }
        }
    }.start(wait = true)
}
