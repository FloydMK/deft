package org.deftoffline.cs

import java.text.Normalizer
import java.util.Locale

// One complete utterance, one closed-set action. No substring matching or LLM.
enum class Op { HOME, BACK, RECENTS, NOTIFICATIONS, QUICK, UP, DOWN, OPEN, SETTINGS, SEARCH, DRAFT, STOP }
data class Command(val op: Op, val value: String = "")

object Commands {
    // Explicit package IDs also avoid ambiguous or misleading launcher labels.
    val apps = linkedMapOf(
        "kalkulacku|kalkulacka" to "com.sec.android.app.popupcalculator|com.google.android.calculator",
        "galerii|galerie" to "com.sec.android.gallery3d",
        "fotky|fotografie|google fotky" to "com.google.android.apps.photos",
        "fotoaparat|kameru" to "com.sec.android.app.camera|com.android.camera2",
        "hodiny|budik" to "com.sec.android.app.clockpackage|com.google.android.deskclock",
        "poznamky|samsung notes" to "com.samsung.android.app.notes",
        "keep|google keep" to "com.google.android.keep",
        "kalendar|samsung kalendar" to "com.samsung.android.calendar",
        "google kalendar|kalendar google" to "com.google.android.calendar",
        "soubory|moje soubory" to "com.sec.android.app.myfiles|com.google.android.documentsui",
        "mapy|mapy google|google mapy" to "com.google.android.apps.maps",
        "spotify|spotifaj|spotifi" to "com.spotify.music",
        "youtube|you tube" to "com.google.android.youtube",
        "chrome|chrom" to "com.android.chrome",
        "internet|samsung internet" to "com.sec.android.app.sbrowser",
        "gmail|g mail" to "com.google.android.gm",
        "outlook" to "com.microsoft.office.outlook",
        "todoist|todo ist" to "com.todoist",
        "whatsapp|whats app" to "com.whatsapp",
        "signal" to "org.thoughtcrime.securesms",
        "chatgpt|chat gpt" to "com.openai.chatgpt",
        "obsidian" to "md.obsidian",
        "prekladac" to "com.google.android.apps.translate",
        "zpravy" to "com.google.android.apps.messaging|com.samsung.android.messaging",
        "kontakty" to "com.samsung.android.app.contacts|com.google.android.contacts"
    )
    private val navigation = mapOf(
        "domu|jdi domu|na plochu|zobraz plochu|hlavni obrazovka|vrat se domu" to Op.HOME,
        "zpet|spet|zpatky|vrat se|vrat se zpet|vrat se zpatky|o krok zpet" to Op.BACK,
        "posledni aplikace|zobraz posledni aplikace|otevrene aplikace|prehled aplikaci|ukaz otevrene aplikace" to Op.RECENTS,
        "oznameni|zobraz oznameni|ukaz oznameni|otevri oznameni|notifikace" to Op.NOTIFICATIONS,
        "rychle nastaveni|otevri rychle nastaveni|zobraz rychle nastaveni" to Op.QUICK,
        "stop|zastav|zastaw|stuj|zrus|zrusit" to Op.STOP,
        "hledej|hledat|vyhledavani|klikni na vyhledavani|klepni na hledat|klikni na hledat|otevri vyhledavani|klepni na vyhledavani|stiskni hledat" to Op.SEARCH
    )
    private val settings = mapOf(
        "nastaveni" to "main", "nastaveni bluetooth|bluetooth" to "bluetooth",
        "nastaveni wi fi|nastaveni wifi|wi fi|wifi" to "wifi",
        "nastaveni displeje|nastaveni obrazovky" to "display",
        "nastaveni zvuku" to "sound", "seznam aplikaci|nastaveni aplikaci" to "apps"
    )
    private val open = Regex("""(?:otevri|spust|zapni aplikaci|ukaz|zobraz)(?: mi)?(?: aplikaci)? (.+)""")
    private val scroll = Regex("""(?:(?:posun|posunout|roluj|sroluj|jed|skroluj) (?:to |stranku )?(?:trochu )?)?(dolu|nahoru)""")
    private val write = Regex("""(?is)^(?:napi[šs]|vlo[žz] text|diktuji)[ ,:]+(.{1,250})$""")
    fun normalise(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "").replace(Regex("""[.,!?:…\-–—\s]+"""), " ").trim()

    fun parse(raw: String): Command? {
        val spoken = raw.trim()
        if (spoken.isEmpty() || spoken.length > 300 || spoken.any { it.isISOControl() }) return null
        val s = normalise(spoken).removePrefix("prosim ").removeSuffix(" prosim")
        navigation.entries.firstOrNull { s in it.key.split('|') }?.let { return Command(it.value) }
        scroll.matchEntire(s)?.let { return Command(if (it.groupValues[1] == "dolu") Op.DOWN else Op.UP) }
        write.matchEntire(spoken)?.let {
            val text = it.groupValues[1].trim()
            if (text.isNotBlank() && !Regex("""\b(stop|zrus|zastav|stuj)\b""").containsMatchIn(normalise(text)))
                return Command(Op.DRAFT, text)
        }
        val name = open.matchEntire(s)?.groupValues?.get(1) ?: return null
        settings.entries.firstOrNull { name in it.key.split('|') }?.let { return Command(Op.SETTINGS, it.value) }
        val ids = apps.entries.firstOrNull { name in it.key.split('|') }?.value ?: return null
        return Command(Op.OPEN, ids)
    }

    fun uniquePackage(ids: String, installed: (String) -> Boolean) = ids.split('|').filter(installed).singleOrNull()
    val noteApps = setOf("com.samsung.android.app.notes", "com.google.android.keep", "md.obsidian")
    val readableApps = noteApps + setOf("com.sec.android.gallery3d", "com.google.android.apps.photos",
        "com.sec.android.app.myfiles", "com.spotify.music", "com.google.android.youtube",
        "com.todoist", "com.samsung.android.calendar", "com.google.android.calendar", "com.android.settings")
}

// All transitions occur on the main looper. An abandoned decoder result can never be reused.
class Ticket {
    private var epoch = 0L
    fun next(): Long = ++epoch
    fun valid(id: Long) = id == epoch
    fun cancel() { epoch++ }
}
