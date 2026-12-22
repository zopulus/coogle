// Material component conventions follow tiann/KernelSU (GPL-3.0); see NOTICE.txt.
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi::class)

package io.github.zopulus.coogle.ui

import android.os.Build
import android.system.Os
import android.system.OsConstants
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TwoRowsTopAppBar
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.Card as CouiCard
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListPosition
import io.github.suqi8.coui.kmp.basic.CompleteStateDefaults
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.Icon as CouiIcon
import io.github.suqi8.coui.kmp.basic.IconButton as CouiIconButton
import io.github.suqi8.coui.kmp.basic.Scaffold as CouiScaffold
import io.github.suqi8.coui.kmp.basic.ScrollBehavior as CouiScrollBehavior
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar as CouiSmallTopAppBar
import io.github.suqi8.coui.kmp.basic.Switch as CouiSwitch
import io.github.suqi8.coui.kmp.basic.TagView
import io.github.suqi8.coui.kmp.basic.TagViewDefaults
import io.github.suqi8.coui.kmp.basic.Text as CouiText
import io.github.suqi8.coui.kmp.basic.TopAppBar as CouiTopAppBar
import io.github.suqi8.coui.kmp.basic.TopTips
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.basic.glowScrollOffsetPx
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.Hide
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Mic
import io.github.suqi8.coui.kmp.icon.extended.Photos
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.Unlock
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.PreferenceCategoryMarginStartType
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.COUILayoutGrid
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import io.github.zopulus.coogle.BuildConfig
import io.github.zopulus.coogle.FeaturePolicy
import io.github.zopulus.coogle.R
import kotlinx.coroutines.launch

private enum class MainTab(@StringRes val titleRes: Int) {
    HOME(R.string.tab_home),
    FEATURES(R.string.tab_features),
    SETTINGS(R.string.tab_settings),
}

private data class SystemSummary(
    val systemVersion: String,
    val device: String,
    val architecture: String,
)

private val cachedDeviceName: String by lazy {
    val manufacturer = Build.MANUFACTURER.orEmpty().trim()
    val model = Build.MODEL.orEmpty().trim()
    if (model.startsWith(manufacturer, ignoreCase = true)) model
    else listOf(manufacturer, model).filter(String::isNotBlank).joinToString(" ")
}

private val cachedPageSizeKb: Long? by lazy {
    runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrNull()?.takeIf { it > 0 }?.div(1024)
}

@Composable
private fun rememberSystemSummary(): SystemSummary {
    val unknown = stringResource(R.string.home_unknown)
    val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: unknown
    val pageSizeKb = cachedPageSizeKb
    val architecture = if (pageSizeKb != null) {
        stringResource(R.string.home_abi_page_size, abi, pageSizeKb)
    } else {
        abi
    }
    return SystemSummary(
        systemVersion = stringResource(R.string.home_android_version, Build.VERSION.RELEASE, Build.VERSION.SDK_INT),
        device = cachedDeviceName.ifBlank { unknown },
        architecture = architecture,
    )
}

// Reserve space at the end of the list while allowing its contents to scroll behind the floating bottom bar.
private fun PaddingValues.withBottomBar(bottomBar: PaddingValues): PaddingValues =
    object : PaddingValues by this {
        override fun calculateBottomPadding(): Dp =
            maxOf(this@withBottomBar.calculateBottomPadding(), bottomBar.calculateBottomPadding())
    }

@Composable
fun CoogleScreen(
    state: CoogleState,
    style: UiStyle,
    onSetting: (String, Boolean) -> Unit,
    onGrantMissingScopes: (List<String>) -> Unit,
    onAssistant: () -> Unit,
    onLiveCaptionSettings: () -> Unit,
    onIconVisibility: (Boolean) -> Unit,
    onCompanion: () -> Unit,
    onInfo: (DialogKind) -> Unit,
    onCheckUpdate: () -> Unit,
    onAutoCheckUpdateChange: (Boolean) -> Unit,
    onDismissUpdate: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDialogConfirm: () -> Unit,
    onDialogDismiss: () -> Unit,
    onRestart: () -> Unit,
    onUiStyle: (UiStyle) -> Unit,
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    var subPage by rememberSaveable { mutableStateOf(SubPage.NONE) }
    var subPageDialogOpen by remember { mutableStateOf(false) }
    val popSubPage = {
        subPage = when (subPage) {
            SubPage.OPEN_SOURCE -> SubPage.ABOUT
            else -> SubPage.NONE
        }
    }
    CoogleTheme(style) {
        val overlayBackdrop = if (style == UiStyle.COUI) rememberPageBackdrop() else null
        var updateClosing by remember { mutableStateOf(false) }
        var dialogClosing by remember { mutableStateOf(false) }
        var loadingClosing by remember { mutableStateOf(false) }
        val showUpdate = state.dialog == DialogKind.NONE && !subPageDialogOpen &&
            !state.busy && !state.restarting && !state.scopePending && !dialogClosing && !loadingClosing
        val update = state.availableUpdate.takeIf { showUpdate }
        val backEnabled = state.dialog == DialogKind.NONE && !subPageDialogOpen &&
            !state.busy && !state.restarting && update == null && !dialogClosing && !loadingClosing && !updateClosing
        val captureOverlayBackdrop = overlayBackdrop != null && (
            update != null || updateClosing ||
                state.dialog != DialogKind.NONE || dialogClosing ||
                state.busy || state.restarting || loadingClosing
            )
        val rootContent: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize()) {
                CooglePredictiveBackStack(
                    currentPage = subPage,
                    style = style,
                    backEnabled = backEnabled,
                    onPop = popSubPage,
                    modifier = if (captureOverlayBackdrop) Modifier.layerBackdrop(overlayBackdrop) else Modifier,
                ) { page ->
                    when (page) {
                        SubPage.NONE -> if (style == UiStyle.COUI) {
                            CouiCoogleApp(
                                initialTab = selectedTab,
                                onTabChange = { selectedTab = it },
                                state = state,
                                onSetting = onSetting,
                                onGrantMissingScopes = onGrantMissingScopes,
                                onAssistant = onAssistant,
                                onLiveCaptionSettings = onLiveCaptionSettings,
                                onIconVisibility = onIconVisibility,
                                onCompanion = onCompanion,
                                onInfo = onInfo,
                                onAbout = { subPage = SubPage.ABOUT },
                                onRestart = onRestart,
                                onUiStyle = onUiStyle,
                            )
                        } else {
                            MaterialCoogleApp(
                                initialTab = selectedTab,
                                onTabChange = { selectedTab = it },
                                state = state,
                                onSetting = onSetting,
                                onGrantMissingScopes = onGrantMissingScopes,
                                onAssistant = onAssistant,
                                onLiveCaptionSettings = onLiveCaptionSettings,
                                onIconVisibility = onIconVisibility,
                                onCompanion = onCompanion,
                                onInfo = onInfo,
                                onAbout = { subPage = SubPage.ABOUT },
                                onRestart = onRestart,
                                onUiStyle = onUiStyle,
                            )
                        }
                        SubPage.ABOUT -> AboutPage(
                            checkingUpdate = state.checkingUpdate,
                            autoCheckUpdate = state.autoCheckUpdate,
                            onBack = popSubPage,
                            onCheckUpdate = onCheckUpdate,
                            onAutoCheckUpdateChange = onAutoCheckUpdateChange,
                            onOpenLicenses = { subPage = SubPage.OPEN_SOURCE },
                            onOpenUrl = onOpenUrl,
                        )
                        SubPage.OPEN_SOURCE -> OpenSourcePage(
                            onBack = popSubPage,
                            onOpenUrl = onOpenUrl,
                            onDialogOpenChange = { subPageDialogOpen = it },
                        )
                    }
                }
                if (style == UiStyle.COUI) {
                    CouiCoogleDialog(
                        current = state,
                        backdrop = overlayBackdrop,
                        onClosingChange = { dialogClosing = it },
                        onConfirm = onDialogConfirm,
                        onDismiss = onDialogDismiss,
                    )
                    CouiCoogleLoadingDialog(
                        current = state,
                        backdrop = overlayBackdrop,
                        onClosingChange = { loadingClosing = it },
                    )
                } else {
                    MaterialCoogleDialog(state, onDialogConfirm, onDialogDismiss)
                    MaterialCoogleLoadingDialog(state)
                }
                UpdateAvailableDialog(
                    update = update,
                    backdrop = overlayBackdrop,
                    onClosingChange = { updateClosing = it },
                    onDismiss = onDismissUpdate,
                    onOpenUrl = onOpenUrl,
                )
            }
        }
        if (style == UiStyle.COUI) {
            CouiScaffold(modifier = Modifier.fillMaxSize()) { _ -> rootContent() }
        } else {
            rootContent()
        }
    }
}

