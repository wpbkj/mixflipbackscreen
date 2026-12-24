// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 WPBKJ

package com.wpbkj.mixflipbackscreen

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.HapticFeedbackConstants
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class TextFont(val label: String) {
    SANS("默认"),
    SERIF("衬线"),
    MONO("等宽"),
}

enum class TextAlignH(val label: String) {
    LEFT("左对齐"),
    CENTER("居中"),
    RIGHT("右对齐"),
}

/** 单个文字图层。坐标、字号均为外屏逻辑像素（1208×1392 坐标系）。 */
data class TextItem(
    val id: String = newComponentId(),
    val text: String = "",
    val x: Float = 604f,
    val y: Float = 696f,
    val fontSize: Float = 96f,
    val color: Int = Color.WHITE,
    val font: TextFont = TextFont.SANS,
    val bold: Boolean = true,
    val italic: Boolean = false,
    val align: TextAlignH = TextAlignH.CENTER,
    val shadow: Boolean = true,
    val outline: Boolean = false,
    val outlineColor: Int = Color.BLACK,
    val background: Boolean = false,
    val bgColor: Int = Color.argb(150, 0, 0, 0),
    val rotation: Float = 0f,
    val order: Long = 0L,
)

fun TextItem.toStorageJson(): String = JSONObject().apply {
    put("id", id)
    put("text", text)
    put("x", x.toDouble())
    put("y", y.toDouble())
    put("fontSize", fontSize.toDouble())
    put("color", color)
    put("font", font.name)
    put("bold", bold)
    put("italic", italic)
    put("align", align.name)
    put("shadow", shadow)
    put("outline", outline)
    put("outlineColor", outlineColor)
    put("background", background)
    put("bgColor", bgColor)
    put("rotation", rotation.toDouble())
    put("order", order)
}.toString()

fun textItemFromStorage(json: String?): TextItem? {
    if (json.isNullOrBlank()) return null
    return runCatching {
        val o = JSONObject(json)
        val defaults = TextItem()
        TextItem(
            id = o.optString("id", newComponentId()),
            text = o.optString("text", defaults.text),
            x = o.optDouble("x", defaults.x.toDouble()).toFloat(),
            y = o.optDouble("y", defaults.y.toDouble()).toFloat(),
            fontSize = o.optDouble("fontSize", defaults.fontSize.toDouble()).toFloat(),
            color = o.optInt("color", defaults.color),
            font = runCatching { TextFont.valueOf(o.optString("font", defaults.font.name)) }
                .getOrDefault(defaults.font),
            bold = o.optBoolean("bold", defaults.bold),
            italic = o.optBoolean("italic", defaults.italic),
            align = runCatching { TextAlignH.valueOf(o.optString("align", defaults.align.name)) }
                .getOrDefault(defaults.align),
            shadow = o.optBoolean("shadow", defaults.shadow),
            outline = o.optBoolean("outline", defaults.outline),
            outlineColor = o.optInt("outlineColor", defaults.outlineColor),
            background = o.optBoolean("background", defaults.background),
            bgColor = o.optInt("bgColor", defaults.bgColor),
            rotation = o.optDouble("rotation", defaults.rotation.toDouble()).toFloat(),
            order = o.optLong("order", 0L),
        )
    }.getOrNull()
}

/** 预览与外屏共用同一份文字状态；composable 与自定义 View 都会监听并即时刷新。 */
class TextOverlayState {
    var item by mutableStateOf(TextItem())
        private set
    private val listeners = mutableListOf<() -> Unit>()

    fun update(value: TextItem) {
        if (value != item) {
            item = value
            listeners.toList().forEach { it() }
        }
    }

    fun addListener(listener: () -> Unit) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }
}

/**
 * 在外屏坐标系中绘制可编辑文字。内屏预览时可拖动、点击打开编辑器；
 * 外屏 Presentation 使用 interactive=false，只负责显示。
 */
