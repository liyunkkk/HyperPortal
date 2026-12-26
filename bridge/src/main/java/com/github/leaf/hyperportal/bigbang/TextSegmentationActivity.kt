package com.github.leaf.hyperportal.bigbang

import com.github.leaf.hyperportal.R

import com.github.leaf.hyperportal.util.PortalLog as Log

import android.app.BroadcastOptions
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.github.leaf.hyperportal.data.HyperPortalPreferences
import com.github.leaf.hyperportal.screenrec.ScreenRecActionExecutor
import com.github.leaf.hyperportal.transferdock.TransferDockContract

/**
 * DragShare's text-only BigBang surface. Supports both the Miuix 0.9.5-rc06
 * GlassBottomSheet presentation (default) and the classic Smartisan BigBang overlay.
 */
class TextSegmentationActivity : ComponentActivity() {
    private var boomChipPage: BoomChipPage? = null
    private var legacyContentView: View? = null
    private var useGlassStyle = true
    private var glassTokens by mutableStateOf<List<BigBangToken>>(emptyList())
    private var glassSelectedIds by mutableStateOf<Set<Int>>(emptySet())
    private var glassLoading by mutableStateOf(false)
    private var glassCurrentText by mutableStateOf("")
    private var launchTouchX by mutableIntStateOf(-1)
    private var launchTouchY by mutableIntStateOf(-1)
    private var currentText = ""
    private var currentSegment: IntArray? = null
    private var cleanedLinkResult by mutableStateOf<CleanLinkResult?>(null)
    private var backupOriginalText: String? = null
    private var backupOriginalSegment: IntArray? = null
    private var transferDockItemId: String? = null
    private var isEditing by mutableStateOf(false)
    private var editedTextValue by mutableStateOf(TextFieldValue(""))
    private var animatedDismissRequester: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = AndroidColor.TRANSPARENT
        window.navigationBarColor = AndroidColor.TRANSPARENT
        updateLaunchPosition()
        transferDockItemId = savedInstanceState?.getString(SAVED_DOCK_ITEM_ID)
            ?: intent.getStringExtra(BigBangContract.EXTRA_TRANSFER_DOCK_ITEM_ID)

        useGlassStyle = HyperPortalPreferences.getBigBangStyle(this) ==
            HyperPortalPreferences.BIGBANG_STYLE_GLASS

        if (useGlassStyle) {
            setContent {
                BigBangGlassContent(
                    tokens = glassTokens,
                    isLoading = glassLoading,
                    originalText = glassCurrentText.ifEmpty { currentText },
                    isEditing = isEditing,
                    editedText = editedTextValue.text,
                    transferDockMode = transferDockItemId != null,
                    selectedIds = glassSelectedIds,
                    onSelectedIdsChange = { glassSelectedIds = it },
                    onBlurProgressChanged = ::updateWindowBlurProgress,
                    onDismissFinished = { finish() },
                    onToggleEdit = { sourceText ->
                        if (isEditing) {
                            isEditing = false
                        } else {
                            editedTextValue = TextFieldValue(sourceText, TextRange(sourceText.length))
                            isEditing = true
                        }
                    },
                    onCommitEdit = { newText ->
                        commitGlassEdit(newText)
                    },
                    onDone = { finalText ->
                        commitGlassDone(finalText)
                    },
                    onCopy = { text -> copyText(text) },
                    onSearchWeb = { text -> openSearch(text, BoomActionHandler.SEARCH_WEB) },
                    onTranslate = { text -> translateTextWithOwnAi(text) },
                    onShare = { text -> shareText(text) },
                    onSplitSelected = {
                        val (nextTokens, nextSelected) =
                            BigBangGlassModel.splitSelectedTokensToChars(glassTokens, glassSelectedIds)
                        glassTokens = nextTokens
                        glassSelectedIds = nextSelected
                    },
                    cleanLinkResult = cleanedLinkResult,
                    onToggleCleanLink = { toggleCleanLinks() },
                    onOpenCleanLink = { url -> openCleanedLink(url) },
                    onCopyCleanLinks = { copyCleanedLinks() },
                    onCopyExtractCode = { code -> copyExtractCode(code) },
                )
            }
        } else {
            val inflated = layoutInflater.inflate(R.layout.boom_activity_layout, null, false)
            legacyContentView = inflated
            inflated.findViewById<View>(R.id.boom_page).apply {
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                BoomAnimator.makeFadeIn(this, BoomAnimator.BOOM_DURATION)
            }
            boomChipPage = BoomChipPage(this, inflated, false).also { page ->
                page.restoreSelectedState(savedInstanceState?.getSerializable(SELECTED_STATE))
            }

            setContent {
                BigBangOverlayContent(
                    contentView = inflated,
                    touchX = launchTouchX,
                    touchY = launchTouchY,
                    cleanLinkResult = cleanedLinkResult,
                    isEditing = isEditing,
                    editedTextValue = editedTextValue,
                    onEditedTextChange = { editedTextValue = it },
                    onDismissRequesterChanged = { animatedDismissRequester = it },
                    onDismissRequest = { shouldDismissPage() },
                    onDismissFinished = { finish() },
                    onEditMode = { toggleEditMode() },
                    onSelectAll = { selectAll() },
                    onShareAll = { shareAll() },
                    onDone = { handleDoneAction() },
                    onToggleCleanLink = { toggleCleanLinks() },
                    onOpenCleanLink = { url -> openCleanedLink(url) },
                    onCopyCleanLinks = { copyCleanedLinks() },
                    onCopyExtractCode = { code -> copyExtractCode(code) },
                )
            }
        }

