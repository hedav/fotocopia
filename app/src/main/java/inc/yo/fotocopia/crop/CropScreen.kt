package inc.yo.fotocopia.crop

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import inc.yo.fotocopia.processing.Corner
import inc.yo.fotocopia.processing.DocumentDetector
import inc.yo.fotocopia.processing.ImageFiles
import inc.yo.fotocopia.processing.Quad
import inc.yo.fotocopia.repository
import inc.yo.fotocopia.ui.Palette
import inc.yo.fotocopia.ui.Segmented
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

private const val MAGNIFIER_ZOOM = 2.5f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropScreen(pageId: Long, onConfirm: () -> Unit, onBack: () -> Unit) {
    val repository = repository()
    val scope = rememberCoroutineScope()

    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var quad by remember { mutableStateOf(Quad.FULL) }
    var detected by remember { mutableStateOf(Quad.FULL) }
    var isNewPage by remember { mutableStateOf(false) }

    LaunchedEffect(pageId) {
        val page = repository.page(pageId) ?: return@LaunchedEffect onBack()
        isNewPage = page.processedPath == null
        quad = Quad.parse(page.corners)
        val bitmap = withContext(Dispatchers.IO) { ImageFiles.load(page.originalPath, 1600) }
        detected = withContext(Dispatchers.Default) { DocumentDetector.detect(bitmap) } ?: Quad.FULL
        image = bitmap.asImageBitmap()
    }

    // Cancelar un escaneo nuevo descarta la foto.
    fun cancel() {
        scope.launch {
            if (isNewPage) repository.deletePage(pageId)
            onBack()
        }
    }
    BackHandler { cancel() }

    Scaffold(
        containerColor = Palette.Darkroom,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Palette.Darkroom,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                title = { Text("Ajustar a la hoja") },
                navigationIcon = {
                    IconButton(onClick = ::cancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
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
                Segmented(
                    options = listOf("Auto", "Completa"),
                    selected = when (quad) {
                        detected -> "Auto"
                        Quad.FULL -> "Completa"
                        else -> ""
                    },
                    label = { it },
                    onSelect = { quad = if (it == "Auto") detected else Quad.FULL },
                    dark = true,
                )
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Palette.Ink),
                    enabled = image != null,
                    onClick = {
                        scope.launch {
                            repository.updateCorners(pageId, quad)
                            onConfirm()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(50.dp),
                ) { Text("Continuar") }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Palette.Darkroom),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = image
            if (bitmap == null) {
                CircularProgressIndicator(color = Color.White)
            } else {
                CornerEditor(bitmap, quad, onChange = { quad = it })
            }
        }
    }
}

@Composable
private fun CornerEditor(image: ImageBitmap, quad: Quad, onChange: (Quad) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(28.dp)) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val scale = min(boxW / image.width, boxH / image.height)
        val drawW = image.width * scale
        val drawH = image.height * scale
        val left = (boxW - drawW) / 2f
        val top = (boxH - drawH) / 2f

        var active by remember { mutableIntStateOf(-1) }
        var current by remember { mutableStateOf(quad) }
        current = quad

        fun toScreen(c: Corner) = Offset(left + c.x * drawW, top + c.y * drawH)

        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(drawW, drawH, left, top) {
                    val touchRadius = 48.dp.toPx()
                    detectDragGestures(
                        onDragStart = { start ->
                            val nearest = current.corners
                                .mapIndexed { i, c -> i to (toScreen(c) - start).getDistance() }
                                .minBy { it.second }
                            active = if (nearest.second <= touchRadius) nearest.first else -1
                        },
                        onDragEnd = { active = -1 },
                        onDragCancel = { active = -1 },
                        onDrag = { change, drag ->
                            if (active < 0) return@detectDragGestures
                            change.consume()
                            val c = current.corners[active]
                            val moved = Corner(
                                (c.x + drag.x / drawW).coerceIn(0f, 1f),
                                (c.y + drag.y / drawH).coerceIn(0f, 1f),
                            )
                            current = current.with(active, moved)
                            onChange(current)
                        },
                    )
                }
        ) {
            drawImage(
                image,
                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt()),
            )

            val points = quad.corners.map(::toScreen)
            val outline = Path().apply {
                points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
                close()
            }
            drawPath(outline, Palette.Accent.copy(alpha = 0.15f))
            drawPath(outline, Palette.Accent, style = Stroke(width = 2.dp.toPx()))
            points.forEachIndexed { i, p ->
                drawCircle(Color.White, radius = 12.dp.toPx(), center = p)
                drawCircle(
                    if (i == active) Color.White else Palette.Accent,
                    radius = 12.dp.toPx(),
                    center = p,
                    style = Stroke(width = 3.dp.toPx()),
                )
            }

            // Lupa: se muestra en la esquina opuesta al dedo para no taparla.
            if (active >= 0) {
                val corner = quad.corners[active]
                val radius = 56.dp.toPx()
                val center = Offset(
                    if (corner.x < 0.5f) size.width - radius else radius,
                    radius,
                )
                val srcHalf = radius / scale / MAGNIFIER_ZOOM
                val zoom = radius / srcHalf
                val srcX = corner.x * image.width
                val srcY = corner.y * image.height
                // El área de origen se recorta a los límites de la imagen (cerca de los bordes).
                val srcL = (srcX - srcHalf).coerceAtLeast(0f)
                val srcT = (srcY - srcHalf).coerceAtLeast(0f)
                val srcR = (srcX + srcHalf).coerceAtMost(image.width.toFloat())
                val srcB = (srcY + srcHalf).coerceAtMost(image.height.toFloat())
                val circle = Path().apply { addOval(Rect(center, radius)) }
                clipPath(circle) {
                    drawRect(Color.Black, topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2))
                    if (srcR - srcL >= 1f && srcB - srcT >= 1f) {
                        drawImage(
                            image,
                            srcOffset = IntOffset(srcL.toInt(), srcT.toInt()),
                            srcSize = IntSize((srcR - srcL).toInt(), (srcB - srcT).toInt()),
                            dstOffset = IntOffset(
                                (center.x + (srcL - srcX) * zoom).roundToInt(),
                                (center.y + (srcT - srcY) * zoom).roundToInt(),
                            ),
                            dstSize = IntSize(((srcR - srcL) * zoom).roundToInt(), ((srcB - srcT) * zoom).roundToInt()),
                        )
                    }
                }
                drawCircle(Color.White, radius = radius, center = center, style = Stroke(width = 2.dp.toPx()))
                drawLine(Palette.Accent, center - Offset(10f, 0f), center + Offset(10f, 0f), strokeWidth = 2f)
                drawLine(Palette.Accent, center - Offset(0f, 10f), center + Offset(0f, 10f), strokeWidth = 2f)
            }
        }
    }
}
