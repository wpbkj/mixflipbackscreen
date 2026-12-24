// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 WPBKJ

package com.wpbkj.mixflipbackscreen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AnimatedImageDrawable
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** 预览与外屏共用的图片变换状态（单位：外屏像素）。 */
class OuterTransform {
    var userScale = 1f
    var tx = 0f
    var ty = 0f
    var rotation = 0f
    private val listeners = mutableListOf<() -> Unit>()

    fun addListener(listener: () -> Unit) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun notifyChanged() {
        listeners.toList().forEach { it() }
    }
}

internal fun normalizeRotation(value: Float): Float {
    val r = value % 360f
    return if (r < 0f) r + 360f else r
}

/** 素材旋转后的轴对齐尺寸（外屏像素）。 */
internal fun effectiveSizeForRotation(width: Float, height: Float, rotation: Float): Pair<Float, Float> {
    val radians = Math.toRadians(rotation.toDouble())
    val c = abs(cos(radians)).toFloat()
    val s = abs(sin(radians)).toFloat()
    return (width * c + height * s) to (width * s + height * c)
}

internal fun fitScaleForRotation(
    outerWidth: Float,
    outerHeight: Float,
    mediaWidth: Float,
    mediaHeight: Float,
    rotation: Float,
): Float {
    val (effectiveWidth, effectiveHeight) =
        effectiveSizeForRotation(mediaWidth, mediaHeight, rotation)
    if (effectiveWidth <= 0f || effectiveHeight <= 0f) return 1f
    return min(outerWidth / effectiveWidth, outerHeight / effectiveHeight)
}

/** 实机照片校准出的摄像头圆形遮挡（外屏逻辑像素，投放态坐标系）。 */
data class CameraCircle(val centerX: Float, val centerY: Float, val radius: Float)

/**
 * 按外屏坐标系绘制图片。内屏预览传 interactive=true、showCameraMask=true，
 * 外屏 Presentation 传 interactive=false、showCameraMask=false，两者共用同一个 OuterTransform。
 */
class OuterImageView(
    context: Context,
    private val transform: OuterTransform,
    private val interactive: Boolean,
    private val showCameraMask: Boolean,
    private val outerWidth: Float,
    private val outerHeight: Float,
    private val cameras: List<CameraCircle>,
) : View(context) {
    private var bitmap: Bitmap? = null
    private var animated: AnimatedImageDrawable? = null
    private var mediaWidth = 0
    private var mediaHeight = 0
    private val matrix = Matrix()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    // 摄像头区域只是示意：半透明，避免挡住实际能显示内容的周边区域。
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
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.rgb(90, 90, 100)
    }
    private val screenPath = Path()
    private val screenRect = RectF()
    private val onChange = { invalidate() }
    private var listenerRegistered = false
    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 0f
    private var lastFocusX = 0f
    private var lastFocusY = 0f

    fun setImage(image: Bitmap?) {
        clearAnimated()
        bitmap = image
        if (image != null) {
            mediaWidth = image.width
            mediaHeight = image.height
        } else {
            mediaWidth = 0
            mediaHeight = 0
        }
        invalidate()
    }

    /** 显示循环动图（GIF / 动态 WebP）。只会启动 drawable，重复播放由 drawable 自己完成。 */
    fun setAnimatedDrawable(drawable: AnimatedImageDrawable?) {
        if (drawable === animated && drawable != null) return
        clearAnimated()
        bitmap = null
        animated = drawable
        if (drawable != null) {
            mediaWidth = drawable.intrinsicWidth
            mediaHeight = drawable.intrinsicHeight
            drawable.callback = this
            drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            drawable.start()
        } else {
            mediaWidth = 0
            mediaHeight = 0
        }
        invalidate()
    }

    private fun clearAnimated() {
        animated?.let {
            it.stop()
            it.callback = null
        }
        animated = null
    }

    private fun hasMedia(): Boolean = bitmap != null || animated != null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!listenerRegistered) {
            transform.addListener(onChange)
            listenerRegistered = true
        }
        animated?.start()
    }

    override fun onDetachedFromWindow() {
        if (listenerRegistered) {
            transform.removeListener(onChange)
            listenerRegistered = false
        }
        animated?.stop()
        super.onDetachedFromWindow()
    }

    private fun viewScale(): Float = min(width / outerWidth, height / outerHeight)
    private fun offsetX(): Float = (width - outerWidth * viewScale()) / 2f
    private fun offsetY(): Float = (height - outerHeight * viewScale()) / 2f

    private fun clampTranslation() {
        if (!hasMedia()) return
        val total = transform.userScale
        val (effectiveWidth, effectiveHeight) =
            effectiveSizeForRotation(mediaWidth.toFloat(), mediaHeight.toFloat(), transform.rotation)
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
        if (!interactive || !hasMedia()) return false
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

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val scale = viewScale()
        val ox = offsetX()
        val oy = offsetY()
        screenRect.set(ox, oy, ox + outerWidth * scale, oy + outerHeight * scale)
        val radius = 60f * scale
        screenPath.reset()
        screenPath.addRoundRect(screenRect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(screenPath)
        val bmp = bitmap
        val anim = animated
        val fitScale = fitScaleForRotation(
            outerWidth, outerHeight, mediaWidth.toFloat(), mediaHeight.toFloat(), transform.rotation
        )
        if (bmp != null) {
            val total = fitScale * transform.userScale
            matrix.reset()
            matrix.postTranslate(-bmp.width / 2f, -bmp.height / 2f)
            matrix.postRotate(transform.rotation)
            matrix.postScale(total, total)
            matrix.postTranslate(outerWidth / 2f + transform.tx, outerHeight / 2f + transform.ty)
            matrix.postScale(scale, scale)
            matrix.postTranslate(ox, oy)
            canvas.drawBitmap(bmp, matrix, bitmapPaint)
        } else if (anim != null) {
            val total = fitScale * transform.userScale
            matrix.reset()
            matrix.postRotate(transform.rotation)
            matrix.postScale(total, total)
            matrix.postTranslate(outerWidth / 2f + transform.tx, outerHeight / 2f + transform.ty)
            matrix.postScale(scale, scale)
            matrix.postTranslate(ox, oy)
            canvas.save()
            canvas.concat(matrix)
            anim.setBounds(
                -mediaWidth / 2,
                -mediaHeight / 2,
                mediaWidth / 2,
                mediaHeight / 2
            )
            anim.draw(canvas)
            canvas.restore()
        }
        if (showCameraMask) drawCameraMask(canvas, scale, ox, oy)
        canvas.restore()
        if (showCameraMask) canvas.drawRoundRect(screenRect, radius, radius, borderPaint)
    }

    private fun drawCameraMask(canvas: Canvas, scale: Float, ox: Float, oy: Float) {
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

    companion object {
        private const val MIN_SCALE = 0.2f
        private const val MAX_SCALE = 6f
    }
}
