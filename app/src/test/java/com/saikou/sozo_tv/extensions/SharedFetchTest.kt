package com.saikou.sozo_tv.data.extensions

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedFetchTest {
    private val shared = SharedFetch<String>(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)) { it.isNotEmpty() }
    private var asked = 0

    private suspend fun ask(key: String = "a", answer: suspend () -> String) =
        shared.get(key) { asked++; answer() }

    @Test fun `those who ask while it runs share one request`() = runBlocking {
        val server = CompletableDeferred<String>()
        val both = List(2) { async { ask { server.await() } } }
        yield()
        server.complete("home")
        assertEquals(listOf("home", "home"), both.map { it.await() })
        assertEquals(1, asked)
    }

    @Test fun `a good answer is kept and an empty one is not`() = runBlocking {
        assertEquals("", ask { "" })
        assertEquals("home", ask { "home" })
        assertEquals("home", ask { "other" })
        assertEquals(2, asked)
    }

    @Test fun `a failure reaches the one who asked and the next one asks again`() = runBlocking {
        assertTrue(runCatching { ask { error("down") } }.isFailure)
        assertEquals("home", ask { "home" })
    }

    @Test fun `the answer for a source that was switched away from is not kept`() = runBlocking {
        val server = CompletableDeferred<String>()
        val old = async { ask { server.await() } }
        yield()
        shared.forget()
        server.complete("old")
        assertEquals("old", old.await())
        assertEquals("new", ask { "new" })
    }

    @Test fun `one who leaves does not take the answer from the rest`() = runBlocking {
        val server = CompletableDeferred<String>()
        val first = async { ask { server.await() } }
        yield()
        first.cancel()
        val second = async { ask { "asked again" } }
        yield()
        server.complete("home")
        assertEquals("home", second.await())
    }
}
