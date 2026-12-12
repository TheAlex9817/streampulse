package com.iptvplayer.core.player.timeshift

import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The bookkeeping the proxy shares between its copy thread and its caller. */
class SegmentLedgerTest {

    @Test
    fun `adding and pruning from different threads never tears the set`() {
        val ledger = SegmentLedger()
        val failure = AtomicReference<Throwable>()

        fun guarded(block: () -> Unit) = thread {
            try {
                block()
            } catch (e: Throwable) {
                failure.compareAndSet(null, e)
            }
        }

        val writers = (1..4).map { worker ->
            guarded { repeat(5_000) { ledger.add("t$worker-$it") } }
        }
        val readers = (1..2).map {
            // The copy thread adds while a request asks which names are stale:
            // that is the iteration the old HashSet could not survive.
            guarded { repeat(5_000) { ledger.stale { false } } }
        }
        (writers + readers).forEach { it.join() }

        assertNull(failure.get())
        assertEquals(20_000, ledger.size())
    }

    @Test
    fun `removing reports only the names that were there`() {
        val ledger = SegmentLedger()
        ledger.add("a")
        ledger.add("b")

        assertEquals(listOf("a"), ledger.remove(listOf("a", "gone")))
        assertEquals(1, ledger.size())
    }
}
