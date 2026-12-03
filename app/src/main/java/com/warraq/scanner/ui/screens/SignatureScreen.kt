package com.warraq.scanner.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavHostController
import com.warraq.scanner.R
import com.warraq.scanner.core.Placement
import com.warraq.scanner.data.Stamp
import com.warraq.scanner.ui.AppViewModel
import com.warraq.scanner.ui.ConfirmDialog
import com.warraq.scanner.ui.Screen
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Placement.clamped() = copy(
    cx = cx.coerceIn(0f, 1f),
    cy = cy.coerceIn(0f, 1f),
    width = width.coerceIn(0.05f, 1f),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SignatureScreen(model: AppViewModel, nav: NavHostController, pageId: String) {
    val page = model.page(pageId)
    if (page == null) {
        LaunchedEffect(Unit) { nav.popBackStack() }
        return
    }
    var selectedId by rememberSaveable { mutableStateOf("") }
    var drawing by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<File?>(null) }
    val selected = page.stamps.firstOrNull { it.id == selectedId } ?: page.stamps.lastOrNull()
    fun add(file: File) = model.addStamp(pageId, file) { selectedId = it }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) model.importSignature(it) { file -> add(file) }
    }
    val base = page.copy(stamps = emptyList())
    val bitmap by produceState<Bitmap?>(null, base) { value = model.renderPage(base, 1400) }

    Screen(
        title = stringResource(R.string.sign),
        onBack = { nav.popBackStack() },
        actions = {
            Button(onClick = { nav.popBackStack() }, modifier = Modifier.padding(end = 8.dp)) {
                Text(stringResource(R.string.done))
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (selected != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.size), Modifier.width(64.dp))
                            Slider(
                                value = selected.placement.width,
                                onValueChange = { v -> model.placeStamp(pageId, selected.id) { it.copy(width = v) } },
                                valueRange = 0.05f..1f,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { model.removeStamp(pageId, selected.id) }) {
                                Icon(Icons.Default.Delete, stringResource(R.string.remove_signature))
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.angle), Modifier.width(64.dp))
                            val angle = selected.placement.angle.let { if (it > 180f) it - 360f else it }
                            Slider(
                                value = angle.coerceIn(-180f, 180f),
                                onValueChange = { v -> model.placeStamp(pageId, selected.id) { it.copy(angle = v) } },
                                valueRange = -180f..180f,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        item {
                            Button(onClick = { drawing = true }) {
                                Icon(Icons.Default.Draw, null)
                                Text(stringResource(R.string.draw), Modifier.padding(start = 8.dp))
                            }
                        }
                        item {
                            OutlinedButton(onClick = {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }) {
                                Icon(Icons.Default.Image, null)
                                Text(stringResource(R.string.from_image), Modifier.padding(start = 8.dp))
                            }
                        }
                        items(model.signatures, key = { it.path }) { file ->
                            val thumb = remember(file) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
                            if (thumb != null) {
                                Image(
                                    thumb, stringResource(R.string.saved_signature),
                                    Modifier.size(96.dp, 56.dp)
                                        .background(Color.White)
                                        .combinedClickable(onClick = { add(file) }, onLongClick = { deleting = file })
                                        .padding(4.dp),
                                    contentScale = ContentScale.Fit,
                                )
                            }
                        }
                    }
                    Text(stringResource(R.string.signature_help), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
    ) { padding ->
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding).padding(12.dp), contentAlignment = Alignment.Center) {
                val current = bitmap
                if (current == null) {
                    CircularProgressIndicator()
                    return@BoxWithConstraints
                }
                val k = minOf(constraints.maxWidth.toFloat() / current.width, constraints.maxHeight.toFloat() / current.height)
                val w = current.width * k
                val h = current.height * k
                val density = LocalDensity.current
                val images = remember(page.stamps.map { it.image }) {
                    page.stamps.associate { it.image to BitmapFactory.decodeFile(it.image) }
                }
                val latestStamps by rememberUpdatedState(page.stamps)
                val latestSelected by rememberUpdatedState(selected?.id)
                Box(
                    Modifier
                        .requiredSize(with(density) { w.toDp() }, with(density) { h.toDp() })
                        .pointerInput(pageId, w, h) {
                            detectTapGestures { tap ->
                                val hit = latestStamps.lastOrNull { s: Stamp ->
                                    val half = s.placement.width * w / 2
                                    abs(tap.x - s.placement.cx * w) <= half && abs(tap.y - s.placement.cy * h) <= half
                                }
                                if (hit != null) selectedId = hit.id
                            }
                        }
                        .pointerInput(pageId, w, h) {
                            detectTransformGestures { _, pan, zoom, turn ->
                                val id = latestSelected ?: return@detectTransformGestures
                                model.placeStamp(pageId, id) {
                                    it.copy(
                                        cx = it.cx + pan.x / w,
                                        cy = it.cy + pan.y / h,
                                        width = it.width * zoom,
                                        angle = (it.angle + turn) % 360f,
                                    ).clamped()
                                }
                            }
                        },
                ) {
                    Image(current.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    page.stamps.forEach { stamp ->
                        val image = images[stamp.image] ?: return@forEach
                        val sw = stamp.placement.width * w
                        val sh = sw * image.height / image.width
                        Image(
                            image.asImageBitmap(), null,
                            Modifier
                                .align(Alignment.TopStart)
                                .offset {
                                    IntOffset(
                                        (stamp.placement.cx * w - sw / 2).roundToInt(),
                                        (stamp.placement.cy * h - sh / 2).roundToInt(),
                                    )
                                }
                                .requiredSize(with(density) { sw.toDp() }, with(density) { sh.toDp() })
                                .graphicsLayer { rotationZ = stamp.placement.angle }
                                .border(
                                    1.dp,
                                    if (stamp.id == selected?.id) MaterialTheme.colorScheme.secondary else Color.Transparent,
                                ),
                            contentScale = ContentScale.FillBounds,
                        )
                    }
                }
            }
        }
    }

    if (drawing) {
        DrawSignatureDialog(onDismiss = { drawing = false }) { drawn ->
            drawing = false
            model.saveSignature(drawn) { add(it) }
        }
    }
    deleting?.let { file ->
        ConfirmDialog(
            stringResource(R.string.delete), stringResource(R.string.delete_signature_question), stringResource(R.string.delete),
            onDismiss = { deleting = null },
            onConfirm = { deleting = null; model.deleteSignature(file) },
        )
    }
}

