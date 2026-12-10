package com.iptvplayer.core.work

import android.content.Context
import com.iptvplayer.core.common.RecordingStorage
import java.io.File

/**
 * The folder recordings live in, for the storage the user picked.
 *
 * Both are app-scoped directories, so no storage permission is ever needed;
 * the external one is just easier to reach with a file manager or a USB copy.
 */
fun recordingDirectory(context: Context, storage: RecordingStorage): File {
    val base = when (storage) {
        RecordingStorage.INTERNAL -> context.filesDir
        RecordingStorage.EXTERNAL -> context.getExternalFilesDir(null) ?: context.filesDir
    }
    return File(base, "recordings").apply { mkdirs() }
}
