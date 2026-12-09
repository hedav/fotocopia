package inc.yo.fotocopia.library

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import inc.yo.fotocopia.Settings
import inc.yo.fotocopia.data.DocumentKind
import inc.yo.fotocopia.data.DocumentSummary
import inc.yo.fotocopia.data.Exporter
import inc.yo.fotocopia.repository
import inc.yo.fotocopia.ui.AppIcons
import inc.yo.fotocopia.ui.ImageImport
import inc.yo.fotocopia.ui.ImportOverlay
import inc.yo.fotocopia.ui.Palette
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val Spanish = Locale("es")

@Composable
fun LibraryScreen(importer: ImageImport, onOpen: (Long) -> Unit, onCamera: () -> Unit, onNewId: () -> Unit) {
    val context = LocalContext.current
    val repository = repository()
    val scope = rememberCoroutineScope()
    val documents by repository.documents.collectAsState(initial = null)

    var fabOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<DocumentSummary?>(null) }
    var toRename by remember { mutableStateOf<DocumentSummary?>(null) }

    LaunchedEffect(Unit) { repository.deleteEmptyDocuments() }

    fun share(doc: DocumentSummary) {
        busy = true
        scope.launch {
            try {
                val document = repository.documentOnce(doc.id) ?: return@launch
                val pages = repository.pagesOnce(doc.id)
                val file = Exporter.buildDocumentPdf(context, repository, document, pages, Settings.pageSize(context))
                Exporter.share(context, file, "application/pdf")
            } catch (e: Exception) {
                Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Palette.Paper)) {
        val list = documents
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Header(count = list?.size) }

            if (list != null && list.isEmpty()) {
                item { EmptyState() }
            }

            groupByDate(list.orEmpty()).forEach { (section, docs) ->
                item(key = "h-$section") {
                    Text(
                        section.uppercase(Spanish),
                        style = MaterialTheme.typography.labelMedium,
                        color = Palette.Muted,
                        modifier = Modifier.padding(top = 14.dp, bottom = 2.dp, start = 4.dp),
                    )
                }
                items(docs, key = { it.id }) { doc ->
                    DocumentRow(
                        doc = doc,
                        onOpen = { onOpen(doc.id) },
                        onShare = { share(doc) },
                        onRename = { toRename = doc },
                        onDelete = { toDelete = doc },
                    )
                }
            }
        }

        if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Palette.Ink)

        NewScanFab(
            open = fabOpen,
            enabled = !importer.busy,
            onToggle = { fabOpen = !fabOpen },
            onCamera = { fabOpen = false; onCamera() },
            onImport = { fabOpen = false; importer.pick() },
            onNewId = { fabOpen = false; onNewId() },
        )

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

    toRename?.let { doc ->
        var text by remember(doc.id) { mutableStateOf(doc.name) }
        AlertDialog(
            onDismissRequest = { toRename = null },
            title = { Text("Nombre") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    scope.launch { repository.rename(doc.id, text) }
                    toRename = null
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { toRename = null }) { Text("Cancelar") } },
        )
    }
}