@Composable
private fun DrawSignatureDialog(onDismiss: () -> Unit, onSave: (Bitmap) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var blue by remember { mutableStateOf(false) }
    var pad by remember { mutableStateOf(IntSize.Zero) }
    val ink = if (blue) Color(0xFF123A9C) else Color(0xFF111111)
    val strokeWidth = with(LocalDensity.current) { 3.5.dp.toPx() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(16.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.draw_here), style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!blue, { blue = false }, { Text(stringResource(R.string.ink_black)) })
                    FilterChip(blue, { blue = true }, { Text(stringResource(R.string.ink_blue)) })
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    androidx.compose.foundation.Canvas(
                        Modifier.fillMaxWidth().aspectRatio(2f, matchHeightConstraintsFirst = false)
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outline)
                            .onSizeChanged { pad = it }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown()
                                    down.consume()
                                    current = listOf(down.position)
                                    do {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (change.positionChanged()) current = current + change.position
                                        change.consume()
                                    } while (change.pressed)
                                    strokes.add(current)
                                    current = emptyList()
                                }
                            },
                    ) {
                        (strokes + listOf(current)).forEach { points ->
                            if (points.size == 1) {
                                drawCircle(ink, strokeWidth / 2, points[0])
                            } else if (points.size > 1) {
                                val path = Path().apply {
                                    moveTo(points[0].x, points[0].y)
                                    points.drop(1).forEach { lineTo(it.x, it.y) }
                                }
                                drawPath(path, ink, style = Stroke(strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = { strokes.clear() }) { Text(stringResource(R.string.clear)) }
                    Button(
                        enabled = strokes.isNotEmpty() && pad.width > 0 && pad.height > 0,
                        onClick = { onSave(renderStrokes(strokes, pad, ink.toArgb(), strokeWidth)) },
                    ) { Text(stringResource(R.string.use)) }
                }
            }
        }
    }
}

private fun renderStrokes(strokes: List<List<Offset>>, size: IntSize, color: Int, width: Float): Bitmap {
    val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        strokeWidth = width
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    for (points in strokes) {
        if (points.size == 1) {
            canvas.drawPoint(points[0].x, points[0].y, paint)
        } else {
            val path = android.graphics.Path()
            path.moveTo(points[0].x, points[0].y)
            points.drop(1).forEach { path.lineTo(it.x, it.y) }
            canvas.drawPath(path, paint)
        }
    }
    return bitmap
}
