package com.iptvplayer.core.common

/** Where the app keeps its recordings. */
enum class RecordingStorage {
    /** App-private storage; always available, removed with the app. */
    INTERNAL,

    /** App-specific external storage; survives a reinstall on most devices. */
    EXTERNAL,
}
