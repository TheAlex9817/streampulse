package com.iptvplayer.core.data.importer

import com.iptvplayer.core.data.model.StreamKind
import com.iptvplayer.core.data.remote.DownloadMeta
import com.iptvplayer.core.data.remote.XtreamAccount

/** How the apply transaction replaces the stored rows of one content kind. */
internal enum class ImportKindMode {
    /** Stage holds the complete list; delete missing, update changed, insert new. */
    REPLACE,

    /** Provider listed zero entries and the playlist had none: drop the kind. */
    CLEAR,

    /** This provider format does not touch the kind in this import. */
    SKIP,
}

/**
 * The result of the fetch/parse half of an import.
 *
 * The spool file holds the provider-owned rows in a flat binary stream so the
 * catalogue is never rebuilt in memory. [spool] is null only for a 304 answer.
 */
internal data class ImportFetchResult(
    val spool: ImportSpool?,
    val modes: Map<StreamKind, ImportKindMode>,
    val epgUrls: List<String>,
    val notModified: Boolean = false,
    val validators: DownloadMeta? = null,
    val account: XtreamAccount? = null,
    val accountCheckedAt: Long = 0,
)

/** Provider-owned fields of one stream, before categories and user overrides. */
internal data class PlaylistDraft(
    val uid: String,
    val remoteId: String?,
    val name: String,
    val url: String,
    val logoUrl: String?,
    val epgKey: String?,
    val tvgName: String?,
    val channelNumber: Int?,
    val categoryRemoteId: String?,
    val categoryName: String?,
    val catchupSource: String? = null,
    val catchupDays: Int = 0,
    val catchupType: String? = null,
    val isRadio: Boolean = false,
)

/** A category listed or discovered by the provider, in provider order. */
internal data class StagedCategory(
    val kind: StreamKind,
    val remoteId: String?,
    val name: String,
)

/** One staged draft with its position inside the kind's list. */
internal data class StagedDraft(
    val kind: StreamKind,
    val sortIndex: Int,
    val draft: PlaylistDraft,
)
