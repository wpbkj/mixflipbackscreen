// SPDX-License-Identifier: GPL-3.0-only
// Copyright (c) 2026 WPBKJ

package com.wpbkj.mixflipbackscreen

import android.app.Presentation
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import android.provider.Settings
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import java.io.File
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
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
    private var presentation: Presentation? = null
    private var stateApplied = false
    private var projecting by mutableStateOf(false)

    private var outerW = 1208f
    private var outerH = 1392f
    // 由实机照片校准（2026-12-24）：外屏两枚摄像头在投放态（旋转 180°）坐标系中的圆形遮挡。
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
    private val scene = SceneState()
    private val projectStore by lazy { ProjectStore(this) }
    private var projects by mutableStateOf<List<ProjectInfo>>(emptyList())
    private var currentProjectId by mutableStateOf<String?>(null)
    private var pendingDeleteProjectId by mutableStateOf<String?>(null)
    private var thumbGeneration = 0
    private var previewStage: OuterStageView? = null
    private var outerStage: OuterStageView? = null
    private var textEditing by mutableStateOf(false)
    private var editingText by mutableStateOf<TextItem?>(null)
    private var textEditSnapshot: TextItem? = null
    private var textEditIsNew = false
    private var bgEditing by mutableStateOf(false)
    private var bgEditSnapshot = android.graphics.Color.BLACK
    private val textPrefs by lazy { getSharedPreferences("text_layers", MODE_PRIVATE) }
    private val scenePrefs by lazy { getSharedPreferences("scene", MODE_PRIVATE) }
    private val sceneSaveHandler = Handler(Looper.getMainLooper())
    private val sceneSaveRunnable = Runnable { persistScene() }
    private val sceneSaveListener: () -> Unit = { scheduleSceneSave() }
    private var statusText by mutableStateOf("选择素材或添加文字开始预览")
    private var busy by mutableStateOf(false)
    private var reconcilePending = false
    private var screenQuarterDeg by mutableStateOf(0)
    private var autoRotateTracking = false
    private var screen by mutableStateOf(AppScreen.MAIN)
    private var updateInfo by mutableStateOf<UpdateInfo?>(null)
    private var checkingUpdate = false
    private val updatePrefs by lazy { getSharedPreferences("app_updates", MODE_PRIVATE) }
    private val projectionPrefs by lazy { getSharedPreferences(PROJECTION_PREFS, MODE_PRIVATE) }
    private var pendingShare: SharedPayload? = null
    private val shareRetryRunnable = Runnable { maybeProcessPendingShare() }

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
            if (displayId == Display.DEFAULT_DISPLAY) {
                refreshAutoRotation()
                return
            }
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
        restoreHistory()
        scene.addListener(sceneSaveListener)
        setContentView()
        autoCheckForUpdates()
        if (savedInstanceState == null) handleShareIntent(intent)
        displayManager.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        Log.i(TAG, "displays=" + displayManager.displays.joinToString { "id=${it.displayId} state=${it.state}" })
        Log.i(TAG, "outer geometry ${outerW}x${outerH} cameras=$cameraCircles")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshAutoRotation()
        reconcileProjectionState()
    }

    override fun onStop() {
        super.onStop()
        flushSceneSave()
        if (isFinishing && !isChangingConfigurations) {
            dismissPresentation()
            val wasActive = stateApplied || projectionPrefs.getBoolean(KEY_PROJECTION_ACTIVE, false)
            stateApplied = false
            markProjectionInactive()
            if (wasActive) {
                thread(name = "stop-finish") {
                    val r = DeviceState.reset()
                    Log.i(TAG, "onStop finish reset=$r")
                }
            }
        }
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

    private fun isAutoRotateEnabled(): Boolean = runCatching {
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    }.getOrDefault(false)

    private fun currentDefaultDisplayRotation(): Int =
        displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: 0

    /** 开启系统自动旋转时，让整个画布内容跟随默认屏幕方向旋转；关闭后撤销自动旋转部分，保留手动旋转。 */
    private fun refreshAutoRotation() {
        val enabled = isAutoRotateEnabled()
        autoRotateTracking = enabled
        val desired = if (enabled) normalizeRotation(currentDefaultDisplayRotation() * 90f) else 0f
        val stored = normalizeRotation(scene.autoRotation)
        var delta = desired - stored
        delta = ((delta % 360f) + 360f) % 360f
        if (delta > 180f) delta -= 360f
        if (abs(delta) >= 0.5f) {
            scene.rotateAll(delta, outerW, outerH)
            scene.autoRotation = desired
            persistScene()
            Log.i(TAG, "auto rotation desired=$desired delta=$delta")
        } else if (abs(scene.autoRotation - desired) > 0.5f) {
            scene.autoRotation = desired
            persistScene()
        }
        val quarter = normalizeRotation(desired).toInt() % 360
        if (screenQuarterDeg != quarter) screenQuarterDeg = quarter
    }

    /** 手动旋转：只旋转画面内容，摄像头区（外屏物理坐标）不动。 */
    private fun rotateClockwise() {
        if (busy || textEditing || bgEditing) return
        scene.rotateAll(90f, outerW, outerH)
        statusText = "画面已旋转 90°，摄像头区保持不变"
        Log.i(TAG, "manual rotate 90 content only")
    }

    private fun markProjectionActive(active: Boolean) {
        if (active) {
            projectionPrefs.edit().putBoolean(KEY_PROJECTION_ACTIVE, true).apply()
        } else {
            markProjectionInactive()
        }
    }

    private fun markProjectionInactive() {
        projectionPrefs.edit().putBoolean(KEY_PROJECTION_ACTIVE, false).apply()
    }

    /**
     * 应用重新进入时核对实际状态：如果外屏还亮着（例如被重新打开、上次未清理成功），
     * 主动恢复设备状态；清理失败则保留“取消投放”按钮并提示，避免误显示“投放到外屏”。
     */
    private fun reconcileProjectionState() {
        if (presentation?.isShowing == true) {
            projecting = true
            projectionPrefs.edit().putBoolean(KEY_PROJECTION_ACTIVE, true).apply()
            return
        }
        val display = outerDisplay()
        val displayOn = display?.state == Display.STATE_ON
        val markedActive = projectionPrefs.getBoolean(KEY_PROJECTION_ACTIVE, false)
        if (!displayOn && !markedActive && !stateApplied) return
        if (busy) {
            reconcilePending = true
            return
        }
        busy = true
        statusText = "正在检查上一次的外屏投放状态…"
        thread(name = "projection-reconcile") {
            val state = DeviceState.query()
            val stale = displayOn || markedActive || state == "5"
            if (!stale) {
                runOnUiThread {
                    busy = false
                    stateApplied = false
                    markProjectionInactive()
                }
                return@thread
            }
            val r = DeviceState.reset()
            Log.i(TAG, "reconcile reset=$r state=$state displayOn=$displayOn markedActive=$markedActive")
            runOnUiThread {
                busy = false
                if (r.ok) {
                    stateApplied = false
                    markProjectionInactive()
                    statusText = "已关闭上一次未结束的外屏投放，可重新投放"
                } else {
                    stateApplied = true
                    statusText = "外屏可能仍有内容（关闭失败：${r.message.take(100)}），请点“取消投放”重试"
                }
            }
        }
    }

    private fun maybeReconcilePending() {
        if (reconcilePending && !busy) {
            reconcilePending = false
            reconcileProjectionState()
        }
    }

    private fun setContentView() {
        setContent {
            val darkTheme = isSystemInDarkTheme()
            MiuixTheme(colors = if (darkTheme) darkColorScheme() else lightColorScheme()) {
                BackHandler(
                    enabled = textEditing || bgEditing || pendingDeleteProjectId != null ||
                        screen != AppScreen.MAIN
                ) {
                    when {
                        textEditing -> cancelTextEditing()
                        bgEditing -> cancelBackgroundEditing()
                        pendingDeleteProjectId != null -> {
                            pendingDeleteProjectId = null
                            statusText = statusAfterScene()
                        }
                        screen == AppScreen.LICENSE -> screen = AppScreen.ABOUT
                        else -> screen = AppScreen.MAIN
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MiuixTheme.colorScheme.background)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = pendingDeleteProjectId != null && !textEditing && !bgEditing
                        ) {
                            pendingDeleteProjectId = null
                            statusText = statusAfterScene()
                        }
                ) {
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
                            val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                            val previewAspect = if (screenQuarterDeg % 180 == 90) outerH / outerW else outerW / outerH
                            if (isLandscape) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                        .padding(horizontal = 12.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        MainPreviewCard(
                                            modifier = Modifier
                                                .fillMaxHeight()
                                                .aspectRatio(previewAspect, matchHeightConstraintsFirst = true)
                                        )
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .verticalScroll(rememberScrollState())
                                            .padding(end = 2.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        MainControls()
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    MainPreviewCard(modifier = Modifier.weight(1f).fillMaxWidth())
                                    MainControls()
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
                    if (textEditing) {
                        val item = editingText ?: TextItem()
                        TextEditorOverlay(
                            item = item,
                            onUpdate = { updated ->
                                editingText = updated
                                scene.updateText(updated.id) { updated }
                            },
                            onDone = { finishTextEditing() },
                            onCancel = { cancelTextEditing() },
                            onDelete = { deleteEditingText() }
                        )
                    }
                    if (bgEditing) {
                        BackgroundColorOverlay(
                            backgroundColor = scene.backgroundColor,
                            onPick = { scene.updateBackgroundColor(it) },
                            onDone = { finishBackgroundEditing() },
                            onCancel = { cancelBackgroundEditing() }
                        )
                    }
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

    @Composable
    private fun MainPreviewCard(modifier: Modifier = Modifier) {
        Card(
            modifier = modifier,
            cornerRadius = 24.dp,
            insideMargin = DpSize(12.dp, 12.dp),
            color = MiuixTheme.colorScheme.surfaceContainer
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                val hasContent = scene.hasContent
                val quarterTurn = screenQuarterDeg % 180 == 90
                val previewAspect = if (quarterTurn) outerH / outerW else outerW / outerH
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val containerW = maxWidth
                    val containerH = maxHeight
                    val targetW: Dp
                    val targetH: Dp
                    if (containerW / containerH > previewAspect) {
                        targetH = containerH
                        targetW = containerH * previewAspect
                    } else {
                        targetW = containerW
                        targetH = containerW / previewAspect
                    }
                    Box(
                        modifier = Modifier
                            .size(targetW, targetH)
                            .clip(RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                RotatedStageFrame(
                                    context = ctx,
                                    scene = scene,
                                    interactive = true,
                                    showCameraMask = true,
                                    outerWidth = outerW,
                                    outerHeight = outerH,
                                    cameras = cameraCircles,
                                    historyDir = historyDir,
                                    rotationProvider = { screenQuarterDeg.toFloat() },
                                    onEditText = { id -> openTextEditorFor(id) },
                                    onBackgroundTap = {
                                        if (pendingDeleteProjectId != null) {
                                            pendingDeleteProjectId = null
                                            statusText = statusAfterScene()
                                        }
                                    }
                                ).also { frame -> previewStage = frame.stage }
                            },
                            update = { frame ->
                                previewStage = frame.stage
                                frame.refreshRotation()
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                if (!hasContent) {
                    Text(
                        "选择素材或添加文字",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onBackgroundVariant
                    )
                }
            }
        }
    }

    @Composable
    private fun MainControls(modifier: Modifier = Modifier) {
        Column(
            modifier = modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                statusText,
                style = MiuixTheme.textStyles.body2,
                textAlign = TextAlign.Center,
                color = MiuixTheme.colorScheme.onBackgroundVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "外屏 ${outerW.toInt()}×${outerH.toInt()} · 点击素材选择焦点 · 双指缩放/旋转 · 双击文字编辑",
                style = MiuixTheme.textStyles.footnote2,
                textAlign = TextAlign.Center,
                color = MiuixTheme.colorScheme.onBackgroundVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactToolButton(
                    iconRes = R.drawable.ic_tool_media,
                    label = "添加素材",
                    enabled = !busy && !textEditing && !bgEditing,
                    onClick = {
                        imagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    }
                )
                CompactToolButton(
                    iconRes = R.drawable.ic_tool_text,
                    label = "添加文字",
                    enabled = !busy && !textEditing && !bgEditing,
                    onClick = { addText() }
                )
                CompactToolButton(
                    iconRes = R.drawable.ic_tool_rotate,
                    label = "旋转90°",
                    enabled = !busy && !textEditing && !bgEditing && scene.hasContent,
                    onClick = { rotateClockwise() }
                )
                CompactToolButton(
                    iconRes = R.drawable.ic_tool_avoid,
                    label = "避让镜头",
                    enabled = !busy && !textEditing && !bgEditing && scene.hasContent,
                    onClick = { fitToSafeArea() }
                )
                CompactToolButton(
                    iconRes = R.drawable.ic_tool_bgcolor,
                    label = "背景色",
                    enabled = !busy && !textEditing && !bgEditing,
                    onClick = { openBackgroundEditor() }
                )
            }
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = { if (projecting || stateApplied) cancelProjection() else startProjection() },
                enabled = !busy && !textEditing && !bgEditing && scene.hasContent,
                submit = !(projecting || stateApplied),
                modifier = Modifier.fillMaxWidth(),
                text = if (projecting || stateApplied) "取消投放" else "投放到外屏"
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "历史",
                    style = MiuixTheme.textStyles.title4,
                    modifier = Modifier.weight(1f)
                )
                if (projects.isNotEmpty()) {
                    Text(
                    if (pendingDeleteProjectId != null) "取消删除" else "长按删除",
                    style = MiuixTheme.textStyles.footnote2,
                    color = if (pendingDeleteProjectId != null) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onBackgroundVariant
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            enabled = pendingDeleteProjectId != null && !busy
                        ) {
                            pendingDeleteProjectId = null
                            statusText = statusAfterScene()
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    "新建项目",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !busy && !textEditing && !bgEditing) {
                            pendingDeleteProjectId = null
                            newProject()
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            if (projects.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(76.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MiuixTheme.colorScheme.surfaceContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "保存过的项目会显示在这里，长按可删除",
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
                    items(projects, key = { it.id }) { project ->
                        ProjectThumbnail(
                            project = project,
                            selected = project.id == currentProjectId,
                            deleting = pendingDeleteProjectId == project.id,
                            onClick = {
                                pendingDeleteProjectId = null
                                selectProject(project)
                            },
                            onLongClick = {
                                pendingDeleteProjectId = project.id
                                statusText = "再次点击垃圾桶图标确认删除项目"
                            },
                            onConfirmDelete = {
                                pendingDeleteProjectId = null
                                deleteProject(project)
                            }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun CompactToolButton(
        iconRes: Int,
        label: String,
        enabled: Boolean,
        onClick: () -> Unit
    ) {
        val color = MiuixTheme.colorScheme.onBackgroundVariant.copy(alpha = if (enabled) 1f else 0.35f)
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = color,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                label,
                style = MiuixTheme.textStyles.footnote2,
                color = color,
                maxLines = 1
            )
        }
    }

    private fun currentVersionName(): String =
        runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "0"

    private fun addText() {
        if (busy || textEditing) return
        val item = TextItem(
            text = "",
            x = outerW / 2f,
            y = outerH / 2f,
            fontSize = 96f,
            color = android.graphics.Color.WHITE,
            bold = true,
            shadow = true
        )
        scene.addText(item)
        val saved = scene.findText(item.id) ?: item
        textEditIsNew = true
        editingText = saved
        textEditSnapshot = saved
        textEditing = true
    }

    private fun openTextEditorFor(id: String) {
        if (busy) return
        val current = scene.findText(id) ?: return
        textEditIsNew = false
        editingText = current
        textEditSnapshot = current
        textEditing = true
    }

    private fun cancelTextEditing() {
        val item = editingText
        if (item != null) {
            if (textEditIsNew) {
                scene.removeComponent(Selection(true, item.id))
            } else {
                val snapshot = textEditSnapshot
                if (snapshot != null) scene.updateText(item.id) { snapshot }
            }
        }
        editingText = null
        textEditSnapshot = null
        textEditIsNew = false
        textEditing = false
        flushSceneSave()
        statusText = statusAfterScene()
    }

    private fun finishTextEditing() {
        val item = editingText
        if (item != null) {
            if (item.text.isBlank()) {
                scene.removeComponent(Selection(true, item.id))
            } else {
                scene.updateText(item.id) { it.copy(text = it.text.trim()) }
            }
        }
        editingText = null
        textEditSnapshot = null
        textEditIsNew = false
        textEditing = false
        flushSceneSave()
        statusText = statusAfterScene()
    }

    private fun deleteEditingText() {
        val item = editingText
        if (item != null) {
            scene.removeComponent(Selection(true, item.id))
        }
        editingText = null
        textEditSnapshot = null
        textEditIsNew = false
        textEditing = false
        flushSceneSave()
        statusText = statusAfterScene()
        Toast.makeText(this, "文字已删除", Toast.LENGTH_SHORT).show()
    }

    private fun openBackgroundEditor() {
        if (busy || bgEditing) return
        bgEditSnapshot = scene.backgroundColor
        bgEditing = true
    }

    private fun finishBackgroundEditing() {
        bgEditing = false
        flushSceneSave()
        statusText = if (scene.hasContent) "背景颜色已更新" else statusAfterScene()
    }

    private fun cancelBackgroundEditing() {
        scene.updateBackgroundColor(bgEditSnapshot)
        bgEditing = false
        flushSceneSave()
        statusText = statusAfterScene()
    }

    private fun statusAfterScene(): String =
        if (scene.hasContent) PREVIEW_HINT else "选择素材或添加文字开始预览"

    private fun scheduleSceneSave() {
        sceneSaveHandler.removeCallbacks(sceneSaveRunnable)
        sceneSaveHandler.postDelayed(sceneSaveRunnable, 350L)
    }

    private fun flushSceneSave() {
        sceneSaveHandler.removeCallbacks(sceneSaveRunnable)
        persistScene()
    }

    private fun persistScene() {
        val json = scene.toStorageJson()
        scenePrefs.edit().putString(KEY_SCENE, json).apply()
        if (scene.hasContent) {
            var id = currentProjectId
            if (id == null) {
                id = projectStore.newId()
                currentProjectId = id
                scenePrefs.edit().putString(KEY_CURRENT_PROJECT, id).apply()
            }
            projectStore.saveProject(id, json, System.currentTimeMillis())
            scheduleThumbnail(id, json)
            projects = projectStore.listProjects()
        } else if (currentProjectId != null) {
            val id = currentProjectId!!
            currentProjectId = null
            scenePrefs.edit().remove(KEY_CURRENT_PROJECT).apply()
            projectStore.deleteProject(id)
            projects = projectStore.listProjects()
            cleanupUnreferencedAssets()
        }
    }

    private fun scheduleThumbnail(projectId: String, sceneJson: String) {
        val gen = ++thumbGeneration
        thread(name = "project-thumb-$gen") {
            val bitmap = renderSceneThumbnail(sceneJson, historyDir)
            if (gen != thumbGeneration) return@thread
            if (bitmap != null && projectStore.exists(projectId)) {
                projectStore.saveThumbnail(projectId, bitmap)
            }
            runOnUiThread { projects = projectStore.listProjects() }
        }
    }

    private fun cleanupUnreferencedAssets() {
        val sceneNames = scene.medias.map { it.fileName }.toSet()
        thread(name = "cleanup-assets") {
            val keep = projectStore.allReferencedMediaNames() + sceneNames
            historyDir.listFiles()?.forEach { f ->
                if (f.isFile && !f.name.endsWith(".part") &&
                    !f.name.startsWith("tmp_") && f.name !in keep
                ) {
                    f.delete()
                }
            }
        }
    }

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
        projects = projectStore.listProjects()
        historyDir.listFiles()?.forEach { f ->
            if (f.isFile && (f.name.endsWith(".part") || f.name.startsWith("tmp_"))) f.delete()
        }
        scene.clear()
        val savedId = scenePrefs.getString(KEY_CURRENT_PROJECT, null)
        if (savedId != null && projectStore.exists(savedId)) {
            val json = projectStore.loadSceneJson(savedId)
            val restored = !json.isNullOrBlank() &&
                scene.loadFromStorageJson(json) { name -> File(historyDir, name).isFile }
            if (restored) {
                currentProjectId = savedId
                scene.setSelected(null)
                projects = projectStore.listProjects()
                statusText = statusAfterScene()
                busy = false
                Log.i(TAG, "restored project $savedId medias=${scene.medias.size} texts=${scene.texts.size}")
                cleanupUnreferencedAssets()
                maybeReconcilePending()
                return
            }
        }
        val savedScene = scenePrefs.getString(KEY_SCENE, null)
        if (!savedScene.isNullOrBlank() &&
            scene.loadFromStorageJson(savedScene) { name -> File(historyDir, name).isFile } &&
            scene.hasContent
        ) {
            scene.setSelected(null)
            currentProjectId = null
            persistScene()
            statusText = "已恢复上一次的项目"
            Log.i(TAG, "migrated scene to project medias=${scene.medias.size} texts=${scene.texts.size}")
            cleanupUnreferencedAssets()
            maybeReconcilePending()
            return
        }
        // 从 v1.2 的单素材 + 单文字存档迁移为一个项目。
        val files = readHistoryFiles()
        val target = files.firstOrNull { it.name == historyPrefs.getString(KEY_LAST, null) }
            ?: files.firstOrNull()
        if (target == null) {
            val oldText = textItemFromStorage(textPrefs.getString(KEY_TEXT_ONLY, null))
            if (oldText != null && oldText.text.isNotEmpty()) scene.addText(oldText)
            scene.setSelected(null)
            scenePrefs.edit().remove(KEY_CURRENT_PROJECT).apply()
            currentProjectId = null
            persistScene()
            statusText = if (scene.hasContent) "已恢复项目" else "选择素材或添加文字开始预览"
            cleanupUnreferencedAssets()
            maybeReconcilePending()
            return
        }
        busy = true
        statusText = "正在恢复上一次设置的素材…"
        thread {
            val dims = readMediaSize(target)
            val oldText = textItemFromStorage(textPrefs.getString("media:${target.name}", null))
                ?: textItemFromStorage(textPrefs.getString(KEY_TEXT_ONLY, null))
            runOnUiThread {
                busy = false
                if (dims.first <= 0 || dims.second <= 0) {
                    statusText = "上一次的素材无法读取，请重新选择"
                    maybeReconcilePending()
                    return@runOnUiThread
                }
                val (bw, bh) = fitBaseSize(dims.first, dims.second)
                scene.addMedia(
                    MediaItem(
                        fileName = target.name,
                        isVideo = isVideoFile(target),
                        baseWidth = bw,
                        baseHeight = bh,
                        x = outerW / 2f,
                        y = outerH / 2f
                    )
                )
                if (oldText != null && oldText.text.isNotEmpty()) scene.addText(oldText)
                scene.setSelected(null)
                currentProjectId = null
                scenePrefs.edit().remove(KEY_CURRENT_PROJECT).apply()
                persistScene()
                cleanupUnreferencedAssets()
                statusText = PREVIEW_HINT
                Log.i(TAG, "migrated v1.2 media ${target.name}")
                maybeReconcilePending()
            }
        }
    }

    private fun fitBaseSize(width: Int, height: Int): Pair<Float, Float> {
        val scale = min(outerW / width.coerceAtLeast(1), outerH / height.coerceAtLeast(1))
        return (width * scale).coerceAtLeast(1f) to (height * scale).coerceAtLeast(1f)
    }

    private fun readMediaSize(file: File): Pair<Int, Int> {
        if (isVideoFile(file)) return readVideoSize(file)
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else 0 to 0
        } catch (t: Throwable) {
            Log.e(TAG, "readMediaSize failed file=${file.name}", t)
            0 to 0
        }
    }

    private fun importMedia(uri: Uri) {
        if (busy) return
        flushSceneSave()
        busy = true
        statusText = "正在读取素材…"
        thread {
            val file = saveMediaToHistory(uri)
            val dims = file?.let { readMediaSize(it) } ?: (0 to 0)
            runOnUiThread {
                busy = false
                maybeReconcilePending()
                if (file == null || dims.first <= 0 || dims.second <= 0) {
                    statusText = "素材读取失败"
                    return@runOnUiThread
                }
                val (bw, bh) = fitBaseSize(dims.first, dims.second)
                scene.addMedia(
                    MediaItem(
                        fileName = file.name,
                        isVideo = isVideoFile(file),
                        baseWidth = bw,
                        baseHeight = bh,
                        x = outerW / 2f,
                        y = outerH / 2f
                    )
                )
                persistScene()
                statusText = "已添加素材，可拖动/双指缩放旋转"
                Log.i(TAG, "imported media ${file.name} size=${dims.first}x${dims.second}")
            }
        }
    }

    private fun handleShareIntent(intent: Intent?) {
        val shareIntent = intent ?: return
        val action = shareIntent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return
        val payload = extractSharedPayload(shareIntent)
        if (payload == null) {
            Toast.makeText(this, "没有可接收的分享内容", Toast.LENGTH_SHORT).show()
            return
        }
        Log.i(TAG, "share received action=$action text=${payload.text?.length ?: 0} uris=${payload.uris.size}")
        // Consume the share extras so activity recreation does not import the same share twice.
        runCatching {
            shareIntent.action = Intent.ACTION_MAIN
            shareIntent.removeExtra(Intent.EXTRA_TEXT)
            shareIntent.removeExtra(Intent.EXTRA_SUBJECT)
            shareIntent.removeExtra(Intent.EXTRA_STREAM)
            shareIntent.clipData = null
        }
        pendingShare = payload
        screen = AppScreen.MAIN
        maybeProcessPendingShare()
    }

    private fun extractSharedPayload(intent: Intent?): SharedPayload? {
        if (intent == null) return null
        val action = intent.action
        val rawUris = LinkedHashSet<Uri>()
        if (action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { rawUris.add(it) }
        } else if (action == Intent.ACTION_SEND_MULTIPLE) {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.forEach { rawUris.add(it) }
        } else {
            return null
        }
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { rawUris.add(it) }
            }
        }
        val type = intent.type.orEmpty().lowercase()
        val uris = rawUris.filter { uri ->
            val mime = runCatching { contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
            val effective = mime.ifEmpty { type }
            effective.startsWith("image/") || effective.startsWith("video/")
        }
        val extraText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val fallbackSubject = if (action == Intent.ACTION_SEND && type.startsWith("text/")) {
            intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
        } else {
            ""
        }
        val text = extraText.ifEmpty { fallbackSubject }.takeIf { it.isNotEmpty() }
        if (uris.isEmpty() && text == null) return null
        return SharedPayload(uris, text)
    }

    private fun maybeProcessPendingShare() {
        val payload = pendingShare ?: return
        sceneSaveHandler.removeCallbacks(shareRetryRunnable)
        if (busy) {
            sceneSaveHandler.postDelayed(shareRetryRunnable, 120L)
            return
        }
        if (textEditing) cancelTextEditing()
        if (bgEditing) cancelBackgroundEditing()
        if (busy || pendingShare == null) {
            if (pendingShare != null) sceneSaveHandler.postDelayed(shareRetryRunnable, 120L)
            return
        }
        pendingShare = null
        startSharedProject(payload)
    }

    private fun startSharedProject(payload: SharedPayload) {
        screen = AppScreen.MAIN
        pendingDeleteProjectId = null
        flushSceneSave()
        currentProjectId = null
        scenePrefs.edit().remove(KEY_CURRENT_PROJECT).apply()
        scene.clear()
        scenePrefs.edit().putString(KEY_SCENE, scene.toStorageJson()).apply()
        projects = projectStore.listProjects()

        val sharedText = payload.text
        if (payload.uris.isEmpty()) {
            if (sharedText != null) scene.addText(sharedTextItem(sharedText))
            scene.setSelected(null)
            persistScene()
            if (!scene.hasContent) {
                statusText = "分享内容为空"
                return
            }
            statusText = "已接收分享内容，正在投放到外屏…"
            autoStartProjectionAfterShare()
            return
        }

        busy = true
        statusText = "正在读取分享内容…"
        val uris = payload.uris
        thread(name = "shared-import") {
            val items = mutableListOf<MediaItem>()
            for (uri in uris) {
                val file = saveMediaToHistory(uri) ?: continue
                val dims = readMediaSize(file)
                if (dims.first <= 0 || dims.second <= 0) continue
                val (bw, bh) = fitBaseSize(dims.first, dims.second)
                items.add(
                    MediaItem(
                        fileName = file.name,
                        isVideo = isVideoFile(file),
                        baseWidth = bw,
                        baseHeight = bh,
                        x = outerW / 2f,
                        y = outerH / 2f
                    )
                )
                Log.i(TAG, "shared media ${file.name} ${dims.first}x${dims.second}")
            }
            runOnUiThread {
                busy = false
                items.forEach { scene.addMedia(it) }
                if (sharedText != null) scene.addText(sharedTextItem(sharedText))
                scene.setSelected(null)
                if (!scene.hasContent) {
                    statusText = "分享内容无法读取"
                    maybeProcessPendingShare()
                    return@runOnUiThread
                }
                persistScene()
                statusText = "已接收分享内容，正在投放到外屏…"
                if (pendingShare != null) {
                    maybeProcessPendingShare()
                } else {
                    autoStartProjectionAfterShare()
                }
            }
        }
    }

    private fun sharedTextItem(text: String): TextItem {
        val fontSize = when {
            text.length > 180 -> 42f
            text.length > 120 -> 52f
            text.length > 60 -> 68f
            text.length > 24 -> 84f
            else -> 96f
        }
        return TextItem(
            text = text,
            x = outerW / 2f,
            y = outerH / 2f,
            fontSize = fontSize,
            color = android.graphics.Color.WHITE,
            bold = true,
            shadow = true
        )
    }

    private fun autoStartProjectionAfterShare() {
        if (!scene.hasContent) return
        refreshAutoRotation()
        val display = outerDisplay()
        val outerReady = DeviceState.query() == "5" &&
            display != null && display.state == Display.STATE_ON
        if (outerReady) {
            if (presentation?.isShowing != true && display != null) {
                showPresentation(display)
            }
            stateApplied = true
            markProjectionActive(true)
            statusText = "已投放到外屏（${outerW.toInt()}×${outerH.toInt()}）· 分享内容已显示"
            return
        }
        dismissPresentation()
        stateApplied = false
        startProjection()
    }

    private fun newProject() {
        if (busy || textEditing || bgEditing) return
        pendingDeleteProjectId = null
        flushSceneSave()
        currentProjectId = null
        scenePrefs.edit().remove(KEY_CURRENT_PROJECT).apply()
        scene.clear()
        scenePrefs.edit().putString(KEY_SCENE, scene.toStorageJson()).apply()
        projects = projectStore.listProjects()
        statusText = "新项目：请添加素材或文字"
    }

    private fun selectProject(project: ProjectInfo) {
        if (busy || textEditing || bgEditing) return
        pendingDeleteProjectId = null
        flushSceneSave()
        val json = projectStore.loadSceneJson(project.id) ?: return
        val ok = scene.loadFromStorageJson(json) { name -> File(historyDir, name).isFile }
        if (!ok) {
            statusText = "项目读取失败"
            return
        }
        currentProjectId = project.id
        scene.setSelected(null)
        scenePrefs.edit()
            .putString(KEY_CURRENT_PROJECT, project.id)
            .putString(KEY_SCENE, json)
            .apply()
        projectStore.saveProject(project.id, json, System.currentTimeMillis())
        projects = projectStore.listProjects()
        scheduleThumbnail(project.id, json)
        statusText = "已打开项目"
        Log.i(TAG, "loaded project ${project.id} medias=${scene.medias.size} texts=${scene.texts.size}")
    }

    private fun deleteProject(project: ProjectInfo) {
        if (busy) return
        pendingDeleteProjectId = null
        if (project.id == currentProjectId) {
            currentProjectId = null
            scenePrefs.edit().remove(KEY_CURRENT_PROJECT).apply()
            scene.clear()
            scenePrefs.edit().putString(KEY_SCENE, scene.toStorageJson()).apply()
        }
        projectStore.deleteProject(project.id)
        projects = projectStore.listProjects()
        cleanupUnreferencedAssets()
        statusText = if (scene.hasContent) "已删除项目" else "已删除项目，可重新开始"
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

    /** 在摄像头右侧条带与下方条带中选能放得更大的一块，把整个组合完整放进其中。 */
    private fun fitToSafeArea() {
        if (busy || !scene.hasContent) return
        val bounds = scene.sceneBounds(outerW) ?: return
        if (bounds.width() <= 1f || bounds.height() <= 1f) return
        val candidates = listOf(
            RectF(cameraAvoidRect.right + 12f, 12f, outerW - 12f, outerH - 12f),
            RectF(12f, cameraAvoidRect.bottom + 12f, outerW - 12f, outerH - 12f)
        )
        var best: RectF? = null
        var bestFactor = 0f
        for (rect in candidates) {
            if (rect.width() <= 0f || rect.height() <= 0f) continue
            val factor = min(rect.width() / bounds.width(), rect.height() / bounds.height())
            if (factor > bestFactor) {
                bestFactor = factor
                best = rect
            }
        }
        if (best == null) return
        scene.fitAllToRect(best, outerW)
        persistScene()
        statusText = "已整体避让摄像头区，可继续调整"
    }

    private fun startProjection() {
        if (!scene.hasContent || busy || textEditing || bgEditing) return
        busy = true
        statusText = "正在开启外屏…如弹出 Root 授权请允许"
        thread {
            val res = if (stateApplied && DeviceState.query() == "5") {
                DeviceState.Result(true, "kept", "")
            } else {
                DeviceState.setConcurrent()
            }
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
                if (projecting) markProjectionActive(true)
                statusText = "已投放到外屏（${display.width}×${display.height}）· 可继续拖动预览实时调整"
            }
        }
    }

    private fun cancelProjection() {
        dismissPresentation()
        if (!stateApplied) {
            markProjectionInactive()
            statusText = "已取消投放，可继续调整后重新投放"
            return
        }
        busy = true
        statusText = "正在关闭外屏…"
        thread {
            val r = DeviceState.reset()
            Log.i(TAG, "reset state=$r")
            runOnUiThread {
                if (r.ok) {
                    stateApplied = false
                    markProjectionInactive()
                }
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
        outerStage = null
    }

    private fun showPresentation(display: Display) {
        if (!scene.hasContent) return
        try {
            presentation?.dismiss()
            releaseOuterMedia()
            val p = Presentation(this, display, android.R.style.Theme_DeviceDefault_NoActionBar)
            val stage = OuterStageView(
                context = this,
                scene = scene,
                interactive = false,
                showCameraMask = false,
                outerWidth = outerW,
                outerHeight = outerH,
                cameras = cameraCircles,
                historyDir = historyDir
            )
            outerStage = stage
            p.setContentView(
                stage,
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
        flushSceneSave()
        sceneSaveHandler.removeCallbacks(shareRetryRunnable)
        thumbGeneration++
        scene.removeListener(sceneSaveListener)
        projecting = false
        presentation?.dismiss()
        presentation = null
        releaseOuterMedia()
        previewStage = null
        if (stateApplied && !isChangingConfigurations) {
            stateApplied = false
            val r = DeviceState.reset()
            Log.i(TAG, "onDestroy reset state=$r")
        }
        if (!isChangingConfigurations) markProjectionInactive()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "OuterTest"
        private const val OUTER_DISPLAY_ID = 1
        private const val PROJECTION_PREFS = "projection"
        private const val KEY_PROJECTION_ACTIVE = "active"
        private const val KEY_HISTORY = "history"
        private const val KEY_LAST = "last"
        private const val KEY_TEXT_ONLY = "text_only"
        private const val KEY_SCENE = "scene"
        private const val KEY_CURRENT_PROJECT = "current_project"
        private const val MAX_HISTORY = 30
        private const val PREVIEW_HINT = "点击素材选择焦点 · 双指缩放/旋转 · 双击文字编辑 · 右上角 × 删除"
    }
}

private data class SharedPayload(val uris: List<Uri>, val text: String?)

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
private fun ProjectThumbnail(
    project: ProjectInfo,
    selected: Boolean,
    deleting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    var thumb by remember(project.thumbnailFile.absolutePath, project.thumbnailStamp) {
        mutableStateOf<ImageBitmap?>(null)
    }
    LaunchedEffect(project.thumbnailFile.absolutePath, project.thumbnailStamp) {
        thumb = withContext(Dispatchers.IO) {
            decodeThumbnail(project.thumbnailFile)?.asImageBitmap()
        }
    }
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .size(width = 78.dp, height = 90.dp)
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
                contentDescription = "项目",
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
        if (deleting) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(onClick = onConfirmDelete),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        painter = painterResource(R.drawable.ic_tool_delete),
                        contentDescription = "删除项目",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "删除",
                        style = MiuixTheme.textStyles.footnote2,
                        color = Color.White
                    )
                }
            }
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
                "为 Xiaomi MIX Flip 2 打造的外屏图片、视频与文字投放工具",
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

private val TEXT_COLORS = listOf(
    android.graphics.Color.WHITE,
    android.graphics.Color.BLACK,
    0xFF9E9E9E.toInt(),
    0xFFE53935.toInt(),
    0xFFFB8C00.toInt(),
    0xFFFFD600.toInt(),
    0xFF43A047.toInt(),
    0xFF00ACC1.toInt(),
    0xFF1E88E5.toInt(),
    0xFF8E24AA.toInt(),
    0xFFD81B60.toInt()
)

private val BACKGROUND_COLORS = listOf(
    0xFF000000.toInt(),
    0xFFFFFFFF.toInt(),
    0xFF102040.toInt(),
    0xFF4A148C.toInt(),
    0xFF1B5E20.toInt(),
    0xFFB71C1C.toInt(),
    0xFFE53935.toInt(),
    0xFFFB8C00.toInt(),
    0xFFFFD600.toInt(),
    0xFF43A047.toInt(),
    0xFF00ACC1.toInt(),
    0xFF1E88E5.toInt(),
    0xFF8E24AA.toInt(),
    0xFFD81B60.toInt()
)

@Composable
private fun TextEditorOverlay(
    item: TextItem,
    onUpdate: (TextItem) -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    var showPicker by remember { mutableStateOf(false) }
    var pickerStartColor by remember { mutableStateOf(item.color) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .imePadding()
            .clickable(onClick = onDone)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .clickable(onClick = {})
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "编辑文字",
                        style = MiuixTheme.textStyles.title4,
                        modifier = Modifier.weight(1f)
                    )
                    TextAction("取消", onCancel)
                    Spacer(Modifier.width(8.dp))
                    TextAction("完成", onDone, color = MiuixTheme.colorScheme.primary)
                }
                Text(
                    "内容实时显示在预览中；在预览里双指缩放/旋转文字；右上角 × 可删除",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onBackgroundVariant
                )
                Spacer(Modifier.height(10.dp))
                BasicTextField(
                    value = item.text,
                    onValueChange = { onUpdate(item.copy(text = it)) },
                    textStyle = TextStyle(
                        color = MiuixTheme.colorScheme.onSurfaceContainer,
                        fontSize = 16.sp
                    ),
                    cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MiuixTheme.colorScheme.background)
                        .padding(12.dp),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth()) {
                            if (item.text.isEmpty()) {
                                Text(
                                    "输入文字…",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onBackgroundVariant
                                )
                            }
                            inner()
                        }
                    }
                )
                Spacer(Modifier.height(10.dp))
                EditorOptionRow("字体") {
                    TextFont.entries.forEach { font ->
                        EditorChip(font.label, item.font == font) {
                            onUpdate(item.copy(font = font))
                        }
                    }
                }
                EditorOptionRow("样式") {
                    EditorChip("粗体", item.bold) { onUpdate(item.copy(bold = !item.bold)) }
                    EditorChip("斜体", item.italic) { onUpdate(item.copy(italic = !item.italic)) }
                    EditorChip("阴影", item.shadow) { onUpdate(item.copy(shadow = !item.shadow)) }
                    EditorChip("描边", item.outline) { onUpdate(item.copy(outline = !item.outline)) }
                    EditorChip("底色", item.background) { onUpdate(item.copy(background = !item.background)) }
                }
                EditorOptionRow("颜色") {
                    CustomColorSwatch(
                        selected = item.color !in TEXT_COLORS,
                        onClick = {
                            pickerStartColor = item.color
                            showPicker = true
                        }
                    )
                    TEXT_COLORS.forEach { color ->
                        val selected = item.color == color
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(color))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MiuixTheme.colorScheme.primary
                                    else Color.White.copy(alpha = 0.35f),
                                    shape = CircleShape
                                )
                                .clickable { onUpdate(item.copy(color = color)) }
                        )
                    }
                }
                if (item.text.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x33E53935))
                            .clickable(onClick = onDelete)
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(
                            "删除文字",
                            style = MiuixTheme.textStyles.footnote1,
                            color = Color(0xFFFF6B6B)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        if (showPicker) {
            ColorPickerOverlay(
                initialColor = item.color,
                onPick = { onUpdate(item.copy(color = it)) },
                onDone = { showPicker = false },
                onCancel = {
                    onUpdate(item.copy(color = pickerStartColor))
                    showPicker = false
                }
            )
        }
    }
}

@Composable
private fun BackgroundColorOverlay(
    backgroundColor: Int,
    onPick: (Int) -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit
) {
    var showPicker by remember { mutableStateOf(false) }
    var pickerStartColor by remember { mutableStateOf(backgroundColor) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .imePadding()
            .clickable(onClick = onDone)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = 440.dp)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .clickable(onClick = {})
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "背景颜色",
                        style = MiuixTheme.textStyles.title4,
                        modifier = Modifier.weight(1f)
                    )
                    TextAction("取消", onCancel)
                    Spacer(Modifier.width(8.dp))
                    TextAction("完成", onDone, color = MiuixTheme.colorScheme.primary)
                }
                Text(
                    "背景颜色实时显示在预览和外屏中",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onBackgroundVariant
                )
                EditorOptionRow("底色") {
                    CustomColorSwatch(
                        selected = backgroundColor !in BACKGROUND_COLORS,
                        onClick = {
                            pickerStartColor = backgroundColor
                            showPicker = true
                        }
                    )
                    BACKGROUND_COLORS.forEach { color ->
                        val selected = backgroundColor == color
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(color))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MiuixTheme.colorScheme.primary
                                    else Color.White.copy(alpha = 0.35f),
                                    shape = CircleShape
                                )
                                .clickable { onPick(color) }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        if (showPicker) {
            ColorPickerOverlay(
                initialColor = backgroundColor,
                onPick = onPick,
                onDone = { showPicker = false },
                onCancel = {
                    onPick(pickerStartColor)
                    showPicker = false
                }
            )
        }
    }
}

