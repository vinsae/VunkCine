package com.lumora.pro.ui

import androidx.camera.core.MeteringPoint
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.roundToInt

/** Camera preview with pinch zoom, tap to focus, grid and horizon level. */
@Composable
fun Viewfinder(
    previewView: PreviewView,
    showGrid: Boolean,
    levelDegrees: Float?,
    onZoom: (Float) -> Unit,
    onFocus: (MeteringPoint) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focusMark by remember { mutableStateOf<Offset?>(null) }

    Box(modifier) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(previewView) {
                    detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) onZoom(zoom) }
                }
                .pointerInput(previewView) {
                    detectTapGestures { offset ->
                        focusMark = offset
                        onFocus(previewView.meteringPointFactory.createPoint(offset.x, offset.y))
                    }
                },
        ) {
            val line = 1.dp.toPx()
            if (showGrid) {
                val color = Color.White.copy(alpha = 0.25f)
                for (i in 1..2) {
                    val x = size.width * i / 3
                    val y = size.height * i / 3
                    drawLine(color, Offset(x, 0f), Offset(x, size.height), line)
                    drawLine(color, Offset(0f, y), Offset(size.width, y), line)
                }
            }
            levelDegrees?.let { degrees ->
                // Level when close to any quarter turn, so it works in portrait and landscape.
                val level = abs(degrees - (degrees / 90f).roundToInt() * 90f) < 1f
                val half = size.width * 0.12f
                rotate(degrees) {
                    drawLine(
                        if (level) Color(0xFF7BD88F) else Color.White.copy(alpha = 0.7f),
                        Offset(center.x - half, center.y),
                        Offset(center.x + half, center.y),
                        line * 2,
                    )
                }
            }
            focusMark?.let { drawCircle(Color.White, 32.dp.toPx(), it, style = Stroke(line)) }
        }
    }

    androidx.compose.runtime.LaunchedEffect(focusMark) {
        if (focusMark != null) {
            kotlinx.coroutines.delay(900)
            focusMark = null
        }
    }
}
