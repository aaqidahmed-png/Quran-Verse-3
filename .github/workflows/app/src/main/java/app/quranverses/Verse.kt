package app.quranverses

import org.json.JSONObject

/** One ayah: Arabic text plus whichever translations were downloaded with it. */
data class Verse(
    val globalNumber: Int,          // 1..6236 across the whole Quran
    val surahNumber: Int,
    val surahEnglish: String,
    val ayahNumber: Int,
    val arabic: String,
    val translations: Map<String, String>
) {
    val reference: String get() = "$surahEnglish  $surahNumber:$ayahNumber"

    /** Text in the chosen language. "en.sahih+ur.jalandhry" gives both, one under the other. */
    fun translation(language: String): String? {
        val parts = language.split("+").mapNotNull { id -> translations[id]?.takeIf { it.isNotBlank() } }
        return if (parts.isEmpty()) null else parts.joinToString("\n\n")
    }

    /** Has every translation the app knows about (older saved copies may lack the newest one). */
    val complete: Boolean get() = translations.keys.containsAll(VerseRepository.TRANSLATION_EDITIONS)

    fun toJson(): JSONObject = JSONObject().apply {
        put("n", globalNumber)
        put("s", surahNumber)
        put("sn", surahEnglish)
        put("a", ayahNumber)
        put("ar", arabic)
        put("tr", JSONObject(translations))
    }

    companion object {
        fun fromJson(o: JSONObject): Verse {
            val map = HashMap<String, String>()
            o.optJSONObject("tr")?.let { tr ->
                val keys = tr.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    map[k] = tr.getString(k)
                }
            }
            return Verse(
                globalNumber = o.getInt("n"),
                surahNumber = o.getInt("s"),
                surahEnglish = o.getString("sn"),
                ayahNumber = o.getInt("a"),
                arabic = o.getString("ar"),
                translations = map
            )
        }
    }
}

/** Translation choices. The codes are alquran.cloud edition identifiers. */
object Languages {
    const val NONE = "none"
    const val DEFAULT = "en.sahih"

    val options: List<Pair<String, String>> = listOf(
        NONE to "Arabic only",
        "en.sahih" to "English",
        "bn.bengali" to "বাংলা (Bengali)",
        "ur.jalandhry" to "اردو (Urdu)",
        "en.sahih+bn.bengali" to "English + বাংলা",
        "en.sahih+ur.jalandhry" to "English + اردو"
    )
}
