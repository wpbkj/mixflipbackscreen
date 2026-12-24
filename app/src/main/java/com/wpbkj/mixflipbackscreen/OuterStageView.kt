// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 WPBKJ

package com.wpbkj.mixflipbackscreen

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import java.io.File
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * 组合多个素材组件、多个文字组件、背景色、摄像头遮罩与选择框的画布。
 * 内屏预览和外屏 Presentation 共享同一个 SceneState，修改会实时同步。
 */
class OuterStageView(
    context: Context,
    val scene: SceneState,
    private val interactive: Boolean,
    private val showCameraMask: Boolean,
    private val outerWidth: Float,
    private val outerHeight: Float,
    private val cameras: List<CameraCircle>,
    private val historyDir: File,
    var onEditText: (String) -> Unit = {},
    var onBackgroundTap: () -> Unit = {},
) : FrameLayout(context) {

    private val mediaViews = LinkedHashMap<String, View>()
    private val textViews = LinkedHashMap<String, StageTextView>()
    private val sceneListener: () -> Unit = { syncScene() }

    private var viewScale = 1f
    private var offsetX = 0f
    private var offsetY = 0f

    private val maskFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val maskStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f
        pathEffect = DashPathEffect(floatArrayOf(16f, 12f), 0f)
    }
    private val maskInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val maskTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 24f
    }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f
        color = Color.WHITE
    }
    private val frameShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.argb(170, 0, 0, 0)
    }
    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(210, 0, 0, 0)
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    // 触摸/手势状态
    private var gestureMode = MODE_NONE
    private var downOuterX = 0f
    private var downOuterY = 0f
    private var downSelection: Selection? = null
    private var downHit: Selection? = null
    private var dragTarget: Selection? = null
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragInitialX = 0f
    private var dragInitialY = 0f
    private var dragStarted = false

    private var pinchTarget: Selection? = null
    private var pinchAll = false
    private var initialMedias: List<MediaItem> = emptyList()
    private var initialTexts: List<TextItem> = emptyList()
    private var initialSpan = 0f
    private var initialAngle = 0f
    private var initialFocusX = 0f
    private var initialFocusY = 0f
    private var initialCenterX = 0f
    private var initialCenterY = 0f
    private var initialScale = 1f
    private var initialFontSize = 96f
    private var initialRotation = 0f
    private var suppressUntilUp = false

    private var lastTapId: String? = null
    private var lastTapTime = 0L

    init {
        setWillNotDraw(false)
        isClickable = interactive
        clipChildren = true
        scene.addListener(sceneListener)
        syncScene()
    }

    fun syncScene() {
        val desired = LinkedHashMap<String, View>()
        for (m in scene.medias) {
            val view = mediaViews[m.id] ?: createMediaView(m).also {
                mediaViews[m.id] = it
                addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }
            (view as? StageImageView)?.setItem(m)
            (view as? StageVideoView)?.setItem(m)
            desired[m.id] = view
        }
        val removeMedia = mediaViews.keys.filter { it !in desired }
        for (id in removeMedia) {
            val v = mediaViews.remove(id) ?: continue
            (v as? StageVideoView)?.release()
            removeView(v)
        }
        for (t in scene.texts) {
            val view = textViews.getOrPut(t.id) {
                StageTextView(context, outerWidth, outerHeight).also {
                    addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                }
            }
            view.setItem(t)
        }
        val removeTexts = textViews.keys.filter { id -> scene.texts.none { it.id == id } }
        for (id in removeTexts) {
            val v = textViews.remove(id) ?: continue
            removeView(v)
        }
        // 层级严格按添加先后（order）；后添加的组件在上。
        for (sel in scene.componentOrder()) {
            if (sel.text) textViews[sel.id]?.let { bringChildToFront(it) }
            else mediaViews[sel.id]?.let { bringChildToFront(it) }
        }
        invalidate()
    }

    private fun createMediaView(m: MediaItem): View =
        if (m.isVideo) {
            StageVideoView(context, outerWidth, outerHeight, historyDir, muted = !interactive)
        } else {
            StageImageView(context, outerWidth, outerHeight, historyDir)
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scene.addListener(sceneListener)
        syncScene()
    }

    override fun onDetachedFromWindow() {
        scene.removeListener(sceneListener)
        for (v in mediaViews.values) (v as? StageVideoView)?.release()
        super.onDetachedFromWindow()
    }

    private fun updateViewport() {
        if (width <= 0 || height <= 0) return
        viewScale = min(width / outerWidth, height / outerHeight)
        offsetX = (width - outerWidth * viewScale) / 2f
        offsetY = (height - outerHeight * viewScale) / 2f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateViewport()
    }

    private fun outerX(viewX: Float) = (viewX - offsetX) / viewScale.coerceAtLeast(0.0001f)
    private fun outerY(viewY: Float) = (viewY - offsetY) / viewScale.coerceAtLeast(0.0001f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(scene.backgroundColor)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = interactive

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        handleTouch(event)
        return true
    }

    private fun handleTouch(event: MotionEvent) {
        updateViewport()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onDown(event)
            MotionEvent.ACTION_POINTER_DOWN -> onPointerDown(event)
            MotionEvent.ACTION_MOVE -> onMove(event)
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount <= 2) suppressUntilUp = true
            }
            MotionEvent.ACTION_UP -> onUp(event)
            MotionEvent.ACTION_CANCEL -> resetGesture()
        }
    }

    private fun onDown(event: MotionEvent) {
        val ox = outerX(event.x)
        val oy = outerY(event.y)
        downOuterX = ox
        downOuterY = oy
        downSelection = scene.selected
        downHit = scene.hitComponent(ox, oy, outerWidth)
        dragStarted = false
        suppressUntilUp = false
        gestureMode = MODE_DRAG
        dragTarget = null
        pinchTarget = null
        pinchAll = false
        val geom = scene.selectedGeometry(outerWidth)
        if (geom != null && isOnDeleteHandle(geom, ox, oy)) {
            gestureMode = MODE_DELETE
            scene.removeComponent(geom.selection)
            return
        }
    }

    private fun onPointerDown(event: MotionEvent) {
        if (event.pointerCount < 2) return
        dragStarted = false
        gestureMode = MODE_PINCH
        startPinch(event)
    }

    /** 选中组件时缩放/旋转该组件；焦点在背景（未选中任何组件）时整体变换所有组件。 */
    private fun startPinch(event: MotionEvent) {
        val target = if (scene.selected == null) null else (downSelection ?: downHit)
        pinchTarget = target
        pinchAll = target == null
        val p0 = pointerOuter(event, 0)
        val p1 = pointerOuter(event, 1)
        initialSpan = hypot(p1.first - p0.first, p1.second - p0.second)
        initialAngle = Math.toDegrees(
            atan2((p1.second - p0.second).toDouble(), (p1.first - p0.first).toDouble())
        ).toFloat()
        initialFocusX = (p0.first + p1.first) / 2f
        initialFocusY = (p0.second + p1.second) / 2f
        if (pinchAll) {
            initialMedias = scene.medias
            initialTexts = scene.texts
            initialCenterX = initialFocusX
            initialCenterY = initialFocusY
            initialScale = 1f
            initialFontSize = 1f
            initialRotation = 0f
            return
        }
        if (target == null) return
        val m = scene.findMedia(target.id)
        val t = scene.findText(target.id)
        val cx: Float
        val cy: Float
        val rot: Float
        if (target.text) {
            if (t == null) {
                pinchTarget = null
                return
            }
            initialFontSize = t.fontSize
            initialScale = 1f
            cx = t.x
            cy = t.y
            rot = t.rotation
        } else {
            if (m == null) {
                pinchTarget = null
                return
            }
            initialScale = m.scale
            initialFontSize = 1f
            cx = m.x
            cy = m.y
            rot = m.rotation
        }
        initialCenterX = cx
        initialCenterY = cy
        initialRotation = rot
    }

    private fun pointerOuter(event: MotionEvent, index: Int): Pair<Float, Float> =
        outerX(event.getX(index)) to outerY(event.getY(index))

    private fun onMove(event: MotionEvent) {
        if (suppressUntilUp) return
        if (event.pointerCount >= 2) {
            if (gestureMode != MODE_PINCH) {
                // 第二根手指落在文字框外时也要继续操作当前选中组件
                gestureMode = MODE_PINCH
                dragStarted = false
                startPinch(event)
            }
            applyPinch(event)
            return
        }
        if (gestureMode != MODE_DRAG) return
        val ox = outerX(event.x)
        val oy = outerY(event.y)
        val dx = ox - downOuterX
        val dy = oy - downOuterY
        val slop = 8f
        if (!dragStarted) {
            if (hypot(dx.toDouble(), dy.toDouble()) < slop) return
            dragStarted = true
            val hit = downHit
            if (hit == null) {
                scene.setSelected(null)
                gestureMode = MODE_NONE
                return
            }
            scene.setSelected(hit)
            dragTarget = hit
            if (hit.text) {
                val t = scene.findText(hit.id) ?: return
                dragInitialX = t.x
                dragInitialY = t.y
            } else {
                val m = scene.findMedia(hit.id) ?: return
                dragInitialX = m.x
                dragInitialY = m.y
            }
            dragStartX = ox
            dragStartY = oy
        }
        val target = dragTarget ?: return
        val nx = (dragInitialX + ox - dragStartX).coerceIn(0f, outerWidth)
        val ny = (dragInitialY + oy - dragStartY).coerceIn(0f, outerHeight)
        if (target.text) {
            scene.updateText(target.id) { it.copy(x = nx, y = ny) }
        } else {
            scene.updateMedia(target.id) { it.copy(x = nx, y = ny) }
        }
    }

    private fun applyPinch(event: MotionEvent) {
        if (event.pointerCount < 2) return
        val p0 = pointerOuter(event, 0)
        val p1 = pointerOuter(event, 1)
        val span = hypot(p1.first - p0.first, p1.second - p0.second)
        if (initialSpan <= 0.001f || span <= 0.001f) return
        val angle = Math.toDegrees(
            atan2((p1.second - p0.second).toDouble(), (p1.first - p0.first).toDouble())
        ).toFloat()
        val focusX = (p0.first + p1.first) / 2f
        val focusY = (p0.second + p1.second) / 2f
        val factor = (span / initialSpan).coerceIn(0.05f, 20f)
        val deltaAngle = angle - initialAngle
        if (pinchAll) {
            val newMedias = initialMedias.map { m ->
                val offset = rotatePoint(m.x, m.y, initialFocusX, initialFocusY, deltaAngle)
                m.copy(
                    x = (focusX + (offset.x - initialFocusX) * factor),
                    y = (focusY + (offset.y - initialFocusY) * factor),
                    scale = (m.scale * factor).coerceIn(0.02f, 80f),
                    rotation = m.rotation + deltaAngle,
                )
            }
            val newTexts = initialTexts.map { t ->
                val offset = rotatePoint(t.x, t.y, initialFocusX, initialFocusY, deltaAngle)
                t.copy(
                    x = (focusX + (offset.x - initialFocusX) * factor),
                    y = (focusY + (offset.y - initialFocusY) * factor),
                    fontSize = (t.fontSize * factor).coerceIn(6f, 2400f),
                    rotation = t.rotation + deltaAngle,
                )
            }
            scene.applySceneTransform(newMedias, newTexts)
            return
        }
        val target = pinchTarget ?: return
        // 围绕手势焦点：原本中心相对初始焦点的向量先按 factor 缩放、再按 deltaAngle 旋转，
        // 随后再加上当前焦点，从而实现“边缩放边旋转边挪动”。
        val offset = rotatePoint(initialCenterX, initialCenterY, initialFocusX, initialFocusY, deltaAngle)
        val newX = (focusX + (offset.x - initialFocusX) * factor).coerceIn(0f, outerWidth)
        val newY = (focusY + (offset.y - initialFocusY) * factor).coerceIn(0f, outerHeight)
        val newRotation = initialRotation + deltaAngle
        if (target.text) {
            scene.updateText(target.id) {
                it.copy(
                    x = newX,
                    y = newY,
                    fontSize = (initialFontSize * factor).coerceIn(6f, 2400f),
                    rotation = newRotation,
                )
            }
        } else {
            scene.updateMedia(target.id) {
                it.copy(
                    x = newX,
                    y = newY,
                    scale = (initialScale * factor).coerceIn(0.02f, 80f),
                    rotation = newRotation,
                )
            }
        }
    }

    private fun onUp(event: MotionEvent) {
        if (gestureMode == MODE_DELETE) {
            resetGesture()
            return
        }
        val ox = outerX(event.x)
        val oy = outerY(event.y)
        val moved = hypot((ox - downOuterX).toDouble(), (oy - downOuterY).toDouble())
        val wasPinch = gestureMode == MODE_PINCH
        if (!wasPinch && !suppressUntilUp && !dragStarted && moved < 12f) {
            val hit = downHit
            if (hit == null) {
                scene.setSelected(null)
                lastTapId = null
                onBackgroundTap()
            } else if (hit.text) {
                val now = System.currentTimeMillis()
                val isDoubleTap = lastTapId == hit.id && now - lastTapTime <= 380L
                scene.setSelected(hit)
                if (isDoubleTap) {
                    lastTapId = null
                    onEditText(hit.id)
                } else {
                    lastTapId = hit.id
                    lastTapTime = now
                }
            } else {
                scene.setSelected(hit)
                lastTapId = null
            }
        }
        resetGesture()
    }

    private fun resetGesture() {
        gestureMode = MODE_NONE
        dragStarted = false
        suppressUntilUp = false
        dragTarget = null
        pinchTarget = null
        pinchAll = false
        invalidate()
    }

    private fun isOnDeleteHandle(geom: SelectedGeometry, ox: Float, oy: Float): Boolean {
        val local = worldToLocal(ox, oy, geom.centerX, geom.centerY, geom.rotation)
        val dx = local.x - geom.halfWidth
        val dy = local.y + geom.halfHeight
        return hypot(dx.toDouble(), dy.toDouble()) <= 52.0
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        updateViewport()
        if (showCameraMask) drawCameraMask(canvas)
        if (interactive) drawSelection(canvas)
    }

    private fun drawCameraMask(canvas: Canvas) {
        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(viewScale, viewScale)
        val light = isLightBackground(scene.backgroundColor)
        val ink = if (light) Color.BLACK else Color.WHITE
        val r = Color.red(ink)
        val g = Color.green(ink)
        val b = Color.blue(ink)
        maskFillPaint.color = Color.argb(44, r, g, b)
        maskStrokePaint.color = Color.argb(205, r, g, b)
        maskInnerPaint.color = Color.argb(165, r, g, b)
        maskTextPaint.color = Color.argb(205, r, g, b)
        maskTextPaint.setShadowLayer(
            5f, 0f, 0f,
            if (light) Color.argb(220, 255, 255, 255) else Color.argb(200, 0, 0, 0)
        )
        for (c in cameras) {
            canvas.drawCircle(c.centerX, c.centerY, c.radius, maskFillPaint)
            canvas.drawCircle(c.centerX, c.centerY, c.radius, maskStrokePaint)
            val inner = c.radius * 0.85f
            canvas.drawCircle(c.centerX, c.centerY, inner, maskInnerPaint)
        }
        val minX = cameras.minOf { it.centerX - it.radius }
        val maxX = cameras.maxOf { it.centerX + it.radius }
        val maxY = cameras.maxOf { it.centerY + it.radius }
        val labelX = (minX + maxX) / 2f
        val labelY = maxY + 34f
        canvas.drawText("摄像头区（示意）", labelX, labelY, maskTextPaint)
        canvas.restore()
    }

    private fun drawSelection(canvas: Canvas) {
        val geom = scene.selectedGeometry(outerWidth) ?: return
        canvas.save()
        canvas.translate(offsetX + geom.centerX * viewScale, offsetY + geom.centerY * viewScale)
        canvas.scale(viewScale, viewScale)
        canvas.rotate(geom.rotation)
        val r = 16f
        val rect = RectF(-geom.halfWidth, -geom.halfHeight, geom.halfWidth, geom.halfHeight)
        canvas.drawRoundRect(rect, r, r, frameShadowPaint)
        canvas.drawRoundRect(rect, r, r, framePaint)
        val hx = geom.halfWidth
        val hy = -geom.halfHeight
        canvas.drawCircle(hx, hy, 30f, handleFillPaint)
        val d = 10f
        canvas.drawLine(hx - d, hy - d, hx + d, hy + d, handleStrokePaint)
        canvas.drawLine(hx + d, hy - d, hx - d, hy + d, handleStrokePaint)
        canvas.restore()
    }

    private companion object {
        const val MODE_NONE = 0
        const val MODE_DRAG = 1
        const val MODE_PINCH = 2
        const val MODE_DELETE = 3
    }

    /** WCAG 相对亮度判断：浅色背景用深色遮罩提示，深色背景用浅色。 */
    private fun isLightBackground(color: Int): Boolean {
        fun linear(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        val l = 0.2126 * linear(Color.red(color)) +
            0.7152 * linear(Color.green(color)) +
            0.0722 * linear(Color.blue(color))
        return l > 0.179
    }
}

