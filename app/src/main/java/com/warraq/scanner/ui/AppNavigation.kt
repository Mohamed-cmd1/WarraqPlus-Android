package com.warraq.scanner.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.warraq.scanner.ui.screens.CropScreen
import com.warraq.scanner.ui.screens.EditorScreen
import com.warraq.scanner.ui.screens.HomeScreen
import com.warraq.scanner.ui.screens.LibraryScreen
import com.warraq.scanner.ui.screens.PreviewScreen
import com.warraq.scanner.ui.screens.ScanScreen
import com.warraq.scanner.ui.screens.SignatureScreen
import com.warraq.scanner.ui.screens.ViewerScreen
import java.io.File

object Routes {
    const val HOME = "home"
    const val SCAN = "scan"
    const val EDITOR = "editor"
    const val PREVIEW = "preview"
    const val LIBRARY = "library"
    const val CROP = "crop/{id}"
    const val SIGN = "sign/{id}"
    const val VIEWER = "viewer/{path}"
    fun crop(id: String) = "crop/$id"
    fun sign(id: String) = "sign/$id"
    fun viewer(file: File) = "viewer/${android.net.Uri.encode(file.path)}"
}

fun NavHostController.openViewer(file: File) = navigate(Routes.viewer(file))

/** Goes to the page editor without stacking a second copy of it. */
fun NavHostController.openEditor() {
    if (!popBackStack(Routes.EDITOR, false)) {
        navigate(Routes.EDITOR) { popUpTo(Routes.HOME) }
    }
}

@Composable
fun AppNavigation(model: AppViewModel) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(context) {
        model.messages.collect { snackbar.showSnackbar(context.getString(it)) }
    }
    val pending = model.pendingViewer
    LaunchedEffect(pending) {
        if (pending != null) {
            nav.openViewer(pending)
            model.pendingViewer = null
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Box {
            NavHost(nav, startDestination = Routes.HOME) {
                composable(Routes.HOME) { HomeScreen(model, nav) }
                composable(Routes.SCAN) { ScanScreen(model, nav) }
                composable(Routes.EDITOR) { EditorScreen(model, nav) }
                composable(Routes.PREVIEW) { PreviewScreen(model, nav) }
                composable(Routes.LIBRARY) { LibraryScreen(model, nav) }
                composable(Routes.CROP) { CropScreen(model, nav, it.arguments?.getString("id").orEmpty()) }
                composable(Routes.SIGN) { SignatureScreen(model, nav, it.arguments?.getString("id").orEmpty()) }
                composable(Routes.VIEWER) { ViewerScreen(model, nav, File(it.arguments?.getString("path").orEmpty())) }
            }
            if (model.busy > 0) {
                BackHandler {}
                Box(
                    Modifier.fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                do {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary) }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 72.dp))
        }
    }
}
