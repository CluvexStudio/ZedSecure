@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package dev.cluvex.zedsecure.ui.noir

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.domain.model.NoirAccent
import dev.cluvex.zedsecure.domain.model.NoirPrefs
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.*
import dev.cluvex.zedsecure.ui.glass.GlassIcons
import dev.cluvex.zedsecure.ui.glass.glassTabIcon
import dev.cluvex.zedsecure.ui.navigation.TopDestination
import dev.cluvex.zedsecure.ui.platform.appVerticalScroll
import dev.cluvex.zedsecure.ui.settings.SettingsArt
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min
import kotlin.math.roundToInt

private val LocalNoirSettingsInGroup = staticCompositionLocalOf { false }

private val NoirSettingsRose = Color(0xFFFF8FB4)
private val NoirSettingsGold = Color(0xFFF5D25C)

private enum class NoirSettingsTone { Chalk, Accent, Rose, Gold }

private class NoirSettingsLook(val icon: ImageVector, val tone: NoirSettingsTone)

private fun noirSettingsLook(key: String): NoirSettingsLook? {
    val icon = when (key) {
        "support" -> GlassIcons.Heart
        "appearance" -> GlassIcons.Palette
        "mode" -> GlassIcons.Shield
        "monitor" -> GlassIcons.Waveform
        "ai" -> GlassIcons.Sparkles
        "tour" -> GlassIcons.Compass
        "routing" -> GlassIcons.Routing
        "setup" -> GlassIcons.Wand
        "per-app" -> GlassIcons.Apps
        "assets" -> GlassIcons.Archive
        "dns" -> GlassIcons.Globe
        "tor" -> GlassIcons.Layers
        "ssh" -> GlassIcons.Code
        "vpn" -> GlassIcons.LockShield
        "core" -> GlassIcons.Chip
        "mux" -> GlassIcons.Merge
        "fragment" -> GlassIcons.Scissors
        "sing-box" -> GlassIcons.Box
        "observatory" -> GlassIcons.Antenna
        "advanced" -> GlassIcons.Sliders
        "map" -> GlassIcons.MapFill
        "vault" -> GlassIcons.Lock
        "speed-test" -> GlassIcons.Gauge
        "scanner" -> GlassIcons.Scope
        "update" -> GlassIcons.Sync
        "rate" -> GlassIcons.Star
        "privacy" -> GlassIcons.Hand
        "about" -> GlassIcons.Info
        "telegram" -> GlassIcons.Link
        "github" -> GlassIcons.Code
        "license" -> GlassIcons.Doc
        "app-source" -> GlassIcons.Globe
        "dock" -> GlassIcons.Dock
        else -> return null
    }
    val tone = when (key) {
        "appearance" -> NoirSettingsTone.Accent
        "support" -> NoirSettingsTone.Rose
        "rate" -> NoirSettingsTone.Gold
        else -> NoirSettingsTone.Chalk
    }
    return NoirSettingsLook(icon, tone)
}

@Composable
private fun noirSettingsTone(tone: NoirSettingsTone): Pair<Color, Color> {
    val c = Noir.colors
    val hue = when (tone) {
        NoirSettingsTone.Chalk -> return c.raised3 to c.text
        NoirSettingsTone.Accent -> c.accent
        NoirSettingsTone.Rose -> NoirSettingsRose
        NoirSettingsTone.Gold -> NoirSettingsGold
    }
    return lerp(c.raised2, hue, 0.2f) to hue
}

@Composable
internal fun NoirSettingsKeyBadge(
    key: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    fallback: DrawableResource? = null,
) {
    val look = noirSettingsLook(key)
    val (container, tint) = noirSettingsTone(look?.tone ?: NoirSettingsTone.Chalk)
    Box(
        modifier.size(size).clip(CircleShape).background(container),
        contentAlignment = Alignment.Center,
    ) {
        when {
            look != null -> Icon(look.icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.48f))
            fallback != null -> Icon(painterResource(fallback), contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.5f))
        }
    }
}

