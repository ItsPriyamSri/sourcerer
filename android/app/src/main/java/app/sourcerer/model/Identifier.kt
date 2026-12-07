package app.sourcerer.model

import android.graphics.Bitmap
import app.sourcerer.domain.Identification

interface Identifier {
    suspend fun identify(photo: Bitmap?, note: String?): Identified
    suspend fun writeListing(prompt: String): String
}

data class Identified(val identification: Identification, val ms: Long, val provider: String)
