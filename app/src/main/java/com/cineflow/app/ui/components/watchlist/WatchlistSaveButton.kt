package com.cineflow.app.ui.components.watchlist

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cineflow.app.R
import com.cineflow.app.ui.theme.CineFlowDimensions

/**
 * Neutral save/remove control shared by Movie and TV details.
 *
 * The filled primary colour stays reserved for the Play action, matching the existing TV season
 * selector convention. An item is only shown as saved after the repository has persisted it,
 * because saved status is derived from the repository snapshot.
 */
@Composable
fun WatchlistSaveButton(
    isSaved: Boolean,
    isBusy: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(if (isSaved) R.string.watchlist_added else R.string.watchlist_add)
    val description = stringResource(
        if (isSaved) R.string.watchlist_added_content_description
        else R.string.watchlist_add_content_description,
    )
    OutlinedButton(
        onClick = onToggle,
        enabled = !isBusy,
        modifier = modifier
            .sizeIn(minHeight = CineFlowDimensions.minTouchTarget)
            .semantics {
                contentDescription = description
                selected = isSaved
            },
    ) {
        Icon(
            imageVector = if (isSaved) Icons.Filled.Check else Icons.Filled.Add,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(text = label, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
    }
}
