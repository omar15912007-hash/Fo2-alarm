package com.fajralarm.app.data

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.fajralarm.app.R
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class BuiltInSound(
    val resName: String,
    val displayName: String,
    val category: String
)

data class CustomSoundItem(
    val id: String,
    val displayName: String,
    val fileName: String
)

object SoundCatalog {

    private const val TAG = "SoundCatalog"
    const val DEFAULT_SOUND_ID = "siren"
    const val CUSTOM_PREFIX = "custom:"
    const val MAX_CUSTOM_SOUND_BYTES = 30L * 1024L * 1024L

    val REMOVED_MUSICAL_SOUNDS: Set<String> = setOf(
        "awakening",
        "sunshine",
        "picnic",
        "orkney",
        "happy_claps",
        "wordbeat_failure",
        "wordbeat_intro",
        "wordbeat_loop",
        "wordbeat_outro",
        "wordbeat_shuffle",
        "wordbeat_success",
        "fallbackring"
    )

    val builtInSounds: List<BuiltInSound> = listOf(
        // Loud
        BuiltInSound("siren", "Alarmy Loud Siren", "Loud"),
        BuiltInSound("loud1", "Super Loud 1", "Loud"),
        BuiltInSound("loud2", "Super Loud 2", "Loud"),
        BuiltInSound("loud3", "Super Loud 3", "Loud"),
        BuiltInSound("loud4", "Super Loud 4", "Loud"),
        BuiltInSound("loud5", "Super Loud 5", "Loud"),
        BuiltInSound("loud6", "Super Loud 6", "Loud"),
        BuiltInSound("loud7", "Super Loud 7", "Loud"),
        BuiltInSound("loud8", "Super Loud 8", "Loud"),
        BuiltInSound("fire_alarm", "Fire Alarm", "Loud"),
        BuiltInSound("noise", "White Noise Blast", "Loud"),
        // Classic
        BuiltInSound("digital_alarm", "Digital Alarm", "Classic"),
        BuiltInSound("analog_alarm", "Classic Bell Alarm", "Classic"),
        BuiltInSound("beep", "Urgent Beeps", "Classic"),
        // Nature
        BuiltInSound("rooster", "Morning Rooster", "Nature"),
        BuiltInSound("morning_park", "Morning Park Birds", "Nature"),
        BuiltInSound("sleepsound_light_rain", "Light Rain", "Nature")
    )

    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "wav", "ogg", "aac", "flac", "opus")

    fun isCustomSound(soundId: String): Boolean = soundId.startsWith(CUSTOM_PREFIX)

    fun extractCustomId(soundId: String): String? {
        if (!isCustomSound(soundId)) return null
        return soundId.removePrefix(CUSTOM_PREFIX).takeIf { it.isNotBlank() }
    }

    fun toCustomSoundId(customId: String): String = "$CUSTOM_PREFIX$customId"

    fun sanitizeSoundId(soundId: String?): String {
        if (soundId.isNullOrBlank()) return DEFAULT_SOUND_ID
        if (soundId in REMOVED_MUSICAL_SOUNDS) return DEFAULT_SOUND_ID
        return soundId
    }

    fun cleanDisplayNameFromFileName(rawName: String): String {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) return "Custom Ringtone"
        val dotIndex = trimmed.lastIndexOf('.')
        val stripped = if (dotIndex >= 0) {
            val ext = trimmed.substring(dotIndex + 1).lowercase()
            if (ext in AUDIO_EXTENSIONS) trimmed.substring(0, dotIndex) else trimmed
        } else {
            trimmed
        }
        return stripped.trim().ifEmpty { "Custom Ringtone" }
    }

    fun customSoundsDir(context: Context): File {
        return File(context.applicationContext.filesDir, "custom_sounds").apply {
            if (!exists()) mkdirs()
        }
    }

    fun importCustomSound(
        context: Context,
        uri: Uri,
        repository: AlarmRepository
    ): Result<CustomSoundItem> {
        val appContext = context.applicationContext
        val resolver = appContext.contentResolver

        var rawDisplayName = ""
        var reportedSize = -1L
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        rawDisplayName = cursor.getString(nameIdx) ?: ""
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        reportedSize = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        if (reportedSize > MAX_CUSTOM_SOUND_BYTES) {
            return Result.failure(IllegalArgumentException("Audio file exceeds 30 MB limit."))
        }

        val rawExt = rawDisplayName.substringAfterLast('.', "").lowercase()
        val sanitizedExt = rawExt.filter { it.isLetterOrDigit() }.takeIf { it.isNotEmpty() } ?: "audio"
        val id = UUID.randomUUID().toString()
        val targetFile = File(customSoundsDir(appContext), "$id.$sanitizedExt")

        return try {
            val inputStream = resolver.openInputStream(uri)
                ?: return Result.failure(IllegalStateException("Unable to open selected audio file."))

            inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(8192)
                    var totalBytes = 0L
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        totalBytes += read
                        if (totalBytes > MAX_CUSTOM_SOUND_BYTES) {
                            throw IllegalArgumentException("Audio file exceeds 30 MB limit.")
                        }
                        output.write(buffer, 0, read)
                    }
                    if (totalBytes == 0L) {
                        throw IllegalArgumentException("Selected audio file is empty.")
                    }
                }
            }

            // Validate that MediaPlayer can decode the imported file
            val validator = MediaPlayer()
            try {
                validator.setDataSource(targetFile.absolutePath)
                validator.prepare()
            } finally {
                runCatching { validator.release() }
            }

            val displayName = cleanDisplayNameFromFileName(rawDisplayName)
            val item = CustomSoundItem(id = id, displayName = displayName, fileName = targetFile.name)
            repository.addCustomSound(item)
            Result.success(item)
        } catch (e: Exception) {
            runCatching { if (targetFile.exists()) targetFile.delete() }
            Log.e(TAG, "Failed to import custom sound", e)
            Result.failure(e)
        }
    }

    fun deleteCustomSound(
        context: Context,
        customId: String,
        repository: AlarmRepository
    ) {
        val existing = repository.getCustomSounds().firstOrNull { it.id == customId }
        if (existing != null) {
            val file = File(customSoundsDir(context), existing.fileName)
            runCatching { if (file.exists()) file.delete() }
        }
        repository.deleteCustomSound(customId)

        val customSoundId = toCustomSoundId(customId)
        repository.getAllAlarms().forEach { alarm ->
            if (alarm.soundResName == customSoundId) {
                repository.saveOrUpdateAlarm(alarm.copy(soundResName = DEFAULT_SOUND_ID))
            }
        }
    }

    fun resolveDisplayName(
        context: Context,
        soundId: String,
        repository: AlarmRepository
    ): String {
        val sanitized = sanitizeSoundId(soundId)
        if (isCustomSound(sanitized)) {
            val customId = extractCustomId(sanitized)
            val match = repository.getCustomSounds().firstOrNull { it.id == customId }
            return match?.displayName ?: "Custom Ringtone"
        }
        return builtInSounds.firstOrNull { it.resName == sanitized }?.displayName
            ?: builtInSounds.first().displayName
    }

    fun createPreparedMediaPlayer(
        context: Context,
        soundId: String,
        repository: AlarmRepository,
        useAlarmUsage: Boolean = true,
        isLooping: Boolean = true
    ): MediaPlayer? {
        val appContext = context.applicationContext
        val sanitized = sanitizeSoundId(soundId)
        val audioAttributes = if (useAlarmUsage) {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        } else {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        }

        if (isCustomSound(sanitized)) {
            val customId = extractCustomId(sanitized)
            val customItem = repository.getCustomSounds().firstOrNull { it.id == customId }
            if (customItem != null) {
                val file = File(customSoundsDir(appContext), customItem.fileName)
                if (file.exists()) {
                    val customPlayer = runCatching {
                        MediaPlayer().apply {
                            setAudioAttributes(audioAttributes)
                            setDataSource(file.absolutePath)
                            this.isLooping = isLooping
                            prepare()
                        }
                    }.onFailure {
                        Log.w(TAG, "Failed to play custom sound ${customItem.fileName}, falling back to siren", it)
                    }.getOrNull()
                    if (customPlayer != null) return customPlayer
                }
            }
        }

        val rawName = if (isCustomSound(sanitized)) DEFAULT_SOUND_ID else sanitized
        val resId = appContext.resources.getIdentifier(rawName, "raw", appContext.packageName)
        val targetRes = if (resId != 0) resId else R.raw.siren

        return prepareRawMediaPlayer(appContext, targetRes, audioAttributes, isLooping)
            ?: if (targetRes != R.raw.siren) {
                prepareRawMediaPlayer(appContext, R.raw.siren, audioAttributes, isLooping)
            } else {
                null
            }
    }

    private fun prepareRawMediaPlayer(
        context: Context,
        resId: Int,
        audioAttributes: AudioAttributes,
        isLooping: Boolean
    ): MediaPlayer? {
        var player: MediaPlayer? = null
        return try {
            player = MediaPlayer().apply {
                setAudioAttributes(audioAttributes)
                context.resources.openRawResourceFd(resId).use { afd ->
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                }
                this.isLooping = isLooping
                prepare()
            }
            player
        } catch (e: Exception) {
            runCatching { player?.release() }
            Log.e(TAG, "Failed to prepare raw resource $resId", e)
            null
        }
    }
}
