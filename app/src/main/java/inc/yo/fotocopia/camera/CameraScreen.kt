package inc.yo.fotocopia.camera

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import inc.yo.fotocopia.processing.Corner
import inc.yo.fotocopia.processing.DocumentDetector
import inc.yo.fotocopia.processing.ImageFiles
import inc.yo.fotocopia.processing.Quad
import inc.yo.fotocopia.data.DocumentKind
import inc.yo.fotocopia.repository
import inc.yo.fotocopia.ui.AppIcons
import inc.yo.fotocopia.ui.ImportOverlay
import inc.yo.fotocopia.ui.Palette
import inc.yo.fotocopia.ui.rememberImageImport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors

@Composable
fun CameraScreen(documentId: Long, folderId: Long? = null, onPageCreated: (Long) -> Unit, onImported: (Long) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val repository = repository()
    val scope = rememberCoroutineScope()

    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
    }
    LaunchedEffect(Unit) { if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA) }

    var busy by remember { mutableStateOf(false) }
    var liveQuad by remember { mutableStateOf<Quad?>(null) }
    // Documento de identidad: guía con forma de tarjeta y detector para objetos pequeños.
    var isId by remember { mutableStateOf(false) }
    LaunchedEffect(documentId) {
        isId = documentId > 0 && repository.documentOnce(documentId)?.kind == DocumentKind.ID.name
    }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }

    fun importAndContinue(open: () -> InputStream, cleanup: () -> Unit = {}) {
        busy = true
        scope.launch {
            try {
                val original = withContext(Dispatchers.IO) { ImageFiles.importImage(context, open) }
                onPageCreated(repository.addPage(documentId, original, folderId, hint = liveQuad ?: if (isId) CARD_GUIDE else null))
            } catch (e: Exception) {
                Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                busy = false
            } finally {
                cleanup()
            }
        }
    }

    // Galería: varias imágenes a la vez, recortadas y filtradas automáticamente.
    val importer = rememberImageImport(documentId, onImported, folderId)

    val resolution = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()
    }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setResolutionSelector(resolution)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
    }
    LaunchedEffect(flashMode) { imageCapture.flashMode = flashMode }

    DisposableEffect(hasPermission) {
        if (!hasPermission) return@DisposableEffect onDispose {}
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().setResolutionSelector(resolution).build()
                .also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                android.util.Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                            )
                        )
                        .build()
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            // Marco estable: se suaviza el movimiento y se conserva unos cuadros si la detección falla.
            var misses = 0
            analysis.setAnalyzer(analysisExecutor) { proxy ->
                val found = try {
                    detectLive(proxy, if (isId) DocumentDetector.MIN_AREA_CARD else DocumentDetector.MIN_AREA_SHEET)
                } catch (e: Exception) {
                    null
                } finally {
                    proxy.close()
                }
                val previous = liveQuad
                liveQuad = when {
                    found == null -> if (++misses > MAX_MISSES) null else previous
                    previous == null || previous.distanceTo(found) > JUMP -> found.also { misses = 0 }
                    else -> previous.lerp(found, 0.45f).also { misses = 0 }
                }
            }
            provider.unbindAll()
            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, analysis)
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            if (providerFuture.isDone) providerFuture.get().unbindAll()
            analysisExecutor.shutdown()
        }
    }

    BackHandler(enabled = busy) {}

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .systemBarsPadding()
    ) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Cancelar", color = Color.White) }
            Spacer(Modifier.weight(1f))
            if (hasPermission) {
                TextButton(onClick = {
                    flashMode = when (flashMode) {
                        ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                        ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                        else -> ImageCapture.FLASH_MODE_AUTO
                    }
                }) {
                    val label = when (flashMode) {
                        ImageCapture.FLASH_MODE_AUTO -> "Auto"
                        ImageCapture.FLASH_MODE_ON -> "Sí"
                        else -> "No"
                    }
                    Text("Flash: $label", color = Color.White)
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (hasPermission) {
                Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f)) {
                    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                    Canvas(Modifier.fillMaxSize()) {
                        if (isId) {
                            // Guía de tarjeta: resaltada mientras busca, tenue cuando ya detectó.
                            val g = CARD_GUIDE
                            drawRoundRect(
                                color = Color.White.copy(alpha = if (liveQuad == null) 0.9f else 0.35f),
                                topLeft = Offset(g.tl.x * size.width, g.tl.y * size.height),
                                size = androidx.compose.ui.geometry.Size((g.tr.x - g.tl.x) * size.width, (g.bl.y - g.tl.y) * size.height),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()),
                                style = Stroke(
                                    width = 2.dp.toPx(),
                                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(24f, 14f)),
                                ),
                            )
                        }
                        val quad = liveQuad ?: return@Canvas
                        val path = Path().apply {
                            quad.corners.forEachIndexed { i, c ->
                                val p = Offset(c.x * size.width, c.y * size.height)
                                if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                            }
                            close()
                        }
                        drawPath(path, Palette.Accent.copy(alpha = 0.2f))
                        drawPath(path, Palette.Accent, style = Stroke(width = 3.dp.toPx()))
                    }
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Se necesita permiso de cámara", color = Color.White)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text("Permitir cámara")
                    }
                }
            }
            if (busy) CircularProgressIndicator()
            if (hasPermission && !busy) {
                val found = liveQuad != null
                Text(
                    when {
                        found && isId -> "Documento detectado · toma la foto"
                        found -> "Hoja detectada · toma la foto"
                        isId -> "Encuadra el documento dentro del marco"
                        else -> "Buscando la hoja… mejor sobre un fondo que contraste"
                    },
                    color = if (found) Color.White else Color(0xFFE0E0E0),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp)
                        .background(if (found) Palette.Accent else Color(0x99000000), androidx.compose.foundation.shape.RoundedCornerShape(50))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.width(72.dp).clickable(enabled = !busy && !importer.busy, onClick = importer::pick),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(AppIcons.Gallery, "Importar", tint = Color.White)
                Text("Importar", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }

            Box(
                Modifier
                    .size(72.dp)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(8.dp)
                    .background(if (hasPermission && !busy) Color.White else Color.Gray, CircleShape)
                    .clickable(enabled = hasPermission && !busy) {
                        busy = true
                        val temp = File.createTempFile("capture", ".jpg", context.cacheDir)
                        imageCapture.takePicture(
                            ImageCapture.OutputFileOptions.Builder(temp).build(),
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                    importAndContinue({ temp.inputStream() }, cleanup = { temp.delete() })
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    temp.delete()
                                    busy = false
                                    Toast.makeText(context, "No se pudo tomar la foto", Toast.LENGTH_LONG).show()
                                }
                            },
                        )
                    }
            )

            // Ocupa el mismo ancho que "Importar" para centrar el disparador.
            Spacer(Modifier.width(72.dp))
        }
    }
    ImportOverlay(importer)
}

