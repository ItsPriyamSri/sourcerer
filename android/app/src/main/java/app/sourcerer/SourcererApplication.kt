package app.sourcerer

import android.app.Application
import app.sourcerer.model.ModelDownloader
import app.sourcerer.model.ModelStore

class SourcererApplication : Application() {
    val modelStore by lazy { ModelStore(noBackupFilesDir) }
    val modelDownloader by lazy { ModelDownloader(this, modelStore) }
}
