package dev.vscodium.mobile.ui.editor

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import dev.vscodium.mobile.ui.theme.SyntaxColors

/**
 * Files longer than this are shown without highlighting. Highlighting re-runs
 * on every edit, so on a phone this keeps typing responsive in huge files.
 */
const val MAX_HIGHLIGHT_CHARS = 150_000

/**
 * Colours [text] using the lightweight regex tokenizer in [tokenize] — not a
 * full language parser, but good enough for readable code on a phone screen.
 * The result always has exactly the same length as [text], so it is safe to
 * use with [OffsetMapping.Identity].
 */
fun highlight(text: String, language: String, colors: SyntaxColors): AnnotatedString {
    if (text.isEmpty() || text.length > MAX_HIGHLIGHT_CHARS) return AnnotatedString(text)
    val spans = tokenize(text, language)
    if (spans.isEmpty()) return AnnotatedString(text)

    val keyword = SpanStyle(color = colors.keyword, fontWeight = FontWeight.SemiBold)
    val comment = SpanStyle(color = colors.comment)
    val string = SpanStyle(color = colors.string)
    val number = SpanStyle(color = colors.number)
    val function = SpanStyle(color = colors.function)
    val type = SpanStyle(color = colors.type)

    return buildAnnotatedString {
        append(text)
        for (span in spans) {
            val style = when (span.type) {
                TokenType.COMMENT -> comment
                TokenType.STRING -> string
                TokenType.NUMBER -> number
                TokenType.KEYWORD, TokenType.TAG -> keyword
                TokenType.FUNCTION, TokenType.ANNOTATION, TokenType.ATTRIBUTE -> function
                TokenType.TYPE, TokenType.PROPERTY -> type
            }
            addStyle(style, span.start, span.end)
        }
    }
}

/**
 * A [VisualTransformation] that highlights the field's text and remembers the
 * last result, so recompositions that don't change the text (cursor moves,
 * scrolling, theme-neutral recompositions) don't re-tokenize the file.
 */
class HighlightTransformation(
    private val language: String,
    private val colors: SyntaxColors,
) : VisualTransformation {
    private var lastText: String? = null
    private var lastResult: AnnotatedString = AnnotatedString("")

    override fun filter(text: AnnotatedString): TransformedText {
        val plain = text.text
        if (plain != lastText) {
            lastResult = highlight(plain, language, colors)
            lastText = plain
        }
        return TransformedText(lastResult, OffsetMapping.Identity)
    }
}
