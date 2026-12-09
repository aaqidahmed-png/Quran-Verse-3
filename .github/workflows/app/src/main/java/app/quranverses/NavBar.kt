package app.quranverses

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** The bottom bar shared by every screen: Today, Search, Memorise, Favorites, Settings. */
object NavBar {

    enum class Tab { TODAY, SEARCH, MEMORISE, FAVORITES, SETTINGS }

    fun setup(activity: Activity, selected: Tab) {
        val items = listOf(
            R.id.nav_today to Tab.TODAY,
            R.id.nav_search to Tab.SEARCH,
            R.id.nav_memorise to Tab.MEMORISE,
            R.id.nav_favorites to Tab.FAVORITES,
            R.id.nav_settings to Tab.SETTINGS
        )
        for ((id, tab) in items) {
            val item = activity.findViewById<LinearLayout>(id)
            val pill = item.getChildAt(0) as FrameLayout
            val icon = pill.getChildAt(0) as ImageView
            val label = item.getChildAt(1) as TextView
            val isSelected = tab == selected

            pill.background = if (isSelected) activity.getDrawable(R.drawable.nav_pill) else null
            val color = activity.getColor(if (isSelected) R.color.nav_icon else R.color.nav_icon_off)
            icon.imageTintList = ColorStateList.valueOf(color)
            label.setTextColor(color)
            label.setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
            item.setOnClickListener { if (!isSelected) go(activity, tab) }
        }
    }

    fun go(activity: Activity, tab: Tab) {
        val target = when (tab) {
            Tab.TODAY -> MainActivity::class.java
            Tab.SEARCH -> SearchActivity::class.java
            Tab.MEMORISE -> MemoriseActivity::class.java
            Tab.FAVORITES -> FavoritesActivity::class.java
            Tab.SETTINGS -> SettingsActivity::class.java
        }
        val intent = Intent(activity, target)
        if (tab == Tab.TODAY) {
            // Back to the first screen, closing whatever is above it.
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        activity.startActivity(intent)
        activity.overridePendingTransition(0, 0)
        // Today stays at the bottom of the stack; the other tabs replace each other.
        if (activity !is MainActivity) activity.finish()
    }

    @Suppress("unused")
    fun visible(view: View, show: Boolean) {
        view.visibility = if (show) View.VISIBLE else View.GONE
    }
}
