package com.freedomfighter.readersvideoeditor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.freedomfighter.readersvideoeditor.R
import androidx.compose.ui.res.stringResource

// ---------------------------------------------------------------------------------------------
// Text primitives. Everything on screen goes through these so the look stays uniform.
// ---------------------------------------------------------------------------------------------

@Composable
fun T(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = LocalTypo.current.tile,
    color: Color = LocalColors.current.fg,
    align: TextAlign = LocalTypo.current.textAlign,
    maxLines: Int = Int.MAX_VALUE,
    lineHeightMul: Float = 1.25f,
    softWrap: Boolean = true
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontFamily = LocalTypo.current.family,
            fontWeight = LocalTypo.current.weight,
            fontSize = size,
            lineHeight = size * lineHeightMul,
            textAlign = align
        ),
        maxLines = maxLines,
        softWrap = softWrap,
        overflow = if (softWrap) TextOverflow.Ellipsis else TextOverflow.Clip
    )
}

@Composable
fun Small(text: String, modifier: Modifier = Modifier, color: Color = LocalColors.current.dim, maxLines: Int = 2, align: TextAlign = LocalTypo.current.textAlign) =
    T(text, modifier, size = LocalTypo.current.small, color = color, maxLines = maxLines, align = align)

/** Hairline rule in the foreground colour; with tiles, the rows are set apart by space instead. */
@Composable
fun Rule(modifier: Modifier = Modifier, color: Color = LocalColors.current.rule) {
    if (LocalColors.current.tiles) { Spacer(modifier.height(4.dp)); return }
    val c = color
    Canvas(modifier.fillMaxWidth().height(1.dp)) { drawRect(c) }
}

/** Padding used by every text row. */
val rowPadH = 28.dp
val rowPadV = 20.dp

/** Tiles: the margin around a card, its inner padding, its corner. */
val tileGap = 12.dp
val tileCorner = 18.dp

/** True inside a sheet or a card: the rows in it are flat, the card is the surface. */
val LocalInTile = compositionLocalOf { false }

/** Cards side by side: a card drops half of its page margin on the side it shares with a neighbour. */
data class CardEdges(val start: Boolean = true, val end: Boolean = true)
val LocalCardEdges = compositionLocalOf { CardEdges() }

/** Wrap each card of a row: the first one with `end = false`, the last with `start = false`, the middle ones with both false. */
@Composable
fun Side(start: Boolean = true, end: Boolean = true, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalCardEdges provides CardEdges(start, end), content = content)

/** The horizontal margins of a card on the page: full at the page edge, half towards a neighbour. */
@Composable
fun cardMargins(): Pair<Dp, Dp> {
    val e = LocalCardEdges.current
    return Pair(if (e.start) tileGap else tileGap / 2, if (e.end) tileGap else tileGap / 2)
}

/** The card of a hand-made tappable block (not a TextRow): margin, rounded corners, surface; nothing in the inks. */
@Composable
fun Modifier.tileCard(bg: Color = LocalColors.current.tile, vertical: Dp = 4.dp): Modifier {
    val (start, end) = cardMargins()
    return if (LocalColors.current.tiles && !LocalInTile.current) this.padding(start = start, end = end, top = vertical, bottom = vertical).clip(RoundedCornerShape(tileCorner)).background(bg) else this
}

fun Modifier.noRippleClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = this.then(
    Modifier.clickable(
        interactionSource = MutableInteractionSource(),
        indication = null,
        enabled = enabled,
        onClick = onClick
    )
)