/** 预览用的旋转容器：按屏幕方向整体旋转预览画布（含摄像头蒙层），并交换宽高以完整容纳。 */
class RotatedStageFrame(
    context: Context,
    scene: SceneState,
    interactive: Boolean,
    showCameraMask: Boolean,
    outerWidth: Float,
    outerHeight: Float,
    cameras: List<CameraCircle>,
    historyDir: File,
    private val rotationProvider: () -> Float,
    onEditText: (String) -> Unit = {},
    onBackgroundTap: () -> Unit = {},
) : FrameLayout(context) {
    val stage = OuterStageView(
        context,
        scene,
        interactive = interactive,
        showCameraMask = showCameraMask,
        outerWidth = outerWidth,
        outerHeight = outerHeight,
        cameras = cameras,
        historyDir = historyDir,
        onEditText = onEditText,
        onBackgroundTap = onBackgroundTap,
    )

    init {
        setBackgroundColor(Color.BLACK)
        addView(stage)
    }

    fun refreshRotation() {
        requestLayout()
        stage.requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val deg = normalizeRotation(rotationProvider())
        val quarter = deg == 90f || deg == 270f
        if (quarter) {
            stage.measure(
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
            )
        } else {
            stage.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        val deg = normalizeRotation(rotationProvider())
        val quarter = deg == 90f || deg == 270f
        val stageWidth = if (quarter) height else width
        val stageHeight = if (quarter) width else height
        val stageLeft = (width - stageWidth) / 2
        val stageTop = (height - stageHeight) / 2
        stage.layout(stageLeft, stageTop, stageLeft + stageWidth, stageTop + stageHeight)
        stage.pivotX = stageWidth / 2f
        stage.pivotY = stageHeight / 2f
        stage.rotation = -deg
    }
}
