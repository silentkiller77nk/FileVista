package com.filevista.app.ui.preview.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale

@Composable
fun ZoomableBitmap(
    bitmap: Bitmap,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var panOffset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        onZoomChange((zoom * zoomChange).coerceIn(1f, 4f))
        panOffset = if (zoom * zoomChange <= 1f) Offset.Zero else panOffset + panChange
    }
    LaunchedEffect(zoom) {
        if (zoom <= 1f) panOffset = Offset.Zero
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .transformable(transformState)
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "File preview",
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
