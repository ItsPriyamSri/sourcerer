package app.sourcerer.spike

import app.sourcerer.model.copyVerifiedModel
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelImportTest {
    @get:Rule val temporary = TemporaryFolder()
    private val bytes = "test model".toByteArray()
    private val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    @Test fun verifiedImportActivates() {
        val target = File(temporary.root, "model.litertlm")
        copyVerifiedModel(bytes.inputStream(), target, bytes.size.toLong(), hash)
        assertArrayEquals(bytes, target.readBytes())
        assertFalse(File(temporary.root, "model.litertlm.partial").exists())
    }

    @Test fun badHashPreservesExistingModelAndDeletesPartial() {
        val target = temporary.newFile("model.litertlm").apply { writeText("existing") }
        assertThrows(IllegalArgumentException::class.java) {
            copyVerifiedModel(bytes.inputStream(), target, bytes.size.toLong(), "0".repeat(64))
        }
        assertArrayEquals("existing".toByteArray(), target.readBytes())
        assertFalse(File(temporary.root, "model.litertlm.partial").exists())
    }

    @Test fun truncatedAndOversizeImportsNeverActivate() {
        for (size in listOf(bytes.size - 1L, bytes.size + 1L)) {
            val target = File(temporary.root, "model.litertlm")
            assertThrows(IllegalArgumentException::class.java) {
                copyVerifiedModel(bytes.inputStream(), target, size, hash)
            }
            assertFalse(target.exists())
            assertFalse(File(temporary.root, "model.litertlm.partial").exists())
        }
    }

    @Test fun interruptedCopyDeletesPartial() {
        val target = File(temporary.root, "model.litertlm")
        val input = object : InputStream() {
            override fun read(): Int = throw IOException("Disconnected")
        }
        assertThrows(IOException::class.java) {
            copyVerifiedModel(input, target, bytes.size.toLong(), hash)
        }
        assertFalse(target.exists())
        assertFalse(File(temporary.root, "model.litertlm.partial").exists())
    }
}
