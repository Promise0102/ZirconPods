// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** One SKU lookup for the home page, settings and device picker. No synthetic product art. */
@Composable
internal fun DeviceArtwork(modelId: String, color: Int, modifier: Modifier = Modifier, left: Boolean? = null) {
    val context = LocalContext.current.applicationContext
    val path = if (left == null) ProductCatalog.asset(modelId, color)
        else ProductCatalog.ear(modelId, color, left)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val small = maxHeight <= 80.dp || maxWidth <= 80.dp
        // Scope the load to this particular image. A late decode cannot populate a new model.
        val photo = key(path, small) {
            var bitmap by remember { mutableStateOf(ProductImages.cached(path, small)) }
            var failed by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                if (path.isNotEmpty() && bitmap == null) {
                    bitmap = withContext(Dispatchers.IO) { ProductImages.load(context, path, small) }
                    failed = bitmap == null
                }
            }
            if (path.isEmpty() || failed) {
                val label = if (ModelCatalog.known(modelId)) ModelCatalog.label(modelId) + " · 暂无官方产品图" else "RosePods"
                Text(if (small) "RP" else label,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = label },
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = if (small) 14.sp else if (label == "RosePods") 27.sp else 14.sp,
                    fontWeight = FontWeight.Medium)
            }
            bitmap
        }
        if (photo == null) return@BoxWithConstraints
        val description = ProductImages.description(modelId, color) + when (left) {
            true -> " · 左耳"
            false -> " · 右耳"
            else -> ""
        }
        val surface = MiuixTheme.colorScheme.surface
        val mat = when {
            !photo.hasAlpha() -> Color.White
            surface.luminance() < .42f -> Color(0xff646360)
            small -> Color.Transparent
            else -> surface
        }
        if (small) {
            Image(remember(photo) { photo.asImageBitmap() }, description,
                Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
                    .background(mat),
                contentScale = ContentScale.Fit)
        } else {
            // Preserve real transparency. Opaque studio originals keep their white mat.
            val shown = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                shown.animateTo(1f, tween(180, easing = LinearOutSlowInEasing))
            }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }
                .clip(RoundedCornerShape(22.dp))
                .background(mat)
                .clearAndSetSemantics { contentDescription = description }) {
                Crossfade(photo, Modifier.fillMaxSize(), tween(170), label = "Product photo") { frame ->
                    Image(remember(frame) { frame.asImageBitmap() }, null, Modifier.fillMaxSize().padding(12.dp),
                        contentScale = ContentScale.Fit)
                }
            }
        }
    }
}
