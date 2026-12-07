@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.sourcerer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.sourcerer.domain.*
import app.sourcerer.ui.theme.rememberReducedMotion

@Composable
internal fun ItemDetailScreen(item: Item, state: AppState, model: AppViewModel) {
    val context = LocalContext.current
    var manual by rememberSaveable { mutableStateOf(false) }
    var sold by rememberSaveable { mutableStateOf(false) }
    var buy by rememberSaveable { mutableStateOf(false) }
    var receipt by rememberSaveable { mutableStateOf(false) }
    var browserError by rememberSaveable { mutableStateOf<String?>(null) }
    Text(item.identification.title, style = MaterialTheme.typography.headlineMediumEmphasized)
    item.photoPath?.let { LocalPhoto(it, "Saved photo of ${item.identification.title}", Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(MaterialTheme.shapes.large)) }
    Text("${item.identification.condition.name.replace('_', ' ').lowercase()} · ${(item.identification.confidence * 100).toInt()}% identification confidence", style = MaterialTheme.typography.bodySmall)
    item.identification.caveats.forEach { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    item.verdict?.let { VerdictCard(it, item) } ?: Section("Not priced yet") {
        Text("This item is saved, but identification or pricing did not finish. Check the receipt and scan again when Gemma is ready.")
    }
    Section("Price evidence") {
        Text(item.comps.source.name.replace('_', ' '), style = MaterialTheme.typography.labelLargeEmphasized, color = MaterialTheme.colorScheme.primary)
        Text(item.comps.basis)
        if (item.price.expected > 0) {
            Text("Estimated resale ${formatMoney(item.price.expected)}", style = MaterialTheme.typography.titleLargeEmphasized)
            Text("Range ${formatMoney(item.price.low)}–${formatMoney(item.price.high)} · ${item.comps.summary?.count ?: 0} comparable sales")
        } else Text("No supported resale price yet.")
        item.price.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        item.comps.comps.forEach { comp ->
            Text("${formatMoney(comp.price)} · ${comp.title} · ${comp.source.name.replace('_', ' ')}", style = MaterialTheme.typography.bodySmall)
        }
        FilledTonalButton(onClick = {
            try {
                val keywords = item.identification.keywords.ifEmpty { listOf(item.identification.title) }
                CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(ebaySoldSearchUrl(keywords)))
            } catch (_: android.content.ActivityNotFoundException) { browserError = "No browser is installed to open eBay." }
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) {
            Icon(Icons.Outlined.TravelExplore, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Check sold on eBay")
        }
        browserError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text("Opens an online search in your browser. Only search terms are passed, never your photo.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = { manual = true }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) {
            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Add manual sold prices")
        }
    }
    Section("Your item") {
        Text("Status: ${item.status.name}", style = MaterialTheme.typography.titleMediumEmphasized)
        Text("Buy price: ${item.buyPrice?.let(::formatMoney) ?: "Not entered"}")
        TextButton(onClick = { buy = true }, enabled = !state.busy) { Text("Edit buy price") }
        if (item.status == ItemStatus.SOLD) Text("Sold for ${item.soldFor?.let(::formatMoney) ?: "—"}")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ItemStatus.entries.filter { it != ItemStatus.SOLD }.forEach { status ->
                FilterChip(
                    selected = item.status == status, label = { Text(status.name.lowercase().replaceFirstChar(Char::uppercase)) },
                    onClick = { model.setStatus(item.id, status) }, enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Button(onClick = { sold = true }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) {
            Icon(Icons.Outlined.Sell, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (item.status == ItemStatus.SOLD) "Correct sale price" else "Mark sold")
        }
    }
    Section("Listing draft") {
        Text("Generated on device. Review all claims and measurements before posting.", style = MaterialTheme.typography.bodySmall)
        FilledTonalButton(onClick = { model.writeListing(item.id) }, enabled = !state.busy && state.modelLoaded, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) {
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (item.listing == null) "Write listing" else "Regenerate listing")
        }
        if (!state.modelLoaded) Text("Load Gemma in Scan to generate copy. Saved drafts can still be edited.", style = MaterialTheme.typography.bodySmall)
        item.listing?.let { draft -> ListingEditor(item.id, draft, state.busy, model) }
    }
    FilledTonalButton(onClick = { receipt = !receipt }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) {
        Icon(if (receipt) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text("What ran where")
    }
    if (receipt) Section("On-device receipt", container = MaterialTheme.colorScheme.surfaceContainerHigh) {
        if (item.ran.isEmpty()) Text("No completed steps recorded.")
        item.ran.forEach { step ->
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (step.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, contentDescription = null, modifier = Modifier.size(18.dp), tint = if (step.ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error)
                        Text("${step.step} · ${step.locality.name} · ${step.ms} ms", style = MaterialTheme.typography.titleSmallEmphasized)
                    }
                    Text("${step.provider} · ${if (step.ok) "Completed" else "Failed"}", style = MaterialTheme.typography.bodySmall)
                    step.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
    if (manual) AmountDialog("Manual sold prices", "Enter 1–10 prices from actual sold listings. Separate with commas or new lines; USD only.", "Sold prices", "", multiline = true, onDismiss = { manual = false }) {
        model.manualComps(item.id, it); manual = false
    }
    if (sold) AmountDialog("Record sale", "The sale is also added to your local pricing history.", "Sale price (USD)", item.soldFor?.toString() ?: "", onDismiss = { sold = false }) {
        model.markSold(item.id, it); sold = false
    }
    if (buy) AmountDialog("Buy price", "Leave blank if you have not seen the price tag. Zero means free.", "Buy price (USD)", item.buyPrice?.toString() ?: "", onDismiss = { buy = false }) {
        model.updateBuyPrice(item.id, it); buy = false
    }
}

@Composable
internal fun VerdictCard(verdict: Verdict, item: Item) {
    val dark = isSystemInDarkTheme()
    val reducedMotion = rememberReducedMotion()
    val known = item.price.expected > 0
    val label = if (!known) "UNKNOWN" else if (item.buyPrice == null) "OFFER CEILING" else verdict.label.name
    val icon: ImageVector = when {
        !known -> Icons.Outlined.HelpOutline
        item.buyPrice == null -> Icons.Outlined.PriceCheck
        verdict.label == VerdictLabel.BUY -> Icons.Outlined.CheckCircle
        verdict.label == VerdictLabel.MAYBE -> Icons.Outlined.WarningAmber
        else -> Icons.Outlined.Cancel
    }
    val target = when {
        !known || verdict.label == VerdictLabel.UNKNOWN -> MaterialTheme.colorScheme.surfaceContainerHighest
        verdict.label == VerdictLabel.BUY -> if (dark) Color(0xFF1E4634) else Color(0xFFC6ECD7)
        verdict.label == VerdictLabel.MAYBE -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val foreground = when {
        !known || verdict.label == VerdictLabel.UNKNOWN -> MaterialTheme.colorScheme.onSurface
        verdict.label == VerdictLabel.BUY -> if (dark) Color(0xFFC6ECD7) else Color(0xFF092E20)
        verdict.label == VerdictLabel.MAYBE -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onErrorContainer
    }
    val color by animateColorAsState(target, label = "Verdict color")
    val radius by animateDpAsState(
        if (verdict.label == VerdictLabel.BUY && known) 48.dp else 28.dp,
        animationSpec = if (reducedMotion) androidx.compose.animation.core.snap() else MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "Verdict shape",
    )
    Surface(color = color, contentColor = foreground, shape = RoundedCornerShape(radius)) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, contentDescription = null)
                Text(label, style = MaterialTheme.typography.labelLargeEmphasized)
            }
            Text(if (known) "Pay at most" else "Check sold listings", style = MaterialTheme.typography.titleLarge)
            if (known) Text(formatMoney(verdict.maxOffer), style = MaterialTheme.typography.displayMediumEmphasized)
            Text(verdict.reason)
            verdict.economics?.let {
                Text("Expected profit ${formatMoney(it.expectedProfit)} · fees ${formatMoney(it.feesTotal)}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ListingEditor(id: String, draft: ListingDraft, busy: Boolean, model: AppViewModel) {
    val context = LocalContext.current
    var title by rememberSaveable(draft) { mutableStateOf(draft.title) }
    var description by rememberSaveable(draft) { mutableStateOf(draft.description) }
    var price by rememberSaveable(draft) { mutableStateOf(draft.price.toString()) }
    OutlinedTextField(title, { title = it }, label = { Text("Listing title") }, supportingText = { Text("${title.length}/80 characters") }, isError = title.length > 80, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
    OutlinedTextField(description, { description = it }, label = { Text("Listing description") }, minLines = 4, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
    OutlinedTextField(price, { price = it }, label = { Text("Asking price (USD)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
    Button(onClick = { model.saveListing(id, title, description, price) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) { Text("Save draft") }
    val shareText = "$title\n\n$description\n\nAsking price: $$price"
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Listing", shareText))
        }, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Copy listing")
        }
        FilledTonalButton(onClick = {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText), "Share listing"))
        }, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Share listing")
        }
    }
    draft.tips.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun AmountDialog(title: String, description: String, label: String, initial: String, multiline: Boolean = false, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(title, style = MaterialTheme.typography.headlineSmallEmphasized) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(description)
                OutlinedTextField(value, { value = it }, label = { Text(label) }, singleLine = !multiline,
                    minLines = if (multiline) 3 else 1, keyboardOptions = KeyboardOptions(keyboardType = if (multiline) KeyboardType.Text else KeyboardType.Decimal),
                    shape = MaterialTheme.shapes.medium)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(value) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}