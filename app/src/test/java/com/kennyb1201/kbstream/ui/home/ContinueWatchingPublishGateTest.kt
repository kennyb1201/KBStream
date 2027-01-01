package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.settings.ResumeAuthority
import com.kennyb1201.kbstream.ui.components.walkQuiet
import java.util.Collections
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinueWatchingPublishGateTest {

    @Test
    fun `publishes do not wait out the walk and still run one at a time in FIFO order`() = runBlocking {
        walkQuiet.resetForTest()
        try {
            val order = Collections.synchronizedList(mutableListOf<String>())
            val publisher = ContinueWatchingArrivals(
                localCards = emptyList(),
                resumeAuthority = ResumeAuthority.DEFAULT,
                previousTrackerCards = emptyList(),
                locallyFinished = { items -> items },
                dismiss = { items -> items },
                publish = { _, source -> order += source },
                coalesceMs = 0L
            )
            walkQuiet.noteMotion()
            val first =
                launch(start = CoroutineStart.UNDISPATCHED) { publisher.publishLocal() }
            val second =
                launch(start = CoroutineStart.UNDISPATCHED) { publisher.publishLocal() }
            delay(60L)
            assertTrue("A2: publishes must not wait on the walk gate", order.isNotEmpty())

            withTimeout(2_000L) {
                first.join()
                second.join()
            }
            assertEquals("both publishes completed", 2, order.size)
            assertEquals(
                "FIFO queue order",
                listOf("local", "local"),
                order.toList()
            )
        } finally {
            walkQuiet.resetForTest()
        }
    }
}
