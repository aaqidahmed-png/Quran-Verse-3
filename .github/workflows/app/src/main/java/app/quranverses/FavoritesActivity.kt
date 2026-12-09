package app.quranverses

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout

/** Verses saved with the Save button. */
class FavoritesActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_favorites)
        NavBar.setup(this, NavBar.Tab.FAVORITES)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val language = VerseRepository(this).language
        val list = findViewById<LinearLayout>(R.id.fav_list)
        val empty = findViewById<View>(R.id.fav_empty)
        list.removeAllViews()

        val verses = Favorites.all(this)
        empty.visibility = if (verses.isEmpty()) View.VISIBLE else View.GONE
        for (verse in verses) {
            list.addView(
                ScreenUi.verseCard(
                    this, verse, language,
                    listOf(
                        getString(R.string.show_today_short) to { VerseActions.showOnToday(this, verse) },
                        getString(R.string.share) to { VerseActions.share(this, verse, language) },
                        getString(R.string.remove) to {
                            Favorites.remove(this, verse.globalNumber)
                            render()
                        }
                    )
                )
            )
        }
    }
}
