package app.quranverses

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Learn verses by heart. A practice card shows the opening words; the person recalls the rest,
 * reveals the verse and says whether they knew it. Verses that are known well come up less often.
 */
class MemoriseActivity : Activity() {

    private lateinit var repo: VerseRepository
    private lateinit var empty: TextView
    private lateinit var practiceBox: LinearLayout
    private lateinit var arabic: TextView
    private lateinit var translation: TextView
    private lateinit var reference: TextView
    private lateinit var revealButton: Button
    private lateinit var againButton: Button
    private lateinit var gotButton: Button
    private lateinit var summary: TextView
    private lateinit var list: LinearLayout

    private var current: Memorise.Item? = null
    private var revealed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_memorise)
        NavBar.setup(this, NavBar.Tab.MEMORISE)

        repo = VerseRepository(this)
        empty = findViewById(R.id.mem_empty)
        practiceBox = findViewById(R.id.practice_box)
        arabic = findViewById(R.id.mem_arabic)
        translation = findViewById(R.id.mem_translation)
        reference = findViewById(R.id.mem_reference)
        revealButton = findViewById(R.id.mem_reveal)
        againButton = findViewById(R.id.mem_again)
        gotButton = findViewById(R.id.mem_got)
        summary = findViewById(R.id.mem_summary)
        list = findViewById(R.id.mem_list)

        revealButton.setOnClickListener {
            revealed = true
            renderPractice()
        }
        againButton.setOnClickListener { rate(false) }
        gotButton.setOnClickListener { rate(true) }
        findViewById<Button>(R.id.mem_add).setOnClickListener { showAddDialog() }
    }

    override fun onResume() {
        super.onResume()
        if (current == null) pickNext() else renderPractice()
        renderList()
    }

    private fun pickNext() {
        current = Memorise.pick(this, current?.verse?.globalNumber)
        revealed = false
        renderPractice()
    }

    private fun rate(correct: Boolean) {
        val item = current ?: return
        Memorise.rate(this, item.verse.globalNumber, correct)
        pickNext()
        renderList()
    }

    private fun renderPractice() {
        val item = current
        if (item == null) {
            practiceBox.visibility = View.GONE
            empty.visibility = View.VISIBLE
            return
        }
        empty.visibility = View.GONE
        practiceBox.visibility = View.VISIBLE

        val verse = item.verse
        arabic.text = if (revealed) verse.arabic else maskedStart(verse.arabic)
        reference.text = verse.reference
        val text = verse.translation(repo.language)
        translation.text = text ?: ""
        translation.visibility = if (revealed && text != null) View.VISIBLE else View.GONE

        revealButton.visibility = if (revealed) View.GONE else View.VISIBLE
        againButton.visibility = if (revealed) View.VISIBLE else View.GONE
        gotButton.visibility = if (revealed) View.VISIBLE else View.GONE
    }

    /** The opening words are shown; the rest is hidden for the person to recall. */
    private fun maskedStart(text: String): String {
        val words = text.trim().split(Regex("\\s+"))
        val shown = maxOf(2, (words.size * 0.3).toInt()).coerceAtMost(words.size)
        return words.mapIndexed { i, word -> if (i < shown) word else "____" }.joinToString(" ")
    }

    private fun renderList() {
        list.removeAllViews()
        val items = Memorise.all(this)
        val known = items.count { it.level >= Memorise.MAX_LEVEL - 1 }
        summary.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        summary.text = getString(R.string.summary_fmt, items.size, known)

        for (item in items) {
            val row = ScreenUi.card(this)
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val labels = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            labels.addView(ScreenUi.text(this, item.verse.reference, 15f, 0xFF1F2933.toInt(), bold = true))
            val dots = "●".repeat(item.level) + "○".repeat(Memorise.MAX_LEVEL - item.level)
            labels.addView(
                ScreenUi.text(
                    this, getString(R.string.level_fmt, item.level, Memorise.MAX_LEVEL) + "   " + dots,
                    12f, 0xFF52606D.toInt()
                )
            )
            top.addView(labels)
            top.addView(ScreenUi.pill(this, getString(R.string.remove)) {
                Memorise.remove(this, item.verse.globalNumber)
                if (current?.verse?.globalNumber == item.verse.globalNumber) current = null
                pickNext()
                renderList()
            })
            row.addView(top)
            list.addView(row)
        }
    }

    // ---- adding ------------------------------------------------------------------

    private fun showAddDialog() {
        val field = EditText(this).apply {
            hint = getString(R.string.add_verses_hint)
            setSingleLine(true)
        }
        val holder = LinearLayout(this).apply {
            setPadding(ScreenUi.dp(this@MemoriseActivity, 20), ScreenUi.dp(this@MemoriseActivity, 8), ScreenUi.dp(this@MemoriseActivity, 20), 0)
            addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.add_verses_title)
            .setView(holder)
            .setPositiveButton(R.string.add) { _, _ -> addByReference(field.text.toString()) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun addByReference(text: String) {
        val references = text.split(',', ';', '\n').mapNotNull { Reference.parse(it) }.distinct().take(20)
        if (references.isEmpty()) {
            Toast.makeText(this, R.string.bad_reference, Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, R.string.loading, Toast.LENGTH_SHORT).show()
        val appContext = applicationContext
        Thread {
            val repository = VerseRepository(appContext)
            var added = 0
            for ((surah, ayah) in references) {
                val verse = repository.fetchByReferenceOrNull(surah, ayah) ?: continue
                if (Memorise.add(appContext, verse)) added++
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                Toast.makeText(this, getString(R.string.added_fmt, added, references.size), Toast.LENGTH_SHORT).show()
                if (current == null) pickNext()
                renderList()
            }
        }.start()
    }
}
