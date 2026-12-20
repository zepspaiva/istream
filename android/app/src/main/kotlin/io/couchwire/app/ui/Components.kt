package io.couchwire.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun Modifier.clickableRow(onClick: () -> Unit): Modifier = clickable(onClick = onClick)

fun Modifier.combinedClickableRow(onClick: () -> Unit, onLongClick: () -> Unit): Modifier =
    combinedClickable(onClick = onClick, onLongClick = onLongClick)

/** Room left at the end of a scrolling list (clear of the "How was it?" card when it shows). */
val BottomBarRoom = 40.dp

/** The space around the screen's edge, and between the rail and the page. */
val EdgeRoom = 28.dp

// MARK: Cards

/** A flat, very round card: bouclé on plaster. No shadow, no outline. */
@Composable
fun CwCard(
    modifier: Modifier = Modifier,
    color: Color = palette.card,
    contentColor: Color = if (color == palette.darkCard) palette.onDarkCard else palette.text,
    radius: Dp = 34.dp,
    padding: Dp = 18.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    val inner = @Composable { Column(Modifier.padding(padding), content = content) }
    if (onClick != null) {
        Surface(onClick = onClick, shape = shape, color = color, contentColor = contentColor, modifier = modifier) { inner() }
    } else {
        Surface(shape = shape, color = color, contentColor = contentColor, modifier = modifier) { inner() }
    }
}

/** A panel floating over a page (the "How was it?" card): a card, as everywhere. */
@Composable
fun FloatingSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    val color = palette.card
    if (onClick != null) {
        Surface(onClick = onClick, shape = shape, color = color, border = border, modifier = modifier, content = content)
    } else {
        Surface(shape = shape, color = color, border = border, modifier = modifier, content = content)
    }
}

/** Small capitals above a group of cards. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = palette.muted) {
    Text(text.uppercase(), style = SectionLabelStyle, color = color, modifier = modifier)
}

// MARK: Buttons

/** What a pill or round button is painted with. */
enum class Tone {
    /** Terracotta: the one action on a card. */
    ACTION,
    /** Set into a card (plaster on bouclé). */
    INSET,
    /** A card's colour on the ground. */
    CARD,
    /** Walnut on bouclé: a chosen tab, the main play button. */
    SOLID,
    /** On the dark TV card. */
    ON_DARK,
    /** The light button on the dark TV card. */
    LIGHT_ON_DARK,
    /** No fill: an unchosen rail button. */
    CLEAR,
}

data class ToneColors(val container: Color, val content: Color, val icon: Color)

@Composable
fun Tone.colors(): ToneColors {
    val p = palette
    return when (this) {
        Tone.ACTION -> ToneColors(p.action, p.onAction, p.onAction)
        Tone.INSET -> ToneColors(p.inset, p.text, p.text)
        Tone.CARD -> ToneColors(p.card, p.text, p.text)
        Tone.SOLID -> ToneColors(p.text, p.card, p.card)
        Tone.ON_DARK -> ToneColors(p.darkChip, p.onDarkCard, p.onDarkCard)
        Tone.LIGHT_ON_DARK -> ToneColors(p.onDarkCard, p.darkCard, p.action)
        Tone.CLEAR -> ToneColors(Color.Transparent, p.text, p.text)
    }
}

/** A full pill: a word, maybe an icon before it, at least 52 dp tall. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.INSET,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    height: Dp = 56.dp,
    enabled: Boolean = true,
    busy: Boolean = false,
    centered: Boolean = true,
    bold: Boolean = true,
) {
    val c = tone.colors()
    Surface(
        onClick = onClick,
        enabled = enabled && !busy,
        shape = CircleShape,
        color = c.container,
        contentColor = c.content,
        modifier = modifier.heightIn(min = height),
    ) {
        Row(
            Modifier.padding(start = if (icon != null) 18.dp else 22.dp, end = 22.dp).height(height),
            horizontalArrangement = Arrangement.spacedBy(10.dp, if (centered) Alignment.CenterHorizontally else Alignment.Start),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), color = c.content, strokeWidth = 2.dp)
            } else if (icon != null) {
                Icon(icon, contentDescription = null, tint = iconTint ?: c.icon, modifier = Modifier.size(22.dp))
            }
            Text(
                text, fontSize = 16.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (enabled) c.content else c.content.copy(alpha = 0.5f),
            )
        }
    }
}

/** A round (or pill-wide) button holding only an icon; [label] is what a screen reader says. */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.INSET,
    size: Dp = 56.dp,
    width: Dp = size,
    iconSize: Dp = 24.dp,
    iconTint: Color? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    content: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = tone.colors()
    Surface(
        onClick = onClick,
        enabled = enabled && !busy,
        shape = CircleShape,
        color = c.container,
        contentColor = c.content,
        modifier = modifier.size(width, size).semantics { contentDescription = label },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(iconSize), color = c.content, strokeWidth = 2.dp)
            } else {
                content?.invoke(this)
                Icon(icon, contentDescription = null, tint = (iconTint ?: c.icon).let { if (enabled) it else it.copy(alpha = 0.4f) }, modifier = Modifier.size(iconSize))
            }
        }
    }
}

