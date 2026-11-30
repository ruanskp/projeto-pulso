package br.dev.pulso

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Photo(val uri: Uri, val name: String, val canDelete: Boolean)
private data class PhotoContent(val sha256: List<Byte>, val bytes: Long)
private data class DuplicateGroup(val content: PhotoContent, val photos: List<Photo>) {
    val keeper = photos.first()
    val removals = photos.drop(1).filter { it.canDelete }
}

private data class PhotoScan(val groups: List<DuplicateGroup>, val checked: Int, val unreadable: Int)

@Composable
internal fun DuplicatePhotosScreen(back: () -> Unit) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val scope = rememberCoroutineScope()
    var folder by remember { mutableStateOf<Uri?>(null) }
    var result by remember { mutableStateOf<PhotoScan?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var cleaning by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }

    fun scan(uri: Uri) {
        folder = uri
        result = null
        notice = null
        busy = true
        scope.launch {
            try {
                result = withContext(Dispatchers.IO) { scanPhotos(resolver, uri) }
                if (result == null) notice = "Não foi possível ler essa pasta. Escolha outra pasta ou tente novamente."
            } finally {
                busy = false
            }
        }
    }

    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scan(uri)
    }
    BackHandler(cleaning) { }
    val groups = result?.groups.orEmpty()
    val count = groups.sumOf { it.removals.size }
    val size = groups.sumOf { it.content.bytes * it.removals.size }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(if (count == 1) "Excluir a foto duplicada?" else "Excluir $count fotos duplicadas?") },
            text = { Text("As cópias indicadas serão excluídas permanentemente. O Pulso preserva o arquivo marcado para manter em cada grupo e verifica novamente o conteúdo antes de excluir.") },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    cleaning = true
                    val selected = checkNotNull(folder)
                    scope.launch {
                        try {
                            val removed = withContext(Dispatchers.IO) { removeCopies(resolver, groups) }
                            result = withContext(Dispatchers.IO) { scanPhotos(resolver, selected) }
                            notice = if (removed == count) {
                                if (removed == 1) "Uma cópia excluída." else "$removed cópias excluídas."
                            } else {
                                "Cópias excluídas · $removed de $count. Algumas mudaram ou ficaram inacessíveis."
                            }
                            if (result == null) notice += " Não foi possível atualizar a busca."
                        } finally {
                            cleaning = false
                        }
                    }
                }) { Text("Excluir cópias") }
            }
        )
    }

    Scaffold { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets).widthIn(max = 760.dp),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                TextButton(enabled = !cleaning, onClick = back) { Text("Voltar ao Pulso") }
                Text("Fotos duplicadas", style = MaterialTheme.typography.headlineMedium)
                Text("Escolha a pasta onde estão as fotos, como DCIM/Camera. A busca compara o conteúdo exato dos arquivos dessa pasta.")
                Button(enabled = !busy && !cleaning, onClick = { chooseFolder.launch(null) }) { Text("Escolher pasta") }
                folder?.let { selected ->
                    TextButton(enabled = !busy && !cleaning, onClick = { scan(selected) }) { Text("Buscar novamente") }
                }
                if (busy || cleaning) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(if (cleaning) "Verificando e excluindo cópias…" else "Comparando fotos…")
                }
                notice?.let { Text(it) }
                result?.let { scan ->
                    Text("Imagens verificadas · ${scan.checked}")
                    Text("Grupos de fotos duplicadas · ${scan.groups.size}")
                    if (scan.unreadable > 0) Text("Imagens inacessíveis · ${scan.unreadable}")
                    if (count > 0) {
                        Text("Cópias que podem ser excluídas · $count")
                        Text("Espaço que pode ser liberado · ${Formatter.formatFileSize(context, size)}")
                    } else if (scan.groups.isNotEmpty()) {
                        Text("Essa pasta não permite excluir as cópias encontradas.")
                    } else if (scan.checked > 0) {
                        Text("Nenhuma foto duplicada entre as imagens verificadas.")
                    } else {
                        Text("Nenhuma imagem pôde ser verificada nessa pasta.")
                    }
                }
            }
            items(groups) { group ->
                Panel("Manter · ${group.keeper.name}") {
                    group.photos.drop(1).forEach { photo ->
                        Text(if (photo.canDelete) "Excluir na limpeza · ${photo.name}"
                            else "Sem acesso para excluir · ${photo.name}")
                    }
                }
            }
            if (count > 0) {
                item {
                    Button(enabled = !cleaning, onClick = { confirm = true }) { Text("Limpar cópias em lote") }
                }
            }
        }
    }
}

private suspend fun scanPhotos(resolver: ContentResolver, folder: Uri): PhotoScan? = withDocumentAccess {
    val documentId = DocumentsContract.getTreeDocumentId(folder)
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, documentId)
    val projection = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS)
    val photos = resolver.query(children, projection, null, null, null)?.use { cursor ->
        buildList<Photo> {
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (cursor.getString(2)?.startsWith("image/") == true) {
                    val id = cursor.getString(0)
                    add(Photo(DocumentsContract.buildDocumentUriUsingTree(folder, id),
                        cursor.getString(1) ?: id,
                        cursor.getInt(3) and Document.FLAG_SUPPORTS_DELETE != 0))
                }
            }
        }
    } ?: return@withDocumentAccess null

    var unreadable = 0
    val byContent = mutableMapOf<PhotoContent, MutableList<Photo>>()
    photos.distinctBy { it.uri }.forEach { photo ->
        val content = photoContent(resolver, photo.uri)
        if (content == null) unreadable++
        else byContent.getOrPut(content) { mutableListOf() }.add(photo)
    }
    // Agrupa arquivos pelo conteúdo, então duas cópias podem ter nomes diferentes.
    val groups = byContent.filterValues { it.size > 1 }.map { (content, copies) ->
        DuplicateGroup(content, copies.sortedWith(compareBy<Photo> { it.canDelete }
            .thenBy { it.name }.thenBy { it.uri.toString() }))
    }.sortedBy { it.keeper.name }
    PhotoScan(groups, byContent.values.sumOf { it.size }, unreadable)
}

private suspend fun photoContent(resolver: ContentResolver, uri: Uri): PhotoContent? = withDocumentAccess {
    // Calcula o SHA-256 em blocos para evitar carregar a imagem inteira na memória.
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    val input = resolver.openInputStream(uri) ?: return@withDocumentAccess null
    var bytes = 0L
    input.use {
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = it.read(buffer)
            if (read == -1) break
            digest.update(buffer, 0, read)
            bytes += read
        }
    }
    if (bytes == 0L) null else PhotoContent(digest.digest().toList(), bytes)
}

private suspend fun removeCopies(resolver: ContentResolver, groups: List<DuplicateGroup>): Int {
    var removed = 0
    for (group in groups) {
        for (photo in group.removals) {
            // Confere a cópia e o arquivo que será mantido antes de excluir.
            if (photoContent(resolver, photo.uri) != group.content) continue
            if (photoContent(resolver, group.keeper.uri) != group.content) break
            currentCoroutineContext().ensureActive()
            if (withDocumentAccess { DocumentsContract.deleteDocument(resolver, photo.uri) } == true) removed++
        }
    }
    return removed
}

private inline fun <T> withDocumentAccess(block: () -> T): T? = try {
    block()
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
} catch (_: IllegalArgumentException) {
    null
} catch (_: UnsupportedOperationException) {
    null
}
