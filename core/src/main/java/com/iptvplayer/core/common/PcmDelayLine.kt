package com.iptvplayer.core.common

/**
 * A fixed byte delay for PCM audio, used to correct lip-sync.
 *
 * It is a ring buffer: the first [capacityBytes] of output are silence, and
 * every byte that follows is the input from that many bytes earlier. Because
 * the capacity is always a whole number of frames, it delays audio without
 * mixing channels.
 */
class PcmDelayLine(private val capacityBytes: Int) {

    private val buffer = ByteArray(capacityBytes.coerceAtLeast(0))
    private var readPos = 0
    private var writePos = 0
    private var size = 0

    init {
        require(capacityBytes >= 0) { "capacity must not be negative" }
    }

    /** Returns [length] bytes of [input], delayed by the configured capacity. */
    fun process(input: ByteArray, length: Int = input.size): ByteArray {
        val out = ByteArray(length)
        if (capacityBytes == 0) {
            input.copyInto(out, 0, 0, length)
            return out
        }
        for (i in 0 until length) {
            if (size == capacityBytes) {
                out[i] = buffer[readPos]
                readPos = (readPos + 1) % capacityBytes
                size--
            }
            buffer[writePos] = input[i]
            writePos = (writePos + 1) % capacityBytes
            size++
        }
        return out
    }
}
