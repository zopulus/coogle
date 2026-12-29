@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package io.github.zopulus.coogle.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider as MaterialDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card as CouiCard
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.HorizontalDivider as CouiDivider
import io.github.suqi8.coui.kmp.basic.Text as CouiText
import io.github.suqi8.coui.kmp.basic.TextButton as CouiTextButton
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.PreferenceCategoryMarginStartType
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.zopulus.coogle.AppUpdateChecker
import io.github.zopulus.coogle.AppUpdateInfo
import io.github.zopulus.coogle.BuildConfig
import io.github.zopulus.coogle.R
import kotlin.math.roundToInt

internal enum class SubPage(val depth: Int, val parent: SubPage?) {
    NONE(0, null),
    PRIVACY(1, NONE),
    ABOUT(1, NONE),
    OPEN_SOURCE(2, ABOUT),
}

private const val GITHUB_REPO_URL = AppUpdateChecker.GITHUB_REPO_URL
private const val AFDIAN_SPONSOR_URL = "https://afdian.com/a/zopulus/plan"

private const val GPL_V3_NOTICE_TEXT = """GNU General Public License v3.0

Copyright (C) 2026 zopulus

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.

You should have received a copy of the GNU General Public License along with this program. If not, see <https://www.gnu.org/licenses/>."""

private data class OpenSourceEntry(
    val name: String,
    val license: String,
    val author: String,
    val url: String,
    @StringRes val detailsRes: Int,
) {
    val displayUrl: String get() = url.removePrefix("https://")
}

private sealed interface LicenseDialog {
    data object Project : LicenseDialog
    data class Dependency(val entry: OpenSourceEntry) : LicenseDialog
}

private val OpenSourceEntries = listOf(
    OpenSourceEntry("libxposed", "Apache-2.0", "LSPosed", "https://github.com/libxposed", R.string.oss_desc_libxposed),
    OpenSourceEntry("COUI KMP", "Apache-2.0", "suqi8", "https://github.com/suqi8/coui", R.string.oss_desc_coui),
    OpenSourceEntry("DexKit", "Apache-2.0", "LuckyPray", "https://github.com/LuckyPray/DexKit", R.string.oss_desc_dexkit),
    OpenSourceEntry("AndroidX & Compose", "Apache-2.0", "Google / AOSP", "https://developer.android.com/jetpack", R.string.oss_desc_jetpack),
    OpenSourceEntry("ONextBox", "GPL-3.0", "MiToverG422", "https://github.com/MiToverG422/ONextBox", R.string.oss_desc_onextbox),
    OpenSourceEntry("KernelSU", "GPL-3.0", "tiann", "https://github.com/tiann/KernelSU", R.string.oss_desc_kernelsu),
    OpenSourceEntry("LuckyTool", "GPL-3.0", "luckyzyx", "https://github.com/luckyzyx/LuckyTool", R.string.oss_desc_luckytool),
    OpenSourceEntry("Lucide Icons", "ISC", "Lucide Contributors", "https://github.com/lucide-icons/lucide", R.string.oss_desc_lucide),
)

@Immutable
private class AdaptiveMaskShape(private val unitPath: Path) : Shape {
    private var cachedSize: Size = Size.Unspecified
    private var cachedOutline: Outline? = null

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val existing = cachedOutline
        if (existing != null && cachedSize == size) return existing
        val scaled = Path()
        val matrix = Matrix().apply {
            setScale(size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
        }
        unitPath.transform(matrix, scaled)
        return Outline.Generic(scaled.asComposePath()).also {
            cachedSize = size
            cachedOutline = it
        }
    }
}

private data class AppIconVisual(val bitmap: ImageBitmap?, val shape: Shape)

@Volatile
private var cachedAppIconVisual: AppIconVisual? = null

