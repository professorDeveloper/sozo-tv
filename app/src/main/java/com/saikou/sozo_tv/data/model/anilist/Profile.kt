package com.saikou.sozo_tv.data.model.anilist

data class Profile(
    val id: Int,
    val name: String,
    val avatarUrl: String?,
    val bannerImg: String,
    val unreadNotificationCount: Int = 0,
    val email: String? = null,
) {
    /** [guest] is the word for a viewer who is not signed in, in the app's language. */
    fun nameOr(guest: String): String = name.ifBlank { guest }

    companion object {
        val GUEST = Profile(id = -1, name = "", avatarUrl = "", bannerImg = "")
    }
}