@Composable
internal fun NoirSettingsArtBadge(art: SettingsArt, modifier: Modifier = Modifier, size: Dp = 36.dp) {
    NoirSettingsKeyBadge(art.key, modifier, size, art.icon)
}

@Composable
private fun NoirSettingsIconBadge(icon: DrawableResource, tint: Color?) {
    val c = Noir.colors
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(c.raised3),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint ?: c.text, modifier = Modifier.size(18.dp))
    }
}

private class NoirSettingsLines {
    var ys by mutableStateOf(emptyList<Float>())
}

@Composable
internal fun NoirSettingsStack(
    modifier: Modifier = Modifier,
    lineStart: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    val c = Noir.colors
    val corner = Noir.corner
    val lines = remember { NoirSettingsLines() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    CompositionLocalProvider(LocalNoirSettingsInGroup provides true) {
        Layout(
            content = content,
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(corner))
                .drawWithContent {
                    if (size.height <= 0f) return@drawWithContent
                    drawRect(c.raised)
                    drawContent()
                    val stroke = 1.dp.toPx()
                    val start = lineStart.toPx()
                    val end = 18.dp.toPx()
                    val width = (size.width - start - end).coerceAtLeast(0f)
                    val x0 = if (rtl) end else start
                    lines.ys.forEach { y ->
                        drawRect(c.line, topLeft = Offset(x0, y - stroke / 2f), size = Size(width, stroke))
                    }
                    val r = min(corner.toPx(), size.minDimension / 2f)
                    drawRoundRect(
                        c.line,
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius((r - stroke / 2f).coerceAtLeast(0f)),
                        style = Stroke(stroke),
                    )
                },
        ) { measurables, constraints ->
            val bounded = constraints.hasBoundedWidth
            val child = if (bounded) {
                Constraints(minWidth = constraints.maxWidth, maxWidth = constraints.maxWidth)
            } else {
                Constraints()
            }
            val placeables = measurables.map { it.measure(child) }
            val w = if (bounded) constraints.maxWidth else placeables.maxOfOrNull { it.width } ?: 0
            val ys = ArrayList<Float>()
            var acc = 0
            val visible = placeables.count { it.height > 0 }
            var seen = 0
            placeables.forEach { p ->
                if (p.height > 0) {
                    acc += p.height
                    seen++
                    if (seen < visible) ys += acc.toFloat()
                }
            }
            if (lines.ys != ys) lines.ys = ys
            layout(w, acc) {
                var y = 0
                placeables.forEach { p ->
                    p.place(0, y)
                    y += p.height
                }
            }
        }
    }
}

@Composable
internal fun NoirSettingsCard(
    modifier: Modifier = Modifier,
    lineStart: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    NoirSettingsStack(modifier.padding(horizontal = 16.dp), lineStart, content)
}

@Composable
internal fun NoirSettingsGroup(
    title: String?,
    modifier: Modifier = Modifier,
    inset: Dp = 16.dp,
    lineStart: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(top = if (title == null) 12.dp else 22.dp)) {
        if (title != null) NoirSettingsGroupLabel(title)
        NoirSettingsStack(Modifier.padding(horizontal = inset), lineStart, content)
    }
}

@Composable
internal fun NoirSettingsGroupLabel(title: String, modifier: Modifier = Modifier) {
    NoirEyebrow(title, modifier.padding(start = 22.dp, end = 22.dp, bottom = 10.dp))
}

@Composable
private fun NoirSettingsCell(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (LocalNoirSettingsInGroup.current) {
        Box(modifier.fillMaxWidth()) { content() }
    } else {
        NoirSettingsStack(modifier.padding(horizontal = 16.dp, vertical = 4.dp), content = content)
    }
}

