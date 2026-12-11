package com.example.guardband.ui.track

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.LifecycleOwner
import coil.imageLoader
import coil.request.Disposable
import coil.request.ImageRequest
import coil.size.Size
import coil.transform.Transformation
import com.example.guardband.R
import com.example.guardband.ui.avatar.AvatarPhoto
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Draws the band's marker: a round face (the photo, or initials on brand
 * green) inside a thin surface rim and a coloured ring, two soft halos of
 * the ring's colour behind it, and a short pointer underneath whose tip is
 * the band's position. See `docs/osmdroid.md` §5.4. Styled from the Stitch
 * Track mockups (2026-12-12).
 *
 * Geometry, in dp: a 44 dp face, a 2 dp surface rim and a 4 dp ring (56 dp
 * across), halos 80 and 96 dp across, and a pointer 9 dp tall and 14 dp
 * wide. The bitmap is about 100 dp square and the tip sits at its horizontal
 * centre: give the Marker [anchorU], [anchorV], which are computed from the
 * rounded pixel size so the tip lands on the position to the pixel. The
 * halos are only drawn: a tap counts only on the face ([faceCenterAbovePx],
 * [hitRadiusPx]), so they never hide an alert pin from a finger.
 *
 * **[bind] draws only when the face changes.** The initials version is drawn
 * at once, on the calling thread (one small bitmap), and handed to [onIcon],
 * so the marker is never blank and nothing waits on the network. If the face
 * has a photo, Coil loads it off the main thread and [Composer.photo] runs
 * there too, as a Coil [Transformation]; the composed marker lands in Coil's
 * memory cache keyed by the link, so a re-created Track view gets it back
 * without decoding or drawing again. A failed or offline load keeps the
 * initials. Nothing here recycles a bitmap: Coil owns the photo ones, and an
 * initials one lives as long as the drawable that holds it.
 *
 * **Ring styles** ([RingStyle], the face pin's [PinStyle] since 2026-12-11):
 * brand green; red for an unanswered panic; and STALE, a grey, 75%-opaque
 * face in a grey ring with grey halos, for a band last seen long ago (the
 * Fragment also labels it "Last seen", so grey is never the only sign; it
 * was a dashed ring on a faded marker until 2026-12-12); and ACKNOWLEDGED
 * (2026-12-11), the full-colour face in an
 * amber ring (`alert_low_battery`, the Acknowledged chip's colour) with a
 * 1 dp darker outline ([acknowledgedOutline]) and a check badge at its top
 * right (the Fragment adds "Acknowledged · Last seen", so amber is never the
 * only sign). Each style is cached apart in Coil.
 *
 * The link is never logged, and nothing is stored beyond Coil's own caches,
 * the same ones the Device tab's avatar already uses.
 *
 * One per Track view. Call [release] from `onDestroyView`.
 */
internal class BandMarkerIcon(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val onIcon: (Drawable) -> Unit,
) {

    /** Ring visual state for a wearer's marker on the map. */
    enum class RingStyle {
        NORMAL, SELECTED, PANIC,

        /** Last seen long ago: grey face at 75%, grey ring and halos. */
        STALE,

        /** A panic someone is on: amber ring, darker 1 dp outline, check badge. */
        ACKNOWLEDGED;

        companion object {
            /** The ring for the face pin's [PinStyle]. */
            fun of(style: PinStyle): RingStyle = when (style) {
                PinStyle.PANIC -> PANIC
                PinStyle.ACKNOWLEDGED -> ACKNOWLEDGED
                PinStyle.STALE -> STALE
                PinStyle.LIVE -> NORMAL
            }
        }
    }

    private val composer = Composer(context)

    /** Where the pointer's tip is in the icon; the Marker's anchor. */
    val anchorU: Float get() = composer.anchorU
    val anchorV: Float get() = composer.anchorV

    /** The info window's anchor: the top of the ring, not of the halos. */
    val infoAnchorV: Float get() = composer.infoAnchorV

    /** How far above the tip the face's centre is, in pixels, for a hit test. */
    val faceCenterAbovePx: Float get() = composer.faceCenterAbovePx

    /** The radius a tap must fall within, round the face's centre, in pixels. */
    val hitRadiusPx: Float get() = composer.ringRadius

    private var face: BandMarkerFace? = null
    private var ringStyle: RingStyle = RingStyle.NORMAL
    private var request: Disposable? = null

    fun bind(next: BandMarkerFace, style: RingStyle = RingStyle.NORMAL) {
        if (next == face && style == ringStyle) return
        face = next
        ringStyle = style
        request?.dispose()
        request = null

        onIcon(drawable(composer.initials(next.initials, style)))

        val url = next.photoUrl ?: return
        request = context.imageLoader.enqueue(
            ImageRequest.Builder(context)
                .data(url)
                .size(AvatarPhoto.SIZE_PX)
                .allowHardware(false)
                .transformations(composer.transformationFor(style))
                .lifecycle(lifecycleOwner)
                .target(onSuccess = { result ->
                    // Only the face+style that asked; a newer bind disposed the rest.
                    if (face == next && ringStyle == style) onIcon(result)
                })
                .build()
        )
    }

    fun release() {
        request?.dispose()
        request = null
        face = null
        ringStyle = RingStyle.NORMAL
    }

    private fun drawable(bitmap: Bitmap): Drawable = BitmapDrawable(context.resources, bitmap)

    /** Draws both versions of the marker. Also builds Coil's [Transformation] per [RingStyle]. */
    private class Composer(context: Context) {

        private val density = context.resources.displayMetrics.density
        private fun px(dp: Float) = dp * density

        private val pad = px(PAD_DP)
        val ringRadius = px(FACE_DP / 2 + RIM_DP + RING_DP)
        private val rimRadius = px(FACE_DP / 2 + RIM_DP)
        private val faceRadius = px(FACE_DP / 2)
        private val haloInner = px(HALO_INNER_DP / 2)
        private val haloOuter = px(HALO_OUTER_DP / 2)
        private val cx = pad + haloOuter
        private val cy = pad + haloOuter
        private val tipY = cy + ringRadius + px(POINTER_DP)
        private val width = (2 * (pad + haloOuter)).toInt()
        private val height = (maxOf(tipY, cy + haloOuter) + pad).toInt()

        /** The tip as fractions of the bitmap, from the rounded pixel size, not the dp. */
        val anchorU = cx / width
        val anchorV = tipY / height
        val infoAnchorV = (cy - ringRadius) / height
        val faceCenterAbovePx = tipY - cy

        private val brandGreen = ContextCompat.getColor(context, R.color.brand_green)
        private val liveRing = ContextCompat.getColor(context, R.color.brand_primary)
        private val panicRed = ContextCompat.getColor(context, R.color.alert_panic)
        private val selectedRing = ContextCompat.getColor(context, R.color.brand_primary_dark)
        private val staleRing = ContextCompat.getColor(context, R.color.text_secondary)
        private val rimColor = ContextCompat.getColor(context, R.color.surface_elevated)
        private val ackAmber = ContextCompat.getColor(context, R.color.alert_low_battery)
        private val ackOutline = acknowledgedOutline(ackAmber)
        private val typeface = ResourcesCompat.getFont(context, R.font.inter_semibold)
        private val glyph = ContextCompat.getDrawable(context, R.drawable.ic_profile)?.mutate()
        private val dpi = context.resources.displayMetrics.densityDpi

        private val transformations = RingStyle.entries.associateWith { style ->
            object : Transformation {
                override val cacheKey = "GuardBandMarker-v3-$dpi-${style.name}-$rimColor"
                override suspend fun transform(input: Bitmap, size: Size): Bitmap = photo(input, style)
            }
        }

        fun transformationFor(style: RingStyle): Transformation = transformations.getValue(style)

        fun initials(text: String, style: RingStyle = RingStyle.NORMAL): Bitmap = compose(style) { canvas ->
            canvas.drawCircle(cx, cy, faceRadius, fill(if (style == RingStyle.STALE) STALE_FACE else brandGreen))
            if (text.isEmpty()) {
                drawGlyph(canvas)
            } else {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textAlign = Paint.Align.CENTER
                    typeface = this@Composer.typeface
                    textSize = px(if (text.length > 2) 14f else 17f)
                }
                val baseline = cy - (paint.descent() + paint.ascent()) / 2
                canvas.drawText(text, cx, baseline, paint)
            }
        }

        /** [source] centre-cropped into the face circle. Runs on Coil's thread. */
        fun photo(source: Bitmap, style: RingStyle = RingStyle.NORMAL): Bitmap = compose(style) { canvas ->
            val diameter = 2 * faceRadius
            val scale = diameter / minOf(source.width, source.height)
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(
                    cx - source.width * scale / 2,
                    cy - source.height * scale / 2
                )
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    .apply { setLocalMatrix(matrix) }
                if (style == RingStyle.STALE) {
                    colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
                    alpha = STALE_PHOTO_ALPHA
                }
            }
            canvas.drawCircle(cx, cy, faceRadius, paint)
        }

        /** The halos, the ring, pointer and shadow, the rim, then [face] on top. */
        private fun compose(style: RingStyle, face: (Canvas) -> Unit): Bitmap {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val ringColor = when (style) {
                RingStyle.PANIC -> panicRed
                RingStyle.SELECTED -> selectedRing
                RingStyle.ACKNOWLEDGED -> ackAmber
                RingStyle.STALE -> staleRing
                RingStyle.NORMAL -> liveRing
            }

            // Two soft halos of the ring's colour, the larger fainter.
            canvas.drawCircle(cx, cy, haloOuter, fill(withAlpha(ringColor, HALO_OUTER_ALPHA)))
            canvas.drawCircle(cx, cy, haloInner, fill(withAlpha(ringColor, HALO_INNER_ALPHA)))

            val halfBase = px(POINTER_BASE_DP / 2)
            // The pointer starts inside the ring, so ring and pointer are one shape.
            val shoulderY = cy + ringRadius - px(RING_DP)
            val outline = Path().apply {
                addCircle(cx, cy, ringRadius, Path.Direction.CW)
                moveTo(cx - halfBase, shoulderY)
                lineTo(cx + halfBase, shoulderY)
                lineTo(cx, tipY)
                close()
            }
            val ring = fill(ringColor).apply {
                setShadowLayer(px(SHADOW_RADIUS_DP), 0f, px(SHADOW_DY_DP), SHADOW_COLOR)
            }
            canvas.drawPath(outline, ring)
            if (style == RingStyle.ACKNOWLEDGED) {
                // Amber is light: the outline keeps the ring's edge on a light map.
                canvas.drawPath(outline, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = px(ACK_OUTLINE_DP)
                    color = ackOutline
                })
            }

            // The thin surface rim between the ring and the face.
            canvas.drawCircle(cx, cy, rimRadius, fill(rimColor))
            face(canvas)
            if (style == RingStyle.ACKNOWLEDGED) drawCheckBadge(canvas)
            return bitmap
        }

        /**
         * ACKNOWLEDGED's badge: an amber disc with a white check, in a white
         * rim, at the face's top right. Drawn with a Path rather than a shared
         * drawable, because [photo] runs on Coil's thread.
         */
        private fun drawCheckBadge(canvas: Canvas) {
            val offset = (ringRadius - px(BADGE_INSET_DP)) * DIAGONAL
            val bx = cx + offset
            val by = cy - offset
            canvas.drawCircle(bx, by, px(BADGE_DP / 2), fill(Color.WHITE))
            canvas.drawCircle(bx, by, px(BADGE_DP / 2 - BADGE_RIM_DP), fill(ackAmber))
            val check = Path().apply {
                moveTo(bx - px(3f), by)
                lineTo(bx - px(0.9f), by + px(2.2f))
                lineTo(bx + px(3.1f), by - px(2.1f))
            }
            canvas.drawPath(check, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = px(1.8f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = Color.WHITE
            })
        }

        private fun drawGlyph(canvas: Canvas) {
            val drawable = glyph ?: return
            val half = max(faceRadius * 0.55f, 1f)
            drawable.setTint(Color.WHITE)
            drawable.setBounds(
                (cx - half).toInt(), (cy - half).toInt(),
                (cx + half).toInt(), (cy + half).toInt()
            )
            drawable.draw(canvas)
        }

        private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

        private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
    }

    private companion object {
        const val FACE_DP = 44f
        const val RIM_DP = 2f
        const val RING_DP = 4f
        const val POINTER_DP = 9f
        const val POINTER_BASE_DP = 14f
        const val PAD_DP = 2f

        /** The halos (Stitch): 80 dp at 20%, 96 dp at 15%. */
        const val HALO_INNER_DP = 80f
        const val HALO_OUTER_DP = 96f
        const val HALO_INNER_ALPHA = 0x33
        const val HALO_OUTER_ALPHA = 0x26
        const val SHADOW_RADIUS_DP = 3f
        const val SHADOW_DY_DP = 1f
        const val SHADOW_COLOR = 0x55000000

        /** STALE's grey initials face, and its photo's opacity (75%). */
        const val STALE_FACE = 0xFF9E9E9E.toInt()
        const val STALE_PHOTO_ALPHA = 0xBF

        /** ACKNOWLEDGED's outline and badge. DESIGN: Jul */
        const val ACK_OUTLINE_DP = 1f
        const val BADGE_DP = 16f
        const val BADGE_RIM_DP = 1.5f
        const val BADGE_INSET_DP = 4f
        const val DIAGONAL = 0.70710677f
    }
}

/**
 * The share of each channel [acknowledgedOutline] keeps: 55%, i.e. 45% of
 * the way to black.
 */
internal const val ACK_OUTLINE_KEEP = 0.55f

/**
 * The 1 dp outline around ACKNOWLEDGED's amber ring, derived from the amber
 * (2026-12-11) rather than a colour token of its own: each channel times
 * [ACK_OUTLINE_KEEP], rounded, fully opaque. `#F5A100` gives `#875900`; the
 * dark theme's `#FFC857` gives `#8C6E30`. Pure, so it is a JVM test.
 */
internal fun acknowledgedOutline(amber: Int): Int {
    fun channel(shift: Int) = (((amber shr shift) and 0xFF) * ACK_OUTLINE_KEEP).roundToInt()
    return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}
