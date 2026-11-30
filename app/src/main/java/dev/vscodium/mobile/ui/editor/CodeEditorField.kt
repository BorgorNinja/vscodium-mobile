package dev.vscodium.mobile.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import dev.vscodium.mobile.ui.theme.LocalSyntaxColors
import dev.vscodium.mobile.ui.theme.SyntaxColors

/**
 * A scrollable code editor: a line-number gutter on the left and a
 * syntax-highlighted [BasicTextField] on the right, both sharing a single
 * vertical scroll state so they stay in sync.
 *
 * The gutter is driven by the [TextLayoutResult] reported by the text field
 * (via `onTextLayout`) rather than a naive "one row per `\n`" assumption.
 * That keeps the numbers aligned with the actual rendered rows even when a
 * logical line wraps into multiple visual rows, and lets a logical line
 * number only appear once, next to the first visual row it occupies.
 *
 * Word wrap is honoured by switching how the text field is constrained:
 *  - wrap ON:  the field fills the available width and lines wrap normally.
 *  - wrap OFF: the field is given its intrinsic (unwrapped) width inside a
 *    horizontally scrollable container, so long lines extend sideways
 *    instead of wrapping.
 */
@Composable
fun CodeEditorField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    language: String,
    fontSize: Int,
    showLineNumbers: Boolean,
    wordWrap: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSyntaxColors.current
    val verticalScrollState = rememberScrollState()
    val horizontalScrollState = rememberScrollState()
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val highlighter = remember(language, colors) { HighlightTransformation(language, colors) }

    val textStyle = TextStyle(
        color = colors.foreground,
        fontFamily = FontFamily.Monospace,
        fontSize = fontSize.sp,
        lineHeight = (fontSize * 1.5f).sp,
    )

    Row(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(verticalScrollState)
    ) {
        if (showLineNumbers) {
            LineNumberGutter(
                text = value.text,
                layout = textLayout,
                fontSize = fontSize,
                colors = colors,
            )
        }

        val fieldModifier = if (wordWrap) {
            Modifier.fillMaxWidth()
        } else {
            // Let the field measure itself at its natural (unwrapped) width;
            // the surrounding Box scrolls horizontally to reveal overflow.
            Modifier.width(IntrinsicSize.Max).fillMaxHeight()
        }

        Box(
            modifier = Modifier
                .padding(top = 8.dp, start = 4.dp, end = 16.dp, bottom = 48.dp)
                .then(
                    if (wordWrap) Modifier.fillMaxWidth()
                    else Modifier.horizontalScroll(horizontalScrollState)
                )
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = textStyle,
                cursorBrush = SolidColor(colors.foreground),
                visualTransformation = highlighter,
                onTextLayout = { textLayout = it },
                modifier = fieldModifier,
            )
        }
    }
}

/**
 * Renders one number per *visual* row reported by [layout], but only prints
 * the logical line number on the row where that line actually starts; rows
 * that exist only because a long line wrapped get a blank label.
 *
 * Every row of the text field has the same fixed line height, so the whole
 * gutter can be a single multi-line [Text] (instead of one composable per
 * row, which gets slow on big files) and still stay aligned with the field.
 * The gutter width grows with the number of digits needed.
 */
@Composable
private fun LineNumberGutter(
    text: String,
    layout: TextLayoutResult?,
    fontSize: Int,
    colors: SyntaxColors,
) {
    val labels = remember(layout, text) { gutterLabels(text, layout) }
    val digits = maxOf(2, labels.maxDigits)
    val density = LocalDensity.current
    val width = with(density) { (digits * fontSize * 0.62f).sp.toDp() } + 14.dp

    Text(
        text = labels.text,
        color = colors.gutterText,
        fontFamily = FontFamily.Monospace,
        fontSize = fontSize.sp,
        lineHeight = (fontSize * 1.5f).sp,
        textAlign = TextAlign.End,
        softWrap = false,
        modifier = Modifier.width(width).padding(top = 8.dp, end = 4.dp),
    )
}

private class GutterLabels(val text: String, val maxDigits: Int)

private fun gutterLabels(text: String, layout: TextLayoutResult?): GutterLabels {
    val sb = StringBuilder()
    var logicalLine = 1
    if (layout == null || layout.lineCount == 0) {
        // First composition, before the text field has produced a layout:
        // one row per logical line.
        val lineCount = text.count { it == '\n' } + 1
        for (n in 1..lineCount) {
            if (n > 1) sb.append('\n')
            sb.append(n)
        }
        return GutterLabels(sb.toString(), lineCount.toString().length)
    }

    val laidOut = layout.layoutInput.text.text
    for (visualLine in 0 until layout.lineCount) {
        if (visualLine > 0) sb.append('\n')
        val start = layout.getLineStart(visualLine)
        val isLogicalStart = start == 0 || laidOut.getOrNull(start - 1) == '\n'
        if (isLogicalStart) {
            sb.append(logicalLine)
            logicalLine++
        }
    }
    return GutterLabels(sb.toString(), (logicalLine - 1).toString().length)
}