/** A tappable line of text — the universal control of this launcher. */
@Composable
fun TextRow(
    text: String,
    modifier: Modifier = Modifier,
    inverted: Boolean = false,
    secondary: String? = null,
    size: TextUnit = LocalTypo.current.tile,
    onClick: (() -> Unit)? = null
) {
    val colors = LocalColors.current
    val tiles = colors.tiles
    val inTile = LocalInTile.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg = when {
        inverted -> colors.accent
        tiles && pressed && onClick != null -> colors.press
        tiles && !inTile -> colors.tile
        else -> Color.Transparent
    }
    val fg = if (inverted) colors.onAccent else colors.fg
    val dim = if (inverted) colors.onAccent.copy(alpha = 0.6f) else colors.dim
    // a card: outer margin, rounded, then the same text inset as the page's free text
    val (marginStart, marginEnd) = cardMargins()
    val shape = if (tiles) Modifier.padding(start = if (inTile) 0.dp else marginStart, end = if (inTile) 0.dp else marginEnd, top = if (inTile) 0.dp else 4.dp, bottom = if (inTile) 0.dp else 4.dp).clip(RoundedCornerShape(if (inTile) 0.dp else tileCorner)) else Modifier
    Column(
        modifier
            .fillMaxWidth()
            .then(shape)
            .background(bg)
            .then(if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick) else Modifier)
            .padding(horizontal = if (tiles && !inTile) rowPadH - tileGap else rowPadH, vertical = rowPadV * 0.7f)
    ) {
        // A row says what it does in full: on a narrow phone a label cut after one line read
        // « download the model and t… ».
        T(text, size = size, color = fg, maxLines = 3)
        if (secondary != null) Small(secondary, color = dim, maxLines = 3)
    }
}

/**
 * Title line at the top of a screen. Tapping it goes back, or opens whatever [onTitle] says.
 * [actions] are the signs to its right, in order, before [trailing]: refresh and add, then ⋯.
 */
/** A sign in the title bar is hit with a thumb, not a stylus: a square, and room around it. */
private val glyphTarget = 44.dp
private val glyphGap = 12.dp

@Composable
fun ScreenTitle(
    title: String,
    onBack: (() -> Unit)?,
    trailing: String? = null,
    onTrailing: (() -> Unit)? = null,
    onTitle: (() -> Unit)? = null,
    actions: List<Pair<String, () -> Unit>> = emptyList(),
    /**
     * The title is the screen's main control — the choice of list on the home screen — and
     * reads as one: a row's size, the page's ink, a card with a colour theme. Dim and small, it
     * looked like a caption, and the one thing that changes what the screen shows went unseen.
     */
    prominent: Boolean = false,
) {
    val colors = LocalColors.current
    val card = prominent && colors.tiles && onTitle != null
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            // A bar of one height everywhere, tall enough to hold a square a thumb can hit. The
            // padding used to set the height; now it only keeps the title off the squares.
            .heightIn(min = if (prominent) 64.dp else 56.dp)
            // The card brings its own margin, the same as the list's cards below it.
            .padding(start = if (card) 0.dp else rowPadH, end = rowPadH, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The arrow is a thing to hit in its own right; the title is another — inside a channel
        // the one goes back to the channels and the other opens the choice of lists, and when
        // they shared a single touch area only one of the two could ever be reached.
        if (onBack != null) {
            Box(
                Modifier.size(glyphTarget).noRippleClickable(onClick = onBack),
                contentAlignment = Alignment.CenterStart,
            ) { T("←", size = LocalTypo.current.title, color = colors.dim, align = TextAlign.Start) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Row(
                Modifier
                    .then(if (prominent) Modifier else Modifier.fillMaxWidth())
                    .then(if (card) Modifier.tileCard() else Modifier)
                    .then(
                        when {
                            onTitle != null -> Modifier.noRippleClickable(onClick = onTitle)
                            onBack != null -> Modifier.noRippleClickable(onClick = onBack)
                            else -> Modifier
                        }
                    )
                    // Inside the card the word keeps the page's inset, in line with the list's words.
                    .then(if (card) Modifier.padding(horizontal = rowPadH - tileGap, vertical = 10.dp) else if (prominent) Modifier.padding(vertical = 10.dp) else Modifier),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // The name gives way, never the sign after it: a long channel name used to push the
                // ▾ off the end of the line, and with it the only hint that the title opens anything.
                T(
                    title, Modifier.weight(1f, fill = false),
                    size = if (prominent) LocalTypo.current.tile else LocalTypo.current.title,
                    color = if (prominent) colors.fg else colors.dim, maxLines = 1, align = TextAlign.Start,
                )
                if (onTitle != null) T("  ▾", size = LocalTypo.current.title, color = colors.dim, maxLines = 1, softWrap = false)
            }
        }
        // Each sign gets a square of its own to be hit in, and a gap of untouchable space
        // between them: side by side with nothing in between, ↻ and + shared a border, and a
        // thumb aiming at one had every chance of getting the other.
        actions.forEachIndexed { i, (label, action) ->
            if (i > 0) Spacer(Modifier.width(glyphGap))
            Box(
                Modifier.size(glyphTarget).noRippleClickable(onClick = action),
                contentAlignment = Alignment.Center,
            ) { T(label, size = LocalTypo.current.title, color = colors.dim, align = TextAlign.Center) }
        }
        if (trailing != null) {
            if (actions.isNotEmpty()) Spacer(Modifier.width(glyphGap))
            Box(
                Modifier.size(glyphTarget)
                    .then(if (onTrailing != null) Modifier.noRippleClickable(onClick = onTrailing) else Modifier),
                // Flush with the margin, as it was: the square grows towards the inside.
                contentAlignment = Alignment.CenterEnd,
            ) { T(trailing, size = LocalTypo.current.title, align = TextAlign.End) }
        }
    }
    Rule()
}


@Composable
fun Notice(text: String, onDismiss: () -> Unit) {
    if (text.isBlank()) return
    val colors = LocalColors.current
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars), contentAlignment = Alignment.BottomCenter) {
        // A stripe of background above it: the row of what is playing is inverted too, and the
        // two ran into one white block in which neither could be told from the other.
        Column(Modifier.fillMaxWidth().background(colors.bg).padding(top = 4.dp)) {
            Box(
                Modifier.fillMaxWidth().background(colors.accent).noRippleClickable(onClick = onDismiss)
                    .padding(horizontal = rowPadH, vertical = 14.dp)
            ) { T(text, size = LocalTypo.current.small * 1.15f, color = colors.onAccent, align = TextAlign.Start, maxLines = 6) }
        }
    }
}

