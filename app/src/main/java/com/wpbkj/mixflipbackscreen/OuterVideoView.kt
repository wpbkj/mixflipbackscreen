// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 WPBKJ

package com.wpbkj.mixflipbackscreen

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import java.io.File
import kotlin.math.hypot
import kotlin.math.min

/**
 * 视频版外屏内容视图：TextureView + MediaPlayer 循环播放，共用 OuterTransform。
 * 内屏预览传 interactive=true、showCameraMask=true；外屏 Presentation 传 interactive=false、
 * showCameraMask=false、muted=true。
 */
class OuterVideoView(
    context: Context,
    private val transform: OuterTransform,
    private val interactive: Boolean,
    private val showCameraMask: Boolean,
    private val outerWidth: Float,
    private val outerHeight: Float,
    private val cameras: List<CameraCircle>,
    private val muted: Boolean = false,
) : FrameLayout(context) {
    private val textureView = TextureView(context)
    private val maskView = CameraMaskOverlay(context, showCameraMask, outerWidth, outerHeight, cameras)
    private val matrix = Matrix()

    private var videoFile: File? = null
    private var pendingSeekMs = 0
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var videoWidth = 16
    private var videoHeight = 9
    private var listenerRegistered = false
    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 0f
    private var lastFocusX = 0f
    private var lastFocusY = 0f

    private val onChange = { updateMatrix() }

    init {
        addView(textureView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(maskView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        textureView.isClickable = false
        textureView.isFocusable = false
        maskView.isClickable = false
        isClickable = true
        clipChildren = true
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                startPlayerIfReady()
            }

            override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                updateMatrix()
            }

            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                stopPlayer()
                return true
            }

            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {}
        }
    }

    /**
     * 设置视频文件。重复设置同一个文件不会重启动播放，方便 Compose 在拖动缩放时反复 update。
     * @param startPositionMs 从预览视图当前进度开始，让内屏预览与外屏尽量同步。
     */
    fun setVideo(file: File, startPositionMs: Int = 0) {
        if (videoFile?.absolutePath == file.absolutePath) {
            startPlayerIfReady()
            return
        }
        stopPlayer()
        videoFile = file
        pendingSeekMs = startPositionMs.coerceAtLeast(0)
        val (w, h) = readVideoSize(file)
        if (w > 0 && h > 0) {
            videoWidth = w
            videoHeight = h
        }
        updateMatrix()
        startPlayerIfReady()
    }

    fun currentPositionMs(): Int = try {
        player?.currentPosition ?: 0
    } catch (t: Throwable) {
        0
    }

    fun release() {
        stopPlayer()
    }

    private fun readVideoSize(file: File): Pair<Int, Int> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            var w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            var h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                val t = w
                w = h
                h = t
            }
            if (w > 0 && h > 0) w to h else 0 to 0
        } catch (t: Throwable) {
            Log.e(TAG, "readVideoSize failed file=${file.name}", t)
            0 to 0
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun startPlayerIfReady() {
        if (player != null) return
        val file = videoFile ?: return
        if (!textureView.isAvailable) return
        val st = textureView.surfaceTexture ?: return
        try {
            val s = Surface(st)
            val mp = MediaPlayer()
            mp.setDataSource(file.absolutePath)
            mp.setSurface(s)
            mp.isLooping = true
            if (muted) mp.setVolume(0f, 0f)
            mp.setOnVideoSizeChangedListener { _, width, height ->
                if (width > 0 && height > 0) {
                    videoWidth = width
                    videoHeight = height
                    updateMatrix()
                }
            }
            mp.setOnPreparedListener { prepared ->
                if (player !== prepared) return@setOnPreparedListener
                try {
                    if (pendingSeekMs > 0) {
                        prepared.seekTo(pendingSeekMs)
                    }
                    pendingSeekMs = 0
                    prepared.start()
                } catch (t: Throwable) {
                    Log.e(TAG, "video start failed file=${file.name}", t)
                }
            }
            mp.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "MediaPlayer error what=$what extra=$extra file=${file.name}")
                stopPlayer()
                true
            }
            surface = s
            player = mp
            mp.prepareAsync()
        } catch (t: Throwable) {
            Log.e(TAG, "startPlayer failed file=${file.name}", t)
            stopPlayer()
        }
    }

    private fun stopPlayer() {
        val mp = player
        player = null
        try {
            mp?.setSurface(null)
        } catch (_: Throwable) {
        }
        try {
            mp?.reset()
        } catch (_: Throwable) {
        }
        try {
            mp?.release()
        } catch (_: Throwable) {
        }
        try {
            surface?.release()
        } catch (_: Throwable) {
        }
        surface = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!listenerRegistered) {
            transform.addListener(onChange)
            listenerRegistered = true
        }
        updateMatrix()
        startPlayerIfReady()
    }

    override fun onDetachedFromWindow() {
        if (listenerRegistered) {
            transform.removeListener(onChange)
            listenerRegistered = false
        }
        stopPlayer()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateMatrix()
    }

    private fun viewScale(): Float = min(width / outerWidth, height / outerHeight)
    private fun offsetX(): Float = (width - outerWidth * viewScale()) / 2f
    private fun offsetY(): Float = (height - outerHeight * viewScale()) / 2f

    private fun updateMatrix() {
        if (width <= 0 || height <= 0) return
        val scale = viewScale()
        val ox = offsetX()
        val oy = offsetY()
        val fitScale = fitScaleForRotation(
            outerWidth, outerHeight, videoWidth.toFloat(), videoHeight.toFloat(), transform.rotation
        )
        val total = fitScale * transform.userScale
        val drawW = videoWidth * total * scale
        val drawH = videoHeight * total * scale
        val centerX = ox + (outerWidth / 2f + transform.tx) * scale
        val centerY = oy + (outerHeight / 2f + transform.ty) * scale
        matrix.reset()
        matrix.postTranslate(-width / 2f, -height / 2f)
        matrix.postRotate(transform.rotation)
        matrix.postScale(drawW / width, drawH / height)
        matrix.postTranslate(centerX, centerY)
        textureView.setTransform(matrix)
    }

    private fun clampTranslation() {
        val total = transform.userScale
        val (effectiveWidth, effectiveHeight) = effectiveSizeForRotation(
            videoWidth.toFloat(), videoHeight.toFloat(), transform.rotation
        )
        val halfW = effectiveWidth * total / 2f
        val halfH = effectiveHeight * total / 2f
        val cx = outerWidth / 2f + transform.tx
        val cy = outerHeight / 2f + transform.ty
        val minCx = outerWidth * 0.15f - halfW
        val maxCx = outerWidth * 0.85f + halfW
        val minCy = outerHeight * 0.15f - halfH
        val maxCy = outerHeight * 0.85f + halfH
        if (minCx > maxCx || minCy > maxCy) return
        transform.tx = cx.coerceIn(minCx, maxCx) - outerWidth / 2f
        transform.ty = cy.coerceIn(minCy, maxCy) - outerHeight / 2f
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        val scale = viewScale()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    lastSpan = spanOf(event)
                    lastFocusX = (event.getX(0) + event.getX(1)) / 2f
                    lastFocusY = (event.getY(0) + event.getY(1)) / 2f
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val span = spanOf(event)
                    val focusX = (event.getX(0) + event.getX(1)) / 2f
                    val focusY = (event.getY(0) + event.getY(1)) / 2f
                    if (lastSpan > 1f && span > 1f) {
                        val factor = span / lastSpan
                        val newScale = (transform.userScale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
                        val applied = newScale / transform.userScale
                        val fxOuter = (focusX - offsetX()) / scale - outerWidth / 2f
                        val fyOuter = (focusY - offsetY()) / scale - outerHeight / 2f
                        transform.tx = fxOuter - (fxOuter - transform.tx) * applied
                        transform.ty = fyOuter - (fyOuter - transform.ty) * applied
                        transform.userScale = newScale
                    }
                    transform.tx += (focusX - lastFocusX) / scale
                    transform.ty += (focusY - lastFocusY) / scale
                    lastSpan = span
                    lastFocusX = focusX
                    lastFocusY = focusY
                    clampTranslation()
                    transform.notifyChanged()
                } else {
                    val dx = (event.x - lastX) / scale
                    val dy = (event.y - lastY) / scale
                    lastX = event.x
                    lastY = event.y
                    transform.tx += dx
                    transform.ty += dy
                    clampTranslation()
                    transform.notifyChanged()
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount > 1) {
                    val index = if (event.actionIndex == 0) 1 else 0
                    lastX = event.getX(index)
                    lastY = event.getY(index)
                }
            }
            MotionEvent.ACTION_UP -> {
                performClick()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun spanOf(event: MotionEvent): Float =
        hypot(
            (event.getX(0) - event.getX(1)).toDouble(),
            (event.getY(0) - event.getY(1)).toDouble()
        ).toFloat()

    companion object {
        private const val TAG = "OuterVideo"
        private const val MIN_SCALE = 0.2f
        private const val MAX_SCALE = 6f
    }
}

