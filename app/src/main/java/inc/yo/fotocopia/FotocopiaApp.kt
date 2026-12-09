package inc.yo.fotocopia

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.room.Room
import inc.yo.fotocopia.data.AppDatabase
import inc.yo.fotocopia.data.PageSize
import inc.yo.fotocopia.data.Repository
import inc.yo.fotocopia.processing.ScanMode
import org.opencv.android.OpenCVLoader

class FotocopiaApp : Application() {

    val repository by lazy {
        val db = Room.databaseBuilder(this, AppDatabase::class.java, "fotocopia.db")
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5)
            .build()
        Repository(this, db.dao())
    }

    override fun onCreate() {
        super.onCreate()
        check(OpenCVLoader.initLocal()) { "No se pudo cargar OpenCV" }
    }
}

@Composable
fun repository(): Repository = (LocalContext.current.applicationContext as FotocopiaApp).repository

object Settings {
    private const val PREFS = "settings"
    private const val PAGE_SIZE = "pageSize"
    private const val MODE = "mode"
    private const val ID_SCALE = "idScale"

    fun pageSize(context: Context): PageSize =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PAGE_SIZE, null)
            ?.let { runCatching { PageSize.valueOf(it) }.getOrNull() } ?: PageSize.LETTER

    fun setPageSize(context: Context, size: PageSize) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PAGE_SIZE, size.name).apply()

    /** Último modo de filtro elegido: se usa para las páginas nuevas. */
    fun mode(context: Context): ScanMode =
        ScanMode.parse(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(MODE, null))

    fun setMode(context: Context, mode: ScanMode) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(MODE, mode.name).apply()

    /** Escala del documento de identidad en el PDF: 1 = tamaño real, 1.5 = ampliada 150 %. */
    fun idScale(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(ID_SCALE, 1f)

    fun setIdScale(context: Context, scale: Float) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(ID_SCALE, scale).apply()
}
