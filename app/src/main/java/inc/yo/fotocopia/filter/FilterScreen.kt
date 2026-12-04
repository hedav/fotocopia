package inc.yo.fotocopia.filter

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import inc.yo.fotocopia.Settings
import inc.yo.fotocopia.data.Exporter
import inc.yo.fotocopia.processing.ImageFiles
import inc.yo.fotocopia.processing.Quad
import inc.yo.fotocopia.processing.ScanMode
import inc.yo.fotocopia.processing.ScanPipeline
import inc.yo.fotocopia.repository
import inc.yo.fotocopia.ui.AppIcons
import inc.yo.fotocopia.ui.Palette
import inc.yo.fotocopia.ui.Segmented
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Vista de una página escaneada: elegir filtro (Color / B/N), intensidad y giro.
 * [isNew] = viene de la cámara: ofrece "Otra página" para seguir escaneando.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterScreen(
    pageId: Long,
    isNew: Boolean,
    onDone: (documentId: Long, addAnother: Boolean) -> Unit,
    onCrop: () -> Unit,
    onDeleted: (documentId: Long) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val repository = repository()
    val scope = rememberCoroutineScope()

    var documentId by remember { mutableLongStateOf(0L) }
    var position by remember { mutableIntStateOf(0) }
    var warped by remember { mutableStateOf<Bitmap?>(null) }
    var rotated by remember { mutableStateOf<Bitmap?>(null) }
    var filtered by remember { mutableStateOf<Bitmap?>(null) }
    var rotation by remember { mutableIntStateOf(0) }
    var mode by remember { mutableStateOf(ScanMode.COLOR) }
    var intensity by remember { mutableFloatStateOf(ScanPipeline.DEFAULT_INTENSITY) }
    var showOriginal by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(pageId) {
        val page = repository.page(pageId) ?: return@LaunchedEffect onBack()
        documentId = page.documentId
        position = page.position
        rotation = page.rotation
        intensity = page.intensity
        mode = ScanMode.parse(page.mode)
        warped = withContext(Dispatchers.Default) {
            val original = ImageFiles.load(page.originalPath, 2400)
            ScanPipeline.warp(original, Quad.parse(page.corners)).also { original.recycle() }
        }
    }
    LaunchedEffect(warped, rotation) {
        val source = warped ?: return@LaunchedEffect
        rotated = withContext(Dispatchers.Default) { ScanPipeline.rotate(source, rotation) }
    }
    LaunchedEffect(rotated, intensity, mode) {
        val source = rotated ?: return@LaunchedEffect
        working = true
        delay(120) // espera a que el deslizador se detenga
        filtered = withContext(Dispatchers.Default) { ScanPipeline.scan(source, mode, intensity) }
        working = false
    }

    fun save(addAnother: Boolean) {
        val result = filtered ?: return
        saving = true
        Settings.setMode(context, mode)
        scope.launch {
            repository.saveProcessed(pageId, rotation, intensity, mode, result)
            onDone(documentId, addAnother)
        }
    }

    fun shareJpg() {
        val result = filtered ?: return
        scope.launch {
            try {
                repository.saveProcessed(pageId, rotation, intensity, mode, result)
                val page = repository.page(pageId) ?: return@launch
                val name = repository.document(documentId).first()?.name ?: "Escaneo"
                Exporter.share(context, Exporter.buildJpg(context, repository, name, page), "image/jpeg")
            } catch (e: Exception) {
                Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    Scaffold(
        containerColor = Palette.Darkroom,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Palette.Darkroom,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                title = { Text(if (isNew) "Escaneo" else "Página ${position + 1}") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
                },
                actions = {
                    IconButton(onClick = { rotation = (rotation + 270) % 360 }) { Icon(AppIcons.RotateLeft, "Girar a la izquierda") }
                    IconButton(onClick = { rotation = (rotation + 90) % 360 }) { Icon(AppIcons.RotateRight, "Girar a la derecha") }
                    IconButton(onClick = onCrop) { Icon(AppIcons.Crop, "Recortar") }
                    if (!isNew) {
                        IconButton(onClick = ::shareJpg, enabled = filtered != null) { Icon(Icons.Default.Share, "Compartir imagen") }
                    }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Eliminar") }
                },
            )
        },
        bottomBar = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Palette.Darkroom)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Segmented(ScanMode.entries, mode, { it.label }, { mode = it }, dark = true)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Claro", style = MaterialTheme.typography.labelMedium, color = Color(0xFF9E9E9E))
                    Slider(
                        value = intensity,
                        onValueChange = { intensity = it },
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color(0xFF3A3A3A),
                        ),
                    )
                    Text("Contraste", style = MaterialTheme.typography.labelMedium, color = Color(0xFF9E9E9E))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val ready = filtered != null && !saving
                    if (isNew) {
                        OutlinedButton(
                            onClick = { save(addAnother = true) },
                            enabled = ready,
                            modifier = Modifier.weight(1f).height(50.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        ) { Text("Otra página") }
                    }
                    Button(
                        onClick = { save(addAnother = false) },
                        enabled = ready,
                        modifier = Modifier.weight(1f).height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Palette.Ink),
                    ) { Text("Listo") }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(16.dp)
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        showOriginal = true
                        tryAwaitRelease()
                        showOriginal = false
                    })
                },
            contentAlignment = Alignment.Center,
        ) {
            val shown = if (showOriginal) rotated else filtered ?: rotated
            shown?.let {
                Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            if (working || saving) CircularProgressIndicator(color = Color.White)
            if (showOriginal) {
                Text(
                    "Original",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.align(Alignment.TopCenter).background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Eliminar página") },
            text = { Text("Se borrará esta página del documento.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        repository.deletePage(pageId)
                        onDeleted(documentId)
                    }
                }) { Text("Eliminar") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}
