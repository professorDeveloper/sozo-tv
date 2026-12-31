package com.saikou.sozo_tv.domain.lists

/** A Sozo server source is `sv:<id>` on this TV and a bare `<id>` on the account and the phone. */
object AccountSource {
    private const val SERVER = "sv:"
    private val READERS = listOf("mn:", "my:", "cat:anilist-manga", "cat:anilist-novel")

    fun onAccount(tvProvider: String): String = tvProvider.removePrefix(SERVER)

    fun onTv(accountProvider: String): String =
        if (':' in accountProvider) accountProvider else "$SERVER$accountProvider"

    fun isServer(tvProvider: String): Boolean = tvProvider.startsWith(SERVER)

    /** Manga and novels share the account's lists, and there is nothing here to read them with. */
    fun isReader(accountProvider: String?): Boolean =
        READERS.any { accountProvider.orEmpty().startsWith(it) }
}