class OuterTextView(
    context: Context,
    private val transform: OuterTransform,
    private val state: TextOverlayState,
    private val interactive: Boolean,
    private val outerWidth: Float,
    private val outerHeight: Float,
) : View(context) {
    var onTap: (() -> Unit)? = null
    var onLongPress: (() -> Unit)? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backgroundRect = RectF()
    private val frameRect = RectF()
    private val frameShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.argb(110, 0, 0, 0)
    }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.argb(235, 255, 255, 255)
    }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var moveStarted = false
    private var lastX = 0f
    private var lastY = 0f
    private var pendingTap = false
    private var scaling = false
    private var lastSpan = 0f

    private data class TextLayout(
        val lines: List<String>,
        val widths: FloatArray,
        val width: Float,
        val height: Float,
        val lineHeight: Float,
        val ascent: Float,
    )

    private val onStateChanged = {
        clampCurrentItem()
        invalidate()
    }
    private val onTransformChanged = {
        clampCurrentItem()
        invalidate()
    }
    private var listenersRegistered = false
    private val longPressRunnable = Runnable {
        if (pendingTap && !moveStarted && !scaling) {
            pendingTap = false
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onLongPress?.invoke()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!listenersRegistered) {
            state.addListener(onStateChanged)
            transform.addListener(onTransformChanged)
            listenersRegistered = true
        }
    }

    override fun onDetachedFromWindow() {
        if (listenersRegistered) {
            state.removeListener(onStateChanged)
            transform.removeListener(onTransformChanged)
            listenersRegistered = false
        }
        super.onDetachedFromWindow()
    }

    private fun viewScale(): Float = min(width / outerWidth, height / outerHeight)
    private fun offsetX(): Float = (width - outerWidth * viewScale()) / 2f
    private fun offsetY(): Float = (height - outerHeight * viewScale()) / 2f

    private fun configurePaint(item: TextItem) {
        fillPaint.textSize = item.fontSize
        fillPaint.typeface = Typeface.create(
            when (item.font) {
                TextFont.SANS -> Typeface.SANS_SERIF
                TextFont.SERIF -> Typeface.SERIF
                TextFont.MONO -> Typeface.MONOSPACE
            },
            when {
                item.bold && item.italic -> Typeface.BOLD_ITALIC
                item.bold -> Typeface.BOLD
                item.italic -> Typeface.ITALIC
                else -> Typeface.NORMAL
            },
        )
        fillPaint.color = item.color
        if (item.shadow) {
            fillPaint.setShadowLayer(max(3f, item.fontSize * 0.04f), 0f, max(2f, item.fontSize * 0.025f), 0xB0000000.toInt())
        } else {
            fillPaint.clearShadowLayer()
        }
        strokePaint.textSize = item.fontSize
        strokePaint.typeface = fillPaint.typeface
        strokePaint.strokeWidth = max(2f, item.fontSize * 0.075f)
        strokePaint.strokeJoin = Paint.Join.ROUND
        strokePaint.color = item.outlineColor
        backgroundPaint.color = item.bgColor
    }

    private fun buildLayout(item: TextItem): TextLayout {
        val text = item.text.replace("\r", "")
        val metrics = fillPaint.fontMetrics
        val lineHeight = (metrics.descent - metrics.ascent) * 1.13f
        val lines = mutableListOf<String>()
        if (text.isEmpty()) {
            lines.add("")
        } else {
            val maxWidth = outerWidth - 40f
            for (rawLine in text.split('\n')) {
                if (rawLine.isEmpty()) {
                    lines.add("")
                    continue
                }
                var start = 0
                while (start < rawLine.length) {
                    var end = fillPaint.breakText(rawLine, start, rawLine.length, true, maxWidth, null)
                    if (end <= 0) end = 1
                    lines.add(rawLine.substring(start, start + end))
                    start += end
                }
            }
        }
        val widths = FloatArray(lines.size) { fillPaint.measureText(lines[it]) }
        val maxLineWidth = widths.maxOrNull() ?: 0f
        val height = lineHeight * lines.size
        return TextLayout(lines, widths, maxLineWidth, height, lineHeight, metrics.ascent)
    }

    private fun contentPadding(item: TextItem): Float =
        if (item.background) item.fontSize * 0.28f else 0f

    private fun framePadding(item: TextItem): Float =
        max(14f, item.fontSize * 0.10f)

    /** 让旋转后的文字外接框尽量完整留在 1208×1392 画布内。 */
    private fun clampPosition(item: TextItem, x: Float, y: Float): Pair<Float, Float> {
        configurePaint(item)
        val layout = buildLayout(item)
        val pad = contentPadding(item)
        val halfW = layout.width / 2f + pad
        val halfH = layout.height / 2f + pad
        val radians = Math.toRadians(transform.rotation.toDouble())
        val c = abs(cos(radians).toFloat())
        val s = abs(sin(radians).toFloat())
        val halfScreenW = c * halfW + s * halfH
        val halfScreenH = s * halfW + c * halfH
        val nx = if (halfScreenW * 2f >= outerWidth) outerWidth / 2f
        else x.coerceIn(halfScreenW, outerWidth - halfScreenW)
        val ny = if (halfScreenH * 2f >= outerHeight) outerHeight / 2f
        else y.coerceIn(halfScreenH, outerHeight - halfScreenH)
        return nx to ny
    }

    private fun clampCurrentItem() {
        val item = state.item
        if (item.text.isEmpty()) return
        val (nx, ny) = clampPosition(item, item.x, item.y)
        if (abs(nx - item.x) > 0.5f || abs(ny - item.y) > 0.5f) {
            state.update(item.copy(x = nx, y = ny))
        }
    }

    override fun onDraw(canvas: Canvas) {
        val item = state.item
        if (item.text.isEmpty()) return
        configurePaint(item)
        val layout = buildLayout(item)
        val scale = viewScale()
        val ox = offsetX()
        val oy = offsetY()
        canvas.save()
        canvas.translate(ox + item.x * scale, oy + item.y * scale)
        canvas.scale(scale, scale)
        canvas.rotate(transform.rotation)

        val pad = contentPadding(item)
        if (item.background) {
            backgroundRect.set(
                -layout.width / 2f - pad,
                -layout.height / 2f - pad,
                layout.width / 2f + pad,
                layout.height / 2f + pad,
            )
            canvas.drawRoundRect(backgroundRect, item.fontSize * 0.3f, item.fontSize * 0.3f, backgroundPaint)
        }

        val blockLeft = -layout.width / 2f
        val top = -layout.height / 2f
        for (index in layout.lines.indices) {
            val line = layout.lines[index]
            val lineWidth = layout.widths[index]
            val x = when (item.align) {
                TextAlignH.LEFT -> blockLeft
                TextAlignH.CENTER -> -lineWidth / 2f
                TextAlignH.RIGHT -> layout.width / 2f - lineWidth
            }
            val baseline = top + index * layout.lineHeight - layout.ascent
            if (item.outline) {
                canvas.drawText(line, x, baseline, strokePaint)
            }
            canvas.drawText(line, x, baseline, fillPaint)
        }
        if (interactive) {
            val framePad = pad + framePadding(item)
            frameRect.set(
                -layout.width / 2f - framePad,
                -layout.height / 2f - framePad,
                layout.width / 2f + framePad,
                layout.height / 2f + framePad,
            )
            val frameRadius = 12f
            canvas.drawRoundRect(frameRect, frameRadius, frameRadius, frameShadowPaint)
            canvas.drawRoundRect(frameRect, frameRadius, frameRadius, framePaint)
        }
        canvas.restore()
    }

    private fun containsOuterPoint(outerX: Float, outerY: Float, item: TextItem): Boolean {
        if (item.text.isEmpty()) return false
        configurePaint(item)
        val layout = buildLayout(item)
        val pad = contentPadding(item)
        val dx = outerX - item.x
        val dy = outerY - item.y
        val radians = Math.toRadians(-transform.rotation.toDouble())
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()
        val localX = dx * c - dy * s
        val localY = dx * s + dy * c
        val framePad = pad + framePadding(item) + 8f
        return abs(localX) <= layout.width / 2f + framePad &&
            abs(localY) <= layout.height / 2f + framePad
    }

    private fun spanOf(event: MotionEvent): Float =
        hypot(
            (event.getX(0) - event.getX(1)).toDouble(),
            (event.getY(0) - event.getY(1)).toDouble()
        ).toFloat()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        val item = state.item
        if (item.text.isEmpty()) return false
        val scale = viewScale()
        val outerX = (event.x - offsetX()) / scale
        val outerY = (event.y - offsetY()) / scale
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!containsOuterPoint(outerX, outerY, item)) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = event.x
                lastY = event.y
                moveStarted = false
                pendingTap = true
                scaling = false
                lastSpan = 0f
                removeCallbacks(longPressRunnable)
                postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    removeCallbacks(longPressRunnable)
                    pendingTap = false
                    moveStarted = true
                    scaling = true
                    lastSpan = spanOf(event)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val current = state.item
                if (current.text.isEmpty()) return true
                if (event.pointerCount >= 2) {
                    val span = spanOf(event)
                    if (lastSpan > 1f && span > 1f) {
                        val factor = span / lastSpan
                        val newFontSize = (current.fontSize * factor)
                            .coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE)
                        val applied = newFontSize / current.fontSize
                        val focusX = (event.getX(0) + event.getX(1)) / 2f
                        val focusY = (event.getY(0) + event.getY(1)) / 2f
                        val focusOuterX = (focusX - offsetX()) / scale
                        val focusOuterY = (focusY - offsetY()) / scale
                        val nx = focusOuterX + (current.x - focusOuterX) * applied
                        val ny = focusOuterY + (current.y - focusOuterY) * applied
                        val resized = current.copy(fontSize = newFontSize)
                        val (cx, cy) = clampPosition(resized, nx, ny)
                        state.update(resized.copy(x = cx, y = cy))
                    }
                    lastSpan = span
                } else if (!scaling) {
                    val dx = (event.x - lastX) / scale
                    val dy = (event.y - lastY) / scale
                    if (!moveStarted && (abs(event.x - lastX) > touchSlop || abs(event.y - lastY) > touchSlop)) {
                        moveStarted = true
                        pendingTap = false
                        removeCallbacks(longPressRunnable)
                    }
                    if (moveStarted) {
                        val (nx, ny) = clampPosition(current, current.x + dx, current.y + dy)
                        state.update(current.copy(x = nx, y = ny))
                        lastX = event.x
                        lastY = event.y
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount > 1) {
                    val index = if (event.actionIndex == 0) 1 else 0
                    lastX = event.getX(index)
                    lastY = event.getY(index)
                    lastSpan = 0f
                }
                if (event.pointerCount - 1 <= 1) scaling = false
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                parent?.requestDisallowInterceptTouchEvent(false)
                if (pendingTap && !moveStarted) onTap?.invoke()
                pendingTap = false
                moveStarted = false
                scaling = false
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                parent?.requestDisallowInterceptTouchEvent(false)
                pendingTap = false
                moveStarted = false
                scaling = false
            }
        }
        return true
    }

    private companion object {
        const val MIN_FONT_SIZE = 24f
        const val MAX_FONT_SIZE = 320f
    }
}
