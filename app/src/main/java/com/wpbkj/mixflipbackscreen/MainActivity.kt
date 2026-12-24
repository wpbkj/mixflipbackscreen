// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 WPBKJ

package com.wpbkj.mixflipbackscreen

import android.app.Presentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.RectF
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.hardware.display.DisplayManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import java.io.File
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.icons.ArrowRight
import top.yukonga.miuix.kmp.icon.icons.GitHub
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

class MainActivity : ComponentActivity() {
    private val displayManager by lazy { getSystemService(DisplayManager::class.java) }
    private val transform = OuterTransform()

    private var presentation: Presentation? = null
    private var stateApplied = false
    private var projecting by mutableStateOf(false)

    private var outerW = 1208f
    private var outerH = 1392f
    // 由实机照片校准（2026-12-24）：外屏两枚摄像头在投放态（旋转 180°）坐标系中的圆形遮挡。
    // 外屏逻辑像素：上方镜头 (196,193) r=164，下方镜头 (195,562) r=163。
    private val cameraCircles = listOf(
        CameraCircle(196f, 193f, 164f),
        CameraCircle(195f, 562f, 163f)
    )
    private val cameraAvoidRect = RectF(
        cameraCircles.minOf { it.centerX - it.radius },
        cameraCircles.minOf { it.centerY - it.radius },
        cameraCircles.maxOf { it.centerX + it.radius },
        cameraCircles.maxOf { it.centerY + it.radius }
    )

    private val historyDir by lazy { File(filesDir, "history").apply { mkdirs() } }
    private val historyPrefs by lazy { getSharedPreferences("outer_images", MODE_PRIVATE) }
    private var historyFiles by mutableStateOf<List<File>>(emptyList())
    private var currentFile: File? = null
    private var previewBitmap by mutableStateOf<Bitmap?>(null)
    private var previewAnimated by mutableStateOf<AnimatedImageDrawable?>(null)
    private var previewVideoFile by mutableStateOf<File?>(null)
    private var previewMediaWidth = 0
    private var previewMediaHeight = 0
    private var previewImageView: OuterImageView? = null
    private var previewVideoView: OuterVideoView? = null
    private var outerAnimated: AnimatedImageDrawable? = null
    private var outerVideoView: OuterVideoView? = null
    private var statusText by mutableStateOf("选择一张图片或视频开始预览")
    private var busy by mutableStateOf(false)
    private var zoomPercent by mutableStateOf(100)
    private var updateInfo by mutableStateOf<UpdateInfo?>(null)
    private var checkingUpdate = false
    private val updatePrefs by lazy { getSharedPreferences("app_updates", MODE_PRIVATE) }

