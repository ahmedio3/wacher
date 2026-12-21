package com.aria.stream

import androidx.compose.ui.graphics.Color
import com.aria.stream.ui.theme.DarkBackground
import com.aria.stream.ui.theme.DarkOnPrimary
import com.aria.stream.ui.theme.DarkPrimary
import com.aria.stream.ui.theme.DarkSurface
import com.aria.stream.ui.theme.DarkSurfaceVariant
import com.aria.stream.utils.watchStatusLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Phase B daily-UI guards: readable dark primary, no raw status shown. */
class PhaseBTest {

    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val v = value.toDouble()
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) +
            0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun darkPrimaryIsReadableAsTextOnDarkSurfaces() {
        // WCAG AA for normal text; the old primary sat near 1.8:1.
        assertTrue(contrast(DarkPrimary, DarkBackground) >= 4.5)
        assertTrue(contrast(DarkPrimary, DarkSurface) >= 4.5)
        assertTrue(contrast(DarkPrimary, DarkSurfaceVariant) >= 4.5)
        // And text drawn on the primary itself stays readable.
        assertTrue(contrast(DarkOnPrimary, DarkPrimary) >= 4.5)
    }

    @Test
    fun watchStatusLabelNeverShowsTheRawState() {
        assertEquals("أنوي مشاهدته", watchStatusLabel("PLAN_TO_WATCH"))
        assertEquals("أشاهده", watchStatusLabel("WATCHING"))
        assertEquals("تم", watchStatusLabel("COMPLETED"))
        assertEquals("أنوي مشاهدته", watchStatusLabel("anything-else"))
    }
}
