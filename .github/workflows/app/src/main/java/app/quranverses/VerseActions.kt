package app.quranverses

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Small building blocks for the plain-view screens (Search, Memorise, Favorites). */
object ScreenUi {

    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    fun card(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        background = GradientDrawable().apply {
            cornerRadius = dp(context, 16).toFloat()
            setColor(Color.WHITE)
            setStroke(dp(context, 1), 0xFFE4DCC8.toInt())
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(context, 12) }
    }

    fun text(context: Context, value: String, sp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(context).apply {
            text = value
            textSize = sp
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    fun pill(context: Context, label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 13f
        setTextColor(Color.WHITE)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(dp(context, 14), dp(context, 9), dp(context, 14), dp(context, 9))
        background = GradientDrawable().apply {
            cornerRadius = dp(context, 100).toFloat()
            setColor(0xFF0B5D4B.toInt())
        }
        setOnClickListener { onClick() }
    }

    /** Arabic, translation and reference in one card, with a row of action buttons underneath. */
    fun verseCard(
        context: Context, verse: Verse, language: String, actions: List<Pair<String, () -> Unit>>
    ): LinearLayout {
        val card = card(context)
        card.addView(TextView(context).apply {
            text = verse.arabic
            textSize = 22f
            setTextColor(0xFF1F2933.toInt())
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            setLineSpacing(0f, 1.4f)
        })
        verse.translation(language)?.let {
            card.addView(text(context, it, 14f, 0xFF1F2933.toInt()).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(context, 10), 0, 0)
            })
        }
        card.addView(text(context, verse.reference, 12f, 0xFF52606D.toInt()).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 8), 0, 0)
        })
        if (actions.isNotEmpty()) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, dp(context, 12), 0, 0)
            }
            for ((label, run) in actions) {
                row.addView(pill(context, label, run).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginStart = dp(context, 4); marginEnd = dp(context, 4) }
                })
            }
            card.addView(row)
        }
        return card
    }
}

/** What can be done with a verse: show it on Today, save it, memorise it, share it. */
object VerseActions {

    fun showOnToday(activity: Activity, verse: Verse) {
        val repo = VerseRepository(activity)
        repo.setCurrent(verse)
        if (repo.autoUpdate) VerseService.start(activity, VerseService.ACTION_REPUBLISH)
        QuranWidgetProvider.updateAll(activity.applicationContext)
        NavBar.go(activity, NavBar.Tab.TODAY)
    }

    fun share(activity: Activity, verse: Verse, language: String) {
        val text = buildString {
            append(verse.arabic)
            verse.translation(language)?.let { append("\n\n").append(it) }
            append("\n\n— ").append(verse.reference.replace("  ", " "))
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        try {
            activity.startActivity(Intent.createChooser(send, null))
        } catch (e: Exception) {
            Toast.makeText(activity, R.string.share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    fun toggleFavorite(activity: Activity, verse: Verse) {
        val nowSaved = Favorites.toggle(activity, verse)
        Toast.makeText(
            activity, if (nowSaved) R.string.saved_toast else R.string.removed_toast, Toast.LENGTH_SHORT
        ).show()
    }

    fun memorise(activity: Activity, verse: Verse) {
        val added = Memorise.add(activity, verse)
        Toast.makeText(
            activity, if (added) R.string.added_memorise else R.string.already_memorise, Toast.LENGTH_SHORT
        ).show()
    }

    /** A pop-up with the whole verse and the four actions. */
    fun show(activity: Activity, verse: Verse) {
        if (activity.isFinishing || activity.isDestroyed) return
        val language = VerseRepository(activity).language
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                ScreenUi.dp(activity, 20), ScreenUi.dp(activity, 18),
                ScreenUi.dp(activity, 20), ScreenUi.dp(activity, 12)
            )
        }
        box.addView(TextView(activity).apply {
            text = verse.arabic
            textSize = 24f
            setTextColor(0xFF1F2933.toInt())
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            setLineSpacing(0f, 1.4f)
        })
        verse.translation(language)?.let {
            box.addView(ScreenUi.text(activity, it, 15f, 0xFF1F2933.toInt()).apply {
                gravity = Gravity.CENTER
                setPadding(0, ScreenUi.dp(activity, 12), 0, 0)
            })
        }
        box.addView(ScreenUi.text(activity, verse.reference, 13f, 0xFF52606D.toInt()).apply {
            gravity = Gravity.CENTER
            setPadding(0, ScreenUi.dp(activity, 8), 0, ScreenUi.dp(activity, 8))
        })

        val dialog = AlertDialog.Builder(activity)
            .setView(ScrollView(activity).apply { addView(box) })
            .create()

        fun action(label: String, run: () -> Unit) {
            box.addView(ScreenUi.pill(activity, label) {
                dialog.dismiss()
                run()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ScreenUi.dp(activity, 8) }
            })
        }

        action(activity.getString(R.string.show_today)) { showOnToday(activity, verse) }
        action(
            activity.getString(
                if (Favorites.contains(activity, verse.globalNumber)) R.string.remove_fav else R.string.save_fav
            )
        ) { toggleFavorite(activity, verse) }
        action(activity.getString(R.string.memorise_this)) { memorise(activity, verse) }
        action(activity.getString(R.string.share)) { share(activity, verse, language) }
        dialog.show()
    }
}
