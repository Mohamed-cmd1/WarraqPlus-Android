package com.warraq.scanner.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.warraq.scanner.R
import com.warraq.scanner.data.PdfSource
import com.warraq.scanner.ui.AppViewModel
import com.warraq.scanner.ui.EmptyState
import com.warraq.scanner.ui.NameDialog
import com.warraq.scanner.ui.Screen
import com.warraq.scanner.ui.openEditor
import com.warraq.scanner.ui.openViewer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.concurrent.thread

private const val MAX_ZOOM = 5f

@Composable
fun ViewerScreen(model: AppViewModel, nav: NavHostController, file: File) {
    val context = LocalContext.current
    val opened = remember(file) { runCatching { PdfSource(file) } }
    val pdf = opened.getOrNull()
    DisposableEffect(pdf) {
        // Closing waits for a running render, so keep it off the main thread.
        onDispose { if (pdf != null) thread { pdf.close() } }
    }
    val pager = rememberPagerState { pdf?.pageCount ?: 0 }
    val scope = rememberCoroutineScope()
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(pager.currentPage) {
        zoom = 1f
        offset = Offset.Zero
    }
    var menu by remember { mutableStateOf(false) }
    var jumping by remember { mutableStateOf(false) }
    var askAppend by remember { mutableStateOf(false) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        if (it != null) model.export(file, it)
    }
    val shareTitle = stringResource(R.string.share)
    val inLibrary = model.library.isInside(file)
    fun edit(append: Boolean) = model.editPdf(file, append) { nav.openEditor() }
    fun setZoom(value: Float) {
        zoom = value.coerceIn(1f, MAX_ZOOM)
        if (zoom == 1f) offset = Offset.Zero
    }

    Screen(
        title = file.nameWithoutExtension,
        onBack = { nav.popBackStack() },
        actions = {
            if (pdf != null) {
                IconButton(onClick = { if (model.draft.pages.isEmpty()) edit(false) else askAppend = true }) {
                    Icon(Icons.Default.Edit, stringResource(R.string.edit_and_sign))
                }
            }
            if (file.exists()) {
                IconButton(onClick = { context.startActivity(model.library.shareIntent(file, shareTitle)) }) {
                    Icon(Icons.Default.Share, shareTitle)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        if (!inLibrary) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.save_to_library)) },
                                onClick = {
                                    menu = false
                                    model.keepInLibrary(file) { saved -> nav.popBackStack(); nav.openViewer(saved) }
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.export_to_device)) },
                            onClick = { menu = false; exporter.launch(file.name) },
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (pdf != null) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                            enabled = pager.currentPage > 0,
                        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous_page)) }
                        TextButton(onClick = { jumping = true }) {
                            Text(stringResource(R.string.page_of, pager.currentPage + 1, pdf.pageCount))
                        }
                        IconButton(
                            onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                            enabled = pager.currentPage < pdf.pageCount - 1,
                        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next_page)) }
                        IconButton(onClick = { setZoom(zoom / 1.5f) }, enabled = zoom > 1f) {
                            Icon(Icons.Default.ZoomOut, stringResource(R.string.zoom_out))
                        }
                        IconButton(onClick = { setZoom(zoom * 1.5f) }, enabled = zoom < MAX_ZOOM) {
                            Icon(Icons.Default.ZoomIn, stringResource(R.string.zoom_in))
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (pdf == null) {
            val protectedFile = opened.exceptionOrNull() is SecurityException
            EmptyState(
                stringResource(if (protectedFile) R.string.error_protected else R.string.error_pdf),
                Modifier.padding(padding),
            )
            return@Screen
        }
        HorizontalPager(
            state = pager,
            userScrollEnabled = zoom <= 1f,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) { index ->
            val bitmap by produceState<Bitmap?>(null, pdf, index) {
                value = withContext(Dispatchers.IO) {
                    try {
                        pdf.render(index, 2400)
                    } catch (e: Exception) {
                        null
                    } catch (e: OutOfMemoryError) {
                        null
                    }
                }
            }
            val active = index == pager.currentPage
            var area by remember { mutableStateOf(IntSize.Zero) }
            fun bounded(o: Offset): Offset {
                val x = area.width * (zoom - 1) / 2
                val y = area.height * (zoom - 1) / 2
                return Offset(o.x.coerceIn(-x, x), o.y.coerceIn(-y, y))
            }
            Box(
                Modifier.fillMaxSize().clipToBounds()
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { setZoom(if (zoom > 1f) 1f else 2.5f) })
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                area = size
                                // One finger swipes between pages until the page is zoomed.
                                if (event.changes.count { it.pressed } > 1 || zoom > 1f) {
                                    setZoom(zoom * event.calculateZoom())
                                    offset = bounded(offset + event.calculatePan())
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val current = bitmap
                if (current == null) {
                    CircularProgressIndicator()
                } else {
                    Image(
                        current.asImageBitmap(),
                        stringResource(R.string.page_of, index + 1, pdf.pageCount),
                        Modifier.fillMaxSize().padding(8.dp).graphicsLayer {
                            if (active) {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = offset.x
                                translationY = offset.y
                            }
                        },
                        contentScale = ContentScale.Fit,
                    )
                }
            }
        }
    }

    if (jumping && pdf != null) {
        NameDialog(stringResource(R.string.go_to_page), "${pager.currentPage + 1}", { jumping = false }) { text ->
            jumping = false
            // Accepts Arabic digits as well as Latin ones.
            val number = text.trim().map { c -> Character.digit(c, 10).takeIf { it >= 0 }?.toString() ?: c.toString() }
                .joinToString("").toIntOrNull()
            if (number != null) scope.launch { pager.scrollToPage((number - 1).coerceIn(0, pdf.pageCount - 1)) }
        }
    }
    if (askAppend) {
        AlertDialog(
            onDismissRequest = { askAppend = false },
            title = { Text(stringResource(R.string.draft_exists)) },
            text = { Text(stringResource(R.string.draft_exists_text)) },
            confirmButton = { TextButton(onClick = { askAppend = false; edit(true) }) { Text(stringResource(R.string.append)) } },
            dismissButton = { TextButton(onClick = { askAppend = false; edit(false) }) { Text(stringResource(R.string.replace_draft)) } },
        )
    }
}