@Composable
private fun CouiCoogleApp(
    initialTab: MainTab,
    onTabChange: (MainTab) -> Unit,
    state: CoogleState,
    onSetting: (String, Boolean) -> Unit,
    onGrantMissingScopes: (List<String>) -> Unit,
    onAssistant: () -> Unit,
    onLiveCaptionSettings: () -> Unit,
    onIconVisibility: (Boolean) -> Unit,
    onCompanion: () -> Unit,
    onInfo: (DialogKind) -> Unit,
    onAbout: () -> Unit,
    onRestart: () -> Unit,
    onUiStyle: (UiStyle) -> Unit,
) {
    val pager = rememberPagerState(initialPage = initialTab.ordinal, pageCount = { MainTab.entries.size })
    val scope = rememberCoroutineScope()
    val openTab: (MainTab) -> Unit = { tab ->
        if (pager.targetPage != tab.ordinal) {
            scope.launch { pager.animateScrollToPage(tab.ordinal) }
        }
    }
    LaunchedEffect(pager.settledPage) { onTabChange(MainTab.entries[pager.settledPage]) }

    val rootBackdrop = rememberPageBackdrop()
    val material = rememberMaterialBackdropProvider(rootBackdrop)
    val rootPopup = rememberPopupMaterialBlur(rootBackdrop)

    CompositionLocalProvider(LocalPageBackdrop provides rootBackdrop, LocalPopupMaterialBlur provides rootPopup) {
        Box(Modifier.fillMaxSize()) {
            CouiScaffold(
                modifier = Modifier.fillMaxSize(),
                bottomBar = {
                    CompositionLocalProvider(LocalMaterialBackdrop provides material) {
                        FloatingNavigationBar {
                            MainTab.entries.forEach { tab ->
                                FloatingNavigationBarItem(
                                    selected = pager.currentPage == tab.ordinal,
                                    onClick = { openTab(tab) },
                                    icon = when (tab) {
                                        MainTab.HOME -> COUIIcons.Home
                                        MainTab.FEATURES -> COUIIcons.GridView
                                        MainTab.SETTINGS -> COUIIcons.Settings
                                    },
                                    label = stringResource(tab.titleRes),
                                )
                            }
                        }
                    }
                },
            ) { bottomBarPadding ->
                Box(Modifier.fillMaxSize()) {
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxSize()
                            .then(if (rootBackdrop != null) Modifier.layerBackdrop(rootBackdrop) else Modifier),
                    ) { page ->
                        when (MainTab.entries[page]) {
                            MainTab.HOME -> CouiHomeTab(
                                state = state,
                                bottomBarPadding = bottomBarPadding,
                                onGrantMissingScopes = onGrantMissingScopes,
                                onAssistant = onAssistant,
                                onCompanion = onCompanion,
                                onCompanionInfo = { onInfo(DialogKind.COMPANION_INFO) },
                                onRestart = onRestart,
                                onOpenFeatures = { openTab(MainTab.FEATURES) },
                            )
                            MainTab.FEATURES -> CouiFeaturesTab(
                                state = state,
                                bottomBarPadding = bottomBarPadding,
                                onSetting = onSetting,
                                onHeyGoogleInfo = { onInfo(DialogKind.HEY_GOOGLE_INFO) },
                                onLiveCaptionInfo = { onInfo(DialogKind.LIVE_CAPTION_INFO) },
                                onLiveCaptionSettings = onLiveCaptionSettings,
                                onGrantMissingScopes = onGrantMissingScopes,
                                onRestart = onRestart,
                            )
                            MainTab.SETTINGS -> CouiSettingsTab(
                                state = state,
                                bottomBarPadding = bottomBarPadding,
                                onSetting = onSetting,
                                onCompanion = onCompanion,
                                onCompanionInfo = { onInfo(DialogKind.COMPANION_INFO) },
                                onRestart = { onInfo(DialogKind.RESTART) },
                                onUiStyle = onUiStyle,
                                onIconVisibility = onIconVisibility,
                                onAbout = onAbout,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CouiPageScaffold(
    title: String,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    showRestart: Boolean = false,
    restartEnabled: Boolean = false,
    onRestart: () -> Unit = {},
    overlayActive: Boolean = false,
    content: @Composable (PaddingValues, CouiScrollBehavior, Dp) -> Unit,
) {
    val scrollBehavior = COUIScrollBehavior()
    val backdrop = rememberPageBackdrop()
    val scrollOffsetPx = scrollBehavior.glowScrollOffsetPx()
    val scrolled = scrollOffsetPx > 0.5f
    val captureBackdrop = backdrop != null && (scrolled || overlayActive)
    val showGlow = backdrop != null && scrolled
    val popup = LocalPopupMaterialBlur.current ?: rememberPopupMaterialBlur(if (captureBackdrop) backdrop else null)
    val colors = COUITheme.colorScheme
    val barColor = if (showGlow) Color.Transparent else colors.backgroundWithCard
    val restartLabel = stringResource(R.string.action_restart_scopes)
    val backLabel = stringResource(R.string.action_back)
    val glow: (@Composable BoxScope.() -> Unit)? = if (showGlow) {
        {
            TopAppBarGlow(
                backdrop = backdrop,
                scrollOffsetPx = scrollOffsetPx,
                isDark = colors.isDark,
                baseColor = colors.backgroundWithCard,
                enabled = true,
            )
        }
    } else null
    val navIcon: @Composable () -> Unit = {
        if (onBack != null) {
            CouiIconButton(onClick = onBack) {
                CouiIcon(
                    ControlIcons.CouiBack,
                    backLabel,
                    Modifier.size(24.dp),
                    tint = colors.labelPrimary,
                )
            }
        }
    }
    val barActions: @Composable RowScope.() -> Unit = {
        if (showRestart) {
            CouiIconButton(onClick = onRestart, enabled = restartEnabled) {
                val scheme = COUITheme.colorScheme
                CouiIcon(
                    COUIIcons.Refresh,
                    restartLabel,
                    Modifier.size(24.dp),
                    tint = if (restartEnabled) scheme.labelPrimary else scheme.disabledNeutral,
                )
            }
        }
    }
    val windowDpSize = LocalWindowInfo.current.containerDpSize
    val horizontalPadding = COUILayoutGrid.margin(
        windowDpSize.width, windowDpSize.height, COUILayoutGrid.MarginType.Small
    )
    val wide = windowDpSize.width >= 840.dp || (windowDpSize.width >= 600.dp && windowDpSize.height < windowDpSize.width)
    CouiScaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            CompositionLocalProvider(LocalPopupMaterialBlur provides popup) {
                if (wide) {
                    CouiSmallTopAppBar(
                        title = title,
                        subtitle = subtitle,
                        color = barColor,
                        scrollBehavior = scrollBehavior,
                        navigationIcon = navIcon,
                        actions = barActions,
                        glow = glow,
                    )
                } else {
                    CouiTopAppBar(
                        title = title,
                        subtitle = subtitle,
                        color = barColor,
                        scrollBehavior = scrollBehavior,
                        navigationIcon = navIcon,
                        actions = barActions,
                        glow = glow,
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().then(if (captureBackdrop) Modifier.layerBackdrop(backdrop) else Modifier)) {
            CompositionLocalProvider(LocalPageBackdrop provides backdrop, LocalPopupMaterialBlur provides popup) {
                content(padding, scrollBehavior, horizontalPadding)
            }
        }
    }
}

@Composable
internal fun CouiPageList(
    state: LazyListState,
    padding: PaddingValues,
    scrollBehavior: CouiScrollBehavior,
    content: LazyListScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().scrollEndHaptic().overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = padding,
        ) {
            item(key = "top_inset") { Spacer(Modifier.height(12.dp)) }
            content()
            item(key = "bottom_inset") { Spacer(Modifier.height(24.dp)) }
        }
        VerticalScrollBar(
            adapter = rememberScrollBarAdapter(state),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            trackPadding = padding,
        )
    }
}

private fun Modifier.couiCardSpacing(horizontalPadding: Dp): Modifier =
    padding(horizontal = horizontalPadding).padding(bottom = 16.dp)

@Composable
private fun CouiHomeTab(
    state: CoogleState,
    bottomBarPadding: PaddingValues,
    onGrantMissingScopes: (List<String>) -> Unit,
    onAssistant: () -> Unit,
    onCompanion: () -> Unit,
    onCompanionInfo: () -> Unit,
    onRestart: () -> Unit,
    onOpenFeatures: () -> Unit,
) {
    val listState = rememberLazyListState()
    val companionTitle = stringResource(R.string.pref_companion_title)
    CouiPageScaffold(
        title = "Coogle",
        subtitle = stringResource(R.string.app_subtitle),
        showRestart = true,
        restartEnabled = state.controlsEnabled,
        onRestart = onRestart,
    ) { pagePadding, scrollBehavior, horizontalPadding ->
        val canInteract = state.canInteract
        val missingAll = state.allMissingEnabledScopes
        val sys = rememberSystemSummary()
        val assistantIcon = ImageVector.vectorResource(R.drawable.ic_assistant_coui)
        val companionSummary = companionSummaryText(state)
        val featuresSummary = featuresSummaryText(state)

        CouiPageList(listState, pagePadding.withBottomBar(bottomBarPadding), scrollBehavior) {
            item(key = "status") {
                val colors = COUITheme.colorScheme
                val (statusTitle, statusSummary) = statusTexts(state)
                val tint = when (state.connected) {
                    true -> CompleteStateDefaults.SuccessColor
                    false -> CompleteStateDefaults.FailedColor
                    null -> colors.primary
                }
                val statusIcon = ImageVector.vectorResource(when (state.connected) {
                    true -> R.drawable.ic_status_complete
                    false -> R.drawable.ic_status_failed
                    null -> R.drawable.ic_status_waiting
                })
                CouiCard(modifier = Modifier.fillMaxWidth().couiCardSpacing(horizontalPadding)) {
                    BasicComponent(
                        title = statusTitle,
                        summary = statusSummary,
                        startAction = { CouiIcon(statusIcon, null, Modifier.size(24.dp), tint = tint) },
                        endActions = {
                            TagView(
                                text = "API 102",
                                colors = TagViewDefaults.tagViewColors(
                                    containerColor = colors.fillSolid,
                                    contentColor = colors.labelPrimary,
                                ),
                            )
                        },
                        cardListPosition = CardListPosition.Full,
                    )
                }
            }
            if (state.connected == true && missingAll.isNotEmpty()) {
                item(key = "missing_scopes") {
                    TopTips(
                        text = stringResource(R.string.summary_missing_scopes, formatScopeList(missingAll)),
                        actionText = stringResource(R.string.action_grant_scopes),
                        onAction = { if (canInteract) onGrantMissingScopes(missingAll) },
                        modifier = Modifier.couiCardSpacing(horizontalPadding),
                    )
                }
            }
            item(key = "system") {
                CouiCard(modifier = Modifier.fillMaxWidth().couiCardSpacing(horizontalPadding)) {
                    CardListGroup {
                        item { BasicComponent(title = stringResource(R.string.home_system), summary = sys.systemVersion) }
                        item { BasicComponent(title = stringResource(R.string.home_device), summary = sys.device) }
                        item { BasicComponent(title = stringResource(R.string.home_architecture), summary = sys.architecture) }
                    }
                }
            }
            item(key = "overview") {
                CouiCard(modifier = Modifier.fillMaxWidth().couiCardSpacing(horizontalPadding)) {
                    CardListGroup {
                        item {
                            ArrowPreference(
                                title = stringResource(R.string.pref_default_assistant_title),
                                summary = state.assistant ?: stringResource(R.string.assistant_loading),
                                startAction = { CouiRowIcon(assistantIcon) },
                                onClick = onAssistant,
                            )
                        }
                        item {
                            ArrowPreference(
                                title = stringResource(R.string.home_features_overview_title),
                                summary = featuresSummary,
                                startAction = { CouiRowIcon(COUIIcons.GridView) },
                                onClick = onOpenFeatures,
                            )
                        }
                        item {
                            CouiInfoArrowPreference(
                                icon = COUIIcons.Layers,
                                title = companionTitle,
                                summary = companionSummary,
                                enabled = canInteract,
                                onClick = onCompanion,
                                onInfo = onCompanionInfo,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CouiFeaturesTab(
    state: CoogleState,
    bottomBarPadding: PaddingValues,
    onSetting: (String, Boolean) -> Unit,
    onHeyGoogleInfo: () -> Unit,
    onLiveCaptionInfo: () -> Unit,
    onLiveCaptionSettings: () -> Unit,
    onGrantMissingScopes: (List<String>) -> Unit,
    onRestart: () -> Unit,
) {
    val listState = rememberLazyListState()
    CouiPageScaffold(
        title = stringResource(R.string.tab_features),
        showRestart = true,
        restartEnabled = state.controlsEnabled,
        onRestart = onRestart,
    ) { pagePadding, scrollBehavior, horizontalPadding ->
        val canGrant = state.canInteract
        val missingAll = state.allMissingEnabledScopes

        CouiPageList(listState, pagePadding.withBottomBar(bottomBarPadding), scrollBehavior) {
            if (state.connected == true && missingAll.isNotEmpty()) {
                item(key = "features_missing_scopes") {
                    TopTips(
                        text = stringResource(R.string.summary_missing_scopes, formatScopeList(missingAll)),
                        actionText = stringResource(R.string.action_grant_scopes),
                        onAction = { if (canGrant) onGrantMissingScopes(missingAll) },
                        modifier = Modifier.couiCardSpacing(horizontalPadding),
                    )
                }
            }
            couiGroup("group_assistant_search", R.string.group_assistant_search, horizontalPadding) {
                assistantSearchRows(state, onSetting, onHeyGoogleInfo)
            }
            couiGroup("group_lens", R.string.lens_settings_title, horizontalPadding) {
                lensRows(state, onSetting)
            }
            couiGroup("group_other_features", R.string.group_other_features, horizontalPadding) {
                otherFeatureRows(state, onSetting, onLiveCaptionInfo, onLiveCaptionSettings)
            }
        }
    }
}

@Composable
private fun CouiSettingsTab(
    state: CoogleState,
    bottomBarPadding: PaddingValues,
    onSetting: (String, Boolean) -> Unit,
    onCompanion: () -> Unit,
    onCompanionInfo: () -> Unit,
    onRestart: () -> Unit,
    onUiStyle: (UiStyle) -> Unit,
    onIconVisibility: (Boolean) -> Unit,
    onAbout: () -> Unit,
) {
    val listState = rememberLazyListState()
    CouiPageScaffold(
        title = stringResource(R.string.tab_settings),
    ) { pagePadding, scrollBehavior, horizontalPadding ->
        CouiPageList(listState, pagePadding.withBottomBar(bottomBarPadding), scrollBehavior) {
            couiGroup("group_other_settings", R.string.group_other_settings, horizontalPadding) {
                otherSettingsRows(state, onSetting, onCompanion, onCompanionInfo, onRestart)
            }
            couiGroup("group_appearance", R.string.group_appearance, horizontalPadding) {
                appearanceRows(state, onUiStyle, onIconVisibility, onAbout)
            }
        }
    }
}

private fun LazyListScope.couiGroup(
    key: String,
    titleRes: Int?,
    horizontalPadding: Dp,
    build: SettingsGroupBuilder.() -> Unit,
) {
    item(key = key) {
        val rows = SettingsGroupBuilder().apply(build).rows
        Column(Modifier.padding(horizontal = horizontalPadding)) {
            if (titleRes != null) {
                PreferenceCategory(
                    title = stringResource(titleRes),
                    marginStartType = PreferenceCategoryMarginStartType.Small,
                )
            }
            CouiCard(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                CardListGroup {
                    rows.forEachIndexed { index, (rowKey, row) ->
                        item(key = rowKey ?: index) {
                            row(index, rows.size)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialCoogleApp(
    initialTab: MainTab,
    onTabChange: (MainTab) -> Unit,
    state: CoogleState,
    onSetting: (String, Boolean) -> Unit,
    onGrantMissingScopes: (List<String>) -> Unit,
    onAssistant: () -> Unit,
    onLiveCaptionSettings: () -> Unit,
    onIconVisibility: (Boolean) -> Unit,
    onCompanion: () -> Unit,
    onInfo: (DialogKind) -> Unit,
    onAbout: () -> Unit,
    onRestart: () -> Unit,
    onUiStyle: (UiStyle) -> Unit,
) {
    val pager = rememberPagerState(initialPage = initialTab.ordinal, pageCount = { MainTab.entries.size })
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val openTab: (MainTab) -> Unit = { tab ->
        if (pager.targetPage != tab.ordinal) {
            haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
            scope.launch { pager.animateScrollToPage(tab.ordinal) }
        }
    }
    LaunchedEffect(pager.settledPage) { onTabChange(MainTab.entries[pager.settledPage]) }

    val background = MaterialTheme.colorScheme.surfaceContainer
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        containerColor = background,
        bottomBar = {
            val selectedTab = MainTab.entries[pager.currentPage]
            ShortNavigationBar(
                containerColor = background,
                windowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                ),
            ) {
                MainTab.entries.forEach { tab ->
                    val selected = selectedTab == tab
                    val icon = when (tab) {
                        MainTab.HOME -> if (selected) ControlIcons.HomeFilled else ControlIcons.HomeOutlined
                        MainTab.FEATURES -> if (selected) ControlIcons.FeaturesFilled else ControlIcons.FeaturesOutlined
                        MainTab.SETTINGS -> if (selected) ControlIcons.SettingsFilled else ControlIcons.SettingsOutlined
                    }
                    ShortNavigationBarItem(
                        selected = selected,
                        onClick = { openTab(tab) },
                        icon = { Icon(icon, contentDescription = stringResource(tab.titleRes)) },
                        label = { Text(stringResource(tab.titleRes)) },
                    )
                }
            }
        },
    ) { contentPadding ->
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().padding(contentPadding),
        ) { page ->
            val tab = MainTab.entries[page]
            val bar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
            val title = if (tab == MainTab.HOME) "Coogle" else stringResource(tab.titleRes)
            val subtitle = if (tab == MainTab.HOME) stringResource(R.string.app_subtitle) else ""
            val restartLabel = stringResource(R.string.action_restart_scopes)
            Column(Modifier.fillMaxSize().nestedScroll(bar.nestedScrollConnection)) {
                CoogleMaterialTopAppBar(
                    title = title,
                    subtitle = subtitle,
                    containerColor = background,
                    scrollBehavior = bar,
                    actions = {
                        if (tab == MainTab.HOME || tab == MainTab.FEATURES) {
                            IconButton(onClick = onRestart, enabled = state.controlsEnabled) {
                                MaterialControlIcon(ControlIcons.Restart, restartLabel, state.controlsEnabled)
                            }
                        }
                    },
                )
                val bodyModifier = Modifier.weight(1f).fillMaxWidth()
                when (tab) {
                    MainTab.HOME -> MaterialHomeTab(
                        modifier = bodyModifier,
                        state = state,
                        onGrantMissingScopes = onGrantMissingScopes,
                        onAssistant = onAssistant,
                        onCompanion = onCompanion,
                        onCompanionInfo = { onInfo(DialogKind.COMPANION_INFO) },
                        onOpenFeatures = { openTab(MainTab.FEATURES) },
                    )
                    MainTab.FEATURES -> MaterialFeaturesTab(
                        modifier = bodyModifier,
                        state = state,
                        onSetting = onSetting,
                        onHeyGoogleInfo = { onInfo(DialogKind.HEY_GOOGLE_INFO) },
                        onLiveCaptionInfo = { onInfo(DialogKind.LIVE_CAPTION_INFO) },
                        onLiveCaptionSettings = onLiveCaptionSettings,
                        onGrantMissingScopes = onGrantMissingScopes,
                    )
                    MainTab.SETTINGS -> MaterialSettingsTab(
                        modifier = bodyModifier,
                        state = state,
                        onSetting = onSetting,
                        onCompanion = onCompanion,
                        onCompanionInfo = { onInfo(DialogKind.COMPANION_INFO) },
                        onRestart = { onInfo(DialogKind.RESTART) },
                        onUiStyle = onUiStyle,
                        onIconVisibility = onIconVisibility,
                        onAbout = onAbout,
                    )
                }
            }
        }
    }
}

@Composable
private fun MaterialHomeTab(
    modifier: Modifier,
    state: CoogleState,
    onGrantMissingScopes: (List<String>) -> Unit,
    onAssistant: () -> Unit,
    onCompanion: () -> Unit,
    onCompanionInfo: () -> Unit,
    onOpenFeatures: () -> Unit,
) {
    val canInteract = state.canInteract
    val missingAll = state.allMissingEnabledScopes
    val companionSummary = companionSummaryText(state)
    val featuresSummary = featuresSummaryText(state)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val (statusTitle, statusSummary) = statusTexts(state)
        val statusIcon = when (state.connected) {
            true -> ControlIcons.CheckCircle
            false -> ControlIcons.HighlightOff
            null -> ControlIcons.Extension
        }
        val statusColor = when (state.connected) {
            true -> MaterialTheme.colorScheme.secondaryContainer
            false -> MaterialTheme.colorScheme.errorContainer
            null -> MaterialTheme.colorScheme.surfaceContainerHigh
        }
        val statusContentColor = MaterialTheme.colorScheme.contentColorFor(statusColor)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = statusColor,
            contentColor = statusContentColor,
            shape = MaterialTheme.shapes.large,
        ) {
            ListItem(
                leadingContent = { Icon(statusIcon, contentDescription = null) },
                trailingContent = {
                    Box(Modifier.padding(end = 4.dp).background(
                        MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))) {
                        Text("API 102", Modifier.padding(vertical = 2.dp, horizontal = 4.dp),
                            style = MaterialTheme.typography.labelSmallEmphasized,
                            color = MaterialTheme.colorScheme.onPrimary)
                    }
                },
                supportingContent = { Text(statusSummary, style = MaterialTheme.typography.bodyMedium) },
                verticalAlignment = Alignment.CenterVertically,
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = statusContentColor,
                    leadingContentColor = statusContentColor,
                    trailingContentColor = statusContentColor,
                    supportingContentColor = statusContentColor.copy(alpha = 0.7f),
                ),
                elevation = ListItemDefaults.elevation(),
                content = { Text(statusTitle, style = MaterialTheme.typography.titleMediumEmphasized) },
            )
        }

        if (state.connected == true && missingAll.isNotEmpty()) {
            MaterialSettingRow(
                index = 0,
                count = 1,
                icon = ControlIcons.OutlinedExtension,
                title = stringResource(R.string.summary_missing_scopes, formatScopeList(missingAll)),
                summary = stringResource(R.string.action_grant_scopes),
                onClick = { onGrantMissingScopes(missingAll) },
                enabled = canInteract,
            )
        }

        MaterialSystemInfoCard()

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MaterialSettingRow(
                index = 0,
                count = 3,
                icon = ControlIcons.RecordVoiceOver,
                title = stringResource(R.string.pref_default_assistant_title),
                summary = state.assistant ?: stringResource(R.string.assistant_loading),
                onClick = onAssistant,
            )
            MaterialSettingRow(
                index = 1,
                count = 3,
                icon = ControlIcons.DashboardCustomize,
                title = stringResource(R.string.home_features_overview_title),
                summary = featuresSummary,
                onClick = onOpenFeatures,
            )
            MaterialSettingRow(
                index = 2,
                count = 3,
                icon = ControlIcons.OutlinedExtension,
                title = stringResource(R.string.pref_companion_title),
                summary = companionSummary,
                onClick = onCompanion,
                enabled = canInteract,
                onInfo = onCompanionInfo,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun MaterialSystemInfoCard() {
    val sys = rememberSystemSummary()
    val systemInfo = listOf(
        stringResource(R.string.home_system) to sys.systemVersion,
        stringResource(R.string.home_device) to sys.device,
        stringResource(R.string.home_architecture) to sys.architecture,
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceBright,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            systemInfo.forEach { (title, value) ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        value,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MaterialFeaturesTab(
    modifier: Modifier,
    state: CoogleState,
    onSetting: (String, Boolean) -> Unit,
    onHeyGoogleInfo: () -> Unit,
    onLiveCaptionInfo: () -> Unit,
    onLiveCaptionSettings: () -> Unit,
    onGrantMissingScopes: (List<String>) -> Unit,
) {
    val canGrant = state.canInteract
    val missingAll = state.allMissingEnabledScopes

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        if (state.connected == true && missingAll.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            MaterialSettingRow(
                index = 0,
                count = 1,
                icon = ControlIcons.OutlinedExtension,
                title = stringResource(R.string.summary_missing_scopes, formatScopeList(missingAll)),
                summary = stringResource(R.string.action_grant_scopes),
                onClick = { onGrantMissingScopes(missingAll) },
                enabled = canGrant,
            )
        }
        MaterialGroup(stringResource(R.string.group_assistant_search)) {
            assistantSearchRows(state, onSetting, onHeyGoogleInfo)
        }
        MaterialGroup(stringResource(R.string.lens_settings_title)) {
            lensRows(state, onSetting)
        }
        MaterialGroup(stringResource(R.string.group_other_features)) {
            otherFeatureRows(state, onSetting, onLiveCaptionInfo, onLiveCaptionSettings)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun MaterialSettingsTab(
    modifier: Modifier,
    state: CoogleState,
    onSetting: (String, Boolean) -> Unit,
    onCompanion: () -> Unit,
    onCompanionInfo: () -> Unit,
    onRestart: () -> Unit,
    onUiStyle: (UiStyle) -> Unit,
    onIconVisibility: (Boolean) -> Unit,
    onAbout: () -> Unit,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        MaterialGroup(stringResource(R.string.group_other_settings)) {
            otherSettingsRows(state, onSetting, onCompanion, onCompanionInfo, onRestart)
        }
        MaterialGroup(stringResource(R.string.group_appearance)) {
            appearanceRows(state, onUiStyle, onIconVisibility, onAbout)
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun SettingsGroupBuilder.assistantSearchRows(
    state: CoogleState,
    onSetting: (String, Boolean) -> Unit,
    onHeyGoogleInfo: () -> Unit,
) {
    item(FeaturePolicy.HEY_GOOGLE) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) COUIIcons.Mic else ControlIcons.Mic
        FeatureToggle(index, count, FeaturePolicy.HEY_GOOGLE, icon,
            "Hey Google", stringResource(state.heySummaryRes),
            state, onSetting, onHeyGoogleInfo)
    }
    item(FeaturePolicy.NAVIGATION) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) ImageVector.vectorResource(R.drawable.ic_navigation_coui) else ControlIcons.TouchApp
        FeatureToggle(index, count, FeaturePolicy.NAVIGATION, icon,
            stringResource(R.string.pref_navigation_title), stringResource(R.string.pref_navigation_summary),
            state, onSetting)
    }
    item(FeaturePolicy.SEARCH_BAR) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) COUIIcons.Search else ControlIcons.Search
        FeatureToggle(index, count, FeaturePolicy.SEARCH_BAR, icon,
            stringResource(R.string.pref_search_bar_title), stringResource(R.string.pref_search_bar_summary),
            state, onSetting)
    }
}

private fun SettingsGroupBuilder.lensRows(
    state: CoogleState,
    onSetting: (String, Boolean) -> Unit,
) {
    item(FeaturePolicy.LENS) { index, count ->
        FeatureToggle(index, count, FeaturePolicy.LENS, ImageVector.vectorResource(R.drawable.lens_talk),
            stringResource(R.string.pref_lens_talk_title), stringResource(R.string.pref_lens_talk_summary),
            state, onSetting)
    }
    item(FeaturePolicy.ACTION_BUTTON_LENS) { index, count ->
        FeatureToggle(index, count, FeaturePolicy.ACTION_BUTTON_LENS, ControlIcons.ActionButton,
            stringResource(R.string.pref_action_lens_title), stringResource(R.string.pref_action_lens_summary),
            state, onSetting)
    }
    item(FeaturePolicy.GALLERY_LENS) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) COUIIcons.Photos else ControlIcons.PhotoLibrary
        FeatureToggle(index, count, FeaturePolicy.GALLERY_LENS, icon,
            stringResource(R.string.pref_gallery_lens_title), stringResource(R.string.pref_gallery_lens_summary),
            state, onSetting)
    }
}

private fun SettingsGroupBuilder.otherFeatureRows(
    state: CoogleState,
    onSetting: (String, Boolean) -> Unit,
    onLiveCaptionInfo: () -> Unit,
    onLiveCaptionSettings: () -> Unit,
) {
    item(FeaturePolicy.WALLET) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) ImageVector.vectorResource(R.drawable.ic_wallet_coui) else ControlIcons.AccountBalanceWallet
        FeatureToggle(index, count, FeaturePolicy.WALLET, icon,
            stringResource(R.string.pref_wallet_title), stringResource(R.string.pref_wallet_summary),
            state, onSetting)
    }
    item(FeaturePolicy.ANDROID_AUTO) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) ImageVector.vectorResource(R.drawable.ic_auto_coui) else ControlIcons.DirectionsCar
        FeatureToggle(index, count, FeaturePolicy.ANDROID_AUTO, icon,
            stringResource(R.string.pref_android_auto_title), stringResource(state.autoSummaryRes),
            state, onSetting)
    }
    item(FeaturePolicy.LIVE_CAPTION) { index, count ->
        LiveCaptionFeatureRow(index, count, state, onSetting, onLiveCaptionInfo, onLiveCaptionSettings)
    }
    item(FeaturePolicy.QUICK_ENTRIES) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) COUIIcons.GridView else ControlIcons.DashboardCustomize
        FeatureToggle(index, count, FeaturePolicy.QUICK_ENTRIES, icon,
            stringResource(R.string.pref_quick_entries_title), stringResource(R.string.pref_quick_entries_summary),
            state, onSetting)
    }
}

private fun SettingsGroupBuilder.otherSettingsRows(
    state: CoogleState,
    onSetting: (String, Boolean) -> Unit,
    onCompanion: () -> Unit,
    onCompanionInfo: () -> Unit,
    onRestart: () -> Unit,
) {
    val available = state.controlsEnabled
    item(FeaturePolicy.GMS) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) COUIIcons.Unlock else ControlIcons.LockOpen
        FeatureToggle(index, count, FeaturePolicy.GMS, icon,
            stringResource(R.string.pref_gms_title), stringResource(R.string.pref_gms_summary),
            state, onSetting)
    }
    item(FeaturePolicy.GOOGLE_ENTRY) { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) COUIIcons.Settings else ControlIcons.SettingsSuggest
        FeatureToggle(index, count, FeaturePolicy.GOOGLE_ENTRY, icon,
            stringResource(R.string.pref_google_entry_title), stringResource(R.string.pref_google_entry_summary),
            state, onSetting)
    }
    item("companion_manage") { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) COUIIcons.Layers else ControlIcons.OutlinedExtension
        SettingRow(index, count, icon,
            stringResource(R.string.pref_companion_title),
            companionSummaryText(state),
            enabled = available,
            onClick = onCompanion,
            onInfo = onCompanionInfo)
    }
    item("restart_scopes") { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) COUIIcons.Refresh else ControlIcons.Restart
        SettingRow(index, count, icon,
            stringResource(R.string.action_restart_scopes),
            stringResource(R.string.pref_restart_scopes_summary),
            enabled = available,
            onClick = onRestart)
    }
}

private fun SettingsGroupBuilder.appearanceRows(
    state: CoogleState,
    onUiStyle: (UiStyle) -> Unit,
    onIconVisibility: (Boolean) -> Unit,
    onAbout: () -> Unit,
) {
    item("ui_style") { index, count ->
        UiStyleRow(index, count, onUiStyle)
    }
    item("hide_icon") { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) COUIIcons.Hide else ControlIcons.VisibilityOff
        ToggleRow(index, count, icon,
            stringResource(R.string.pref_hide_icon_title),
            stringResource(R.string.pref_hide_icon_summary),
            state.iconHidden, true, onIconVisibility)
    }
    item("about") { index, count ->
        val icon = if (LocalUiStyle.current == UiStyle.COUI) COUIIcons.Info else ControlIcons.Info
        SettingRow(index, count, icon,
            stringResource(R.string.pref_about_title),
            "zopulus · ${BuildConfig.VERSION_NAME}", onClick = onAbout)
    }
}

@Composable
private fun statusTexts(state: CoogleState): Pair<String, String> {
    val title = stringResource(when (state.connected) {
        true -> R.string.status_active
        false -> if (state.readFailed) R.string.status_read_failed else R.string.status_inactive
        null -> R.string.status_connecting
    })
    val summary = when {
        state.readFailed -> stringResource(R.string.status_read_retry)
        state.connected == false -> stringResource(R.string.status_inactive_hint)
        else -> stringResource(R.string.status_version, BuildConfig.VERSION_NAME)
    }
    return title to summary
}

@Composable
private fun featuresSummaryText(state: CoogleState): String =
    if (state.features.isEmpty()) stringResource(R.string.a11y_state_loading)
    else stringResource(R.string.home_features_overview_summary, state.enabledFeatureCount, state.totalFeatureCount)

@Composable
internal fun companionSummaryText(state: CoogleState): String = when {
    state.companionChecking -> stringResource(R.string.companion_checking)
    state.companionError.isNotEmpty() -> stringResource(R.string.companion_check_failed, state.companionError)
    else -> stringResource(state.companion.summaryRes)
}

@Composable
private fun LiveCaptionFeatureRow(
    index: Int,
    count: Int,
    state: CoogleState,
    onSetting: (String, Boolean) -> Unit,
    onInfo: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val key = FeaturePolicy.LIVE_CAPTION
    val title = stringResource(R.string.pref_live_caption_title)
    val missing = state.missingScopesFor(key)
    val summary = if (missing.isEmpty()) stringResource(state.captionSummaryRes)
        else stringResource(R.string.summary_missing_scopes, formatScopeList(missing))
    val settingsTitle = stringResource(R.string.pref_live_caption_settings_entry)
    val pending = state.pendingChanges[key]
    val checked = pending ?: state.features[key]
    val saving = pending != null
    val canChange = state.canChangeFeature(key, checked != true)
    val entryEnabled = !state.busy && !state.restarting

    if (LocalUiStyle.current == UiStyle.COUI) {
        val colors = COUITheme.colorScheme
        val layoutDirection = LocalLayoutDirection.current
        val insideMargin = BasicComponentDefaults.InsideMargin
        val startInset = insideMargin.calculateStartPadding(layoutDirection) + 24.dp + BasicComponentDefaults.StartActionSpacing
        val endInset = insideMargin.calculateEndPadding(layoutDirection)
        Column(Modifier.fillMaxWidth()) {
            ToggleRow(
                index = index,
                count = count,
                icon = ImageVector.vectorResource(R.drawable.ic_caption_coui),
                title = title,
                summary = summary,
                checked = checked,
                enabled = canChange,
                onChange = { onSetting(key, it) },
                saving = saving,
                onInfo = onInfo,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startInset, end = endInset, bottom = 14.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.fillSolid)
                    .clickable(enabled = entryEnabled, role = Role.Button, onClick = onOpenSettings)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CouiText(
                    text = settingsTitle,
                    modifier = Modifier.weight(1f),
                    fontSize = 13.5.sp,
                    color = if (entryEnabled) colors.labelPrimary else colors.disabledNeutral,
                )
                CouiIcon(
                    ControlIcons.CouiChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = if (entryEnabled) colors.labelTertiary else colors.disabledNeutral,
                )
            }
        }
        return
    }

    val cardShape = ListItemDefaults.segmentedShapes(index, count).let {
        if (count == 1) it.copy(shape = MaterialTheme.shapes.large) else it
    }.shape

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column {
            ToggleRow(
                index = index,
                count = count,
                icon = ControlIcons.ClosedCaption,
                title = title,
                summary = summary,
                checked = checked,
                enabled = canChange,
                onChange = { onSetting(key, it) },
                saving = saving,
                onInfo = onInfo,
            )
            Surface(
                modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                enabled = entryEnabled,
                onClick = onOpenSettings,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = settingsTitle,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (entryEnabled) 1f else 0.38f),
                    )
                    Icon(
                        ControlIcons.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (entryEnabled) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureToggle(index: Int, count: Int, key: String, icon: ImageVector, title: String, summary: String,
    state: CoogleState, onSetting: (String, Boolean) -> Unit, onInfo: (() -> Unit)? = null) {
    val pending = state.pendingChanges[key]
    val checked = pending ?: state.features[key]
    val missing = state.missingScopesFor(key)
    val text = if (missing.isEmpty()) summary else stringResource(R.string.summary_missing_scopes, formatScopeList(missing))
    ToggleRow(index, count, icon, title, text, checked, state.canChangeFeature(key, checked != true),
        { onSetting(key, it) }, pending != null, onInfo)
}

@Composable
internal fun formatScopeList(packages: List<String>): String {
    val separator = stringResource(R.string.scope_list_separator)
    return packages.map { pkg ->
        when (pkg) {
            "system" -> stringResource(R.string.scope_name_system)
            "com.android.systemui" -> stringResource(R.string.scope_name_systemui)
            "com.android.launcher" -> stringResource(R.string.scope_name_launcher)
            "com.android.settings" -> stringResource(R.string.scope_name_settings)
            "com.google.android.googlequicksearchbox" -> "Google"
            "com.coloros.gallery3d" -> stringResource(R.string.scope_name_gallery)
            "com.oplus.camera" -> stringResource(R.string.scope_name_camera)
            "com.oplus.gesture" -> stringResource(R.string.scope_name_gesture)
            "com.oplus.wirelesssettings" -> stringResource(R.string.scope_name_wirelesssettings)
            "com.oplus.wallpapers" -> stringResource(R.string.scope_name_wallpapers)
            "com.google.android.apps.walletnfcrel" -> stringResource(R.string.pref_wallet_title)
            else -> pkg
        }
    }.joinToString(separator)
}

@Composable
internal fun CoogleMaterialTopAppBar(
    title: String,
    subtitle: String = "",
    containerColor: Color,
    scrollBehavior: TopAppBarScrollBehavior,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    TwoRowsTopAppBar(
        title = { expanded ->
            Text(
                title,
                style = if (expanded) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleLarge,
            )
        },
        subtitle = if (subtitle.isEmpty()) null else { expanded ->
            if (expanded) Text(subtitle, style = MaterialTheme.typography.titleMedium)
        },
        navigationIcon = navigationIcon,
        actions = actions,
        collapsedHeight = TopAppBarDefaults.LargeAppBarCollapsedHeight,
        expandedHeight = if (subtitle.isNotEmpty())
            TopAppBarDefaults.LargeFlexibleAppBarWithSubtitleExpandedHeight
        else TopAppBarDefaults.LargeAppBarExpandedHeight,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = containerColor,
            scrolledContainerColor = containerColor,
        ),
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        scrollBehavior = scrollBehavior,
    )
}

@Composable
internal fun MaterialControlIcon(vector: ImageVector, description: String? = null, enabled: Boolean = true) {
    Icon(vector, contentDescription = description, modifier = Modifier.size(24.dp),
        tint = MaterialTheme.colorScheme.secondary.copy(alpha = if (enabled) 1f else 0.38f))
}

internal class SettingsGroupBuilder {
    val rows = ArrayList<Pair<Any?, @Composable (Int, Int) -> Unit>>()
    fun item(key: Any? = null, content: @Composable (index: Int, count: Int) -> Unit) {
        rows += key to content
    }
}

@Composable
internal fun MaterialGroup(title: String?, build: SettingsGroupBuilder.() -> Unit) {
    val rows = SettingsGroupBuilder().apply(build).rows
    Column(Modifier.padding(top = 20.dp)) {
        if (title != null) Text(title, Modifier.padding(start = 16.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEachIndexed { index, (_, row) ->
                row(index, rows.size)
            }
        }
    }
}

@Composable
private fun Modifier.interceptInfoTap(label: String, onClick: () -> Unit): Modifier {
    val currentOnClick by rememberUpdatedState(onClick)
    return this
        .semantics(mergeDescendants = true) {
            contentDescription = label
            role = Role.Button
            this.onClick { currentOnClick(); true }
        }
        .pointerInput(Unit) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                down.consume()
                val pointerId = down.id
                val startPos = down.position
                var tapped = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                    if (!change.pressed) {
                        change.consume()
                        tapped = true
                        break
                    }
                    if ((change.position - startPos).getDistance() > slop) {
                        break
                    }
                    change.consume()
                }
                if (tapped) currentOnClick()
            }
        }
}

@Composable
private fun CouiTitleInfoIcon(topicTitle: String, onClick: () -> Unit) {
    val label = stringResource(R.string.action_view_info, topicTitle)
    Box(
        modifier = Modifier
            .width(34.dp)
            .height(22.dp)
            .interceptInfoTap(label, onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        CouiIcon(
            COUIIcons.Info,
            contentDescription = null,
            modifier = Modifier.padding(start = 5.dp).size(16.5.dp),
            tint = COUITheme.colorScheme.labelSecondary,
        )
    }
}

@Composable
private fun MaterialTitleInfoIcon(topicTitle: String, onClick: () -> Unit) {
    val label = stringResource(R.string.action_view_info, topicTitle)
    Box(
        modifier = Modifier
            .width(34.dp)
            .height(22.dp)
            .interceptInfoTap(label, onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Icon(
            ControlIcons.OutlinedInfo,
            contentDescription = null,
            modifier = Modifier.padding(start = 5.dp).size(17.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CouiInfoArrowPreference(
    icon: ImageVector,
    title: String,
    summary: String,
    enabled: Boolean,
    onClick: () -> Unit,
    onInfo: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    BasicComponent(
        startAction = { CouiRowIcon(icon, enabled) },
        endActions = {
            CouiIcon(
                ControlIcons.CouiChevronRight,
                contentDescription = null,
                modifier = Modifier.offset(x = 2.dp).size(16.dp),
                tint = if (enabled) colors.labelTertiary else colors.disabledNeutral,
            )
        },
        enabled = enabled,
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CouiText(
                text = title,
                fontSize = 16.sp,
                color = if (enabled) colors.labelPrimary else colors.disabledNeutral,
            )
            CouiTitleInfoIcon(title, onInfo)
        }
        CouiText(
            text = summary,
            fontSize = 13.5.sp,
            color = if (enabled) colors.labelSecondary else colors.disabledNeutral,
        )
    }
}

@Composable
private fun SettingRow(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    summary: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onInfo: (() -> Unit)? = null,
) {
    if (LocalUiStyle.current == UiStyle.COUI) {
        if (onInfo != null) {
            CouiInfoArrowPreference(icon, title, summary, enabled, onClick, onInfo)
        } else {
            ArrowPreference(
                title = title, summary = summary,
                startAction = { CouiRowIcon(icon, enabled) },
                enabled = enabled,
                onClick = onClick
            )
        }
    } else {
        MaterialSettingRow(index, count, icon, title, summary, onClick, enabled = enabled, onInfo = onInfo)
    }
}

@Composable
internal fun MaterialSettingRow(index: Int, count: Int, icon: ImageVector, title: String, summary: String?,
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    onInfo: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = { Icon(ControlIcons.KeyboardArrowRight, null) }) {
    SegmentedListItem(
        modifier = modifier.fillMaxWidth(),
        shapes = ListItemDefaults.segmentedShapes(index, count).let {
            if (count == 1) it.copy(shape = MaterialTheme.shapes.large) else it
        },
        colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceBright,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceBright,
            supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        enabled = enabled,
        onClick = onClick,
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Icon(icon, null, Modifier.size(24.dp), tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)) },
        trailingContent = trailing,
        supportingContent = summary?.let { text -> { Text(text) } },
        content = {
            if (onInfo == null) {
                Text(title)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title)
                    MaterialTitleInfoIcon(title, onInfo)
                }
            }
        }
    )
}

@Composable
internal fun CouiRowIcon(icon: ImageVector, enabled: Boolean = true) {
    val colors = COUITheme.colorScheme
    CouiIcon(icon, null, Modifier.size(24.dp), tint = if (enabled) colors.primary else colors.disabledNeutral)
}

@Composable
internal fun ToggleRow(index: Int, count: Int, icon: ImageVector, title: String, summary: String?,
    checked: Boolean?, enabled: Boolean, onChange: (Boolean) -> Unit, saving: Boolean = false,
    onInfo: (() -> Unit)? = null) {
    val stateLabel = stringResource(if (saving) R.string.a11y_state_saving else when (checked) {
        true -> R.string.a11y_state_on
        false -> R.string.a11y_state_off
        null -> R.string.a11y_state_loading
    })
    val combinedDescription = if (summary != null) {
        stringResource(R.string.a11y_title_summary, title, summary)
    } else {
        title
    }
    val toggleEnabled = enabled && checked != null
    val change: (Boolean) -> Unit = { if (toggleEnabled && !saving) onChange(it) }
    val toggle = { change(checked != true) }
    val switchState: SemanticsPropertyReceiver.() -> Unit = {
        role = Role.Switch
        if (saving || !toggleEnabled) disabled()
        if (checked != null) toggleableState = ToggleableState(checked)
        stateDescription = stateLabel
    }
    if (LocalUiStyle.current == UiStyle.COUI) {
        if (onInfo == null) {
            SwitchPreference(
                checked = checked ?: false,
                onCheckedChange = change,
                modifier = Modifier.clearAndSetSemantics {
                    switchState()
                    contentDescription = combinedDescription
                    if (toggleEnabled && !saving) onClick { toggle(); true }
                },
                title = title,
                summary = summary,
                startAction = { CouiRowIcon(icon, toggleEnabled) },
                enabled = toggleEnabled,
            )
        } else {
            val colors = COUITheme.colorScheme
            BasicComponent(
                modifier = Modifier.semantics {
                    switchState()
                    contentDescription = combinedDescription
                    if (toggleEnabled && !saving) onClick { toggle(); true }
                },
                startAction = { CouiRowIcon(icon, toggleEnabled) },
                endActions = {
                    CouiSwitch(
                        checked = checked ?: false,
                        onCheckedChange = change,
                        enabled = toggleEnabled,
                    )
                },
                enabled = toggleEnabled,
                onClick = toggle,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CouiText(
                        text = title,
                        fontSize = 16.sp,
                        color = if (toggleEnabled) colors.labelPrimary else colors.disabledNeutral,
                    )
                    CouiTitleInfoIcon(title, onInfo)
                }
                if (summary != null) {
                    CouiText(
                        text = summary,
                        fontSize = 13.5.sp,
                        color = if (toggleEnabled) colors.labelSecondary else colors.disabledNeutral,
                    )
                }
            }
        }
        return
    }
    MaterialSettingRow(index, count, icon, title, summary, toggle, Modifier.semantics(properties = switchState), toggleEnabled, onInfo = onInfo) {
        if (checked == null) {
            Box(Modifier.size(width = 52.dp, height = 32.dp).background(
                MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(16.dp)))
            return@MaterialSettingRow
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = toggleEnabled,
            thumbContent = if (checked || enabled) {
                { Icon(if (checked) ControlIcons.Check else ControlIcons.Close, null, Modifier.size(SwitchDefaults.IconSize)) }
            } else null,
            colors = SwitchDefaults.colors(
                checkedIconColor = MaterialTheme.colorScheme.primary,
                uncheckedIconColor = MaterialTheme.colorScheme.surfaceContainerHighest)
        )
    }
}
