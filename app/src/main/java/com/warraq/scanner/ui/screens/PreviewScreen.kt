package com.warraq.scanner.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.warraq.scanner.R
import com.warraq.scanner.core.FileNames
import com.warraq.scanner.ui.ActionButton
import com.warraq.scanner.ui.AppViewModel
import com.warraq.scanner.ui.FolderPickerDialog
import com.warraq.scanner.ui.PageImage
import com.warraq.scanner.ui.Routes
import com.warraq.scanner.ui.Screen
import com.warraq.scanner.ui.folderLabel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PreviewScreen(model: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val pages = model.draft.pages
    val prefix = stringResource(R.string.default_name)
    var name by rememberSaveable {
        mutableStateOf(model.draft.name.ifEmpty { "$prefix ${SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date())}" })
    }
    var folder by rememberSaveable { mutableStateOf(model.draft.folder) }
    var choosing by remember { mutableStateOf(false) }
    var exportPending by rememberSaveable { mutableStateOf(false) }
    val shareTitle = stringResource(R.string.share)

    fun showSaved(file: File) {
        nav.navigate(Routes.viewer(file)) { popUpTo(Routes.HOME) }
    }

    // The destination is chosen first, so cancelling leaves the draft untouched.
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null && exportPending) {
            model.saveDraft(name, folder) { file ->
                model.export(file, uri)
                showSaved(file)
            }
        }
        exportPending = false
    }

    Screen(
        title = stringResource(R.string.preview),
        onBack = { nav.popBackStack() },
        bottomBar = {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                OutlinedTextField(
                    name, { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.file_name)) },
                    modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                )
                ActionButton(Icons.Default.Folder, folderLabel(folder), Modifier.widthIn(max = 600.dp).fillMaxWidth()) { choosing = true }
                Row(Modifier.widthIn(max = 600.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val ready = pages.isNotEmpty() && FileNames.sanitize(name).isNotEmpty()
                    ActionButton(Icons.Default.Save, stringResource(R.string.save), Modifier.weight(1f), ready) {
                        model.saveDraft(name, folder, ::showSaved)
                    }
                    ActionButton(Icons.Default.Share, stringResource(R.string.save_share), Modifier.weight(1f), ready) {
                        model.saveDraft(name, folder) { file ->
                            showSaved(file)
                            context.startActivity(model.library.shareIntent(file, shareTitle))
                        }
                    }
                    ActionButton(Icons.Default.SaveAlt, stringResource(R.string.export), Modifier.weight(1f), ready) {
                        exportPending = true
                        exporter.launch("${FileNames.sanitize(name)}.pdf")
                    }
                }
            }
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(280.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.preview_hint, pages.size)) }
            itemsIndexed(pages, key = { _, p -> p.id }) { i, page ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PageImage(model, page, 1000, Modifier.fillMaxWidth().height(380.dp))
                    Text(stringResource(R.string.page_of, i + 1, pages.size))
                }
            }
        }
    }

    if (choosing) {
        FolderPickerDialog(model.library.allFolders(), { choosing = false }) { choosing = false; folder = it }
    }
}