/** Full-screen page frame with the theme background. */
@Composable
fun Page(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(LocalColors.current.bg)) { content() }
}

// ---------------------------------------------------------------------------------------------
// Menus and prompts: text-only bottom sheets.
// ---------------------------------------------------------------------------------------------

data class MenuItem(val label: String, val secondary: String? = null, val action: () -> Unit)

/**
 * A menu is a sheet of text lines anchored at the bottom, above a scrim.
 * Tapping outside or pressing back dismisses it.
 */
@Composable
fun TextMenu(title: String?, items: List<MenuItem>, onDismiss: () -> Unit, footer: List<MenuItem> = emptyList()) {
    val colors = LocalColors.current
    BackHandler(onBack = onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .background(colors.bg.copy(alpha = 0.6f))
            .noRippleClickable(onClick = onDismiss)
    ) {
        val tiles = colors.tiles
        CompositionLocalProvider(LocalInTile provides true) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(if (tiles) Modifier.padding(horizontal = tileGap).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) else Modifier)
                .background(if (tiles) colors.tile else colors.bg)
                .noRippleClickable { }
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            if (tiles) Spacer(Modifier.height(10.dp)) else Rule(color = colors.fg)
            if (title != null) {
                Small(title, Modifier.padding(horizontal = rowPadH).padding(top = 14.dp, bottom = 2.dp), maxLines = 1)
            }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                items.forEach { item ->
                    TextRow(item.label, secondary = item.secondary, onClick = {
                        onDismiss()
                        item.action()
                    })
                }
                if (footer.isNotEmpty()) {
                    // tiles: a hairline in the pressed colour, where the inks draw a rule
                    if (tiles) { if (items.isNotEmpty()) Canvas(Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 6.dp).height(1.dp)) { drawRect(colors.press) } }
                    else Rule(Modifier.padding(vertical = 6.dp))
                    footer.forEach { item ->
                        TextRow(item.label, secondary = item.secondary, size = LocalTypo.current.title, onClick = {
                            onDismiss()
                            item.action()
                        })
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        }
    }
}

