@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.sourcerer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.sourcerer.domain.*
import app.sourcerer.ui.theme.rememberReducedMotion

@Composable
internal fun ListingsScreen(items: List<Item>, select: (String) -> Unit, onScan: () -> Unit) {
    var filter by rememberSaveable { mutableStateOf<ItemStatus?>(null) }
    ScreenHeading("Your finds.", "From the first look to the final sale. Everything stays on this phone.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All") }, modifier = Modifier.heightIn(min = 48.dp))
        ItemStatus.entries.forEach { status ->
            FilterChip(selected = filter == status, onClick = { filter = status }, label = { Text(status.name.lowercase().replaceFirstChar(Char::uppercase)) }, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
    val visible = items.filter { filter == null || it.status == filter }
    if (visible.isEmpty()) Section("Nothing here yet") {
        Text("Scan an item to save your first find. Failed scans are kept too, so you do not lose the photo.")
        Button(onClick = onScan, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) {
            Icon(Icons.Outlined.AddAPhoto, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Scan your first item")
        }
    }
    visible.forEach { item -> QueueCard(item, select) }
}

@Composable
private fun QueueCard(item: Item, select: (String) -> Unit) {
    val reducedMotion = rememberReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val radius by animateDpAsState(
        if (pressed) 12.dp else 28.dp,
        animationSpec = if (reducedMotion) androidx.compose.animation.core.snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "Card shape",
    )
    Surface(
        onClick = { select(item.id) }, interactionSource = interaction,
        color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(radius),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            item.photoPath?.let { LocalPhoto(it, "Photo of ${item.identification.title}", Modifier.size(72.dp).clip(MaterialTheme.shapes.medium)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, shape = MaterialTheme.shapes.extraSmall) {
                    Text(item.status.name, style = MaterialTheme.typography.labelMediumEmphasized, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Text(item.identification.title, style = MaterialTheme.typography.titleMediumEmphasized)
                Text(if (item.price.expected > 0) "Resale ${formatMoney(item.price.expected)} · ${item.comps.source.name.replace('_', ' ')}" else "No price evidence yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (item.status == ItemStatus.SOLD) Text("Sold for ${item.soldFor?.let(::formatMoney) ?: "—"}", style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun InsightsScreen(items: List<Item>, onScan: () -> Unit) {
    val stats = portfolioStats(items.map { PortfolioRow(it.status, it.buyPrice, it.soldFor, it.verdict?.economics) })
    ScreenHeading("The bigger picture.", "Your own sales, not predictions dressed up as facts.")
    Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Portfolio", style = MaterialTheme.typography.titleMediumEmphasized)
            Text("${stats.itemCount} items · ${stats.soldCount} sold", style = MaterialTheme.typography.titleLarge)
            Text(formatMoney(stats.revenue), style = MaterialTheme.typography.displayMediumEmphasized)
            Text("Recorded sales revenue")
            Text("Purchase prices entered: ${formatMoney(stats.spent)}")
            Text("Sell-through: ${(stats.sellThrough * 100).toInt()}%")
        }
    }
    Section("Profit") {
        Text("Gross realised: ${formatMoney(stats.realisedProfit)}", style = MaterialTheme.typography.headlineSmallEmphasized)
        Text("Sale revenue minus entered purchase prices; selling fees and shipping are not deducted from this historical total.", style = MaterialTheme.typography.bodySmall)
        Text("Estimated unsold profit: ${formatMoney(stats.unrealisedProfit)}", style = MaterialTheme.typography.titleMedium)
        Text("Only bought/listed items with an estimate contribute. Missing buy prices are not reliable profit evidence.", style = MaterialTheme.typography.bodySmall)
    }
    if (items.isEmpty()) {
        Text("Your insights will grow as you save items and record sales.")
        FilledTonalButton(onClick = onScan, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) {
            Icon(Icons.Outlined.AddAPhoto, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Scan an item")
        }
    }
}

@Composable
internal fun CostSettingsScreen(cost: CostModel, gpu: Boolean, busy: Boolean, model: AppViewModel) {
    var marketplace by remember(cost) { mutableStateOf(cost.marketplace) }
    var platform by remember(cost) { mutableStateOf(percentText(cost.platformFeePct)) }
    var payment by remember(cost) { mutableStateOf(percentText(cost.paymentFeePct)) }
    var flat by remember(cost) { mutableStateOf(cost.paymentFlat.toString()) }
    var shipping by remember(cost) { mutableStateOf(cost.shippingCost.toString()) }
    var supplies by remember(cost) { mutableStateOf(cost.suppliesCost.toString()) }
    var multiple by remember(cost) { mutableStateOf(cost.targetMultiple.toString()) }
    var profit by remember(cost) { mutableStateOf(cost.minProfit.toString()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var showFieldErrors by rememberSaveable { mutableStateOf(false) }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::importCsv) }
    ScreenHeading("Make the math yours.", "Conservative defaults. Every fee and target is editable.")
    Section("Marketplace & costs") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MarketplaceId.entries.forEach { value ->
                FilterChip(selected = marketplace == value, enabled = !busy, onClick = {
                    marketplace = value
                    val defaults = defaultCostModel(value)
                    platform = percentText(defaults.platformFeePct)
                    payment = percentText(defaults.paymentFeePct)
                    flat = defaults.paymentFlat.toString()
                    shipping = defaults.shippingCost.toString()
                    supplies = defaults.suppliesCost.toString()
                }, label = { Text(value.name.lowercase().replaceFirstChar(Char::uppercase)) }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        CostField("Platform fee (%)", platform, busy, showFieldErrors && parseAmount(platform) == null) { platform = it }
        CostField("Payment fee (%)", payment, busy, showFieldErrors && parseAmount(payment) == null) { payment = it }
        CostField("Flat payment fee (USD)", flat, busy, showFieldErrors && parseAmount(flat) == null) { flat = it }
        CostField("Shipping cost (USD)", shipping, busy, showFieldErrors && parseAmount(shipping) == null) { shipping = it }
        CostField("Supplies cost (USD)", supplies, busy, showFieldErrors && parseAmount(supplies) == null) { supplies = it }
        CostField("Target multiple", multiple, busy, showFieldErrors && parseAmount(multiple) == null) { multiple = it }
        CostField("Minimum profit (USD)", profit, busy, showFieldErrors && parseAmount(profit) == null) { profit = it }
        Text("Fees are capped at 60% platform / 15% payment; target multiple is 1–20. Other costs cannot be negative.", style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = {
            showFieldErrors = true
            try {
                fun amount(text: String) = requireNotNull(parseAmount(text))
                model.saveCost(mergeCostModel(cost) {
                    copy(marketplace = marketplace, platformFeePct = amount(platform) / 100, paymentFeePct = amount(payment) / 100,
                        paymentFlat = amount(flat), shippingCost = amount(shipping), suppliesCost = amount(supplies),
                        targetMultiple = amount(multiple), minProfit = amount(profit))
                })
                error = null
                showFieldErrors = false
            } catch (exception: IllegalArgumentException) { error = exception.message }
        }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) { Text("Save cost settings") }
    }
    Section("Your sold history") {
        Text("Import a CSV with title and price columns; optional category and sold date. Quoted prices such as \"$1,234.50\" are supported.")
        FilledTonalButton(onClick = { csv.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel")) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.large) { Text("Import sold CSV") }
        Text("Imported rows are labelled local history. Re-importing a file adds its rows again.", style = MaterialTheme.typography.bodySmall)
    }
    Section("On-device model") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Use GPU for language model", Modifier.weight(1f))
            Switch(checked = gpu, onCheckedChange = model::setGpu, enabled = !busy)
        }
        Text("Vision always uses GPU. If loading fails, try CPU for language inference, then reload in Scan.", style = MaterialTheme.typography.bodySmall)
        Text("Model: Gemma 4 E2B · LiteRT-LM\nNo analytics. No server. No photo uploads.")
    }
}

private fun percentText(fraction: Double): String =
    String.format(java.util.Locale.US, "%.2f", fraction * 100).trimEnd('0').trimEnd('.')

@Composable
private fun CostField(label: String, value: String, busy: Boolean, invalid: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, enabled = !busy, label = { Text(label) }, singleLine = true,
        isError = invalid, supportingText = if (invalid) {{ Text("Enter a valid number.", color = MaterialTheme.colorScheme.error) }} else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium)
}