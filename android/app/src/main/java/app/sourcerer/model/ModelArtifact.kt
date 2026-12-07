package app.sourcerer.model

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

object ModelArtifact {
    const val SIZE_BYTES = 2_588_147_712L
    const val SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
    const val URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/2e12bfd869b2962984f97a1f2a26807316d534cc/gemma-4-E2B-it.litertlm"
}

internal fun copyVerifiedModel(
    input: InputStream,
    destination: File,
    expectedBytes: Long = ModelArtifact.SIZE_BYTES,
    expectedSha256: String = ModelArtifact.SHA256,
    onProgress: (Long) -> Unit = {},
) {
    val partial = File(destination.parentFile, "${destination.name}.partial")
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        partial.outputStream().buffered().use { output ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                total += count
                require(total <= expectedBytes) { "This is not the pinned Gemma 4 E2B bundle (file too large)." }
                output.write(buffer, 0, count)
                digest.update(buffer, 0, count)
                onProgress(total)
            }
        }
        require(total == expectedBytes) { "Model file is incomplete or is a different bundle." }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        require(actual == expectedSha256) { "Model SHA-256 does not match. Import the pinned bundle again." }
        check(partial.renameTo(destination)) { "Could not activate the verified model." }
    } finally {
        partial.delete()
    }
}
