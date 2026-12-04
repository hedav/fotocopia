package inc.yo.fotocopia.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import inc.yo.fotocopia.data.DocumentSummary
import inc.yo.fotocopia.repository
import inc.yo.fotocopia.ui.ImageImport
import inc.yo.fotocopia.ui.ImportOverlay
import inc.yo.fotocopia.ui.Palette
import inc.yo.fotocopia.ui.ScanBar
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(importer: ImageImport, onOpen: (Long) -> Unit, onCamera: () -> Unit) {
    val repository = repository()
    val scope = rememberCoroutineScope()
    val documents by repository.documents.collectAsState(initial = null)
    var toDelete by remember { mutableStateOf<DocumentSummary?>(null) }

    LaunchedEffect(Unit) { repository.deleteEmptyDocuments() }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Palette.Paper,
            bottomBar = { ScanBar(onImport = importer::pick, onCamera = onCamera, enabled = !importer.busy) },
        ) { padding ->
            val list = documents
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 20.dp, bottom = 8.dp)) {
                        Text("Fotocopia", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                        if (!list.isNullOrEmpty()) {
                            Text(
                                if (list.size == 1) "1 documento" else "${list.size} documentos",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Palette.Muted,
                            )
                        }
                    }
                }
                if (list != null && list.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "Toma una foto o importa imágenes.\nSe recortan a la hoja y quedan como escaneadas.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Palette.Muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 120.dp),
                        )
                    }
                }
                items(list.orEmpty(), key = { it.id }) { doc ->
                    DocumentTile(doc, onClick = { onOpen(doc.id) }, onLongClick = { toDelete = doc })
                }
            }
        }
        ImportOverlay(importer)
    }

    toDelete?.let { doc ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Eliminar documento") },
            text = { Text("¿Eliminar «${doc.name}» y todas sus páginas?") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { repository.deleteDocument(doc.id) }
                    toDelete = null
                }) { Text("Eliminar") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancelar") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentTile(doc: DocumentSummary, onClick: () -> Unit, onLongClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        AsyncImage(
            model = doc.thumbPath?.let(::File),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.77f)
                .clip(shape)
                .background(Palette.Card)
                .border(1.dp, Palette.Line, shape),
        )
        Spacer(Modifier.height(8.dp))
        Text(doc.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${if (doc.pageCount == 1) "1 pág" else "${doc.pageCount} págs"} · " +
                SimpleDateFormat("d MMM", Locale("es")).format(Date(doc.updatedAt)),
            style = MaterialTheme.typography.bodySmall,
            color = Palette.Muted,
        )
    }
}
