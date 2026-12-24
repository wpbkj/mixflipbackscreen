// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 WPBKJ

package com.wpbkj.mixflipbackscreen

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val componentIdCounter = AtomicLong(1)

fun newComponentId(): String =
    "c" + System.currentTimeMillis().toString(36) + "_" + componentIdCounter.getAndIncrement().toString(36)

/** 一个媒体素材组件。x/y/rotation 都在外屏逻辑坐标系（1208×1392）中。 */
data class MediaItem(
    val id: String = newComponentId(),
    val fileName: String,
    val isVideo: Boolean,
    val baseWidth: Float,
    val baseHeight: Float,
    val x: Float = 604f,
    val y: Float = 696f,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val startPositionMs: Int = 0,
    val order: Long = 0L,
)

data class Selection(val text: Boolean, val id: String)

fun MediaItem.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("fileName", fileName)
    put("isVideo", isVideo)
    put("baseWidth", baseWidth.toDouble())
    put("baseHeight", baseHeight.toDouble())
    put("x", x.toDouble())
    put("y", y.toDouble())
    put("scale", scale.toDouble())
    put("rotation", rotation.toDouble())
    put("startPositionMs", startPositionMs)
    put("order", order)
}

fun mediaItemFromJson(o: JSONObject): MediaItem? = runCatching {
    val fileName = o.optString("fileName", "")
    if (fileName.isEmpty()) return null
    MediaItem(
        id = o.optString("id", newComponentId()),
        fileName = fileName,
        isVideo = o.optBoolean("isVideo", isVideoFileByName(fileName)),
        baseWidth = o.optDouble("baseWidth", 0.0).toFloat(),
        baseHeight = o.optDouble("baseHeight", 0.0).toFloat(),
        x = o.optDouble("x", 604.0).toFloat(),
        y = o.optDouble("y", 696.0).toFloat(),
        scale = o.optDouble("scale", 1.0).toFloat(),
        rotation = o.optDouble("rotation", 0.0).toFloat(),
        startPositionMs = o.optInt("startPositionMs", 0),
        order = o.optLong("order", 0L),
    )
}.getOrNull()

fun isVideoFileByName(name: String): Boolean {
    val ext = name.substringAfterLast('.', "").lowercase()
    return ext in setOf("mp4", "mkv", "webm", "3gp", "3g2", "mov", "m4v", "ts", "avi", "flv", "vid")
}

/** 场景：多个素材组件、多个文字组件、背景色与当前选中项。 */
class SceneState {
    var medias: List<MediaItem> = emptyList()
        private set
    var texts: List<TextItem> = emptyList()
        private set
    var backgroundColor: Int by mutableStateOf(Color.BLACK)
        private set
    var selected: Selection? = null
        private set
    var autoRotation: Float = 0f
    var hasContent by mutableStateOf(false)
        private set
    private var orderCounter = 0L
    private val listeners = mutableListOf<() -> Unit>()

    fun addListener(listener: () -> Unit) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun changed() {
        hasContent = medias.isNotEmpty() || texts.any { it.text.isNotEmpty() }
        listeners.toList().forEach { it() }
    }

    fun setSelected(value: Selection?) {
        if (selected == value) return
        selected = value
        listeners.toList().forEach { it() }
    }

    fun updateBackgroundColor(color: Int) {
        if (backgroundColor == color) return
        backgroundColor = color
        changed()
    }

    fun addMedia(item: MediaItem) {
        val ordered = item.copy(order = ++orderCounter)
        medias = medias + ordered
        selected = Selection(false, ordered.id)
        changed()
    }

    fun addText(item: TextItem) {
        val ordered = item.copy(order = ++orderCounter)
        texts = texts + ordered
        selected = Selection(true, ordered.id)
        changed()
    }

    /** 所有组件按添加先后排序（从底到顶）。 */
    fun componentOrder(): List<Selection> =
        (medias.map { it.order to Selection(false, it.id) } +
            texts.map { it.order to Selection(true, it.id) })
            .sortedBy { it.first }
            .map { it.second }

