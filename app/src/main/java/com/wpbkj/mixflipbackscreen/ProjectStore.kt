// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 WPBKJ

package com.wpbkj.mixflipbackscreen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

private val projectIdCounter = AtomicLong(1)

data class ProjectInfo(
    val id: String,
    val updatedAt: Long,
    val sceneFile: File,
    val thumbnailFile: File,
    val thumbnailStamp: Long,
)

/**
 * 项目库：每个项目保存一份完整场景（多个素材组件 + 多个文字组件 + 背景色）和一张合成缩略图。
 * 媒体素材文件仍在 filesDir/history 中，由所有项目共享，不再作为独立历史条目展示。
 */
class ProjectStore(context: Context) {

    private val projectsDir = File(context.filesDir, "projects").apply { mkdirs() }
    private val thumbsDir = File(context.filesDir, "project_thumbs").apply { mkdirs() }

    fun newId(): String =
        "p" + System.currentTimeMillis().toString(36) + "_" +
            projectIdCounter.getAndIncrement().toString(36)

    fun exists(id: String): Boolean = File(projectsDir, "$id.json").isFile

    fun listProjects(): List<ProjectInfo> {
        val files = projectsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching {
                val o = JSONObject(file.readText(Charsets.UTF_8))
                val id = o.optString("id", file.nameWithoutExtension)
                if (id.isBlank()) return@runCatching null
                val thumb = File(thumbsDir, "$id.png")
                ProjectInfo(
                    id = id,
                    updatedAt = o.optLong("updatedAt", file.lastModified()),
                    sceneFile = file,
                    thumbnailFile = thumb,
                    thumbnailStamp = if (thumb.isFile) thumb.lastModified() else 0L,
                )
            }.getOrNull()
        }.sortedByDescending { it.updatedAt }
    }

    fun saveProject(id: String, sceneJson: String, updatedAt: Long) {
        val o = JSONObject().apply {
            put("id", id)
            put("updatedAt", updatedAt)
            put("scene", JSONObject(sceneJson))
        }
        val dest = File(projectsDir, "$id.json")
        val tmp = File(projectsDir, "$id.json.tmp")
        tmp.writeText(o.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    }

    fun loadSceneJson(id: String): String? =
        runCatching {
            val file = File(projectsDir, "$id.json")
            if (!file.isFile) return null
            JSONObject(file.readText(Charsets.UTF_8)).optJSONObject("scene")?.toString()
        }.getOrNull()

    fun deleteProject(id: String) {
        File(projectsDir, "$id.json").delete()
        File(thumbsDir, "$id.png").delete()
    }

    fun saveThumbnail(id: String, bitmap: Bitmap) {
        val dest = File(thumbsDir, "$id.png")
        val tmp = File(thumbsDir, "$id.png.tmp")
        runCatching {
            tmp.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        }.onFailure {
            Log.e("OuterTest", "saveThumbnail failed id=$id", it)
            tmp.delete()
        }
    }

    /** 所有项目中引用到的媒体文件名（不含当前未保存到项目的场景）。 */
    fun allReferencedMediaNames(): Set<String> {
        val names = mutableSetOf<String>()
        val files = projectsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return names
        for (file in files) {
            runCatching {
                val scene = JSONObject(file.readText(Charsets.UTF_8)).optJSONObject("scene") ?: return@runCatching
                val arr = scene.optJSONArray("medias") ?: return@runCatching
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.optString("fileName")?.takeIf { it.isNotBlank() }?.let { names.add(it) }
                }
            }
        }
        return names
    }
}

/**
 * 把场景 JSON 在后台线程渲染成合成缩略图（背景色 + 所有媒体组件 + 所有文字组件），
 * 不包含摄像头蒙层、选中框和删除按钮。
 */
fun renderSceneThumbnail(sceneJson: String, mediaDir: File, width: Int = 360): Bitmap? {
    val tempScene = SceneState()
    val ok = tempScene.loadFromStorageJson(sceneJson) { name -> File(mediaDir, name).isFile }
    if (!ok) return null
    val height = (width * 1392f / 1208f).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(tempScene.backgroundColor)

    val scale = min(width / 1208f, height / 1392f)
    if (scale <= 0f) return bitmap
    val ox = (width - 1208f * scale) / 2f
    val oy = (height - 1392f * scale) / 2f
    canvas.save()
    canvas.translate(ox, oy)
    canvas.scale(scale, scale)

    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    val srcRect = Rect()
    val dstRect = RectF()
    for (sel in tempScene.componentOrder()) {
        if (sel.text) {
            val t = tempScene.findText(sel.id) ?: continue
            if (t.text.isEmpty()) continue
            val layout = sceneTextEngine.layout(t, 1208f)
            canvas.save()
            canvas.translate(t.x, t.y)
            canvas.rotate(t.rotation)
            sceneTextEngine.drawText(canvas, t, layout)
            canvas.restore()
        } else {
            val m = tempScene.findMedia(sel.id) ?: continue
            val frame = loadThumbnailFrame(File(mediaDir, m.fileName), m.isVideo) ?: continue
            canvas.save()
            canvas.translate(m.x, m.y)
            canvas.rotate(m.rotation)
            val destW = m.baseWidth * m.scale
            val destH = m.baseHeight * m.scale
            srcRect.set(0, 0, frame.width, frame.height)
            dstRect.set(-destW / 2f, -destH / 2f, destW / 2f, destH / 2f)
            canvas.drawBitmap(frame, srcRect, dstRect, paint)
            canvas.restore()
        }
    }
    canvas.restore()
    return bitmap
}

private fun loadThumbnailFrame(file: File, isVideo: Boolean): Bitmap? {
    if (!file.isFile) return null
    if (isVideo) {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
        } catch (t: Throwable) {
            Log.e("OuterTest", "video thumbnail frame failed ${file.name}", t)
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
    return try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            if (w > 0 && h > 0) {
                val s = minOf(1208f / w, 1392f / h, 1f)
                if (s < 1f) {
                    decoder.setTargetSize(
                        (w * s).toInt().coerceAtLeast(1),
                        (h * s).toInt().coerceAtLeast(1)
                    )
                }
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (t: Throwable) {
        Log.e("OuterTest", "image thumbnail frame failed ${file.name}", t)
        null
    }
}
