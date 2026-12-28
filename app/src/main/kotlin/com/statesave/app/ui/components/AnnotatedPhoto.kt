package com.statesave.app.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.statesave.app.data.VisualHighlight
import com.statesave.app.ui.theme.StateSaveColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Displays a local photo with optional normalized Gemini box_2d visual highlights
 * ([ymin, xmin, ymax, xmax] in 0..1000) aligned accurately via ContentScale.Fit math.
 */
@Composable
fun AnnotatedPhoto(
    photoPath: String,
    highlights: List<VisualHighlight>,
    height: Dp = 210.dp,
    modifier: Modifier = Modifier,
) {
    var showBoxes by remember { mutableStateOf(true) }
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = photoPath) {
        value = withContext(Dispatchers.IO) {
            val f = File(photoPath)
            if (f.exists()) BitmapFactory.decodeFile(photoPath) else null
        }
    }
    val bmp = bitmap ?: return

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0F172A)),
        ) {
            Image(
                bitmap = remember(bmp) { bmp.asImageBitmap() },
                contentDescription = "Task photo with visual highlights",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            if (showBoxes && highlights.isNotEmpty()) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val bmpW = bmp.width.toFloat().coerceAtLeast(1f)
                    val bmpH = bmp.height.toFloat().coerceAtLeast(1f)
                    val scale = minOf(size.width / bmpW, size.height / bmpH)
                    val drawW = bmpW * scale
                    val drawH = bmpH * scale
                    val offsetX = (size.width - drawW) / 2f
                    val offsetY = (size.height - drawH) / 2f

                    highlights.forEach { h ->
                        if (h.box_2d.size != 4) return@forEach
                        val top = offsetY + (h.box_2d[0].coerceIn(0, 1000) / 1000f) * drawH
                        val left = offsetX + (h.box_2d[1].coerceIn(0, 1000) / 1000f) * drawW
                        val bottom = offsetY + (h.box_2d[2].coerceIn(0, 1000) / 1000f) * drawH
                        val right = offsetX + (h.box_2d[3].coerceIn(0, 1000) / 1000f) * drawW
                        val strokeColor = highlightColor(h.kind)
                        drawRoundRect(
                            color = strokeColor,
                            topLeft = Offset(left, top),
                            size = Size((right - left).coerceAtLeast(4f), (bottom - top).coerceAtLeast(4f)),
                            cornerRadius = CornerRadius(8f, 8f),
                            style = Stroke(width = 5f),
                        )
                    }
                }
            }
            if (highlights.isNotEmpty()) {
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                ) {
                    Text(
                        text = if (showBoxes) "${highlights.size} box(es)" else "Boxes hidden",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }

        if (highlights.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = highlights.joinToString(" · ") { it.label },
                    style = MaterialTheme.typography.labelSmall,
                    color = StateSaveColors.TextSecondary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                FilterChip(
                    selected = showBoxes,
                    onClick = { showBoxes = !showBoxes },
                    label = { Text(if (showBoxes) "Boxes ON" else "Boxes OFF") },
                )
            }
        }
    }
}

private fun highlightColor(kind: String): Color = when (kind.lowercase()) {
    "contradiction" -> Color(0xFFEF4444)
    "remaining" -> Color(0xFFF59E0B)
    else -> Color(0xFF14B8A6)
}