    /** 整体手势（背景焦点）批量更新位置/缩放/旋转，避免逐项刷新造成闪烁。 */
    fun applySceneTransform(newMedias: List<MediaItem>, newTexts: List<TextItem>) {
        medias = newMedias
        texts = newTexts
        changed()
    }

    fun updateMedia(id: String, transform: (MediaItem) -> MediaItem) {
        var found = false
        medias = medias.map {
            if (it.id == id) {
                found = true
                // order 决定添加先后与层级，编辑变换时不能被临时对象覆盖。
                transform(it).copy(order = it.order)
            } else it
        }
        if (found) changed()
    }

    fun updateText(id: String, transform: (TextItem) -> TextItem) {
        var found = false
        texts = texts.map {
            if (it.id == id) {
                found = true
                // 保留原始添加顺序，避免编辑/提交把 order 重置为 0。
                transform(it).copy(id = it.id, order = it.order)
            } else it
        }
        if (found) changed()
    }

    fun removeComponent(selection: Selection) {
        if (selection.text) {
            texts = texts.filter { it.id != selection.id }
        } else {
            medias = medias.filter { it.id != selection.id }
        }
        if (selected == selection) selected = null
        changed()
    }

    fun removeMediaByFileName(fileName: String) {
        val removedIds = medias.filter { it.fileName == fileName }.map { it.id }.toSet()
        if (removedIds.isEmpty()) return
        medias = medias.filter { it.id !in removedIds }
        if (selected?.let { !it.text && it.id in removedIds } == true) selected = null
        changed()
    }

    fun findMedia(id: String): MediaItem? = medias.firstOrNull { it.id == id }
    fun findText(id: String): TextItem? = texts.firstOrNull { it.id == id }

    fun rotateAll(deltaDeg: Float, outerWidth: Float, outerHeight: Float) {
        if (medias.isEmpty() && texts.isEmpty()) return
        val cx = outerWidth / 2f
        val cy = outerHeight / 2f
        medias = medias.map {
            val p = rotatePoint(it.x, it.y, cx, cy, deltaDeg)
            it.copy(x = p.x, y = p.y, rotation = it.rotation + deltaDeg)
        }
        texts = texts.map {
            val p = rotatePoint(it.x, it.y, cx, cy, deltaDeg)
            it.copy(x = p.x, y = p.y, rotation = it.rotation + deltaDeg)
        }
        changed()
    }

    /** 所有组件合并后的轴对齐外接框（外屏坐标）。 */
    fun sceneBounds(outerWidth: Float): RectF? {
        var hasAny = false
        val result = RectF()
        fun include(px: Float, py: Float) {
            if (!hasAny) {
                result.set(px, py, px, py)
                hasAny = true
            } else {
                result.left = min(result.left, px)
                result.top = min(result.top, py)
                result.right = max(result.right, px)
                result.bottom = max(result.bottom, py)
            }
        }
        for (m in medias) {
            val halfW = m.baseWidth * m.scale / 2f
            val halfH = m.baseHeight * m.scale / 2f
            for ((sx, sy) in CORNERS) {
                val p = localToWorld(sx * halfW, sy * halfH, m.x, m.y, m.rotation)
                include(p.x, p.y)
            }
        }
        for (t in texts) {
            if (t.text.isEmpty()) continue
            val half = textFrameHalf(t, outerWidth)
            for ((sx, sy) in CORNERS) {
                val p = localToWorld(sx * half.x, sy * half.y, t.x, t.y, t.rotation)
                include(p.x, p.y)
            }
        }
        return if (hasAny) result else null
    }

    /** 将整个场景作为一个整体等比缩放、平移到目标区域并居中。 */
    fun fitAllToRect(target: RectF, outerWidth: Float) {
        val bounds = sceneBounds(outerWidth) ?: return
        val bw = bounds.width()
        val bh = bounds.height()
        if (bw <= 1f || bh <= 1f) return
        val factor = min(target.width() / bw, target.height() / bh)
        if (factor <= 0f || !factor.isFinite()) return
        val bcx = bounds.centerX()
        val bcy = bounds.centerY()
        val tcx = target.centerX()
        val tcy = target.centerY()
        fun mapPoint(x: Float, y: Float): PointF =
            PointF(tcx + (x - bcx) * factor, tcy + (y - bcy) * factor)
        medias = medias.map {
            val p = mapPoint(it.x, it.y)
            it.copy(x = p.x, y = p.y, scale = (it.scale * factor).coerceIn(0.02f, 80f))
        }
        texts = texts.map {
            val p = mapPoint(it.x, it.y)
            it.copy(
                x = p.x,
                y = p.y,
                fontSize = (it.fontSize * factor).coerceIn(6f, 2400f),
            )
        }
        changed()
    }

