package app.sourcerer.data

import kotlinx.serialization.json.Json

/** Shared by Room records and preferences, including zero-cost economics with infinite ROI. */
val storageJson: Json = Json {
    allowSpecialFloatingPointValues = true
    encodeDefaults = true
    ignoreUnknownKeys = true
}
