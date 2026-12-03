package com.warraq.scanner.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.warraq.scanner.R
import com.warraq.scanner.core.Pt
import com.warraq.scanner.core.Quad
import com.warraq.scanner.data.decodeFile
import com.warraq.scanner.ui.AppViewModel
import com.warraq.scanner.ui.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Where an image of the given size lands when fitted and centred in [area]. */
fun fit(area: Size, width: Int, height: Int): Rect {
    val k = minOf(area.width / width, area.height / height)
    val w = width * k
    val h = height * k
    return Rect(Offset((area.width - w) / 2, (area.height - h) / 2), Size(w, h))
}

@Composable
fun CropScreen(model: AppViewModel, nav: NavHostController, pageId: String) {
    val page = model.page(pageId)
    if (page == null) {
        LaunchedEffect(Unit) { nav.popBackStack() }
        return
    }
    val bitmap by produceState<Bitmap?>(null, page.source) {
        value = withContext(Dispatchers.IO) { runCatching { decodeFile(File(page.source), 1600) }.getOrNull() }
    }
    var quad by remember(pageId) { mutableStateOf(page.quad) }
    var active by remember { mutableIntStateOf(-1) }

    Screen(
        title = stringResource(R.string.crop),
        onBack = { nav.popBackStack() },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { model.setQuad(pageId, quad); nav.popBackStack() }) { Text(stringResource(R.string.apply)) }
                OutlinedButton(onClick = { model.autoDetect(page) { quad = it } }) { Text(stringResource(R.string.auto_detect)) }
                OutlinedButton(onClick = { quad = Quad.FULL }) { Text(stringResource(R.string.full_page)) }
            }
        },
    ) { padding ->
        val current = bitmap
        // Image coordinates never mirror, whatever the language.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (current == null) {
                    CircularProgressIndicator()
                    return@Box
                }
                val image = remember(current) { current.asImageBitmap() }
                Canvas(
                    Modifier.fillMaxSize().padding(28.dp).pointerInput(current) {
                        fun area() = fit(Size(size.width.toFloat(), size.height.toFloat()), current.width, current.height)
                        detectDragGestures(
                            onDragStart = { start ->
                                val r = area()
                                val distances = quad.points().map {
                                    (Offset(r.left + it.x * r.width, r.top + it.y * r.height) - start).getDistance()
                                }
                                val nearest = distances.indices.minBy { distances[it] }
                                active = if (distances[nearest] < 72.dp.toPx()) nearest else -1
                            },
                            onDragEnd = { active = -1 },
                            onDragCancel = { active = -1 },
                        ) { change, drag ->
                            if (active >= 0) {
                                change.consume()
                                val r = area()
                                val old = quad.points()[active]
                                val next = quad.with(
                                    active,
                                    Pt(
                                        (old.x + drag.x / r.width).coerceIn(0f, 1f),
                                        (old.y + drag.y / r.height).coerceIn(0f, 1f),
                                    ),
                                )
                                if (next.isConvex() && next.area() > 0.01f) quad = next
                            }
                        }
                    },
                ) {
                    val r = fit(size, current.width, current.height)
                    drawImage(
                        image,
                        dstOffset = IntOffset(r.left.toInt(), r.top.toInt()),
                        dstSize = IntSize(r.width.toInt(), r.height.toInt()),
                    )
                    val corners = quad.points().map { Offset(r.left + it.x * r.width, r.top + it.y * r.height) }
                    val path = Path().apply {
                        moveTo(corners[0].x, corners[0].y)
                        corners.drop(1).forEach { lineTo(it.x, it.y) }
                        close()
                    }
                    drawPath(path, Color(0xFFFFB961), style = Stroke(3.dp.toPx()))
                    corners.forEach {
                        drawCircle(Color(0x66FFB961), 16.dp.toPx(), it)
                        drawCircle(Color.White, 16.dp.toPx(), it, style = Stroke(2.dp.toPx()))
                    }
                    if (active >= 0) {
                        // Magnifier in the opposite half, so the finger never covers it.
                        val p = quad.points()[active]
                        val side = maxOf(8, minOf(current.width, current.height) / 8)
                        val sx = (p.x * current.width - side / 2).toInt().coerceIn(0, current.width - side)
                        val sy = (p.y * current.height - side / 2).toInt().coerceIn(0, current.height - side)
                        val radius = 60.dp.toPx()
                        val centre = Offset(
                            if (p.x < 0.5f) size.width - radius else radius,
                            if (p.y < 0.5f) size.height - radius else radius,
                        )
                        val circle = Path().apply { addOval(Rect(centre, radius)) }
                        clipPath(circle) {
                            drawRect(Color.Black, centre - Offset(radius, radius), Size(radius * 2, radius * 2))
                            drawImage(
                                image,
                                srcOffset = IntOffset(sx, sy),
                                srcSize = IntSize(side, side),
                                dstOffset = IntOffset((centre.x - radius).toInt(), (centre.y - radius).toInt()),
                                dstSize = IntSize((radius * 2).toInt(), (radius * 2).toInt()),
                            )
                        }
                        val target = centre - Offset(radius, radius) + Offset(
                            (p.x * current.width - sx) / side * radius * 2,
                            (p.y * current.height - sy) / side * radius * 2,
                        )
                        drawCircle(Color(0xFFFFB961), 5.dp.toPx(), target, style = Stroke(2.dp.toPx()))
                        drawCircle(Color.White, radius, centre, style = Stroke(3.dp.toPx()))
                    }
                }
            }
        }
    }
}
