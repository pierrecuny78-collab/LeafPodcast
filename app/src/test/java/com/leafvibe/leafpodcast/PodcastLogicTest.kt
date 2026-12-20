package com.leafvibe.leafpodcast
import org.junit.Assert.*
import org.junit.Test
class PodcastLogicTest {
 @Test fun starterShows() { assertEquals(40, StarterShows.size); assertTrue(StarterShows.all { it.pageUrl.startsWith("https://") }) }
 @Test fun parseRss() { val xml = """<rss><channel>
   <item><title><![CDATA[Épisode 1]]></title><description>Un &amp; résumé</description><enclosure url="https://exemple.fr/e1.mp3" type="audio/mpeg"/></item>
   <item><title>Sans audio</title></item>
   <item><title>Épisode 2</title><enclosure url="https://exemple.fr/e2.mp3"/></item></channel></rss>"""
   val list = parseRss(xml, "Mon émission"); assertEquals(2, list.size)
   assertEquals("Épisode 1", list[0].title); assertEquals("Mon émission", list[0].source); assertTrue(list[0].note.contains("résumé")) }
 @Test fun mergeKeepsExisting() { val a = Episode("A","u1", favorite = true)
   val merged = mergeEpisodes(listOf(a), listOf(Episode("A bis","u1"), Episode("B","u2")))
   assertEquals(2, merged.size); assertTrue(merged.first { it.uri == "u1" }.favorite) }
 @Test fun filterAndQueue() { val eps = listOf(Episode("Un","u1",done = true), Episode("Deux","u2",favorite = true))
   assertEquals(1, filterEpisodes(eps, "", "Favoris").size); assertEquals(1, filterEpisodes(eps, "", "À écouter").size)
   assertEquals("u2", nextInQueue(eps, "u1")?.uri); assertNull(nextInQueue(eps, "u2")) }
 @Test fun durations() { assertEquals("1:05", formatDuration(65_000)); assertEquals("1:01:01", formatDuration(3_661_000)); assertEquals("--:--", formatDuration(0)) }

 @Test fun queueBookmarksOpml() {
   val eps = listOf(Episode("A","u1",queued=true,durationMs=100_000,positionMs=25_000), Episode("B","u2",playCount=5))
   assertEquals(1, filterEpisodes(eps,"","File d'écoute").size)
   assertEquals(25, progressPercent(eps[0])); assertEquals("u2", sortEpisodes(eps,"Plus écoutés").first().uri)
   val marked = addBookmark(addBookmark(eps[0], 60_000), 10_000)
   assertEquals(listOf(10_000L,60_000L), bookmarkList(marked))
   val opml = exportOpml(listOf(Subscription("Émission & Co","https://exemple.fr/rss?a=1&b=2")))
   val back = parseOpml(opml); assertEquals(1, back.size); assertEquals("https://exemple.fr/rss?a=1&b=2", back[0].url) }
}
