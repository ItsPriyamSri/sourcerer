@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.sourcerer.ui

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.sourcerer.model.*
import java.io.File

@Composable
internal fun ScanScreen(state: AppState, modelState: ModelState, model: AppViewModel) {
    var note by rememberSaveable { mutableStateOf("") }
    var buy by rememberSaveable { mutableStateOf("") }
    var pendingCamera by rememberSaveable { mutableStateOf<String?>(null) }
    var captureError by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        pendingCamera?.let { model.captured(it, success) }
        pendingCamera = null
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(model::pickPhoto) }
    ScreenHeading("Find your next flip.", "Identify the item. Check the evidence. Know what to pay.")
    if (!state.modelLoaded) ModelSetupScreen(modelState, state.busy, model)
    Section("The item") {
        state.photoPath?.let {
            LocalPhoto(it, "Item photo, stored only on this phone", Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(MaterialTheme.shapes.large))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = {
                    try {
                        val (path, uri) = model.cameraFile()
                        pendingCamera = path
                        camera.launch(uri)
                    } catch (_: ActivityNotFoundException) { captureError = "No camera app found. Choose a photo instead." }
                },
                enabled = !state.busy,
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            ) {
                Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Take photo")
            }
            FilledTonalButton(
                onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = !state.busy,
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Choose photo")
            }
        }
        if (state.photoPath != null) {
            TextButton(onClick = { confirmRemove = true }, enabled = !state.busy) {
                Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Remove photo")
            }
        }
        captureError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        OutlinedTextField(
            value = note, onValueChange = { note = it }, enabled = !state.busy,
            label = { Text("Item description or note") }, minLines = 2,
            placeholder = { Text("Brand, label, size, visible wear…") }, modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        )
        OutlinedTextField(
            value = buy, onValueChange = { buy = it }, enabled = !state.busy,
            label = { Text("Buy price (optional, USD)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
        )
        Button(
            onClick = { model.scan(note, buy) },
            enabled = state.modelLoaded && !state.busy && (state.photoPath != null || note.isNotBlank()),
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            shape = MaterialTheme.shapes.large,
        ) {
            if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.AutoAwesome, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text("Identify & price", style = MaterialTheme.typography.titleMedium)
        }
        if (!state.modelLoaded) Text("Download and load Gemma above to enable identification.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("No price tag? Leave it blank for an offer ceiling, not a BUY label.", style = MaterialTheme.typography.bodySmall)
    }
    Text("Photos never leave this app. Only the model download uses the network. Sold-listing searches open separately in your browser.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (confirmRemove) AlertDialog(
        onDismissRequest = { confirmRemove = false },
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text("Remove photo?", style = MaterialTheme.typography.headlineSmallEmphasized) },
        text = { Text("The photo for this scan will be deleted from the phone. Your note and any saved prices stay.") },
        confirmButton = { TextButton(onClick = { model.clearPhoto(); confirmRemove = false }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Keep") } },
    )
}

@Composable
internal fun ModelSetupScreen(state: ModelState, busy: Boolean, model: AppViewModel) {
    var wifi by rememberSaveable { mutableStateOf(true) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::importModel) }
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("One download. Offline from there.", style = MaterialTheme.typography.headlineSmallEmphasized, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(
                "Gemma 4 E2B identifies items on your phone. The verified model is 2.59 GB. Allow 5.44 GB free for download and verification, or 2.85 GB for a local import. Wi-Fi recommended.",
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            when (state) {
                is ModelState.Downloading -> {
                    val fraction = if (state.total > 0) (state.bytes.toDouble() / state.total).toFloat().coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(MaterialTheme.shapes.extraSmall), trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f))
                    Text("${state.bytes / 1_000_000} / ${if (state.total > 0) state.total / 1_000_000 else 2588} MB · resumes when the network returns", color = MaterialTheme.colorScheme.onPrimaryContainer)
                    TextButton(onClick = model::cancelDownload) { Text("Cancel download") }
                }
                is ModelState.Importing -> {
                    LinearProgressIndicator(progress = { (state.bytes.toDouble() / state.total).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(MaterialTheme.shapes.extraSmall), trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f))
                    Text("Importing local file · ${state.bytes / 1_000_000} / ${state.total / 1_000_000} MB", color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                ModelState.Verifying -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("Checking SHA-256. The model will not load unless it matches.", color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                is ModelState.Ready -> {
                    Text("Model verified. Ready for on-device use.", color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Button(onClick = model::loadModel, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) {
                        Icon(Icons.Outlined.Bolt, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Text("Load Gemma", style = MaterialTheme.typography.titleMedium)
                    }
                }
                is ModelState.Failed -> {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                    if (state.reason == FailReason.LOAD_FAILED) {
                        TextButton(onClick = model::recheckModel, enabled = !busy) { Text("Recheck installed model") }
                    }
                }
                ModelState.NotInstalled -> Text("Not installed yet · Apache-2.0", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            if (state !is ModelState.Downloading && state !is ModelState.Importing && state != ModelState.Verifying && state !is ModelState.Ready) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = wifi, onCheckedChange = { wifi = it }, enabled = !busy)
                    Text("Download over Wi-Fi only", color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Button(onClick = { model.downloadModel(wifi) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp), shape = MaterialTheme.shapes.large) {
                    Icon(Icons.Outlined.Download, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Text(if (state is ModelState.Failed) "Retry model download" else "Download model · 2.59 GB", style = MaterialTheme.typography.titleMedium)
                }
            }
            FilledTonalButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import local .litertlm file")
            }
            Text("Import checks the same pinned hash. Files from a different model or revision are rejected.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
internal fun LocalPhoto(path: String, description: String, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(initialValue = null, path) {
        value = runCatching { decode(File(path)) }.getOrNull()
    }
    bitmap?.let {
        Image(it.asImageBitmap(), contentDescription = description, contentScale = ContentScale.Fit, modifier = modifier)
    }
}