package io.github.zopulus.coogle.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.github.suqi8.coui.kmp.blur.Backdrop
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.MaterialBlendMode
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.blur.MaterialBlurStyle
import io.github.suqi8.coui.kmp.blur.ViewBlurStyle
import io.github.suqi8.coui.kmp.blur.couiMaterialBlur
import io.github.suqi8.coui.kmp.blur.couiViewBlur
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalCOUIMaterialEffectEnabled
import io.github.suqi8.coui.kmp.effect.MaterialBackdropProvider
import io.github.suqi8.coui.kmp.effect.MaterialBackdropSpec
import io.github.suqi8.coui.kmp.effect.MaterialBlurBlendMode
import io.github.suqi8.coui.kmp.effect.MaterialBlurProvider
import io.github.suqi8.coui.kmp.effect.MaterialBlurSpec
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.theme.COUITheme

internal val LocalPageBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

@Composable
internal fun rememberPageBackdrop(): LayerBackdrop? {
    if (!LocalCOUIMaterialEffectEnabled.current || !isRuntimeShaderSupported()) return null
    val background = COUITheme.colorScheme.backgroundWithCard
    return rememberLayerBackdrop {
        drawRect(background)
        drawContent()
    }
}

@Composable
internal fun rememberMaterialBackdropProvider(backdrop: Backdrop?): MaterialBackdropProvider? {
    if (backdrop == null) return null
    return remember(backdrop) {
        MaterialBackdropProvider { spec, shape ->
            Modifier.couiViewBlur(backdrop = backdrop, style = spec.toViewBlurStyle(), shape = shape)
        }
    }
}

@Composable
internal fun rememberPopupMaterialBlur(backdrop: Backdrop?): MaterialBlurProvider? {
    if (backdrop == null) return null
    return remember(backdrop) {
        MaterialBlurProvider { spec, shape ->
            Modifier.couiMaterialBlur(backdrop = backdrop, style = spec.toMaterialBlurStyle(), shape = shape)
        }
    }
}

@Composable
internal fun Modifier.dialogBackdrop(backdrop: Backdrop?): Modifier =
    if (backdrop == null) this else couiMaterialBlur(
        backdrop = backdrop,
        style = MaterialBlurDefaults.dialog(COUITheme.colorScheme.isDark),
    )

@Composable
internal fun <T : Any> CouiRetainedDialog(
    data: T?,
    backdrop: Backdrop?,
    title: @Composable (T) -> String,
    summary: (@Composable (T) -> String?)? = null,
    onClosingChange: ((Boolean) -> Unit)? = null,
    onDismissRequest: () -> Unit,
    content: @Composable (T, Boolean) -> Unit,
) {
    val currentOnClosingChange by rememberUpdatedState(onClosingChange)
    DisposableEffect(Unit) {
        onDispose { currentOnClosingChange?.invoke(false) }
    }
    val visible = data != null
    var closingData by remember { mutableStateOf<T?>(null) }
    val active = data ?: closingData ?: return
    if (data != null) SideEffect {
        closingData = data
        currentOnClosingChange?.invoke(true)
    }
    OverlayDialog(
        show = visible,
        title = title(active),
        summary = summary?.invoke(active),
        onDismissRequest = { if (visible) onDismissRequest() },
        onDismissFinished = {
            closingData = null
            currentOnClosingChange?.invoke(false)
        },
        backgroundModifier = Modifier.dialogBackdrop(backdrop),
        backgroundColor = if (backdrop == null) DialogDefaults.backgroundColor() else Color.Transparent,
        materialStroke = backdrop != null,
    ) {
        content(active, visible)
    }
}

private fun MaterialBackdropSpec.toViewBlurStyle(): ViewBlurStyle = ViewBlurStyle(
    blurRadiusPx = blurRadiusPx,
    layer1 = layer1,
    mode1 = mode1,
    layer2 = layer2,
    mode2 = mode2,
)

private fun MaterialBlurSpec.toMaterialBlurStyle(): MaterialBlurStyle = MaterialBlurStyle(
    blurRadiusPx = blurRadiusPx,
    mixColor = mixColor,
    blendColor = blendColor,
    blendMode = when (blendMode) {
        MaterialBlurBlendMode.Overlay -> MaterialBlendMode.Overlay
        MaterialBlurBlendMode.ColorDodge -> MaterialBlendMode.ColorDodge
        MaterialBlurBlendMode.GlowOverlay -> MaterialBlendMode.GlowOverlay
        MaterialBlurBlendMode.GlowColorDodge -> MaterialBlendMode.GlowColorDodge
    },
)
