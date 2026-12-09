package inc.yo.fotocopia.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import inc.yo.fotocopia.repository
import kotlinx.coroutines.launch

/** Barra inferior tipo escáner: acción a la izquierda, cámara grande al centro, acción a la derecha. */
@Composable
fun ScanBar(
    onImport: () -> Unit,
    onCamera: () -> Unit,
    enabled: Boolean = true,
    trailing: @Composable () -> Unit = { Spacer(Modifier.width(72.dp)) },
) {
    Column(Modifier.background(Palette.Paper).navigationBarsPadding()) {
        HorizontalDivider(color = Palette.Line)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarAction(AppIcons.Gallery, "Importar", enabled, onImport)
            Box(
                Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(if (enabled) Palette.Ink else Palette.Muted)
                    .clickable(enabled = enabled, onClick = onCamera),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.Camera, "Cámara", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            trailing()
        }
    }
}

@Composable
fun BarAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val tint = if (enabled) Palette.Ink else Palette.Muted.copy(alpha = 0.5f)
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}

/** Control segmentado minimalista (p. ej. Color | B/N). */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, dark: Boolean = false) {
    val track = if (dark) Color(0xFF2A2A2A) else Palette.Chip
    val on = if (dark) Color.White else Palette.Ink
    val onText = if (dark) Palette.Ink else Color.White
    val offText = if (dark) Color(0xFFBDBDBD) else Palette.Muted
    Row(Modifier.clip(RoundedCornerShape(50)).background(track).padding(3.dp)) {
        options.forEach { option ->
            val isOn = option == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isOn) on else Color.Transparent)
                    .clickable { onSelect(option) }
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(option), style = MaterialTheme.typography.labelLarge, color = if (isOn) onText else offText)
            }
        }
    }
}

/** Estado de una importación de varias imágenes. */
class ImageImport internal constructor() {
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        internal set
    internal var pickAction: () -> Unit = {}
    internal var runAction: (List<Uri>) -> Unit = {}

    val busy get() = progress != null

    /** Abre el selector de fotos (varias a la vez). */
    fun pick() = pickAction()

    /** Importa directamente [uris] (p. ej. imágenes compartidas desde otra app). */
    fun run(uris: List<Uri>) = runAction(uris)
}

/**
 * Selector de galería de varias imágenes: al elegir, las recorta a la hoja, aplica el filtro
 * y llama a [onDone] con el documento. [documentId] <= 0 crea un documento nuevo.
 */
@Composable
fun rememberImageImport(documentId: Long, onDone: (Long) -> Unit, folderId: Long? = null): ImageImport {
    val context = LocalContext.current
    val repository = repository()
    val scope = rememberCoroutineScope()
    val state = remember { ImageImport() }

    state.runAction = { uris ->
        if (uris.isNotEmpty() && !state.busy) {
            state.progress = 0 to uris.size
            scope.launch {
                try {
                    val result = repository.importImages(documentId, uris, folderId) { done, total -> state.progress = done to total }
                    if (result.failed > 0) {
                        Toast.makeText(context, "${result.failed} imagen(es) no se pudieron leer", Toast.LENGTH_LONG).show()
                    }
                    if (result.imported > 0) onDone(result.documentId)
                } finally {
                    state.progress = null
                }
            }
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) {
        state.run(it)
    }
    state.pickAction = { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    return state
}

/** Capa de progreso a pantalla completa mientras se importa. */
@Composable
fun ImportOverlay(state: ImageImport) {
    val (done, total) = state.progress ?: return
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Palette.Card)
                .padding(24.dp)
                .fillMaxWidth(),
        ) {
            Text("Escaneando", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Página ${minOf(done + 1, total)} de $total",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
            )
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { if (total == 0) 0f else done / total.toFloat() },
                modifier = Modifier.fillMaxWidth(),
                color = Palette.Ink,
                trackColor = Palette.Chip,
            )
        }
    }
}
