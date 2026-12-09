package app.quranverses

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** Reads a reference typed as 2:255 (surah:ayah). */
object Reference {
    private val PATTERN = Regex("""^\s*(\d{1,3})\s*[:.]\s*(\d{1,3})\s*$""")

    fun parse(text: String): Pair<Int, Int>? {
        val match = PATTERN.matchEntire(text) ?: return null
        val surah = match.groupValues[1].toInt()
        val ayah = match.groupValues[2].toInt()
        return if (surah in 1..114 && ayah in 1..286) Pair(surah, ayah) else null
    }
}

private fun libraryPrefs(context: Context) =
    context.applicationContext.getSharedPreferences(VerseRepository.CACHE_PREFS, Context.MODE_PRIVATE)

/** Verses the person saved with the Save button. Newest first. */
object Favorites {
    private const val KEY = "favorites"
    private const val MAX = 500
    private val LOCK = Any()

    private fun load(context: Context): MutableList<Verse> {
        val out = ArrayList<Verse>()
        try {
            val arr = JSONArray(libraryPrefs(context).getString(KEY, null) ?: "[]")
            for (i in 0 until arr.length()) {
                runCatching { Verse.fromJson(arr.getJSONObject(i)) }.getOrNull()?.let { out.add(it) }
            }
        } catch (e: Exception) {
            // Unreadable list: start empty rather than crash.
        }
        return out
    }

    private fun save(context: Context, list: List<Verse>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        libraryPrefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    fun all(context: Context): List<Verse> = synchronized(LOCK) { load(context).reversed() }

    fun contains(context: Context, number: Int): Boolean =
        synchronized(LOCK) { load(context).any { it.globalNumber == number } }

    fun add(context: Context, verse: Verse) {
        synchronized(LOCK) {
            val list = load(context)
            if (list.none { it.globalNumber == verse.globalNumber }) {
                list.add(verse)
                while (list.size > MAX) list.removeAt(0)
                save(context, list)
            }
        }
    }

    fun remove(context: Context, number: Int) {
        synchronized(LOCK) {
            val list = load(context)
            if (list.removeAll { it.globalNumber == number }) save(context, list)
        }
    }

    /** Returns true if the verse is a favorite afterwards. */
    fun toggle(context: Context, verse: Verse): Boolean = synchronized(LOCK) {
        if (contains(context, verse.globalNumber)) {
            remove(context, verse.globalNumber)
            false
        } else {
            add(context, verse)
            true
        }
    }
}

/** Verses being learned by heart, each with a level from 0 (new) to 5 (known). */
object Memorise {
    const val MAX_LEVEL = 5
    private const val KEY = "memorise"
    private const val MAX = 300
    private val LOCK = Any()

    class Item(val verse: Verse, val level: Int)

    private fun load(context: Context): MutableList<Item> {
        val out = ArrayList<Item>()
        try {
            val arr = JSONArray(libraryPrefs(context).getString(KEY, null) ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val verse = runCatching { Verse.fromJson(o.getJSONObject("v")) }.getOrNull() ?: continue
                out.add(Item(verse, o.optInt("l", 0).coerceIn(0, MAX_LEVEL)))
            }
        } catch (e: Exception) {
            // Unreadable list: start empty rather than crash.
        }
        return out
    }

    private fun save(context: Context, list: List<Item>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("v", it.verse.toJson()).put("l", it.level)) }
        libraryPrefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    fun all(context: Context): List<Item> = synchronized(LOCK) { load(context) }

    /** Returns false if the verse was already there. */
    fun add(context: Context, verse: Verse): Boolean = synchronized(LOCK) {
        val list = load(context)
        if (list.any { it.verse.globalNumber == verse.globalNumber }) return@synchronized false
        list.add(Item(verse, 0))
        while (list.size > MAX) list.removeAt(0)
        save(context, list)
        true
    }

    fun remove(context: Context, number: Int) {
        synchronized(LOCK) {
            val list = load(context)
            if (list.removeAll { it.verse.globalNumber == number }) save(context, list)
        }
    }

    fun rate(context: Context, number: Int, correct: Boolean) {
        synchronized(LOCK) {
            val list = load(context)
            val index = list.indexOfFirst { it.verse.globalNumber == number }
            if (index < 0) return@synchronized
            val old = list[index]
            val level = if (correct) old.level + 1 else old.level - 1
            list[index] = Item(old.verse, level.coerceIn(0, MAX_LEVEL))
            save(context, list)
        }
    }

    /** Pick a verse to practise; verses that are known well come up less often. */
    fun pick(context: Context, avoid: Int?): Item? {
        val items = all(context)
        if (items.isEmpty()) return null
        val candidates = if (items.size > 1 && avoid != null) {
            items.filter { it.verse.globalNumber != avoid }
        } else items
        val weights = candidates.map { 1.0 / (1 + it.level * it.level) }
        var roll = Random.nextDouble() * weights.sum()
        for (i in candidates.indices) {
            roll -= weights[i]
            if (roll <= 0) return candidates[i]
        }
        return candidates.last()
    }
}
