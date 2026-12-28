package com.statesave.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import com.statesave.app.BuildConfig
import java.io.File
import java.io.FileOutputStream

data class DemoFixture(
    val id: String,
    val label: String,
    val description: String,
    val imageAsset: String,
    val audioAsset: String,
)

object MediaHelper {
    const val MAX_PHOTO_DIMENSION = 1024
    const val JPEG_QUALITY = 78
    const val MAX_AUDIO_DURATION_MS = 15_000

    /** Debug-only synthetic fixtures bundled under app/src/debug/assets/fixtures/. */
    val debugFixtures: List<DemoFixture> = if (BuildConfig.DEBUG) {
        listOf(
            DemoFixture(
                id = "arduino",
                label = "Arduino Bench (Normal)",
                description = "Board wired, blue sensor loose — normal partial progress",
                imageAsset = "fixtures/sample_1_arduino_bench.jpg",
                audioAsset = "fixtures/sample_1_arduino_note.m4a",
            ),
            DemoFixture(
                id = "shelf",
                label = "Shelf Assembly",
                description = "Side panels upright, loose shelves & fasteners",
                imageAsset = "fixtures/sample_2_shelf_assembly.jpg",
                audioAsset = "fixtures/sample_2_shelf_note.m4a",
            ),
            DemoFixture(
                id = "pasta_contradiction",
                label = "Pasta (Disagreement Test)",
                description = "Audio claims boiled; photo shows unopened bag & stove OFF",
                imageAsset = "fixtures/sample_3_pasta_contradiction.jpg",
                audioAsset = "fixtures/sample_3_pasta_contradiction_note.m4a",
            ),
        )
    } else {
        emptyList()
    }

    fun copyAndCompressPhoto(context: Context, uri: Uri): File {
        val tempIn = File.createTempFile("pick_", ".jpg", context.cacheDir)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempIn).use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Could not read selected photo.")
        return try {
            compressJpegFile(context, tempIn)
        } finally {
            tempIn.delete()
        }
    }

    fun compressJpegFile(context: Context, sourceFile: File): File {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_PHOTO_DIMENSION * 2 ||
            bounds.outHeight / sampleSize > MAX_PHOTO_DIMENSION * 2
        ) {
            sampleSize *= 2
        }

        val decoded = BitmapFactory.decodeFile(
            sourceFile.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sampleSize },
        ) ?: throw IllegalStateException("Could not decode image.")

        val rotated = applyExifRotation(decoded, sourceFile.absolutePath)
        val scaled = scaleDown(rotated, MAX_PHOTO_DIMENSION)

        val outFile = File(context.cacheDir, "capture_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        }
        if (scaled !== rotated) scaled.recycle()
        if (rotated !== decoded) rotated.recycle()
        decoded.recycle()
        return outFile
    }

    fun loadDebugFixture(context: Context, fixture: DemoFixture): Pair<File, File> {
        val imageFile = File(context.cacheDir, "fixture_${fixture.id}.jpg")
        val audioFile = File(context.cacheDir, "fixture_${fixture.id}.m4a")
        context.assets.open(fixture.imageAsset).use { input ->
            FileOutputStream(imageFile).use { output -> input.copyTo(output) }
        }
        context.assets.open(fixture.audioAsset).use { input ->
            FileOutputStream(audioFile).use { output -> input.copyTo(output) }
        }
        val compressed = compressJpegFile(context, imageFile)
        imageFile.delete()
        return compressed to audioFile
    }

    private fun applyExifRotation(bitmap: Bitmap, path: String): Bitmap {
        val orientation = runCatching {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxSide.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}

class AudioRecorderHelper(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    fun startRecording(onMaxDurationReached: () -> Unit): File {
        stopRecording()
        val file = File(context.cacheDir, "note_${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioSamplingRate(44_100)
            mr.setAudioEncodingBitRate(64_000)
            mr.setAudioChannels(1)
            mr.setMaxDuration(MediaHelper.MAX_AUDIO_DURATION_MS)
            mr.setOutputFile(file.absolutePath)
            mr.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    onMaxDurationReached()
                }
            }
            mr.prepare()
            mr.start()
            recorder = mr
            currentFile = file
            return file
        } catch (e: Exception) {
            runCatching { mr.release() }
            file.delete()
            throw e
        }
    }

    fun stopRecording(): File? {
        val mr = recorder ?: return null
        val file = currentFile
        recorder = null
        currentFile = null
        return try {
            mr.stop()
            file?.takeIf { it.exists() && it.length() > 0L }
        } catch (_: RuntimeException) {
            file?.delete()
            null
        } finally {
            runCatching { mr.release() }
        }
    }

    fun release() {
        stopRecording()
    }
}

class AudioPreviewPlayer {
    private var player: MediaPlayer? = null

    fun play(file: File, onComplete: () -> Unit) {
        stop()
        player = MediaPlayer().apply {
            setDataSource(file.absolutePath)
            setOnCompletionListener {
                stop()
                onComplete()
            }
            prepare()
            start()
        }
    }

    fun stop() {
        player?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
            }
            runCatching { mp.release() }
        }
        player = null
    }
}
