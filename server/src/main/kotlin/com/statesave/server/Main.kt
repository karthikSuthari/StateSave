package com.statesave.server

import io.ktor.http.ContentType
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
import io.ktor.server.response.respondText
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
    val model = envOrDot(dotEnv, "GEMINI_MODEL", "gemini-3.5-flash-lite")
    val fallbackModels = envOrDot(
        dotEnv,
        "GEMINI_MODELS",
        GeminiClient.FREE_TIER_MODELS.joinToString(","),
    ).split(",").map { it.trim() }.filter { it.isNotEmpty() }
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
        fallbackModels = fallbackModels,
    )
    val tokenVerifier = FirebaseTokenVerifier(projectId = projectId, json = json)
    val rateLimiter = SimpleRateLimiter(maxPerMinute = 10)

    println(
        "StateSave relay starting on 0.0.0.0:$port | models=${geminiClient.models.joinToString(",")} | thinking=$thinkingLevel | " +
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
            get("/") {
                call.respondText(
                    buildLandingHtml(
                        configured = geminiClient.isConfigured,
                        models = geminiClient.models,
                    ),
                    ContentType.Text.Html,
                )
            }

            get("/api/health") {
                call.respond(
                    HttpStatusCode.OK,
                    HealthResponse(
                        status = "ok",
                        model = geminiClient.models.first(),
                        models = geminiClient.models,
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

private fun buildLandingHtml(configured: Boolean, models: List<String>): String {
    val badgeColor = if (configured) "#10b981" else "#f59e0b"
    val badgeText = if (configured) "Live · Gemini Ready" else "Starting · Key Pending"
    val modelsHtml = models.joinToString(" → ") { "<code>$it</code>" }
    return """
<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>StateSave — Ctrl+Z for real-world tasks</title>
  <style>
    :root { color-scheme: dark; }
    * { box-sizing: border-box; }
    body { margin: 0; font-family: system-ui, -apple-system, Segoe UI, Roboto, sans-serif; background: #0f172a; color: #f1f5f9; line-height: 1.55; }
    .wrap { max-width: 820px; margin: 0 auto; padding: 48px 20px 64px; }
    .hero { display: flex; align-items: center; gap: 16px; margin-bottom: 12px; }
    .logo { width: 52px; height: 52px; border-radius: 14px; background: linear-gradient(135deg,#14b8a6,#0f766e 50%,#0c2d3e); display: grid; place-items: center; font-weight: 800; font-size: 20px; color: #fff; flex-shrink: 0; }
    h1 { margin: 0; font-size: 2rem; letter-spacing: -0.02em; }
    .sub { color: #94a3b8; margin: 0 0 22px; font-size: 1.05rem; }
    .pill { display: inline-flex; align-items: center; gap: 8px; background: #1e293b; border: 1px solid #334155; border-radius: 999px; padding: 6px 14px; font-size: 0.85rem; margin-bottom: 24px; }
    .dot { width: 9px; height: 9px; border-radius: 50%; background: $badgeColor; }
    .cta { display: flex; flex-wrap: wrap; gap: 12px; margin-bottom: 32px; }
    a.btn { text-decoration: none; font-weight: 600; padding: 12px 20px; border-radius: 12px; font-size: 0.95rem; }
    a.primary { background: #2dd4bf; color: #042f2e; }
    a.secondary { background: #1e293b; color: #f1f5f9; border: 1px solid #475569; }
    .card { background: #1e293b; border: 1px solid #334155; border-radius: 16px; padding: 20px 22px; margin-bottom: 18px; }
    h2 { margin: 0 0 10px; font-size: 1.1rem; color: #5eead4; }
    ol { margin: 0; padding-left: 20px; }
    li { margin-bottom: 8px; }
    code { background: #0b1220; color: #99f6e4; padding: 2px 6px; border-radius: 6px; font-size: 0.85rem; }
    table { width: 100%; border-collapse: collapse; font-size: 0.9rem; }
    th, td { text-align: left; padding: 8px 6px; border-bottom: 1px solid #334155; }
    th { color: #94a3b8; font-weight: 600; }
    .foot { color: #64748b; font-size: 0.85rem; margin-top: 28px; }
  </style>
</head>
<body>
  <div class="wrap">
    <div class="hero">
      <div class="logo">↩‖</div>
      <h1>StateSave</h1>
    </div>
    <p class="sub">Ctrl+Z for real-world tasks — native Android client + Cloud Run Kotlin/Ktor Gemini relay built for Gemini 4 Sprints Hyderabad.</p>
    <div class="pill"><span class="dot"></span><span>$badgeText · Cloud Run</span></div>
    <div class="cta">
      <a class="btn primary" href="https://github.com/karthikSuthari/StateSave/raw/main/releases/StateSave-v1.0.0.apk">Download Android APK (v1.0.0)</a>
      <a class="btn secondary" href="https://github.com/karthikSuthari/StateSave">GitHub Source &amp; README</a>
      <a class="btn secondary" href="/api/health">Health JSON</a>
    </div>
    <div class="card">
      <h2>Judge Test Instructions (2 Minutes)</h2>
      <ol>
        <li>Download and install the signed Android APK on any Android 7.0+ phone (no login screen — Anonymous Auth runs automatically).</li>
        <li><strong>Works out of the box</strong> against this Cloud Run HTTPS relay — or optionally paste your own free Gemini API key in <strong>⚙️ Settings</strong> (encrypted locally with Android Keystore AES-256-GCM).</li>
        <li>Tap <strong>New Capture</strong>, snap 1–3 photos of a workspace/object, add a voice or typed claim (try making a false claim like <em>"it's already plugged in/boiled"</em>), and watch StateSave flag contradictions in <code>unknowns</code> and draw red <code>box_2d</code> boxes directly on the photo.</li>
        <li>Save reviewed JSON to Firestore, test <strong>Before → After</strong> via <strong>Update State</strong>, ask a follow-up question, and tap <strong>Listen</strong> for offline on-device TTS.</li>
      </ol>
    </div>
    <div class="card">
      <h2>Fallback Model Chain</h2>
      <p style="margin:0">$modelsHtml</p>
    </div>
    <div class="card">
      <h2>Relay API Endpoints</h2>
      <table>
        <tr><th>Method</th><th>Path</th><th>Auth</th><th>Purpose</th></tr>
        <tr><td><code>GET</code></td><td><code>/api/health</code></td><td>Public</td><td>Readiness, active model fallback chain</td></tr>
        <tr><td><code>POST</code></td><td><code>/api/analyze</code></td><td>Firebase ID Token</td><td>1–3 photos + optional audio/note/previousState → validated draft + <code>box_2d</code></td></tr>
        <tr><td><code>POST</code></td><td><code>/api/resume</code></td><td>Firebase ID Token</td><td>Grounded follow-up Q&amp;A strictly from saved snapshot facts</td></tr>
      </table>
    </div>
    <p class="foot">Privacy: Photos and bounding boxes stay strictly on-device; only reviewed structured JSON is persisted per-UID in Firestore (<code>users/{uid}/snapshots/{id}</code>). Free-tier Gemini demo — synthetic/non-sensitive captures only.</p>
  </div>
</body>
</html>
    """.trimIndent()
}
