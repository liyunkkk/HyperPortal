package com.github.leaf.hyperportal.bigbang

import com.github.leaf.hyperportal.R

import android.util.Log

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat

/**
 * DragShare's text-only BigBang surface. The selectable word-chip implementation is retained
 * from the reference project; Compose only supplies its floating overlay shell.
 */
class TextSegmentationActivity : ComponentActivity() {
    private var boomChipPage: BoomChipPage? = null
    private lateinit var legacyContentView: View
    private var launchTouchX by mutableIntStateOf(-1)
    private var launchTouchY by mutableIntStateOf(-1)
    private var currentText = ""
    private var currentSegment: IntArray? = null
    private var animatedDismissRequester: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = AndroidColor.TRANSPARENT
        window.navigationBarColor = AndroidColor.TRANSPARENT
        updateLaunchPosition()

        val lightConfiguration = Configuration(resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                Configuration.UI_MODE_NIGHT_NO
        }
        val lightUiContext = createConfigurationContext(lightConfiguration)
        legacyContentView = layoutInflater.cloneInContext(lightUiContext)
            .inflate(R.layout.boom_activity_layout, null, false)
        legacyContentView.findViewById<View>(R.id.boom_page).apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            BoomAnimator.makeFadeIn(this, BoomAnimator.BOOM_DURATION)
        }
        boomChipPage = BoomChipPage(this, legacyContentView, false).also { page ->
            page.restoreSelectedState(savedInstanceState?.getSerializable(SELECTED_STATE))
        }

        setContent {
            BigBangOverlayContent(
                contentView = legacyContentView,
                touchX = launchTouchX,
                touchY = launchTouchY,
                onDismissRequesterChanged = { animatedDismissRequester = it },
                onDismissRequest = { shouldDismissPage() },
                onDismissFinished = { finish() },
                onEditMode = { showUnsupportedAction() },
                onSelectAll = { selectAll() },
                onShareAll = { shareAll() },
                onMore = { showUnsupportedAction() },
            )
        }

        val savedText = savedInstanceState?.getString(SAVED_TEXT)
        val savedSegment = savedInstanceState?.getIntArray(SAVED_SEGMENT)
        if (savedText != null && savedSegment != null) {
            handleSegmentResult(savedText, savedSegment, fromSavedState = true)
        } else {
            reinitializeFromIntent()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        reinitializeFromIntent()
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    fun requestAnimatedDismissFromLegacy() {
        animatedDismissRequester?.invoke() ?: finish()
    }

    /** Called by the imported selection toolbar. */
    fun openSearch(text: String, type: Int) {
        if (text.isBlank()) {
            return
        }
        if (type == BoomActionHandler.SEARCH_DICTIONARY &&
            com.github.leaf.hyperportal.ai.AiRoleSettings.read(this).isConfigured()
        ) {
            com.github.leaf.hyperportal.ai.AiTranslateDialog.show(this, text)
            return
        }
        val query = if (type == BoomActionHandler.SEARCH_DICTIONARY) "$text 词典" else text
        try {
            startActivity(
                Intent(Intent.ACTION_WEB_SEARCH)
                    .putExtra(SearchManager.QUERY, query),
            )
        } catch (_: Throwable) {
            try {
                val uri = Uri.Builder()
                    .scheme("https")
                    .authority("www.google.com")
                    .appendPath("search")
                    .appendQueryParameter("q", query)
                    .build()
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: Throwable) {
                Toast.makeText(this, "无法打开搜索", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun updateLaunchPosition() {
        launchTouchX = intent.getIntExtra(BigBangContract.EXTRA_TOUCH_X, -1)
        launchTouchY = intent.getIntExtra(BigBangContract.EXTRA_TOUCH_Y, -1)
    }

    private fun reinitializeFromIntent() {
        val inputText = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (inputText.isNullOrBlank()) {
            finish()
            return
        }
        updateLaunchPosition()
        currentText = ""
        currentSegment = null
        boomChipPage?.prepareForReinit()
        segmentLocally(inputText)
    }

    private fun segmentLocally(text: String) {
        Thread({
            try {
                val result = TextSegmenter.get(this).segment(text)
                runOnUiThread {
                    if (!isFinishing) {
                        handleSegmentResult(text, result)
                    }
                }
            } catch (error: Throwable) {
                Log.w(TAG, "local text segmentation failed", error)
                runOnUiThread {
                    if (!isFinishing) {
                        Toast.makeText(this, R.string.a_msg_no_words, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
            }
        }, "drag-share-segmenter").start()
    }

    private fun handleSegmentResult(
        text: String,
        result: IntArray?,
        fromSavedState: Boolean = false,
    ) {
        if (result == null || result.isEmpty()) {
            Toast.makeText(this, R.string.a_msg_no_words, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (boomChipPage?.initWords(result, text, -1, launchTouchX, launchTouchY) != true) {
            Toast.makeText(this, R.string.a_msg_no_words, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        currentText = text
        currentSegment = result
        if (fromSavedState) {
            // The chip core restores the serialised selection during its first layout pass.
        }
    }

    private fun shouldDismissPage(): Boolean = boomChipPage?.handleClick() != true

    private fun selectAll() {
        boomChipPage?.selectAll()
    }

    private fun shareAll() {
        val shareText = boomChipPage?.originalText ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        startActivity(Intent.createChooser(send, null).apply {
            addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
        })
    }

    private fun showUnsupportedAction() {
        Toast.makeText(this, R.string.bigbang_action_placeholder, Toast.LENGTH_SHORT).show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        boomChipPage?.captureSelectedState()?.let { outState.putSerializable(SELECTED_STATE, it) }
        currentSegment?.let {
            outState.putString(SAVED_TEXT, currentText)
            outState.putIntArray(SAVED_SEGMENT, it)
        }
        super.onSaveInstanceState(outState)
    }

    companion object {
        val DBG = true

        private const val TAG = "HyperPortal/BigBang"
        private const val SELECTED_STATE = "selected_state"
        private const val SAVED_TEXT = "saved_text"
        private const val SAVED_SEGMENT = "saved_segment"

        @JvmStatic
        fun createIntent(context: Context, text: String, touchX: Int, touchY: Int): Intent {
            return BigBangContract.createIntent(context, text, touchX, touchY)
        }
    }
}

@Composable
private fun BigBangOverlayContent(
    contentView: View,
    touchX: Int,
    touchY: Int,
    onDismissRequesterChanged: ((() -> Unit)?) -> Unit,
    onDismissRequest: () -> Boolean,
    onDismissFinished: () -> Unit,
    onEditMode: () -> Unit,
    onSelectAll: () -> Unit,
    onShareAll: () -> Unit,
    onMore: () -> Unit,
) {
    // The segmentation sheet intentionally stays light to match the approved Liquid Glass preview.
    val panelMetrics = rememberOverlayPanelMetrics()
    // 柔光玻璃：染色刻意做得比旧版透（alpha 132/108/118/138），
    // 让底层内容透上来；真正的"玻璃感"来自下面的高光/反光/描边多层叠加。
    val panelBackground = Color(0x84FFFFFF)
    val panelFallbackBackground = Color(0xF5F8FCFF)
    val panelBrush = remember {
        Brush.verticalGradient(
            listOf(
                Color(0x84FFFFFF),
                Color(0x6CF6FAFF),
                Color(0x76EEF5FF),
                Color(0x8AF7FBFF),
            ),
        )
    }
    // Strong enough to retain legibility when SurfaceFlinger backdrop blur is unavailable.
    val panelFallbackBrush = remember {
        Brush.verticalGradient(listOf(Color(0xF5F8FBFF), Color(0xF0EDF3F9)))
    }
    val panelBorder = Color.White
    val innerTopHighlight = Color.White.copy(alpha = 0.96f)
    val innerBottomHighlight = Color(0xFF7896BE).copy(alpha = 0.18f)
    // 玻璃层：暖色渗光 + 冷色反光 + 斜向高光 + 磨砂颗粒
    val glassWarmGlow = Color(0x38FFE2C4)
    val glassCoolGlow = Color(0x4DBCD6FF)
    val glassSheen = Color(0x96FFFFFF)
    val topBarColor = Color.White.copy(alpha = 0.32f)
    val bottomBarColor = Color.White.copy(alpha = 0.30f)
    val dividerColor = Color(0xFF829BB8).copy(alpha = 0.16f)
    // A cool, very light scrim keeps the page behind the sheet readable instead of bleaching it.
    val scrimColor = Color(0xFF536B88).copy(alpha = 0.10f)
    val shadowColor = Color(0xFF527BA8).copy(alpha = 0.16f)
    val iconTint = Color(0xFF435A78)
    val mutedIconTint = Color(0xFF435A78).copy(alpha = 0.36f)
    val titleColor = Color(0xFF263951)
    val panelShape = androidx.compose.foundation.shape.RoundedCornerShape(panelMetrics.cornerRadius)
    var panelVisible by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }
    var panelBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val enterProgress by animateFloatAsState(
        targetValue = if (panelVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
        label = "bigbang_panel_enter",
        finishedListener = {
            if (dismissing && it == 0f) {
                onDismissFinished()
            }
        },
    )
    val scrimProgress by animateFloatAsState(
        targetValue = if (panelVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "bigbang_scrim_enter",
    )
    val transformOrigin = remember(panelBounds, touchX, touchY) {
        val bounds = panelBounds
        if (bounds == null || touchX < 0 || touchY < 0) {
            TransformOrigin.Center
        } else {
            TransformOrigin(
                pivotFractionX = ((touchX - bounds.left) / bounds.width).coerceIn(0f, 1f),
                pivotFractionY = ((touchY - bounds.top) / bounds.height).coerceIn(0f, 1f),
            )
        }
    }
    val panelScale = 0.90f + (0.10f * enterProgress)
    val requestDismiss = {
        if (!dismissing && onDismissRequest()) {
            dismissing = true
            panelVisible = false
        }
    }

    DisposableEffect(requestDismiss) {
        onDismissRequesterChanged(requestDismiss)
        onDispose { onDismissRequesterChanged(null) }
    }
    LaunchedEffect(Unit) { panelVisible = true }

    BackHandler(onBack = requestDismiss)
    ApplyOverlaySystemBars(
        statusBarColor = if (panelMetrics.fullScreen) topBarColor else Color.Transparent,
        navigationBarColor = if (panelMetrics.fullScreen) bottomBarColor else Color.Transparent,
        darkIcons = true,
    )
    OverlayScene(
        scrimColor = scrimColor.copy(alpha = scrimColor.alpha * scrimProgress),
        onDismiss = requestDismiss,
    ) {
        FloatingPanel(
            width = panelMetrics.width,
            height = panelMetrics.height,
            fillMax = panelMetrics.fullScreen,
            modifier = overlayPanelPlacement(panelMetrics)
                .onGloballyPositioned { coordinates -> panelBounds = coordinates.boundsInWindow() }
                .graphicsLayer {
                    alpha = enterProgress
                    scaleX = panelScale
                    scaleY = panelScale
                    this.transformOrigin = transformOrigin
                },
            shape = panelShape,
            cornerRadius = panelMetrics.cornerRadius,
            backdropBlurRadius = 64.dp * enterProgress,
            backgroundColor = panelBackground,
            fallbackBackgroundColor = panelFallbackBackground,
            backgroundBrush = panelBrush,
            fallbackBackgroundBrush = panelFallbackBrush,
            borderColor = panelBorder,
            borderWidth = 1.5.dp,
            innerTopHighlightColor = innerTopHighlight,
            innerTopHighlightWidth = 1.2.dp,
            innerBottomHighlightColor = innerBottomHighlight,
            innerBottomHighlightWidth = 1.2.dp,
            warmGlowColor = glassWarmGlow,
            coolGlowColor = glassCoolGlow,
            sheenColor = glassSheen,
            grainAlpha = 0.10f,
            shadowColor = if (panelMetrics.multiWindow) null else shadowColor,
        ) {
            OverlayPanelScaffold(
                topBar = {
                    OverlayHeaderBar(
                        backgroundColor = topBarColor,
                        topInset = panelMetrics.topSystemInset,
                        leftInset = panelMetrics.leftSystemInset,
                        rightInset = panelMetrics.rightSystemInset,
                        dividerColor = dividerColor,
                        leading = {
                            OverlayIconAction(
                                imageVector = LiquidGlassIcons.Edit,
                                tint = iconTint,
                                onClick = onEditMode,
                                contentDescription = stringResource(R.string.bigbang_action_edit),
                            )
                            OverlayIconAction(
                                imageVector = LiquidGlassIcons.SelectAll,
                                tint = iconTint,
                                onClick = onSelectAll,
                                contentDescription = stringResource(R.string.bigbang_action_select_all),
                            )
                        },
                        center = {
                            androidx.compose.material3.Text(
                                text = stringResource(R.string.bigbang_overlay_title),
                                color = titleColor,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        trailing = {
                            OverlayIconAction(
                                imageVector = LiquidGlassIcons.Share,
                                tint = iconTint,
                                onClick = onShareAll,
                                contentDescription = stringResource(R.string.bigbang_action_share_all),
                            )
                            OverlayIconAction(
                                imageVector = LiquidGlassIcons.More,
                                tint = iconTint,
                                onClick = onMore,
                                contentDescription = stringResource(R.string.bigbang_action_more),
                            )
                        },
                    )
                },
                bottomBar = {
                    OverlayBottomBar(
                        backgroundColor = bottomBarColor,
                        bottomInset = panelMetrics.bottomSystemInset,
                        leftInset = panelMetrics.leftSystemInset,
                        rightInset = panelMetrics.rightSystemInset,
                        dividerColor = dividerColor,
                        leading = {
                            OverlayIconAction(
                                imageVector = LiquidGlassIcons.Ocr,
                                tint = mutedIconTint,
                                enabled = false,
                                onClick = {},
                                contentDescription = stringResource(R.string.bigbang_action_ocr),
                            )
                        },
                        center = {
                            OverlayIconAction(
                                imageVector = LiquidGlassIcons.Close,
                                tint = iconTint,
                                onClick = requestDismiss,
                                contentDescription = stringResource(R.string.search_overlay_close),
                            )
                        },
                        trailing = {
                            OverlayIconAction(
                                imageVector = LiquidGlassIcons.Language,
                                tint = mutedIconTint,
                                enabled = false,
                                onClick = {},
                                contentDescription = stringResource(R.string.bigbang_action_language),
                            )
                        },
                    )
                },
            ) { bodyModifier ->
                Column(modifier = bodyModifier.fillMaxSize()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = 4.dp),
                        factory = { contentView },
                    )
                }
            }
        }
    }
}
