package com.aria.stream

import com.aria.stream.ui.components.FloatingHairline
import com.aria.stream.ui.components.FloatingShadowElevation
import com.aria.stream.ui.components.PressTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UI phase A guards: press depth shrinks as controls grow, and the floating
 * material stays one hairline border with one light shadow.
 */
class FeelPhaseATest {

    @Test
    fun pressTiersSinkLessAsControlsGrow() {
        assertTrue(PressTier.Small.pressedScale < PressTier.Medium.pressedScale)
        assertTrue(PressTier.Medium.pressedScale < PressTier.Large.pressedScale)
        assertTrue(PressTier.Large.pressedScale < 1f)
        assertTrue(PressTier.Small.pressedAlpha < PressTier.Medium.pressedAlpha)
        assertTrue(PressTier.Medium.pressedAlpha < PressTier.Large.pressedAlpha)
        assertTrue(PressTier.Large.pressedAlpha < 1f)
    }

    @Test
    fun smallTierMatchesTheDesignRule() {
        assertEquals(0.88f, PressTier.Small.pressedScale, 0.001f)
        assertEquals(0.65f, PressTier.Small.pressedAlpha, 0.001f)
    }

    @Test
    fun floatingMaterialIsHairlineAndOneLightShadow() {
        assertEquals(0.5f, FloatingHairline.value, 0.001f)
        assertEquals(10f, FloatingShadowElevation.value, 0.001f)
    }
}
