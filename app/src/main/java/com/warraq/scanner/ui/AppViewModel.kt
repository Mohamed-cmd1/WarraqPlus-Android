package com.warraq.scanner.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.warraq.scanner.R
import com.warraq.scanner.core.PageFilter
import com.warraq.scanner.core.Placement
import com.warraq.scanner.core.Quad
import com.warraq.scanner.core.rotatePlacementClockwise
import com.warraq.scanner.data.Draft
import com.warraq.scanner.data.DraftPage
import com.warraq.scanner.data.DraftStore
import com.warraq.scanner.data.EXPORT_MAX_SIDE
import com.warraq.scanner.data.Library
import com.warraq.scanner.data.PageRenderer
import com.warraq.scanner.data.PdfSource
import com.warraq.scanner.data.SOURCE_MAX_SIDE
import com.warraq.scanner.data.SignatureStore
import com.warraq.scanner.data.Stamp
import com.warraq.scanner.data.decodeFile
import com.warraq.scanner.data.detectQuad
import com.warraq.scanner.data.loadUpright
import com.warraq.scanner.data.onWhite
import com.warraq.scanner.data.saveJpeg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

private const val MAX_IMPORT_PAGES = 100

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = DraftStore(app)
    val library = Library(app)
    val signatureStore = SignatureStore(app)

    var draft by mutableStateOf(store.load())
        private set

    /** Number of long operations running; the UI blocks input while it is above zero. */
    var busy by mutableIntStateOf(0)
        private set

    /** Photos being processed in the background while the camera stays usable. */
    var processing by mutableIntStateOf(0)
        private set

    /** Changes whenever files change, so lists reload. */
    var libraryVersion by mutableIntStateOf(0)
        private set

    var libraryFolder by mutableStateOf("")
    var signatures by mutableStateOf(signatureStore.list())
        private set

    /** A document waiting to be shown in the viewer. */
    var pendingViewer by mutableStateOf<File?>(null)

    private val messageChannel = Channel<Int>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()

    private val importLock = Mutex()
    private val renderSlots = Semaphore(2)
    private var saveJob: Job? = null

    fun message(@StringRes id: Int) {
        messageChannel.trySend(id)
    }

    private fun update(next: Draft) {
        draft = next
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(300)
            withContext(Dispatchers.IO) { runCatching { store.save(next) } }
        }
    }

    fun flush() {
        saveJob?.cancel()
        runCatching { store.save(draft) }
    }

    /** Runs a long operation behind a progress overlay and reports failures. */
    private fun work(@StringRes failure: Int, block: suspend () -> Unit) {
        busy++
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                message(R.string.error_protected)
            } catch (e: Exception) {
                message(failure)
            } catch (e: OutOfMemoryError) {
                message(R.string.error_memory)
            } finally {
                busy--
            }
        }
    }

    suspend fun renderPage(page: DraftPage, maxSide: Int): Bitmap? = renderSlots.withPermit {
        withContext(Dispatchers.Default) {
            try {
                PageRenderer.cached(page, maxSide)
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
        }
    }

    // ----- Adding pages -----

    private suspend fun addImage(uri: Uri) = importLock.withLock {
        val (page, found) = withContext(Dispatchers.Default) {
            val file = store.newFile("jpg")
            val resolver = getApplication<Application>().contentResolver
            val bitmap = loadUpright(resolver, uri, file, SOURCE_MAX_SIDE).onWhite()
            bitmap.saveJpeg(file)
            val quad = detectQuad(bitmap)
            DraftPage(source = file.path, quad = quad ?: Quad.FULL) to (quad != null)
        }
        update(draft.copy(pages = draft.pages + page))
        if (!found) message(R.string.edges_not_found)
    }

    fun addImages(uris: List<Uri>, onDone: () -> Unit) {
        if (uris.isEmpty()) return
        work(R.string.error_image) {
            for (uri in uris) addImage(uri)
            onDone()
        }
    }

    fun addCapture(photo: File) {
        processing++
        viewModelScope.launch {
            try {
                addImage(Uri.fromFile(photo))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message(R.string.error_image)
            } catch (e: OutOfMemoryError) {
                message(R.string.error_memory)
            } finally {
                photo.delete()
                processing--
            }
        }
    }

    /** Turns the pages of a PDF into editable pages. */
    private suspend fun importPdfPages(file: File, append: Boolean, name: String, folder: String): Boolean =
        importLock.withLock {
            val pages = withContext(Dispatchers.Default) {
                PdfSource(file).use { pdf ->
                    if (pdf.pageCount > MAX_IMPORT_PAGES) {
                        null
                    } else {
                        (0 until pdf.pageCount).map { i ->
                            val target = store.newFile("jpg")
                            checkNotNull(pdf.render(i, EXPORT_MAX_SIDE)).saveJpeg(target)
                            DraftPage(source = target.path, filter = PageFilter.ORIGINAL)
                        }
                    }
                }
            }
            if (pages == null) {
                message(R.string.error_too_many_pages)
                false
            } else {
                update(
                    if (append && draft.pages.isNotEmpty()) draft.copy(pages = draft.pages + pages)
                    else Draft(name, folder, pages),
                )
                // A replaced draft leaves files behind.
                val current = draft
                withContext(Dispatchers.IO) { store.prune(current) }
                true
            }
        }

    fun editPdf(file: File, append: Boolean, onDone: () -> Unit) = work(R.string.error_pdf) {
        val folder = if (library.isInside(file)) library.relative(file.parentFile!!) else ""
        if (importPdfPages(file, append, file.nameWithoutExtension, folder)) onDone()
    }

    fun addPdfFromUri(uri: Uri) = work(R.string.error_pdf) {
        val file = withContext(Dispatchers.IO) { library.copyForViewing(uri) }
        importPdfPages(file, true, file.nameWithoutExtension, "")
    }

    // ----- Editing pages -----

    fun page(id: String): DraftPage? = draft.pages.firstOrNull { it.id == id }

    private fun change(id: String, transform: (DraftPage) -> DraftPage) {
        update(draft.copy(pages = draft.pages.map { if (it.id == id) transform(it) else it }))
    }

    fun setQuad(id: String, quad: Quad) = change(id) { it.copy(quad = quad) }

    fun setFilter(id: String, filter: PageFilter) = change(id) { it.copy(filter = filter) }

    fun setFilterForAll(filter: PageFilter) =
        update(draft.copy(pages = draft.pages.map { it.copy(filter = filter) }))

    fun rotate(id: String) {
        val page = page(id) ?: return
        work(R.string.error_image) {
            // Signatures turn with the page, which needs the page's current shape.
            val shape = if (page.stamps.isEmpty()) null else checkNotNull(renderPage(page, 400))
            change(id) { current ->
                current.copy(
                    rotation = (current.rotation + 90) % 360,
                    stamps = if (shape == null) current.stamps else current.stamps.map {
                        it.copy(
                            placement = rotatePlacementClockwise(
                                it.placement, shape.width.toFloat(), shape.height.toFloat(),
                            ),
                        )
                    },
                )
            }
        }
    }

    fun movePage(id: String, delta: Int) {
        val pages = draft.pages.toMutableList()
        val from = pages.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in pages.indices) return
        pages.add(to, pages.removeAt(from))
        update(draft.copy(pages = pages))
    }

    fun deletePage(id: String) {
        update(draft.copy(pages = draft.pages.filterNot { it.id == id }))
        prune()
    }

    fun discardDraft() {
        update(Draft())
        prune()
    }

    private fun prune() {
        viewModelScope.launch {
            importLock.withLock {
                val current = draft
                withContext(Dispatchers.IO) { store.prune(current) }
            }
        }
    }

    fun autoDetect(page: DraftPage, onResult: (Quad) -> Unit) = work(R.string.error_image) {
        val quad = withContext(Dispatchers.Default) { detectQuad(decodeFile(File(page.source), 840)) }
        if (quad == null) message(R.string.edges_not_found) else onResult(quad)
    }

    // ----- Signatures -----

    fun saveSignature(bitmap: Bitmap, onSaved: (File) -> Unit) = work(R.string.error_image) {
        val file = withContext(Dispatchers.Default) { signatureStore.save(bitmap) }
        signatures = signatureStore.list()
        if (file == null) message(R.string.signature_empty) else onSaved(file)
    }

    fun importSignature(uri: Uri, onSaved: (File) -> Unit) = work(R.string.error_image) {
        val file = withContext(Dispatchers.Default) { signatureStore.import(uri) }
        signatures = signatureStore.list()
        if (file == null) message(R.string.signature_empty) else onSaved(file)
    }

    fun deleteSignature(file: File) {
        file.delete()
        signatures = signatureStore.list()
    }

    fun addStamp(pageId: String, signature: File, onAdded: (String) -> Unit) = work(R.string.error_image) {
        // The lock keeps a concurrent clean-up from removing the copy before the page refers to it.
        importLock.withLock {
            val copy = withContext(Dispatchers.IO) { store.newFile("png").also { signature.copyTo(it, true) } }
            val stamp = Stamp(image = copy.path, placement = Placement(0.5f, 0.75f, 0.35f, 0f))
            change(pageId) { it.copy(stamps = it.stamps + stamp) }
            onAdded(stamp.id)
        }
    }

    fun placeStamp(pageId: String, stampId: String, transform: (Placement) -> Placement) = change(pageId) { page ->
        page.copy(stamps = page.stamps.map { if (it.id == stampId) it.copy(placement = transform(it.placement)) else it })
    }

    fun removeStamp(pageId: String, stampId: String) =
        change(pageId) { page -> page.copy(stamps = page.stamps.filterNot { it.id == stampId }) }

    fun addText(pageId: String, text: String) {
        val clean = text.trim().take(500)
        if (clean.isBlank()) return
        change(pageId) { it.copy(textOverlays = it.textOverlays + com.warraq.scanner.data.TextOverlay(text = clean)) }
    }

    // ----- Files -----

    fun saveDraft(name: String, folder: String, onSaved: (File) -> Unit) {
        val pages = draft.pages
        if (pages.isEmpty() || busy > 0) return
        work(R.string.error_save) {
            val file = withContext(Dispatchers.Default) {
                val target = library.newDocument(folder, name, "document")
                PageRenderer.writePdf(pages, target)
                target
            }
            libraryVersion++
            discardDraft()
            onSaved(file)
        }
    }

    fun openExternal(uri: Uri) = work(R.string.error_pdf) {
        pendingViewer = withContext(Dispatchers.IO) { library.copyForViewing(uri) }
    }

    fun importToLibrary(uri: Uri, folder: String) = work(R.string.error_pdf) {
        withContext(Dispatchers.IO) {
            val copy = library.copyForViewing(uri)
            try {
                PdfSource(copy).close() // rejects damaged files
            } catch (e: SecurityException) {
                // Protected files can be stored and shared, just not displayed here.
            }
            library.copyInto(copy, folder)
        }
        libraryVersion++
        message(R.string.saved_to_library)
    }

    fun keepInLibrary(file: File, onSaved: (File) -> Unit) = work(R.string.error_save) {
        val saved = withContext(Dispatchers.IO) { library.copyInto(file, "") }
        libraryVersion++
        message(R.string.saved_to_library)
        onSaved(saved)
    }

    fun export(file: File, destination: Uri) = work(R.string.error_save) {
        withContext(Dispatchers.IO) { library.export(file, destination) }
        message(R.string.exported)
    }

    private fun fileOperation(ok: Boolean) {
        if (!ok) message(R.string.error_file)
        libraryVersion++
    }

    fun createFolder(parent: String, name: String) = fileOperation(library.createFolder(parent, name))
    fun rename(file: File, name: String) = fileOperation(library.rename(file, name))
    fun move(file: File, folder: String) = fileOperation(library.move(file, folder))
    fun delete(file: File) = fileOperation(library.delete(file))
}
