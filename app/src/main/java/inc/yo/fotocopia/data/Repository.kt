package inc.yo.fotocopia.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import inc.yo.fotocopia.Settings
import inc.yo.fotocopia.processing.DocumentDetector
import inc.yo.fotocopia.processing.ImageFiles
import inc.yo.fotocopia.processing.Quad
import inc.yo.fotocopia.processing.ScanMode
import inc.yo.fotocopia.processing.ScanPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Resultado de importar varias imágenes. */
data class ImportResult(val documentId: Long, val imported: Int, val failed: Int)

class Repository(private val context: Context, private val dao: ScanDao) {

    /** Documentos de una carpeta; null = los sueltos del inicio. */
    fun documents(folderId: Long?) = dao.documents(folderId)

    val folders = dao.folders()

    fun folder(id: Long) = dao.folder(id)

    suspend fun createFolder(name: String): Long =
        dao.insertFolder(FolderEntity(name = name.trim(), createdAt = System.currentTimeMillis()))

    suspend fun renameFolder(id: Long, name: String) = dao.renameFolder(id, name.trim())

    suspend fun deleteFolder(id: Long) = dao.deleteFolder(id)

    suspend fun moveDocument(documentId: Long, folderId: Long?) = dao.moveDocument(documentId, folderId)

    fun document(id: Long) = dao.document(id)

    fun pages(documentId: Long) = dao.pages(documentId)

    suspend fun pagesOnce(documentId: Long) = dao.pagesOnce(documentId)

    suspend fun page(id: Long) = dao.page(id)

    suspend fun documentOnce(id: Long) = dao.documentOnce(id)

    /** Guarda la marca de agua del documento (vacía = quitarla). */
    suspend fun setWatermark(documentId: Long, text: String?) =
        dao.setWatermark(documentId, text?.trim()?.ifBlank { null }, System.currentTimeMillis())

