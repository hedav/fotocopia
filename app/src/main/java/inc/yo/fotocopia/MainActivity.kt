package inc.yo.fotocopia

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import inc.yo.fotocopia.data.DocumentKind
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import inc.yo.fotocopia.camera.CameraScreen
import inc.yo.fotocopia.crop.CropScreen
import inc.yo.fotocopia.document.DocumentScreen
import inc.yo.fotocopia.filter.FilterScreen
import inc.yo.fotocopia.library.LibraryScreen
import inc.yo.fotocopia.ui.FotocopiaTheme
import inc.yo.fotocopia.ui.rememberImageImport

class MainActivity : ComponentActivity() {

    /** Imágenes recibidas con "Compartir" desde otra app, pendientes de importar. */
    private val shared = mutableStateOf<List<Uri>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) shared.value = sharedImages(intent)
        setContent {
            FotocopiaTheme {
                AppNavigation(shared = shared.value, onSharedConsumed = { shared.value = emptyList() })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sharedImages(intent).takeIf { it.isNotEmpty() }?.let { shared.value = it }
    }

    private fun sharedImages(intent: Intent?): List<Uri> = when (intent?.action) {
        Intent.ACTION_SEND -> listOfNotNull(intent.stream())
        Intent.ACTION_SEND_MULTIPLE -> intent.streams()
        else -> emptyList()
    }

    @Suppress("DEPRECATION")
    private fun Intent.stream(): Uri? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun Intent.streams(): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()
}

@Composable
private fun AppNavigation(shared: List<Uri>, onSharedConsumed: () -> Unit) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val repository = repository()
    val docArg = listOf(navArgument("docId") { type = NavType.LongType })
    val pageArgs = listOf(
        navArgument("pageId") { type = NavType.LongType },
        navArgument("isNew") { type = NavType.BoolType },
    )

    /** Abre el documento dejando debajo su carpeta (si tiene), para que "atrás" vuelva ahí. */
    fun openDocument(docId: Long) {
        scope.launch {
            val folderId = repository.documentOnce(docId)?.folderId
            if (folderId != null) {
                nav.navigate("folder/$folderId") { popUpTo("library") }
                nav.navigate("document/$docId")
            } else {
                nav.navigate("document/$docId") { popUpTo("library") }
            }
        }
    }

    // Importación global: imágenes compartidas desde otra app crean un documento nuevo.
    val sharedImport = rememberImageImport(documentId = -1, onDone = ::openDocument)
    LaunchedEffect(shared) {
        if (shared.isNotEmpty()) {
            sharedImport.run(shared)
            onSharedConsumed()
        }
    }

    NavHost(navController = nav, startDestination = "library") {
        composable("library") {
            val importer = rememberImageImport(documentId = -1, onDone = ::openDocument)
            LibraryScreen(
                folderId = null,
                importer = if (sharedImport.busy) sharedImport else importer,
                onOpen = ::openDocument,
                onCamera = { nav.navigate("camera/-1") },
                onNewId = {
                    scope.launch { openDocument(repository.createDocument(DocumentKind.ID)) }
                },
                onOpenFolder = { nav.navigate("folder/$it") },
            )
        }
        composable("folder/{folderId}", arguments = listOf(navArgument("folderId") { type = NavType.LongType })) { entry ->
            val folderId = entry.arguments!!.getLong("folderId")
            val importer = rememberImageImport(documentId = -1, onDone = ::openDocument, folderId = folderId)
            LibraryScreen(
                folderId = folderId,
                importer = importer,
                onOpen = { nav.navigate("document/$it") },
                onCamera = { nav.navigate("camera/-1?folder=$folderId") },
                onNewId = {
                    scope.launch { openDocument(repository.createDocument(DocumentKind.ID, folderId)) }
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable(
            "camera/{docId}?folder={folder}",
            arguments = docArg + navArgument("folder") { type = NavType.LongType; defaultValue = -1L },
        ) { entry ->
            CameraScreen(
                documentId = entry.arguments!!.getLong("docId"),
                folderId = entry.arguments!!.getLong("folder").takeIf { it > 0 },
                onPageCreated = { pageId ->
                    nav.navigate("crop/$pageId/true") { popUpTo("camera/{docId}?folder={folder}") { inclusive = true } }
                },
                onImported = ::openDocument,
                onBack = { nav.popBackStack() },
            )
        }
        composable("crop/{pageId}/{isNew}", arguments = pageArgs) { entry ->
            val pageId = entry.arguments!!.getLong("pageId")
            val isNew = entry.arguments!!.getBoolean("isNew")
            CropScreen(
                pageId = pageId,
                onConfirm = {
                    nav.navigate("filter/$pageId/$isNew") { popUpTo("crop/{pageId}/{isNew}") { inclusive = true } }
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable("filter/{pageId}/{isNew}", arguments = pageArgs) { entry ->
            val pageId = entry.arguments!!.getLong("pageId")
            val isNew = entry.arguments!!.getBoolean("isNew")
            FilterScreen(
                pageId = pageId,
                isNew = isNew,
                onDone = { docId, addAnother ->
                    openDocument(docId)
                    if (addAnother) nav.navigate("camera/$docId")
                },
                onCrop = {
                    nav.navigate("crop/$pageId/$isNew") { popUpTo("filter/{pageId}/{isNew}") { inclusive = true } }
                },
                onDeleted = ::openDocument,
                onBack = { nav.popBackStack() },
            )
        }
        composable("document/{docId}", arguments = docArg) { entry ->
            val docId = entry.arguments!!.getLong("docId")
            DocumentScreen(
                documentId = docId,
                onCamera = { nav.navigate("camera/$docId") },
                onOpenPage = { nav.navigate("filter/$it/false") },
                onBack = { nav.popBackStack() },
            )
        }
    }
}
