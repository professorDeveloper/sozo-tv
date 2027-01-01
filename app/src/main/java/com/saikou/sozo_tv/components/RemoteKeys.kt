package com.saikou.sozo_tv.components

import android.annotation.SuppressLint
import android.os.Build
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inspector.WindowInspector
import com.saikou.sozo_tv.app.MyApp
import com.saikou.sozo_tv.data.remote.remote.RemoteCommand
import kotlinx.coroutines.flow.Flow

/**
 * The phone's arrows and Back, pressed in the window the viewer is looking at: a page, or a dialog
 * over it. One follower for the whole app, so no press lands twice. Without a window in front, as
 * when another app is, a press is dropped.
 */
class RemoteKeys<W : Any>(
    private val focused: () -> W?,
    private val press: (window: W, keyCode: Int) -> Unit,
) {
    suspend fun follow(commands: Flow<RemoteCommand>) = commands.collect { command ->
        val code = keyCode(command) ?: return@collect
        focused()?.let { press(it, code) }
    }

    companion object {
        fun keyCode(command: RemoteCommand): Int? = when (command.type) {
            "back" -> KeyEvent.KEYCODE_BACK
            "dpad" -> when (command.direction) {
                "up" -> KeyEvent.KEYCODE_DPAD_UP
                "down" -> KeyEvent.KEYCODE_DPAD_DOWN
                "left" -> KeyEvent.KEYCODE_DPAD_LEFT
                "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
                "center" -> KeyEvent.KEYCODE_DPAD_CENTER
                else -> null
            }
            else -> null
        }

        fun ofThisApp() = RemoteKeys(::focusedWindow, ::pressKey)
    }
}

private fun focusedWindow(): View? =
    windows().lastOrNull(View::hasWindowFocus)
        ?: MyApp.currentActivity?.window?.decorView?.takeIf(View::hasWindowFocus)

private fun windows(): List<View> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WindowInspector.getGlobalWindowViews() else oldWindows()

/** Android 7 to 9 have no public list. Without it the page still gets its keys, and a dialog none. */
@SuppressLint("PrivateApi")
private fun oldWindows(): List<View> = runCatching {
    val type = Class.forName("android.view.WindowManagerGlobal")
    val global = type.getMethod("getInstance").invoke(null)
    val views = type.getDeclaredField("mViews").apply { isAccessible = true }.get(global)
    (views as List<*>).filterIsInstance<View>()
}.getOrDefault(emptyList())

/** Goes in where a keyboard's keys do: handed to the activity instead, an arrow would not move the focus. */
private fun pressKey(window: View, keyCode: Int) {
    val keyboard = BaseInputConnection(window, false)
    val at = SystemClock.uptimeMillis()
    for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
        keyboard.sendKeyEvent(KeyEvent(at, at, action, keyCode, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0))
    }
}