/** Marca pequeña + título grande: deja claro que es el inicio, no un documento. */
@Composable
private fun Header(count: Int?) {
    Column(Modifier.statusBarsPadding().padding(top = 20.dp, bottom = 10.dp, start = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(Palette.Ink),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(10.dp, 13.dp)) { drawRect(Color.White) }
            }
            Spacer(Modifier.width(8.dp))
            Text("Fotocopia", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(22.dp))
        Text(
            "Tus documentos",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
        )
        if (count != null && count > 0) {
            Text(
                if (count == 1) "1 documento escaneado" else "$count documentos escaneados",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentRow(
    doc: DocumentSummary,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Palette.Card)
            .border(1.dp, Palette.Line, shape)
            .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumb = RoundedCornerShape(6.dp)
        AsyncImage(
            model = doc.thumbPath?.let(::File),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier
                .size(50.dp, 64.dp)
                .clip(thumb)
                .background(Palette.Paper)
                .border(1.dp, Palette.Line, thumb),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                doc.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(
                    when {
                        doc.kind == DocumentKind.ID.name -> "Identidad"
                        doc.pageCount == 1 -> "1 pág"
                        else -> "${doc.pageCount} págs"
                    }
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    SimpleDateFormat("d MMM · HH:mm", Spanish).format(Date(doc.updatedAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Muted,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Opciones", tint = Palette.Muted) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                MenuItem(Icons.Default.Share, "Compartir PDF") { menu = false; onShare() }
                MenuItem(Icons.Default.Edit, "Renombrar") { menu = false; onRename() }
                MenuItem(Icons.Default.Delete, "Eliminar") { menu = false; onDelete() }
            }
        }
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, null, Modifier.size(20.dp)) },
        onClick = onClick,
    )
}

@Composable
private fun Pill(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = Palette.Ink,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Palette.Chip)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Botón + que despliega Cámara / Importar fotos. */
@Composable
private fun NewScanFab(
    open: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    onCamera: () -> Unit,
    onImport: () -> Unit,
    onNewId: () -> Unit,
) {
    val angle by animateFloatAsState(if (open) 45f else 0f, label = "fab")
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Palette.Paper.copy(alpha = 0.85f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onToggle),
            )
        }
        Column(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 22.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.End,
        ) {
            AnimatedVisibility(
                open,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
            ) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FabOption(AppIcons.IdCard, "Documento de identidad", "Frente y reverso en una hoja", onNewId)
                    FabOption(AppIcons.Camera, "Cámara", "Escanear una hoja", onCamera)
                    FabOption(AppIcons.Gallery, "Importar fotos", "Varias a la vez", onImport)
                    Spacer(Modifier.height(4.dp))
                }
            }
            Box(
                Modifier
                    .size(64.dp)
                    .shadow(10.dp, CircleShape)
                    .clip(CircleShape)
                    .background(if (enabled) Palette.Ink else Palette.Muted)
                    .clickable(enabled = enabled, onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Add, "Nuevo escaneo", tint = Color.White, modifier = Modifier.size(30.dp).rotate(angle))
            }
        }
    }
}

@Composable
private fun FabOption(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .shadow(6.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(Palette.Card)
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Palette.Ink),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
    }
}

/** Ilustración simple: dos hojas apiladas, una inclinada. */
@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxWidth().padding(top = 70.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(150.dp, 130.dp)) {
            rotate(-8f, pivot = Offset(size.width * 0.42f, size.height * 0.55f)) {
                sheet(Offset(size.width * 0.18f, size.height * 0.12f), lines = false)
            }
            rotate(6f, pivot = Offset(size.width * 0.58f, size.height * 0.5f)) {
                sheet(Offset(size.width * 0.34f, size.height * 0.04f), lines = true)
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("Nada escaneado todavía", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Toca + para usar la cámara o importar fotos.\nQuedan recortadas a la hoja, como de escáner.",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Muted,
            textAlign = TextAlign.Center,
        )
    }
}

private fun DrawScope.sheet(topLeft: Offset, lines: Boolean) {
    val w = 72.dp.toPx()
    val h = 94.dp.toPx()
    val r = CornerRadius(6.dp.toPx())
    drawRoundRect(Color.White, topLeft, Size(w, h), r)
    drawRoundRect(Palette.Line, topLeft, Size(w, h), r, style = Stroke(1.5.dp.toPx()))
    if (!lines) return
    val pad = 12.dp.toPx()
    drawRoundRect(Palette.Ink, topLeft + Offset(pad, pad), Size(w * 0.45f, 6.dp.toPx()), CornerRadius(3.dp.toPx()))
    repeat(5) { i ->
        val y = pad + 18.dp.toPx() + i * 11.dp.toPx()
        val lw = if (i == 4) w * 0.4f else w - pad * 2
        drawRoundRect(Palette.Chip, topLeft + Offset(pad, y), Size(lw, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
    }
}

/** Agrupa por "Hoy", "Últimos 7 días" y "Anteriores", conservando el orden. */
private fun groupByDate(docs: List<DocumentSummary>): List<Pair<String, List<DocumentSummary>>> {
    val startOfToday = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val weekAgo = startOfToday - 6L * 24 * 60 * 60 * 1000
    return docs.groupBy {
        when {
            it.updatedAt >= startOfToday -> "Hoy"
            it.updatedAt >= weekAgo -> "Últimos 7 días"
            else -> "Anteriores"
        }
    }.toList()
}
