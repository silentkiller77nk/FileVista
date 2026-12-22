package com.filevista.app.ui.preview.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.filevista.app.R

@Composable
fun ZoomableBitmap(
    bitmap: Bitmap,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    resetKey: Any = bitmap,
    contentDescription: String? = null,
    paperSurface: Boolean = false
) {
    if (bitmap.isRecycled) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.preview_image_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    var panOffset by remember(resetKey) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    val currentZoom by rememberUpdatedState(zoom)
    val currentOnZoomChange by rememberUpdatedState(onZoomChange)

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextZoom = (currentZoom * zoomChange).coerceIn(1f, 4f)
        currentOnZoomChange(nextZoom)
        panOffset = if (nextZoom <= 1f) {
            Offset.Zero
        } else {
            val maxX = ((containerSize.width * (nextZoom - 1f)) / 2f).coerceAtLeast(0f)
            val maxY = ((containerSize.height * (nextZoom - 1f)) / 2f).coerceAtLeast(0f)
            Offset(
                x = (panOffset.x + panChange.x).coerceIn(-maxX, maxX),
                y = (panOffset.y + panChange.y).coerceIn(-maxY, maxY)
            )
        }
    }

    LaunchedEffect(zoom, resetKey, containerSize) {
        if (zoom <= 1f) {
            panOffset = Offset.Zero
        } else {
            val maxX = ((containerSize.width * (zoom - 1f)) / 2f).coerceAtLeast(0f)
            val maxY = ((containerSize.height * (zoom - 1f)) / 2f).coerceAtLeast(0f)
            panOffset = Offset(
                x = panOffset.x.coerceIn(-maxX, maxX),
                y = panOffset.y.coerceIn(-maxY, maxY)
            )
        }
    }

    val containerShape = RoundedCornerShape(16.dp)
    val containerColor = if (paperSurface) {
        Color.White
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(12.dp)
            .shadow(
                elevation = if (paperSurface) 4.dp else 2.dp,
                shape = containerShape
            )
            .background(containerColor, containerShape)
            .border(1.dp, borderColor, containerShape)
            .clip(containerShape)
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .transformable(transformState)
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = contentDescription ?: stringResource(R.string.cd_preview_image),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = panOffset.x
                    translationY = panOffset.y
                }
        )
    }
}
