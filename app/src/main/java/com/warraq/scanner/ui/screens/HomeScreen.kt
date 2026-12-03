package com.warraq.scanner.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.navigation.NavHostController
import com.warraq.scanner.R
import com.warraq.scanner.ui.ActionButton
import com.warraq.scanner.ui.AppViewModel
import com.warraq.scanner.ui.ConfirmDialog
import com.warraq.scanner.ui.Routes
import com.warraq.scanner.ui.Screen
import com.warraq.scanner.ui.openEditor
import com.warraq.scanner.ui.openViewer

@Composable
fun HomeScreen(model: AppViewModel, nav: NavHostController) {
    val recent = remember(model.libraryVersion) { model.library.recent(8) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) {
        model.addImages(it) { nav.openEditor() }
    }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.openExternal(it)
    }
    val arabic = LocalConfiguration.current.locales[0].language == "ar"

    Screen(
        title = stringResource(R.string.app_name),
        onBack = null,
        actions = {
            TextButton(onClick = {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (arabic) "en" else "ar"))
            }) { Text(if (arabic) "English" else "العربية") }
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(320.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Card(
                    onClick = { nav.navigate(Routes.SCAN) },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.Icon(Icons.Default.DocumentScanner, null)
                        Text(stringResource(R.string.scan_document), style = MaterialTheme.typography.headlineSmall)
                        Text(stringResource(R.string.scan_hint))
                    }
                }
            }
            item {
                ActionButton(Icons.Default.PhotoLibrary, stringResource(R.string.import_images), Modifier.fillMaxWidth()) {
                    images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }
            item {
                ActionButton(Icons.Default.PictureAsPdf, stringResource(R.string.open_pdf), Modifier.fillMaxWidth()) {
                    pdf.launch(arrayOf("application/pdf"))
                }
            }
            item {
                ActionButton(Icons.Default.FolderOpen, stringResource(R.string.library), Modifier.fillMaxWidth()) {
                    model.libraryFolder = ""
                    nav.navigate(Routes.LIBRARY)
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.picker_privacy), style = MaterialTheme.typography.bodySmall)
            }
            if (model.draft.pages.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Card {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(stringResource(R.string.unsaved_draft, model.draft.pages.size))
                            Row {
                                TextButton(onClick = { nav.openEditor() }) { Text(stringResource(R.string.resume)) }
                                TextButton(onClick = { confirmDiscard = true }) { Text(stringResource(R.string.discard)) }
                            }
                        }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.recent), style = MaterialTheme.typography.titleMedium)
            }
            if (recent.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.no_documents)) }
            }
            items(recent, key = { it.file.path }) { entry ->
                EntryCard(entry, onClick = { nav.openViewer(entry.file) })
            }
        }
    }

    if (confirmDiscard) {
        ConfirmDialog(
            stringResource(R.string.discard), stringResource(R.string.discard_question), stringResource(R.string.discard),
            onDismiss = { confirmDiscard = false },
            onConfirm = { confirmDiscard = false; model.discardDraft() },
        )
    }
}
