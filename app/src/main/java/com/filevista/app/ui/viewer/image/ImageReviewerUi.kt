package com.filevista.app.ui.viewer.image

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.widget.ImageView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.engine.image.ImageTechMetadata
import com.filevista.app.engine.image.TileRegionMath
import com.filevista.app.engine.image.TiledImageSession
import com.filevista.app.engine.image.VectorSvgSandbox
import com.filevista.app.engine.image.formatMegapixelsLabel
import com.filevista.app.engine.markup.OfflineStreamWebViewClient
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.viewer.FloatingPillBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.min

enum class ImageBackdrop {
    DARK,
    WHITE,
    CHECKERBOARD;

    fun next(): ImageBackdrop = when (this) {
        DARK -> WHITE
        WHITE -> CHECKERBOARD
        CHECKERBOARD -> DARK
    }
}

/**
 * Studio 4 (Pro Image Reviewer) supporting JPG, JPEG, PNG, WEBP, GIF, BMP, and large SVGs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageReviewerUi(
    fileName: String,
    formattedSize: String,
    bitmapContent: PreviewContent.Image? = null,
    svgContent: PreviewContent.Svg? = null,
    chromeVisible: Boolean = true,
    onToggleChrome: () -> Unit = {},
    showInfoSheet: Boolean = false,
    onDismissInfoSheet: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val metadata = svgContent?.metadata ?: bitmapContent?.metadata
    val sanitizedSvgHtml = svgContent?.sanitizedHtml ?: bitmapContent?.sanitizedSvgHtml
    val isVectorSvg = sanitizedSvgHtml != null
    val isAnimated = bitmapContent?.animated == true
    val sourceUri = svgContent?.sourceUri ?: bitmapContent?.sourceUri

    var backdrop by rememberSaveable { mutableStateOf(ImageBackdrop.DARK) }
    var zoom by rememberSaveable(sourceUri ?: fileName) { mutableFloatStateOf(1f) }
    var panOffset by remember(sourceUri ?: fileName) { mutableStateOf(Offset.Zero) }
    var rotationDegrees by rememberSaveable(sourceUri ?: fileName) { mutableIntStateOf(0) }
    var isPlaying by rememberSaveable(sourceUri ?: fileName) { mutableStateOf(true) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    val infoSummary = remember(metadata, formattedSize) {
        buildInfoStrip(metadata, formattedSize)
    }

    val bottomChrome: @Composable () -> Unit = {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (infoSummary.isNotBlank()) {
                Text(
                    text = infoSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (backdrop == ImageBackdrop.DARK) Color(0xFFE2E8F0) else Color(0xFF0F172A),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (backdrop == ImageBackdrop.DARK) {
                                Color(0xB30F172A)
                            } else {
                                Color(0xCCF8FAFC)
                            }
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            FloatingPillBar {
                if (!isVectorSvg) {
                    TextButton(
                        onClick = {
                            zoom = 1f
                            panOffset = Offset.Zero
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.FitScreen,
                            contentDescription = "Fit image to screen",
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    TextButton(
                        onClick = {
                            val targetZoom = computeActualPixelsZoom(
                                metadata = metadata,
                                containerSize = containerSize
                            )
                            zoom = targetZoom
                            panOffset = Offset.Zero
                        }
                    ) {
                        Text(
                            text = "1:1",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }

                    Text(
                        text = "${(zoom * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .testTag(TestTags.PREVIEW_ZOOM_LABEL)
                    )
                } else {
                    Text(
                        text = "SVG",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .testTag(TestTags.PREVIEW_ZOOM_LABEL)
                    )
                }

                IconButton(
                    onClick = { backdrop = backdrop.next() },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = when (backdrop) {
                            ImageBackdrop.DARK -> Icons.Default.Contrast
                            ImageBackdrop.WHITE -> Icons.Default.LightMode
                            ImageBackdrop.CHECKERBOARD -> Icons.Default.GridOn
                        },
                        contentDescription = "Cycle backdrop (${backdrop.name})"
                    )
                }

                IconButton(
                    onClick = {
                        rotationDegrees = (rotationDegrees + 90) % 360
                        panOffset = Offset.Zero
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.RotateRight,
                        contentDescription = "Rotate 90 degrees"
                    )
                }

                if (isAnimated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    IconButton(
                        onClick = { isPlaying = !isPlaying },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause animation" else "Play animation"
                        )
                    }
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PREVIEW_IMAGE)
            .onSizeChanged { containerSize = it }
    ) {
        StudioBackdropCanvas(backdrop = backdrop, modifier = Modifier.fillMaxSize())

        if (sanitizedSvgHtml != null) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Keep rotatable SVG viewport strictly above and clipped away from the bottom bar.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                ) {
                    SandboxedSvgView(
                        sanitizedHtml = sanitizedSvgHtml,
                        rotationDegrees = rotationDegrees,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                AnimatedVisibility(
                    visible = chromeVisible,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 16.dp, start = 12.dp, end = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        bottomChrome()
                    }
                }
            }
        } else {
            when {
                bitmapContent != null && isAnimated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && sourceUri != null -> {
                    AnimatedImageCanvas(
                        sourceUri = sourceUri,
                        fallbackBitmap = bitmapContent.bitmap,
                        zoom = zoom,
                        panOffset = panOffset,
                        rotationDegrees = rotationDegrees,
                        isPlaying = isPlaying,
                        containerSize = containerSize,
                        onZoomPanChange = { z, p ->
                            zoom = z
                            panOffset = p
                        },
                        onToggleChrome = onToggleChrome,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                bitmapContent != null -> {
                    LosslessRasterCanvas(
                        content = bitmapContent,
                        fileName = fileName,
                        zoom = zoom,
                        panOffset = panOffset,
                        rotationDegrees = rotationDegrees,
                        containerSize = containerSize,
                        onZoomPanChange = { z, p ->
                            zoom = z
                            panOffset = p
                        },
                        onToggleChrome = onToggleChrome,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            AnimatedVisibility(
                visible = chromeVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp, start = 12.dp, end = 12.dp)
            ) {
                bottomChrome()
            }
        }
    }

    if (showInfoSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissInfoSheet,
            sheetState = sheetState,
            modifier = Modifier.testTag(TestTags.PREVIEW_INFO_DIALOG)
        ) {
            ImageInfoSheetContent(
                fileName = fileName,
                formattedSize = formattedSize,
                metadata = metadata,
                onClose = onDismissInfoSheet
            )
        }
    }
}

@Composable
private fun StudioBackdropCanvas(
    backdrop: ImageBackdrop,
    modifier: Modifier = Modifier
) {
    when (backdrop) {
        ImageBackdrop.DARK -> Box(modifier = modifier.background(Color(0xFF0A0C10)))
        ImageBackdrop.WHITE -> Box(modifier = modifier.background(Color(0xFFFFFFFF)))
        ImageBackdrop.CHECKERBOARD -> Canvas(modifier = modifier) {
            val tileSize = 12.dp.toPx()
            val light = Color(0xFFFFFFFF)
            val dark = Color(0xFFCBD5E1)
            val cols = (size.width / tileSize).toInt() + 1
            val rows = (size.height / tileSize).toInt() + 1
            drawRect(color = light)
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    if ((r + c) % 2 == 1) {
                        drawRect(
                            color = dark,
                            topLeft = Offset(c * tileSize, r * tileSize),
                            size = Size(tileSize, tileSize)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LosslessRasterCanvas(
    content: PreviewContent.Image,
    fileName: String,
    zoom: Float,
    panOffset: Offset,
    rotationDegrees: Int,
    containerSize: IntSize,
    onZoomPanChange: (Float, Offset) -> Unit,
    onToggleChrome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val baseBitmap = content.bitmap
    val metadata = content.metadata
    val memoryClassMb = remember(context) {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.memoryClass ?: 192
    }

    val tiledSession = remember(content.sourceUri, metadata, content.isFlipped, memoryClassMb) {
        val uriStr = content.sourceUri
        if (uriStr != null && metadata?.supportsLosslessRegionDecode == true && metadata.originalWidth > 0 && metadata.originalHeight > 0) {
            TiledImageSession(
                contentResolver = context.applicationContext.contentResolver,
                uri = Uri.parse(uriStr),
                rawWidth = metadata.originalWidth,
                rawHeight = metadata.originalHeight,
                orientationDegrees = metadata.orientationDegrees,
                isFlipped = content.isFlipped,
                memoryClassMb = memoryClassMb
            )
        } else {
            null
        }
    }

    DisposableEffect(tiledSession) {
        onDispose { tiledSession?.close() }
    }

    var highResTile by remember(tiledSession) { mutableStateOf<RenderedRegionTile?>(null) }

    LaunchedEffect(zoom, panOffset, containerSize, rotationDegrees, tiledSession) {
        val session = tiledSession
        if (session == null || !session.isSupported || session.orientationDegrees != 0 || session.isFlipped || zoom <= 1.15f || rotationDegrees != 0 || containerSize.width <= 0 || containerSize.height <= 0) {
            highResTile = null
            return@LaunchedEffect
        }
        highResTile = null
        delay(60L)
        val (orientedW, orientedH) = TileRegionMath.orientedDimensions(
            session.rawWidth,
            session.rawHeight,
            session.orientationDegrees
        )
        if (orientedW <= 0 || orientedH <= 0) return@LaunchedEffect

        val fitScale = min(
            containerSize.width.toFloat() / orientedW,
            containerSize.height.toFloat() / orientedH
        )
        val displayedW = orientedW * fitScale * zoom
        val displayedH = orientedH * fitScale * zoom
        if (displayedW <= 0f || displayedH <= 0f) return@LaunchedEffect

        val imageLeftOnScreen = (containerSize.width - displayedW) / 2f + panOffset.x
        val imageTopOnScreen = (containerSize.height - displayedH) / 2f + panOffset.y

        val normLeft = ((0f - imageLeftOnScreen) / displayedW).coerceIn(0f, 1f)
        val normTop = ((0f - imageTopOnScreen) / displayedH).coerceIn(0f, 1f)
        val normRight = ((containerSize.width - imageLeftOnScreen) / displayedW).coerceIn(normLeft, 1f)
        val normBottom = ((containerSize.height - imageTopOnScreen) / displayedH).coerceIn(normTop, 1f)

        val dstLeft = (imageLeftOnScreen + normLeft * displayedW).toInt()
        val dstTop = (imageTopOnScreen + normTop * displayedH).toInt()
        val dstRight = (imageLeftOnScreen + normRight * displayedW).toInt()
        val dstBottom = (imageTopOnScreen + normBottom * displayedH).toInt()
        if (dstRight <= dstLeft || dstBottom <= dstTop) return@LaunchedEffect

        val rawRect = TileRegionMath.mapViewportToRawRect(
            rawWidth = session.rawWidth,
            rawHeight = session.rawHeight,
            orientationDegrees = session.orientationDegrees,
            isFlipped = session.isFlipped,
            viewportLeftNorm = normLeft,
            viewportTopNorm = normTop,
            viewportRightNorm = normRight,
            viewportBottomNorm = normBottom
        )
        val sample = TileRegionMath.optimalSampleSize(
            sourcePixels = maxOf(rawRect.width, rawRect.height),
            targetScreenPixels = maxOf(dstRight - dstLeft, dstBottom - dstTop)
        )
        val decoded = withContext(Dispatchers.IO) {
            session.decodeRegion(rawRect, sample)
        }
        highResTile = decoded?.let {
            RenderedRegionTile(
                bitmap = it,
                dstRect = IntRect(dstLeft, dstTop, dstRight, dstBottom),
                orientationDegrees = session.orientationDegrees,
                isFlipped = session.isFlipped
            )
        }
    }

    val currentZoom by rememberUpdatedState(zoom)
    val currentPan by rememberUpdatedState(panOffset)
    val currentOnChange by rememberUpdatedState(onZoomPanChange)

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextZoom = (currentZoom * zoomChange).coerceIn(1f, 8f)
        val nextPan = clampPan(currentPan + panChange, nextZoom, containerSize)
        currentOnChange(nextZoom, nextPan)
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onToggleChrome() },
                    onDoubleTap = {
                        if (currentZoom > 1.1f) {
                            currentOnChange(1f, Offset.Zero)
                        } else {
                            currentOnChange(2f, Offset.Zero)
                        }
                    }
                )
            }
            .transformable(transformState),
        contentAlignment = Alignment.Center
    ) {
        if (!baseBitmap.isRecycled) {
            val baseImage = remember(baseBitmap) { baseBitmap.asImageBitmap() }
            Image(
                bitmap = baseImage,
                contentDescription = fileName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = panOffset.x
                        translationY = panOffset.y
                        rotationZ = rotationDegrees.toFloat()
                    }
            )
        }
        val tile = highResTile
        if (tile != null && !tile.bitmap.isRecycled && zoom > 1.15f && rotationDegrees == 0) {
            val tileImage = remember(tile.bitmap) { tile.bitmap.asImageBitmap() }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dstW = (tile.dstRect.right - tile.dstRect.left).coerceAtLeast(1)
                val dstH = (tile.dstRect.bottom - tile.dstRect.top).coerceAtLeast(1)
                drawImage(
                    image = tileImage,
                    dstOffset = IntOffset(tile.dstRect.left, tile.dstRect.top),
                    dstSize = IntSize(dstW, dstH)
                )
            }
        }
    }
}

@Composable
private fun AnimatedImageCanvas(
    sourceUri: String,
    fallbackBitmap: Bitmap,
    zoom: Float,
    panOffset: Offset,
    rotationDegrees: Int,
    isPlaying: Boolean,
    containerSize: IntSize,
    onZoomPanChange: (Float, Offset) -> Unit,
    onToggleChrome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var animatedDrawable by remember(sourceUri) { mutableStateOf<Any?>(null) }

    LaunchedEffect(sourceUri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = withContext(Dispatchers.IO) {
                try {
                    val src = ImageDecoder.createSource(context.contentResolver, Uri.parse(sourceUri))
                    ImageDecoder.decodeDrawable(src)
                } catch (_: Exception) {
                    null
                }
            }
            animatedDrawable = decoded
        }
    }

    DisposableEffect(animatedDrawable) {
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                (animatedDrawable as? AnimatedImageDrawable)?.stop()
            }
        }
    }

    val currentZoom by rememberUpdatedState(zoom)
    val currentPan by rememberUpdatedState(panOffset)
    val currentOnChange by rememberUpdatedState(onZoomPanChange)

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextZoom = (currentZoom * zoomChange).coerceIn(1f, 8f)
        val nextPan = clampPan(currentPan + panChange, nextZoom, containerSize)
        currentOnChange(nextZoom, nextPan)
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onToggleChrome() },
                    onDoubleTap = {
                        if (currentZoom > 1.1f) {
                            currentOnChange(1f, Offset.Zero)
                        } else {
                            currentOnChange(2f, Offset.Zero)
                        }
                    }
                )
            }
            .transformable(transformState),
        contentAlignment = Alignment.Center
    ) {
        val drawable = animatedDrawable
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && drawable is AnimatedImageDrawable) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = panOffset.x
                        translationY = panOffset.y
                        rotationZ = rotationDegrees.toFloat()
                    },
                factory = { ctx ->
                    ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setImageDrawable(drawable)
                        if (isPlaying) drawable.start() else drawable.stop()
                    }
                },
                update = { view ->
                    if (view.drawable !== drawable) {
                        view.setImageDrawable(drawable)
                    }
                    if (isPlaying) {
                        if (!drawable.isRunning) drawable.start()
                    } else {
                        if (drawable.isRunning) drawable.stop()
                    }
                }
            )
        } else if (!fallbackBitmap.isRecycled) {
            Image(
                bitmap = remember(fallbackBitmap) { fallbackBitmap.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = panOffset.x
                        translationY = panOffset.y
                        rotationZ = rotationDegrees.toFloat()
                    }
            )
        }
    }
}

@Composable
private fun SandboxedSvgView(
    sanitizedHtml: String,
    rotationDegrees: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val session = remember(context) {
        VectorSvgSandbox.createStreamingWebView(context)
    }

    if (session == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "WebView is temporarily unavailable on this device",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        return
    }

    val (webView, streamClient) = session
    var isRendering by remember(webView) { mutableStateOf(true) }
    var renderVersion by remember(webView) { mutableLongStateOf(0L) }

    LaunchedEffect(webView, streamClient, sanitizedHtml) {
        isRendering = true
        val bytes = withContext(Dispatchers.Default) {
            sanitizedHtml.toByteArray(Charsets.UTF_8)
        }
        val nextVersion = renderVersion + 1L
        renderVersion = nextVersion
        streamClient.setOnRenderFinished { isRendering = false }
        streamClient.setHtmlBytes(bytes)
        webView.loadUrl(OfflineStreamWebViewClient.renderUrlWithVersion(nextVersion))
    }

    DisposableEffect(webView, streamClient) {
        onDispose {
            streamClient.clear()
            webView.destroy()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (rotationDegrees != 0) {
                        Modifier.graphicsLayer { rotationZ = rotationDegrees.toFloat() }
                    } else {
                        Modifier
                    }
                ),
            factory = { webView }
        )
        AnimatedVisibility(
            visible = isRendering,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = FileVistaTheme.colors.primaryAccent
                    )
                    Text(
                        text = "Rendering vector…",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageInfoSheetContent(
    fileName: String,
    formattedSize: String,
    metadata: ImageTechMetadata?,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    ) {
        Text(
            text = fileName,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = FileVistaTheme.colors.borderHairline)
        Spacer(modifier = Modifier.height(12.dp))

        if (metadata != null) {
            if (metadata.originalWidth > 0 && metadata.originalHeight > 0) {
                InfoRow("Dimensions", "${metadata.originalWidth} × ${metadata.originalHeight} px")
                val mpLabel = formatMegapixelsLabel(metadata.megapixels)
                if (mpLabel.isNotBlank()) InfoRow("Resolution", mpLabel)
            }
            InfoRow("Format", metadata.formatLabel)
            metadata.colorSpaceLabel?.let { InfoRow("Color Space", it) }
            InfoRow("File Size", formattedSize)
            if (metadata.orientationDegrees != 0) {
                InfoRow("Orientation", "${metadata.orientationDegrees}°")
            }
            if (metadata.isAnimated) {
                InfoRow("Playback", "Animated (native loop)")
            }
            if (metadata.supportsLosslessRegionDecode) {
                InfoRow("Zoom Engine", "Lossless tiled region decode")
            }
            metadata.cameraMakeModel?.let { InfoRow("Camera", it) }
            metadata.dateTaken?.let { InfoRow("Date Taken", it) }
            metadata.aperture?.let { InfoRow("Aperture", it) }
            metadata.exposureTime?.let { InfoRow("Shutter", it) }
            metadata.iso?.let { InfoRow("ISO", it) }
        } else {
            InfoRow("File Size", formattedSize)
        }

        Spacer(modifier = Modifier.height(16.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onClose,
                    modifier = Modifier.testTag(TestTags.DIALOG_CONFIRM_BUTTON)
                ) {
                    Text("Close")
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun buildInfoStrip(metadata: ImageTechMetadata?, formattedSize: String): String {
    if (metadata == null) return formattedSize
    val parts = mutableListOf<String>()
    if (metadata.originalWidth > 0 && metadata.originalHeight > 0) {
        parts.add("${metadata.originalWidth} × ${metadata.originalHeight}")
        val mp = formatMegapixelsLabel(metadata.megapixels)
        if (mp.isNotBlank()) parts.add(mp)
    }
    metadata.colorSpaceLabel?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    if (formattedSize.isNotBlank()) parts.add(formattedSize)
    return parts.joinToString(" · ")
}

private fun computeActualPixelsZoom(
    metadata: ImageTechMetadata?,
    containerSize: IntSize
): Float {
    if (metadata == null || metadata.originalWidth <= 0 || metadata.originalHeight <= 0 ||
        containerSize.width <= 0 || containerSize.height <= 0
    ) {
        return 2f
    }
    val (orientedW, orientedH) = TileRegionMath.orientedDimensions(
        metadata.originalWidth,
        metadata.originalHeight,
        metadata.orientationDegrees
    )
    val fitScale = min(
        containerSize.width.toFloat() / orientedW,
        containerSize.height.toFloat() / orientedH
    )
    return if (fitScale > 0f) (1f / fitScale).coerceIn(1f, 8f) else 2f
}

private data class RenderedRegionTile(
    val bitmap: Bitmap,
    val dstRect: IntRect,
    val orientationDegrees: Int,
    val isFlipped: Boolean
)

private fun clampPan(offset: Offset, zoom: Float, containerSize: IntSize): Offset {
    if (zoom <= 1f) return Offset.Zero
    val maxX = ((containerSize.width * (zoom - 1f)) / 2f).coerceAtLeast(0f)
    val maxY = ((containerSize.height * (zoom - 1f)) / 2f).coerceAtLeast(0f)
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY)
    )
}
