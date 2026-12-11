package com.example.guardband.ui.welcome

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Color
import android.graphics.LinearGradient
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.example.guardband.R
import com.example.guardband.ui.welcome.WelcomeIllustrationGeometry.Face
import kotlin.math.max

/**
 * The Welcome screen's picture (Stitch mockup): Cebu City map down to a
 * curve (CSS rounded-bl-full), a green rim along its left edge and curve
 * with a soft glow, and three photo pins on it. Drawn here,
 * rather than shipped as one flattened image, so the rim stays sharp on
 * every screen and the pins stay on the map at every size
 * ([WelcomeIllustrationGeometry] places everything).
 *
 * Visual only: no data, nothing stored, no network. The map is a fixed
 * picture (`welcome_map`, OpenStreetMap data, credited on the screen) and
 * the faces are AI-generated (`welcome_face_1` to `_3`); none of it is a
 * real person or a real band. Decorative, so TalkBack skips it.
 */
class WelcomeIllustrationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val rimWidth = RIM_WIDTH_DP * density
    private val glowWidth = GLOW_WIDTH_DP * density
    private val pinRingWidth = PIN_RING_WIDTH_DP * density
    private val pinGapWidth = PIN_GAP_WIDTH_DP * density

    private val map: Bitmap = decode(R.drawable.welcome_map)
    private val faces: Map<Face, Bitmap> = mapOf(
        Face.FIRST to decode(R.drawable.welcome_face_1),
        Face.SECOND to decode(R.drawable.welcome_face_2),
        Face.THIRD to decode(R.drawable.welcome_face_3)
    )

    private val rimColor = ContextCompat.getColor(context, R.color.welcome_rim)
    private val glowColor = ContextCompat.getColor(context, R.color.welcome_rim_glow)
    private val inactiveColor = ContextCompat.getColor(context, R.color.welcome_pin_inactive)
    private val gapColor = ContextCompat.getColor(context, R.color.surface_bg)

    private val mapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val scrimPaint = Paint().apply {
        color = ContextCompat.getColor(context, R.color.welcome_map_scrim)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgeGlowPaint = Paint()
    private val edgeGlow = RectF()
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = rimWidth
        color = rimColor
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val greyFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })

    private val clip = Path()
    private val rim = Path()
    private val oval = RectF()
    private val pointer = Path()
    private val mapSource = Rect()
    private val mapTarget = RectF()
    private val shaderMatrix = Matrix()

    private var circle = WelcomeIllustrationGeometry.Circle(0f, 0f, 0f)
    private var pins: List<WelcomeIllustrationGeometry.Pin> = emptyList()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        circle = WelcomeIllustrationGeometry.circle(w.toFloat(), h.toFloat(), bottomPadding = glowWidth + rimWidth)
        pins = WelcomeIllustrationGeometry.pins(circle)

        val left = circle.centerX - circle.radius
        clip.reset()
        clip.addCircle(circle.centerX, circle.centerY, circle.radius, Path.Direction.CW)
        clip.addRect(left, 0f, w.toFloat(), circle.centerY, Path.Direction.CW)

        // The rim: down the left edge to the curve, then round to the bottom.
        oval.set(left, circle.centerY - circle.radius, circle.centerX + circle.radius, circle.centerY + circle.radius)
        rim.reset()
        rim.moveTo(left, 0f)
        rim.lineTo(left, circle.centerY)
        rim.arcTo(oval, 180f, -90f)

        // The map covers the whole shape, cropped to fill it (centre crop),
        // like an ImageView's centerCrop.
        mapTarget.set(max(0f, left), 0f, w.toFloat(), circle.centerY + circle.radius)
        centerCrop(map.width, map.height, mapTarget.width(), mapTarget.height(), mapSource)

        // The glow: fades out from the rim over glowWidth.
        val outer = circle.radius + glowWidth
        glowPaint.shader = if (outer > 0f) {
            RadialGradient(
                circle.centerX, circle.centerY, outer,
                intArrayOf(Color.TRANSPARENT, glowColor, Color.TRANSPARENT),
                floatArrayOf(0f, circle.radius / outer, 1f),
                Shader.TileMode.CLAMP
            )
        } else {
            null
        }
        // The same glow beside the straight left edge, when it is on screen.
        edgeGlow.set(left - glowWidth, 0f, left, circle.centerY)
        edgeGlowPaint.shader = if (left > 0f) {
            LinearGradient(
                edgeGlow.left, 0f, edgeGlow.right, 0f,
                Color.TRANSPARENT, glowColor, Shader.TileMode.CLAMP
            )
        } else {
            null
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (circle.radius <= 0f) return

        canvas.drawCircle(circle.centerX, circle.centerY, circle.radius + glowWidth, glowPaint)
        if (edgeGlowPaint.shader != null) canvas.drawRect(edgeGlow, edgeGlowPaint)

        canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(map, mapSource, mapTarget, mapPaint)
        canvas.drawRect(mapTarget, scrimPaint)
        canvas.restore()

        canvas.drawPath(rim, rimPaint)

        pins.forEach { drawPin(canvas, it) }
    }

    private fun drawPin(canvas: Canvas, pin: WelcomeIllustrationGeometry.Pin) {
        val accent = if (pin.face.greyed) inactiveColor else rimColor
        val r = pin.radius

        haloPaint.color = withAlpha(accent, HALO_ALPHA)
        canvas.drawCircle(pin.centerX, pin.centerY, r * WelcomeIllustrationGeometry.HALO_SCALE, haloPaint)

        // The pin's point, under the ring, so only its tip shows below it.
        pointer.reset()
        pointer.moveTo(pin.centerX - r * 0.17f, pin.centerY + r * 0.95f)
        pointer.lineTo(pin.centerX + r * 0.17f, pin.centerY + r * 0.95f)
        pointer.lineTo(pin.centerX, pin.centerY + r * 1.2f)
        pointer.close()
        pointerPaint.color = accent
        canvas.drawPath(pointer, pointerPaint)

        // The mockup's marker: an accent ring, a thin surface-coloured gap,
        // then the photo.
        ringPaint.color = accent
        canvas.drawCircle(pin.centerX, pin.centerY, r, ringPaint)
        ringPaint.color = gapColor
        canvas.drawCircle(pin.centerX, pin.centerY, r - pinRingWidth, ringPaint)

        val face = faces.getValue(pin.face)
        val photoRadius = r - pinRingWidth - pinGapWidth
        val scale = (photoRadius * 2f) / face.width
        shaderMatrix.setScale(scale, scale)
        shaderMatrix.postTranslate(pin.centerX - photoRadius, pin.centerY - photoRadius)
        facePaint.shader = BitmapShader(face, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(shaderMatrix)
        }
        facePaint.colorFilter = if (pin.face.greyed) greyFilter else null
        canvas.drawCircle(pin.centerX, pin.centerY, photoRadius, facePaint)
    }

    private fun decode(id: Int): Bitmap =
        checkNotNull(BitmapFactory.decodeResource(resources, id)) { "Welcome picture missing" }

    private companion object {
        const val RIM_WIDTH_DP = 2f
        const val GLOW_WIDTH_DP = 14f
        const val PIN_RING_WIDTH_DP = 4f
        const val PIN_GAP_WIDTH_DP = 2f
        /** The pin's halo: its accent colour at 15%, as in the mockup. */
        const val HALO_ALPHA = 38

        fun withAlpha(color: Int, alpha: Int): Int =
            Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

        /** The source rectangle of a [srcW] x [srcH] image that fills [dstW] x [dstH] when cropped. */
        fun centerCrop(srcW: Int, srcH: Int, dstW: Float, dstH: Float, out: Rect) {
            if (dstW <= 0f || dstH <= 0f) {
                out.set(0, 0, srcW, srcH)
                return
            }
            val dstAspect = dstW / dstH
            if (srcW.toFloat() / srcH > dstAspect) {
                val w = (srcH * dstAspect).toInt()
                val left = (srcW - w) / 2
                out.set(left, 0, left + w, srcH)
            } else {
                val h = (srcW / dstAspect).toInt()
                val top = (srcH - h) / 2
                out.set(0, top, srcW, top + h)
            }
        }
    }
}
