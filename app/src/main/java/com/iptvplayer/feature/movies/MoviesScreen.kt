package com.iptvplayer.feature.movies

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.catalog.CatalogGridScreen

@Composable
fun MoviesScreen(
    onOpenStream: (Stream, Long?) -> Unit,
    onAddPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MoviesViewModel = hiltViewModel(),
) {
    CatalogGridScreen(
        viewModel = viewModel,
        emptyIcon = Icons.Outlined.Movie,
        emptyTitle = R.string.movies_empty_title,
        emptyBody = R.string.movies_empty_body,
        allCategoriesLabel = R.string.movies_all_categories,
        onAddPlaylist = onAddPlaylist,
        onOpen = onOpenStream,
        modifier = modifier,
    )
}
