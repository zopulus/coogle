// Material selector adapted from tiann/KernelSU (GPL-3.0); see NOTICE.txt.
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.zopulus.coogle.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.DropdownArrowEndAction
import io.github.suqi8.coui.kmp.basic.DropdownDefaults
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Text as CouiText
import io.github.suqi8.coui.kmp.basic.preciseClickAnchor
import io.github.suqi8.coui.kmp.basic.rememberPreciseClickState
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Theme
import io.github.suqi8.coui.kmp.popup.OverlayDropdownPopup
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.zopulus.coogle.R

@Composable
internal fun UiStyleRow(index: Int, count: Int, onSelect: (UiStyle) -> Unit) {
    val style = LocalUiStyle.current
    val title = stringResource(R.string.pref_ui_style_title)
    val summary = stringResource(R.string.pref_ui_style_summary)
    if (style == UiStyle.COUI) {
        CouiStylePreference(style, title, summary, onSelect)
        return
    }

    val icon = ControlIcons.DisplaySettings
    var expanded by remember { mutableStateOf(false) }
    var anchorOffset by remember { mutableStateOf(IntOffset.Zero) }
    val haptics = LocalHapticFeedback.current
    Box(Modifier.pointerInput(Unit) {
        awaitEachGesture {
            anchorOffset = awaitFirstDown(requireUnconsumed = false).position.round()
        }
    }) {
        MaterialSettingRow(index, count, icon, title, summary, onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
            expanded = true
        }) {
            Text(style.title, Modifier.fillMaxWidth(0.3f),
                color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.End)
        }
        // Position the menu at the press within the row, like KernelSU.
        Box(Modifier.layout { measurable, constraints ->
            val anchor = measurable.measure(Constraints())
            layout(constraints.maxWidth, 0) { anchor.place(anchorOffset.x, anchorOffset.y) }
        }) {
            DropdownMenuPopup(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuGroup(
                    shapes = MenuDefaults.groupShape(index = 0, count = 1),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    UiStyle.entries.forEachIndexed { itemIndex, choice ->
                        SelectableDropdownMenuItem(
                            text = { Text(choice.title) },
                            selected = choice == style,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                                expanded = false
                                onSelect(choice)
                            },
                            shapes = MenuDefaults.itemShape(itemIndex, UiStyle.entries.size),
                            selectedLeadingIcon = { Icon(ControlIcons.FilledCheck, null, Modifier.size(MenuDefaults.LeadingIconSize)) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CouiStylePreference(
    style: UiStyle,
    title: String,
    summary: String,
    onSelect: (UiStyle) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    var pendingStyle by remember { mutableStateOf<UiStyle?>(null) }
    val anchor = rememberPreciseClickState()
    val colors = COUITheme.colorScheme

    BasicComponent(
        modifier = Modifier.preciseClickAnchor(anchor),
        title = title,
        summary = summary,
        startAction = { CouiRowIcon(COUIIcons.Theme) },
        role = Role.DropdownList,
        holdDownState = held,
        onClick = {
            if (!held) {
                held = true
                expanded = true
            }
        },
        endActions = {
            CouiText(
                text = style.title,
                modifier = Modifier.padding(end = 4.dp).align(Alignment.CenterVertically)
                    .weight(1f, fill = false),
                style = COUITheme.textStyles.bodyS,
                color = colors.labelSecondary,
                textAlign = TextAlign.End,
                maxLines = 2,
            )
            DropdownArrowEndAction(actionColor = colors.labelTertiary)
            OverlayDropdownPopup(
                show = expanded,
                entry = DropdownEntry(UiStyle.entries.map { option ->
                    DropdownItem(
                        text = option.title,
                        selected = style == option,
                        onClick = { if (expanded) pendingStyle = option.takeUnless { it == style } },
                    )
                }),
                preciseClickState = anchor,
                maxHeight = null,
                dropdownColors = DropdownDefaults.dropdownColors(),
                renderInRootScaffold = true,
                onDismiss = { expanded = false },
                onDismissFinished = {
                    held = false
                    val selected = pendingStyle
                    pendingStyle = null
                    selected?.let(onSelect)
                },
            )
        },
    )
}
