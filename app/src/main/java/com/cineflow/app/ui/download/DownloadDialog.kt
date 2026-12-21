package com.cineflow.app.ui.download

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cineflow.app.domain.download.QualityChoice
import com.cineflow.app.ui.theme.CineFlowAccent

/** Controlled selection state for the quality dialog; survives recomposition while options are unchanged. */
internal class DownloadQualitySelectionState(initialIndex: Int) {
    private val _selectedIndex = mutableIntStateOf(initialIndex)
    val selectedIndex: Int get() = _selectedIndex.intValue
    fun select(index: Int) {
        _selectedIndex.intValue = index
    }
}

/**
 * Metadata-based label; positional numbering is only a fallback when no metadata exists.
 * Duplicate labels are disambiguated with the stable variant index, never by inventing metadata.
 */
internal fun qualityOptionLabel(option: QualityChoice, options: List<QualityChoice>): String {
    fun base(item: QualityChoice): String =
        item.displayLines.joinToString(" • ").ifEmpty { "Variant ${item.index + 1}" }
    val label = base(option)
    val collides = options.count { base(it) == label } > 1
    return if (collides) "$label (variant ${option.index + 1})" else label
}

/**
 * Shared, URL-free download presentation. Extracted unchanged from the player; the only addition
 * is the [DownloadUiPresentation.Resolving] branch used by details-screen source resolution.
 */
@Composable
fun DownloadDialog(
    presentation: DownloadUiPresentation,
    onSelectQuality: (Int) -> Unit,
    onConfirmDirectMedia: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Remember keyed by the option list: recomposition with unchanged options keeps the user's
    // selection, while a new master playlist starts from its deterministic first option.
    val qualityOptions = (presentation as? DownloadUiPresentation.QualityOptions)?.options
    val selection = remember(qualityOptions) {
        qualityOptions?.takeIf { it.isNotEmpty() }?.let { DownloadQualitySelectionState(it.first().index) }
    }
    val active = when (presentation) {
        DownloadUiPresentation.Unavailable,
        DownloadUiPresentation.Resolving,
        DownloadUiPresentation.Loading,
        is DownloadUiPresentation.QualityOptions,
        is DownloadUiPresentation.DirectMedia,
        is DownloadUiPresentation.Downloading,
        -> true
        is DownloadUiPresentation.Completed,
        is DownloadUiPresentation.Failed,
        DownloadUiPresentation.Cancelled,
        -> false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Download") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (presentation) {
                    DownloadUiPresentation.Unavailable -> Text("No source is available yet.")
                    DownloadUiPresentation.Resolving -> {
                        CircularProgressIndicator(color = CineFlowAccent, strokeWidth = 2.dp)
                        Text("Finding the source…")
                    }
                    DownloadUiPresentation.Loading -> {
                        CircularProgressIndicator(color = CineFlowAccent, strokeWidth = 2.dp)
                        Text("Inspecting playlist…")
                    }
                    is DownloadUiPresentation.QualityOptions -> {
                        Text("Choose a quality", style = MaterialTheme.typography.titleSmall)
                        if (presentation.options.isEmpty()) {
                            Text("No quality options are available.")
                        }
                        presentation.options.forEach { option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selection?.select(option.index) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = selection?.selectedIndex == option.index,
                                    onClick = { selection?.select(option.index) },
                                )
                                val initialTag = if (option.index == presentation.options.firstOrNull()?.index) {
                                    " (initial selection)"
                                } else {
                                    ""
                                }
                                Text(
                                    text = qualityOptionLabel(option, presentation.options) + initialTag,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    is DownloadUiPresentation.DirectMedia -> {
                        val summary = presentation.summary
                        Text(
                            "Single stream: ${summary.segmentCount} segments" +
                                (summary.totalDurationSeconds?.let { ", about ${it.toInt()} s" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = onConfirmDirectMedia) { Text("Confirm download") }
                    }
                    is DownloadUiPresentation.Downloading -> {
                        Text("Downloading…")
                        Text(
                            text = "${presentation.progress.completedSegments} of ${presentation.progress.totalSegments} segments",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is DownloadUiPresentation.Completed -> Text(
                        "Downloaded ${presentation.format}: ${presentation.bytesWritten} bytes.",
                    )
                    is DownloadUiPresentation.Failed -> Text(presentation.message)
                    DownloadUiPresentation.Cancelled -> Text("Download cancelled.")
                }
            }
        },
        confirmButton = {
            if (presentation is DownloadUiPresentation.Unavailable) {
                TextButton(onClick = onDismiss) { Text("Close") }
            } else if (presentation == DownloadUiPresentation.Loading ||
                presentation == DownloadUiPresentation.Resolving
            ) {
                TextButton(onClick = {
                    onCancel()
                    onDismiss()
                }) { Text("Cancel") }
            } else if (presentation is DownloadUiPresentation.QualityOptions &&
                selection != null && presentation.options.isNotEmpty()
            ) {
                TextButton(onClick = { onSelectQuality(selection.selectedIndex) }) { Text("Download") }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (active) TextButton(onClick = onCancel) { Text("Cancel download") }
        },
    )
}
