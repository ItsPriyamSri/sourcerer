@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.sourcerer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.sourcerer.ui.theme.rememberReducedMotion
import kotlinx.coroutines.delay

private enum class Destination(val label: String, val icon: ImageVector) {
    Scan("Scan", Icons.Outlined.AddAPhoto), Queue("Queue", Icons.Outlined.Inventory2),
    Insights("Insights", Icons.Outlined.BarChart), Settings("Settings", Icons.Outlined.Settings),
}

@Composable
fun SourcererApp(model: AppViewModel = viewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val items by model.items.collectAsStateWithLifecycle()
    val cost by model.cost.collectAsStateWithLifecycle()
    val gpu by model.useGpu.collectAsStateWithLifecycle()
    val modelState by model.modelState.collectAsStateWithLifecycle()
    var destination by rememberSaveable { mutableStateOf(Destination.Scan) }
    val selected = items.find { it.id == state.selectedId }
    val reducedMotion = rememberReducedMotion()
    val bannerSpatial = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    val bannerEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val screenSpatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val screenEffects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val screenExitEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val scrollStates = Destination.entries.associateWith { rememberScrollState() }
    val detailScroll = rememberScrollState()
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(4000)
            model.clearMessage()
        }
    }
    BackHandler(state.selectedId != null) { model.select(null) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { page ->
                    NavigationBarItem(
                        selected = page == destination,
                        onClick = { destination = page; model.select(null); model.clearNotice() },
                        icon = { Icon(page.icon, contentDescription = null) },
                        label = { Text(page.label) },
                    )
                }
            }
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedContent(
                targetState = state.busy,
                transitionSpec = {
                    if (reducedMotion) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    else (slideInVertically(bannerSpatial) { -it / 2 } + fadeIn(bannerEffects)) togetherWith
                        (slideOutVertically(bannerSpatial) { -it / 2 } + fadeOut(bannerEffects))
                },
                label = "busy",
            ) { busy ->
                if (busy) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large, modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ContainedLoadingIndicator(Modifier.size(40.dp))
                            Text(state.stage, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmallEmphasized)
                        }
                    }
                }
            }
            state.error?.let { message ->
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Text(message, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Assertive }, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = model::clearNotice) { Text("Dismiss") }
                    }
                }
            }
            state.message?.let { message ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            AnimatedContent(
                targetState = selected?.id ?: destination.name,
                transitionSpec = {
                    if (reducedMotion) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    else (slideInVertically(screenSpatial) { it / 6 } + fadeIn(screenEffects)) togetherWith
                        (slideOutVertically(screenSpatial) { -it / 6 } + fadeOut(screenExitEffects))
                },
                modifier = Modifier.weight(1f).widthIn(max = 680.dp).fillMaxWidth(),
                label = "screen",
            ) { target ->
                val detail = items.find { it.id == target }
                val scroll = if (detail != null) detailScroll else scrollStates.getValue(destination)
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    if (detail != null) {
                        TextButton(onClick = { model.select(null) }) {
                            Icon(Icons.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Back to ${destination.label.lowercase()}")
                        }
                        ItemDetailScreen(detail, state, model)
                    } else when (destination) {
                        Destination.Scan -> ScanScreen(state, modelState, model)
                        Destination.Queue -> ListingsScreen(items, model::select, onScan = { destination = Destination.Scan })
                        Destination.Insights -> InsightsScreen(items, onScan = { destination = Destination.Scan })
                        Destination.Settings -> CostSettingsScreen(cost, gpu, state.busy, model)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
internal fun ScreenHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("SOURCERER / ON DEVICE", style = MaterialTheme.typography.labelMediumEmphasized, color = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.displaySmallEmphasized)
        Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Section(
    title: String,
    container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(color = container, shape = MaterialTheme.shapes.largeIncreased, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
            content()
        }
    }
}