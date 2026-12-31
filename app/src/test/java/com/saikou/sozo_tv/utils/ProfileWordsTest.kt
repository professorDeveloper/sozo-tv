package com.saikou.sozo_tv.utils

import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.repository.profileWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileWordsTest {

    @Test
    fun `the server's refusals are told by their code`() {
        assertEquals(R.string.profile_name_taken, profileWords("PROFILE_NAME_TAKEN"))
        assertEquals(R.string.profile_limit_reached, profileWords("PROFILE_LIMIT"))
        assertEquals(R.string.profile_kids_locked, profileWords("KIDS_PROFILE"))
        assertNull(profileWords("Bunday profil bor"))
        assertNull(profileWords(null))
    }
}