    fun clear() {
        medias = emptyList()
        texts = emptyList()
        backgroundColor = Color.BLACK
        selected = null
        autoRotation = 0f
        orderCounter = 0L
        changed()
    }

    fun toStorageJson(): String = JSONObject().apply {
        put("version", 1)
        put("backgroundColor", backgroundColor)
        put("autoRotation", autoRotation.toDouble())
        put("medias", JSONArray().also { arr -> medias.forEach { arr.put(it.toJson()) } })
        put("texts", JSONArray().also { arr ->
            texts.forEach { arr.put(JSONObject(it.toStorageJson())) }
        })
    }.toString()

    fun loadFromStorageJson(json: String?, fileExists: (String) -> Boolean = { true }): Boolean {
        if (json.isNullOrBlank()) return false
        return runCatching {
            val o = JSONObject(json)
            val mediaArr = o.optJSONArray("medias") ?: JSONArray()
            var loadedMedia = mutableListOf<MediaItem>()
            for (i in 0 until mediaArr.length()) {
                val item = mediaArr.optJSONObject(i)?.let { mediaItemFromJson(it) }
                if (item != null && item.baseWidth > 0f && item.baseHeight > 0f && fileExists(item.fileName)) {
                    loadedMedia.add(item)
                }
            }
            val textArr = o.optJSONArray("texts") ?: JSONArray()
            var loadedTexts = mutableListOf<TextItem>()
            for (i in 0 until textArr.length()) {
                val obj = textArr.optJSONObject(i)
                if (obj != null) {
                    textItemFromStorage(obj.toString())?.let { if (it.text.isNotEmpty()) loadedTexts.add(it) }
                }
            }
            // 旧版存档没有 order：素材在前、文字在后，保持旧版“文字在上”的兼容效果。
            var nextOrder = (loadedMedia.map { it.order } + loadedTexts.map { it.order }).maxOrNull() ?: 0L
            if (loadedMedia.any { it.order <= 0L } || loadedTexts.any { it.order <= 0L }) {
                loadedMedia = loadedMedia.map {
                    if (it.order > 0L) it else it.copy(order = ++nextOrder)
                }.toMutableList()
                loadedTexts = loadedTexts.map {
                    if (it.order > 0L) it else it.copy(order = ++nextOrder)
                }.toMutableList()
            }
            orderCounter = (loadedMedia.map { it.order } + loadedTexts.map { it.order }).maxOrNull() ?: 0L
            medias = loadedMedia
            texts = loadedTexts
            backgroundColor = o.optInt("backgroundColor", Color.BLACK)
            autoRotation = o.optDouble("autoRotation", 0.0).toFloat()
            selected = null
            changed()
            true
        }.getOrDefault(false)
    }

    companion object {
        private val CORNERS = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)
    }
}

fun rotatePoint(x: Float, y: Float, cx: Float, cy: Float, deltaDeg: Float): PointF {
    val rad = Math.toRadians(deltaDeg.toDouble())
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    val dx = x - cx
    val dy = y - cy
    return PointF(cx + dx * c - dy * s, cy + dx * s + dy * c)
}

fun localToWorld(localX: Float, localY: Float, centerX: Float, centerY: Float, rotation: Float): PointF {
    val rad = Math.toRadians(rotation.toDouble())
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    return PointF(centerX + localX * c - localY * s, centerY + localX * s + localY * c)
}

fun worldToLocal(px: Float, py: Float, centerX: Float, centerY: Float, rotation: Float): PointF {
    val rad = Math.toRadians(-rotation.toDouble())
    val c = cos(rad).toFloat()
    val s = sin(rad).toFloat()
    val dx = px - centerX
    val dy = py - centerY
    return PointF(dx * c - dy * s, dx * s + dy * c)
}

