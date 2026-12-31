package com.saikou.sozo_tv.cloudstream

import com.saikou.sozo_tv.engine.cloudstream.PluginCrashGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginCrashGuardTest {
    class Posted : Runnable {
        override fun run() = throw NoClassDefFoundError("missing")
    }

    /** Stands in for a `.cs3`: it has its own copy of [Posted], the rest comes from the app. */
    private val plugin = object : ClassLoader(javaClass.classLoader) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (name != Posted::class.java.name) return super.loadClass(name, resolve)
            findLoadedClass(name)?.let { return it }
            val bytes = getResourceAsStream(name.replace('.', '/') + ".class")!!.use { it.readBytes() }
            return defineClass(name, bytes, 0, bytes.size)
        }
    }

    private fun thrownBy(loader: ClassLoader): Throwable {
        val posted = loader.loadClass(Posted::class.java.name).getDeclaredConstructor().newInstance() as Runnable
        return runCatching { posted.run() }.exceptionOrNull()!!
    }

    @Test
    fun `what an extension posted does not count as the app's crash`() {
        PluginCrashGuard.watch(plugin)
        val error = thrownBy(plugin)
        assertTrue(PluginCrashGuard.isFromPlugin(error))
        assertTrue(PluginCrashGuard.isFromPlugin(IllegalStateException("wrapped", error)))
    }

    @Test
    fun `the app's own crash is still a crash`() {
        PluginCrashGuard.watch(plugin)
        assertFalse(PluginCrashGuard.isFromPlugin(IllegalStateException("ours")))
        assertFalse(PluginCrashGuard.isFromPlugin(OutOfMemoryError()))
    }
}
