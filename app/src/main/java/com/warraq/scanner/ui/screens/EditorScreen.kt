package com.warraq.scanner.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.warraq.scanner.R
import com.warraq.scanner.core.PageFilter
import com.warraq.scanner.data.DraftPage
import com.warraq.scanner.ui.ActionButton
import com.warraq.scanner.ui.AppViewModel
import com.warraq.scanner.ui.ConfirmDialog
import com.warraq.scanner.ui.EmptyState
import com.warraq.scanner.ui.PageImage
import com.warraq.scanner.ui.Routes
import com.warraq.scanner.ui.Screen

private fun filterLabel(filter: PageFilter) = when (filter) {
    PageFilter.ORIGINAL -> R.string.filter_original
    PageFilter.NATURAL -> R.string.filter_natural
    PageFilter.VIVID -> R.string.filter_vivid
    PageFilter.GRAY -> R.string.filter_gray
    PageFilter.BW -> R.string.filter_bw
}

@Composable
fun EditorScreen(model: AppViewModel, nav: NavHostController) {
    val pages = model.draft.pages
    var selectedId by rememberSaveable { mutableStateOf("") }
    var selectedIndex by rememberSaveable { mutableStateOf(0) }
    val found = pages.indexOfFirst { it.id == selectedId }
    // After a deletion, stay at the same position in the document.
    val index = if (found >= 0) found else selectedIndex.coerceIn(0, maxOf(0, pages.lastIndex))
    val selected = pages.getOrNull(index)
    fun select(i: Int) {
        selectedIndex = i
        selectedId = pages[i].id
    }

    var addMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<DraftPage?>(null) }
    var textDialog by rememberSaveable { mutableStateOf(false) }
    var overlayText by rememberSaveable { mutableStateOf("") }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) {
        model.addImages(it) {}
    }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.addPdfFromUri(it)
    }

    Screen(
        title = stringResource(R.string.edit_pages),
        onBack = { nav.popBackStack() },
        actions = {
            Box {
                IconButton(onClick = { addMenu = true }) { Icon(Icons.Default.Add, stringResource(R.string.add_pages)) }
                DropdownMenu(addMenu, onDismissRequest = { addMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.from_camera)) },
                        onClick = { addMenu = false; nav.navigate(Routes.SCAN) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.import_images)) },
                        onClick = {
                            addMenu = false
                            images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.from_pdf)) },
                        onClick = { addMenu = false; pdf.launch(arrayOf("application/pdf")) },
                    )
                }
            }
            Button(
                onClick = { nav.navigate(Routes.PREVIEW) },
                enabled = pages.isNotEmpty(),
                modifier = Modifier.padding(end = 8.dp),
            ) { Text(stringResource(R.string.preview)) }
        },
    ) { padding ->
        if (selected == null) {
            EmptyState(stringResource(R.string.no_pages), Modifier.padding(padding)) {
                Button(onClick = { nav.navigate(Routes.SCAN) }) { Text(stringResource(R.string.scan_document)) }
            }
            return@Screen
        }

        val tools: @Composable () -> Unit = {
            Text(
                stringResource(R.string.page_of, index + 1, pages.size),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            ScrollingRow {
                ActionButton(Icons.Default.Crop, stringResource(R.string.crop)) { nav.navigate(Routes.crop(selected.id)) }
                ActionButton(Icons.Default.RotateRight, stringResource(R.string.rotate)) { model.rotate(selected.id) }
                ActionButton(Icons.Default.Draw, stringResource(R.string.sign)) { nav.navigate(Routes.sign(selected.id)) }
                ActionButton(Icons.Default.TextFields, stringResource(R.string.add_text)) { overlayText = ""; textDialog = true }
                ActionButton(Icons.Default.Delete, stringResource(R.string.delete)) {
                    selectedIndex = index
                    confirmDelete = selected
                }
            }
            ScrollingRow {
                PageFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = selected.filter == filter,
                        onClick = { model.setFilter(selected.id, filter) },
                        label = { Text(stringResource(filterLabel(filter))) },
                    )
                }
                TextButton(onClick = { model.setFilterForAll(selected.filter) }) { Text(stringResource(R.string.apply_all)) }
            }
            ScrollingRow {
                ActionButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.move_earlier), enabled = index > 0) {
                    select(index)
                    model.movePage(selected.id, -1)
                }
                ActionButton(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.move_later), enabled = index < pages.lastIndex) {
                    select(index)
                    model.movePage(selected.id, 1)
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(pages, key = { _, p -> p.id }) { i, page ->
                    val scale by animateFloatAsState(if (i == index) 1.04f else 1f, label = "thumbnail scale")
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        PageImage(
                            model, page, 240,
                            Modifier.size(width = 64.dp, height = 84.dp)
                                .graphicsLayer { scaleX = scale; scaleY = scale }
                                .border(2.dp, animateColorAsState(if (i == index) MaterialTheme.colorScheme.secondary else Color.Transparent, label = "thumbnail border").value)
                                .clickable { select(i) }
                                .padding(4.dp),
                        )
                        Text("${i + 1}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            if (maxWidth >= 600.dp) {
                Row(Modifier.fillMaxSize()) {
                    PageImage(model, selected, 1200, Modifier.weight(1f).fillMaxHeight().padding(16.dp).animateContentSize())
                    Column(
                        Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { tools() }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    PageImage(model, selected, 1200, Modifier.weight(1f).fillMaxWidth().padding(16.dp).animateContentSize())
                    tools()
                }
            }
        }
    }

    confirmDelete?.let { page ->
        ConfirmDialog(
            stringResource(R.string.delete), stringResource(R.string.delete_page_question), stringResource(R.string.delete),
            onDismiss = { confirmDelete = null },
            onConfirm = { confirmDelete = null; selectedId = ""; model.deletePage(page.id) },
        )
    }
    if (textDialog && selected != null) {
        AlertDialog(
            onDismissRequest = { textDialog = false },
            title = { Text(stringResource(R.string.add_text_title)) },
            text = { OutlinedTextField(
                value = overlayText,
                onValueChange = { overlayText = it.take(500) },
                label = { Text(stringResource(R.string.text_content)) },
                placeholder = { Text(stringResource(R.string.text_hint)) },
                minLines = 2,
                maxLines = 6,
            ) },
            confirmButton = { TextButton(onClick = { model.addText(selected.id, overlayText); textDialog = false }) { Text(stringResource(R.string.add)) } },
            dismissButton = { TextButton(onClick = { textDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ScrollingRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}
