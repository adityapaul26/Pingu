package com.pingu.image.ui.viewer.components

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixOff
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pingu.image.data.repository.EraserMode
import com.pingu.image.data.repository.EraserStroke
import com.pingu.image.data.repository.ImageProcessingRepository
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val MAX_PREVIEW_DIM = 1280
private val REMOVE_HIGHLIGHT_ARGB = Color(0x99FF5252).toArgb()

@Composable
fun ObjectEraserOverlay(
    bitmap: Bitmap,
    repository: ImageProcessingRepository,
    onEraserApplied: (Bitmap) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    var selectedMode by remember { mutableStateOf(EraserMode.REMOVE) }
    var brushSizeRatio by remember { mutableFloatStateOf(0.065f) }
    var isProcessingPreview by remember { mutableStateOf(false) }
    var isApplying by remember { mutableStateOf(false) }

    val previewBase = remember(bitmap) {
        val maxDim = maxOf(bitmap.width, bitmap.height)
        if (maxDim > MAX_PREVIEW_DIM) {
            val scale = MAX_PREVIEW_DIM.toFloat() / maxDim.toFloat()
            val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        } else {
            bitmap
        }
    }

    var previewBitmap by remember(previewBase) { mutableStateOf(previewBase) }
    val strokes = remember(bitmap) { mutableStateListOf<EraserStroke>() }
    val activePoints = remember { mutableStateListOf<Offset>() }
    val bitmapPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }

    val currentModeState by rememberUpdatedState(selectedMode)
    val currentBrushState by rememberUpdatedState(brushSizeRatio)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val strokeSnapshot = strokes.toList()
    LaunchedEffect(previewBase, strokeSnapshot) {
        if (strokeSnapshot.isEmpty()) {
            previewBitmap = previewBase
            isProcessingPreview = false
        } else {
            isProcessingPreview = true
            val updated = repository.applyEraser(previewBase, strokeSnapshot)
            previewBitmap = updated
            isProcessingPreview = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(bitmap) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val w = canvasSize.width.toFloat()
                            val h = canvasSize.height.toFloat()
                            if (w <= 0f || h <= 0f) return@awaitEachGesture

                            val imgW = previewBase.width.toFloat()
                            val imgH = previewBase.height.toFloat()
                            val bounds = calculateImageFitBounds(w, h, imgW, imgH)
                            if (!bounds.contains(down.position)) return@awaitEachGesture

                            down.consume()
                            activePoints.clear()
                            var lastScreenPos = down.position
                            activePoints.add(bounds.toNormalizedImagePoint(down.position))

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed) break
                                change.consume()

                                val dist = hypot(
                                    change.position.x - lastScreenPos.x,
                                    change.position.y - lastScreenPos.y
                                )
                                if (dist >= 3f) {
                                    activePoints.add(bounds.toNormalizedImagePoint(change.position))
                                    lastScreenPos = change.position
                                }
                            }

                            if (activePoints.isNotEmpty()) {
                                strokes.add(
                                    EraserStroke(
                                        mode = currentModeState,
                                        points = activePoints.toList(),
                                        strokeWidthRatio = currentBrushState
                                    )
                                )
                            }
                            activePoints.clear()
                        }
                    }
            ) {
                val activeBmp = previewBitmap
                val imgW = activeBmp.width.toFloat()
                val imgH = activeBmp.height.toFloat()
                val bounds = calculateImageFitBounds(size.width, size.height, imgW, imgH)

                drawTransparencyCheckerboard(bounds)

                val liveStroke = if (activePoints.isNotEmpty()) {
                    listOf(
                        EraserStroke(
                            mode = selectedMode,
                            points = activePoints.toList(),
                            strokeWidthRatio = brushSizeRatio
                        )
                    )
                } else {
                    emptyList()
                }

                val nativeCanvas = drawContext.canvas.nativeCanvas
                val saveCount = nativeCanvas.saveLayer(
                    bounds.offsetX,
                    bounds.offsetY,
                    bounds.offsetX + bounds.drawWidth,
                    bounds.offsetY + bounds.drawHeight,
                    null
                )
                nativeCanvas.translate(bounds.offsetX, bounds.offsetY)
                nativeCanvas.scale(bounds.scale, bounds.scale)
                nativeCanvas.clipRect(0f, 0f, imgW, imgH)
                nativeCanvas.drawBitmap(activeBmp, 0f, 0f, bitmapPaint)

                if (liveStroke.isNotEmpty()) {
                    if (selectedMode == EraserMode.TRANSPARENT) {
                        ImageProcessingRepository.drawEraserStrokePaths(
                            canvas = nativeCanvas,
                            width = imgW,
                            height = imgH,
                            strokes = liveStroke,
                            useClearMode = true
                        )
                    } else {
                        ImageProcessingRepository.drawEraserStrokePaths(
                            canvas = nativeCanvas,
                            width = imgW,
                            height = imgH,
                            strokes = liveStroke,
                            useClearMode = false,
                            colorArgb = REMOVE_HIGHLIGHT_ARGB
                        )
                    }
                }
                nativeCanvas.restoreToCount(saveCount)
            }

            // Top Floating Bar
            ViewerOverlaySurface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp),
                alpha = 0.75f
            ) {
                Row(
                    modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (selectedMode == EraserMode.REMOVE) {
                            "Brush over object to remove"
                        } else {
                            "Brush to erase to transparent"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                    if (isProcessingPreview) {
                        Spacer(modifier = Modifier.width(8.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    ViewerIconButton(
                        icon = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = "Undo Eraser Stroke",
                        onClick = {
                            if (strokes.isNotEmpty()) {
                                strokes.removeAt(strokes.lastIndex)
                            }
                        },
                        enabled = strokes.isNotEmpty() && !isApplying
                    )
                    ViewerIconButton(
                        icon = Icons.Default.DeleteOutline,
                        contentDescription = "Clear Eraser Strokes",
                        onClick = { strokes.clear() },
                        enabled = strokes.isNotEmpty() && !isApplying
                    )
                }
            }
        }

        // Bottom Controls
        ViewerOverlaySurface(
            modifier = Modifier
                .navigationBarsPadding()
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            alpha = 0.84f
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ToolModeChip(
                        label = "Remove Object",
                        icon = Icons.Default.AutoFixOff,
                        selected = selectedMode == EraserMode.REMOVE,
                        onClick = { selectedMode = EraserMode.REMOVE },
                        modifier = Modifier.weight(1f)
                    )
                    ToolModeChip(
                        label = "Erase Transparent",
                        icon = Icons.Default.CleaningServices,
                        selected = selectedMode == EraserMode.TRANSPARENT,
                        onClick = { selectedMode = EraserMode.TRANSPARENT },
                        modifier = Modifier.weight(1f)
                    )
                }

                CompactSliderRow(
                    label = "Size",
                    valueText = "${(brushSizeRatio * 100f).roundToInt()}%",
                    value = brushSizeRatio,
                    valueRange = 0.015f..0.18f,
                    onValueChange = { brushSizeRatio = it }
                )

                OverlayActionBar(
                    confirmText = if (isApplying) "Applying..." else "Apply",
                    cancelEnabled = !isApplying,
                    confirmEnabled = strokes.isNotEmpty() && !isApplying,
                    onCancel = onCancel,
                    onConfirm = {
                        if (strokes.isEmpty() || isApplying) return@OverlayActionBar
                        isApplying = true
                        val finalStrokes = strokes.toList()
                        scope.launch {
                            val updated = repository.applyEraser(bitmap, finalStrokes)
                            isApplying = false
                            onEraserApplied(updated)
                        }
                    }
                )
            }
        }
    }
}