/** Single-line text prompt (category name, city, task…). */
@Composable
fun TextPrompt(
    title: String,
    initial: String = "",
    confirm: String = stringResource(R.string.action_ok),
    password: Boolean = false,
    keyboard: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
    /** A suggestion opens selected, so the first key replaces it rather than landing after it. */
    selectAll: Boolean = false,
    onDone: (String) -> Unit,
    onCancel: () -> Unit
) {
    val colors = LocalColors.current
    var field by remember {
        mutableStateOf(
            androidx.compose.ui.text.input.TextFieldValue(
                initial,
                selection = if (selectAll) androidx.compose.ui.text.TextRange(0, initial.length)
                else androidx.compose.ui.text.TextRange(initial.length),
            )
        )
    }
    val value = field.text
    val focus = remember { FocusRequester() }
    BackHandler(onBack = onCancel)
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Centred in whatever the keyboard leaves free, never under it.
    Box(
        Modifier
            .fillMaxSize()
            .background(colors.bg.copy(alpha = 0.6f))
            .noRippleClickable(onClick = onCancel)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .imePadding()
    ) {
        val tiles = colors.tiles
        CompositionLocalProvider(LocalInTile provides true) {
        Column(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .then(if (tiles) Modifier.padding(horizontal = tileGap).clip(RoundedCornerShape(28.dp)) else Modifier)
                .background(if (tiles) colors.tile else colors.bg)
                .noRippleClickable { }
        ) {
            if (tiles) Spacer(Modifier.height(10.dp)) else Rule(color = colors.fg)
            Small(title, Modifier.padding(horizontal = rowPadH).padding(top = 14.dp))
            ReaderTextField(
                value = field,
                onValueChange = { field = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 10.dp).focusRequester(focus),
                imeAction = ImeAction.Done,
                onImeAction = { if (value.isNotBlank()) onDone(value.trim()) },
                password = password,
                keyboard = keyboard
            )
            Rule()
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f)) { TextRow(stringResource(R.string.action_cancel), onClick = onCancel) }
                Box(Modifier.weight(1f)) {
                    TextRow(confirm, inverted = value.isNotBlank(), onClick = { if (value.isNotBlank()) onDone(value.trim()) })
                }
            }
            if (tiles) Spacer(Modifier.height(6.dp)) else Rule(color = colors.fg)
        }
        }
    }
}

@Composable
fun ReaderTextField(
    value: androidx.compose.ui.text.input.TextFieldValue,
    onValueChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    imeAction: ImeAction = ImeAction.Search,
    onImeAction: () -> Unit = {},
    password: Boolean = false,
    keyboard: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text
) {
    val colors = LocalColors.current
    val typo = LocalTypo.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = true,
        textStyle = TextStyle(color = colors.fg, fontFamily = typo.family, fontWeight = typo.weight, fontSize = typo.tile),
        cursorBrush = SolidColor(colors.fg),
        keyboardOptions = KeyboardOptions(imeAction = imeAction, keyboardType = if (password) androidx.compose.ui.text.input.KeyboardType.Password else keyboard),
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardActions = KeyboardActions(onAny = { onImeAction() }),
        decorationBox = { inner ->
            Box {
                if (value.text.isEmpty()) T(placeholder, color = colors.dim, align = TextAlign.Start)
                inner()
            }
        }
    )
}

@Composable
fun ReaderTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    imeAction: ImeAction = ImeAction.Search,
    onImeAction: () -> Unit = {},
    password: Boolean = false,
    keyboard: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text
) {
    val colors = LocalColors.current
    val typo = LocalTypo.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = true,
        textStyle = TextStyle(color = colors.fg, fontFamily = typo.family, fontWeight = typo.weight, fontSize = typo.tile),
        cursorBrush = SolidColor(colors.fg),
        keyboardOptions = KeyboardOptions(imeAction = imeAction, keyboardType = if (password) androidx.compose.ui.text.input.KeyboardType.Password else keyboard),
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardActions = KeyboardActions(onAny = { onImeAction() }),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) T(placeholder, color = colors.dim, align = TextAlign.Start)
                inner()
            }
        }
    )
}

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))

/** Tap and long press on the same row, without ripple. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.pressable(onClick: () -> Unit, onLongPress: () -> Unit, interaction: MutableInteractionSource = MutableInteractionSource()): Modifier = this.then(
    Modifier.combinedClickable(interactionSource = interaction, indication = null, onLongClick = onLongPress, onClick = onClick)
)

/** One haptic tick, if enabled. */
@Composable
fun rememberTick(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    val enabled = LocalHaptics.current
    return remember(enabled) { { if (enabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress) } }
}
