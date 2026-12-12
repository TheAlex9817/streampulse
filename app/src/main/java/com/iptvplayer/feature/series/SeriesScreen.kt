package com.iptvplayer.feature.series

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.iptvplayer.core.R
import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.ui.catalog.CatalogGridScreen

@Composable
fun SeriesScreen(
    onOpenSeries: (Stream) -> Unit,
    onAddPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SeriesViewModel = hiltViewModel(),
) {
    CatalogGridScreen(
        viewModel = viewModel,
        emptyIcon = Icons.Outlined.VideoLibrary,
        emptyTitle = R.string.series_empty_title,
        emptyBody = R.string.series_empty_body,
        allCategoriesLabel = R.string.series_all_categories,
        onAddPlaylist = onAddPlaylist,
        // A series opens on its episode list, never straight into playback: the
        // provider decides what episode 1 is.
        onOpen = { stream, _ -> onOpenSeries(stream) },
        modifier = modifier,
    )
}
