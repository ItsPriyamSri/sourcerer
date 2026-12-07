package app.sourcerer.model

import android.graphics.Bitmap
import app.sourcerer.domain.IDENTIFY_SYSTEM
import app.sourcerer.domain.LISTING_SYSTEM
import app.sourcerer.domain.identifyUserPrompt
import app.sourcerer.domain.parseIdentification
import kotlin.time.TimeSource

class GemmaIdentifier(private val engine: GemmaEngine) : Identifier {
    override suspend fun identify(photo: Bitmap?, note: String?): Identified {
        val start = TimeSource.Monotonic.markNow()
        val resized = photo?.let {
            val edge = maxOf(it.width, it.height)
            if (edge <= 1024) it else Bitmap.createScaledBitmap(
                it, (it.width * 1024L / edge).toInt().coerceAtLeast(1),
                (it.height * 1024L / edge).toInt().coerceAtLeast(1), true,
            )
        }
        val raw = try {
            engine.generate(IDENTIFY_SYSTEM, identifyUserPrompt(note), resized)
        } finally {
            if (resized !== photo) resized?.recycle()
        }
        return Identified(parseIdentification(raw, note), start.elapsedNow().inWholeMilliseconds, "gemma-4-e2b (on device)")
    }

    override suspend fun writeListing(prompt: String): String = engine.generate(LISTING_SYSTEM, prompt, null)
}