    /** Crea un documento vacío (p. ej. un documento de identidad que se llenará lado por lado). */
    suspend fun createDocument(kind: DocumentKind, folderId: Long? = null): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val prefix = if (kind == DocumentKind.ID) "Documento de identidad" else "Escaneo"
        dao.insertDocument(DocumentEntity(name = defaultName(now, prefix), createdAt = now, updatedAt = now, kind = kind.name, folderId = folderId))
    }

    /**
     * Agrega una foto como nueva página. Si [documentId] no existe (<= 0) crea un documento nuevo.
     * Devuelve el id de la página, con las esquinas ya detectadas automáticamente.
     */
    suspend fun addPage(documentId: Long, original: File, folderId: Long? = null, hint: Quad? = null): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val docId = if (documentId > 0) documentId
        else dao.insertDocument(DocumentEntity(name = defaultName(now), createdAt = now, updatedAt = now, folderId = folderId))

        val preview = ImageFiles.load(original.path, 1000)
        // Si la foto final no deja ver la hoja, se usa el marco que se veía en la cámara.
        val isId = dao.documentOnce(docId)?.kind == DocumentKind.ID.name
        // Tarjetas (DNI, cédula): ocupan poco del encuadre.
        val minArea = if (isId) DocumentDetector.MIN_AREA_CARD else DocumentDetector.MIN_AREA_SHEET
        // Si la foto final no deja ver el borde, se usa el marco de la cámara (o la guía de tarjeta).
        val quad = DocumentDetector.detect(preview, minArea) ?: hint ?: Quad.FULL
        // Documento de identidad: si la tarjeta quedó vertical en la foto, se gira a horizontal.
        val rotation = if (isId && quad.isPortrait(preview.width, preview.height)) 90 else 0
        preview.recycle()

        dao.insertPage(
            PageEntity(
                documentId = docId,
                position = dao.maxPosition(docId) + 1,
                originalPath = original.path,
                corners = quad.serialize(),
                rotation = rotation,
                intensity = ScanPipeline.DEFAULT_INTENSITY,
                processedPath = null,
                mode = Settings.mode(context).name,
            )
        ).also { dao.touch(docId, now) }
    }

    /**
     * Importa varias imágenes de una vez: cada una se recorta a la hoja detectada y se le aplica
     * el filtro del último modo usado. [onProgress] recibe (hechas, total).
     */
    suspend fun importImages(
        documentId: Long,
        uris: List<Uri>,
        folderId: Long? = null,
        onProgress: (Int, Int) -> Unit,
    ): ImportResult = withContext(Dispatchers.IO) {
        var docId = documentId
        var failed = 0
        // Un documento de identidad solo tiene frente y reverso.
        val uris = if (documentId > 0 && dao.documentOnce(documentId)?.kind == DocumentKind.ID.name) {
            uris.take((ID_SIDES - dao.pageCount(documentId)).coerceAtLeast(0))
        } else uris
        uris.forEachIndexed { index, uri ->
            withContext(Dispatchers.Main) { onProgress(index, uris.size) }
            try {
                val original = ImageFiles.importImage(context) {
                    context.contentResolver.openInputStream(uri) ?: error("No se pudo abrir la imagen")
                }
                val pageId = addPage(docId, original, folderId)
                val page = dao.page(pageId)!!
                docId = page.documentId
                val result = renderPage(page)
                saveProcessed(pageId, page.rotation, page.intensity, ScanMode.parse(page.mode), result)
                result.recycle()
            } catch (e: Exception) {
                failed++
            }
        }
        withContext(Dispatchers.Main) { onProgress(uris.size, uris.size) }
        ImportResult(docId, uris.size - failed, failed)
    }

    suspend fun updateCorners(pageId: Long, quad: Quad) {
        val page = dao.page(pageId) ?: return
        dao.updatePage(page.copy(corners = quad.serialize()))
    }

    /** Guarda el resultado final del filtro para la página. */
    suspend fun saveProcessed(pageId: Long, rotation: Int, intensity: Float, mode: ScanMode, result: Bitmap) =
        withContext(Dispatchers.IO) {
            val page = dao.page(pageId) ?: return@withContext
            val file = ImageFiles.newPageFile(context, "scan")
            ImageFiles.saveJpeg(result, file, 90)
            page.processedPath?.let { File(it).delete() }
            dao.updatePage(
                page.copy(rotation = rotation, intensity = intensity, mode = mode.name, processedPath = file.path)
            )
            dao.touch(page.documentId, System.currentTimeMillis())
        }

    /**
     * Imagen final de la página. Usa la ya procesada si existe y coincide con [mode];
     * si no, la genera desde la foto original con los ajustes guardados.
     */
    suspend fun renderPage(page: PageEntity, mode: ScanMode? = null): Bitmap = withContext(Dispatchers.Default) {
        val pageMode = ScanMode.parse(page.mode)
        val target = mode ?: pageMode
        if (target == pageMode) {
            page.processedPath?.let { path -> BitmapFactory.decodeFile(path)?.let { return@withContext it } }
        }
        val original = ImageFiles.load(page.originalPath, 2400)
        ScanPipeline.render(original, Quad.parse(page.corners), page.rotation, target, page.intensity)
            .also { original.recycle() }
    }

    suspend fun reorder(ids: List<Long>, documentId: Long) {
        dao.reorder(ids)
        dao.touch(documentId, System.currentTimeMillis())
    }

    suspend fun rename(documentId: Long, name: String) =
        dao.rename(documentId, name.trim(), System.currentTimeMillis())

    /** Borra la página y mantiene las posiciones consecutivas. */
    suspend fun deletePage(pageId: Long) = withContext(Dispatchers.IO) {
        val page = dao.page(pageId) ?: return@withContext
        deleteFiles(page)
        dao.deletePage(pageId)
        dao.reorder(dao.pagesOnce(page.documentId).map { it.id })
        dao.touch(page.documentId, System.currentTimeMillis())
    }

    suspend fun deleteDocument(documentId: Long) = withContext(Dispatchers.IO) {
        dao.pagesOnce(documentId).forEach(::deleteFiles)
        dao.deleteDocument(documentId)
    }

    /** Borra documentos que quedaron sin páginas (p. ej. si se canceló el primer escaneo). */
    suspend fun deleteEmptyDocuments() = dao.emptyDocuments().forEach { dao.deleteDocument(it.id) }

    private fun deleteFiles(page: PageEntity) {
        File(page.originalPath).delete()
        page.processedPath?.let { File(it).delete() }
    }

    private fun defaultName(now: Long, prefix: String = "Escaneo") =
        "$prefix " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(now))

    companion object {
        const val ID_SIDES = 2
    }
}
