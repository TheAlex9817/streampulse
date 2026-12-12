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
)

/**
 * What a controller asks a target to do.
 *
 * `play` carries the URL and the name, not a stream id: ids are rows of one
 * device, and a phone with a different playlist (or a TV that imported it later)
 * would point at the wrong channel. The target plays the URL and uses its own
 * row when it recognises it.
 */
@Serializable
data class RemoteCommand(
    val action: String,
    val url: String? = null,
    val name: String? = null,
    val kind: String? = null,
    val positionMs: Long? = null,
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
}

/** The wire format, in one place so server and client cannot drift. */
object RemoteProtocol {

    const val HEADER_PIN = "X-Remote-Pin"
    const val PATH_STATE = "/state"
    const val PATH_COMMAND = "/command"

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun stateBody(state: RemoteState): String = json.encodeToString(RemoteState.serializer(), state)

    fun commandBody(command: RemoteCommand): String =
        json.encodeToString(RemoteCommand.serializer(), command)

    fun replyBody(reply: RemoteReply): String = json.encodeToString(RemoteReply.serializer(), reply)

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
}
