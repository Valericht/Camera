package app.twincam

import app.twincam.storage.StorageEstimator
import org.junit.Assert.*
import org.junit.Test

class StorageEstimatorTest {
    @Test fun dualHevcStandard_about_3_55MBps() {
        val bps = StorageEstimator.bytesPerSec(listOf(14_000_000L, 14_000_000L), 2)
        assertEquals(3.55, bps / 1_000_000, 0.05)
    }

    @Test fun remaining_and_thresholds() {
        assertEquals(100L, StorageEstimator.remainingSec(1000, 10.0))
        assertTrue(StorageEstimator.shouldWarn(299)); assertFalse(StorageEstimator.shouldWarn(300))
        assertTrue(StorageEstimator.shouldStop(299L * 1024 * 1024))
        assertFalse(StorageEstimator.shouldStop(301L * 1024 * 1024))
    }

    @Test fun defaultBitrates() {
        assertEquals(14_000_000L, StorageEstimator.defaultBitrateBps(1920, 1080, 30, false, false))
        assertEquals(36_000_000L, StorageEstimator.defaultBitrateBps(1920, 1080, 30, true, true))
        assertEquals(90_000_000L, StorageEstimator.defaultBitrateBps(3840, 2160, 60, true, false))
    }
}
