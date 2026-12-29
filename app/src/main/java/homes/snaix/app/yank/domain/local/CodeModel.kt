package homes.snaix.app.yank.domain.local

/** A finite classifier over an existing OCR span. It never generates digits. */
internal interface CodeModel : AutoCloseable {
    /** Order is fixed by the export script: unrelated, pickup, express, queue, voucher. */
    fun scores(markedText: String): FloatArray
}
