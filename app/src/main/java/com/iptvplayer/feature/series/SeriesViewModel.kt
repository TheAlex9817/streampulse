package com.iptvplayer.feature.series

import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.prefs.SettingsRepository
import com.iptvplayer.core.data.repo.CatalogRepository
import com.iptvplayer.core.data.repo.FavouriteRepository
import com.iptvplayer.core.data.repo.PlaylistRepository
import com.iptvplayer.core.ui.catalog.CatalogBrowserViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SeriesViewModel @Inject constructor(
    catalog: CatalogRepository,
    playlists: PlaylistRepository,
    favourites: FavouriteRepository,
    settings: SettingsRepository,
    artwork: com.iptvplayer.core.data.repo.ArtworkRepository,
) : CatalogBrowserViewModel(StreamKind.SERIES, catalog, playlists, favourites, settings, artwork)
