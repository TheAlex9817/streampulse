package com.iptvplayer.core.data.importer

import android.content.Context
import com.iptvplayer.core.data.model.StreamKind
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Flat spool for one import.
 *
 * Parsing happens off the write transaction and writes provider rows here
 * instead of keeping a 20k-row entity list in memory. The apply transaction
 * reads the file once into a temp table on its pinned connection and drops the
 * file afterwards, on every exit path.
 */
internal class ImportSpool private constructor(val file: File) : Closeable {

    private val out = DataOutputStream(BufferedOutputStream(FileOutputStream(file), 1 shl 16))
    private var closed = false

    fun category(kind: StreamKind, remoteId: String?, name: String) {
        out.writeByte(RECORD_CATEGORY)
        out.writeByte(kind.ordinal)
        out.writeNullable(remoteId)
        out.writeString(name)
    }

    fun draft(kind: StreamKind, sortIndex: Int, draft: PlaylistDraft) {
        out.writeByte(RECORD_DRAFT)
        out.writeByte(kind.ordinal)
        out.writeInt(sortIndex)
        out.writeString(draft.uid)
        out.writeNullable(draft.remoteId)
        out.writeString(draft.name)
        out.writeString(draft.url)
        out.writeNullable(draft.logoUrl)
        out.writeNullable(draft.epgKey)
        out.writeNullable(draft.tvgName)
        out.writeNullableInt(draft.channelNumber)
        out.writeNullable(draft.categoryRemoteId)
        out.writeNullable(draft.categoryName)
        out.writeNullable(draft.catchupSource)
        out.writeInt(draft.catchupDays)
        out.writeNullable(draft.catchupType)
        out.writeBoolean(draft.isRadio)
    }

    override fun close() {
        if (!closed) {
            closed = true
            out.close()
        }
    }

    fun delete() {
        try {
            close()
        } catch (_: Exception) {
            // The file is removed even if the stream was already broken.
        }
        file.delete()
    }

    companion object {
        private const val RECORD_CATEGORY = 1
        private const val RECORD_DRAFT = 2

        fun create(context: Context): ImportSpool {
            val file = File.createTempFile("playlist-import-", ".spool", context.cacheDir)
            return ImportSpool(file)
        }
    }
}

/** Reads an [ImportSpool] created by the fetch half. */
internal class ImportSpoolReader(file: File) : Closeable {

    private val input = DataInputStream(BufferedInputStream(FileInputStream(file), 1 shl 16))
    private val kinds = StreamKind.values()

    /** Reads the whole spool, invoking the callbacks in spool order. */
    fun read(
        onCategory: (StagedCategory) -> Unit,
        onDraft: (StagedDraft) -> Unit,
    ) {
        while (true) {
            val record = input.read()
            if (record == -1) return
            when (record) {
                RECORD_CATEGORY -> {
                    val kind = kinds[input.readUnsignedByte()]
                    val remoteId = input.readNullable()
                    val name = input.readString()
                    onCategory(StagedCategory(kind, remoteId, name))
                }

                RECORD_DRAFT -> {
                    val kind = kinds[input.readUnsignedByte()]
                    val sortIndex = input.readInt()
                    val draft = PlaylistDraft(
                        uid = input.readString(),
                        remoteId = input.readNullable(),
                        name = input.readString(),
                        url = input.readString(),
                        logoUrl = input.readNullable(),
                        epgKey = input.readNullable(),
                        tvgName = input.readNullable(),
                        channelNumber = input.readNullableInt(),
                        categoryRemoteId = input.readNullable(),
                        categoryName = input.readNullable(),
                        catchupSource = input.readNullable(),
                        catchupDays = input.readInt(),
                        catchupType = input.readNullable(),
                        isRadio = input.readBoolean(),
                    )
                    onDraft(StagedDraft(kind, sortIndex, draft))
                }

                else -> throw IllegalStateException("Unknown spool record $record")
            }
        }
    }

    override fun close() {
        input.close()
    }

    private companion object {
        const val RECORD_CATEGORY = 1
        const val RECORD_DRAFT = 2
    }
}

private fun DataOutputStream.writeString(value: String) {
    val bytes = value.toByteArray(Charsets.UTF_8)
    writeInt(bytes.size)
    write(bytes)
}

private fun DataInputStream.readString(): String {
    val size = readInt()
    require(size >= 0 && size <= MAX_STRING_BYTES) { "Corrupt import spool string size $size" }
    val bytes = ByteArray(size)
    readFully(bytes)
    return String(bytes, Charsets.UTF_8)
}

private fun DataOutputStream.writeNullable(value: String?) {
    writeBoolean(value != null)
    if (value != null) writeString(value)
}

private fun DataInputStream.readNullable(): String? =
    if (readBoolean()) readString() else null

private fun DataOutputStream.writeNullableInt(value: Int?) {
    writeBoolean(value != null)
    if (value != null) writeInt(value)
}

private fun DataInputStream.readNullableInt(): Int? =
    if (readBoolean()) readInt() else null

private const val MAX_STRING_BYTES = 16 * 1024 * 1024
