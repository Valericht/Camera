package app.twincam.domain.model

/** Tabel transisi state rekam (Architecture §5.5). Murni, tanpa Android. */
enum class RecState { IDLE, READY, RECORDING, SWAPPING, FINALIZING }

enum class RecEvent { PREPARED, REC, STOP, SWAP, SWAP_DONE, SWAP_TIMEOUT, FAULT, FINALIZED, RELEASED }

object RecordingStateMachine {
    /** Mengembalikan state baru, atau null bila transisi tidak diizinkan (event diabaikan). */
    fun next(s: RecState, e: RecEvent): RecState? = when (s) {
        RecState.IDLE -> when (e) { RecEvent.PREPARED -> RecState.READY; else -> null }
        RecState.READY -> when (e) {
            RecEvent.REC -> RecState.RECORDING
            RecEvent.RELEASED -> RecState.IDLE
            else -> null
        }
        RecState.RECORDING -> when (e) {
            RecEvent.SWAP -> RecState.SWAPPING
            RecEvent.STOP, RecEvent.FAULT -> RecState.FINALIZING
            else -> null
        }
        RecState.SWAPPING -> when (e) {
            RecEvent.SWAP_DONE, RecEvent.SWAP_TIMEOUT -> RecState.RECORDING
            RecEvent.STOP, RecEvent.FAULT -> RecState.FINALIZING
            else -> null          // SWAP ganda diabaikan (AC-01.5)
        }
        RecState.FINALIZING -> when (e) { RecEvent.FINALIZED -> RecState.READY; else -> null }
    }

    /** Ganti mode/LOG/resolusi/codec hanya saat READY. */
    fun canChangeConfig(s: RecState) = s == RecState.READY
}