/** Cuadros seguidos sin detectar antes de ocultar el marco (~0,5 s). */
private const val MAX_MISSES = 6

/**
 * Guía para tarjetas ID-1 (85,6 × 54 mm) en la vista 3:4 vertical: 86 % del ancho, centrada.
 * Alto normalizado = (0,86 / 1,586) / (4/3) ≈ 0,407. Si no se detecta el borde, se recorta por aquí.
 */
private val CARD_GUIDE = Quad(
    Corner(0.07f, 0.2967f), Corner(0.93f, 0.2967f), Corner(0.93f, 0.7033f), Corner(0.07f, 0.7033f),
)

/** Si el marco salta más que esto, es otra posición: se reemplaza sin suavizar. */
private const val JUMP = 0.12f

/** Detección en vivo sobre el canal de luminancia (Y) del cuadro de análisis. */
private fun detectLive(proxy: ImageProxy, minAreaRatio: Double): Quad? {
    val plane = proxy.planes[0]
    val width = proxy.width
    val height = proxy.height
    val buffer = plane.buffer
    val bytes = ByteArray(width * height)
    for (row in 0 until height) {
        buffer.position(row * plane.rowStride)
        buffer.get(bytes, row * width, width)
    }
    val gray = Mat(height, width, CvType.CV_8UC1).apply { put(0, 0, bytes) }
    val rotated = Mat()
    try {
        val code = when (proxy.imageInfo.rotationDegrees) {
            90 -> Core.ROTATE_90_CLOCKWISE
            180 -> Core.ROTATE_180
            270 -> Core.ROTATE_90_COUNTERCLOCKWISE
            else -> null
        }
        if (code != null) Core.rotate(gray, rotated, code) else gray.copyTo(rotated)
        return DocumentDetector.detectGray(rotated, minAreaRatio)
    } finally {
        gray.release()
        rotated.release()
    }
}
