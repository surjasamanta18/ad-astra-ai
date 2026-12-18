package com.astra.agent.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AstraFrameSizingTest {
    @Test fun keepsSmallFramesWithinTheirOriginalDimensions() {
        val size = AstraFrameSizing.calculate(640, 480)
        assertEquals(AstraFrameSizing.Size(640, 480), size)
    }

    @Test fun boundsLargeLandscapeFramesToHdBudget() {
        val size = AstraFrameSizing.calculate(1920, 1080)
        assertEquals(AstraFrameSizing.Size(1280, 720), size)
    }

    @Test fun boundsPortraitFramesWithoutExceedingPixelBudget() {
        val size = AstraFrameSizing.calculate(1080, 2400)
        assertEquals(576, size.width)
        assertEquals(1280, size.height)
        assert(size.width.toLong() * size.height <= 1280L * 720L)
    }

    @Test fun rejectsInvalidDimensions() {
        assertThrows(IllegalArgumentException::class.java) {
            AstraFrameSizing.calculate(0, 1080)
        }
    }
}
