package com.aether.agent.agent

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore

data class LocalMediaItem(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val durationMs: Long
)

/**
 * Supports Content & Video Editing workflows: queries local video/audio files via MediaStore
 * and shares/imports them directly into CapCut, KineMaster, or other installed editors.
 */
object MediaWorkflowHelper {

    fun findRecentVideos(context: Context, limit: Int = 10): List<LocalMediaItem> {
        val items = mutableListOf<LocalMediaItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.DURATION
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)

                while (cursor.moveToNext() && items.size < limit) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    items.add(
                        LocalMediaItem(
                            uri = uri,
                            displayName = cursor.getString(nameCol) ?: "video.mp4",
                            mimeType = cursor.getString(mimeCol) ?: "video/*",
                            durationMs = cursor.getLong(durCol)
                        )
                    )
                }
            }
        }
        return items
    }

    fun shareMediaToEditor(context: Context, mediaUri: Uri, mimeType: String, editorPackage: String?): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, mediaUri)
                if (!editorPackage.isNullOrBlank()) {
                    setPackage(editorPackage)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openPlayStoreSearch(context: Context, query: String): Boolean {
        return runCatching {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("market://search?q=${Uri.encode(query)}&c=apps")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
