package com.cineflow.app.ui.components.catalogue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cineflow.app.R
import com.cineflow.app.ui.theme.CineFlowDimensions
import com.cineflow.app.ui.theme.CineFlowSpacing

@Composable
fun CatalogueLoadingState(
    modifier: Modifier = Modifier,
    message: String = stringResource(R.string.catalogue_loading),
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(CineFlowSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CineFlowSpacing.md, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(40.dp),
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun CatalogueErrorState(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.catalogue_error_title),
    message: String = stringResource(R.string.catalogue_error_message),
    retryLabel: String = stringResource(R.string.catalogue_retry),
    canRetry: Boolean = true,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (canRetry) {
            Button(
                onClick = onRetry,
                modifier = Modifier
                    .padding(top = CineFlowSpacing.sm)
                    .sizeIn(
                        minWidth = CineFlowDimensions.minTouchTarget,
                        minHeight = CineFlowDimensions.minTouchTarget,
                    ),
            ) {
                Text(retryLabel)
            }
        }
    }
}

@Composable
fun CatalogueEmptyState(
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.catalogue_empty_title),
    message: String = stringResource(R.string.catalogue_empty_message),
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(CineFlowSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CineFlowSpacing.sm, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = Icons.Outlined.Inbox,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Button(
                onClick = onAction,
                modifier = Modifier
                    .padding(top = CineFlowSpacing.sm)
                    .sizeIn(
                        minWidth = CineFlowDimensions.minTouchTarget,
                        minHeight = CineFlowDimensions.minTouchTarget,
                    ),
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun CatalogueInlineLoadingState(
    modifier: Modifier = Modifier,
    message: String = stringResource(R.string.catalogue_loading),
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CineFlowSpacing.md, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun CatalogueInlineErrorState(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    message: String = stringResource(R.string.catalogue_inline_error),
    retryLabel: String = stringResource(R.string.catalogue_retry),
    canRetry: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CineFlowSpacing.md, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(CineFlowSpacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        if (canRetry) {
            TextButton(
                onClick = onRetry,
                modifier = Modifier.sizeIn(
                    minWidth = CineFlowDimensions.minTouchTarget,
                    minHeight = CineFlowDimensions.minTouchTarget,
                ),
            ) {
                Text(retryLabel)
            }
        }
    }
}
