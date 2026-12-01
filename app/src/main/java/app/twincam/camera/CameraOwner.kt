package app.twincam.camera

/** Hanya satu pemilik kamera pada satu waktu (Architecture §5.4). */
enum class Owner { NONE, PHOTO_CAMERAX, VIDEO_CAMERA2 }

class CameraOwner {
    @Volatile var current: Owner = Owner.NONE; private set

    /** [stopOld] harus menunggu penutupan benar-benar selesai (onClosed / unbind) sebelum kembali. */
    suspend fun switchTo(target: Owner, stopOld: suspend (Owner) -> Unit, startNew: suspend (Owner) -> Unit) {
        if (current == target) return
        if (current != Owner.NONE) stopOld(current)
        current = Owner.NONE
        if (target != Owner.NONE) { startNew(target); current = target }
    }
}
