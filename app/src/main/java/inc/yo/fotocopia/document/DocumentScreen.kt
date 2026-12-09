package inc.yo.fotocopia.document

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import inc.yo.fotocopia.Settings
import inc.yo.fotocopia.data.DocumentKind
import inc.yo.fotocopia.data.Exporter
import inc.yo.fotocopia.data.Repository
import inc.yo.fotocopia.data.PageEntity
import inc.yo.fotocopia.data.PageSize
import inc.yo.fotocopia.processing.ScanMode
import inc.yo.fotocopia.repository
import inc.yo.fotocopia.ui.AppIcons
import inc.yo.fotocopia.ui.BarAction
import inc.yo.fotocopia.ui.ImportOverlay
import inc.yo.fotocopia.ui.Palette
import inc.yo.fotocopia.ui.ScanBar
import inc.yo.fotocopia.ui.Segmented
import inc.yo.fotocopia.ui.rememberImageImport
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import java.io.File

/** Filtro al exportar: el de cada página, o todo forzado a color / B/N. */
private enum class ExportFilter(val label: String, val mode: ScanMode?) {
    ASIS("Como está", null),
    COLOR("Color", ScanMode.COLOR),
    BW("B/N", ScanMode.BW),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentScreen(
    documentId: Long,
    onCamera: () -> Unit,
    onOpenPage: (Long) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val repository = repository()
    val scope = rememberCoroutineScope()

    val document by repository.document(documentId).collectAsState(initial = null)
    val stored by repository.pages(documentId).collectAsState(initial = null)
    var pages by remember { mutableStateOf(emptyList<PageEntity>()) }
    LaunchedEffect(stored) { stored?.let { pages = it } }

    val importer = rememberImageImport(documentId, onDone = { /* ya estamos en el documento */ })

    var busy by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<File?>(null) }

    val name = document?.name ?: ""
    val isId = document?.kind == DocumentKind.ID.name
    var idScale by remember { mutableStateOf(Settings.idScale(context)) }
    val full = isId && pages.size >= Repository.ID_SIDES

    /** PDF del documento: hojas normales, o frente y reverso en una hoja si es de identidad. */
    suspend fun pdf(size: PageSize, mode: ScanMode? = null) =
        Exporter.buildDocumentPdf(context, repository, document!!, pages, size, mode)

    var editingWatermark by remember { mutableStateOf(false) }
    val watermark = document?.watermark

