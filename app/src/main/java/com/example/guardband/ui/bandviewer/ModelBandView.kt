package com.example.guardband.ui.bandviewer

import android.annotation.SuppressLint
import android.content.Context
import android.view.Choreographer
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.TextureView
import android.view.View
import com.example.guardband.R
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.View.BlendMode
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils
import java.nio.ByteBuffer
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
 * - **Pinch (2 fingers):** Scales smoothly around the centered pivot when [zoomEnabled] is true,
 *   clamped to `[MIN_ZOOM, MAX_ZOOM]` without shifting the center anchor or clipping.
 * - **Double-tap:** Resets rotation and zoom to the centered front-facing resting pose.
 * - No automatic idle spinning or continuous rotation; no panning drift.
 *
 * When [interactive] is false ("Have a GuardBand?" onboarding step):
 * - Displays the static, centered front-facing 3D model with zoom and rotation disabled.
 */
@SuppressLint("ViewConstructor")
internal class ModelBandView(
    context: Context,
    private val assetName: String = MODEL_ASSET,
    private val interactive: Boolean = true,
    private val zoomEnabled: Boolean = interactive
) : TextureView(context), BandViewer {

    override val view: View get() = this

    private val choreographer = Choreographer.getInstance()
    private val modelViewer: ModelViewer = ModelViewer(this)
    private var keyLightEntity: Int = 0
    private var fillLightEntity: Int = 0
    private var indirectLight: IndirectLight? = null

    private var modelCenterX = 0f
    private var modelCenterY = 0f
    private var modelCenterZ = 0f
    private var unitScale = 1f

    private var active = false
    private var yawRad = DEFAULT_YAW_RAD
    private var pitchRad = DEFAULT_PITCH_RAD
    private var zoomScale = 1f

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isScaling = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                if (!zoomEnabled) return false
                isScaling = true
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (!zoomEnabled) return false
                zoomScale = (zoomScale * detector.scaleFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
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
            override fun onDoubleTap(e: MotionEvent): Boolean {
                resetView()
                return true
            }
        }
    )

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!active) return
            choreographer.postFrameCallback(this)
            ,modelViewer.render(frameTimeNanos)
        }
    }

    init {
        isOpaque = false
        contentDescription = context.getString(R.string.cd_band_viewer)

        configureScene()
        loadGlbFromAssets(assetName)
        resetView()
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
        yawRad = DEFAULT_YAW_RAD
        pitchRad = DEFAULT_PITCH_RAD
        zoomScale = 1f
        applyModelTransform()
    }

    private fun applyModelTransform() {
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
        val cy = cos(yawRad)
        val sy = sin(yawRad)
        val rotY = floatArrayOf(
            cy, 0f, -sy, 0f,
            0f, 1f, 0f, 0f,
            sy, 0f, cy, 0f,
            0f, 0f, 0f, 1f
        )

        val cp = cos(pitchRad)
        val sp = sin(pitchRad)
        // Positive pitch tilts the top of the band toward the viewer (+Z).
        val rotX = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, cp, sp, 0f,
            0f, -sp, cp, 0f,
            0f, 0f, 0f, 1f
        )

        // 3. Apply zoom scale around origin and place centered in front of ModelViewer's camera (0, 0, 0).
        val effectiveZoom = if (zoomEnabled) zoomScale else 1f
        val zoomAndPlace = floatArrayOf(
            effectiveZoom, 0f, 0f, 0f,
            0f, effectiveZoom, 0f, 0f,
            0f, 0f, effectiveZoom, 0f,
            0f, 0f, -DEFAULT_MODEL_DISTANCE, 1f
        )

        val rotated = multiply4x4(rotX, multiply4x4(rotY, centerAndScale))
        val finalTransform = multiply4x4(zoomAndPlace, rotated)
        tm.setTransform(rootInstance, finalTransform)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false

        if (zoomEnabled) {
            scaleDetector.onTouchEvent(event)
        }
        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                activePointerId = event.getPointerId(0)
                lastTouchX = event.x
                lastTouchY = event.y
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_MOVE -> {
                if (!isScaling && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        val x = event.getX(idx)
                        val y = event.getY(idx)
                        val dx = x - lastTouchX
                        val dy = y - lastTouchY
                        lastTouchX = x
                        lastTouchY = y

                        val scale = if (width > 0) (2f * Math.PI.toFloat()) / (width * 1.15f) else DEFAULT_ROTATE_SENSITIVITY
                        yawRad += dx * scale
                        pitchRad = (pitchRad + dy * scale).coerceIn(-MAX_PITCH_RAD, MAX_PITCH_RAD)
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

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                activePointerId = MotionEvent.INVALID_POINTER_ID
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    override fun setActive(active: Boolean) {
        if (this.active == active) return
        this.active = active
        if (active) {
            choreographer.postFrameCallback(frameCallback)
        } else {
            choreographer.removeFrameCallback(frameCallback)
        }
    }

    override fun release() {
        setActive(false)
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
