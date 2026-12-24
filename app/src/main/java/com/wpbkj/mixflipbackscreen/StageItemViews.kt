// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 WPBKJ

package com.wpbkj.mixflipbackscreen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import java.io.File
import kotlin.math.min

/** 在完整画布空间中绘制一个图片/GIF/动态 WebP 组件。 */
class StageImageView(
    context: Context,
    private val outerWidth: Float,
    private val outerHeight: Float,
    private val historyDir: File,
) : View(context), android.graphics.drawable.Drawable.Callback {

    private var item: MediaItem? = null
    private var bitmap: Bitmap? = null
    private var animated: AnimatedImageDrawable? = null
    private var loadedName: String? = null
    private var loadGeneration = 0
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val srcRect = android.graphics.Rect()
    private val dstRect = RectF()

    init {
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
    }

    fun setItem(newItem: MediaItem) {
        val previous = item
        item = newItem
        if (previous?.fileName != newItem.fileName) {
            loadFile(newItem.fileName)
        }
        invalidate()
    }

    private fun loadFile(fileName: String) {
        loadGeneration++
        val generation = loadGeneration
        clearMedia()
        if (loadedName == fileName) return
        loadedName = fileName
        val file = File(historyDir, fileName)
        if (!file.isFile) return
        Thread({
            val maxW = (outerWidth * 2f).toInt().coerceAtLeast(1)
            val maxH = (outerHeight * 2f).toInt().coerceAtLeast(1)
            val decoded: Any? = try {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    if (!info.isAnimated) {
                        val w = info.size.width
                        val h = info.size.height
                        if (w > 0 && h > 0) {
                            val scale = minOf(maxW.toFloat() / w, maxH.toFloat() / h, 1f)
                            if (scale < 1f) {
                                decoder.setTargetSize(
                                    (w * scale).toInt().coerceAtLeast(1),
                                    (h * scale).toInt().coerceAtLeast(1)
                                )
                            }
                        }
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } catch (t: Throwable) {
                Log.e(TAG, "decode failed $fileName", t)
                null
            }
            post {
                if (generation != loadGeneration || loadedName != fileName) {
                    (decoded as? AnimatedImageDrawable)?.stop()
                    return@post
                }
                when (decoded) {
                    is AnimatedImageDrawable -> {
                        decoded.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        decoded.callback = this
                        animated = decoded
                        if (isAttachedToWindow) decoded.start()
                    }
                    is BitmapDrawable -> bitmap = decoded.bitmap
                    is Bitmap -> bitmap = decoded
                }
                invalidate()
            }
        }, "stage-image-decode").start()
    }

    private fun clearMedia() {
        animated?.let {
            it.stop()
            it.callback = null
        }
        animated = null
        bitmap = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animated?.start()
    }

    override fun onDetachedFromWindow() {
        animated?.stop()
        super.onDetachedFromWindow()
    }

    override fun invalidateDrawable(who: android.graphics.drawable.Drawable) {
        invalidate()
    }

    override fun scheduleDrawable(who: android.graphics.drawable.Drawable, what: Runnable, `when`: Long) {
        postDelayed(what, `when`)
    }

    override fun unscheduleDrawable(who: android.graphics.drawable.Drawable, what: Runnable) {
        removeCallbacks(what)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val m = item ?: return
        val bmp = bitmap
        val anim = animated
        if (bmp == null && anim == null) return
        val scale = min(width / outerWidth, height / outerHeight)
        if (scale <= 0f) return
        val ox = (width - outerWidth * scale) / 2f
        val oy = (height - outerHeight * scale) / 2f
        canvas.save()
        canvas.translate(ox + m.x * scale, oy + m.y * scale)
        canvas.rotate(m.rotation)
        canvas.scale(scale, scale)
        val destW = m.baseWidth * m.scale
        val destH = m.baseHeight * m.scale
        if (bmp != null) {
            srcRect.set(0, 0, bmp.width, bmp.height)
            dstRect.set(-destW / 2f, -destH / 2f, destW / 2f, destH / 2f)
            canvas.drawBitmap(bmp, srcRect, dstRect, bitmapPaint)
        } else if (anim != null) {
            anim.setBounds(
                (-destW / 2f).toInt(),
                (-destH / 2f).toInt(),
                (destW / 2f).toInt(),
                (destH / 2f).toInt()
            )
            anim.draw(canvas)
        }
        canvas.restore()
    }

    private companion object {
        const val TAG = "StageImage"
    }
}

/** 在完整画布空间中绘制一个文字组件。 */
class StageTextView(
    context: Context,
    private val outerWidth: Float,
    private val outerHeight: Float,
) : View(context) {

    private var item: TextItem? = null

    init {
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
    }

    fun setItem(newItem: TextItem) {
        item = newItem
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val m = item ?: return
        if (m.text.isEmpty()) return
        val scale = min(width / outerWidth, height / outerHeight)
        if (scale <= 0f) return
        val ox = (width - outerWidth * scale) / 2f
        val oy = (height - outerHeight * scale) / 2f
        val layout = sceneTextEngine.layout(m, outerWidth)
        canvas.save()
        canvas.translate(ox + m.x * scale, oy + m.y * scale)
        canvas.scale(scale, scale)
        canvas.rotate(m.rotation)
        sceneTextEngine.drawText(canvas, m, layout)
        canvas.restore()
    }
}

/** 在完整画布空间中播放一个视频组件（TextureView，循环播放）。 */
class StageVideoView(
    context: Context,
    private val outerWidth: Float,
    private val outerHeight: Float,
    private val historyDir: File,
    private var muted: Boolean,
) : FrameLayout(context), TextureView.SurfaceTextureListener {

    private val texture = TextureView(context).apply {
        isOpaque = false
        surfaceTextureListener = this@StageVideoView
    }
    private var item: MediaItem? = null
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var videoWidth = 16
    private var videoHeight = 9
    private var rawVideoWidth = 0
    private var rawVideoHeight = 0
    private var videoRotation = 0
    private var loadedName: String? = null

    init {
        isClickable = false
        isFocusable = false
        addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setMuted(value: Boolean) {
        muted = value
        runCatching { player?.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f) }
    }

    fun setItem(newItem: MediaItem) {
        val previous = item
        item = newItem
        if (previous?.fileName != newItem.fileName) {
            releasePlayer()
            loadedName = null
            readVideoMetadata(File(historyDir, newItem.fileName))
            Log.i(TAG, "setItem ${newItem.fileName} base=${newItem.baseWidth}x${newItem.baseHeight} raw=${rawVideoWidth}x${rawVideoHeight} rot=$videoRotation")
            startPlayerIfReady()
        }
        applyMatrix()
    }

    /** 读取编码尺寸与旋转元数据，用于兼容不同 ROM/MediaPlayer 对竖屏 video 的旋转处理差异。 */
    private fun readVideoMetadata(file: File) {
        rawVideoWidth = 0
        rawVideoHeight = 0
        videoRotation = 0
        if (!file.isFile) return
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            rawVideoWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            rawVideoHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            videoRotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
        } catch (t: Throwable) {
            Log.w(TAG, "readVideoMetadata failed file=${file.name}", t)
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun currentPositionMs(): Int = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)

    private fun startPlayerIfReady() {
        val m = item ?: return
        val s = surface ?: return
        if (player != null) return
        if (loadedName == m.fileName) return
        val file = File(historyDir, m.fileName)
        if (!file.isFile) return
        loadedName = m.fileName
        try {
            val p = MediaPlayer()
            player = p
            p.setDataSource(file.absolutePath)
            p.setSurface(s)
            p.isLooping = true
            val volume = if (muted) 0f else 1f
            p.setVolume(volume, volume)
            p.setOnVideoSizeChangedListener { _, width, height ->
                if (width > 0 && height > 0) {
                    videoWidth = width
                    videoHeight = height
                    Log.i(TAG, "onVideoSizeChanged ${m.fileName} size=${width}x${height} raw=${rawVideoWidth}x${rawVideoHeight} rot=$videoRotation")
                    applyMatrix()
                }
            }
            p.setOnPreparedListener { mp ->
                if (player !== mp) return@setOnPreparedListener
                if (m.startPositionMs > 0) runCatching { mp.seekTo(m.startPositionMs) }
                runCatching { mp.start() }
                applyMatrix()
            }
            p.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "video error what=$what extra=$extra file=${m.fileName}")
                true
            }
            p.prepareAsync()
        } catch (t: Throwable) {
            Log.e(TAG, "startPlayer failed", t)
            releasePlayer()
            loadedName = null
        }
    }

    private fun releasePlayer() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(st)
        startPlayerIfReady()
        applyMatrix()
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        applyMatrix()
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        releasePlayer()
        surface?.release()
        surface = null
        loadedName = null
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyMatrix()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startPlayerIfReady()
    }

    override fun onDetachedFromWindow() {
        releasePlayer()
        super.onDetachedFromWindow()
    }

    fun release() {
        releasePlayer()
        runCatching { surface?.release() }
        surface = null
        loadedName = null
    }

    private fun applyMatrix() {
        val m = item ?: return
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val scale = min(w / outerWidth, h / outerHeight)
        if (scale <= 0f) return
        val ox = (w - outerWidth * scale) / 2f
        val oy = (h - outerHeight * scale) / 2f
        val vw = videoWidth.toFloat().coerceAtLeast(1f)
        val vh = videoHeight.toFloat().coerceAtLeast(1f)
        val destW = m.baseWidth * m.scale * scale
        val destH = m.baseHeight * m.scale * scale
        val rotatedVideo = videoRotation % 180 != 0
        // 有的 ROM 的 MediaPlayer 会自动输出旋转后的尺寸，有的仍输出编码尺寸。
        val reportedRotated = rotatedVideo && rawVideoWidth > 0 && rawVideoHeight > 0 &&
            kotlin.math.abs(videoWidth - rawVideoHeight) <= 2 &&
            kotlin.math.abs(videoHeight - rawVideoWidth) <= 2
        val needTextureRotation = rotatedVideo && !reportedRotated
        val contentW = if (needTextureRotation) vh else vw
        val contentH = if (needTextureRotation) vw else vh
        // TextureView 默认会把视频缓冲拉伸到整个视图大小，因此矩阵必须在视图坐标系里
        // 先归一化到视图尺寸，再按 uniform 内容比例缩放，否则竖屏视频会被错误放大/裁切。
        val contentScale = destW / contentW
        val matrix = Matrix()
        matrix.postTranslate(-w / 2f, -h / 2f)
        matrix.postScale(contentScale * vw / w, contentScale * vh / h)
        if (needTextureRotation) matrix.postRotate(videoRotation.toFloat())
        matrix.postRotate(m.rotation)
        matrix.postTranslate(ox + m.x * scale, oy + m.y * scale)
        texture.setTransform(matrix)
        Log.i(TAG, "matrix ${m.fileName} view=${w}x${h} vw=${vw.toInt()}x${vh.toInt()} raw=${rawVideoWidth}x${rawVideoHeight} rot=$videoRotation reportedRotated=$reportedRotated needRot=$needTextureRotation content=${contentW.toInt()}x${contentH.toInt()} dest=${destW.toInt()}x${destH.toInt()} item=${m.baseWidth.toInt()}x${m.baseHeight.toInt()} scale=${m.scale} viewScale=$scale")
    }

    private companion object {
        const val TAG = "StageVideo"
    }
}