@Composable
private fun CustomColorSwatch(
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(2.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(0xFFFF5252),
                        Color(0xFFFFD740),
                        Color(0xFF69F0AE),
                        Color(0xFF40C4FF),
                        Color(0xFF7C4DFF),
                        Color(0xFFFF4081)
                    )
                )
            )
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MiuixTheme.colorScheme.primary
                else Color.White.copy(alpha = 0.35f),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.42f))
        )
        Icon(
            painter = painterResource(R.drawable.ic_tool_brush),
            contentDescription = "自定义颜色",
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun ColorPickerOverlay(
    initialColor: Int,
    onPick: (Int) -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit
) {
    val initialHsv = remember {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initialColor, it) }
    }
    var hue by remember { mutableStateOf(initialHsv[0]) }
    var saturation by remember { mutableStateOf(initialHsv[1]) }
    var value by remember { mutableStateOf(initialHsv[2]) }
    var currentColor by remember { mutableStateOf(initialColor) }
    var hexText by remember { mutableStateOf(colorToHex(initialColor)) }
    var hexError by remember { mutableStateOf(false) }

    fun applyHsv(h: Float = hue, s: Float = saturation, v: Float = value) {
        hue = h
        saturation = s
        value = v
        currentColor = android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))
        hexText = colorToHex(currentColor)
        hexError = false
        onPick(currentColor)
    }

    val hueGradient = listOf(
        Color(0xFFFF0000),
        Color(0xFFFFFF00),
        Color(0xFF00FF00),
        Color(0xFF00FFFF),
        Color(0xFF0000FF),
        Color(0xFFFF00FF),
        Color(0xFFFF0000)
    )
    val satGradient = listOf(
        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0f, value))),
        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, value)))
    )
    val valGradient = listOf(
        Color.Black,
        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, 1f)))
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(onClick = onDone)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .clickable(onClick = {})
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "自定义颜色",
                        style = MiuixTheme.textStyles.title4,
                        modifier = Modifier.weight(1f)
                    )
                    TextAction("取消", onCancel)
                    Spacer(Modifier.width(8.dp))
                    TextAction("完成", onDone, color = MiuixTheme.colorScheme.primary)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(currentColor))
                            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "当前颜色 ${colorToHex(currentColor)}",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceContainer
                    )
                }
                Text(
                    "色相",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                )
                ColorGradientSlider(
                    value = hue / 360f,
                    gradient = hueGradient,
                    onValueChange = { applyHsv(h = (it * 360f).coerceIn(0f, 359.9f)) }
                )
                Text(
                    "饱和度",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                )
                ColorGradientSlider(
                    value = saturation,
                    gradient = satGradient,
                    onValueChange = { applyHsv(s = it) }
                )
                Text(
                    "明度",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                )
                ColorGradientSlider(
                    value = value,
                    gradient = valGradient,
                    onValueChange = { applyHsv(v = it) }
                )
                Text(
                    "颜色值（#RRGGBB）",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onBackgroundVariant,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    BasicTextField(
                        value = hexText,
                        onValueChange = { input ->
                            hexText = input.take(7)
                            val parsed = parseHexColor(hexText)
                            if (parsed != null) {
                                currentColor = parsed
                                val hsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(parsed, hsv)
                                hue = hsv[0]
                                saturation = hsv[1]
                                value = hsv[2]
                                hexError = false
                                onPick(parsed)
                            } else {
                                hexError = true
                            }
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = MiuixTheme.colorScheme.onSurfaceContainer,
                            fontSize = 16.sp
                        ),
                        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                        modifier = Modifier
                            .width(160.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MiuixTheme.colorScheme.background)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        decorationBox = { inner ->
                            Box {
                                if (hexText.isEmpty()) {
                                    Text(
                                        "#RRGGBB",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onBackgroundVariant
                                    )
                                }
                                inner()
                            }
                        }
                    )
                    if (hexError) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "格式无效",
                            style = MiuixTheme.textStyles.footnote2,
                            color = Color(0xFFFF6B6B)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun ColorGradientSlider(
    value: Float,
    gradient: List<Color>,
    onValueChange: (Float) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Brush.horizontalGradient(gradient))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun update(x: Float) {
                        onValueChange((x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                    update(down.position.x)
                    down.consume()
                    drag(down.id) { change ->
                        update(change.position.x)
                        change.consume()
                    }
                }
            }
    )
}

private fun colorToHex(color: Int): String =
    String.format("#%06X", 0xFFFFFF and color)

private fun parseHexColor(text: String): Int? {
    val raw = text.trim().removePrefix("#")
    if (raw.length != 6) return null
    if (raw.any { it.digitToIntOrNull(16) == null }) return null
    return (0xFF000000L or raw.toLong(16)).toInt()
}

@Composable
private fun TextAction(label: String, onClick: () -> Unit, color: Color = Color.Unspecified) {
    val resolved = if (color == Color.Unspecified) MiuixTheme.colorScheme.onSurfaceContainer else color
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, style = MiuixTheme.textStyles.body2, color = resolved)
    }
}

@Composable
private fun EditorOptionRow(label: String, content: @Composable () -> Unit) {
    Spacer(Modifier.height(8.dp))
    Text(
        label,
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onBackgroundVariant
    )
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        content()
    }
}

@Composable
private fun EditorChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.background
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            label,
            style = MiuixTheme.textStyles.footnote1,
            color = if (selected) MiuixTheme.colorScheme.onPrimary
            else MiuixTheme.colorScheme.onSurfaceContainer
        )
    }
}
