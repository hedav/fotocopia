package inc.yo.fotocopia.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** [DocumentKind]: DOC (hojas) o ID (documento de identidad: frente y reverso en una hoja). */
    @ColumnInfo(defaultValue = "DOC") val kind: String = DocumentKind.DOC.name,
    /** Texto de la marca de agua que se estampa en el PDF; null = sin marca. */
    val watermark: String? = null,
    /** Carpeta que lo contiene; null = suelto en el inicio. */
    val folderId: Long? = null,
)

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
)

data class FolderSummary(
    val id: Long,
    val name: String,
    val docCount: Int,
)

enum class DocumentKind { DOC, ID }

@Entity(
    tableName = "pages",
    foreignKeys = [ForeignKey(
        entity = DocumentEntity::class,
        parentColumns = ["id"],
        childColumns = ["documentId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("documentId")],
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val position: Int,
    /** Foto original (ya orientada), se conserva para re-recortar sin pérdida. */
    val originalPath: String,
    /** Esquinas normalizadas, ver [inc.yo.fotocopia.processing.Quad.serialize]. */
    val corners: String,
    val rotation: Int,
    val intensity: Float,
    /** Resultado final con filtro; null si la página aún no se ha procesado. */
    val processedPath: String?,
    /** [inc.yo.fotocopia.processing.ScanMode]: COLOR o BW. */
    @ColumnInfo(defaultValue = "BW") val mode: String = "COLOR",
)

data class DocumentSummary(
    val id: Long,
    val name: String,
    val kind: String,
    val updatedAt: Long,
    val pageCount: Int,
    val thumbPath: String?,
)

@Dao
interface ScanDao {

    @Query(
        """
        SELECT d.id, d.name, d.kind, d.updatedAt, COUNT(p.id) AS pageCount,
            (SELECT COALESCE(p2.processedPath, p2.originalPath) FROM pages p2
             WHERE p2.documentId = d.id ORDER BY p2.position LIMIT 1) AS thumbPath
        FROM documents d LEFT JOIN pages p ON p.documentId = d.id
        WHERE (:folderId IS NULL AND d.folderId IS NULL) OR d.folderId = :folderId
        GROUP BY d.id ORDER BY d.updatedAt DESC
        """
    )
    fun documents(folderId: Long?): Flow<List<DocumentSummary>>

    @Query(
        """
        SELECT f.id, f.name, (SELECT COUNT(*) FROM documents d WHERE d.folderId = f.id) AS docCount
        FROM folders f ORDER BY f.name COLLATE NOCASE
        """
    )
    fun folders(): Flow<List<FolderSummary>>

    @Query("SELECT * FROM folders WHERE id = :id")
    fun folder(id: Long): Flow<FolderEntity?>

    @Insert
    suspend fun insertFolder(folder: FolderEntity): Long

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun renameFolder(id: Long, name: String)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteFolderRow(id: Long)

    @Query("UPDATE documents SET folderId = NULL WHERE folderId = :id")
    suspend fun releaseFolder(id: Long)

    /** Borra la carpeta; sus documentos vuelven al inicio (no se borran). */
    @Transaction
    suspend fun deleteFolder(id: Long) {
        releaseFolder(id)
        deleteFolderRow(id)
    }

    @Query("UPDATE documents SET folderId = :folderId WHERE id = :id")
    suspend fun moveDocument(id: Long, folderId: Long?)

    @Query("SELECT * FROM documents WHERE id = :id")
    fun document(id: Long): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun documentOnce(id: Long): DocumentEntity?

    @Query("SELECT COUNT(*) FROM pages WHERE documentId = :documentId")
    suspend fun pageCount(documentId: Long): Int

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY position")
    fun pages(documentId: Long): Flow<List<PageEntity>>

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY position")
    suspend fun pagesOnce(documentId: Long): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :id")
    suspend fun page(id: Long): PageEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM pages WHERE documentId = :documentId")
    suspend fun maxPosition(documentId: Long): Int

    @Insert
    suspend fun insertDocument(document: DocumentEntity): Long

    @Insert
    suspend fun insertPage(page: PageEntity): Long

    @Update
    suspend fun updatePage(page: PageEntity)

    @Query("UPDATE documents SET name = :name, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: Long, name: String, now: Long)

    @Query("UPDATE documents SET watermark = :text, updatedAt = :now WHERE id = :id")
    suspend fun setWatermark(id: Long, text: String?, now: Long)

    @Query("UPDATE documents SET updatedAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    @Query("UPDATE pages SET position = :position WHERE id = :id")
    suspend fun setPosition(id: Long, position: Int)

    @Transaction
    suspend fun reorder(ids: List<Long>) {
        ids.forEachIndexed { index, id -> setPosition(id, index) }
    }

    @Query("DELETE FROM pages WHERE id = :id")
    suspend fun deletePage(id: Long)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteDocument(id: Long)

    @Query("SELECT * FROM documents WHERE id NOT IN (SELECT DISTINCT documentId FROM pages)")
    suspend fun emptyDocuments(): List<DocumentEntity>
}

@Database(entities = [DocumentEntity::class, PageEntity::class, FolderEntity::class], version = 5, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): ScanDao

    companion object {
        /** v2: modo del filtro por página (las páginas anteriores eran todas B/N). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pages ADD COLUMN mode TEXT NOT NULL DEFAULT 'BW'")
            }
        }

        /** v3: tipo de documento (hojas o documento de identidad). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN kind TEXT NOT NULL DEFAULT 'DOC'")
            }
        }

        /** v4: marca de agua por documento. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN watermark TEXT")
            }
        }

        /** v5: carpetas. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS folders (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, createdAt INTEGER NOT NULL)")
                db.execSQL("ALTER TABLE documents ADD COLUMN folderId INTEGER")
            }
        }
    }
}