data class TextLayoutInfo(
    val lines: List<String>,
    val widths: FloatArray,
    val width: Float,
    val height: Float,
    val lineHeight: Float,
    val ascent: Float,
    val contentPad: Float,
    val framePad: Float,
)

class SceneTextEngine {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun configure(item: TextItem) {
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
            fillPaint.setShadowLayer(
                max(3f, item.fontSize * 0.04f),
                0f,
                max(2f, item.fontSize * 0.025f),
                0xB0000000.toInt()
            )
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

    fun layout(item: TextItem, outerWidth: Float): TextLayoutInfo {
        configure(item)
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
        val contentPad = if (item.background) item.fontSize * 0.28f else 0f
        val framePad = max(14f, item.fontSize * 0.10f)
        return TextLayoutInfo(
            lines = lines,
            widths = widths,
            width = maxLineWidth,
            height = lineHeight * lines.size,
            lineHeight = lineHeight,
            ascent = metrics.ascent,
            contentPad = contentPad,
            framePad = framePad,
        )
    }

    /** 画布已经平移到组件中心、旋转完毕并使用外屏坐标（或按比例缩放后的坐标）。 */
    fun drawText(canvas: Canvas, item: TextItem, layout: TextLayoutInfo, radiusScale: Float = 1f) {
        configure(item)
        if (item.background) {
            val pad = layout.contentPad
            val rect = RectF(
                -layout.width / 2f - pad,
                -layout.height / 2f - pad,
                layout.width / 2f + pad,
                layout.height / 2f + pad,
            )
            val r = item.fontSize * 0.3f
            canvas.drawRoundRect(rect, r, r, backgroundPaint)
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
    }
}

val sceneTextEngine = SceneTextEngine()

/** 文字内容 + 内边距 + 选择框后的半宽/半高（外屏坐标，未旋转）。 */
fun textFrameHalf(item: TextItem, outerWidth: Float): PointF {
    val layout = sceneTextEngine.layout(item, outerWidth)
    val pad = layout.contentPad + layout.framePad
    return PointF(layout.width / 2f + pad, layout.height / 2f + pad)
}

fun mediaFrameHalf(item: MediaItem): PointF =
    PointF(item.baseWidth * item.scale / 2f + 6f, item.baseHeight * item.scale / 2f + 6f)

/** 命中测试（按添加顺序从高到低），只命中组件本身（含边框 padding）。 */
fun SceneState.hitComponent(outerX: Float, outerY: Float, outerWidth: Float): Selection? {
    for (sel in componentOrder().asReversed()) {
        if (sel.text) {
            val item = findText(sel.id) ?: continue
            if (item.text.isEmpty()) continue
            val half = textFrameHalf(item, outerWidth)
            val local = worldToLocal(outerX, outerY, item.x, item.y, item.rotation)
            if (abs(local.x) <= half.x && abs(local.y) <= half.y) return sel
        } else {
            val item = findMedia(sel.id) ?: continue
            val half = mediaFrameHalf(item)
            val local = worldToLocal(outerX, outerY, item.x, item.y, item.rotation)
            if (abs(local.x) <= half.x && abs(local.y) <= half.y) return sel
        }
    }
    return null
}

/** 返回当前选中组件的中心、半宽高与 rotation；用于选择框和 X 的命中判断。 */
fun SceneState.selectedGeometry(outerWidth: Float): SelectedGeometry? {
    val sel = selected ?: return null
    if (sel.text) {
        val item = findText(sel.id) ?: return null
        if (item.text.isEmpty()) return null
        val half = textFrameHalf(item, outerWidth)
        return SelectedGeometry(sel, item.x, item.y, half.x, half.y, item.rotation)
    }
    val item = findMedia(sel.id) ?: return null
    val half = mediaFrameHalf(item)
    return SelectedGeometry(sel, item.x, item.y, half.x, half.y, item.rotation)
}

data class SelectedGeometry(
    val selection: Selection,
    val centerX: Float,
    val centerY: Float,
    val halfWidth: Float,
    val halfHeight: Float,
    val rotation: Float,
)
