package dev.dshn.core.ui.components

import dev.dshn.core.ui.motion.DshnMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies typing-dot timing and the §5.4 / §12 invariant (only 120 ms all-still per beat). */
class DshnTypingDotsTest {

    @Test
    fun dotZeroPeaksAtThirtyPercentAndRestsAfterSixtyPercent() {
        assertEquals(0f, typingDotHop(0L, 0), 1e-4f)
        assertEquals(1f, typingDotHop(360L, 0), 1e-4f) // 30% of 1200 ms
        assertEquals(0f, typingDotHop(720L, 0), 1e-4f) // 60% of 1200 ms
        assertEquals(0f, typingDotHop(1199L, 0), 1e-4f)
    }

    @Test
    fun staggeredTripletIsCompletelyStillForExactly120MsPerBeat() {
        var stillMs = 0
        for (ms in 0 until DshnMotion.DotsCycle) {
            val h0 = typingDotHop(ms.toLong(), 0)
            val h1 = typingDotHop(ms.toLong(), 1)
            val h2 = typingDotHop(ms.toLong(), 2)
            if (h0 == 0f && h1 == 0f && h2 == 0f) stillMs++
        }
        // Dots span [0..720], [180..900], [360..1080] => all three rest only in [1080..1200) = 120 ms (plus boundary 0).
        assertTrue("expected ~120 ms all-still, was $stillMs", stillMs in 119..122)
    }
}
