package com.example.guardband.ui.bandviewer

import android.annotation.SuppressLint
import android.content.Context
import android.view.Choreographer
import android.view.GestureDetector
import android.view.MotionEvent
import android.animation.ValueAnimator
import android.os.Build
import android.provider.Settings
import android.view.ScaleGestureDetector
import android.view.TextureView
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import com.example.guardband.R
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.View.BlendMode
import com.google.android.filament.android.UiHelper
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Real-time 3D `.glb` viewer for the GuardBand model on a translucent [TextureView].
 *
 * Normalizes the loaded model's bounding box to unit extent and places it centered
 * in front of the camera at `-DEFAULT_MODEL_DISTANCE` so the entire wristband fits
 * cleanly in the viewport without clipping.
 *
 * When [interactive] is true (Device tab):
 * - **Drag (1 finger):** Orbits/rotates the centered model strictly in response to user touch.
 *   The drag is claimed from the parent only once the finger has clearly moved sideways
 *   (past the touch slop), so the Device tab's vertical scroll still starts on the band.
 *   **Let go while moving and it coasts** that way, slowing to a stop ([ModelMotion]).
 * - **Pinch (2 fingers):** Scales smoothly around the centered pivot when [zoomEnabled] is true,
 *   clamped to `[MIN_ZOOM, MAX_ZOOM]` without shifting the center anchor or clipping.
 * - **Double-tap:** Eases the zoom in to [ModelMotion.ZOOMED_IN], or back out to 1×.
 * - **Tap:** a click on [view], which the host handles (the Device tab enlarges the band).
 * - No automatic idle spinning; no panning drift.
 *
 * **[view] is a clipping frame around the TextureView** (2026-12-15), so the host can grow
 * or shrink the band's space every frame without resizing the GL surface (which would
 * reallocate its buffers and stall on Filament's resize each frame). The TextureView stays
 * at [setLargestHeight], centred in the frame and clipped by it; the camera's focal length
 * is scaled by frame height / surface height, which scales the whole picture about its
 * centre, so the band looks exactly as it would on a surface the frame's size.
 *
 * When [interactive] is false, it shows the static, centered front-facing model.
 *
 * **It draws on demand, never in a loop.** A frame is drawn only after something changed
 * (a touch, a reset, a resize, becoming active), for [SETTLE_FRAMES] frames, plus while the
 * surface is not ready yet or the model is still loading. A band standing still costs nothing.
 *
 * **Filament tears itself down on detach.** `ModelViewer` destroys its engine, scene and
 * renderer when this view leaves the window, and a Fragment detaches its view *before*
 * `onDestroyView`. So [release] after a detach touches nothing of the engine's: calling into
 * a destroyed Scene throws `IllegalStateException`. Once detached, the viewer cannot be reused.
 */