private fun loadAppIconVisual(context: Context): AppIconVisual {
    var shape: Shape = RoundedCornerShape(percent = 26)
    val bitmap = runCatching {
        val drawable = context.packageManager.getApplicationIcon(context.packageName)
        val sz = 240
        val bmp = createBitmap(sz, sz)
        val canvas = Canvas(bmp)
        if (drawable is AdaptiveIconDrawable) {
            drawable.setBounds(0, 0, sz, sz)
            drawable.iconMask?.let { rawMask ->
                val bounds = RectF()
                rawMask.computeBounds(bounds, true)
                if (bounds.width() > 1f && bounds.height() > 1f) {
                    val unit = Path()
                    Matrix().apply {
                        postTranslate(-bounds.left, -bounds.top)
                        postScale(1f / bounds.width(), 1f / bounds.height())
                    }.let { rawMask.transform(it, unit) }
                    shape = AdaptiveMaskShape(unit)
                }
            }
            val inset = (sz * 0.25f).roundToInt()
            drawable.background?.apply {
                setBounds(-inset, -inset, sz + inset, sz + inset)
                draw(canvas)
            }
            drawable.foreground?.apply {
                setBounds(-inset, -inset, sz + inset, sz + inset)
                draw(canvas)
            }
        } else {
            drawable.setBounds(0, 0, sz, sz)
            drawable.draw(canvas)
        }
        bmp.asImageBitmap()
    }.getOrNull()
    return AppIconVisual(bitmap, shape)
}

@Composable
private fun rememberAppIconVisual(): AppIconVisual {
    cachedAppIconVisual?.let { return it }
    val context = LocalContext.current
    return remember(context) {
        cachedAppIconVisual ?: loadAppIconVisual(context).also { cachedAppIconVisual = it }
    }
}

private fun afdianColors(isDark: Boolean): Pair<Color, Color> =
    (if (isDark) Color(0xFFB392F8) else Color(0xFF946CE6)) to
        Color(0xFF946CE6).copy(alpha = if (isDark) 0.22f else 0.12f)

