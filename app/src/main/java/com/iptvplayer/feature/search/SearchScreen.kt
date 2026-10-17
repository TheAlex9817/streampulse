package com.iptvplayer.feature.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.iptvplayer.R
import com.iptvplayer.core.data.model.EpgSearchResult
import com.iptvplayer.core.ui.components.EmptyState
import com.iptvplayer.core.ui.components.LoadingBox
import com.iptvplayer.feature.live.ChannelRow

@Composable
fun SearchScreen(
    onOpenStream: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searching by viewModel.searching.collectAsStateWithLifecycle()
    val programmes by viewModel.programmes.collectAsStateWithLifecycle()
    val channels = viewModel.channels.collectAsLazyPagingItems()

    val tooShort = query.trim().length < SearchViewModel.MIN_LENGTH
    val nothingFound = searching &&
        channels.itemCount == 0 &&
        programmes.isEmpty() &&
        channels.loadState.refresh !is LoadState.Loading

    Column(modifier = modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = viewModel::onQueryChange,
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = viewModel::clear) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.action_close),
                        )
                    }
                }
            },
            placeholder = { Text(stringResource(R.string.search_hint)) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )

        when {
            tooShort -> EmptyState(
                title = stringResource(R.string.search_prompt),
                icon = Icons.Outlined.Search,
            )

            nothingFound -> EmptyState(
                title = stringResource(R.string.search_no_results, query.trim()),
                icon = Icons.Outlined.Search,
            )

            channels.itemCount == 0 && programmes.isEmpty() -> LoadingBox()

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                if (channels.itemCount > 0) {
                    item(key = "channels_header") {
                        SectionHeader(stringResource(R.string.search_channels))
                    }
                    items(
                        count = channels.itemCount,
                        key = { index -> "channel-${channels.peek(index)?.id ?: index}" },
                    ) { index ->
                        val stream = channels[index]
                        if (stream != null) {
                            ChannelRow(
                                stream = stream,
                                program = null,
                                showProgress = false,
                                onClick = { onOpenStream(stream.id) },
                            )
                        }
                    }
                }
                if (programmes.isNotEmpty()) {
                    item(key = "programmes_header") {
                        SectionHeader(stringResource(R.string.search_programmes))
                    }
                    items(programmes, key = { "programme-${it.program.id}" }) { result ->
                        ProgrammeResult(
                            result = result,
                            onClick = { onOpenStream(result.streamId) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun ProgrammeResult(
    result: EpgSearchResult,
    onClick: () -> Unit,
) {
    ChannelRow(
        name = result.channelName,
        logoUrl = result.logoUrl,
        channelNumber = null,
        program = result.program,
        onClick = onClick,
        showProgress = false,
    )
}