    private val imagePicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            Log.i(TAG, "picked uri=$uri")
            importMedia(uri)
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}

        override fun onDisplayChanged(displayId: Int) {
            if (displayId != OUTER_DISPLAY_ID || !projecting) return
            val display = displayManager.getDisplay(OUTER_DISPLAY_ID) ?: return
            if (display.state == Display.STATE_ON && presentation?.isShowing != true) {
                Log.i(TAG, "outer display is on again, re-showing presentation")
                showPresentation(display)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        refreshOuterGeometry()
        transform.addListener { zoomPercent = (transform.userScale * 100f).roundToInt() }
        restoreHistory()
        setContentView()
        autoCheckForUpdates()
        displayManager.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        Log.i(TAG, "displays=" + displayManager.displays.joinToString { "id=${it.displayId} state=${it.state}" })
        Log.i(TAG, "outer geometry ${outerW}x${outerH} cameras=$cameraCircles")
    }

    private fun refreshOuterGeometry() {
        val display = displayManager.getDisplay(OUTER_DISPLAY_ID) ?: return
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
            outerW = metrics.widthPixels.toFloat()
            outerH = metrics.heightPixels.toFloat()
        }
    }

    private fun setContentView() {
        setContent {
            val darkTheme = isSystemInDarkTheme()
            MiuixTheme(colors = if (darkTheme) darkColorScheme() else lightColorScheme()) {
                var screen by remember { mutableStateOf(AppScreen.MAIN) }
                BackHandler(enabled = screen != AppScreen.MAIN) {
                    screen = if (screen == AppScreen.LICENSE) AppScreen.ABOUT else AppScreen.MAIN
                }
                when (screen) {
                    AppScreen.MAIN -> Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    topBar = {
                        TopAppBar(
                            title = "MIXFLIP外屏投放",
                            actions = {
                                IconButton(
                                    onClick = { screen = AppScreen.ABOUT },
                                    modifier = Modifier.offset(x = (-11).dp, y = (-3).dp)
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_info),
                                        contentDescription = "关于",
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        )
                    },
                    containerColor = MiuixTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Card(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            cornerRadius = 24.dp,
                            insideMargin = DpSize(12.dp, 12.dp),
                            color = MiuixTheme.colorScheme.surfaceContainer
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                if (previewVideoFile != null) {
                                    val file = previewVideoFile
                                    if (file != null) {
                                        AndroidView(
                                            factory = { ctx ->
                                                OuterVideoView(
                                                    ctx,
                                                    transform,
                                                    interactive = true,
                                                    showCameraMask = true,
                                                    outerWidth = outerW,
                                                    outerHeight = outerH,
                                                    cameras = cameraCircles
                                                )
                                            },
                                            update = { view ->
                                                previewVideoView = view
                                                view.setVideo(file)
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(outerW / outerH)
                                                .clip(RoundedCornerShape(14.dp))
                                        )
                                    }
                                } else if (previewBitmap != null || previewAnimated != null) {
                                    AndroidView(
                                        factory = { ctx ->
                                            OuterImageView(
                                                ctx,
                                                transform,
                                                interactive = true,
                                                showCameraMask = true,
                                                outerWidth = outerW,
                                                outerHeight = outerH,
                                                cameras = cameraCircles
                                            )
                                        },
                                        update = { view ->
                                            previewImageView = view
                                            val bitmap = previewBitmap
                                            if (bitmap != null) {
                                                view.setImage(bitmap)
                                            } else {
                                                view.setAnimatedDrawable(previewAnimated)
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(outerW / outerH)
                                            .clip(RoundedCornerShape(14.dp))
                                    )
                                } else {
                                    Text(
                                        "尚未选择图片或视频",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackgroundVariant
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            statusText,
                            style = MiuixTheme.textStyles.body2,
                            textAlign = TextAlign.Center,
                            color = MiuixTheme.colorScheme.onBackgroundVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "外屏 ${outerW.toInt()}×${outerH.toInt()} · 缩放 $zoomPercent% · 拖动移动 / 双指缩放",
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onBackgroundVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    imagePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                                text = if (hasPreviewMedia()) "更换素材" else "选择素材"
                            )
                            Button(
                                onClick = { resetTransform() },
                                enabled = !busy && hasPreviewMedia(),
                                modifier = Modifier.weight(1f),
                                text = "复位"
                            )
                            Button(
                                onClick = { fitToSafeArea() },
                                enabled = !busy && hasPreviewMedia(),
                                modifier = Modifier.weight(1f),
                                text = "避开镜头"
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { if (projecting) cancelProjection() else startProjection() },
                            enabled = !busy && hasPreviewMedia(),
                            submit = !projecting,
                            modifier = Modifier.fillMaxWidth(),
                            text = if (projecting) "取消投放" else "投放到外屏"
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "历史素材",
                                style = MiuixTheme.textStyles.title4,
                                modifier = Modifier.weight(1f)
                            )
                            if (historyFiles.isNotEmpty()) {
                                Text(
                                    "长按删除",
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = MiuixTheme.colorScheme.onBackgroundVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        if (historyFiles.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(76.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MiuixTheme.colorScheme.surfaceContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "设置过的图片或视频会显示在这里，长按可删除",
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = MiuixTheme.colorScheme.onBackgroundVariant
                                )
                            }
                        } else {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                items(historyFiles, key = { it.name }) { file ->
                                    HistoryThumbnail(
                                        file = file,
                                        selected = currentFile?.name == file.name,
                                        onClick = { selectHistoryFile(file) },
                                        onLongClick = { deleteHistory(file) }
                                    )
                                }
                            }
                        }
                    }
                }
                    AppScreen.ABOUT -> AboutScreen(
                        onBack = { screen = AppScreen.MAIN },
                        onOpenUrl = { openUrl(it) },
                        onOpenLicense = { screen = AppScreen.LICENSE },
                        onCheckUpdate = { checkForUpdate(manual = true) }
                    )
                    AppScreen.LICENSE -> LicenseScreen(onBack = { screen = AppScreen.ABOUT })
                }
                updateInfo?.let { info ->
                    UpdateDialog(
                        info = info,
                        currentVersion = currentVersionName(),
                        onDismiss = { updateInfo = null },
                        onDownload = {
                            updateInfo = null
                            openUrl(info.downloadUrl)
                        }
                    )
                }
            }
        }
    }

    private fun currentVersionName(): String =
        runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "0"

    private fun autoCheckForUpdates() {
        val lastCheck = updatePrefs.getLong(KEY_UPDATE_LAST_CHECK, 0L)
        if (System.currentTimeMillis() - lastCheck < UPDATE_CHECK_INTERVAL_MS) return
        checkForUpdate(manual = false)
    }

    private fun checkForUpdate(manual: Boolean) {
        if (checkingUpdate) {
            if (manual) Toast.makeText(this, "正在检查更新…", Toast.LENGTH_SHORT).show()
            return
        }
        checkingUpdate = true
        val current = currentVersionName()
        thread(name = "update-check") {
            val result = UpdateChecker.checkLatest(current)
            runOnUiThread {
                checkingUpdate = false
                when (result) {
                    is UpdateCheckResult.Available -> {
                        updatePrefs.edit().putLong(KEY_UPDATE_LAST_CHECK, System.currentTimeMillis()).apply()
                        updateInfo = result.info
                    }
                    UpdateCheckResult.UpToDate -> {
                        updatePrefs.edit().putLong(KEY_UPDATE_LAST_CHECK, System.currentTimeMillis()).apply()
                        if (manual) Toast.makeText(this, "当前已是最新版本", Toast.LENGTH_SHORT).show()
                    }
                    is UpdateCheckResult.Failed -> {
                        Log.w(TAG, "update check failed: ${result.message}")
                        if (manual) {
                            Toast.makeText(this, "检查更新失败：${result.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (t: Throwable) {
            Log.w(TAG, "openUrl failed: $url", t)
            Toast.makeText(this, "未找到可打开链接的应用", Toast.LENGTH_SHORT).show()
        }
    }

    private fun outerDisplay(): Display? =
        displayManager.getDisplay(OUTER_DISPLAY_ID)
            ?: displayManager.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }

    private fun restoreHistory() {
        val files = readHistoryFiles()
        historyFiles = files
        val keep = files.map { it.name }.toSet()
        historyDir.listFiles()?.forEach { f ->
            if (f.isFile && (f.name.endsWith(".part") || f.name !in keep)) f.delete()
        }
        val target = files.firstOrNull { it.name == historyPrefs.getString(KEY_LAST, null) }
            ?: files.firstOrNull()
        if (target == null) {
            statusText = "选择一张图片或视频开始预览"
            return
        }
        busy = true
        statusText = "正在恢复上一次设置的素材…"
        thread {
            val media = decodeMediaFromFile(target, (outerW * 2).toInt(), (outerH * 2).toInt())
            runOnUiThread {
                busy = false
                if (media == null) {
                    statusText = "上一次的素材无法读取，请重新选择"
                    return@runOnUiThread
                }
                currentFile = target
                applyPreviewMedia(media)
                resetTransform()
                if (historyFiles.firstOrNull()?.name != target.name) {
                    historyFiles = listOf(target) + historyFiles.filter { it.name != target.name }
                }
                persistHistory(target.name)
                statusText = PREVIEW_HINT
                Log.i(TAG, "restored last media ${target.name}")
            }
        }
    }

    private fun importMedia(uri: Uri) {
        dismissPresentation()
        val needReset = stateApplied
        busy = true
        statusText = "正在读取素材…"
        thread {
            var resetOk = true
            if (needReset) {
                val r = DeviceState.reset()
                resetOk = r.ok
                Log.i(TAG, "reset before decode=$r")
            }
            val file = saveMediaToHistory(uri)
            val media = file?.let { decodeMediaFromFile(it, (outerW * 2).toInt(), (outerH * 2).toInt()) }
            runOnUiThread {
                if (needReset && resetOk) stateApplied = false
                busy = false
                if (file == null || media == null) {
                    statusText = "素材读取失败"
                    return@runOnUiThread
                }
                currentFile = file
                applyPreviewMedia(media)
                resetTransform()
                historyFiles = (listOf(file) + historyFiles.filter { it.name != file.name })
                    .distinctBy { it.name }
                    .take(MAX_HISTORY)
                persistHistory(file.name)
                trimHistoryFiles()
                statusText = PREVIEW_HINT
            }
        }
    }

    private fun selectHistoryFile(file: File) {
        if (busy || !file.isFile) return
        if (currentFile?.name == file.name && hasPreviewMedia()) {
            if (historyFiles.firstOrNull()?.name != file.name) {
                historyFiles = listOf(file) + historyFiles.filter { it.name != file.name }
            }
            persistHistory(file.name)
            return
        }
        loadMediaFile(file, moveToFront = true)
    }

    private fun loadMediaFile(file: File, moveToFront: Boolean) {
        dismissPresentation()
        val needReset = stateApplied
        busy = true
        statusText = "正在读取素材…"
        thread {
            var resetOk = true
            if (needReset) {
                val r = DeviceState.reset()
                resetOk = r.ok
                Log.i(TAG, "reset before decode=$r")
            }
            val media = decodeMediaFromFile(file, (outerW * 2).toInt(), (outerH * 2).toInt())
            runOnUiThread {
                if (needReset && resetOk) stateApplied = false
                busy = false
                if (media == null) {
                    statusText = "素材读取失败"
                    return@runOnUiThread
                }
                currentFile = file
                applyPreviewMedia(media)
                resetTransform()
                if (moveToFront) {
                    historyFiles = (listOf(file) + historyFiles.filter { it.name != file.name })
                        .distinctBy { it.name }
                        .take(MAX_HISTORY)
                    trimHistoryFiles()
                }
                persistHistory(file.name)
                statusText = PREVIEW_HINT
                Log.i(TAG, "loaded history media ${file.name}")
            }
        }
    }

    private fun deleteHistory(file: File) {
        if (busy) return
        if (currentFile?.name != file.name) {
            file.delete()
            historyFiles = historyFiles.filter { it.name != file.name }
            persistHistory(currentFile?.name)
            statusText = "已删除历史素材"
            return
        }
        val remaining = historyFiles.filter { it.name != file.name }
        dismissPresentation()
        busy = true
        statusText = "正在删除…"
        thread {
            if (stateApplied) {
                val r = DeviceState.reset()
                Log.i(TAG, "reset before delete=$r")
                if (r.ok) stateApplied = false
            }
            file.delete()
            val next = remaining.firstOrNull()
            val nextMedia = next?.let {
                decodeMediaFromFile(it, (outerW * 2).toInt(), (outerH * 2).toInt())
            }
            runOnUiThread {
                busy = false
                historyFiles = remaining
                currentFile = if (nextMedia != null) next else null
                if (nextMedia != null) {
                    applyPreviewMedia(nextMedia)
                    resetTransform()
                } else {
                    clearPreviewMedia()
                }
                persistHistory(currentFile?.name)
                statusText = if (nextMedia != null) {
                    "已删除，已切换到下一项历史素材"
                } else {
                    "已删除，可选择一张新图片或视频"
                }
            }
        }
    }

    private fun extensionForUri(uri: Uri): String {
        val mime = contentResolver.getType(uri)?.lowercase().orEmpty()
        return when {
            mime == "image/gif" -> "gif"
            mime == "image/webp" -> "webp"
            mime == "video/webm" -> "webm"
            mime == "video/x-matroska" -> "mkv"
            mime == "video/quicktime" -> "mov"
            mime == "video/3gpp" -> "3gp"
            mime == "video/3gpp2" -> "3g2"
            mime.startsWith("video/") -> "mp4"
            else -> "img"
        }
    }

    private fun saveMediaToHistory(uri: Uri): File? {
        val tmp = File(historyDir, "tmp_${System.currentTimeMillis()}_${Thread.currentThread().id}.part")
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = contentResolver.openInputStream(uri) ?: return null
            input.use { ins ->
                tmp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val dest = File(historyDir, "$hash.${extensionForUri(uri)}")
            if (dest.exists()) {
                tmp.delete()
                dest
            } else {
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
                dest
            }
        } catch (t: Throwable) {
            Log.e(TAG, "saveMediaToHistory failed", t)
            tmp.delete()
            null
        }
    }

    private fun readHistoryFiles(): List<File> {
        val names = historyPrefs.getString(KEY_HISTORY, "").orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }
        return names.map { File(historyDir, it) }
            .filter { it.isFile }
            .distinctBy { it.name }
            .take(MAX_HISTORY)
    }

    private fun persistHistory(lastName: String?) {
        val editor = historyPrefs.edit()
            .putString(KEY_HISTORY, historyFiles.joinToString("\n") { it.name })
        if (lastName != null) editor.putString(KEY_LAST, lastName) else editor.remove(KEY_LAST)
        editor.apply()
    }

    private fun trimHistoryFiles() {
        val keep = historyFiles.map { it.name }.toSet()
        historyDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name !in keep) f.delete()
        }
    }

    private fun hasPreviewMedia(): Boolean =
        previewBitmap != null || previewAnimated != null || previewVideoFile != null

    private fun clearPreviewMedia() {
        previewVideoView?.release()
        previewVideoView = null
        previewAnimated?.let {
            it.stop()
            it.callback = null
        }
        previewAnimated = null
        previewBitmap = null
        previewVideoFile = null
        previewMediaWidth = 0
        previewMediaHeight = 0
    }

    private fun applyPreviewMedia(media: LoadedMedia) {
        previewVideoView?.release()
        previewVideoView = null
        previewAnimated?.let {
            it.stop()
            it.callback = null
        }
        previewAnimated = null
        previewBitmap = null
        previewVideoFile = null
        previewMediaWidth = media.width
        previewMediaHeight = media.height
        when (media) {
            is LoadedMedia.Still -> previewBitmap = media.bitmap
            is LoadedMedia.Animated -> previewAnimated = media.drawable
            is LoadedMedia.Video -> previewVideoFile = media.file
        }
    }

    private fun decodeMediaFromFile(file: File, maxWidth: Int, maxHeight: Int): LoadedMedia? {
        if (isVideoFile(file)) {
            val (w, h) = readVideoSize(file)
            if (w <= 0 || h <= 0) return null
            return LoadedMedia.Video(file, w, h)
        }
        return try {
            val source = ImageDecoder.createSource(file)
            val drawable = ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                if (!info.isAnimated) {
                    val w = info.size.width
                    val h = info.size.height
                    if (w > 0 && h > 0 && maxWidth > 0 && maxHeight > 0) {
                        val scale = minOf(maxWidth.toFloat() / w, maxHeight.toFloat() / h, 1f)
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
            when (drawable) {
                is AnimatedImageDrawable -> {
                    drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    LoadedMedia.Animated(drawable)
                }
                is BitmapDrawable -> drawable.bitmap?.let { LoadedMedia.Still(it) }
                else -> null
            }
        } catch (t: Throwable) {
            Log.e(TAG, "decodeMediaFromFile failed file=${file.name}", t)
            null
        }
    }

    private fun decodeAnimatedDrawable(file: File): AnimatedImageDrawable? {
        return try {
            val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            (drawable as? AnimatedImageDrawable)?.also {
                it.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            }
        } catch (t: Throwable) {
            Log.e(TAG, "decodeAnimatedDrawable failed file=${file.name}", t)
            null
        }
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

    private fun decodeBitmap(file: File, maxWidth: Int, maxHeight: Int): Bitmap? {
        return try {
            val source = ImageDecoder.createSource(file)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                if (w > 0 && h > 0 && maxWidth > 0 && maxHeight > 0) {
                    val scale = minOf(maxWidth.toFloat() / w, maxHeight.toFloat() / h, 1f)
                    if (scale < 1f) {
                        decoder.setTargetSize(
                            (w * scale).toInt().coerceAtLeast(1),
                            (h * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (t: Throwable) {
            Log.e(TAG, "decodeBitmap failed", t)
            null
        }
    }

    private fun resetTransform() {
        transform.userScale = 1f
        transform.tx = 0f
        transform.ty = 0f
        transform.notifyChanged()
    }

    /** 在摄像头右侧条带与下方条带中选能放得更大的一块，把图片完整放进其中。 */
    private fun fitToSafeArea() {
        val mediaW = previewMediaWidth
        val mediaH = previewMediaHeight
        if (mediaW <= 0 || mediaH <= 0) return
        val baseScale = min(outerW / mediaW, outerH / mediaH)
        val candidates = listOf(
            RectF(cameraAvoidRect.right, 0f, outerW, outerH),
            RectF(0f, cameraAvoidRect.bottom, outerW, outerH)
        )
        var best: RectF? = null
        var bestScale = 0f
        for (rect in candidates) {
            if (rect.width() <= 0f || rect.height() <= 0f) continue
            val usableW = (rect.width() - 24f).coerceAtLeast(1f)
            val usableH = (rect.height() - 24f).coerceAtLeast(1f)
            val s = min(usableW / mediaW, usableH / mediaH)
            if (s > bestScale) {
                bestScale = s
                best = rect
            }
        }
        if (best == null) return
        transform.userScale = (bestScale / baseScale).coerceIn(0.2f, 6f)
        transform.tx = best.centerX() - outerW / 2f
        transform.ty = best.centerY() - outerH / 2f
        transform.notifyChanged()
    }

    private fun startProjection() {
        if (!hasPreviewMedia() || busy) return
        busy = true
        statusText = "正在开启外屏…如弹出 Root 授权请允许"
        thread {
            val res = if (stateApplied) DeviceState.Result(true, "kept", "") else DeviceState.setConcurrent()
            Log.i(TAG, "state result=$res")
            if (!res.ok) {
                runOnUiThread {
                    busy = false
                    statusText = "开启外屏失败：${res.message.take(160)}"
                }
                return@thread
            }
            var display = outerDisplay()
            var tries = 0
            while (display != null && display.state != Display.STATE_ON && tries < 30) {
                Thread.sleep(100)
                display = outerDisplay()
                tries++
            }
            if (display == null) {
                runOnUiThread {
                    busy = false
                    statusText = "未找到外屏"
                }
                return@thread
            }
            runOnUiThread {
                stateApplied = true
                busy = false
                showPresentation(display)
                statusText = "已投放到外屏（${display.width}×${display.height}）· 可继续拖动预览实时调整"
            }
        }
    }

    private fun cancelProjection() {
        dismissPresentation()
        if (!stateApplied) {
            statusText = "已取消投放，可继续调整后重新投放"
            return
        }
        busy = true
        statusText = "正在关闭外屏…"
        thread {
            val r = DeviceState.reset()
            Log.i(TAG, "reset state=$r")
            runOnUiThread {
                if (r.ok) stateApplied = false
                busy = false
                statusText = if (r.ok) "已取消投放，可继续调整后重新投放" else "关闭外屏失败：${r.message.take(120)}"
            }
        }
    }

    private fun dismissPresentation() {
        projecting = false
        presentation?.dismiss()
        presentation = null
        releaseOuterMedia()
    }

    private fun releaseOuterMedia() {
        outerVideoView?.release()
        outerVideoView = null
        outerAnimated?.let {
            it.stop()
            it.callback = null
        }
        outerAnimated = null
    }

    private fun showPresentation(display: Display) {
        if (!hasPreviewMedia()) return
        try {
            presentation?.dismiss()
            releaseOuterMedia()
            val p = Presentation(this, display, android.R.style.Theme_DeviceDefault_NoActionBar)
            val view: View = if (previewVideoFile != null) {
                val start = previewVideoView?.currentPositionMs() ?: 0
                val videoView = OuterVideoView(
                    this,
                    transform,
                    interactive = false,
                    showCameraMask = false,
                    outerWidth = outerW,
                    outerHeight = outerH,
                    cameras = cameraCircles,
                    muted = true
                )
                videoView.setVideo(previewVideoFile!!, start)
                outerVideoView = videoView
                videoView
            } else {
                val imageView = OuterImageView(
                    this,
                    transform,
                    interactive = false,
                    showCameraMask = false,
                    outerWidth = outerW,
                    outerHeight = outerH,
                    cameras = cameraCircles
                )
                val animated = previewAnimated
                if (animated != null) {
                    val animatedDrawable = currentFile?.let { decodeAnimatedDrawable(it) }
                    if (animatedDrawable != null) {
                        outerAnimated = animatedDrawable
                        imageView.setAnimatedDrawable(animatedDrawable)
                    } else {
                        val bitmap = previewBitmap
                        if (bitmap != null) {
                            imageView.setImage(bitmap)
                        } else {
                            projecting = false
                            statusText = "外屏显示失败：无法读取动图"
                            return
                        }
                    }
                } else {
                    imageView.setImage(previewBitmap)
                }
                imageView
            }
            p.setContentView(
                view,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            p.setOnDismissListener {
                if (presentation === p) {
                    presentation = null
                    projecting = false
                    releaseOuterMedia()
                    Log.i(TAG, "presentation dismissed")
                }
            }
            p.show()
            presentation = p
            projecting = true
            Log.i(TAG, "presentation shown on display ${display.displayId} state=${display.state}")
        } catch (t: Throwable) {
            releaseOuterMedia()
            projecting = false
            Log.e(TAG, "showPresentation failed", t)
            statusText = "外屏显示失败：${t.message}"
        }
    }

    override fun onDestroy() {
        displayManager.unregisterDisplayListener(displayListener)
        projecting = false
        presentation?.dismiss()
        presentation = null
        releaseOuterMedia()
        previewVideoView?.release()
        previewVideoView = null
        previewAnimated?.let {
            it.stop()
            it.callback = null
        }
        if (stateApplied && !isChangingConfigurations) {
            stateApplied = false
            val r = DeviceState.reset()
            Log.i(TAG, "onDestroy reset state=$r")
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "OuterTest"
        private const val OUTER_DISPLAY_ID = 1
        private const val KEY_HISTORY = "history"
        private const val KEY_LAST = "last"
        private const val MAX_HISTORY = 30
        private const val PREVIEW_HINT = "拖动或双指缩放调整构图，可点“避开镜头”；满意后点“投放到外屏”"
    }
}

private val VIDEO_EXTENSIONS = setOf(
    "mp4", "mkv", "webm", "3gp", "3g2", "mov", "m4v", "ts", "avi", "flv", "vid"
)

private fun isVideoFile(file: File): Boolean =
    file.extension.lowercase() in VIDEO_EXTENSIONS

private sealed interface LoadedMedia {
    val width: Int
    val height: Int

    data class Still(val bitmap: Bitmap) : LoadedMedia {
        override val width: Int get() = bitmap.width
        override val height: Int get() = bitmap.height
    }

    data class Animated(val drawable: AnimatedImageDrawable) : LoadedMedia {
        override val width: Int get() = drawable.intrinsicWidth
        override val height: Int get() = drawable.intrinsicHeight
    }

    data class Video(val file: File, override val width: Int, override val height: Int) : LoadedMedia
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryThumbnail(
    file: File,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var thumb by remember(file.absolutePath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file.absolutePath) {
        thumb = withContext(Dispatchers.IO) { decodeThumbnail(file)?.asImageBitmap() }
    }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .size(88.dp)
            .clip(shape)
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .then(
                if (selected) {
                    Modifier.border(2.dp, MiuixTheme.colorScheme.primary, shape)
                } else {
                    Modifier
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center
    ) {
        val bitmap = thumb
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "历史素材",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                "…",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onBackgroundVariant
            )
        }
    }
}

private fun decodeThumbnail(file: File): Bitmap? {
    if (isVideoFile(file)) return decodeVideoThumbnail(file)
    return try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            if (w > 0 && h > 0) {
                val scale = minOf(384f / w, 384f / h, 1f)
                if (scale < 1f) {
                    decoder.setTargetSize(
                        (w * scale).toInt().coerceAtLeast(1),
                        (h * scale).toInt().coerceAtLeast(1)
                    )
                }
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (t: Throwable) {
        Log.e("OuterTest", "decodeThumbnail failed", t)
        null
    }
}

private fun decodeVideoThumbnail(file: File): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.absolutePath)
        val frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.frameAtTime
        if (frame == null) {
            null
        } else {
            val scale = minOf(384f / frame.width, 384f / frame.height, 1f)
            if (scale < 1f) {
                val scaled = Bitmap.createScaledBitmap(
                    frame,
                    (frame.width * scale).toInt().coerceAtLeast(1),
                    (frame.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== frame) frame.recycle()
                scaled
            } else {
                frame
            }
        }
    } catch (t: Throwable) {
        Log.e("OuterTest", "decodeVideoThumbnail failed file=${file.name}", t)
        null
    } finally {
        try {
            retriever.release()
        } catch (_: Throwable) {
        }
    }
}

private enum class AppScreen { MAIN, ABOUT, LICENSE }

private const val GITHUB_URL = "https://github.com/wpbkj/mixflipbackscreen"
private const val KEY_UPDATE_LAST_CHECK = "last_success_at"
private const val UPDATE_CHECK_INTERVAL_MS = 12L * 60 * 60 * 1000

private data class OpenSourceComponent(
    val name: String,
    val version: String,
    val license: String,
    val copyright: String,
    val url: String
)

private val OPEN_SOURCE_COMPONENTS = listOf(
    OpenSourceComponent(
        name = "Miuix",
        version = "0.2.9",
        license = "Apache License 2.0",
        copyright = "Copyright © compose-miuix-ui contributors",
        url = "https://github.com/compose-miuix-ui/miuix"
    ),
    OpenSourceComponent(
        name = "Jetpack Compose",
        version = "BOM 2024.09.00",
        license = "Apache License 2.0",
        copyright = "Copyright © The Android Open Source Project",
        url = "https://developer.android.com/jetpack/compose"
    ),
    OpenSourceComponent(
        name = "AndroidX Core / Activity / Lifecycle",
        version = "core-ktx 1.10.1 · activity-compose 1.8.0 · lifecycle 2.6.1",
        license = "Apache License 2.0",
        copyright = "Copyright © The Android Open Source Project",
        url = "https://developer.android.com/jetpack/androidx"
    ),
    OpenSourceComponent(
        name = "Kotlin & kotlinx.coroutines",
        version = "Kotlin 2.0.21",
        license = "Apache License 2.0",
        copyright = "Copyright © JetBrains s.r.o. and contributors",
        url = "https://kotlinlang.org/"
    ),
    OpenSourceComponent(
        name = "Material Icons",
        version = "Info 图标",
        license = "Apache License 2.0",
        copyright = "Copyright © Google LLC",
        url = "https://fonts.google.com/icons"
    )
)

@Composable
private fun AppIconBadge(size: Dp = 88.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.235f))
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = "应用图标",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun AboutDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MiuixTheme.colorScheme.dividerLine)
    )
}

@Composable
private fun AboutInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurfaceContainer
        )
        Spacer(Modifier.weight(1f))
        Text(
            value,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun AboutLinkRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurfaceContainer
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
            textAlign = TextAlign.End,
            maxLines = 2,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = MiuixIcons.ArrowRight,
            contentDescription = "打开",
            tint = MiuixTheme.colorScheme.onSurfaceContainerVariant,
            modifier = Modifier
                .padding(start = 6.dp)
                .size(18.dp)
        )
    }
}

@Composable
private fun OpenSourceRow(item: OpenSourceComponent, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.name,
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurfaceContainer,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = MiuixIcons.ArrowRight,
                contentDescription = "打开项目主页",
                tint = MiuixTheme.colorScheme.onSurfaceContainerVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            "${item.version} · ${item.license}",
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceContainerVariant
        )
        Text(
            item.copyright,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceContainerVariant
        )
    }
}

@Composable
private fun AboutScreen(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenLicense: () -> Unit,
    onCheckUpdate: () -> Unit
) {
    val context = LocalContext.current
    val appName = stringResource(R.string.app_name)
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = "关于",
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.offset(x = 11.dp, y = (-3).dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back_chevron),
                            contentDescription = "返回",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onOpenUrl(GITHUB_URL) },
                        modifier = Modifier.offset(x = (-11).dp, y = (-3).dp)
                    ) {
                        Icon(
                            imageVector = MiuixIcons.GitHub,
                            contentDescription = "GitHub",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )
        },
        containerColor = MiuixTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(14.dp))
            AppIconBadge(size = 84.dp)
            Spacer(Modifier.height(14.dp))
            Text(
                appName,
                style = MiuixTheme.textStyles.title1,
                color = MiuixTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "版本 $versionName",
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onBackgroundVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "基于Xiaomi MIX Flip 2打造的外屏投放工具",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 24.dp,
                insideMargin = DpSize(16.dp, 10.dp),
                color = MiuixTheme.colorScheme.surfaceContainer
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AboutInfoRow("作者", stringResource(R.string.app_author))
                    AboutDivider()
                    AboutLinkRow(
                        title = "GitHub",
                        value = GITHUB_URL.removePrefix("https://"),
                        onClick = { onOpenUrl(GITHUB_URL) }
                    )
                    AboutDivider()
                    AboutLinkRow(
                        title = "检查更新",
                        value = "当前版本 $versionName",
                        onClick = onCheckUpdate
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 24.dp,
                insideMargin = DpSize(16.dp, 12.dp),
                color = MiuixTheme.colorScheme.surfaceContainer
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "开源引用",
                        style = MiuixTheme.textStyles.title4,
                        color = MiuixTheme.colorScheme.onSurfaceContainer,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    OPEN_SOURCE_COMPONENTS.forEachIndexed { index, item ->
                        if (index > 0) AboutDivider()
                        OpenSourceRow(item = item, onClick = { onOpenUrl(item.url) })
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 24.dp,
                insideMargin = DpSize(16.dp, 12.dp),
                color = MiuixTheme.colorScheme.surfaceContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenLicense)
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "开源许可",
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurfaceContainer
                        )
                        Text(
                            "GPL-3.0 应用许可 · Apache-2.0 第三方许可",
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceContainerVariant
                        )
                    }
                    Icon(
                        imageVector = MiuixIcons.ArrowRight,
                        contentDescription = "查看完整许可证",
                        tint = MiuixTheme.colorScheme.onSurfaceContainerVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "本应用以 GPL-3.0-only 许可发布，完整源码见 GitHub 仓库。",
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "本应用非小米官方应用，与 Xiaomi / MIX 无关联。",
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun UpdateDialog(
    info: UpdateInfo,
    currentVersion: String,
    onDismiss: () -> Unit,
    onDownload: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            insideMargin = DpSize(20.dp, 18.dp),
            color = MiuixTheme.colorScheme.surfaceContainer
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "发现新版本",
                    style = MiuixTheme.textStyles.title4,
                    color = MiuixTheme.colorScheme.onSurfaceContainer
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "当前 v$currentVersion  →  最新 v${info.versionName}",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceContainerVariant
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    info.notes.ifBlank { "新版本已发布，建议前往 GitHub 下载更新。" },
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceContainer,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        text = "稍后"
                    )
                    Button(
                        onClick = onDownload,
                        modifier = Modifier.weight(1f),
                        text = "前往下载",
                        submit = true
                    )
                }
            }
        }
    }
}

