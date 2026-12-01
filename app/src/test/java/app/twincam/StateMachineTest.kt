package app.twincam

import app.twincam.domain.model.RecEvent.*
import app.twincam.domain.model.RecState.*
import app.twincam.domain.model.RecordingStateMachine as M
import org.junit.Assert.*
import org.junit.Test

class StateMachineTest {
    @Test fun happyPath() {
        assertEquals(READY, M.next(IDLE, PREPARED))
        assertEquals(RECORDING, M.next(READY, REC))
        assertEquals(SWAPPING, M.next(RECORDING, SWAP))
        assertEquals(RECORDING, M.next(SWAPPING, SWAP_DONE))
        assertEquals(FINALIZING, M.next(RECORDING, STOP))
        assertEquals(READY, M.next(FINALIZING, FINALIZED))
    }

    @Test fun doubleSwapIgnored() = assertNull(M.next(SWAPPING, SWAP))
    @Test fun swapTimeoutReturnsToRecording() = assertEquals(RECORDING, M.next(SWAPPING, SWAP_TIMEOUT))
    @Test fun faultFinalizesFromRecordingAndSwapping() {
        assertEquals(FINALIZING, M.next(RECORDING, FAULT)); assertEquals(FINALIZING, M.next(SWAPPING, FAULT))
    }
    @Test fun noRecWhileFinalizing() = assertNull(M.next(FINALIZING, REC))
    @Test fun configOnlyWhenReady() {
        assertTrue(M.canChangeConfig(READY)); assertFalse(M.canChangeConfig(RECORDING))
        assertFalse(M.canChangeConfig(SWAPPING)); assertFalse(M.canChangeConfig(FINALIZING))
    }
}
