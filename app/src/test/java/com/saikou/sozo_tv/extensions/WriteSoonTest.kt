package com.saikou.sozo_tv.data.extensions

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class WriteSoonTest {
    @Test fun `a row of new cards is written once, and a later card once more`() {
        val writes = AtomicInteger()
        val thread = Executors.newSingleThreadScheduledExecutor()
        val saving = WriteSoon(50, { writes.incrementAndGet() }) { thread }
        repeat(200) { saving.request() }
        assertEquals(0, writes.get())
        Thread.sleep(150)
        assertEquals(1, writes.get())
        saving.request()
        thread.shutdown()
        thread.awaitTermination(5, TimeUnit.SECONDS)
        assertEquals(2, writes.get())
    }
}
