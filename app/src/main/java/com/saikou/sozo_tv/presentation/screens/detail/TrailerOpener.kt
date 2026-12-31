package com.saikou.sozo_tv.presentation.screens.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.saikou.sozo_tv.domain.detail.Trailer

/** Hands a trailer to the TV's own YouTube app. */
object TrailerOpener {

    /** The app that would show a trailer, or null when nothing on this TV can. */
    fun app(context: Context, youtubeId: String = ""): String? = Trailer.app(
        context.packageManager.queryIntentActivities(view(youtubeId), 0)
            .filter { it.activityInfo.exported }
            .map { it.activityInfo.packageName }
    )

    fun open(context: Context, youtubeId: String): Boolean {
        val app = app(context, youtubeId) ?: return false
        return try {
            context.startActivity(view(youtubeId).setPackage(app))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun view(youtubeId: String) =
        Intent(Intent.ACTION_VIEW, Uri.parse(Trailer.link(youtubeId)))
            .addCategory(Intent.CATEGORY_BROWSABLE)
}
