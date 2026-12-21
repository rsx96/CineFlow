package com.cineflow.app.debug.experiment

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import com.cineflow.app.domain.download.DownloadedItem
import com.cineflow.app.ui.presentation.downloadExtension
import com.cineflow.app.ui.presentation.formatDownloadSize
import com.cineflow.app.ui.presentation.resolveDownloadFile
import java.io.File

/** Debug-only authority suffix; manifest uses ${applicationId}.debug.localdownload.fileprovider. */
internal const val DEBUG_LOCAL_DOWNLOAD_PROVIDER_AUTHORITY_SUFFIX = ".debug.localdownload.fileprovider"

internal fun debugLocalDownloadProviderAuthority(applicationId: String): String =
    applicationId + DEBUG_LOCAL_DOWNLOAD_PROVIDER_AUTHORITY_SUFFIX

internal data class DebugLocalDownloadSelection(
    val id: String,
    val title: String,
    val format: String,
    val sizeLabel: String?,
)

internal fun DownloadedItem.toDebugSelection(): DebugLocalDownloadSelection {
    val title = listOfNotNull(
        title?.takeIf { it.isNotBlank() } ?: id,
        seasonNumber?.let { season -> episodeNumber?.let { episode -> "S${season}E$episode" } },
    ).joinToString(" • ")
    return DebugLocalDownloadSelection(
        id = id,
        title = title,
        format = format ?: "UNKNOWN",
        sizeLabel = sizeBytes?.let(::formatDownloadSize),
    )
}

internal sealed interface DebugLocalDownloadValidation {
    data class Ready(
        val selection: DebugLocalDownloadSelection,
        val file: File,
        val mimeType: String,
    ) : DebugLocalDownloadValidation

    data class Rejected(val reason: String) : DebugLocalDownloadValidation
}

/**
 * Validates one completed download record for debug-only local content-URI handoff.
 * Uses existing safe path-resolution logic; never returns or logs raw paths.
 */
internal object DebugLocalDownloadValidator {

    fun validate(record: DownloadedItem, downloadsDir: File): DebugLocalDownloadValidation {
        val selection = record.toDebugSelection()
        val format = record.format
            ?: return DebugLocalDownloadValidation.Rejected("Download format is missing.")
        val extension = downloadExtension(format)
            ?: return DebugLocalDownloadValidation.Rejected("Download format is not supported for handoff.")
        if (extension != ".mp4") {
            return DebugLocalDownloadValidation.Rejected("Only completed MP4 downloads are supported for this experiment.")
        }
        val file = resolveDownloadFile(downloadsDir, record.fileName, format)
            ?: return DebugLocalDownloadValidation.Rejected("Selected download file is missing or unavailable.")
        if (!file.isFile || !file.canRead()) {
            return DebugLocalDownloadValidation.Rejected("Selected download file is missing or unavailable.")
        }
        return DebugLocalDownloadValidation.Ready(
            selection = selection,
            file = file,
            mimeType = DebugLocalDownloadIntentFactory.MIME_MP4,
        )
    }
}

internal data class DebugLocalDownloadIntentSpec(
    val action: String,
    val packageName: String,
    val mimeType: String,
    val uriString: String,
    val flags: Int,
    val hasClipData: Boolean,
    val extraKeys: Set<String>,
)

internal object DebugLocalDownloadIntentFactory {
    const val WVC_PACKAGE: String = "com.instantbits.cast.webvideo"
    const val MIME_MP4: String = "video/mp4"

    fun buildSpec(contentUri: Uri): DebugLocalDownloadIntentSpec {
        return buildSpecFromUriString(contentUri.toString())
    }

    /** Pure spec builder for tests; mirrors [buildIntent] contract without Android Uri stubs. */
    fun buildSpecFromUriString(uriString: String): DebugLocalDownloadIntentSpec {
        return DebugLocalDownloadIntentSpec(
            action = Intent.ACTION_VIEW,
            packageName = WVC_PACKAGE,
            mimeType = MIME_MP4,
            uriString = uriString,
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION,
            hasClipData = true,
            extraKeys = emptySet(),
        )
    }

    fun buildIntent(contentUri: Uri): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setPackage(WVC_PACKAGE)
            setDataAndType(contentUri, MIME_MP4)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // ClipData makes URI read grant propagation more reliable across receiver components.
            clipData = ClipData.newRawUri(null, contentUri)
        }
    }
}

/** Redacted UI state for debug-only local download content-URI handoff. Never contains path/URI values. */
internal sealed interface DebugLocalDownloadHandoffState {
    data object Idle : DebugLocalDownloadHandoffState

    data class Loading(
        val message: String = "Loading completed downloads...",
    ) : DebugLocalDownloadHandoffState

    data class RecordsLoaded(
        val records: List<DebugLocalDownloadSelection>,
    ) : DebugLocalDownloadHandoffState

    data class Selected(
        val selection: DebugLocalDownloadSelection,
    ) : DebugLocalDownloadHandoffState

    data class AwaitingShareConfirmation(
        val selection: DebugLocalDownloadSelection,
    ) : DebugLocalDownloadHandoffState

    data class Preparing(
        val selection: DebugLocalDownloadSelection,
    ) : DebugLocalDownloadHandoffState

    data class ReadyToLaunch(
        val selection: DebugLocalDownloadSelection,
        /** True while a handoff has been prepared/launched in this process; debug-only warning only. */
        val handoffArmed: Boolean,
    ) : DebugLocalDownloadHandoffState

    data class Launched(
        val selection: DebugLocalDownloadSelection,
        val handoffArmed: Boolean,
    ) : DebugLocalDownloadHandoffState

    data class WvcNotInstalled(
        val selection: DebugLocalDownloadSelection,
        val handoffArmed: Boolean,
    ) : DebugLocalDownloadHandoffState

    data class LaunchFailed(
        val selection: DebugLocalDownloadSelection,
        val handoffArmed: Boolean,
    ) : DebugLocalDownloadHandoffState

    data class Failed(
        val selection: DebugLocalDownloadSelection?,
        val reason: String,
    ) : DebugLocalDownloadHandoffState
}
