package net.muhku.vankilapako.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Colors {
    val paper = Color(0xFFF7F0DC)
    val night = Color(0xE0171724)
    val gold = Color(0xFFF0BA3B)
    val steel = Color(0xFF525C6E)
    val correct = Color(0xFF337A40)
    val cardRed = Color(0xFFBF2633)
    val caught = Color(0xFFFF8A80)
    val cardBlack = Color(0xFF1F1F29)
}

@Composable
fun pixelStyle(size: Int, color: Color = Colors.paper, shadow: Boolean = false): TextStyle {
    val assets = LocalContext.current.assets
    val family = remember { FontFamily(Font("Jersey10.ttf", assets)) }
    return TextStyle(color, size.sp, fontFamily = family, shadow = if (shadow) Shadow(Color.Black, Offset(8f, 8f)) else null)
}

/** A flat panel with a hard shadow, like a block. */
fun Modifier.block(color: Color, lit: Boolean = false) = drawBehind {
    val shadow = 4.dp.toPx()
    val line = if (lit) 4.dp.toPx() else 2.dp.toPx()
    drawRect(Color.Black.copy(alpha = 0.6f), Offset(shadow, shadow))
    drawRect(color)
    drawRect(
        if (lit) Colors.gold else Colors.paper.copy(alpha = 0.25f),
        Offset(line / 2, line / 2),
        size.copy(size.width - line, size.height - line),
        style = Stroke(line),
    )
}

enum class Arrow { LEFT, RIGHT }

@Composable
fun BlockButton(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    lit: Boolean = false,
    arrow: Arrow? = null,
    maxLines: Int = 1,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier
            .clickable(interaction, null, enabled, role = Role.Button, onClick = onClick)
            .offset { IntOffset(0, if (pressed) 3.dp.roundToPx() else 0) }
            .block(color, lit || pressed)
            .heightIn(min = 58.dp)
            .padding(horizontal = 16.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        if (arrow == Arrow.LEFT) ArrowHead(arrow)
        BasicText(text, style = pixelStyle(26).copy(textAlign = TextAlign.Center), maxLines = maxLines)
        if (arrow == Arrow.RIGHT) ArrowHead(arrow)
    }
}

@Composable
private fun ArrowHead(arrow: Arrow) = androidx.compose.foundation.Canvas(Modifier.size(10.dp, 12.dp)) {
    val (tip, base) = if (arrow == Arrow.LEFT) 0f to size.width else size.width to 0f
    drawPath(Path().apply { moveTo(tip, size.height / 2); lineTo(base, 0f); lineTo(base, size.height); close() }, Colors.paper)
}

private val GEAR = listOf(
    "...###...",
    ".#.###.#.",
    "..#####..",
    "###...###",
    "###...###",
    "###...###",
    "..#####..",
    ".#.###.#.",
    "...###...",
)

/** Drawn in pixels, as the font has no gear. */
@Composable
fun Gear(modifier: Modifier) = androidx.compose.foundation.Canvas(modifier) {
    val pixel = size.width / GEAR.size
    GEAR.forEachIndexed { y, row ->
        row.forEachIndexed { x, c ->
            // A little overlap hides the seams between pixels.
            if (c == '#') drawRect(Colors.paper, Offset(x * pixel, y * pixel), Size(pixel + 0.5f, pixel + 0.5f))
        }
    }
}
