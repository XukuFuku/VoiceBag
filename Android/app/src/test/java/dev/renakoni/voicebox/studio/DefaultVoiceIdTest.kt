package dev.renakoni.voicebox.studio

import dev.renakoni.voicebox.bridge.ModelRef
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultVoiceIdTest {
    @Test
    fun defaultVoiceIdMatchesCustomModelVoiceIdentity() {
        assertEquals(
            "default:gptsovits/v4/custom-model",
            defaultVoiceId(ModelRef("gptsovits", "v4", "custom-model")),
        )
    }
}
