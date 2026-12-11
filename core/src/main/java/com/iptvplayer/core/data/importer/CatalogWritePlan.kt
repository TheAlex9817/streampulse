package com.iptvplayer.core.data.importer

import com.iptvplayer.core.data.model.Stream

/** What a catalogue refresh has to write, once the provider's answer is known. */
data class CatalogWrites(
    val insert: List<Stream>,
    val update: List<Stream>,
    val delete: Set<String>,
)

/**
 * Decides which rows a refresh touches.
 *
 * The old refresh updated every existing row on every pass, even when nothing
 * had changed: ~15k UPDATEs, WAL bloat and a paging source invalidated for
 * nothing. The incoming [Stream] already carries the user's own fields copied
 * from the stored row, so plain equality means "the provider changed nothing".
 */
internal fun planWrites(
    existingByUid: Map<String, Stream>,
    incoming: List<Stream>,
): CatalogWrites {
    val incomingUids = HashSet<String>(incoming.size)
    val insert = ArrayList<Stream>()
    val update = ArrayList<Stream>()
    for (stream in incoming) {
        incomingUids += stream.uid
        val existing = existingByUid[stream.uid]
        when {
            existing == null -> insert += stream
            existing != stream -> update += stream
        }
    }
    return CatalogWrites(
        insert = insert,
        update = update,
        delete = existingByUid.keys - incomingUids,
    )
}