@SuppressLint("ViewConstructor")
internal class ModelBandView(
    context: Context,
    private val assetName: String = MODEL_ASSET,
    private val interactive: Boolean = true,
    private val zoomEnabled: Boolean = interactive
) : TextureView(context), BandViewer {

    /** What the host puts on screen: this TextureView inside its clipping frame. */
    override val view: View get() = frame

    private val choreographer = Choreographer.getInstance()
    // Ours, not ModelViewer's default, so a frame can ask whether the surface is ready.
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private val modelViewer: ModelViewer = ModelViewer(this, uiHelper = uiHelper)
    private var keyLightEntity: Int = 0
    private var fillLightEntity: Int = 0
    private var indirectLight: IndirectLight? = null

    private var modelCenterX = 0f
    private var modelCenterY = 0f
    private var modelCenterZ = 0f
    private var unitScale = 1f

    private var active = false
    /** True once Filament has destroyed its engine on detach; nothing may call into it. */
    private var engineGone = false
    /** A frame callback is posted and not yet run, so another is never posted on top. */
    private var framePending = false
    /** Frames still to draw after the last change, once the surface is ready and loaded. */
    private var framesLeft = 0
    private val motion = ModelMotion(
        defaultYaw = DEFAULT_YAW_RAD,
        defaultPitch = DEFAULT_PITCH_RAD,
        maxPitch = MAX_PITCH_RAD,
        minZoom = MIN_ZOOM,
        maxZoom = MAX_ZOOM
    )
    /** ModelViewer's own focal length, for a frame as tall as the surface. */
    private val baseFocalLength = modelViewer.cameraFocalLength
    /** The frame's height over the surface's: the share of the surface on screen. */
    private var frameFraction = 1f
    private var velocityTracker: VelocityTracker? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isScaling = false
    /** The gesture is ours: a clear sideways drag, or a pinch. Until then the parent may scroll. */
    private var claimed = false
    /** The band turned under the finger since the last pinch (or since it went down). */
    private var rotating = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                if (!zoomEnabled) return false
                isScaling = true
                rotating = false
                claim()
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (!zoomEnabled) return false
                motion.scaleBy(detector.scaleFactor)
                applyModelTransform()
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                isScaling = false
            }
        }
    ).apply {
        isQuickScaleEnabled = false
    }

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            // Confirmed, so the first tap of a double-tap is not also a tap.
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                frame.performClick()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (!zoomEnabled) return false
                motion.toggleZoom(animatorsEnabled())
                applyModelTransform()
                return true
            }
        }
    )

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            framePending = false
            if (!active || engineGone) return
            // A coast or a zoom on its way: move it on, which asks for the frames after.
            if (motion.step(frameTimeNanos)) applyModelTransform()
            syncFocalLength()
            val ready = uiHelper.isReadyToRender
            // Returns at once while the surface is not ready, so this costs nothing then.
            modelViewer.render(frameTimeNanos)
            val loading = modelViewer.asset != null && modelViewer.progress < 1f
            if (!ready || loading) {
                // Waiting on the surface or the model: ask again next frame, the change
                // that asked for a render is still owed in full.
                scheduleFrame()
                return
            }
            framesLeft--
            if (framesLeft > 0) scheduleFrame()
        }
    }

    /** Created in init, after everything it reads. */
    private val frame: Frame

    init {
        isOpaque = false
        // The frame is what TalkBack reads and clicks; the surface inside it is not.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        frame = Frame(context).apply {
            contentDescription = context.getString(R.string.cd_band_viewer)
        }

        configureScene()
        loadGlbFromAssets(assetName)
        resetView()

        // Added after ModelViewer's own detach listener, which destroys the engine.
        addOnAttachStateChangeListener(object : OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) {
                setActive(false)
                engineGone = true
                // The engine freed the light components and the IBL; only the entity ids,
                // which belong to the process-wide EntityManager, are still ours to free.
                if (keyLightEntity != 0) EntityManager.get().destroy(keyLightEntity)
                if (fillLightEntity != 0) EntityManager.get().destroy(fillLightEntity)
                keyLightEntity = 0
                fillLightEntity = 0
                indirectLight = null
            }
        })
    }

    /** Draws the next [SETTLE_FRAMES] frames, after something on screen changed. */
    private fun requestRender() {
        framesLeft = SETTLE_FRAMES
        scheduleFrame()
    }

    private fun scheduleFrame() {
        if (!active || engineGone || framePending) return
        framePending = true
        choreographer.postFrameCallback(frameCallback)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        requestRender()
    }

    private fun claim() {
        if (claimed) return
        claimed = true
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun configureScene() {
        val engine = modelViewer.engine
        val scene = modelViewer.scene
        val view = modelViewer.view

        view.blendMode = BlendMode.TRANSLUCENT
        modelViewer.renderer.clearOptions = modelViewer.renderer.clearOptions.apply {
            clear = true
            clearColor = floatArrayOf(0f, 0f, 0f, 0f)
        }

        // Uniform IBL so dark materials and metallic clasps keep detail from all angles.
        indirectLight = IndirectLight.Builder()
            .irradiance(1, floatArrayOf(0.85f, 0.85f, 0.85f))
            .intensity(28_000f)
            .build(engine)
        scene.indirectLight = indirectLight

        // Key light (upper front-right)
        keyLightEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(1.0f, 0.98f, 0.95f)
            .intensity(95_000f)
            .direction(-0.4f, -0.7f, -0.6f)
            .castShadows(false)
            .build(engine, keyLightEntity)
        scene.addEntity(keyLightEntity)

        // Cool fill/rim light (rear-left)
        fillLightEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(0.85f, 0.92f, 1.0f)
            .intensity(45_000f)
            .direction(0.6f, 0.3f, 0.7f)
            .castShadows(false)
            .build(engine, fillLightEntity)
        scene.addEntity(fillLightEntity)
    }

    private fun loadGlbFromAssets(name: String) {
        val bytes = context.assets.open(name).use { it.readBytes() }
        val buffer = ByteBuffer.allocateDirect(bytes.size).apply {
            put(bytes)
            rewind()
        }
        modelViewer.loadModelGlb(buffer)

        val asset = modelViewer.asset ?: return
        val box = asset.boundingBox
        val center = box.center
        val halfExtent = box.halfExtent
        modelCenterX = center[0]
        modelCenterY = center[1]
        modelCenterZ = center[2]

        val maxHalfExtent = max(halfExtent[0], max(halfExtent[1], halfExtent[2])).coerceAtLeast(1e-4f)
        // Normalize max dimension to 1.0 unit so the full band fits cleanly in the camera frustum.
        unitScale = 0.5f / maxHalfExtent
    }

    override fun resetView() {
        motion.reset()
        applyModelTransform()
    }

    override fun setLargestHeight(px: Int) {
        if (px == frame.largestHeight) return
        frame.largestHeight = px
        frame.requestLayout()
    }

    /** The frame was laid out at [frameHeight] with the surface [surfaceHeight] tall. */
    private fun onFrameLaidOut(frameHeight: Int, surfaceHeight: Int) {
        if (frameHeight <= 0 || surfaceHeight <= 0) return
        val fraction = (frameHeight.toFloat() / surfaceHeight).coerceIn(0.05f, 1f)
        if (fraction == frameFraction) return
        frameFraction = fraction
        requestRender()
    }

    /**
     * Scales the picture to the frame (see the class comment). Only once Filament has a
     * viewport: the setter recomputes the projection from it, and ModelViewer's own resize
     * then reuses the value set here.
     */
    private fun syncFocalLength() {
        val viewport = modelViewer.view.viewport
        if (viewport.width <= 0 || viewport.height <= 0) return
        val focal = baseFocalLength * frameFraction
        if (modelViewer.cameraFocalLength != focal) modelViewer.cameraFocalLength = focal
    }

    private fun applyModelTransform() {
        if (engineGone) return
        val asset = modelViewer.asset ?: return
        val tm = modelViewer.engine.transformManager
        val rootInstance = tm.getInstance(asset.root)
        if (rootInstance == 0) return

        // 1. Center raw mesh at origin and normalize to unit extent.
        val centerAndScale = floatArrayOf(
            unitScale, 0f, 0f, 0f,
            0f, unitScale, 0f, 0f,
            0f, 0f, unitScale, 0f,
            -modelCenterX * unitScale, -modelCenterY * unitScale, -modelCenterZ * unitScale, 1f
        )

        // 2. Orbit around origin (yaw around Y, pitch around X).
        val cy = cos(motion.yaw)
        val sy = sin(motion.yaw)
        val rotY = floatArrayOf(
            cy, 0f, -sy, 0f,
            0f, 1f, 0f, 0f,
            sy, 0f, cy, 0f,
            0f, 0f, 0f, 1f
        )

        val cp = cos(motion.pitch)
        val sp = sin(motion.pitch)
        // Positive pitch tilts the top of the band toward the viewer (+Z).
        val rotX = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, cp, sp, 0f,
            0f, -sp, cp, 0f,
            0f, 0f, 0f, 1f
        )

        // 3. Apply zoom scale around origin and place centered in front of ModelViewer's camera (0, 0, 0).
        val effectiveZoom = if (zoomEnabled) motion.zoom else 1f
        val zoomAndPlace = floatArrayOf(
            effectiveZoom, 0f, 0f, 0f,
            0f, effectiveZoom, 0f, 0f,
            0f, 0f, effectiveZoom, 0f,
            0f, 0f, -DEFAULT_MODEL_DISTANCE, 1f
        )

        val rotated = multiply4x4(rotX, multiply4x4(rotY, centerAndScale))
        val finalTransform = multiply4x4(zoomAndPlace, rotated)
        tm.setTransform(rootInstance, finalTransform)
        requestRender()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false

        if (zoomEnabled) {
            scaleDetector.onTouchEvent(event)
        }
        gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            velocityTracker?.recycle()
            velocityTracker = VelocityTracker.obtain()
        }
        velocityTracker?.addMovement(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // A finger on the band catches a coast where it is.
                motion.hold()
                rotating = false
                // Not claimed yet: a vertical drag is the parent ScrollView's, which
                // intercepts it and sends this view a cancel.
                claimed = false
                activePointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
                lastTouchX = event.x
                lastTouchY = event.y
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (zoomEnabled) claim()
            }

            MotionEvent.ACTION_MOVE -> {
                if (!isScaling && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx >= 0 && !claimed) {
                        val x = event.getX(idx)
                        val y = event.getY(idx)
                        val fromDownX = x - downX
                        if (abs(fromDownX) > touchSlop && abs(fromDownX) > abs(y - downY)) {
                            claim()
                            // Start rotating from here, so the slop is not a jump.
                            lastTouchX = x
                            lastTouchY = y
                        }
                    } else if (idx >= 0) {
                        val x = event.getX(idx)
                        val y = event.getY(idx)
                        val dx = x - lastTouchX
                        val dy = y - lastTouchY
                        lastTouchX = x
                        lastTouchY = y

                        val scale = radiansPerPixel()
                        motion.rotateBy(dx * scale, dy * scale)
                        rotating = true
                        applyModelTransform()
                    }
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val pointerIndex = event.actionIndex
                val pointerId = event.getPointerId(pointerIndex)
                if (pointerId == activePointerId) {
                    val newIndex = if (pointerIndex == 0) 1 else 0
                    if (newIndex < event.pointerCount) {
                        activePointerId = event.getPointerId(newIndex)
                        lastTouchX = event.getX(newIndex)
                        lastTouchY = event.getY(newIndex)
                    }
                } else {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        lastTouchX = event.getX(idx)
                        lastTouchY = event.getY(idx)
                    }
                }
            }

            MotionEvent.ACTION_UP -> {
                // A rotating drag lets go into a coast; a pinch, a tap or a scroll does not.
                val tracker = velocityTracker
                if (rotating && !isScaling && !scaleDetector.isInProgress && tracker != null) {
                    tracker.computeCurrentVelocity(1000)
                    val scale = radiansPerPixel()
                    motion.release(
                        tracker.getXVelocity(activePointerId) * scale,
                        tracker.getYVelocity(activePointerId) * scale,
                        animatorsEnabled()
                    )
                    if (motion.isMoving) requestRender()
                }
                endGesture()
            }

            MotionEvent.ACTION_CANCEL -> endGesture()
        }
        return true
    }

    private fun endGesture() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        if (claimed) parent?.requestDisallowInterceptTouchEvent(false)
        claimed = false
        rotating = false
        velocityTracker?.recycle()
        velocityTracker = null
    }

    /** One full turn per 1.15 view widths. */
    private fun radiansPerPixel(): Float =
        if (width > 0) (2f * Math.PI.toFloat()) / (width * 1.15f) else DEFAULT_ROTATE_SENSITIVITY

    private fun animatorsEnabled(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ValueAnimator.areAnimatorsEnabled()
        } else {
            Settings.Global.getFloat(
                context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
            ) != 0f
        }

    override fun setActive(active: Boolean) {
        if (engineGone && active) return
        if (this.active == active) return
        this.active = active
        if (active) {
            requestRender()
        } else {
            choreographer.removeFrameCallback(frameCallback)
            framePending = false
            // Nothing coasts on unseen.
            motion.hold()
        }
    }

    override fun release() {
        setActive(false)
        velocityTracker?.recycle()
        velocityTracker = null
        // Detached first (the Fragment case): Filament already destroyed the engine and
        // everything in it, and the detach listener freed the light entities.
        if (engineGone) return
        val engine = modelViewer.engine
        if (keyLightEntity != 0) {
            modelViewer.scene.removeEntity(keyLightEntity)
            engine.destroyEntity(keyLightEntity)
            EntityManager.get().destroy(keyLightEntity)
            keyLightEntity = 0
        }
        if (fillLightEntity != 0) {
            modelViewer.scene.removeEntity(fillLightEntity)
            engine.destroyEntity(fillLightEntity)
            EntityManager.get().destroy(fillLightEntity)
            fillLightEntity = 0
        }
        indirectLight?.let {
            modelViewer.scene.indirectLight = null
            engine.destroyIndirectLight(it)
            indirectLight = null
        }
        modelViewer.destroyModel()
    }

    /**
     * Clips the TextureView to the host's space for the band. The surface is laid out at
     * [largestHeight] (or the frame's own height, if taller), centred, so a frame that grows
     * or shrinks only changes what is clipped and the focal length, never the surface.
     */
    private inner class Frame(context: Context) : ViewGroup(context) {

        var largestHeight = 0

        init {
            clipChildren = true
            addView(this@ModelBandView)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            setMeasuredDimension(w, h)
            getChildAt(0).measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(max(h, largestHeight), MeasureSpec.EXACTLY)
            )
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val child = getChildAt(0)
            val h = b - t
            val surfaceHeight = child.measuredHeight
            val top = (h - surfaceHeight) / 2
            child.layout(0, top, r - l, top + surfaceHeight)
            onFrameLaidOut(h, surfaceHeight)
        }

        override fun shouldDelayChildPressedState(): Boolean = false
    }

    companion object {
        const val MODEL_ASSET = "guardband.glb"
        // Matches the upright front-side profile pose from the reference Blender view:
        // dark sculpted upper housing + green indicator on top, grey/slate strap center,
        // and "GUARDBAND" clasp at the bottom.
        private const val DEFAULT_YAW_RAD = 1.83f
        private const val DEFAULT_PITCH_RAD = 0.35f
        // Placed at -2.2f in front of ModelViewer's camera at (0, 0, 0) (45 deg vFOV)
        // so the full unit-normalized wristband fits comfortably with breathing room.
        private const val DEFAULT_MODEL_DISTANCE = 2.2f
        private const val MIN_ZOOM = 0.75f
        private const val MAX_ZOOM = 2.2f
        private const val MAX_PITCH_RAD = 1.25f
        private const val DEFAULT_ROTATE_SENSITIVITY = 0.008f
        // Frames drawn after a change. More than one, because Filament may skip a frame
        // (beginFrame returns false while the GPU is behind) and a TextureView can show the
        // first frame late; a few at 60 fps is still under a tenth of a second.
        private const val SETTLE_FRAMES = 4

        /**
         * Returns true when `guardband.glb` is bundled in assets and Filament's native
         * libraries can be loaded (returns false on Robolectric/JVM unit test hosts).
         */
        fun isAvailable(context: Context): Boolean {
            return try {
                Utils.init()
                context.assets.open(MODEL_ASSET).close()
                true
            } catch (_: Throwable) {
                false
            }
        }

        private fun multiply4x4(a: FloatArray, b: FloatArray): FloatArray {
            val out = FloatArray(16)
            for (col in 0..3) {
                for (row in 0..3) {
                    out[col * 4 + row] =
                        a[0 * 4 + row] * b[col * 4 + 0] +
                        a[1 * 4 + row] * b[col * 4 + 1] +
                        a[2 * 4 + row] * b[col * 4 + 2] +
                        a[3 * 4 + row] * b[col * 4 + 3]
                }
            }
            return out
        }
    }
}