@Composable
internal fun NoirSettingsSegment(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    NoirSettingsCell(modifier) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun Modifier.noirSettingsClick(enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier =
    clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = noirHighlight(),
        enabled = enabled,
        role = role,
        onClick = onClick,
    )

@Composable
internal fun NoirSettingsChevron(tint: Color = Noir.colors.text3) {
    Icon(GlassIcons.ChevronRight, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
}

@Composable
internal fun NoirSettingsLine(
    title: String,
    description: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    descriptionColor: Color = Noir.colors.text2,
    minHeight: Dp = 62.dp,
) {
    val c = Noir.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = NoirType.label(16.sp), color = c.text)
            if (!description.isNullOrEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(description, style = NoirType.body(13.sp), color = descriptionColor)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
internal fun NoirSettingsRow(
    title: String,
    description: String?,
    enabled: Boolean,
    art: SettingsArt?,
    trailing: (@Composable () -> Unit)?,
    onClick: () -> Unit,
) {
    NoirSettingsCell {
        NoirSettingsLine(
            title = title,
            description = description,
            enabled = enabled,
            modifier = Modifier.noirSettingsClick(enabled, onClick = onClick),
            leading = art?.let { a -> { NoirSettingsArtBadge(a) } },
            trailing = trailing,
        )
    }
}

@Composable
internal fun NoirSettingsMenuRow(
    title: String,
    subtitle: String?,
    leadingIcon: DrawableResource?,
    iconTint: Color?,
    art: SettingsArt?,
    trailing: (@Composable () -> Unit)?,
    onClick: () -> Unit,
) {
    NoirSettingsCell {
        NoirSettingsLine(
            title = title,
            description = subtitle,
            enabled = true,
            modifier = Modifier.noirSettingsClick(onClick = onClick),
            leading = when {
                art != null -> { { NoirSettingsArtBadge(art) } }
                leadingIcon != null -> { { NoirSettingsIconBadge(leadingIcon, iconTint) } }
                else -> null
            },
            trailing = trailing ?: { NoirSettingsChevron() },
        )
    }
}

@Composable
internal fun NoirSettingsBannerRow(title: String, subtitle: String, art: SettingsArt, onClick: () -> Unit) {
    val c = Noir.colors
    val tone = noirSettingsTone(noirSettingsLook(art.key)?.tone ?: NoirSettingsTone.Accent).second
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    NoirSettingsCell {
        NoirSettingsLine(
            title = title,
            description = subtitle,
            enabled = true,
            modifier = Modifier
                .drawBehind {
                    val colors = listOf(tone.copy(alpha = 0.16f), tone.copy(alpha = 0f))
                    drawRect(Brush.horizontalGradient(if (rtl) colors.reversed() else colors))
                }
                .noirSettingsClick(onClick = onClick),
            leading = { NoirSettingsArtBadge(art, size = 46.dp) },
            trailing = {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(c.chalk),
                    contentAlignment = Alignment.Center,
                ) {
                    NoirSettingsChevron(c.onChalk)
                }
            },
            minHeight = 84.dp,
        )
    }
}

@Composable
internal fun NoirSettingsSwitchRow(
    title: String,
    summary: String?,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val haptics = rememberNoirHaptics()
    NoirSettingsCell {
        NoirSettingsLine(
            title = title,
            description = summary,
            enabled = enabled,
            modifier = Modifier.toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = noirHighlight(),
                enabled = enabled,
                role = Role.Switch,
                onValueChange = {
                    haptics.toggle(it)
                    onCheckedChange(it)
                },
            ),
            trailing = { NoirSwitch(checked, null) },
            minHeight = 66.dp,
        )
    }
}

@Composable
internal fun NoirSettingsEditRow(
    title: String,
    value: String,
    enabled: Boolean,
    isPassword: Boolean,
    numeric: Boolean,
    placeholder: String?,
    onValueChanged: (String) -> Unit,
) {
    val c = Noir.colors
    var editing by remember { mutableStateOf(false) }
    val description = when {
        isPassword && value.isNotEmpty() -> "••••••"
        value.isNotEmpty() -> value
        else -> placeholder
    }
    NoirSettingsCell {
        NoirSettingsLine(
            title = title,
            description = description,
            enabled = enabled,
            modifier = Modifier.noirSettingsClick(enabled) { editing = true },
            trailing = {
                Icon(GlassIcons.Pencil, contentDescription = null, tint = c.text3, modifier = Modifier.size(16.dp))
            },
            descriptionColor = if (value.isEmpty()) c.text3 else c.text2,
        )
    }
    if (editing) {
        NoirSettingsEditDialog(
            title = title,
            initial = value,
            isPassword = isPassword,
            numeric = numeric,
            placeholder = placeholder,
            onDismiss = { editing = false },
            onSave = {
                editing = false
                onValueChanged(it)
            },
        )
    }
}

@Composable
private fun NoirSettingsEditDialog(
    title: String,
    initial: String,
    isPassword: Boolean,
    numeric: Boolean,
    placeholder: String?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val c = Noir.colors
    var field by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    var reveal by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val save = { onSave(field.text.trim()) }
    val shape = NoirShapes.small()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.sheet,
        shape = RoundedCornerShape(Noir.corner + 4.dp),
        title = { Text(title, style = NoirType.title(22.sp), color = c.text) },
        text = {
            BasicTextField(
                value = field,
                onValueChange = { field = it },
                singleLine = true,
                textStyle = NoirType.body(16.sp).copy(color = c.text),
                cursorBrush = SolidColor(c.accent),
                visualTransformation = if (isPassword && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                decorationBox = { inner ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(shape)
                            .background(c.raised)
                            .border(1.dp, c.line2, shape)
                            .padding(start = 16.dp, end = if (isPassword) 4.dp else 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f).padding(vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                            if (field.text.isEmpty() && !placeholder.isNullOrEmpty()) {
                                Text(placeholder, style = NoirType.body(16.sp), color = c.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            inner()
                        }
                        if (isPassword) {
                            NoirIconButton(
                                res = if (reveal) Res.drawable.ic_visibility_off else Res.drawable.ic_visibility,
                                label = stringResource(if (reveal) Res.string.noir_settings_hide else Res.string.noir_settings_show),
                                onClick = { reveal = !reveal },
                                size = 40.dp,
                                iconSize = 18.dp,
                                tint = c.text2,
                                container = Color.Transparent,
                                outline = null,
                            )
                        }
                    }
                },
            )
        },
        confirmButton = {
            NoirButton(stringResource(Res.string.action_save), onClick = save, height = 44.dp)
        },
        dismissButton = {
            NoirButton(stringResource(Res.string.action_cancel), onClick = onDismiss, kind = NoirButtonKind.Ghost, height = 44.dp)
        },
    )
}

@Composable
internal fun <T> NoirSettingsListRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelected: (T) -> Unit,
) {
    val c = Noir.colors
    val haptics = rememberNoirHaptics()
    val scope = rememberCoroutineScope()
    val current = options.firstOrNull { it.first == selected }?.second ?: options.firstOrNull()?.second.orEmpty()
    var open by rememberSaveable(title) { mutableStateOf(false) }
    NoirSettingsCell {
        NoirSettingsLine(
            title = title,
            description = current,
            enabled = enabled,
            modifier = Modifier.noirSettingsClick(enabled) { open = true },
            trailing = {
                Icon(GlassIcons.UpDown, contentDescription = null, tint = c.text3, modifier = Modifier.size(width = 12.dp, height = 15.dp))
            },
            descriptionColor = c.accent,
        )
    }
    if (open && enabled) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        NoirSheet(onDismiss = { open = false }, title = title, sheetState = sheetState) {
            Column(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 12.dp)) {
                options.forEach { (value, label) ->
                    NoirSettingsOption(label, value == selected) {
                        if (value != selected) haptics.tick()
                        onSelected(value)
                        scope.launch { sheetState.hide() }.invokeOnCompletion { open = false }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoirSettingsOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = Noir.colors
    val shape = NoirShapes.row()
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(shape)
            .background(if (selected) c.raised2 else Color.Transparent)
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = noirHighlight(),
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = NoirType.body(16.sp, if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = c.text,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Spacer(Modifier.width(12.dp))
            Icon(GlassIcons.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun <T> NoirSettingsChoiceRow(
    title: String,
    summary: String?,
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelected: (T) -> Unit,
) {
    val c = Noir.colors
    val dim = if (enabled) 1f else 0.38f
    NoirSettingsCell {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 16.dp)) {
            Text(title, style = NoirType.label(16.sp), color = c.text.copy(alpha = dim))
            if (!summary.isNullOrEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(summary, style = NoirType.body(13.sp), color = c.text2.copy(alpha = c.text2.alpha * dim))
            }
            Spacer(Modifier.height(12.dp))
            NoirSettingsChoices(options, selected, enabled, onSelected)
        }
    }
}

@Composable
internal fun <T> NoirSettingsChoices(
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val style = NoirType.label(13.sp)
    val density = LocalDensity.current
    val widest = remember(options, style, density) {
        options.maxOfOrNull { measurer.measure(it.second, style, maxLines = 1).size.width } ?: 0
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val n = options.size
        val room = with(density) { ((maxWidth - 8.dp) / n.coerceAtLeast(1) - 14.dp).toPx() }
        if (n in 2..5 && widest <= room) {
            NoirSegmented(options, selected, onSelected, enabled = enabled)
        } else {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { (value, label) ->
                    NoirChip(label = label, selected = value == selected, onClick = { onSelected(value) }, enabled = enabled)
                }
            }
        }
    }
}

@Composable
internal fun NoirSettingsInfoRow(title: String, body: String) {
    val c = Noir.colors
    NoirSettingsCell {
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(GlassIcons.Info, contentDescription = null, tint = c.text3, modifier = Modifier.padding(top = 2.dp).size(16.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = NoirType.label(14.sp), color = c.text)
                Spacer(Modifier.height(3.dp))
                Text(body, style = NoirType.body(13.sp), color = c.text2)
            }
        }
    }
}

@Composable
internal fun NoirSettingsBusy() {
    NoirSpinner(size = 22.dp, color = Noir.colors.text2)
}

@Composable
internal fun NoirSettingsHeader(title: String, subtitle: String?, modifier: Modifier = Modifier) {
    NoirTopBar(title = title, modifier = modifier, subtitle = subtitle)
}

@Composable
internal fun NoirSettingsPage(
    title: String,
    subtitle: String?,
    contentPadding: PaddingValues,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    Column(
        modifier
            .fillMaxWidth()
            .appVerticalScroll(scroll, contentPadding)
            .padding(contentPadding),
    ) {
        Spacer(Modifier.height(6.dp))
        NoirTopBar(title = title, subtitle = subtitle)
        Spacer(Modifier.height(6.dp))
        content()
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
internal fun Modifier.noirSettingsRise(index: Int): Modifier {
    val m = Noir.motion
    if (!m.animate) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, m.tween(420, delay = 40 * index.coerceIn(0, 10)))
    }
    val lift = with(LocalDensity.current) { 18.dp.toPx() }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * lift
    }
}

@Composable
internal fun NoirSettingsCornerSlider(value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberNoirHaptics()
    var draft by remember { mutableFloatStateOf(value.toFloat()) }
    LaunchedEffect(value) {
        if (draft.roundToInt() != value) draft = value.toFloat()
    }
    NoirSlider(
        value = draft,
        onValueChange = { v ->
            draft = v
            val next = v.roundToInt().coerceIn(NoirPrefs.MIN_CORNERS, NoirPrefs.MAX_CORNERS)
            if (next != value) {
                haptics.tick()
                onChange(next)
            }
        },
        valueRange = NoirPrefs.MIN_CORNERS.toFloat()..NoirPrefs.MAX_CORNERS.toFloat(),
        modifier = modifier,
    )
}

private fun noirSettingsFraction(v: Float): Float = ((v.coerceIn(0f, 1f) * 20f).roundToInt() * 5) / 100f

@Composable
internal fun NoirSettingsFractionSlider(
    value: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberNoirHaptics()
    var draft by remember { mutableFloatStateOf(value) }
    LaunchedEffect(value) {
        if (noirSettingsFraction(draft) != value) draft = value
    }
    NoirSlider(
        value = draft,
        onValueChange = { v ->
            draft = v
            val next = noirSettingsFraction(v)
            if (next != value) {
                haptics.tick()
                onChange(next)
            }
        },
        enabled = enabled,
        modifier = modifier,
    )
}

@Composable
internal fun noirSettingsAccentName(accent: NoirAccent): String = stringResource(
    when (accent) {
        NoirAccent.Lime -> Res.string.noir_customize_accent_lime
        NoirAccent.Chalk -> Res.string.noir_customize_accent_chalk
        NoirAccent.Ice -> Res.string.noir_customize_accent_ice
        NoirAccent.Ember -> Res.string.noir_customize_accent_ember
        NoirAccent.Rose -> Res.string.noir_customize_accent_rose
        NoirAccent.Violet -> Res.string.noir_customize_accent_violet
        NoirAccent.Mint -> Res.string.noir_customize_accent_mint
        NoirAccent.Gold -> Res.string.noir_customize_accent_gold
        NoirAccent.Custom -> Res.string.noir_customize_accent_custom
    },
)

@Composable
internal fun NoirSettingsSwatch(
    color: Color,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dot: Dp = 26.dp,
    brush: Brush? = null,
) {
    val c = Noir.colors
    val haptics = rememberNoirHaptics()
    val ring by animateFloatAsState(if (selected) 1f else 0f, Noir.motion.bouncy(), label = "noir-swatch")
    Box(
        modifier
            .heightIn(min = 44.dp)
            .widthIn(min = 40.dp)
            .selectable(
                selected = selected,
                interactionSource = null,
                indication = null,
                role = Role.RadioButton,
                onClick = {
                    if (!selected) haptics.tick()
                    onClick()
                },
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(dot + 12.dp)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = dot.toPx() / 2f
            val shown = ring.coerceIn(0f, 1.2f)
            val inner = r * (1f - 0.16f * shown.coerceIn(0f, 1f))
            if (brush != null) {
                drawCircle(brush, radius = inner, center = center)
            } else {
                drawCircle(color, radius = inner, center = center)
            }
            if (shown > 0.01f) {
                drawCircle(
                    c.text.copy(alpha = shown.coerceIn(0f, 1f)),
                    radius = r + 3.dp.toPx() * shown,
                    center = center,
                    style = Stroke(2.dp.toPx()),
                )
            }
        }
    }
}

@Composable
internal fun NoirSettingsDockPreview(
    tabs: List<TopDestination>,
    current: TopDestination,
    onSelect: (TopDestination) -> Unit,
    labels: Boolean,
    statusPill: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = Noir.colors
    val m = Noir.motion
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            visible = statusPill,
            enter = fadeIn(m.tween(220)) + expandVertically(m.tween(260)),
            exit = fadeOut(m.tween(160)) + shrinkVertically(m.tween(220)),
        ) {
            Row(
                Modifier
                    .padding(bottom = 10.dp)
                    .clip(NoirShapes.pill)
                    .background(c.raised2)
                    .border(1.dp, c.line, NoirShapes.pill)
                    .padding(start = 8.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                NoirDot(c.accent, pulsing = true, size = 6.dp)
                Text(stringResource(Res.string.state_connected), style = NoirType.caption(12.sp), color = c.text, maxLines = 1)
            }
        }
        Row(
            Modifier
                .clip(NoirShapes.pill)
                .background(c.raised2)
                .border(1.dp, c.line2, NoirShapes.pill)
                .padding(6.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            tabs.forEach { tab ->
                NoirSettingsDockItem(tab, tab == current, labels, Modifier.weight(1f, fill = false)) { onSelect(tab) }
            }
        }
    }
}

@Composable
private fun NoirSettingsDockItem(
    tab: TopDestination,
    selected: Boolean,
    labels: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val c = Noir.colors
    val m = Noir.motion
    val bg by animateColorAsState(if (selected) c.chalk else c.chalk.copy(alpha = 0f), m.settle(), label = "noir-dock-bg")
    val fg by animateColorAsState(if (selected) c.onChalk else c.text2, m.settle(), label = "noir-dock-fg")
    val label = stringResource(tab.labelRes)
    Column(
        modifier
            .widthIn(min = 44.dp, max = 72.dp)
            .clip(NoirShapes.pill)
            .background(bg)
            .selectable(
                selected = selected,
                interactionSource = null,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics { contentDescription = label }
            .padding(horizontal = 10.dp, vertical = if (labels) 7.dp else 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(glassTabIcon(tab), contentDescription = null, tint = fg, modifier = Modifier.size(19.dp))
        if (labels) {
            Spacer(Modifier.height(3.dp))
            Text(label, style = NoirType.caption(10.sp), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun NoirSettingsDesignPreview(modifier: Modifier = Modifier) {
    val c = Noir.colors
    val accent = c.accent
    Canvas(modifier.fillMaxSize().background(c.ground)) {
        val w = size.width
        val h = size.height
        val center = Offset(w / 2f, h * 0.34f)
        val glow = w * 0.75f
        drawCircle(
            Brush.radialGradient(listOf(accent.copy(alpha = 0.32f), accent.copy(alpha = 0f)), center, glow),
            radius = glow,
            center = center,
        )
        val cols = 7
        val rows = 5
        val pitch = w * 0.085f
        val gx = center.x - pitch * (cols - 1) / 2f
        val gy = center.y - pitch * (rows - 1) / 2f
        for (j in 0 until rows) {
            for (i in 0 until cols) {
                val ph = i * 0.8f + j * 0.2f
                val base = when {
                    j < 2 -> accent
                    j < 3 -> c.text
                    else -> c.line2
                }
                drawCircle(
                    base.copy(alpha = 0.8f + 0.2f * kotlin.math.cos(ph)),
                    radius = pitch * 0.34f,
                    center = Offset(gx + i * pitch, gy + j * pitch + kotlin.math.sin(ph) * pitch * 0.2f),
                )
            }
        }
        drawRoundRect(
            c.text.copy(alpha = 0.85f),
            topLeft = Offset(w * 0.12f, h * 0.06f),
            size = Size(w * 0.34f, h * 0.03f),
            cornerRadius = CornerRadius(h * 0.015f),
        )
        val pillH = h * 0.07f
        drawRoundRect(
            accent,
            topLeft = Offset(w * 0.16f, h * 0.58f),
            size = Size(w * 0.68f, pillH),
            cornerRadius = CornerRadius(pillH / 2f),
        )
        val cellGap = w * 0.025f
        val boardW = w * 0.68f
        val cellW = (boardW - cellGap * 3f) / 4f
        val cellH = h * 0.075f
        for (i in 0 until 4) {
            val x = w * 0.16f + i * (cellW + cellGap)
            drawRoundRect(
                c.raised2,
                topLeft = Offset(x, h * 0.69f),
                size = Size(cellW, cellH),
                cornerRadius = CornerRadius(cellW * 0.18f),
            )
            drawRect(
                c.ground,
                topLeft = Offset(x, h * 0.69f + cellH / 2f - 0.5f),
                size = Size(cellW, 1f),
            )
        }
        val dockH = h * 0.075f
        val dockW = w * 0.72f
        val dockX = (w - dockW) / 2f
        val dockY = h * 0.86f
        drawRoundRect(c.raised2, topLeft = Offset(dockX, dockY), size = Size(dockW, dockH), cornerRadius = CornerRadius(dockH / 2f))
        for (i in 0 until 4) {
            val cx = dockX + dockW * (0.14f + i * 0.24f)
            val cy = dockY + dockH / 2f
            if (i == 0) {
                drawCircle(c.chalk, radius = dockH * 0.36f, center = Offset(cx, cy))
            } else {
                drawCircle(c.text3, radius = dockH * 0.12f, center = Offset(cx, cy))
            }
        }
    }
}
