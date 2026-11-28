package com.appforge.app.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.appforge.app.ai.generation.ImageInputs
import com.appforge.app.ui.theme.AfTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A small thumbnail of a picked image (decoded off the main thread). */
@Composable
fun UriThumb(uri: Uri, size: Int = 56, onClick: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val bmp by produceState<android.graphics.Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { ImageInputs.decodeScaled(ctx, uri, size * 3) }.getOrNull() }
    }
    Box(
        Modifier.size(size.dp).clip(AfTheme.shapes.md)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

/**
 * "Add screenshot" (Android Photo Picker: no storage permission). Up to 3 images, tap a
 * thumbnail to remove it. The images go to the AI as a visual reference.
 */
@Composable
fun ReferenceImagesPicker(uris: List<Uri>, onChange: (List<Uri>) -> Unit, enabled: Boolean = true) {
    val c = AfTheme.colors
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(ImageInputs.MAX_IMAGES)
    ) { picked -> if (picked.isNotEmpty()) onChange((uris + picked).distinct().take(ImageInputs.MAX_IMAGES)) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AfButton(
                onClick = { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                variant = AfButtonVariant.Tonal,
                enabled = enabled && uris.size < ImageInputs.MAX_IMAGES,
                modifier = Modifier.testTag("add_reference_image")
            ) { Text(if (uris.isEmpty()) "Add screenshot reference" else "Add image (${uris.size}/${ImageInputs.MAX_IMAGES})") }
            uris.forEach { u -> UriThumb(u, 44) { onChange(uris - u) } }
        }
        if (uris.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("${uris.size} image(s) sent as a visual reference · tap one to remove it",
                style = AfTheme.typography.caption, color = c.textTertiary, modifier = Modifier.testTag("reference_count"))
        }
    }
}

/** Single image pick for a custom app icon. */
@Composable
fun rememberIconPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(onPicked) }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}
