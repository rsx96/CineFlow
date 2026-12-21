package com.cineflow.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cineflow.app.R

@Composable
fun PlaceholderScreen(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
fun HomePlaceholder(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = stringResource(R.string.home_placeholder_title),
        body = stringResource(R.string.home_placeholder_body),
        modifier = modifier,
    )
}

@Composable
fun MoviesPlaceholder(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = stringResource(R.string.movies_placeholder_title),
        body = stringResource(R.string.movies_placeholder_body),
        modifier = modifier,
    )
}

@Composable
fun TvShowsPlaceholder(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = stringResource(R.string.tv_placeholder_title),
        body = stringResource(R.string.tv_placeholder_body),
        modifier = modifier,
    )
}

@Composable
fun SearchPlaceholder(modifier: Modifier = Modifier) {
    PlaceholderScreen(
        title = stringResource(R.string.search_placeholder_title),
        body = stringResource(R.string.search_placeholder_body),
        modifier = modifier,
    )
}
