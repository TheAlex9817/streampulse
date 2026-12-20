package com.iptvplayer.core.data.model

import kotlinx.serialization.Serializable

/**
 * One entry of the radio station catalog.
 *
 * [id] is stable across restarts: bundled stations use the ids written in the
 * asset and user stations get a generated one, so a saved station can be
 * edited or removed without depending on its display name or URL.
 *
 * [builtin] marks the stations shipped with the app. They are protected from
 * edits and removal unless the caller explicitly asks to override them.
 */
@Serializable
data class RadioStation(
    val id: String,
    val name: String,
    val streamUrl: String,
    val builtin: Boolean = false,
)