/** 预览中的摄像头示意圆，仅作为 View 覆盖层。 */
internal class CameraMaskOverlay(
    context: Context,
    private val showMask: Boolean,
    private val outerWidth: Float,
    private val outerHeight: Float,
    private val cameras: List<CameraCircle>
) : View(context) {
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(50, 0, 0, 0) }
    private val maskBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.argb(190, 255, 255, 255)
        pathEffect = DashPathEffect(floatArrayOf(16f, 12f), 0f)
    }
    private val lensPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(80, 0, 0, 0) }
    private val lensRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.argb(160, 235, 235, 245)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 235, 235, 245)
        textSize = 30f
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        if (!showMask) return
        val scale = min(width / outerWidth, height / outerHeight)
        val ox = (width - outerWidth * scale) / 2f
        val oy = (height - outerHeight * scale) / 2f
        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(scale, scale)
        for (camera in cameras) {
            canvas.drawCircle(camera.centerX, camera.centerY, camera.radius, maskPaint)
            canvas.drawCircle(camera.centerX, camera.centerY, camera.radius, maskBorderPaint)
            val lensRadius = camera.radius * 0.85f
            canvas.drawCircle(camera.centerX, camera.centerY, lensRadius, lensPaint)
            canvas.drawCircle(camera.centerX, camera.centerY, lensRadius, lensRingPaint)
        }
        val labelX = cameras.maxOfOrNull { it.centerX } ?: 0f
        val labelY = (cameras.maxOfOrNull { it.centerY + it.radius } ?: 0f) + 34f
        canvas.drawText("摄像头区（示意）", labelX, labelY, labelPaint)
        canvas.restore()
    }
}
