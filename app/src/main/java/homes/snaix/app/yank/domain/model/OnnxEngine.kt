package homes.snaix.app.yank.domain.model

import java.io.File
import java.net.URL
import java.nio.file.Files

/** Fixed native dependency for the standalone ARM64 APK. Only model data uses the editable repository. */
internal object OnnxEngine {
    const val VERSION = "1.32.0"
    const val REPO = "Sniax/Yank-0.5B-ONNX"
    private const val REVISION = "15e60f0c0e436adfed0ae5e7755ddf732bd0aea3"
    val library = ModelFile(
        "libonnxruntime.so", 36_307_784,
        "cdb41e8b7d0e3cb5e000c705e9904979c3b11de6e4614d2e4398e04ae8dcb1bb"
    )
    val archive = ModelFile(
        "libonnxruntime.so.gz", 13_713_465,
        "b28e25108139cd88e1b8f8cb2bb1011a5a1f5f2221661cf92817c58b688f2c4e", library
    )
    val url get() = URL(
        "https://huggingface.co/$REPO/resolve/$REVISION/runtime/$VERSION/arm64-v8a/${archive.name}"
    )

    private var loaded = false

    /** The stock Android binding loads its JNI bridge by name. Resolve its dependency first. */
    @Synchronized
    fun load(directory: File) {
        if (loaded) return
        // Android may canonicalize a private directory through a different app-data alias.
        check(!Files.isSymbolicLink(directory.toPath())) { "Unexpected engine directory link" }
        val file = directory.canonicalFile.resolve(library.name)
        check(!Files.isSymbolicLink(file.toPath()) && file.canonicalFile == file) {
            "Unexpected engine file link"
        }
        check(!file.canWrite()) { "Writable ONNX Runtime" }
        check(library.matches(file)) { "Unverified ONNX Runtime" }
        System.load(file.absolutePath)
        loaded = true
    }
}
