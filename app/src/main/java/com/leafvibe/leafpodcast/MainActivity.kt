package com.leafvibe.leafpodcast

import android.content.Context
import android.content.Intent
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import kotlin.concurrent.thread
import kotlin.random.Random

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashGuard.install(this)
        val shared = if (intent?.action == Intent.ACTION_SEND)
            intent.getStringExtra(Intent.EXTRA_TEXT) ?: "" else ""
        setContent { PodcastScreen(shared) }
    }
}

// Ancien format 0.1.0 : "leafpodcast_local" / "episodes" = [{title, uri}].
// On relit et on réécrit exactement ces clés, avec des champs en plus que l'ancienne version ignore.
private fun episodeToJson(e: Episode) = JSONObject().apply {
    put("title", e.title); put("uri", e.uri); put("category", e.category); put("favorite", e.favorite)
    put("lastPlayed", e.lastPlayed); put("positionMs", e.positionMs); put("durationMs", e.durationMs)
    put("note", e.note); put("done", e.done); put("source", e.source)
}
private fun episodeFromJson(o: JSONObject) = Episode(
    o.optString("title", "Sans titre"), o.optString("uri"), o.optString("category", "Personnel"),
    o.optBoolean("favorite"), o.optLong("lastPlayed"), o.optLong("positionMs"), o.optLong("durationMs"),
    o.optString("note"), o.optBoolean("done"), o.optString("source", "local")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PodcastScreen(sharedText: String) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("leafpodcast_local", Context.MODE_PRIVATE) }

    fun loadEpisodes(): List<Episode> = try {
        val arr = JSONArray(prefs.getString("episodes", "[]"))
        (0 until arr.length()).map { episodeFromJson(arr.getJSONObject(it)) }.filter { it.uri.isNotBlank() }
    } catch (_: Exception) { emptyList() }

    var episodes by remember { mutableStateOf(loadEpisodes()) }
    var shows by remember {
        mutableStateOf(StarterShows.map {
            it.copy(favorite = prefs.getBoolean("showfav-${it.id}", false))
        })
    }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Tout") }
    var status by remember { mutableStateOf("Tes fichiers restent sur ton téléphone. Colle un flux RSS officiel pour recevoir les épisodes d'une émission ici.") }
    var currentUri by remember { mutableStateOf(PodcastPlayer.currentUri) }
    var playing by remember { mutableStateOf(PodcastPlayer.isPlaying) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(PodcastPlayer.speed) }
    var sleepMinutes by remember { mutableIntStateOf(0) }
    var rssUrl by remember { mutableStateOf(if (sharedText.startsWith("http")) sharedText else "") }
    var rssName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var dark by remember { mutableStateOf(prefs.getBoolean("dark", false)) }
    var colorName by remember { mutableStateOf(prefs.getString("color", "Violet podcast") ?: "Violet podcast") }
    var showSettings by remember { mutableStateOf(false) }

    fun save(list: List<Episode>) {
        episodes = list
        val arr = JSONArray(); list.forEach { arr.put(episodeToJson(it)) }
        prefs.edit().putString("episodes", arr.toString()).apply()
    }
    fun update(uri: String, change: (Episode) -> Episode) =
        save(episodes.map { if (it.uri == uri) change(it) else it })

    fun playEpisode(ep: Episode) {
        PodcastPlayer.play(context, ep.uri, ep.title, ep.positionMs)
        currentUri = ep.uri; playing = true
        update(ep.uri) { it.copy(lastPlayed = System.currentTimeMillis()) }
        status = "Lecture : ${ep.title}" + if (ep.positionMs > 5000) " (reprise à ${formatDuration(ep.positionMs)})" else ""
    }

    // Suivi de lecture + sauvegarde de position + minuteur de sommeil
    LaunchedEffect(currentUri) {
        PodcastPlayer.onCompleted = {
            val uri = PodcastPlayer.currentUri
            if (uri != null) {
                update(uri) { it.copy(done = true, positionMs = 0) }
                val next = nextInQueue(filterEpisodes(episodes, query, category), uri)
                if (next != null) { playEpisode(next); status = "Épisode suivant : ${next.title}" }
                else { playing = false; status = "Écoute terminée." }
            }
        }
        var ticks = 0
        while (true) {
            delay(1000)
            playing = PodcastPlayer.isPlaying
            position = PodcastPlayer.positionMs
            duration = PodcastPlayer.durationMs
            ticks++
            val uri = PodcastPlayer.currentUri
            if (uri != null && ticks % 5 == 0 && position > 0) {
                val pos = position; val dur = duration
                episodes = episodes.map { if (it.uri == uri) it.copy(positionMs = pos, durationMs = dur) else it }
                val arr = JSONArray(); episodes.forEach { arr.put(episodeToJson(it)) }
                prefs.edit().putString("episodes", arr.toString()).apply()
            }
            if (sleepMinutes > 0) {
                sleepMinutes--
                if (sleepMinutes == 0) { PodcastPlayer.toggle(); playing = false; status = "Minuteur de sommeil : lecture en pause." }
            }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val added = uris.map { uri ->
                try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.ifBlank { "Podcast" } ?: "Podcast"
                Episode(name, uri.toString())
            }
            save(mergeEpisodes(added, episodes))
            status = "${added.size} fichier(s) audio ajouté(s) à ta bibliothèque."
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            val root = JSONObject().put("app", "LeafPodcast").put("version", 2)
                .put("episodes", JSONArray().also { a -> episodes.forEach { a.put(episodeToJson(it)) } })
            context.contentResolver.openOutputStream(uri)?.use { it.write(root.toString(2).toByteArray()) }
            status = "Export JSON terminé : ${episodes.size} épisodes."
        } catch (e: Exception) { status = "Export impossible : ${e.message}" }
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: "[]"
            val arr = if (text.trimStart().startsWith("{")) JSONObject(text).optJSONArray("episodes") ?: JSONArray()
                      else JSONArray(text) // ancien format 0.1.0 : tableau direct
            val imported = (0 until arr.length()).map { episodeFromJson(arr.getJSONObject(it)) }
            save(mergeEpisodes(episodes, imported))
            status = "Import terminé : ${imported.size} épisodes lus, doublons ignorés."
        } catch (_: Exception) { status = "Fichier JSON invalide." }
    }

    fun fetchRss() {
        val url = rssUrl.trim()
        if (!url.startsWith("http")) { status = "Colle l'adresse du flux RSS officiel de l'émission."; return }
        busy = true; status = "Lecture du flux RSS…"
        thread {
            try {
                val xml = URL(url).openConnection().apply {
                    connectTimeout = 15000; readTimeout = 20000
                    setRequestProperty("User-Agent", "LeafPodcast/0.2.0")
                }.getInputStream().bufferedReader().use { it.readText() }
                val found = parseRss(xml, rssName.trim())
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    busy = false
                    if (found.isEmpty()) status = "Aucun épisode audio trouvé dans ce flux. Vérifie que c'est bien le flux RSS du podcast."
                    else {
                        save(mergeEpisodes(found, episodes))
                        status = "${found.size} épisodes reçus du flux officiel. Ils se lisent en streaming depuis la source."
                    }
                }
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    busy = false; status = "Flux illisible : ${e.message ?: "erreur réseau"}"
                }
            }
        }
    }

    val visible = filterEpisodes(episodes, query, category)
    val current = episodes.firstOrNull { it.uri == currentUri }
    val primary = LeafPalette.firstOrNull { it.first == colorName }?.second ?: Color(0xFF7B4B94)

    LeafTheme(primary, dark) {
        Scaffold(topBar = { CenterAlignedTopAppBar(title = { Text("LeafPodcast", fontWeight = FontWeight.Bold) }) }) { pad ->
            LazyColumn(
                Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                item {
                    Text("🎧 Ta bibliothèque podcast", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("${episodes.size} épisodes • ${episodes.count { it.favorite }} favoris • ${shows.size} émissions à découvrir. " +
                        "Lecture en arrière-plan, reprise où tu t'étais arrêté.")
                }
                item { CrashJournalSection(context) }
                item { SearchField(query, { query = it }, "Rechercher un épisode, une émission, un mot…") }
                item { ChipRow(PodcastCategories, category) { category = it } }
                item {
                    ActionRow(listOf(
                        "＋ Ajouter des audios" to { audioPicker.launch(arrayOf("audio/*")) },
                        "🎲 Au hasard" to {
                            val pool = visible.ifEmpty { episodes }
                            if (pool.isNotEmpty()) playEpisode(pool[Random.nextInt(pool.size)])
                            else status = "Ajoute d'abord un épisode ou un flux RSS."
                        },
                        "Importer JSON" to { importPicker.launch(arrayOf("application/json", "text/*")) },
                        "Exporter JSON" to { exportPicker.launch("LeafPodcast.json") },
                        "Réglages" to { showSettings = !showSettings }
                    ))
                }
                if (showSettings) item {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionTitle("Personnalisation")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = !dark, onClick = { dark = false; prefs.edit().putBoolean("dark", false).apply() }, label = { Text("Clair") })
                                FilterChip(selected = dark, onClick = { dark = true; prefs.edit().putBoolean("dark", true).apply() }, label = { Text("Sombre") })
                            }
                            ChipRow(LeafPalette.map { it.first }, colorName) { colorName = it; prefs.edit().putString("color", it).apply() }
                            Text("Version 0.2.0 — bibliothèque locale, aucune synchronisation cloud, aucun compte.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (current != null) item {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SectionTitle(if (playing) "▶ Lecture en cours" else "⏸ En pause")
                            Text(current.title, fontWeight = FontWeight.SemiBold)
                            Text("${formatDuration(position)} / ${formatDuration(duration)}" +
                                if (sleepMinutes > 0) " • sommeil dans $sleepMinutes min" else "",
                                style = MaterialTheme.typography.bodySmall)
                            if (duration > 0) Slider(
                                value = position.toFloat().coerceIn(0f, duration.toFloat()),
                                onValueChange = { PodcastPlayer.seekTo(it.toLong()); position = it.toLong() },
                                valueRange = 0f..duration.toFloat()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(onClick = { PodcastPlayer.seekBy(-30_000) }) { Text("-30 s") }
                                Button(onClick = { playing = PodcastPlayer.toggle() }) { Text(if (playing) "Pause" else "Lire") }
                                OutlinedButton(onClick = { PodcastPlayer.seekBy(30_000) }) { Text("+30 s") }
                                OutlinedButton(onClick = {
                                    val next = nextInQueue(visible, current.uri)
                                    if (next != null) playEpisode(next) else status = "Pas d'épisode suivant dans cette vue."
                                }) { Text("Suivant") }
                            }
                            ChipRow(listOf("0.75×", "1×", "1.25×", "1.5×", "2×"),
                                when (speed) { 0.75f -> "0.75×"; 1.25f -> "1.25×"; 1.5f -> "1.5×"; 2f -> "2×"; else -> "1×" }) { label ->
                                speed = label.removeSuffix("×").toFloat(); PodcastPlayer.applySpeed(speed)
                            }
                            ChipRow(listOf("Sommeil : non", "15 min", "30 min", "60 min"),
                                if (sleepMinutes == 0) "Sommeil : non" else "$sleepMinutes min") { label ->
                                sleepMinutes = label.substringBefore(' ').toIntOrNull() ?: 0
                                status = if (sleepMinutes > 0) "La lecture se mettra en pause dans $sleepMinutes minutes." else "Minuteur de sommeil arrêté."
                            }
                        }
                    }
                }
                item { SectionTitle("Mes épisodes (${visible.size})") }
                if (visible.isEmpty()) item {
                    Text("Aucun épisode ici pour le moment. Ajoute des fichiers audio du téléphone, ou colle le flux RSS officiel d'une émission ci-dessous.")
                }
                items(visible, key = { it.uri }) { ep ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(ep.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                TextButton(onClick = { update(ep.uri) { it.copy(favorite = !it.favorite) } }) {
                                    Text(if (ep.favorite) "★" else "☆")
                                }
                            }
                            Text(
                                "${ep.category} • ${ep.source}" +
                                    (if (ep.durationMs > 0) " • ${formatDuration(ep.durationMs)}" else "") +
                                    (if (ep.positionMs > 5000 && !ep.done) " • repris à ${formatDuration(ep.positionMs)}" else "") +
                                    (if (ep.done) " • terminé ✓" else ""),
                                style = MaterialTheme.typography.bodySmall)
                            if (ep.note.isNotBlank()) Text(ep.note, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Button(onClick = {
                                    if (currentUri == ep.uri) playing = PodcastPlayer.toggle() else playEpisode(ep)
                                }) { Text(if (currentUri == ep.uri && playing) "Pause" else "▶ Écouter") }
                                TextButton(onClick = { update(ep.uri) { it.copy(done = !it.done, positionMs = if (!it.done) 0 else it.positionMs) } }) {
                                    Text(if (ep.done) "À réécouter" else "Terminé")
                                }
                                TextButton(onClick = { shareText(context, ep.title, "${ep.title}\n${ep.uri}") }) { Text("Partager") }
                                TextButton(onClick = {
                                    if (currentUri == ep.uri) { PodcastPlayer.stop(); currentUri = null; playing = false }
                                    save(episodes.filterNot { it.uri == ep.uri }); status = "Épisode retiré de la bibliothèque (le fichier d'origine n'est pas touché)."
                                }) { Text("Retirer") }
                            }
                        }
                    }
                }
                item {
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionTitle("Suivre une émission par son flux RSS officiel")
                            Text("Colle l'adresse du flux RSS donnée par l'émission : ses épisodes arrivent ici et se lisent depuis la source officielle.",
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(rssName, { rssName = it }, Modifier.fillMaxWidth(), label = { Text("Nom de l'émission (facultatif)") }, singleLine = true)
                            OutlinedTextField(rssUrl, { rssUrl = it }, Modifier.fillMaxWidth(), label = { Text("Adresse du flux RSS") }, singleLine = true)
                            Button(onClick = { fetchRss() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                Text(if (busy) "Lecture du flux…" else "Recevoir les épisodes")
                            }
                        }
                    }
                }
                item { SectionTitle("Émissions à découvrir (${shows.size})") }
                items(shows.filter { matchesQuery(query, it.name, it.category, it.description) }, key = { it.id }) { show ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(show.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    val fav = !show.favorite
                                    shows = shows.map { if (it.id == show.id) it.copy(favorite = fav) else it }
                                    prefs.edit().putBoolean("showfav-${show.id}", fav).apply()
                                }) { Text(if (show.favorite) "★" else "☆") }
                            }
                            Text("${show.category} • ${show.description}", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(onClick = {
                                    if (!openExternal(context, show.pageUrl)) status = "Impossible d'ouvrir la page officielle."
                                }) { Text("Page officielle / épisodes") }
                                TextButton(onClick = { rssName = show.name; status = "Colle le flux RSS de ${show.name} dans le cadre ci-dessus pour recevoir ses épisodes ici." }) {
                                    Text("Suivre en RSS")
                                }
                            }
                        }
                    }
                }
                item { Text(status, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
