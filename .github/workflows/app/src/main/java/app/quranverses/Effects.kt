package app.quranverses

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Soft drifting lights and twinkling stars behind the verse.
 *  - the lights shift a little as the phone is tilted
 *  - touching the screen sends a ring of light out from the finger ([burst])
 * Drawn at about 30 frames a second, and only while the screen is showing. Brightness 0 switches it off.
 */
class AmbientLightView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs), SensorEventListener {

    private class Orb(
        val cx: Float, val cy: Float, val radius: Float,
        val speed: Float, val phase: Float, val amp: Float, val depth: Float
    )

    private class Star(val x: Float, val y: Float, val size: Float, val phase: Float, val speed: Float)
    private class Ripple(val x: Float, val y: Float, val start: Long)

    private var color = Color.WHITE
    private var level = 60

    private val orbs = ArrayList<Orb>()
    private val orbPaints = ArrayList<Paint>()
    private val stars = ArrayList<Star>()
    private val ripples = ArrayList<Ripple>()

    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val startTime = SystemClock.uptimeMillis()

    // Phone tilt, smoothed, -1..1
    private var tiltX = 0f
    private var tiltY = 0f
    private var listening = false

    /** [brightness] is 0..100. Does nothing if the phone has animations switched off. */
    fun configure(newColor: Int, brightness: Int) {
        val scale = Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        )
        val newLevel = if (scale == 0f) 0 else brightness.coerceIn(0, 100)
        val changed = newColor != color || newLevel != level
        color = newColor
        level = newLevel
        visibility = if (level == 0) View.GONE else View.VISIBLE
        if (changed) {
            rebuild()
            invalidate()
        }
        updateSensor()
    }

    /** A ring of light spreading out from a touch. */
    fun burst(x: Float, y: Float) {
        if (level == 0) return
        ripples.add(Ripple(x, y, SystemClock.uptimeMillis()))
        if (ripples.size > 6) ripples.removeAt(0)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuild()
    }

    private fun rebuild() {
        orbs.clear()
        orbPaints.clear()
        stars.clear()
        if (width == 0 || height == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val rnd = Random(11)
        repeat(5) {
            val radius = w * (0.35f + rnd.nextFloat() * 0.35f)
            orbs.add(
                Orb(
                    cx = w * rnd.nextFloat(), cy = h * rnd.nextFloat(), radius = radius,
                    speed = 0.15f + rnd.nextFloat() * 0.25f, phase = rnd.nextFloat() * 6.28f,
                    amp = w * (0.08f + rnd.nextFloat() * 0.12f), depth = 0.4f + rnd.nextFloat() * 0.9f
                )
            )
            orbPaints.add(Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    0f, 0f, radius,
                    ThemeUi.withAlpha(color, 45), ThemeUi.withAlpha(color, 0),
                    Shader.TileMode.CLAMP
                )
            })
        }
        repeat(36) {
            stars.add(
                Star(
                    x = w * rnd.nextFloat(), y = h * rnd.nextFloat(),
                    size = 0.8f + rnd.nextFloat() * 1.6f,
                    phase = rnd.nextFloat() * 6.28f, speed = 0.8f + rnd.nextFloat() * 1.4f
                )
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (level == 0 || orbs.isEmpty()) return

        val now = SystemClock.uptimeMillis()
        val t = (now - startTime) / 1000f
        val strength = level / 100f
        val density = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()

        for (i in orbs.indices) {
            val o = orbs[i]
            val x = o.cx + sin(t * o.speed + o.phase) * o.amp - tiltX * w * 0.12f * o.depth
            val y = o.cy + cos(t * o.speed * 0.8f + o.phase) * o.amp + tiltY * h * 0.08f * o.depth
            val paint = orbPaints[i]
            paint.alpha = (255 * strength * (0.65f + 0.35f * sin(t * 0.9f + o.phase))).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(x, y)
            canvas.drawCircle(0f, 0f, o.radius, paint)
            canvas.restore()
        }

        for (s in stars) {
            val twinkle = 0.5f + 0.5f * sin(t * s.speed + s.phase)
            starPaint.color = ThemeUi.withAlpha(color, (twinkle * strength * 90).toInt())
            canvas.drawCircle(
                s.x - tiltX * w * 0.03f, s.y + tiltY * h * 0.02f,
                s.size * density * (0.6f + 0.6f * twinkle), starPaint
            )
        }

        val iter = ripples.iterator()
        while (iter.hasNext()) {
            val r = iter.next()
            val age = (now - r.start) / RIPPLE_MS.toFloat()
            if (age >= 1f) {
                iter.remove()
                continue
            }
            val fade = 1f - age
            ringPaint.strokeWidth = (1f + 5f * fade) * density
            ringPaint.color = ThemeUi.withAlpha(color, (fade * 80 * maxOf(strength, 0.5f)).toInt())
            canvas.drawCircle(r.x, r.y, age * w * 0.7f, ringPaint)
            ringPaint.strokeWidth = (1f + 2f * fade) * density
            ringPaint.color = ThemeUi.withAlpha(color, (fade * 45 * maxOf(strength, 0.5f)).toInt())
            canvas.drawCircle(r.x, r.y, age * w * 0.45f, ringPaint)
        }

        postInvalidateDelayed(FRAME_MS)
    }

    // ---- tilt ----------------------------------------------------------------------

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateSensor()
    }

    override fun onDetachedFromWindow() {
        stopListening()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) {
            updateSensor()
            invalidate()
        } else {
            stopListening()
        }
    }

    private fun updateSensor() {
        if (level == 0 || !isAttachedToWindow || windowVisibility != View.VISIBLE) {
            stopListening()
            return
        }
        if (listening) return
        val manager = context.getSystemService(SensorManager::class.java) ?: return
        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        listening = manager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
    }

    private fun stopListening() {
        if (!listening) return
        listening = false
        context.getSystemService(SensorManager::class.java)?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val targetX = (event.values[0] / 9.8f).coerceIn(-1f, 1f)
        val targetY = ((event.values[1] / 9.8f) - 0.7f).coerceIn(-1f, 1f)
        tiltX += (targetX - tiltX) * 0.08f
        tiltY += (targetY - tiltY) * 0.08f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val FRAME_MS = 33L
        const val RIPPLE_MS = 1100L
    }
}

/** A slow breathing glow around the verse panel. */
class GlowPulse(private val card: View) {
    private var animator: ValueAnimator? = null
    private var runningAccent = 0
    private var runningLevel = -1

    /** Start, change or stop the glow to match the current theme and brightness. */
    fun update(look: Look) {
        val accent = look.theme.accent
        val level = look.lightLevel
        if (animator?.isRunning == true && accent == runningAccent && level == runningLevel) return
        stop()
        if (level == 0) return
        runningAccent = accent
        runningLevel = level
        val width = ThemeUi.dp(card.context, 2).toInt()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { a ->
                val fraction = a.animatedValue as Float
                val percent = (15f + 75f * fraction * level / 100f).toInt()
                (card.background as? GradientDrawable)?.setStroke(width, ThemeUi.withAlpha(accent, percent))
            }
            start()
        }
    }

    fun stop() {
        animator?.cancel()
        animator = null
        runningLevel = -1
    }
}