@Composable
private fun AppIconBadge(visual: AppIconVisual, backgroundColor: Color) {
    Box(
        modifier = Modifier
            .size(68.dp)
            .clip(visual.shape)
            .background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        visual.bitmap?.let { bmp ->
            Image(bitmap = bmp, contentDescription = null, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun SponsorIconTile(
    shape: Shape,
    backgroundColor: Color,
    iconRes: Int,
    contentDescription: String,
    iconTint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(50.dp)
            .clip(shape)
            .background(backgroundColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(iconTint),
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
internal fun AboutPage(
    checkingUpdate: Boolean,
    autoCheckUpdate: Boolean,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
    onAutoCheckUpdateChange: (Boolean) -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    if (LocalUiStyle.current == UiStyle.COUI) {
        CouiAboutPage(
            checkingUpdate = checkingUpdate,
            autoCheckUpdate = autoCheckUpdate,
            onBack = onBack,
            onCheckUpdate = onCheckUpdate,
            onAutoCheckUpdateChange = onAutoCheckUpdateChange,
            onOpenLicenses = onOpenLicenses,
            onOpenUrl = onOpenUrl,
        )
    } else {
        MaterialAboutPage(
            checkingUpdate = checkingUpdate,
            autoCheckUpdate = autoCheckUpdate,
            onBack = onBack,
            onCheckUpdate = onCheckUpdate,
            onAutoCheckUpdateChange = onAutoCheckUpdateChange,
            onOpenLicenses = onOpenLicenses,
            onOpenUrl = onOpenUrl,
        )
    }
}

@Composable
internal fun OpenSourcePage(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDialogOpenChange: (Boolean) -> Unit,
) {
    if (LocalUiStyle.current == UiStyle.COUI) {
        CouiOpenSourcePage(onBack = onBack, onOpenUrl = onOpenUrl, onDialogOpenChange = onDialogOpenChange)
    } else {
        MaterialOpenSourcePage(onBack = onBack, onOpenUrl = onOpenUrl, onDialogOpenChange = onDialogOpenChange)
    }
}

@Composable
private fun CouiAboutPage(
    checkingUpdate: Boolean,
    autoCheckUpdate: Boolean,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
    onAutoCheckUpdateChange: (Boolean) -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val colors = COUITheme.colorScheme
    val visual = rememberAppIconVisual()
    val (afdianAccent, afdianBadgeBg) = afdianColors(colors.isDark)
    val openGitHub = { onOpenUrl(GITHUB_REPO_URL) }
    val openAfdian = { onOpenUrl(AFDIAN_SPONSOR_URL) }

    CouiPageScaffold(
        title = stringResource(R.string.about_page_title),
        onBack = onBack,
    ) { pagePadding, scrollBehavior, horizontalPadding ->
        CouiPageList(listState, pagePadding, scrollBehavior) {
            item(key = "about_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AppIconBadge(visual, colors.card)
                    Spacer(Modifier.height(12.dp))
                    CouiText("Coogle", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = colors.labelPrimary)
                    Spacer(Modifier.height(4.dp))
                    CouiText(
                        text = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                        fontSize = 13.5.sp,
                        color = colors.labelSecondary,
                    )
                }
            }

            item(key = "about_sponsor") {
                Column(Modifier.padding(horizontal = horizontalPadding)) {
                    PreferenceCategory(
                        title = stringResource(R.string.about_group_sponsor),
                        marginStartType = PreferenceCategoryMarginStartType.Small,
                    )
                    CouiCard(
                        insideMargin = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    ) {
                        CouiText(
                            text = stringResource(R.string.about_sponsor_summary),
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            color = colors.labelSecondary,
                        )
                        Spacer(Modifier.height(14.dp))
                        CouiDivider()
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                SponsorIconTile(
                                    shape = visual.shape,
                                    backgroundColor = colors.secondaryContainer,
                                    iconRes = R.drawable.ic_github,
                                    contentDescription = "GitHub",
                                    iconTint = colors.labelPrimary,
                                    onClick = openGitHub,
                                )
                                Spacer(Modifier.height(8.dp))
                                CouiText("GitHub", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.labelPrimary)
                                Spacer(Modifier.height(10.dp))
                                CouiTextButton(
                                    text = stringResource(R.string.about_repo_button),
                                    onClick = openGitHub,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val afdianName = stringResource(R.string.about_afdian_name)
                                SponsorIconTile(
                                    shape = visual.shape,
                                    backgroundColor = afdianBadgeBg,
                                    iconRes = R.drawable.ic_afdian,
                                    contentDescription = afdianName,
                                    iconTint = afdianAccent,
                                    onClick = openAfdian,
                                )
                                Spacer(Modifier.height(8.dp))
                                CouiText(afdianName, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.labelPrimary)
                                Spacer(Modifier.height(10.dp))
                                CouiTextButton(
                                    text = stringResource(R.string.about_sponsor_button),
                                    colors = ButtonDefaults.textButtonColorsPrimary(),
                                    onClick = openAfdian,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "about_version_license") {
                Column(Modifier.padding(horizontal = horizontalPadding)) {
                    PreferenceCategory(
                        title = stringResource(R.string.about_group_version_license),
                        marginStartType = PreferenceCategoryMarginStartType.Small,
                    )
                    CouiCard(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                        CardListGroup {
                            item {
                                ArrowPreference(
                                    title = stringResource(R.string.about_check_updates),
                                    enabled = !checkingUpdate,
                                    endActions = {
                                        CouiTrailingLabel(
                                            if (checkingUpdate) stringResource(R.string.about_checking_updates)
                                            else BuildConfig.VERSION_NAME
                                        )
                                    },
                                    onClick = onCheckUpdate,
                                )
                            }
                            item {
                                SwitchPreference(
                                    title = stringResource(R.string.about_auto_check_updates),
                                    checked = autoCheckUpdate,
                                    onCheckedChange = onAutoCheckUpdateChange,
                                )
                            }
                            item {
                                ArrowPreference(
                                    title = stringResource(R.string.about_open_source_title),
                                    summary = stringResource(R.string.about_open_source_summary),
                                    onClick = onOpenLicenses,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CouiOpenSourcePage(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDialogOpenChange: (Boolean) -> Unit,
) {
    val listState = rememberLazyListState()
    val colors = COUITheme.colorScheme
    var dialog by remember { mutableStateOf<LicenseDialog?>(null) }
    var dialogClosing by remember { mutableStateOf(false) }
    val currentOnDialogOpenChange by rememberUpdatedState(onDialogOpenChange)
    val overlayActive = dialog != null || dialogClosing
    LaunchedEffect(overlayActive) { currentOnDialogOpenChange(overlayActive) }
    DisposableEffect(Unit) { onDispose { currentOnDialogOpenChange(false) } }

    CouiPageScaffold(
        title = stringResource(R.string.about_open_source_title),
        onBack = onBack,
        overlayActive = overlayActive,
    ) { pagePadding, scrollBehavior, horizontalPadding ->
        CouiPageList(listState, pagePadding, scrollBehavior) {
            item(key = "oss_project") {
                Column(Modifier.padding(horizontal = horizontalPadding)) {
                    PreferenceCategory(
                        title = stringResource(R.string.oss_group_project),
                        marginStartType = PreferenceCategoryMarginStartType.Small,
                    )
                    CouiCard(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                        CardListGroup {
                            item {
                                ArrowPreference(
                                    title = "Coogle",
                                    summary = stringResource(R.string.oss_project_summary),
                                    endActions = { CouiTrailingLabel("GPL-3.0") },
                                    onClick = { dialog = LicenseDialog.Project },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "oss_third_party") {
                Column(Modifier.padding(horizontal = horizontalPadding)) {
                    PreferenceCategory(
                        title = stringResource(R.string.oss_group_third_party),
                        marginStartType = PreferenceCategoryMarginStartType.Small,
                    )
                    CouiCard(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                        CardListGroup {
                            OpenSourceEntries.forEach { dep ->
                                item(key = dep.name) {
                                    ArrowPreference(
                                        title = dep.name,
                                        summary = "${dep.author} · ${dep.displayUrl}",
                                        endActions = { CouiTrailingLabel(dep.license) },
                                        onClick = { dialog = LicenseDialog.Dependency(dep) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        CouiRetainedDialog(
            data = dialog,
            backdrop = LocalPageBackdrop.current,
            title = { active ->
                when (active) {
                    LicenseDialog.Project -> stringResource(R.string.oss_project_dialog_title)
                    is LicenseDialog.Dependency -> active.entry.name
                }
            },
            onClosingChange = { dialogClosing = it },
            onDismissRequest = { dialog = null },
        ) { active, visible ->
            when (active) {
                LicenseDialog.Project -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 6.dp)
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        CouiText(
                            text = GPL_V3_NOTICE_TEXT,
                            fontSize = 12.5.sp,
                            lineHeight = 18.5.sp,
                            color = colors.labelSecondary,
                        )
                    }
                }
                is LicenseDialog.Dependency -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CouiText(
                            text = stringResource(R.string.oss_meta_format, active.entry.license, active.entry.author),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.primary,
                        )
                        CouiText(
                            text = stringResource(active.entry.detailsRes),
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            color = colors.labelSecondary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            val positiveLabel = stringResource(
                if (active == LicenseDialog.Project) R.string.oss_action_homepage else R.string.oss_action_open_repo
            )
            val targetUrl = when (active) {
                LicenseDialog.Project -> GITHUB_REPO_URL
                is LicenseDialog.Dependency -> active.entry.url
            }
            DialogButtonBar(
                negative = DialogButtonBarAction(
                    text = stringResource(R.string.oss_action_close),
                    onClick = { if (visible) dialog = null },
                ),
                positive = DialogButtonBarAction(
                    text = positiveLabel,
                    onClick = {
                        if (visible) {
                            dialog = null
                            onOpenUrl(targetUrl)
                        }
                    },
                ),
            )
        }
    }
}

@Composable
private fun CouiTrailingLabel(text: String) {
    CouiText(
        text = text,
        fontSize = 12.5.sp,
        color = COUITheme.colorScheme.labelSecondary,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun MaterialTrailingLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(ControlIcons.KeyboardArrowRight, null)
    }
}

@Composable
private fun MaterialAboutPage(
    checkingUpdate: Boolean,
    autoCheckUpdate: Boolean,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
    onAutoCheckUpdateChange: (Boolean) -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val visual = rememberAppIconVisual()
    val (afdianAccent, afdianBadgeBg) = afdianColors(isSystemInDarkTheme())
    val openGitHub = { onOpenUrl(GITHUB_REPO_URL) }
    val openAfdian = { onOpenUrl(AFDIAN_SPONSOR_URL) }

    MaterialSubPageScaffold(title = stringResource(R.string.about_page_title), onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIconBadge(visual, scheme.surfaceBright)
            Spacer(Modifier.height(12.dp))
            Text("Coogle", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
        }

        Text(
            text = stringResource(R.string.about_group_sponsor),
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            color = scheme.primary,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = scheme.surfaceBright,
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                Text(
                    text = stringResource(R.string.about_sponsor_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                MaterialDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        SponsorIconTile(
                            shape = visual.shape,
                            backgroundColor = scheme.secondaryContainer,
                            iconRes = R.drawable.ic_github,
                            contentDescription = "GitHub",
                            iconTint = scheme.onSecondaryContainer,
                            onClick = openGitHub,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("GitHub", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(10.dp))
                        FilledTonalButton(onClick = openGitHub, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.about_repo_button), maxLines = 1)
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val afdianName = stringResource(R.string.about_afdian_name)
                        SponsorIconTile(
                            shape = visual.shape,
                            backgroundColor = afdianBadgeBg,
                            iconRes = R.drawable.ic_afdian,
                            contentDescription = afdianName,
                            iconTint = afdianAccent,
                            onClick = openAfdian,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(afdianName, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = openAfdian, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.about_sponsor_button), maxLines = 1)
                        }
                    }
                }
            }
        }

        MaterialGroup(stringResource(R.string.about_group_version_license)) {
            item("check_updates") { index, count ->
                MaterialSettingRow(
                    index = index,
                    count = count,
                    icon = ControlIcons.Restart,
                    title = stringResource(R.string.about_check_updates),
                    summary = null,
                    enabled = !checkingUpdate,
                    onClick = onCheckUpdate,
                ) {
                    MaterialTrailingLabel(
                        if (checkingUpdate) stringResource(R.string.about_checking_updates) else BuildConfig.VERSION_NAME
                    )
                }
            }
            item("auto_check_updates") { index, count ->
                ToggleRow(
                    index = index,
                    count = count,
                    icon = ControlIcons.SettingsSuggest,
                    title = stringResource(R.string.about_auto_check_updates),
                    summary = null,
                    checked = autoCheckUpdate,
                    enabled = true,
                    onChange = onAutoCheckUpdateChange,
                )
            }
            item("open_source") { index, count ->
                MaterialSettingRow(
                    index = index,
                    count = count,
                    icon = ControlIcons.Info,
                    title = stringResource(R.string.about_open_source_title),
                    summary = stringResource(R.string.about_open_source_summary),
                    onClick = onOpenLicenses,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun MaterialOpenSourcePage(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDialogOpenChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var dialog by remember { mutableStateOf<LicenseDialog?>(null) }
    val currentOnDialogOpenChange by rememberUpdatedState(onDialogOpenChange)
    LaunchedEffect(dialog != null) { currentOnDialogOpenChange(dialog != null) }
    DisposableEffect(Unit) { onDispose { currentOnDialogOpenChange(false) } }

    MaterialSubPageScaffold(title = stringResource(R.string.about_open_source_title), onBack = onBack) {
        MaterialGroup(stringResource(R.string.oss_group_project)) {
            item("project_license") { index, count ->
                MaterialSettingRow(
                    index = index,
                    count = count,
                    icon = ControlIcons.Info,
                    title = "Coogle",
                    summary = stringResource(R.string.oss_project_summary),
                    onClick = { dialog = LicenseDialog.Project },
                ) {
                    MaterialTrailingLabel("GPL-3.0")
                }
            }
        }

        MaterialGroup(stringResource(R.string.oss_group_third_party)) {
            OpenSourceEntries.forEach { dep ->
                item(dep.name) { index, count ->
                    MaterialSettingRow(
                        index = index,
                        count = count,
                        icon = ControlIcons.OutlinedExtension,
                        title = dep.name,
                        summary = "${dep.author} · ${dep.displayUrl}",
                        onClick = { dialog = LicenseDialog.Dependency(dep) },
                    ) {
                        MaterialTrailingLabel(dep.license)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    dialog?.let { active ->
        val isProject = active == LicenseDialog.Project
        val targetUrl = when (active) {
            LicenseDialog.Project -> GITHUB_REPO_URL
            is LicenseDialog.Dependency -> active.entry.url
        }
        AlertDialog(
            onDismissRequest = { dialog = null },
            shape = MaterialTheme.shapes.extraLarge,
            icon = { Icon(if (isProject) ControlIcons.Info else ControlIcons.OutlinedExtension, null) },
            title = {
                Text(
                    when (active) {
                        LicenseDialog.Project -> stringResource(R.string.oss_project_dialog_title)
                        is LicenseDialog.Dependency -> active.entry.name
                    }
                )
            },
            text = {
                when (active) {
                    LicenseDialog.Project -> {
                        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                            Text(GPL_V3_NOTICE_TEXT, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    is LicenseDialog.Dependency -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.oss_meta_format, active.entry.license, active.entry.author),
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.primary,
                            )
                            Text(stringResource(active.entry.detailsRes), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    onOpenUrl(targetUrl)
                }) {
                    Text(stringResource(if (isProject) R.string.oss_action_homepage else R.string.oss_action_open_repo))
                }
            },
            dismissButton = {
                TextButton(onClick = { dialog = null }) {
                    Text(stringResource(R.string.oss_action_close))
                }
            },
        )
    }
}

@Composable
internal fun MaterialSubPageScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val background = MaterialTheme.colorScheme.surfaceContainer
    val bar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val backLabel = stringResource(R.string.action_back)
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        containerColor = background,
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .nestedScroll(bar.nestedScrollConnection),
        ) {
            CoogleMaterialTopAppBar(
                title = title,
                containerColor = background,
                scrollBehavior = bar,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ControlIcons.ArrowBack, contentDescription = backLabel)
                    }
                },
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun UpdateAvailableDialog(
    update: AppUpdateInfo?,
    backdrop: LayerBackdrop?,
    onClosingChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    if (LocalUiStyle.current == UiStyle.COUI) {
        CouiRetainedDialog(
            data = update,
            backdrop = backdrop,
            title = { stringResource(R.string.update_dialog_title, it.versionTag) },
            onClosingChange = onClosingChange,
            onDismissRequest = onDismiss,
        ) { info, visible ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 6.dp)
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                CouiText(
                    text = info.changelog.ifBlank { stringResource(R.string.update_dialog_fallback_notes) },
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = COUITheme.colorScheme.labelSecondary,
                )
            }
            Spacer(Modifier.height(12.dp))
            DialogButtonBar(
                negative = DialogButtonBarAction(
                    text = stringResource(R.string.update_action_later),
                    onClick = { if (visible) onDismiss() },
                ),
                positive = DialogButtonBarAction(
                    text = stringResource(R.string.update_action_go),
                    onClick = {
                        if (visible) {
                            val url = info.downloadUrl
                            onDismiss()
                            onOpenUrl(url)
                        }
                    },
                ),
            )
        }
    } else {
        val info = update ?: return
        AlertDialog(
            onDismissRequest = onDismiss,
            shape = MaterialTheme.shapes.extraLarge,
            icon = { MaterialControlIcon(ControlIcons.Restart) },
            title = { Text(stringResource(R.string.update_dialog_title, info.versionTag)) },
            text = {
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    Text(info.changelog.ifBlank { stringResource(R.string.update_dialog_fallback_notes) })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val url = info.downloadUrl
                    onDismiss()
                    onOpenUrl(url)
                }) { Text(stringResource(R.string.update_action_go)) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.update_action_later)) }
            },
        )
    }
}
