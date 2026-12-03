package com.warraq.scanner.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import com.warraq.scanner.R
import com.warraq.scanner.core.EdgeDetector
import com.warraq.scanner.core.Quad
import com.warraq.scanner.ui.AppViewModel
import com.warraq.scanner.ui.EmptyState
import com.warraq.scanner.ui.Screen
import com.warraq.scanner.ui.openEditor
import java.io.File
import java.util.concurrent.Executors

private fun hasCamera(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/** Last detected sheet and the aspect ratio of the upright analysis frame. */
private data class Detection(val quad: Quad?, val aspect: Float)

@Composable
fun ScanScreen(model: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var granted by remember { mutableStateOf(hasCamera(context)) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        refused = !it
    }
    LifecycleResumeEffect(Unit) {
        granted = hasCamera(context)
        onPauseOrDispose {}
    }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) {
        model.addImages(it) { nav.openEditor() }
    }
    val pickImages = { images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    Screen(title = stringResource(R.string.scan_document), onBack = { nav.popBackStack() }) { padding ->
        if (!granted) {
            // Explain first; the system dialog only appears after the user asks for it.
            val blocked = refused && activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false
            EmptyState(
                stringResource(if (blocked) R.string.camera_blocked else R.string.camera_reason),
                Modifier.padding(padding),
            ) {
                Button(onClick = {
                    if (blocked) {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    } else {
                        permission.launch(Manifest.permission.CAMERA)
                    }
                }) { Text(stringResource(if (blocked) R.string.open_settings else R.string.allow_camera)) }
                OutlinedButton(onClick = pickImages) { Text(stringResource(R.string.import_images)) }
            }
        } else {
            CameraContent(model, pickImages, onDone = { nav.openEditor() }, Modifier.padding(padding))
        }
    }
}

@Composable
private fun CameraContent(model: AppViewModel, onPick: () -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    var camera by remember { mutableStateOf<Camera?>(null) }
    var failed by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var detection by remember { mutableStateOf(Detection(null, 0.75f)) }

    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER } }
    val selector = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()
    }
    val preview = remember { Preview.Builder().setResolutionSelector(selector).build() }
    val capture = remember {
        ImageCapture.Builder().setResolutionSelector(selector)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
    }
    val analysis = remember {
        ImageAnalysis.Builder().setResolutionSelector(selector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
    }

    DisposableEffect(owner) {
        val executor = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        var disposed = false
        var provider: ProcessCameraProvider? = null
        var last = 0L
        analysis.setAnalyzer(executor) { image ->
            image.use {
                val now = SystemClock.elapsedRealtime()
                if (now - last >= 250) {
                    last = now
                    val result = analyze(it)
                    main.execute { if (!disposed) detection = result }
                }
            }
        }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!disposed) {
                runCatching {
                    val p = future.get()
                    provider = p
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    val lens = if (p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA
                    else CameraSelector.DEFAULT_FRONT_CAMERA
                    p.unbindAll()
                    camera = p.bindToLifecycle(owner, lens, preview, capture, analysis)
                }.onFailure { failed = true }
            }
        }, main)
        onDispose {
            disposed = true
            analysis.clearAnalyzer()
            provider?.unbind(preview, capture, analysis)
            executor.shutdown()
        }
    }

    LaunchedEffect(configuration) {
        previewView.display?.rotation?.let {
            preview.targetRotation = it
            capture.targetRotation = it
            analysis.targetRotation = it
        }
    }

    fun shoot() {
        capturing = true
        val file = File(context.cacheDir, "capture-${System.nanoTime()}.jpg")
        previewView.display?.rotation?.let { capture.targetRotation = it }
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    capturing = false
                    model.addCapture(file)
                }

                override fun onError(exception: ImageCaptureException) {
                    capturing = false
                    file.delete()
                    model.message(R.string.error_camera)
                }
            },
        )
    }

    val controls: @Composable () -> Unit = {
        IconButton(onClick = onPick) { Icon(Icons.Default.PhotoLibrary, stringResource(R.string.import_images)) }
        val description = stringResource(R.string.capture)
        Surface(
            onClick = ::shoot,
            enabled = camera != null && !capturing,
            shape = CircleShape,
            color = if (capturing) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.secondary,
            border = BorderStroke(4.dp, MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.size(76.dp).semantics { contentDescription = description },
        ) {}
        Button(onClick = onDone, enabled = model.draft.pages.isNotEmpty() && model.processing == 0 && !capturing) {
            Text(
                if (model.processing > 0) stringResource(R.string.processing)
                else stringResource(R.string.done_count, model.draft.pages.size),
            )
        }
    }

    val finder: @Composable (Modifier) -> Unit = { area ->
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(area.background(Color.Black)) {
                AndroidView({ previewView }, Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) {
                    val quad = detection.quad ?: return@Canvas
                    var w = size.width
                    var h = w / detection.aspect
                    if (h > size.height) {
                        h = size.height
                        w = h * detection.aspect
                    }
                    val left = (size.width - w) / 2
                    val top = (size.height - h) / 2
                    val path = Path()
                    quad.points().map { Offset(left + it.x * w, top + it.y * h) }.forEachIndexed { i, p ->
                        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                    }
                    path.close()
                    drawPath(path, Color(0x33FFB961))
                    drawPath(path, Color(0xFFFFB961), style = Stroke(3.dp.toPx()))
                }
                if (camera != null && camera?.cameraInfo?.hasFlashUnit() == true) {
                    IconButton(
                        onClick = { torch = !torch; camera?.cameraControl?.enableTorch(torch) },
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    ) {
                        Icon(if (torch) Icons.Default.FlashOn else Icons.Default.FlashOff, stringResource(R.string.flash), tint = Color.White)
                    }
                }
                Text(
                    stringResource(
                        when {
                            failed -> R.string.error_camera
                            detection.quad != null -> R.string.sheet_found
                            else -> R.string.point_at_sheet
                        },
                    ),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                        .background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize()) {
                finder(Modifier.weight(1f).fillMaxHeight())
                Column(
                    Modifier.fillMaxHeight().padding(16.dp),
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { controls() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                finder(Modifier.weight(1f).fillMaxWidth())
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) { controls() }
            }
        }
    }
}

/** Runs edge detection on a downsampled, upright copy of the luminance plane. */
private fun analyze(image: ImageProxy): Detection {
    val plane = image.planes[0]
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val step = maxOf(1, maxOf(image.width, image.height) / 360)
    val w = image.width / step
    val h = image.height / step
    val rotation = image.imageInfo.rotationDegrees
    val turned = rotation == 90 || rotation == 270
    val outW = if (turned) h else w
    val outH = if (turned) w else h
    val gray = IntArray(outW * outH)
    for (y in 0 until h) {
        for (x in 0 until w) {
            val value = buffer.get(y * step * rowStride + x * step * pixelStride).toInt() and 255
            val index = when (rotation) {
                90 -> x * outW + (h - 1 - y)
                180 -> (h - 1 - y) * outW + (w - 1 - x)
                270 -> (w - 1 - x) * outW + y
                else -> y * outW + x
            }
            gray[index] = value
        }
    }
    return Detection(EdgeDetector.detect(gray, outW, outH), outW.toFloat() / outH)
}
