package com.lagradost.cloudstream3

import android.app.Activity
import android.util.DisplayMetrics
import android.view.KeyEvent
import android.widget.Toast
import com.saikou.sozo_tv.app.MyApp

/**
 * Clean-room stand-in for CloudStream's app-module `CommonActivity`.
 *
 * Plugins are compiled against CloudStream's APP module, not just its library, and several of
 * them reach for this object the moment they need the foreground activity — most visibly when a
 * source hits a Cloudflare challenge and wants to put a WebView in front of the user. The
 * embedded `library` artifact does not ship it, so those plugins died at link time with
 * `NoClassDefFoundError: Lcom/lagradost/cloudstream3/CommonActivity;` and the source simply
 * looked broken (AnimePahe's home page came back empty for exactly this reason).
 *
 * An `object`, because plugin bytecode calls `CommonActivity.INSTANCE.getActivity()`.
 *
 * [activity] is always null, as it is on the phone outside a plugin's own settings, which the TV
 * does not have. A hundred of the default plugins carry a donation popup and a hidden web page and
 * wait for a screen to put them in; one such page kept every frame of Home redrawing.
 *
 * Deliberately NOT provided, because each drags in machinery this app does not have:
 * `getCastSession` (Google Cast) and the `UiText` overloads (cloudstream3.ui.result.UiText).
 * A plugin that needs those will still fail to link — the same way [plugins.Plugin] documents
 * its own omission — and that is a smaller failure than pretending to support casting.
 */
object CommonActivity {
    // No @JvmStatic in here: upstream's members are instance methods, plugins call them with
    // invoke-virtual, and ART refuses a static one with IncompatibleClassChangeError.

    var activity: Activity?
        get() = null
        set(_) = Unit

    /** Upstream signature. A no-op for the same reason the setter above is. */
    fun setActivityInstance(newActivity: Activity?) = Unit

    /** Key events upstream routes to the player; nothing here consumes them yet. */
    var keyEventListener: ((Pair<KeyEvent?, Boolean>) -> Boolean)? = null

    var isInPIPMode: Boolean = false

    var isPipDesired: Boolean = false

    fun showToast(message: String?, duration: Int? = null) =
        showToast(activity, message, duration)

    fun showToast(act: Activity?, message: String?, duration: Int? = null) {
        val text = message?.takeIf { it.isNotBlank() } ?: return
        val host = act ?: activity ?: return
        host.runOnUiThread {
            Toast.makeText(host, text, duration ?: Toast.LENGTH_SHORT).show()
        }
    }

    val displayMetrics: DisplayMetrics
        get() = MyApp.context.resources.displayMetrics

    val screenWidth: Int
        get() = displayMetrics.widthPixels

    val screenHeight: Int
        get() = displayMetrics.heightPixels
}
