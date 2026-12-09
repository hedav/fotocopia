package inc.yo.fotocopia.document

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import inc.yo.fotocopia.data.Exporter
import inc.yo.fotocopia.data.PageEntity
import inc.yo.fotocopia.data.PageSize
import inc.yo.fotocopia.ui.Palette
import inc.yo.fotocopia.ui.Segmented
import java.io.File

private val Scales = listOf(1f, 1.5f, 2f)
private val SideNames = listOf("Frente", "Reverso")

/**
 * Vista previa fiel del PDF de un documento de identidad: la hoja con frente y reverso
 * en la misma posición y tamaño que tendrán al imprimir.
 */
@Composable
fun IdSheet(
    pages: List<PageEntity>,
    scale: Float,
    pageSize: PageSize,
    onScale: (Float) -> Unit,
    onOpen: (Long) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Tamaño", style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, modifier = Modifier.weight(1f))
            Segmented(Scales, Scales.minBy { kotlin.math.abs(it - scale) }, ::scaleLabel, onScale)
        }
        Spacer(Modifier.height(20.dp))

        val sheetShape = RoundedCornerShape(4.dp)
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .aspectRatio(pageSize.widthPt / pageSize.heightPt.toFloat())
                .shadow(8.dp, sheetShape)
                .clip(sheetShape)
                .background(Palette.Card),
        ) {
            val ptToDp = maxWidth / pageSize.widthPt.toFloat()
            Exporter.idCardSlots(pageSize, scale).forEachIndexed { index, slot ->
                val page = pages.getOrNull(index)
                val isNext = page == null && index == pages.size
                Box(
                    Modifier
                        .offset(ptToDp * slot.left, ptToDp * slot.top)
                        .size(ptToDp * slot.width(), ptToDp * slot.height())
                        .clip(RoundedCornerShape(ptToDp * 8f))
                        .then(if (page != null) Modifier.clickable { onOpen(page.id) } else Modifier)
                        .then(if (page == null) Modifier.dashedBorder(if (isNext) Palette.Ink else Palette.Line) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    if (page != null) {
                        AsyncImage(
                            model = File(page.processedPath ?: page.originalPath),
                            contentDescription = SideNames[index],
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            SideNames[index],
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isNext) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isNext) Palette.Ink else Palette.Muted,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Text(
            when (pages.size) {
                0 -> "Toma una foto del frente con la cámara, o importa frente y reverso a la vez."
                1 -> "Ahora el reverso."
                else -> "Listo. Toca una cara para recortarla, girarla o cambiar el filtro."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Muted,
            textAlign = TextAlign.Center,
        )
    }
}

private fun scaleLabel(scale: Float) = if (scale == 1f) "Real" else "${(scale * 100).toInt()} %"

private fun Modifier.dashedBorder(color: androidx.compose.ui.graphics.Color) = drawBehind {
    val stroke = 1.5.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(8.dp.toPx()),
        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
    )
}
