package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DomainPurityTest {
    @Test fun domainHasNoAndroidAndroidxOrLiteRtImports() {
        val root = listOf(
            "src/main/java/app/sourcerer/domain",
            "app/src/main/java/app/sourcerer/domain",
            "android/app/src/main/java/app/sourcerer/domain",
        ).map { File(it).absoluteFile }.firstOrNull { it.isDirectory }
        assertNotNull("Could not locate domain sources; purity check must not pass vacuously", root)
        val files = root!!.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("Domain source set must not be empty", files.isNotEmpty())
        val forbidden = Regex("^\\s*import\\s+(android|androidx|com\\.google\\.ai|com\\.google\\.litert|org\\.tensorflow)\\.", RegexOption.MULTILINE)
        files.forEach { file -> assertFalse(file.absolutePath, forbidden.containsMatchIn(file.readText())) }
    }
}
