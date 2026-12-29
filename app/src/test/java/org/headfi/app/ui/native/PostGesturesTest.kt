package org.headfi.app.ui.native

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PostGesturesTest {
    @Test fun rapidTapBurstFiresOnlyOnce() {
        val taps = PostTaps(40L..300L, radius = 24f)
        assertFalse(taps.released(100, 130, Offset.Zero))
        assertTrue(taps.released(200, 230, Offset(6f, 10f)))
        assertFalse(taps.released(300, 330, Offset.Zero))
        assertFalse(taps.released(400, 430, Offset.Zero))
        assertFalse(taps.released(800, 830, Offset.Zero))
        assertTrue(taps.released(900, 930, Offset.Zero))
    }

    @Test fun childClicksSlowTapsAndDifferentLocationsBreakThePair() {
        val taps = PostTaps(40L..300L, radius = 24f)
        assertFalse(taps.released(100, 130, Offset.Zero))
        taps.cancel()
        assertFalse(taps.released(220, 250, Offset.Zero))
        assertFalse(taps.released(260, 300, Offset.Zero))
        assertFalse(taps.released(420, 450, Offset(20f, 20f)))
        assertFalse(taps.released(780, 820, Offset(20f, 20f)))
    }

    @Test fun onlyPredominantlyRightwardMotionCanQuote() {
        assertTrue(rightwardPostSwipe(60f, 5f))
        assertFalse(rightwardPostSwipe(-60f, 0f))
        assertFalse(rightwardPostSwipe(60f, -55f))
        assertFalse(rightwardPostSwipe(10f, 70f))
    }
}
