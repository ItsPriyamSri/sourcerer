package app.sourcerer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.sourcerer.spike.SpikeViewModel
import java.util.Locale

class SpikeActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val colors = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context)
                else dynamicLightColorScheme(context)
            MaterialExpressiveTheme(colorScheme = colors) {
                SpikeScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SpikeScreen(model: SpikeViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val importModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::importModel)
    }
    val selectPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(model::selectPhoto)
    }
    val exportReport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
        uri?.let(model::exportReport)
    }
    Scaffold { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Sourcerer", style = MaterialTheme.typography.headlineLarge)
            Text("On-device vision spike", style = MaterialTheme.typography.titleMedium)
            Text("Prove the phone can identify a real item before building the rest. No prices or verdicts yet.")
            Text(
                "${model.device}\n${String.format(Locale.US, "%.1f", model.ramBytes / 1_073_741_824.0)} GiB RAM",
                style = MaterialTheme.typography.bodySmall,
            )
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("1. Prepare Gemma", style = MaterialTheme.typography.titleLarge)
                    Text("Gemma 4 E2B · 2.59 GB · Apache-2.0\nImport the pinned .litertlm bundle from local storage. Allow 2.85 GB free space. SHA-256 is checked before loading.")
                    OutlinedButton(
                        onClick = { importModel.launch(arrayOf("*/*")) },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(if (state.imported) "Replace model file" else "Import model file") }
                    Text("Language model backend", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilterChip(
                            selected = !state.useGpu,
                            onClick = { model.setGpu(false) },
                            label = { Text("CPU") },
                            enabled = !state.busy,
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                        FilterChip(
                            selected = state.useGpu,
                            onClick = { model.setGpu(true) },
                            label = { Text("GPU") },
                            enabled = !state.busy,
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    Text("Vision uses GPU in both modes. Changing the backend requires a reload.", style = MaterialTheme.typography.bodySmall)
                    Button(
                        onClick = model::load,
                        enabled = state.imported && !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(if (state.loaded) "Reload model" else "Load model") }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("2. Identify a real item", style = MaterialTheme.typography.titleLarge)
                    state.photo?.let { photo ->
                        Image(
                            bitmap = photo.asImageBitmap(),
                            contentDescription = "Selected second-hand item for on-device identification",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                        )
                    }
                    OutlinedButton(
                        onClick = { selectPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("Choose item photo") }
                    OutlinedTextField(
                        value = state.note,
                        onValueChange = model::setNote,
                        label = { Text("Optional item note") },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = model::identify,
                        enabled = state.loaded && state.photo != null && !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("Identify on this phone") }
                    Text("Photos stay on this phone. Identification runs locally; the main app uses the network only to download the model.", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (state.busy) LoadingIndicator()
            Text(state.status, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
            }
            Text("3. Inspect the evidence", style = MaterialTheme.typography.titleLarge)
            Text("Completed identifies this session: ${state.completed}")
            state.loadMs?.let { Text("Engine initialization: $it ms") }
            state.identifyMs?.let { Text("Identification: $it ms", style = MaterialTheme.typography.headlineSmall) }
            state.peakRssKb?.let { Text("Process peak RSS since launch: ${it / 1024} MiB (not total GPU memory)") }
            if (state.raw.isNotEmpty()) {
                SelectionContainer {
                    Text(state.raw, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text("Run five different real items. If identification exceeds 30 seconds or Android kills the app, the gate has not passed.")
            OutlinedButton(
                onClick = { exportReport.launch("sourcerer-spike.jsonl") },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Export measurements and raw output") }
        }
    }
}
