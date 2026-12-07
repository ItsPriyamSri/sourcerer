package app.sourcerer.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import app.sourcerer.MainActivity
import app.sourcerer.SourcererApplication
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test

class ModelSetupTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun freshInstallRequiresVerifiedModelBeforeScanning() {
        val app = compose.activity.application as SourcererApplication
        assumeFalse("Fresh-install test requires no installed model", app.modelStore.file.exists())
        compose.onNodeWithText("One download. Offline from there.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Download model · 2.59 GB").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Import local .litertlm file").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Identify & price").performScrollTo().assertIsNotEnabled()
    }
}
