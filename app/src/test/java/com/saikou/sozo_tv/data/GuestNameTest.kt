package com.saikou.sozo_tv.data

import com.saikou.sozo_tv.data.model.anilist.Profile
import org.junit.Assert.assertEquals
import org.junit.Test

class GuestNameTest {

    @Test
    fun `a viewer who is not signed in is named in the app's language`() {
        assertEquals("Mehmon", Profile.GUEST.nameOr("Mehmon"))
        assertEquals("Aziz", Profile.GUEST.copy(name = "Aziz").nameOr("Mehmon"))
    }
}