    fun runExport(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    val savePdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        val file = pendingSave
        pendingSave = null
        if (uri != null && file != null) runExport {
            Exporter.copyTo(context, file, uri)
            Toast.makeText(context, "PDF guardado", Toast.LENGTH_SHORT).show()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Palette.Paper,
            topBar = {
                Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.Paper),
                    title = {
                        Column(Modifier.clickable { renaming = true }) {
                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            Text(
                                when {
                                    isId -> "Frente y reverso en una hoja"
                                    pages.size == 1 -> "1 página"
                                    else -> "${pages.size} páginas"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Palette.Muted,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
                    },
                    actions = {
                        IconButton(onClick = { editingWatermark = true }, enabled = document != null) {
                            Icon(
                                AppIcons.Watermark,
                                "Marca de agua",
                                tint = if (watermark != null) Palette.Accent else Palette.Ink,
                            )
                        }
                        // Compartir directo: PDF con la última hoja elegida y el filtro de cada página.
                        IconButton(
                            enabled = !busy && pages.isNotEmpty(),
                            onClick = {
                                runExport {
                                    val file = pdf(Settings.pageSize(context))
                                    Exporter.share(context, file, "application/pdf")
                                }
                            },
                        ) { Icon(Icons.Default.Share, "Compartir PDF") }
                    },
                )
                    if (watermark != null) WatermarkStrip(watermark) { editingWatermark = true }
                }
            },
            bottomBar = {
                ScanBar(
                    onImport = importer::pick,
                    onCamera = onCamera,
                    enabled = !busy && !importer.busy && !full,
                    trailing = {
                        BarAction(AppIcons.Pdf, "PDF", enabled = !busy && pages.isNotEmpty()) { exporting = true }
                    },
                )
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                if (isId) {
                    IdSheet(
                        pages = pages,
                        scale = idScale,
                        pageSize = Settings.pageSize(context),
                        onScale = {
                            idScale = it
                            Settings.setIdScale(context, it)
                        },
                        onOpen = onOpenPage,
                    )
                } else if (stored != null && pages.isEmpty()) {
                    Text(
                        "Documento vacío.\nAgrega páginas con la cámara o importando imágenes.",
                        color = Palette.Muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                    )
                }
                if (!isId) PageGrid(
                    pages = pages,
                    onMove = { from, to -> pages = pages.toMutableList().apply { add(to, removeAt(from)) } },
                    onDropped = { scope.launch { repository.reorder(pages.map { it.id }, documentId) } },
                    onOpen = onOpenPage,
                )
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Palette.Ink)
            }
        }
        ImportOverlay(importer)
    }

    if (exporting) {
        ExportSheet(
            onDismiss = { exporting = false },
            onSave = { size, filter ->
                exporting = false
                runExport {
                    val file = pdf(size, filter.mode)
                    pendingSave = file
                    savePdfLauncher.launch(file.name)
                }
            },
            onShare = { size, filter ->
                exporting = false
                runExport {
                    Exporter.share(context, pdf(size, filter.mode), "application/pdf")
                }
            },
        )
    }

    if (editingWatermark) {
        WatermarkSheet(
            current = watermark,
            onDismiss = { editingWatermark = false },
            onApply = { text ->
                editingWatermark = false
                scope.launch { repository.setWatermark(documentId, text) }
            },
        )
    }

    if (renaming) {
        var text by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Nombre") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    scope.launch { repository.rename(documentId, text) }
                    renaming = false
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun PageGrid(
    pages: List<PageEntity>,
    onMove: (Int, Int) -> Unit,
    onDropped: () -> Unit,
    onOpen: (Long) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val reorderState = rememberReorderableLazyGridState(gridState) { from, to -> onMove(from.index, to.index) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(110.dp),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
            ReorderableItem(reorderState, key = page.id) { dragging ->
                val shape = RoundedCornerShape(8.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.77f)
                            .shadow(if (dragging) 10.dp else 0.dp, shape)
                            .clip(shape)
                            .background(Palette.Card)
                            .border(1.dp, Palette.Line, shape)
                            .longPressDraggableHandle(onDragStopped = onDropped)
                            .clickable { onOpen(page.id) },
                    ) {
                        AsyncImage(
                            model = File(page.processedPath ?: page.originalPath),
                            contentDescription = "Página ${index + 1}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("${index + 1}", style = MaterialTheme.typography.labelMedium, color = Palette.Muted)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportSheet(
    onDismiss: () -> Unit,
    onSave: (PageSize, ExportFilter) -> Unit,
    onShare: (PageSize, ExportFilter) -> Unit,
) {
    val context = LocalContext.current
    var size by remember { mutableStateOf(Settings.pageSize(context)) }
    var filter by remember { mutableStateOf(ExportFilter.ASIS) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Palette.Card,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Exportar PDF", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(20.dp))

            SheetRow("Hoja") {
                Segmented(PageSize.entries, size, { it.label }, {
                    size = it
                    Settings.setPageSize(context, it)
                })
            }
            Spacer(Modifier.height(14.dp))
            SheetRow("Filtro") {
                Segmented(ExportFilter.entries, filter, { it.label }, { filter = it })
            }

            Spacer(Modifier.height(28.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = { onSave(size, filter) },
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(AppIcons.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Guardar")
                }
                Button(
                    onClick = { onShare(size, filter) },
                    modifier = Modifier.weight(1f).height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Ink),
                ) {
                    Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Compartir")
                }
            }
        }
    }
}

@Composable
private fun SheetRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, modifier = Modifier.weight(1f))
        content()
    }
}


/** Franja que recuerda que el PDF saldrá con marca de agua; tocarla la edita. */
@Composable
private fun WatermarkStrip(text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Palette.Accent.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Watermark, null, tint = Palette.Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text("Editar", style = MaterialTheme.typography.labelLarge, color = Palette.Accent)
    }
}
