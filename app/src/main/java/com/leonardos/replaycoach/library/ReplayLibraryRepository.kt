package com.leonardos.replaycoach.library

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.File

class ReplayLibraryRepository(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    fun loadClips(): List<ReplayClip> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        loadMediaStoreClips()
    } else {
        loadLegacyClips()
    }

    fun delete(clip: ReplayClip): Boolean = if (clip.uri.authority == "media") {
        resolver.delete(clip.uri, null, null) > 0
    } else {
        findLegacyFile(clip.displayName)?.delete() == true
    }

    fun rename(clip: ReplayClip, requestedName: String): Boolean {
        val safeBase = requestedName
            .removeSuffix(".mp4")
            .replace(Regex("[^A-Za-z0-9 _-]"), "")
            .trim()
            .take(60)
        if (safeBase.isBlank()) return false
        val fileName = "$safeBase.mp4"
        return if (clip.uri.authority == "media") {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            }
            resolver.update(clip.uri, values, null, null) > 0
        } else {
            val source = findLegacyFile(clip.displayName) ?: return false
            source.renameTo(File(source.parentFile, fileName))
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun loadMediaStoreClips(): List<ReplayClip> {
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
        )
        val clips = mutableListOf<ReplayClip>()
        resolver.query(
            collection,
            projection,
            "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("${Environment.DIRECTORY_MOVIES}/ReplayCoach/%"),
            "${MediaStore.Video.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val name = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val duration = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val size = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val date = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
            val width = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
            val height = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
            while (cursor.moveToNext()) {
                clips += ReplayClip(
                    uri = ContentUris.withAppendedId(collection, cursor.getLong(id)),
                    displayName = cursor.getString(name),
                    durationMs = cursor.getLong(duration),
                    sizeBytes = cursor.getLong(size),
                    createdAtMs = cursor.getLong(date) * 1_000L,
                    width = cursor.getInt(width),
                    height = cursor.getInt(height),
                )
            }
        }
        return clips
    }

    private fun loadLegacyClips(): List<ReplayClip> = legacyDirectories()
        .flatMap { directory -> directory.listFiles()?.toList().orEmpty() }
        .filter { it.isFile && it.extension.equals("mp4", ignoreCase = true) }
        .distinctBy { it.absolutePath }
        .map { file ->
            val metadata = readMetadata(file)
            ReplayClip(
                uri = Uri.Builder()
                    .scheme("content")
                    .authority("${appContext.packageName}.clips")
                    .appendPath("clip")
                    .appendPath(file.name)
                    .build(),
                displayName = file.name,
                durationMs = metadata.durationMs,
                sizeBytes = file.length(),
                createdAtMs = file.lastModified(),
                width = metadata.width,
                height = metadata.height,
            )
        }
        .sortedByDescending(ReplayClip::createdAtMs)

    private fun readMetadata(file: File): VideoMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            VideoMetadata(
                durationMs = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION,
                )?.toLongOrNull() ?: 0L,
                width = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
                )?.toIntOrNull() ?: 0,
                height = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
                )?.toIntOrNull() ?: 0,
            )
        } catch (_: RuntimeException) {
            VideoMetadata(0, 0, 0)
        } finally {
            retriever.release()
        }
    }

    private fun findLegacyFile(name: String): File? = legacyDirectories()
        .map { File(it, name) }
        .firstOrNull(File::isFile)

    private fun legacyDirectories(): List<File> = buildList {
        appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.let {
            add(File(it, "ReplayCoach"))
        }
        add(File(appContext.filesDir, "ReplayCoach"))
    }

    private data class VideoMetadata(val durationMs: Long, val width: Int, val height: Int)
}
