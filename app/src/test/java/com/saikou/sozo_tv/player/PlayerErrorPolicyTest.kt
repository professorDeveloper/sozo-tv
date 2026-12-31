package com.saikou.sozo_tv.player

import androidx.media3.common.PlaybackException
import com.saikou.sozo_tv.domain.player.PlayerErrorPolicy
import com.saikou.sozo_tv.domain.player.PlayerErrorPolicy.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerErrorPolicyTest {

    @Test
    fun `errors are told apart by what can be done about them`() {
        assertEquals(Kind.CODEC, PlayerErrorPolicy.kindOf(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertEquals(Kind.SOURCE, PlayerErrorPolicy.kindOf(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertEquals(
            Kind.NETWORK,
            PlayerErrorPolicy.kindOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT),
        )
    }

    @Test
    fun `an unknown code is generic`() {
        assertEquals(Kind.GENERIC, PlayerErrorPolicy.kindOf(PlaybackException.ERROR_CODE_UNSPECIFIED))
    }
}
