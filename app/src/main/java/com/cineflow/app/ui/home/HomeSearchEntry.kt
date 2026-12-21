package com.cineflow.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cineflow.app.R
import com.cineflow.app.ui.theme.CineFlowDimensions
import com.cineflow.app.ui.theme.CineFlowShapes
import com.cineflow.app.ui.theme.CineFlowSpacing

/**
 * Prominent Home search affordance. Opens the existing Search destination via [onClick];
 * it is not a text input.
 */
@Composable
fun HomeSearchEntry(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val placeholder = stringResource(R.string.home_search_placeholder)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .sizeIn(minHeight = CineFlowDimensions.minTouchTarget)
            .height(54.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = placeholder
            }
            .clickable(role = Role.Button, onClick = onClick),
        shape = CineFlowShapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.20f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CineFlowSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CineFlowSpacing.sm),
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
