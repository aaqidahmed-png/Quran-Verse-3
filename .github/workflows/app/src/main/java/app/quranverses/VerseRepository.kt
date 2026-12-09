package app.quranverses

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/**
 * Walks through a shuffled deck of all 6236 ayahs using the free
 * alquran.cloud API: every verse is shown once, then the deck is reshuffled.
 * Downloaded verses are kept in a small on-device pool, so the next verses
 * are ready when the phone is offline.
 *
 * refresh() and prefetchUpcoming() do network I/O: call them off the main thread.
 * The network is never used while holding the lock, so a slow download can't
 * block the UI thread or another refresh.
 */
class VerseRepository(context: Context) {

    private val appContext = context.applicationContext

    /** Small, frequently changing values: current verse, position, settings. */
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Bulky data (the shuffled deck and saved verses), kept apart so it isn't rewritten with every setting. */
    private val cache = appContext.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)

    var language: String
        get() = prefs.getString(KEY_LANG, Languages.DEFAULT) ?: Languages.DEFAULT
        set(value) { prefs.edit().putString(KEY_LANG, value).apply() }

    var autoUpdate: Boolean
        get() = prefs.getBoolean(KEY_AUTO, true)
        set(value) { prefs.edit().putBoolean(KEY_AUTO, value).apply() }

    /** Keep the lock-screen wallpaper in step with the verse (replaces the person's lock-screen picture). */
    var lockWallpaper: Boolean
        get() = prefs.getBoolean(KEY_WALLPAPER, false)
        set(value) { prefs.edit().putBoolean(KEY_WALLPAPER, value).apply() }

    /** Where the verse card sits on the wallpaper: 0 upper, 1 middle, 2 lower. */
    var wallpaperPosition: Int
        get() = prefs.getInt(KEY_WALLPAPER_POS, 1).coerceIn(0, 2)
        set(value) { prefs.edit().putInt(KEY_WALLPAPER_POS, value.coerceIn(0, 2)).apply() }

    /** Change the verse every time the phone is unlocked. */
    var changeOnUnlock: Boolean
        get() = prefs.getBoolean(KEY_CHANGE_UNLOCK, true)
        set(value) { prefs.edit().putBoolean(KEY_CHANGE_UNLOCK, value).apply() }

    /** Also change on a timer, every this many minutes; 0 = no timer. */
    var intervalMinutes: Int
        get() = prefs.getInt(KEY_INTERVAL, 5).coerceIn(0, 1440)
        set(value) { prefs.edit().putInt(KEY_INTERVAL, value.coerceIn(0, 1440)).apply() }

    /** Show the verse full screen on the lock screen whenever the screen wakes (needs "Display over other apps"). */
    var lockScreenFull: Boolean
        get() = prefs.getBoolean(KEY_LOCK_FULL, false)
        set(value) { prefs.edit().putBoolean(KEY_LOCK_FULL, value).apply() }

    /** Show the verse as a full-screen card right after unlocking (needs "Display over other apps"). */
    var popupOnUnlock: Boolean
        get() = prefs.getBoolean(KEY_POPUP_UNLOCK, false)
        set(value) { prefs.edit().putBoolean(KEY_POPUP_UNLOCK, value).apply() }

    /** Also show the full-screen card every 5 minutes while the phone is in use. */
    var popupEveryInterval: Boolean
        get() = prefs.getBoolean(KEY_POPUP_INTERVAL, false)
        set(value) { prefs.edit().putBoolean(KEY_POPUP_INTERVAL, value).apply() }

    /** Seconds before the full-screen card closes itself; 0 = stay until closed. */
    var popupSeconds: Int
        get() = prefs.getInt(KEY_POPUP_SECONDS, 10).coerceIn(0, 120)
        set(value) { prefs.edit().putInt(KEY_POPUP_SECONDS, value.coerceIn(0, 120)).apply() }

    fun current(): Verse? =
        prefs.getString(KEY_CURRENT, null)?.let {
            runCatching { Verse.fromJson(JSONObject(it)) }.getOrNull()
        }

    /** How many verses of the current round have been shown (6236 = round complete). */
    fun progress(): Int {
        val pos = prefs.getInt(KEY_POS, 0)
        return if (pos == 0 && current() != null) TOTAL_AYAHS else pos
    }

    /**
     * Move to the next verse of the shuffled deck. Every one of the 6236 verses
     * is shown once before the deck is reshuffled.
     * If the verse can't be loaded (offline, not saved yet) the deck does not
     * advance, so no verse is skipped; a saved verse is shown meanwhile.
     */
    fun refresh(): Verse? {
        // 1. Decide which verse is next (quick, under the lock).
        val (number, pos) = synchronized(LOCK) {
            val deck = loadDeck()
            val p = readPos(deck.size)
            Pair(deck[p], p)
        }

        // 2. Get it: from the saved pool, else the network (no lock held).
        val saved = synchronized(LOCK) { loadPool().firstOrNull { it.globalNumber == number } }
        val verse = if (saved != null && saved.complete) saved else (fetchOrNull(number) ?: saved)

        // 3. Commit (quick, under the lock).
        return synchronized(LOCK) {
            if (verse != null) {
                addToPool(verse)
                val deck = loadDeck()
                // Advance only if nobody else moved the deck while we were downloading.
                if (readPos(deck.size) == pos) {
                    if (pos + 1 >= deck.size) newDeck() else prefs.edit().putInt(KEY_POS, pos + 1).apply()
                }
                saveCurrent(verse)
                verse
            } else {
                val shown = current()
                val fallback = loadPool().filter { it.globalNumber != shown?.globalNumber }.randomOrNull()
                if (fallback != null) saveCurrent(fallback)
                fallback ?: shown
            }
        }
    }

    /** Download the next few verses of the deck ahead of time so offline use keeps the order. */
    fun prefetchUpcoming(count: Int) {
        val (deck, pos) = synchronized(LOCK) {
            val d = loadDeck()
            Pair(d, readPos(d.size))
        }
        for (i in 0 until count) {
            val number = deck[(pos + i) % deck.size]
            val alreadySaved = synchronized(LOCK) { loadPool().any { it.globalNumber == number } }
            if (alreadySaved) continue
            val verse = fetchOrNull(number) ?: return
            synchronized(LOCK) { addToPool(verse) }
        }
    }

    private fun saveCurrent(verse: Verse) {
        prefs.edit().putString(KEY_CURRENT, verse.toJson().toString()).apply()
    }

    // ---- network ----------------------------------------------------------------

    private class HttpStatusException(val code: Int) : IOException("HTTP $code")

    private fun fetchOrNull(number: Int): Verse? = try {
        fetch(number.toString(), number)
    } catch (e: Exception) {
        null
    }

    /** Download one verse by reference such as 2:255. Call off the main thread. */
    fun fetchByReferenceOrNull(surah: Int, ayah: Int): Verse? = try {
        fetch("$surah:$ayah", null)
    } catch (e: Exception) {
        null
    }

    /** A verse by its number: the saved copy if it is complete, otherwise downloaded. Off the main thread. */
    fun fetchVerseOrNull(number: Int): Verse? {
        val saved = synchronized(LOCK) { loadPool().firstOrNull { it.globalNumber == number } }
        if (saved != null && saved.complete) return saved
        val verse = fetchOrNull(number)
        if (verse != null) synchronized(LOCK) { addToPool(verse) }
        return verse ?: saved
    }

    /** Make the verse on screen carry every translation (after the person picks a new language). */
    fun completeCurrent() {
        val shown = current() ?: return
        if (shown.complete || shown.globalNumber !in 1..TOTAL_AYAHS) return
        val full = fetchOrNull(shown.globalNumber) ?: return
        synchronized(LOCK) {
            addToPool(full)
            if (current()?.globalNumber == full.globalNumber) saveCurrent(full)
        }
    }

    /** Show this verse now (picked from search or favorites). The shuffled order is not disturbed. */
    fun setCurrent(verse: Verse) {
        synchronized(LOCK) {
            addToPool(verse)
            saveCurrent(verse)
        }
    }

    class SearchHit(
        val number: Int, val surahNumber: Int, val surahName: String, val ayah: Int, val text: String
    )

    class SearchResult(val total: Int, val hits: List<SearchHit>)

    /** Word search through the Quran text. Null means the search failed (offline, server error). */
    fun searchOrNull(keyword: String): SearchResult? = try {
        search(keyword.trim())
    } catch (e: Exception) {
        null
    }

    private fun search(keyword: String): SearchResult {
        val edition = when {
            keyword.any { it in '\u0600'..'\u06FF' } -> "quran-simple"
            keyword.any { it in '\u0980'..'\u09FF' } -> "bn.bengali"
            else -> "en.sahih"
        }
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val conn = URL("https://api.alquran.cloud/v1/search/$encoded/all/$edition").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 15000
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code == 404) return SearchResult(0, emptyList())
            if (code != 200) throw HttpStatusException(code)
            val body = conn.inputStream.use { readLimited(it, MAX_SEARCH_BYTES) }
            val data = JSONObject(body).getJSONObject("data")
            val matches = data.optJSONArray("matches") ?: return SearchResult(0, emptyList())
            val hits = ArrayList<SearchHit>()
            var i = 0
            while (i < matches.length() && hits.size < MAX_SEARCH_HITS) {
                val o = matches.optJSONObject(i)
                i++
                if (o == null) continue
                val number = o.optInt("number", 0)
                val surah = o.optJSONObject("surah") ?: continue
                val surahNumber = surah.optInt("number", 0)
                val ayah = o.optInt("numberInSurah", 0)
                val text = o.optString("text", "")
                if (number !in 1..TOTAL_AYAHS || surahNumber !in 1..114 || ayah < 1) continue
                if (text.isBlank() || text.length > MAX_TEXT_CHARS) continue
                hits.add(SearchHit(number, surahNumber, surah.optString("englishName", "").take(64), ayah, text))
            }
            return SearchResult(data.optInt("count", matches.length()), hits)
        } finally {
            conn.disconnect()
        }
    }

    private fun fetch(key: String, expected: Int?): Verse {
        try {
            return fetchEditions(key, expected, EDITIONS)
        } catch (e: HttpStatusException) {
            // An unknown extra translation must never stop verses from loading.
            if (e.code in 400..499) return fetchEditions(key, expected, BASE_EDITIONS)
            throw e
        }
    }

    private fun fetchEditions(key: String, expected: Int?, editions: String): Verse {
        val url = URL("https://api.alquran.cloud/v1/ayah/$key/editions/$editions")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode != 200) throw HttpStatusException(conn.responseCode)
            val body = conn.inputStream.use { readLimited(it, MAX_BODY_BYTES) }
            val data = JSONObject(body).getJSONArray("data")

            var arabic = ""
            var globalNumber = 0
            var surahNumber = 0
            var surahName = ""
            var ayahNumber = 0
            val translations = HashMap<String, String>()

            for (i in 0 until data.length()) {
                val o = data.getJSONObject(i)
                // The server must answer for the verse we asked for.
                val n = o.getInt("number")
                if (expected != null && n != expected) throw IOException("Unexpected verse number")
                if (globalNumber == 0) globalNumber = n
                else if (n != globalNumber) throw IOException("Mixed verses")

                val id = o.getJSONObject("edition").getString("identifier")
                val text = o.getString("text")
                if (text.length > MAX_TEXT_CHARS) throw IOException("Verse text too long")

                if (id == ARABIC_EDITION) {
                    arabic = text
                    val surah = o.getJSONObject("surah")
                    surahNumber = surah.getInt("number")
                    surahName = surah.getString("englishName")
                    ayahNumber = o.getInt("numberInSurah")
                } else if (id in TRANSLATION_EDITIONS) {
                    translations[id] = text
                }
            }
            if (globalNumber !in 1..TOTAL_AYAHS) throw IOException("Bad verse number")
            if (arabic.isBlank()) throw IOException("No Arabic text in response")
            if (surahNumber !in 1..114 || ayahNumber < 1) throw IOException("Bad verse reference")
            if (surahName.length > 64) throw IOException("Bad surah name")

            return Verse(
                globalNumber = globalNumber,
                surahNumber = surahNumber,
                surahEnglish = surahName,
                ayahNumber = ayahNumber,
                arabic = stripLeadingBismillah(arabic, surahNumber, ayahNumber),
                translations = translations
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun readLimited(stream: InputStream, max: Int): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            total += n
            if (total > max) throw IOException("Response too large")
            out.write(buffer, 0, n)
        }
        return out.toString("UTF-8")
    }

    /**
     * Some editions glue the Bismillah onto the first ayah of each surah.
     * It is not part of that ayah, so remove it (Al-Fatiha 1:1 is a real ayah,
     * and At-Tawbah has no Bismillah).
     */
    internal fun stripLeadingBismillah(text: String, surah: Int, ayah: Int): String {
        if (ayah != 1 || surah == 1 || surah == 9) return text
        val words = text.trim().split(" ")
        if (words.size > 4 && plain(words[0]) == "بسم") {
            return words.drop(4).joinToString(" ")
        }
        return text
    }

    /** Arabic word without vowel marks, for comparison only. */
    private fun plain(word: String): String =
        Normalizer.normalize(word, Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }

    // ---- shuffled deck (call with LOCK held) -------------------------------------

    private fun readPos(size: Int): Int = prefs.getInt(KEY_POS, 0).coerceIn(0, size - 1)

    private fun loadDeck(): List<Int> {
        deckCache?.let { return it }
        val parsed = cache.getString(KEY_DECK, null)
            ?.split(",")
            ?.mapNotNull { it.toIntOrNull() }
        // Accept the saved deck only if it is a true permutation of 1..6236.
        if (parsed != null && parsed.size == TOTAL_AYAHS && parsed.toSet().size == TOTAL_AYAHS &&
            parsed.all { it in 1..TOTAL_AYAHS }
        ) {
            deckCache = parsed
            return parsed
        }
        return newDeck()
    }

    private fun newDeck(): List<Int> {
        val deck = (1..TOTAL_AYAHS).shuffled()
        cache.edit().putString(KEY_DECK, deck.joinToString(",")).apply()
        prefs.edit().putInt(KEY_POS, 0).apply()
        deckCache = deck
        return deck
    }

    // ---- saved pool of verses (call with LOCK held) --------------------------------

    private fun loadPool(): MutableList<Verse> {
        poolCache?.let { return it }
        val list: MutableList<Verse> = try {
            val arr = JSONArray(cache.getString(KEY_POOL, null) ?: "[]")
            val items = ArrayList<Verse>(arr.length())
            for (i in 0 until arr.length()) {
                runCatching { Verse.fromJson(arr.getJSONObject(i)) }.getOrNull()?.let { items.add(it) }
            }
            items
        } catch (e: Exception) {
            ArrayList()
        }
        poolCache = list
        return list
    }

    private fun addToPool(verse: Verse) {
        val pool = loadPool()
        val index = pool.indexOfFirst { it.globalNumber == verse.globalNumber }
        if (index >= 0) {
            // Already saved: only swap in a copy that has more translations.
            if (pool[index].translations.size >= verse.translations.size) return
            pool[index] = verse
        } else {
            pool.add(verse)
            while (pool.size > MAX_POOL) pool.removeAt(0)
        }
        val arr = JSONArray()
        pool.forEach { arr.put(it.toJson()) }
        cache.edit().putString(KEY_POOL, arr.toString()).apply()
    }

    companion object {
        const val PREFS = "quran_verses"
        const val CACHE_PREFS = "quran_cache"

        private const val KEY_CURRENT = "current"
        private const val KEY_POS = "deck_pos"
        private const val KEY_LANG = "language"
        private const val KEY_AUTO = "auto_update"
        private const val KEY_LOCK_FULL = "lock_full"
        private const val KEY_WALLPAPER = "lock_wallpaper"
        private const val KEY_WALLPAPER_POS = "wallpaper_pos"
        private const val KEY_CHANGE_UNLOCK = "change_unlock"
        private const val KEY_INTERVAL = "interval_min"
        private const val KEY_POPUP_UNLOCK = "popup_unlock"
        private const val KEY_POPUP_INTERVAL = "popup_interval"
        private const val KEY_POPUP_SECONDS = "popup_seconds"
        private const val KEY_DECK = "deck"
        private const val KEY_POOL = "pool"

        const val TOTAL_AYAHS = 6236
        private const val MAX_POOL = 120
        private const val MAX_BODY_BYTES = 200_000
        private const val MAX_TEXT_CHARS = 3_000

        private const val ARABIC_EDITION = "quran-uthmani"
        val TRANSLATION_EDITIONS = setOf("en.sahih", "bn.bengali", "ur.jalandhry")
        private val EDITIONS = "$ARABIC_EDITION,${TRANSLATION_EDITIONS.joinToString(",")}"
        private val BASE_EDITIONS = "$ARABIC_EDITION,en.sahih,bn.bengali"
        private const val MAX_SEARCH_BYTES = 6_000_000
        private const val MAX_SEARCH_HITS = 60

        /** One lock for all instances: the service, widget and activity share the same data. */
        private val LOCK = Any()
        private var deckCache: List<Int>? = null
        private var poolCache: MutableList<Verse>? = null
    }
}
