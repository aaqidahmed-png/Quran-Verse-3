package app.quranverses

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged

/** Find verses by word, by topic, or by reference such as 2:255. */
class SearchActivity : Activity() {

    private lateinit var repo: VerseRepository
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var topicsLabel: View
    private lateinit var topicsFlow: FlowLayout
    private lateinit var results: LinearLayout

    // Only the newest search may change the screen.
    private var searchId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        NavBar.setup(this, NavBar.Tab.SEARCH)

        repo = VerseRepository(this)
        input = findViewById(R.id.search_input)
        status = findViewById(R.id.search_status)
        topicsLabel = findViewById(R.id.topics_label)
        topicsFlow = findViewById(R.id.topics_flow)
        results = findViewById(R.id.results_list)

        topicsFlow.horizontalSpacing = ScreenUi.dp(this, 10)
        topicsFlow.verticalSpacing = ScreenUi.dp(this, 10)
        buildTopics()

        input.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                runSearch(input.text.toString())
                true
            } else {
                false
            }
        }
        input.doAfterTextChanged { text -> if (text.isNullOrBlank()) showTopics() }
    }

    // ---- topics ----------------------------------------------------------------

    private fun buildTopics() {
        val colors = listOf(
            0xFFF8CDD6.toInt() to 0xFF6B1030.toInt(),
            0xFFCDE8F7.toInt() to 0xFF0F4A66.toInt(),
            0xFFCCD9F7.toInt() to 0xFF1B2F6B.toInt(),
            0xFFC9F0D6.toInt() to 0xFF14532D.toInt(),
            0xFFF8E6C8.toInt() to 0xFF5A3A0A.toInt(),
            0xFFEAF5C8.toInt() to 0xFF3F5A0E.toInt(),
            0xFFD3F3EC.toInt() to 0xFF0B5B4C.toInt(),
            0xFFE9CCF5.toInt() to 0xFF52126B.toInt(),
            0xFFF8D8CC.toInt() to 0xFF6B2A10.toInt()
        )
        TOPICS.forEachIndexed { index, (label, keyword) ->
            val (chipBg, chipFg) = colors[index % colors.size]
            val chip = ScreenUi.text(this, label, 15f, chipFg, bold = true).apply {
                setPadding(
                    ScreenUi.dp(this@SearchActivity, 16), ScreenUi.dp(this@SearchActivity, 10),
                    ScreenUi.dp(this@SearchActivity, 16), ScreenUi.dp(this@SearchActivity, 10)
                )
                this.background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = ScreenUi.dp(this@SearchActivity, 100).toFloat()
                    setColor(chipBg)
                }
                setOnClickListener {
                    input.setText(keyword)
                    input.setSelection(input.text.length)
                    runSearch(keyword)
                }
            }
            topicsFlow.addView(chip)
        }
    }

    private fun showTopics() {
        searchId++                       // forget any search still running
        topicsLabel.visibility = View.VISIBLE
        topicsFlow.visibility = View.VISIBLE
        results.visibility = View.GONE
        results.removeAllViews()
        status.visibility = View.GONE
    }

    // ---- searching -------------------------------------------------------------

    private fun runSearch(query: String) {
        val text = query.trim()
        if (text.isEmpty()) {
            showTopics()
            return
        }
        hideKeyboard()
        val id = ++searchId
        topicsLabel.visibility = View.GONE
        topicsFlow.visibility = View.GONE
        results.visibility = View.VISIBLE
        results.removeAllViews()
        showStatus(getString(R.string.searching))

        val appContext = applicationContext
        val reference = Reference.parse(text)
        Thread {
            val repository = VerseRepository(appContext)
            if (reference != null) {
                val verse = repository.fetchByReferenceOrNull(reference.first, reference.second)
                runOnUiThread { if (id == searchId) showVerse(verse) }
            } else {
                val found = repository.searchOrNull(text)
                runOnUiThread { if (id == searchId) showHits(text, found) }
            }
        }.start()
    }

    private fun showStatus(message: String) {
        status.text = message
        status.visibility = View.VISIBLE
    }

    private fun showVerse(verse: Verse?) {
        if (isFinishing || isDestroyed) return
        results.removeAllViews()
        if (verse == null) {
            showStatus(getString(R.string.verse_failed))
            return
        }
        status.visibility = View.GONE
        results.addView(
            ScreenUi.verseCard(
                this, verse, repo.language,
                listOf(
                    getString(R.string.more) to { VerseActions.show(this, verse) }
                )
            )
        )
    }

    private fun showHits(query: String, found: VerseRepository.SearchResult?) {
        if (isFinishing || isDestroyed) return
        results.removeAllViews()
        if (found == null) {
            showStatus(getString(R.string.search_failed))
            return
        }
        if (found.hits.isEmpty()) {
            showStatus(getString(R.string.no_results_fmt, query))
            return
        }
        showStatus(
            if (found.total > found.hits.size)
                getString(R.string.found_first_fmt, found.total, found.hits.size)
            else getString(R.string.found_fmt, found.total)
        )
        for (hit in found.hits) {
            val card = ScreenUi.card(this)
            card.addView(ScreenUi.text(this, "${hit.surahName}  ${hit.surahNumber}:${hit.ayah}", 13f, 0xFF0B5D4B.toInt(), bold = true))
            card.addView(ScreenUi.text(this, hit.text, 15f, 0xFF1F2933.toInt()).apply {
                setPadding(0, ScreenUi.dp(this@SearchActivity, 6), 0, 0)
                if (hit.text.any { it in '؀'..'ۿ' }) textDirection = View.TEXT_DIRECTION_RTL
            })
            card.setOnClickListener { openVerse(hit.number) }
            results.addView(card)
        }
    }

    private fun openVerse(number: Int) {
        val appContext = applicationContext
        showStatus(getString(R.string.loading))
        Thread {
            val verse = VerseRepository(appContext).fetchVerseOrNull(number)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                status.visibility = View.GONE
                if (verse == null) {
                    showStatus(getString(R.string.verse_failed))
                } else {
                    VerseActions.show(this, verse)
                }
            }
        }.start()
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(input.windowToken, 0)
    }

    private companion object {
        /** Label shown on the chip, and the word searched for. */
        val TOPICS = listOf(
            "Heavens & earth" to "heavens", "Prophets & messengers" to "messenger",
            "Knowledge & wisdom" to "wisdom", "Truth & honesty" to "truth",
            "Supplication" to "invoke", "God-consciousness" to "righteous",
            "Wealth & provision" to "provision", "Creation" to "created",
            "Mercy" to "mercy", "Justice" to "justice",
            "Remembrance of Allah" to "remember", "Guidance" to "guidance",
            "Family & marriage" to "wives", "Muhammad" to "Muhammad",
            "Forgiveness" to "forgive", "The Qur'an" to "Qur",
            "Day of Judgement" to "Judgment", "Death & the hereafter" to "death",
            "The heart" to "hearts", "The soul" to "soul",
            "Moses (Musa)" to "Moses", "Kindness & good conduct" to "kindness",
            "Food & drink" to "drink", "Angels" to "angels",
            "Prayer" to "prayer", "Women" to "women",
            "Night & day" to "night", "Paradise" to "Paradise",
            "Unity & brotherhood" to "brothers", "Parents" to "parents",
            "Gardens & crops" to "gardens", "Hope" to "hope",
            "Humility & arrogance" to "arrogant", "Patience" to "patient",
            "Striving & fighting" to "strive", "Satan" to "Satan",
            "Repentance" to "repent", "Gratitude" to "grateful",
            "Abraham (Ibrahim)" to "Abraham", "Animals" to "cattle",
            "Sea & ships" to "ships", "Rain & water" to "rain",
            "Peace & tranquillity" to "tranquillity", "Sun, moon & stars" to "moon",
            "Charity" to "charity", "Trust in Allah" to "trust",
            "Light" to "light", "Adam" to "Adam",
            "Mountains" to "mountains", "Orphans & the needy" to "orphans",
            "Noah (Nuh)" to "Noah", "Journey & travel" to "travel",
            "Joseph (Yusuf)" to "Joseph", "Illness & healing" to "healing",
            "Jesus (Isa)" to "Jesus", "Hypocrisy" to "hypocrites",
            "Mary (Maryam)" to "Mary", "Hajj & Ka'bah" to "pilgrimage",
            "Anger" to "anger", "Fasting" to "fasting"
        )
    }
}
