package com.leafvibe.leafpodcast

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.core.content.ContextCompat
import com.google.common.util.concurrent.MoreExecutors
import org.json.JSONArray
import org.json.JSONObject
import android.content.ComponentName
import java.util.concurrent.ExecutionException

private val LeafGreen = Color(0xFF28734A)
private val LeafBrown = Color(0xFF9A704B)
private data class Episode(val title: String, val uri: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { PodcastScreen() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PodcastScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("leafpodcast_local", 0) }
    fun load(): List<Episode> = try {
        val array = JSONArray(prefs.getString("episodes", "[]"))
        (0 until array.length()).map { val o = array.getJSONObject(it); Episode(o.optString("title"), o.optString("uri")) }
    } catch (_: Exception) { emptyList() }
    var episodes by remember { mutableStateOf(load()) }
    var current by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var status by remember { mutableStateOf("Tes fichiers restent sur ton téléphone. Aucune synchronisation cloud.") }

    DisposableEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, PodcastPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({ try { controller = future.get() } catch (_: Exception) { status = "Lecteur indisponible." } }, MoreExecutors.directExecutor())
        onDispose { MediaController.releaseFuture(future) }
    }
    fun save(items: List<Episode>) {
        episodes = items
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("title", it.title).put("uri", it.uri)) }
        prefs.edit().putString("episodes", arr.toString()).apply()
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.ifBlank { "Podcast" } ?: "Podcast"
            save(listOf(Episode(name, uri.toString())) + episodes)
            status = "Épisode ajouté à ta bibliothèque."
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val arr = JSONArray()
            episodes.forEach { arr.put(JSONObject().put("title", it.title).put("uri", it.uri)) }
            context.contentResolver.openOutputStream(uri)?.use { it.write(arr.toString(2).toByteArray()) }
            status = "Fichier JSON exporté."
        }
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: "[]"
            val arr = JSONArray(text)
            val imported = (0 until arr.length()).map { val o = arr.getJSONObject(it); Episode(o.getString("title"), o.getString("uri")) }
            save((imported + episodes).distinctBy { it.uri })
            status = "Bibliothèque JSON importée."
        } catch (_: Exception) { status = "Fichier JSON invalide." }
    }

    MaterialTheme(colorScheme = lightColorScheme(primary = LeafGreen, secondary = LeafBrown)) {
        Scaffold(topBar = { CenterAlignedTopAppBar(title = { Text("LeafPodcast") }) }) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Ta bibliothèque audio", style = MaterialTheme.typography.headlineSmall)
                Text("Ajoute tes podcasts audio locaux et écoute-les même lorsque l’application passe en arrière-plan.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { audioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f)) { Text("Ajouter audio") }
                    OutlinedButton(onClick = { exportPicker.launch("LeafPodcast.json") }) { Text("Exporter JSON") }
                }
                OutlinedButton(onClick = { importPicker.launch(arrayOf("application/json", "text/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Importer JSON") }
                Text("${episodes.size} épisode(s)", style = MaterialTheme.typography.titleMedium)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(episodes, key = { it.uri }) { ep ->
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text(ep.title, style = MaterialTheme.typography.titleMedium)
                                    Text(if (current == ep.uri && playing) "Lecture en cours" else "Audio local", style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick = {
                                    val c = controller
                                    if (c != null) {
                                        if (current == ep.uri) { if (c.isPlaying) c.pause() else c.play() }
                                        else { c.setMediaItem(MediaItem.fromUri(Uri.parse(ep.uri))); c.prepare(); c.play(); current = ep.uri }
                                        playing = true
                                    } else status = "Initialisation du lecteur…"
                                }) { Text(if (current == ep.uri && playing) "Pause / Lire" else "Lire") }
                                TextButton(onClick = { if (current == ep.uri) { controller?.stop(); current = null }; save(episodes.filterNot { it.uri == ep.uri }) }) { Text("Retirer") }
                            }
                        }
                    }
                }
                Text(status, style = MaterialTheme.typography.bodySmall)
                Text("Les données de bibliothèque et les exports JSON sont stockés localement. Les fichiers audio restent à leur emplacement d’origine.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
