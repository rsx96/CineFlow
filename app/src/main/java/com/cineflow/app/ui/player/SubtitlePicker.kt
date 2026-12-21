package com.cineflow.app.ui.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.cineflow.app.R
import com.cineflow.app.playback.subtitle.ConfirmedSubtitleTrack
import com.cineflow.app.playback.subtitle.UploadedSubtitleSupport

/** Outcome of one SAF document selection. No URI or file content is exposed to UI text. */
internal sealed interface SubtitlePickResult {
    data class Picked(val track: ConfirmedSubtitleTrack) : SubtitlePickResult
    data object Cancelled : SubtitlePickResult
    data class Failed(@StringRes val messageRes: Int) : SubtitlePickResult
}

/**
 * Shared Storage Access Framework picker for one `.srt` / `.vtt` document per playback session.
 * It validates only the document display name, confirms the URI is readable, and takes read-only
 * persistable permission when the provider grants it. The document URI is kept only in the
 * returned track's in-memory source string; it is never logged or persisted.
 */
@Composable
internal fun rememberSubtitlePicker(
    onResult: (SubtitlePickResult) -> Unit,
): ActivityResultLauncher<Array<String>> {
    val context = LocalContext.current
    return rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked: Uri? ->
        val uri = picked
        if (uri == null) {
            onResult(SubtitlePickResult.Cancelled)
            return@rememberLauncherForActivityResult
        }
        val name = displayName(context, uri)
        if (!UploadedSubtitleSupport.isSupported(name)) {
            onResult(SubtitlePickResult.Failed(R.string.subtitle_upload_unsupported))
            return@rememberLauncherForActivityResult
        }
        val readable = try {
            context.contentResolver.openInputStream(uri)?.use { true } ?: false
        } catch (_: Throwable) {
            false
        }
        if (!readable) {
            onResult(SubtitlePickResult.Failed(R.string.subtitle_upload_unreadable))
            return@rememberLauncherForActivityResult
        }
        // Only the read permission actually needed for Media3 to fetch the document. Some providers
        // do not offer a persistable grant; the temporary SAF grant still covers this session.
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
        } catch (_: Throwable) {
        }
        val track = UploadedSubtitleSupport.buildTrack(uri.toString(), name)
        if (track == null) {
            onResult(SubtitlePickResult.Failed(R.string.subtitle_upload_failed))
            return@rememberLauncherForActivityResult
        }
        onResult(SubtitlePickResult.Picked(track))
    }
}

private fun displayName(context: Context, uri: Uri): String? = try {
    context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) cursor.getString(index) else null
        } else {
            null
        }
    }
} catch (_: Throwable) {
    null
}

internal fun subtitlePickerTypes(): Array<String> = UploadedSubtitleSupport.PICKER_MIME_TYPES.copyOf()