/** A chip with an icon, a bold value and a muted word: "12:40 Kitchen timer". */
@Composable
fun InfoChip(icon: ImageVector, iconTint: Color, value: String, label: String, modifier: Modifier = Modifier, color: Color = palette.card) {
    Row(
        modifier.height(52.dp).clip(CircleShape).background(color).padding(start = 14.dp, end = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.text, maxLines = 1)
        Text(label, fontSize = 15.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** An icon on a round tint: sage on sage, or white on terracotta when [on]. */
@Composable
fun IconDot(icon: ImageVector, on: Boolean = false, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val p = palette
    Box(
        modifier.size(size).clip(CircleShape).background(if (on) p.actionDot else p.sageTint),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (on) p.onAction else p.sage, modifier = Modifier.size(size * 0.55f))
    }
}

// MARK: Bars

/** How far along: a thin terracotta bar on its track. */
@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier, height: Dp = 4.dp, track: Color = palette.track, fill: Color = palette.action) {
    val f = fraction.coerceIn(0f, 1f)
    Canvas(modifier.fillMaxWidth().height(height).semantics { progressBarRangeInfo = ProgressBarRangeInfo(f, 0f..1f) }) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (f > 0f) drawRoundRect(fill, size = Size(maxOf(size.width * f, size.height), size.height), cornerRadius = r)
    }
}

/**
 * A fat bar to drag or tap: the volume, or the place in a video. [onChange] gets the new fraction as the finger moves;
 * [onDone] when it lifts. Without [onChange] it only shows.
 */
@Composable
fun DragBar(
    fraction: Float,
    label: String,
    modifier: Modifier = Modifier,
    height: Dp = 28.dp,
    track: Color = palette.inset,
    fill: Color = palette.text,
    onChange: ((Float) -> Unit)? = null,
    onDone: (() -> Unit)? = null,
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = (dragging ?: fraction).coerceIn(0f, 1f)
    val input = if (onChange == null) Modifier else Modifier
        .pointerInput(Unit) {
            detectTapGestures { offset ->
                val f = (offset.x / size.width).coerceIn(0f, 1f)
                onChange(f)
                onDone?.invoke()
            }
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = { offset -> dragging = (offset.x / size.width).coerceIn(0f, 1f) },
                onDragEnd = { dragging = null; onDone?.invoke() },
                onDragCancel = { dragging = null; onDone?.invoke() },
            ) { change, _ ->
                val f = (change.position.x / size.width).coerceIn(0f, 1f)
                dragging = f
                onChange(f)
            }
        }
    Canvas(
        modifier.fillMaxWidth().height(maxOf(height, if (onChange != null) 44.dp else height))
            .then(input)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
                if (onChange != null) setProgress { onChange(it.coerceIn(0f, 1f)); onDone?.invoke(); true }
            },
    ) {
        val h = height.toPx()
        val top = (size.height - h) / 2
        val r = CornerRadius(h / 2, h / 2)
        drawRoundRect(track, topLeft = Offset(0f, top), size = Size(size.width, h), cornerRadius = r)
        if (shown > 0f) drawRoundRect(fill, topLeft = Offset(0f, top), size = Size(maxOf(size.width * shown, h), h), cornerRadius = r)
    }
}

// MARK: Artwork stand-ins

/**
 * Abstract art from circles and pills in the room's colours, the same for the same [seed]: stands in for a missing
 * poster or album cover.
 */
@Composable
fun AbstractArt(seed: String, modifier: Modifier = Modifier) {
    val p = palette
    // No terracotta: that's the colour of the buttons (Play on TV), and a placeholder shouldn't look like one.
    val sets = listOf(
        listOf(p.walnut, p.sageArt, p.gold),
        listOf(p.sageArt, p.sage, p.card),
        listOf(p.sand, p.card, p.sageArt),
        listOf(p.sage, p.gold, p.walnut),
        listOf(p.sageArt, p.walnut, p.sand),
    )
    val n = seed.hashCode().let { if (it < 0) -it else it }
    val (ground, big, small) = sets[n % sets.size]
    val flip = (n / 7) % 2 == 0
    Canvas(modifier.background(ground)) {
        val w = size.width
        val h = size.height
        val pillW = w * 0.75f
        val pillH = h * 0.55f
        drawRoundRect(
            big, topLeft = Offset(if (flip) -w * 0.12f else w * 0.37f, h * 0.62f), size = Size(pillW, pillH),
            cornerRadius = CornerRadius(pillH / 2, pillH / 2),
        )
        val d = minOf(w, h) * 0.24f
        drawCircle(small, radius = d / 2, center = Offset(if (flip) w * 0.78f else w * 0.24f, h * 0.27f))
    }
}

/** An empty screen's message, centred: an icon, a title and a line. */
@Composable
fun EmptyState(icon: ImageVector, title: String, line: String) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            IconDot(icon, size = 64.dp)
            Text(title, style = MaterialTheme.typography.headlineSmall, color = palette.text)
            Text(line, textAlign = TextAlign.Center, color = palette.muted, modifier = Modifier.widthIn(max = 520.dp))
        }
    }
}