        val savedText = savedInstanceState?.getString(SAVED_TEXT)
        val savedSegment = savedInstanceState?.getIntArray(SAVED_SEGMENT)
        val savedEditing = savedInstanceState?.getBoolean(SAVED_EDITING, false) ?: false
        val savedEditedText = savedInstanceState?.getString(SAVED_EDITED_TEXT)
        if (savedText != null && savedSegment != null) {
            handleSegmentResult(savedText, savedSegment, fromSavedState = true)
            if (savedEditing) {
                val text = savedEditedText ?: savedText
                editedTextValue = TextFieldValue(text, TextRange(text.length))
                isEditing = true
            }
        } else if (savedEditing && savedEditedText != null) {
            currentText = savedText ?: savedEditedText
            editedTextValue = TextFieldValue(savedEditedText, TextRange(savedEditedText.length))
            isEditing = true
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
        if (type == BoomActionHandler.SEARCH_WEB && LinkCleaner.isDirectlyOpenableUrl(text)) {
            openUrlDirectly(text.trim())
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
        transferDockItemId = intent.getStringExtra(BigBangContract.EXTRA_TRANSFER_DOCK_ITEM_ID)
        val startInEdit = intent.getBooleanExtra(BigBangContract.EXTRA_START_IN_EDIT_MODE, false)
        currentText = inputText
        glassCurrentText = inputText
        currentSegment = null
        cleanedLinkResult = null
        backupOriginalText = null
        backupOriginalSegment = null
        glassTokens = emptyList()
        glassSelectedIds = emptySet()
        editedTextValue = TextFieldValue(inputText, TextRange(inputText.length))
        isEditing = startInEdit
        boomChipPage?.prepareForReinit()
        if (!startInEdit) {
            segmentLocally(inputText)
        }
    }

    private fun segmentLocally(text: String) {
        if (useGlassStyle) {
            glassLoading = true
        }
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
                    glassLoading = false
                    if (!isFinishing) {
                        Toast.makeText(this, R.string.a_msg_no_words, Toast.LENGTH_SHORT).show()
                        if (transferDockItemId == null && !isEditing) {
                            finish()
                        }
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
        cleanedLinkResult = null
        backupOriginalText = null
        backupOriginalSegment = null
        if (useGlassStyle) {
            glassLoading = false
            val tokens = if (result != null && result.isNotEmpty()) {
                BigBangGlassModel.buildTokens(result, text)
            } else {
                BigBangGlassModel.buildTokens(IntArray(0), text)
            }
            if (tokens.isEmpty()) {
                Toast.makeText(this, R.string.a_msg_no_words, Toast.LENGTH_SHORT).show()
                if (transferDockItemId == null && !isEditing) {
                    finish()
                }
                return
            }
            glassTokens = tokens
            glassSelectedIds = emptySet()
            glassCurrentText = text
            currentText = text
            currentSegment = result
            return
        }
        if (result == null || result.isEmpty()) {
            Toast.makeText(this, R.string.a_msg_no_words, Toast.LENGTH_SHORT).show()
            if (transferDockItemId == null && !isEditing) {
                finish()
            }
            return
        }
        if (boomChipPage?.initWords(result, text, -1, launchTouchX, launchTouchY) != true) {
            Toast.makeText(this, R.string.a_msg_no_words, Toast.LENGTH_SHORT).show()
            if (transferDockItemId == null && !isEditing) {
                finish()
            }
            return
        }
        currentText = text
        currentSegment = result
        if (fromSavedState) {
            // The chip core restores the serialised selection during its first layout pass.
        }
    }

    private fun updateWindowBlurProgress(progress: Float) {
        val clamped = progress.coerceIn(0f, 1f)
        val maxRadius = (20f * resources.displayMetrics.density).toInt()
        val radius = (maxRadius * clamped).toInt()
        val lp = window.attributes
        if (lp.blurBehindRadius != radius) {
            lp.blurBehindRadius = radius
            if (radius > 0) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
            window.attributes = lp
        }
    }

    /** 翻译走「AI 翻译与自定义角色」：已配置 AI 时用 AiTranslateDialog，未配置才回退系统翻译。 */
    private fun translateTextWithOwnAi(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (com.github.leaf.hyperportal.ai.AiRoleSettings.read(this).isConfigured()) {
            com.github.leaf.hyperportal.ai.AiTranslateDialog.show(this, trimmed)
        } else {
            ScreenRecActionExecutor.translateText(this, trimmed)
        }
    }

    private fun copyText(text: String) {
        if (text.isBlank()) return
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText("HyperPortal", text))
        Toast.makeText(this, R.string.copy_tips, Toast.LENGTH_SHORT).show()
    }

    private fun shareText(text: String) {
        if (text.isBlank()) return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, null).apply {
            addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
        })
    }

    private fun commitGlassEdit(newText: String) {
        if (newText.isBlank()) {
            Toast.makeText(this, "内容不能为空", Toast.LENGTH_SHORT).show()
            return
        }
        val dockItemId = transferDockItemId
        if (dockItemId != null) {
            sendTransferDockUpdate(dockItemId, newText)
            return
        }
        isEditing = false
        editedTextValue = TextFieldValue(newText, TextRange(newText.length))
        if (newText != currentText || currentSegment == null) {
            currentSegment = null
            segmentLocally(newText)
        }
    }

    private fun commitGlassDone(finalText: String) {
        val dockItemId = transferDockItemId
        if (dockItemId != null) {
            if (finalText.isBlank()) {
                Toast.makeText(this, "内容不能为空", Toast.LENGTH_SHORT).show()
                return
            }
            sendTransferDockUpdate(dockItemId, finalText)
            return
        }
        if (isEditing) {
            commitGlassEdit(finalText)
        } else {
            finish()
        }
    }

    private fun sendTransferDockUpdate(dockItemId: String, finalText: String) {
        val updateIntent = Intent(TransferDockContract.ACTION_UPDATE_TEXT).apply {
            setPackage("com.android.systemui")
            putExtra(TransferDockContract.EXTRA_ITEM_ID, dockItemId)
            putExtra(TransferDockContract.EXTRA_TEXT, finalText)
        }
        val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
        sendBroadcast(updateIntent, null, options.toBundle())
        Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
        animatedDismissRequester?.invoke() ?: finish()
    }

    private fun shouldDismissPage(): Boolean {
        if (isEditing) {
            return true
        }
        return boomChipPage?.handleClick() != true
    }

    private fun toggleEditMode() {
        if (isEditing) {
            val nextText = editedTextValue.text
            if (nextText.isBlank()) {
                Toast.makeText(this, "内容不能为空", Toast.LENGTH_SHORT).show()
                return
            }
            isEditing = false
            if (nextText != currentText || currentSegment == null) {
                currentSegment = null
                boomChipPage?.prepareForReinit()
                segmentLocally(nextText)
            }
        } else {
            val source = boomChipPage?.originalText?.takeIf { it.isNotEmpty() } ?: currentText
            editedTextValue = TextFieldValue(source, TextRange(source.length))
            isEditing = true
        }
    }

    private fun selectAll() {
        if (!isEditing) {
            boomChipPage?.selectAll()
        }
    }

    private fun shareAll() {
        val shareText = if (isEditing) {
            editedTextValue.text
        } else {
            boomChipPage?.originalText?.takeIf { it.isNotEmpty() } ?: currentText
        }
        if (shareText.isBlank()) {
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        startActivity(Intent.createChooser(send, null).apply {
            addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
        })
    }

    private fun handleDoneAction() {
        val finalText = if (isEditing) {
            editedTextValue.text
        } else {
            boomChipPage?.originalText?.takeIf { it.isNotEmpty() } ?: currentText
        }
        val dockItemId = transferDockItemId
        if (dockItemId != null) {
            if (finalText.isBlank()) {
                Toast.makeText(this, "内容不能为空", Toast.LENGTH_SHORT).show()
                return
            }
            val updateIntent = Intent(TransferDockContract.ACTION_UPDATE_TEXT).apply {
                setPackage("com.android.systemui")
                putExtra(TransferDockContract.EXTRA_ITEM_ID, dockItemId)
                putExtra(TransferDockContract.EXTRA_TEXT, finalText)
            }
            val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
            sendBroadcast(updateIntent, null, options.toBundle())
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
            animatedDismissRequester?.invoke() ?: finish()
            return
        }
        if (isEditing) {
            toggleEditMode()
        } else {
            requestAnimatedDismissFromLegacy()
        }
    }

    private fun currentSelectedTextOrNull(): String? {
        return if (useGlassStyle) {
            if (glassSelectedIds.isEmpty()) {
                null
            } else {
                BigBangGlassModel.extractSelectedText(
                    glassTokens,
                    glassSelectedIds,
                    glassCurrentText.ifEmpty { currentText },
                ).takeIf { it.isNotBlank() }
            }
        } else {
            boomChipPage?.getSelectedTextOrNull()
        }
    }

    private fun toggleCleanLinks() {
        if (useGlassStyle) {
            toggleCleanLinksGlass()
        } else {
            toggleCleanLinksClassic()
        }
    }

    private fun toggleCleanLinksGlass() {
        // 再次点击：无损还原回原始分词词格
        if (cleanedLinkResult != null) {
            val origText = backupOriginalText
            val origSeg = backupOriginalSegment
            if (!origText.isNullOrEmpty() && origSeg != null && origSeg.isNotEmpty()) {
                glassTokens = BigBangGlassModel.buildTokens(origSeg, origText)
                glassCurrentText = origText
                currentText = origText
                currentSegment = origSeg
                glassSelectedIds = emptySet()
            }
            cleanedLinkResult = null
            backupOriginalText = null
            backupOriginalSegment = null
            Toast.makeText(this, R.string.bigbang_clean_link_restored, Toast.LENGTH_SHORT).show()
            return
        }

        val selected = currentSelectedTextOrNull()
        val fullText = glassCurrentText.ifEmpty { currentText }
        val sourceText = selected?.takeIf { it.isNotBlank() } ?: fullText
        val result = LinkCleaner.extract(sourceText)
        if (result.isEmpty) {
            Toast.makeText(this, R.string.bigbang_clean_link_none, Toast.LENGTH_SHORT).show()
            return
        }

        val (displayText, cleanSegment) = LinkCleaner.buildWordSegments(result.links)
        if (displayText.isEmpty() || cleanSegment.isEmpty()) {
            Toast.makeText(this, R.string.bigbang_clean_link_none, Toast.LENGTH_SHORT).show()
            return
        }
        val tokens = BigBangGlassModel.buildTokens(cleanSegment, displayText)
        if (tokens.isEmpty()) {
            Toast.makeText(this, R.string.bigbang_clean_link_none, Toast.LENGTH_SHORT).show()
            return
        }

        backupOriginalText = fullText
        backupOriginalSegment = currentSegment?.copyOf()
        glassTokens = tokens
        glassSelectedIds = tokens.map { it.id }.toSet()
        glassCurrentText = displayText
        currentText = displayText
        currentSegment = cleanSegment
        cleanedLinkResult = result

        val copyTip = when {
            result.links.size > 1 -> getString(R.string.bigbang_clean_link_copied_multi, result.links.size)
            !result.primaryExtractCode.isNullOrBlank() -> getString(R.string.bigbang_clean_link_copied_pwd)
            else -> getString(R.string.bigbang_clean_link_copied)
        }
        copyTextToClipboard(result.copyPayload, copyTip)
    }

    private fun toggleCleanLinksClassic() {
        val page = boomChipPage ?: return
        // 再次点击：无损还原回原始分词词格
        if (cleanedLinkResult != null) {
            val origText = backupOriginalText
            val origSeg = backupOriginalSegment
            if (!origText.isNullOrEmpty() && origSeg != null && origSeg.isNotEmpty()) {
                if (page.replaceAllWords(origSeg, origText, selectAllAfterLayout = false)) {
                    currentText = origText
                    currentSegment = origSeg
                }
            }
            cleanedLinkResult = null
            backupOriginalText = null
            backupOriginalSegment = null
            Toast.makeText(this, R.string.bigbang_clean_link_restored, Toast.LENGTH_SHORT).show()
            return
        }

        val sourceText = page.getSelectedTextOrNull()?.takeIf { it.isNotBlank() } ?: currentText
        val result = LinkCleaner.extract(sourceText)
        if (result.isEmpty) {
            Toast.makeText(this, R.string.bigbang_clean_link_none, Toast.LENGTH_SHORT).show()
            return
        }

        val (displayText, cleanSegment) = LinkCleaner.buildWordSegments(result.links)
        if (displayText.isEmpty() || cleanSegment.isEmpty()) {
            Toast.makeText(this, R.string.bigbang_clean_link_none, Toast.LENGTH_SHORT).show()
            return
        }

        backupOriginalText = currentText
        backupOriginalSegment = currentSegment?.copyOf()
        if (!page.replaceAllWords(cleanSegment, displayText, selectAllAfterLayout = true)) {
            backupOriginalText = null
            backupOriginalSegment = null
            Toast.makeText(this, R.string.bigbang_clean_link_none, Toast.LENGTH_SHORT).show()
            return
        }
        currentText = displayText
        currentSegment = cleanSegment
        cleanedLinkResult = result

        val copyTip = when {
            result.links.size > 1 -> getString(R.string.bigbang_clean_link_copied_multi, result.links.size)
            !result.primaryExtractCode.isNullOrBlank() -> getString(R.string.bigbang_clean_link_copied_pwd)
            else -> getString(R.string.bigbang_clean_link_copied)
        }
        copyTextToClipboard(result.copyPayload, copyTip)
    }

    private fun openCleanedLink(fallbackUrl: String) {
        val result = cleanedLinkResult
        // 单条链接场景下，若用户通过词格拆字微调了选区且结果仍是合法链接，优先打开微调后的内容
        val selected = if (result != null && result.links.size == 1) {
            currentSelectedTextOrNull()?.trim()
        } else {
            null
        }
        val target = if (!selected.isNullOrEmpty() && LinkCleaner.isDirectlyOpenableUrl(selected)) {
            selected
        } else {
            fallbackUrl
        }
        openUrlDirectly(target)
    }

    private fun openUrlDirectly(url: String) {
        try {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(viewIntent)
        } catch (error: Throwable) {
            Log.w(TAG, "failed to open cleaned url: $url", error)
            Toast.makeText(this, R.string.bigbang_clean_link_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyCleanedLinks() {
        val result = cleanedLinkResult ?: return
        val selected = currentSelectedTextOrNull()?.trim()
        val payload = if (!selected.isNullOrEmpty()) selected else result.copyPayload
        val tip = if (result.links.size > 1 && selected.isNullOrEmpty()) {
            getString(R.string.bigbang_clean_link_copied_multi, result.links.size)
        } else {
            getString(R.string.bigbang_clean_link_copied)
        }
        copyTextToClipboard(payload, tip)
    }

    private fun copyExtractCode(code: String) {
        copyTextToClipboard(code, getString(R.string.bigbang_clean_link_code_copied, code))
    }

    private fun copyTextToClipboard(text: String, tip: String) {
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("HyperPortalLink", text))
            Toast.makeText(this, tip, Toast.LENGTH_SHORT).show()
        } catch (error: Throwable) {
            Log.w(TAG, "copyTextToClipboard failed", error)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        boomChipPage?.captureSelectedState()?.let { outState.putSerializable(SELECTED_STATE, it) }
        currentSegment?.let {
            outState.putString(SAVED_TEXT, currentText)
            outState.putIntArray(SAVED_SEGMENT, it)
        }
        transferDockItemId?.let { outState.putString(SAVED_DOCK_ITEM_ID, it) }
        outState.putBoolean(SAVED_EDITING, isEditing)
        outState.putString(SAVED_EDITED_TEXT, editedTextValue.text)
        super.onSaveInstanceState(outState)
    }

    companion object {
        val DBG = true

        private const val TAG = "HyperPortal/BigBang"
        private const val SELECTED_STATE = "selected_state"
        private const val SAVED_TEXT = "saved_text"
        private const val SAVED_SEGMENT = "saved_segment"
        private const val SAVED_DOCK_ITEM_ID = "saved_dock_item_id"
        private const val SAVED_EDITING = "saved_editing"
        private const val SAVED_EDITED_TEXT = "saved_edited_text"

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
    cleanLinkResult: CleanLinkResult?,
    isEditing: Boolean,
    editedTextValue: TextFieldValue,
    onEditedTextChange: (TextFieldValue) -> Unit,
    onDismissRequesterChanged: ((() -> Unit)?) -> Unit,
    onDismissRequest: () -> Boolean,
    onDismissFinished: () -> Unit,
    onEditMode: () -> Unit,
    onSelectAll: () -> Unit,
    onShareAll: () -> Unit,
    onDone: () -> Unit,
    onToggleCleanLink: () -> Unit,
    onOpenCleanLink: (String) -> Unit,
    onCopyCleanLinks: () -> Unit,
    onCopyExtractCode: (String) -> Unit,
) {
    // 分词面板固定浅色柔光玻璃（v3），不随系统暗色切换
    val dark = false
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
    val accentColor = Color(0xFF2B6DE0)
    val editorFocusRequester = remember { FocusRequester() }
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
    LaunchedEffect(isEditing) {
        if (isEditing) {
            runCatching { editorFocusRequester.requestFocus() }
        }
    }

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
                                tint = if (isEditing) accentColor else iconTint,
                                onClick = onEditMode,
                                contentDescription = stringResource(R.string.bigbang_action_edit),
                            )
                            OverlayIconAction(
                                imageVector = LiquidGlassIcons.SelectAll,
                                tint = if (isEditing) mutedIconTint else iconTint,
                                enabled = !isEditing,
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
                            Box(
                                modifier = Modifier
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = onDone,
                                    )
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                androidx.compose.material3.Text(
                                    text = stringResource(R.string.bigbang_action_done),
                                    color = accentColor,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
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
                                imageVector = LiquidGlassIcons.LinkClean,
                                tint = iconTint,
                                enabled = !isEditing,
                                active = cleanLinkResult != null,
                                onClick = onToggleCleanLink,
                                contentDescription = stringResource(
                                    if (cleanLinkResult != null) {
                                        R.string.bigbang_action_restore_original
                                    } else {
                                        R.string.bigbang_action_clean_link
                                    },
                                ),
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
                Column(
                    modifier = bodyModifier
                        .fillMaxSize()
                        .imePadding(),
                ) {
                    Spacer(modifier = Modifier.height(4.dp))
                    if (isEditing) {
                        BasicTextField(
                            value = editedTextValue,
                            onValueChange = onEditedTextChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .focusRequester(editorFocusRequester),
                            textStyle = TextStyle(
                                color = if (dark) Color(0xFFF2F5F8) else Color(0xFF1F2329),
                                fontSize = 16.sp,
                                lineHeight = 24.sp,
                            ),
                            cursorBrush = SolidColor(accentColor),
                            decorationBox = { innerTextField ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(4.dp),
                                ) {
                                    innerTextField()
                                }
                            },
                        )
                    } else {
                        AndroidView(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(bottom = 4.dp),
                            factory = { contentView },
                        )
                        var lastCleanResult by remember { mutableStateOf<CleanLinkResult?>(null) }
                        if (cleanLinkResult != null && !cleanLinkResult.isEmpty) {
                            lastCleanResult = cleanLinkResult
                        }
                        AnimatedVisibility(
                            visible = cleanLinkResult != null && !cleanLinkResult.isEmpty,
                            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
                            exit = fadeOut(tween(150)) + slideOutVertically(tween(160)) { it / 2 },
                        ) {
                            val activeResult = lastCleanResult ?: return@AnimatedVisibility
                            CleanedLinkQuickBar(
                                result = activeResult,
                                onOpenLink = onOpenCleanLink,
                                onCopyLinks = onCopyCleanLinks,
                                onCopyCode = onCopyExtractCode,
                            )
                        }
                    }
                }
            }
        }
    }
}
