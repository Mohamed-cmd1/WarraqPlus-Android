package com.warraq.scanner.ui.screens

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.warraq.scanner.R
import com.warraq.scanner.data.Entry
import com.warraq.scanner.ui.AppViewModel
import com.warraq.scanner.ui.ConfirmDialog
import com.warraq.scanner.ui.EmptyState
import com.warraq.scanner.ui.FolderPickerDialog
import com.warraq.scanner.ui.NameDialog
import com.warraq.scanner.ui.Screen
import com.warraq.scanner.ui.openViewer
import java.io.File

@Composable
fun EntryCard(entry: Entry, onClick: () -> Unit, menu: (@Composable (close: () -> Unit) -> Unit)? = null) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Card(onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                if (entry.isFolder) Icons.Default.Folder else Icons.Default.PictureAsPdf, null,
                tint = if (entry.isFolder) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(
                    if (entry.isFolder) entry.file.name else entry.file.nameWithoutExtension,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (entry.isFolder) stringResource(R.string.item_count, entry.items)
                    else Formatter.formatShortFileSize(context, entry.size) + " · " +
                        DateUtils.getRelativeTimeSpanString(entry.modified),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (menu != null) {
                Box {
                    IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
                    DropdownMenu(open, onDismissRequest = { open = false }) { menu { open = false } }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(model: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val folder = model.libraryFolder
    val entries = remember(folder, model.libraryVersion) { model.library.list(folder) }
    var newFolder by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<File?>(null) }
    var moving by remember { mutableStateOf<File?>(null) }
    var deleting by remember { mutableStateOf<File?>(null) }
    var exportingPath by rememberSaveable { mutableStateOf<String?>(null) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.importToLibrary(it, model.libraryFolder)
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        val path = exportingPath
        if (it != null && path != null) model.export(File(path), it)
    }

    fun up() {
        model.libraryFolder = folder.substringBeforeLast('/', "")
    }
    BackHandler(folder.isNotEmpty()) { up() }

    val shareTitle = stringResource(R.string.share)
    Screen(
        title = if (folder.isEmpty()) stringResource(R.string.library) else folder.substringAfterLast('/'),
        onBack = { if (folder.isEmpty()) nav.popBackStack() else up() },
        actions = {
            IconButton(onClick = { newFolder = true }) {
                Icon(Icons.Default.CreateNewFolder, stringResource(R.string.new_folder))
            }
            IconButton(onClick = { importer.launch(arrayOf("application/pdf")) }) {
                Icon(Icons.Default.FileOpen, stringResource(R.string.import_pdf))
            }
        },
    ) { padding ->
        if (entries.isEmpty()) {
            EmptyState(stringResource(R.string.folder_empty), Modifier.padding(padding))
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(320.dp),
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(entries, key = { it.file.path }) { entry ->
                    EntryCard(
                        entry,
                        onClick = {
                            if (entry.isFolder) model.libraryFolder = model.library.relative(entry.file)
                            else nav.openViewer(entry.file)
                        },
                    ) { close ->
                        @Composable
                        fun item(label: Int, action: () -> Unit) =
                            DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { close(); action() })
                        item(R.string.rename) { renaming = entry.file }
                        item(R.string.move) { moving = entry.file }
                        if (!entry.isFolder) {
                            item(R.string.share) { context.startActivity(model.library.shareIntent(entry.file, shareTitle)) }
                            item(R.string.export_to_device) {
                                exportingPath = entry.file.path
                                exporter.launch(entry.file.name)
                            }
                        }
                        item(R.string.delete) { deleting = entry.file }
                    }
                }
            }
        }
    }

    if (newFolder) {
        NameDialog(stringResource(R.string.new_folder), "", { newFolder = false }) {
            newFolder = false
            model.createFolder(folder, it)
        }
    }
    renaming?.let { file ->
        NameDialog(
            stringResource(R.string.rename), if (file.isDirectory) file.name else file.nameWithoutExtension,
            { renaming = null },
        ) { renaming = null; model.rename(file, it) }
    }
    moving?.let { file ->
        val targets = model.library.allFolders().filter {
            val dir = model.library.folder(it)
            dir != file.parentFile?.canonicalFile && !(dir.path + "/").startsWith(file.canonicalPath + "/")
        }
        FolderPickerDialog(targets, { moving = null }) { moving = null; model.move(file, it) }
    }
    deleting?.let { file ->
        ConfirmDialog(
            stringResource(R.string.delete),
            stringResource(if (file.isDirectory) R.string.delete_folder_question else R.string.delete_question, file.name),
            stringResource(R.string.delete),
            onDismiss = { deleting = null },
            onConfirm = { deleting = null; model.delete(file) },
        )
    }
}
