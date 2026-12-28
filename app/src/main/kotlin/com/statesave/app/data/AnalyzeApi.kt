package com.statesave.app.data

import com.statesave.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

interface StateSaveApiService {
    @Multipart
    @POST("api/analyze")
    suspend fun analyze(
        @Header("Authorization") authorization: String,
        @Part photos: List<MultipartBody.Part>,
        @Part audio: MultipartBody.Part?,
        @Part("note") note: RequestBody?,
        @Part("previousState") previousState: RequestBody?,
        @Part("language") language: RequestBody,
    ): SnapshotDraft

    @Multipart
    @POST("api/resume")
    suspend fun askResume(
        @Header("Authorization") authorization: String,
        @Part("snapshotContext") snapshotContext: RequestBody,
        @Part("question") question: RequestBody?,
        @Part audio: MultipartBody.Part?,
        @Part("language") language: RequestBody,
    ): ResumeAnswer
}

class AnalyzeClient(
    private val json: Json = Json { ignoreUnknownKeys = true },
    initialBaseUrl: String = BuildConfig.API_BASE_URL,
    private val localKeyStore: LocalKeyStore? = null,
    private val directClient: DirectGeminiClient = DirectGeminiClient(json),
) {
    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var currentBaseUrl: String = normalizeBaseUrl(initialBaseUrl) ?: BuildConfig.API_BASE_URL

    @Volatile
    private var api: StateSaveApiService = buildService(currentBaseUrl)

    fun baseUrl(): String = currentBaseUrl

    fun updateBaseUrl(rawUrl: String): Boolean {
        val normalized = normalizeBaseUrl(rawUrl) ?: return false
        currentBaseUrl = normalized
        api = buildService(normalized)
        return true
    }

    private fun buildService(url: String): StateSaveApiService = Retrofit.Builder()
        .baseUrl(url)
        .client(okHttp)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(StateSaveApiService::class.java)

    suspend fun analyzeCapture(
        idToken: String,
        photoFiles: List<File>,
        photoMime: String = "image/jpeg",
        audioFile: File?,
        audioMime: String?,
        typedNote: String? = null,
        previousState: String? = null,
        language: String = "en",
    ): SnapshotDraft {
        val userKey = localKeyStore?.getApiKey()
        if (!userKey.isNullOrBlank()) {
            val models = localKeyStore.getModelOrder()
            return withContext(Dispatchers.IO) {
                directClient.analyzeCapture(
                    apiKey = userKey,
                    modelOrder = models,
                    photoFiles = photoFiles,
                    photoMime = photoMime,
                    audioFile = audioFile,
                    audioMime = audioMime,
                    typedNote = typedNote,
                    previousState = previousState,
                    language = language,
                )
            }
        }

        val validPhotos = photoFiles.filter { it.exists() && it.length() > 0L }.take(3)
        require(validPhotos.isNotEmpty()) { "At least one photo is required." }

        val photoParts = validPhotos.mapIndexed { idx, file ->
            MultipartBody.Part.createFormData(
                name = "photo",
                filename = "photo_${idx}_${file.name}",
                body = file.asRequestBody(photoMime.toMediaType()),
            )
        }
        val audioPart = if (audioFile != null && audioFile.exists() && audioFile.length() > 0L) {
            val mime = (audioMime ?: "audio/m4a").let { if (it == "audio/mp4") "audio/m4a" else it }
            MultipartBody.Part.createFormData(
                name = "audio",
                filename = audioFile.name,
                body = audioFile.asRequestBody(mime.toMediaType()),
            )
        } else {
            null
        }
        val noteBody = typedNote?.trim()?.take(1000)?.takeIf { it.isNotEmpty() }
            ?.toRequestBody("text/plain".toMediaType())
        val prevBody = previousState?.trim()?.take(2000)?.takeIf { it.isNotEmpty() }
            ?.toRequestBody("text/plain".toMediaType())
        val langBody = language.toRequestBody("text/plain".toMediaType())

        val draft = api.analyze(
            authorization = "Bearer $idToken",
            photos = photoParts,
            audio = audioPart,
            note = noteBody,
            previousState = prevBody,
            language = langBody,
        )
        return SnapshotSchema.sanitizeDraft(draft)
    }

    suspend fun askResumeQuestion(
        idToken: String,
        snapshotContext: String,
        question: String?,
        audioFile: File?,
        language: String = "en",
    ): ResumeAnswer {
        val userKey = localKeyStore?.getApiKey()
        if (!userKey.isNullOrBlank()) {
            val models = localKeyStore.getModelOrder()
            return withContext(Dispatchers.IO) {
                directClient.askResumeQuestion(
                    apiKey = userKey,
                    modelOrder = models,
                    snapshotContext = snapshotContext,
                    question = question,
                    audioFile = audioFile,
                    language = language,
                )
            }
        }

        val ctxBody = snapshotContext.trim().take(2000).toRequestBody("text/plain".toMediaType())
        val qBody = question?.trim()?.take(400)?.takeIf { it.isNotEmpty() }
            ?.toRequestBody("text/plain".toMediaType())
        val audioPart = if (audioFile != null && audioFile.exists() && audioFile.length() > 0L) {
            MultipartBody.Part.createFormData(
                name = "audio",
                filename = audioFile.name,
                body = audioFile.asRequestBody("audio/m4a".toMediaType()),
            )
        } else {
            null
        }
        val langBody = language.toRequestBody("text/plain".toMediaType())
        return api.askResume(
            authorization = "Bearer $idToken",
            snapshotContext = ctxBody,
            question = qBody,
            audio = audioPart,
            language = langBody,
        )
    }

    fun friendlyErrorMessage(throwable: Throwable): String = when (throwable) {
        is DirectGeminiException -> throwable.message
        is HttpException -> {
            val raw = runCatching { throwable.response()?.errorBody()?.string() }.getOrNull().orEmpty()
            val parsed = runCatching { json.decodeFromString<ApiErrorResponse>(raw) }.getOrNull()
            when {
                parsed?.code == "NOT_CONFIGURED" ->
                    "No Gemini API key configured yet. Tap Settings (⚙️) to add your own free Gemini API key."
                parsed != null && parsed.error.isNotBlank() -> parsed.error
                throwable.code() == 429 -> "Rate limit reached. Wait a moment and retry."
                throwable.code() == 401 -> "Sign-in session expired. Retry to refresh."
                else -> "Server error (HTTP ${throwable.code()}). Please retry."
            }
        }
        is SocketTimeoutException -> "Analysis timed out. Check connection and retry."
        is UnknownHostException, is ConnectException ->
            "Cannot reach relay at $currentBaseUrl. Add your free Gemini API key in Settings (⚙️) to run directly on-device."
        is SerializationException -> "Received invalid JSON from server. Please retry."
        is IOException -> "Network error while analyzing. Check connection and retry."
        else -> throwable.message ?: "Could not analyze capture. Please retry."
    }

    companion object {
        fun normalizeBaseUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return null
            if (trimmed.length < 10 || trimmed.contains(" ")) return null
            return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
        }
    }
}
