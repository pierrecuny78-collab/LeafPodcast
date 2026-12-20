package com.leafvibe.leafpodcast

data class Episode(
    val title: String, val uri: String, val category: String = "Personnel",
    val favorite: Boolean = false, val lastPlayed: Long = 0L, val positionMs: Long = 0L,
    val durationMs: Long = 0L, val note: String = "", val done: Boolean = false,
    val source: String = "local"
)

data class Show(
    val id: String, val name: String, val category: String, val description: String,
    val pageUrl: String, val favorite: Boolean = false, val starter: Boolean = false
)

/** Émissions de départ : pages officielles uniquement, aucun épisode redistribué.
 *  Pierre colle le flux RSS officiel d'une émission pour recevoir ses épisodes ici. */
val StarterShows = listOf(
    Show("franceculture", "France Culture", "Culture", "Philosophie, histoire, littérature, sciences humaines.", "https://www.radiofrance.fr/franceculture/podcasts", starter = true),
    Show("franceinter", "France Inter", "Société", "Humour, société, grands entretiens.", "https://www.radiofrance.fr/franceinter/podcasts", starter = true),
    Show("franceinfo", "Franceinfo", "Info", "L'info en continu et ses rendez-vous.", "https://www.radiofrance.fr/franceinfo/podcasts", starter = true),
    Show("francemusique", "France Musique", "Musique", "Classique, jazz, concerts et récits.", "https://www.radiofrance.fr/francemusique/podcasts", starter = true),
    Show("fip", "FIP", "Musique", "Sélection musicale éclectique.", "https://www.radiofrance.fr/fip/podcasts", starter = true),
    Show("mouv", "Mouv'", "Musique", "Cultures urbaines et hip-hop.", "https://www.radiofrance.fr/mouv/podcasts", starter = true),
    Show("francebleu", "Ici (France Bleu)", "Régions", "La vie locale, région par région.", "https://www.radiofrance.fr/francebleu/podcasts", starter = true),
    Show("arte-radio", "Arte Radio", "Culture", "Créations sonores et documentaires audio.", "https://www.arteradio.com", starter = true),
    Show("louiemedia", "Louie Media", "Société", "Récits intimes et société.", "https://louiemedia.com", starter = true),
    Show("binge", "Binge Audio", "Société", "Programmes Binge : société, culture pop.", "https://www.binge.audio", starter = true),
    Show("nouvellesecoutes", "Nouvelles Écoutes", "Société", "Culture, société, récits.", "https://nouvellesecoutes.fr", starter = true),
    Show("slate", "Slate Audio", "Info", "Podcasts de Slate.fr : info et société.", "https://www.slate.fr/podcasts", starter = true),
    Show("lemonde", "Le Monde — Podcasts", "Info", "L'Heure du Monde et les séries du Monde.", "https://www.lemonde.fr/podcasts", starter = true),
    Show("france24", "France 24", "International", "Info internationale en français.", "https://www.france24.com/fr/podcasts", starter = true),
    Show("rfi", "RFI", "International", "Info mondiale et francophonie.", "https://www.rfi.fr/fr/podcasts", starter = true),
    Show("tv5monde", "TV5Monde", "International", "Francophonie, langue française.", "https://www.tv5monde.com", starter = true),
    Show("inserm", "Inserm — Santé", "Science", "Recherche médicale expliquée.", "https://www.inserm.fr", starter = true),
    Show("cnrs", "CNRS — Science", "Science", "La recherche scientifique au quotidien.", "https://www.cnrs.fr/fr", starter = true),
    Show("mnhn", "Muséum d'Histoire naturelle", "Science", "Nature, animaux, évolution.", "https://www.mnhn.fr", starter = true),
    Show("bnf", "BnF — Bibliothèque nationale", "Culture", "Livres, manuscrits, conférences.", "https://www.bnf.fr/fr/podcasts", starter = true),
    Show("philharmonie", "Philharmonie de Paris", "Musique", "Concerts et coulisses de la musique.", "https://philharmoniedeparis.fr/fr/podcasts", starter = true),
    Show("universcience", "Universcience", "Science", "Sciences pour tous, Cité des sciences.", "https://www.universcience.fr", starter = true),
    Show("radiofrance-series", "Radio France — Séries", "Fiction", "Fictions et séries audio du service public.", "https://www.radiofrance.fr/podcasts", starter = true),
    Show("franceculture-histoire", "France Culture — Histoire", "Histoire", "Grandes traversées et récits historiques.", "https://www.radiofrance.fr/franceculture/podcasts", starter = true)
)

val PodcastCategories = listOf("Tout", "Favoris", "Récents", "À écouter", "Terminés", "Culture", "Société",
    "Info", "Musique", "Science", "Histoire", "Fiction", "International", "Régions", "Personnel")

fun filterEpisodes(episodes: List<Episode>, query: String, category: String): List<Episode> =
    episodes.filter { ep ->
        val inCategory = when (category) {
            "Tout" -> true
            "Favoris" -> ep.favorite
            "Récents" -> ep.lastPlayed > 0
            "À écouter" -> !ep.done
            "Terminés" -> ep.done
            else -> ep.category == category
        }
        inCategory && matchesQuery(query, ep.title, ep.category, ep.note, ep.source)
    }.sortedWith(
        if (category == "Récents") compareByDescending<Episode> { it.lastPlayed }
        else compareByDescending<Episode> { it.favorite }.thenBy { normalizeText(it.title) }
    )

fun mergeEpisodes(existing: List<Episode>, incoming: List<Episode>): List<Episode> {
    val byUri = existing.associateBy { it.uri }.toMutableMap()
    incoming.forEach { ep -> if (ep.uri.isNotBlank() && ep.uri !in byUri) byUri[ep.uri] = ep }
    return byUri.values.toList()
}

fun formatDuration(ms: Long): String {
    if (ms <= 0) return "--:--"
    val totalSec = ms / 1000
    val h = totalSec / 3600; val m = (totalSec % 3600) / 60; val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private fun unescapeXml(s: String): String = s
    .replace("<![CDATA[", "").replace("]]>", "")
    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").trim()

/** Analyse un flux RSS de podcast collé par l'utilisateur : titres + fichiers audio officiels. */
fun parseRss(xml: String, showName: String): List<Episode> {
    val out = mutableListOf<Episode>()
    val itemRegex = Regex("<item[\\s>](.*?)</item>", RegexOption.DOT_MATCHES_ALL)
    itemRegex.findAll(xml).forEach { match ->
        val block = match.groupValues[1]
        val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
            .find(block)?.groupValues?.get(1)?.let { unescapeXml(it) } ?: return@forEach
        val audio = Regex("""<enclosure[^>]*url="([^"]+)"""").find(block)?.groupValues?.get(1)
            ?: Regex("""<media:content[^>]*url="([^"]+)"""").find(block)?.groupValues?.get(1)
            ?: return@forEach
        val desc = Regex("<description>(.*?)</description>", RegexOption.DOT_MATCHES_ALL)
            .find(block)?.groupValues?.get(1)?.let { unescapeXml(it).replace(Regex("<[^>]+>"), " ").trim().take(220) } ?: ""
        out += Episode(title = title, uri = unescapeXml(audio), category = "Personnel",
            note = desc, source = showName.ifBlank { "Flux RSS" })
    }
    return out
}

fun nextInQueue(episodes: List<Episode>, currentUri: String): Episode? {
    if (episodes.isEmpty()) return null
    val idx = episodes.indexOfFirst { it.uri == currentUri }
    return if (idx < 0) episodes.first() else episodes.getOrNull(idx + 1)
}
