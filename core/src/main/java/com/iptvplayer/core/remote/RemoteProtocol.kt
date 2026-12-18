package com.iptvplayer.core.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What a target reports to the controller. */
@Serializable
data class RemoteState(
    val device: String,
    val title: String = "",
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val kind: String = "LIVE",
    /** Programme on air now on the target, when its guide knows it. */
    val nowTitle: String? = null,
    /** The programme after it. */
    val nextTitle: String? = null,
)

/**
 * What a controller asks a target to do.
 *
 * `play` carries the URL and the name, not a stream id: ids are rows of one
 * device, and a phone with a different playlist (or a TV that imported it later)
 * would point at the wrong channel. The target plays the URL and uses its own
 * row when it recognises it.
 *
 * The companion fields carry no URL and no secret: a destination from the
 * fixed list, ordinary search text and a channel the target resolves itself.
 */
@Serializable
data class RemoteCommand(
    val action: String,
    val url: String? = null,
    val name: String? = null,
    val kind: String? = null,
    val positionMs: Long? = null,
    /** Allow-listed app destination for [RemoteActions.NAVIGATE]. */
    val target: String? = null,
    /** Ordinary search text for [RemoteActions.SEARCH]; never a credential. */
    val text: String? = null,
    /** Live channel row for [RemoteActions.MULTIVIEW]; the target resolves it. */
    val streamId: Long? = null,
)

@Serializable
data class RemoteReply(val ok: Boolean, val error: String? = null)

object RemoteActions {
    const val PLAY = "play"
    const val PAUSE = "pause"
    const val RESUME = "resume"
    const val STOP = "stop"
    const val NEXT = "next"
    const val PREVIOUS = "previous"
    const val SEEK = "seek"
    const val NAVIGATE = "navigate"
    const val SEARCH = "search"
    const val MULTIVIEW = "multiview"
}

/**
 * In-app destinations a paired controller may open: a fixed list of names, so
 * a command can never ask for an arbitrary URL or activity.
 */
object RemoteNavigation {
    const val LIVE = "live"
    const val GUIDE = "guide"
    const val MOVIES = "movies"
    const val SERIES = "series"
    const val SEARCH = "search"
    const val MULTIVIEW = "multiview"
    const val SETTINGS = "settings"
    const val REMOTE = "remote"
    const val BACK = "back"

    /**
     * Local only: opens the player on the device that asked for a hand-off.
     * Kept out of [ALL], so a peer can never request it.
     */
    const val PLAYER = "player"

    /** What a command from the wire may name. */
    val ALL: Set<String> = linkedSetOf(
        LIVE, GUIDE, MOVIES, SERIES, SEARCH, MULTIVIEW, SETTINGS, REMOTE, BACK,
    )
}

/** The wire format, in one place so server and client cannot drift. */
object RemoteProtocol {

    const val HEADER_PIN = "X-Remote-Pin"
    const val PATH_STATE = "/state"
    const val PATH_COMMAND = "/command"

    /** Longest ordinary search text a controller may send. */
    const val MAX_SEARCH_TEXT = 120

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun stateBody(state: RemoteState): String = json.encodeToString(RemoteState.serializer(), state)

    fun commandBody(command: RemoteCommand): String =
        json.encodeToString(RemoteCommand.serializer(), command)

    fun replyBody(reply: RemoteReply): String = json.encodeToString(RemoteReply.serializer(), reply)

    /**
     * Ordinary search text: control characters dropped (a pasted newline or a
     * NUL is never part of a query) and bounded. Null when nothing is left.
     */
    fun cleanSearchText(raw: String?): String? = raw
        .orEmpty()
        .filterNot { it.isISOControl() }
        .trim()
        .take(MAX_SEARCH_TEXT)
        .ifBlank { null }

    /** Null when the body is not a command. */
    fun decodeCommand(body: String): RemoteCommand? =
        runCatching { json.decodeFromString(RemoteCommand.serializer(), body) }.getOrNull()

    fun decodeState(body: String): RemoteState? =
        runCatching { json.decodeFromString(RemoteState.serializer(), body) }.getOrNull()

    fun decodeReply(body: String): RemoteReply? =
        runCatching { json.decodeFromString(RemoteReply.serializer(), body) }.getOrNull()
}

/**
 * What the app side has to implement: read the state, start a stream, drive the
 * player. Kept as an interface so the protocol tests do not need Android.
 */
interface RemoteTarget {
    fun state(): RemoteState

    /** True when the target accepted the stream. */
    fun play(url: String, name: String, kind: String): Boolean

    /** True when the action made sense in the current state. */
    fun control(action: String, positionMs: Long?): Boolean

    /**
     * App intents from a paired controller (navigation, search, Multiview).
     *
     * Separate from [control] because they are not player transport, and
     * defaulted so a target from an older build keeps serving the commands it
     * knows: an unsupported one is a refusal, not a dead server.
     */
    fun companion(command: RemoteCommand): Boolean = false
}
