package io.github.bradleonard.quickresize

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val vm: ResizeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleShare(intent)
        setContent { QuickResizeTheme { ResizeScreen(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** Picks up photos shared from Gallery, My Files, Google Photos, etc. */
    private fun handleShare(intent: Intent?) {
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_SEND ->
                listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) vm.loadImages(uris)
    }
}

@Composable
fun QuickResizeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResizeScreen(vm: ResizeViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isNotEmpty()) vm.loadImages(uris)
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Quick Resize") },
                actions = {
                    if (vm.images.isNotEmpty() && !vm.busy) TextButton(onClick = pick) { Text("Choose photos") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when {
                vm.images.isEmpty() -> EmptyState(pick)
                vm.results.isNotEmpty() || vm.errors.isNotEmpty() -> {
                    ResultsCard(vm)
                }
                else -> {
                    SelectedImages(vm.images)
                    SizeChooser(vm)
                    OptionsCard(vm)
                    if (vm.busy) {
                        Text("Resizing ${vm.done} of ${vm.images.size}…")
                        LinearProgressIndicator(
                            progress = { vm.done / vm.images.size.toFloat() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Button(
                            onClick = vm::resize,
                            enabled = vm.currentSpec() != null,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) {
                            Text(if (vm.images.size == 1) "Resize photo" else "Resize ${vm.images.size} photos")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onPick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Make photos small enough to email", style = MaterialTheme.typography.titleLarge)
        Text(
            "Pick photos here, or select them in Gallery, tap Share, and choose Quick Resize.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onPick, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Choose photos") }
    }
}

@Composable
private fun SelectedImages(images: List<Uri>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (images.size == 1) "1 photo selected" else "${images.size} photos selected",
            style = MaterialTheme.typography.titleMedium,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(images) { Thumb(it) }
        }
    }
}

@Composable
private fun SizeChooser(vm: ResizeViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp).selectableGroup()) {
            Text(
                "Size",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Presets.all.forEach { p ->
                OptionRow(p.tag, "${p.width} × ${p.height} · ${p.hint}", vm.selectedOption == p.tag) {
                    vm.selectedOption = p.tag
                }
            }
            OptionRow("Custom", "Fit inside your own width × height", vm.selectedOption == "Custom") {
                vm.selectedOption = "Custom"
            }
            if (vm.selectedOption == "Custom") {
                Row(
                    Modifier.padding(start = 56.dp, end = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NumberField(vm.customWidth, { vm.customWidth = it }, "Width", Modifier.weight(1f))
                    Text("×")
                    NumberField(vm.customHeight, { vm.customHeight = it }, "Height", Modifier.weight(1f))
                }
            }
            OptionRow("Percent", "Scale by a percentage of the original", vm.selectedOption == "Percent") {
                vm.selectedOption = "Percent"
            }
            if (vm.selectedOption == "Percent") {
                NumberField(
                    vm.percent, { vm.percent = it }, "Percent",
                    Modifier.padding(start = 56.dp, end = 16.dp, bottom = 8.dp).width(140.dp),
                    suffix = "%",
                )
            }
        }
    }
}

@Composable
private fun OptionsCard(vm: ResizeViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(
                "Options",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("JPEG quality: ${vm.quality}", style = MaterialTheme.typography.bodyLarge)
                Slider(
                    value = vm.quality.toFloat(),
                    onValueChange = { vm.quality = (it / 5f).roundToInt() * 5 },
                    valueRange = 50f..95f,
                    steps = 8,
                )
            }
            SwitchRow("Only shrink", "Never make a photo bigger than it is", vm.shrinkOnly) { vm.shrinkOnly = it }
            SwitchRow("Convert to JPEG", "Smaller files; PNGs stay PNG when off", vm.convertToJpeg) {
                vm.convertToJpeg = it
            }
        }
    }
}

@Composable
private fun ResultsCard(vm: ResizeViewModel) {
    val context = LocalContext.current
    val results = vm.results
    val before = results.map { it.originalBytes }.filter { it >= 0 }.sum()
    val after = results.sumOf { it.bytes }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                if (results.size == 1) "1 photo ready" else "${results.size} photos ready",
                style = MaterialTheme.typography.titleLarge,
            )
            if (results.isNotEmpty()) {
                Text("Total: ${formatBytes(before)} → ${formatBytes(after)}", style = MaterialTheme.typography.titleMedium)
            }
            if (after > 20L * 1024 * 1024) {
                Text(
                    "Still over 20 MB. Most email services cap attachments at 20–25 MB, so try a smaller size.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
            results.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Thumb(r.source, 56.dp)
                    Column(Modifier.weight(1f)) {
                        Text(r.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${r.originalWidth}×${r.originalHeight} → ${r.width}×${r.height}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "${formatBytes(r.originalBytes)} → ${formatBytes(r.bytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            vm.errors.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }

    if (results.isNotEmpty()) {
        Button(
            onClick = { launchSend(context, results, emailOnly = true) },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Email") }
        OutlinedButton(
            onClick = { launchSend(context, results, emailOnly = false) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Share to another app…") }
        OutlinedButton(
            onClick = {
                vm.saveAllToGallery { n -> Toast.makeText(context, "Saved $n to Pictures/Resized", Toast.LENGTH_SHORT).show() }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save to Gallery") }
    }
    TextButton(onClick = vm::clearResults, modifier = Modifier.fillMaxWidth()) { Text("Try a different size") }
}

private fun launchSend(context: Context, results: List<ResizeResult>, emailOnly: Boolean) {
    val intent = ImageResizer.sendIntent(context, results, emailOnly)
    try {
        context.startActivity(Intent.createChooser(intent, if (emailOnly) "Email with" else "Share with"))
    } catch (e: ActivityNotFoundException) {
        if (emailOnly) launchSend(context, results, emailOnly = false)
        else Toast.makeText(context, "No app can receive photos", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun Thumb(uri: Uri, size: Dp = 72.dp) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(uri, Size(256, 256), null).asImageBitmap() }.getOrNull()
        }
    }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        bitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

@Composable
private fun OptionRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, onValueChange = onChange, role = Role.Switch)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    suffix: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter(Char::isDigit).take(5)) },
        label = { Text(label) },
        singleLine = true,
        suffix = suffix?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
