package inc.yo.fotocopia.document

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import inc.yo.fotocopia.data.Exporter
import inc.yo.fotocopia.ui.Palette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Textos sugeridos; lo que va entre [corchetes] lo completa el usuario. */
private val Suggestions = listOf(
    "Copia exclusiva para [trámite] ante [entidad]",
    "Válida solo para [uso] — [fecha]",
    "Entregada a [persona o empresa] el [fecha]",
    "Solo para verificar identidad — [entidad]",
    "Copia sin validez para otros fines",
    "Confidencial",
    "Borrador",
)
private const val OWN_TEXT = ""
private val Placeholder = Regex("\\[([^\\]]+)]")

/**
 * Panel para crear la marca de agua del documento: elegir una sugerencia, completar sus
 * espacios en blanco (o escribir un texto propio) y ver cómo queda antes de aplicarla.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WatermarkSheet(current: String?, onDismiss: () -> Unit, onApply: (String?) -> Unit) {
    val today = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date()) }
    // Si ya hay marca, se abre en "texto propio" con ese texto para editarlo.
    var template by remember { mutableStateOf(if (current == null) Suggestions.first() else OWN_TEXT) }
    var ownText by remember { mutableStateOf(current.orEmpty()) }
    val values = remember { mutableStateMapOf<String, String>() }

    val fields = Placeholder.findAll(template).map { it.groupValues[1] }.distinct().toList()
    val result = if (template == OWN_TEXT) ownText.trim() else Placeholder.replace(template) { match ->
        values[match.groupValues[1]]?.trim()?.ifBlank { null } ?: "____"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Palette.Card,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Text("Marca de agua", style = MaterialTheme.typography.titleLarge)
            Text(
                "Protege tus copias: indica para qué y para quién son.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
            )

            Spacer(Modifier.height(18.dp))
            Text("Sugerencias", style = MaterialTheme.typography.labelLarge, color = Palette.Muted)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Suggestions.forEach { s ->
                    Chip(Placeholder.replace(s, "___"), selected = template == s) {
                        template = s
                        // La fecha se propone con la de hoy.
                        Placeholder.findAll(s).map { it.groupValues[1] }
                            .filter { it.contains("fecha") && values[it].isNullOrBlank() }
                            .forEach { values[it] = today }
                    }
                }
                Chip("✎ Mi propio texto", selected = template == OWN_TEXT) { template = OWN_TEXT }
            }

            Spacer(Modifier.height(16.dp))
            if (template == OWN_TEXT) {
                OutlinedTextField(
                    value = ownText,
                    onValueChange = { ownText = it },
                    label = { Text("Texto de la marca") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                fields.forEach { field ->
                    OutlinedTextField(
                        value = values[field].orEmpty(),
                        onValueChange = { values[field] = it },
                        label = { Text(field.replaceFirstChar { it.uppercase() }) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text("Así se verá", style = MaterialTheme.typography.labelLarge, color = Palette.Muted)
            Spacer(Modifier.height(8.dp))
            val previewShape = RoundedCornerShape(8.dp)
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(previewShape)
                    .background(androidx.compose.ui.graphics.Color.White)
                    .border(1.dp, Palette.Line, previewShape),
            ) {
                // Renglones de un documento falso, para dar contexto.
                val pad = 18.dp.toPx()
                repeat(7) { i ->
                    drawRect(
                        Palette.Chip,
                        topLeft = androidx.compose.ui.geometry.Offset(pad, pad + i * 17.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(if (i % 3 == 2) size.width * 0.5f else size.width - pad * 2, 6.dp.toPx()),
                    )
                }
                if (result.isNotBlank()) drawIntoCanvas {
                    Exporter.drawWatermark(it.nativeCanvas, size.width, size.height, result, textSize = 12.dp.toPx())
                }
            }

            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (current != null) {
                    OutlinedButton(onClick = { onApply(null) }, modifier = Modifier.weight(1f).height(52.dp)) {
                        Text("Quitar")
                    }
                }
                Button(
                    onClick = { onApply(result) },
                    enabled = result.isNotBlank() && "____" !in result,
                    modifier = Modifier.weight(1f).height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Ink),
                ) { Text("Aplicar") }
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) androidx.compose.ui.graphics.Color.White else Palette.Ink,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Palette.Ink else Palette.Chip)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}
