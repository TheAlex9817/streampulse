package com.iptvplayer.core.common

import com.iptvplayer.core.data.model.Stream
import com.iptvplayer.core.data.model.StreamKind
import org.junit.Assert.assertEquals
import org.junit.Test

class SdHdFoldTest {

    private fun stream(id: Long, name: String, category: Long = 1) = Stream(
        id = id,
        playlistId = 1,
        categoryId = category,
        kind = StreamKind.LIVE,
        uid = "u$id",
        name = name,
        streamUrl = "http://host/$id.ts",
    )

    @Test
    fun `the sd twin of an hd channel is folded`() {
        val ids = SdHdFold.idsToHide(listOf(stream(1, "ESPN"), stream(2, "ESPN HD")))
        assertEquals(listOf(1L), ids)
    }

    @Test
    fun `a channel without a twin is kept`() {
        assertEquals(emptyList<Long>(), SdHdFold.idsToHide(listOf(stream(1, "CNN"))))
    }

    @Test
    fun `different categories are not folded`() {
        val ids = SdHdFold.idsToHide(
            listOf(stream(1, "ESPN", category = 1), stream(2, "ESPN HD", category = 2)),
        )
        assertEquals(emptyList<Long>(), ids)
    }

    @Test
    fun `a shared prefix is not the same channel`() {
        val ids = SdHdFold.idsToHide(listOf(stream(1, "ESPN 2"), stream(2, "ESPN HD")))
        assertEquals(emptyList<Long>(), ids)
    }

    @Test
    fun `a name made only of a quality suffix does not fold unrelated channels`() {
        val ids = SdHdFold.idsToHide(listOf(stream(1, "HD"), stream(2, "HD 2")))
        assertEquals(emptyList<Long>(), ids)
    }
}