@Composable
private fun LicenseScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(LicenseKind.APP) }
    val licenseText = remember(kind) {
        runCatching {
            context.assets.open(kind.asset).bufferedReader().use { it.readText() }
        }.getOrDefault("无法读取许可证文本").let(::formatLicenseText)
    }
    val paragraphs = remember(licenseText) {
        licenseText.split("\n\n").filter { it.isNotBlank() }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = "开源许可",
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.offset(x = 11.dp, y = (-3).dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back_chevron),
                            contentDescription = "返回",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            )
        },
        containerColor = MiuixTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LicenseKind.entries.forEach { entry ->
                    val selected = entry == kind
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (selected) MiuixTheme.colorScheme.primary
                                else MiuixTheme.colorScheme.surfaceContainer
                            )
                            .clickable { kind = entry }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            entry.label,
                            style = MiuixTheme.textStyles.footnote1,
                            color = if (selected) Color.White
                            else MiuixTheme.colorScheme.onSurfaceContainer
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                kind.description,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
                modifier = Modifier.padding(bottom = 10.dp)
            )
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                cornerRadius = 24.dp,
                insideMargin = DpSize(16.dp, 14.dp),
                color = MiuixTheme.colorScheme.surfaceContainer
            ) {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(paragraphs) { paragraph ->
                        Text(
                            text = paragraph,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceContainer,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

private enum class LicenseKind(val label: String, val asset: String, val description: String) {
    APP(
        label = "本应用 · GPL-3.0",
        asset = "licenses/GPL-3.0.txt",
        description = "MIXFLIP外屏投放 的源代码以 GNU General Public License v3.0（GPL-3.0-only）许可发布，完整对应源码见 GitHub 仓库：https://github.com/wpbkj/mixflipbackscreen 。你可以在遵守 GPL-3.0 的前提下自由使用、研究、修改和再分发；再分发时须提供对应源码并保留许可证与版权声明。"
    ),
    THIRD(
        label = "第三方 · Apache-2.0",
        asset = "licenses/Apache-2.0.txt",
        description = "本应用使用的第三方开源组件（Miuix、Jetpack Compose、AndroidX、Kotlin 等）遵循 Apache License 2.0，各组件版权归其各自作者所有。"
    )
}

private fun formatLicenseText(raw: String): String {
    return raw.split(Regex("\\n\\s*\\n"))
        .map { paragraph ->
            paragraph.lines()
                .joinToString(" ") { it.trim() }
                .replace(Regex("\\s+"), " ")
                .trim()
        }
        .filter { it.isNotEmpty() }
        .joinToString("\n\n")
}
