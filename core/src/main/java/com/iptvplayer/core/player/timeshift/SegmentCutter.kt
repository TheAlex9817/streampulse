package com.iptvplayer.core.player.timeshift

/**
 * Cuts the live stream into fixed-size segments.
 *
 * The obvious version — a `ByteArrayOutputStream`, then `toByteArray`, then
 * `copyOfRange`, then write the remainder back — copies every buffered byte
 * three times per segment, on the thread that is also reading the network. This
 * keeps one buffer, hands it over when it is full and allocates the next: one
 * copy per byte and nothing else.
 *
 * [flush] returns the last partial segment. The old loop dropped it at the end
 * of the stream, which lost up to a segment of the picture the viewer had
 * already received.
 */
internal class SegmentCutter(segmentBytes: Int) {

    init {
        require(segmentBytes > 0) { "A segment needs a positive size" }
    }

    /** The size the next segment will be cut at; see [resize]. */
    var segmentBytes: Int = segmentBytes
        private set

    private var pendingResize: Int = 0
    private var buffer = ByteArray(segmentBytes)
    private var size = 0

    /**
     * Changes the cut size from the next complete segment on.
     *
     * A slow channel should not wait four seconds for 512 KB, and a fast one
     * should not cut every 400 ms: the proxy recomputes the size from the
     * measured throughput. Mid-buffer it is remembered and applied on the cut.
     */
    fun resize(bytes: Int) {
        if (bytes <= 0 || bytes == segmentBytes && pendingResize == 0) return
        if (size == 0) {
            segmentBytes = bytes
            buffer = ByteArray(bytes)
        } else {
            pendingResize = bytes
        }
    }

    /** Feeds [length] bytes of [chunk], emitting a segment each time one fills. */
    fun feed(chunk: ByteArray, length: Int = chunk.size, onSegment: (ByteArray) -> Unit) {
        var offset = 0
        while (offset < length) {
            val take = minOf(segmentBytes - size, length - offset)
            System.arraycopy(chunk, offset, buffer, size, take)
            size += take
            offset += take
            if (size == segmentBytes) {
                // The buffer is handed over as-is and replaced: nothing that was
                // published can be mutated afterwards.
                onSegment(buffer)
                if (pendingResize > 0) {
                    segmentBytes = pendingResize
                    pendingResize = 0
                }
                buffer = ByteArray(segmentBytes)
                size = 0
            }
        }
    }

    /** Emits the bytes still buffered, if any, and starts a fresh segment. */
    fun flush(onSegment: (ByteArray) -> Unit) {
        if (size == 0) return
        onSegment(buffer.copyOf(size))
        size = 0
    }
}
