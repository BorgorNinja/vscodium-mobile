package dev.vscodium.mobile.ui.editor

import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * Pure-Kotlin tokenizer used by the syntax highlighter. It has no Compose or
 * Android dependencies so it can be unit-tested on the JVM.
 *
 * Each language is a single combined regex (one alternative per token kind,
 * ordered by priority) that is scanned once over the text. Because matches
 * never overlap, strings and comments naturally swallow anything inside
 * them, so there is no per-character "already taken" bookkeeping.
 */

/** Semantic category of a highlighted span; mapped to theme colours by the highlighter. */
enum class TokenType { COMMENT, STRING, NUMBER, KEYWORD, FUNCTION, TYPE, TAG, ATTRIBUTE, PROPERTY, ANNOTATION }

/** A highlighted range: [start] inclusive, [end] exclusive. */
data class TokenSpan(val start: Int, val end: Int, val type: TokenType)

/** Returns sorted, non-overlapping spans for [text], or an empty list if the language is unknown. */
fun tokenize(text: String, language: String): List<TokenSpan> {
    if (text.isEmpty()) return emptyList()
    return try {
        if (language == "xml" || language == "html") {
            tokenizeMarkup(text)
        } else {
            val grammar = grammarFor(language) ?: return emptyList()
            ArrayList<TokenSpan>().also { grammar.tokenize(text, it) }
        }
    } catch (e: StackOverflowError) {
        emptyList() // pathological input for the regex engine: fall back to plain text
    } catch (e: RuntimeException) {
        emptyList() // never let a highlighting bug take the editor down
    }
}

// ── Grammar plumbing ─────────────────────────────────────────────────────────

private class Rule(val type: TokenType, val pattern: String)

private class Grammar(rules: List<Rule>) {
    private val types: List<TokenType> = rules.map { it.type }
    private val regex: Regex

    init {
        for (r in rules) {
            // Group numbers below rely on every rule being exactly one capturing group.
            require(Pattern.compile(r.pattern).matcher("").groupCount() == 0) {
                "Rule for ${r.type} must not contain capturing groups: ${r.pattern}"
            }
        }
        regex = Regex(rules.joinToString("|") { "(${it.pattern})" }, RegexOption.MULTILINE)
    }

    fun tokenize(text: String, out: MutableList<TokenSpan>) {
        for (m in regex.findAll(text)) {
            if (m.value.isEmpty()) continue
            val groups = m.groups
            for (i in types.indices) {
                if (groups[i + 1] != null) {
                    out += TokenSpan(m.range.first, m.range.last + 1, types[i])
                    break
                }
            }
        }
    }
}

private val grammars = ConcurrentHashMap<String, Grammar>()

private fun grammarFor(language: String): Grammar? {
    grammars[language]?.let { return it }
    val rules = rulesFor(language) ?: return null
    return Grammar(rules).also { grammars[language] = it }
}

// ── Regex building blocks ────────────────────────────────────────────────────

/** Keyword alternation; the lookbehind stops `obj.from(...)` / `x.data` being coloured as keywords. */
private fun words(list: List<String>) = "(?<!\\.)\\b(?:${list.joinToString("|")})\\b"

/**
 * A quoted string using the "unrolled loop" form. Unterminated strings end at the line break
 * (unless [multiline]) so typing a quote doesn't recolour the rest of the file.
 */
private fun quoted(q: String, multiline: Boolean = false): String {
    val body = if (multiline) "[^$q\\\\]" else "[^$q\\\\\\n]"
    // Possessive quantifiers: no backtracking (so a key like "http://x" can't be cut short at the
    // colon by a following lookahead) and no deep regex recursion on very long literals.
    return "$q$body*+(?:\\\\[\\s\\S]$body*+)*+$q?+"
}

private fun triple(q: String) = "$q$q$q[\\s\\S]*?(?:$q$q$q|\\z)"

private const val BLOCK_COMMENT = "/\\*[\\s\\S]*?(?:\\*/|\\z)"
private const val C_NUMBER =
    "\\b(?:0[xX][0-9a-fA-F_]+|0[bB][01_]+|\\d[\\d_]*(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)[uUlLfFdD]{0,2}\\b"
private const val TYPE_NAME = "\\b[A-Z][A-Za-z0-9_]*\\b"
private const val CALL = "\\b[A-Za-z_]\\w*(?=[ \\t]*\\()"

// ── Keyword tables ───────────────────────────────────────────────────────────

private val KOTLIN = listOf(
    "abstract", "annotation", "as", "break", "by", "catch", "class", "companion", "const", "constructor",
    "continue", "crossinline", "data", "do", "else", "enum", "external", "false", "final", "finally", "for",
    "fun", "if", "import", "in", "infix", "init", "inline", "inner", "interface", "internal", "is", "lateinit",
    "noinline", "null", "object", "open", "operator", "override", "package", "private", "protected", "public",
    "reified", "return", "sealed", "super", "suspend", "tailrec", "this", "throw", "true", "try", "typealias",
    "val", "var", "vararg", "when", "while",
)
private val JAVA = listOf(
    "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
    "default", "do", "double", "else", "enum", "extends", "false", "final", "finally", "float", "for", "goto",
    "if", "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "null", "package",
    "private", "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized",
    "this", "throw", "throws", "transient", "true", "try", "var", "void", "volatile", "while",
)
private val JS = listOf(
    "async", "await", "break", "case", "catch", "class", "const", "continue", "debugger", "default", "delete",
    "do", "else", "export", "extends", "false", "finally", "for", "from", "function", "if", "import", "in",
    "instanceof", "let", "new", "null", "of", "return", "static", "super", "switch", "this", "throw", "true",
    "try", "typeof", "undefined", "var", "void", "while", "with", "yield",
)
private val TS = JS + listOf(
    "abstract", "any", "as", "boolean", "declare", "enum", "implements", "interface", "is", "keyof",
    "namespace", "never", "number", "private", "protected", "public", "readonly", "string", "type", "unknown",
)
private val C_KW = listOf(
    "NULL", "auto", "break", "case", "char", "const", "continue", "default", "do", "double", "else", "enum",
    "extern", "false", "float", "for", "goto", "if", "inline", "int", "long", "register", "restrict", "return",
    "short", "signed", "sizeof", "static", "struct", "switch", "true", "typedef", "union", "unsigned", "void",
    "volatile", "while",
)
private val CPP_KW = C_KW + listOf(
    "alignas", "alignof", "and", "bool", "catch", "class", "concept", "constexpr", "const_cast", "co_await",
    "co_return", "co_yield", "decltype", "delete", "dynamic_cast", "explicit", "export", "final", "friend",
    "mutable", "namespace", "new", "noexcept", "not", "nullptr", "operator", "or", "override", "private",
    "protected", "public", "reinterpret_cast", "requires", "static_assert", "static_cast", "template", "this",
    "throw", "try", "typeid", "typename", "using", "virtual",
)
private val PYTHON = listOf(
    "False", "None", "True", "and", "as", "assert", "async", "await", "break", "class", "cls", "continue",
    "def", "del", "elif", "else", "except", "finally", "for", "from", "global", "if", "import", "in", "is",
    "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "self", "try", "while", "with", "yield",
)
private val SHELL = listOf(
    "alias", "break", "case", "cd", "continue", "declare", "do", "done", "echo", "elif", "else", "esac", "eval",
    "exec", "exit", "export", "fi", "for", "function", "if", "in", "local", "printf", "read", "readonly",
    "return", "select", "set", "shift", "source", "then", "trap", "unset", "until", "while",
)

// ── Per-language rules ───────────────────────────────────────────────────────

private fun cLike(
    keywords: List<String>,
    tripleQuoted: Boolean = false,
    backtick: Boolean = false,
    preprocessor: Boolean = false,
    annotations: Boolean = false,
): List<Rule> {
    val rules = ArrayList<Rule>()
    rules += Rule(TokenType.COMMENT, "//[^\\n]*|$BLOCK_COMMENT")
    if (preprocessor) {
        rules += Rule(TokenType.KEYWORD, "^[ \\t]*#[ \\t]*[a-z]+")
        rules += Rule(TokenType.STRING, "(?<=#include)[ \\t]*<[^>\\n]*>")
    }
    val strings = ArrayList<String>()
    if (tripleQuoted) strings += triple("\"")
    strings += quoted("\"")
    strings += quoted("'")
    if (backtick) strings += quoted("`", multiline = true)
    rules += Rule(TokenType.STRING, strings.joinToString("|"))
    if (annotations) {
        rules += Rule(TokenType.ANNOTATION, "(?<![\\w)\\]])@[A-Za-z_]\\w*(?:\\.[A-Za-z_]\\w*)*")
    }
    rules += Rule(TokenType.NUMBER, C_NUMBER)
    rules += Rule(TokenType.KEYWORD, words(keywords))
    rules += Rule(TokenType.TYPE, TYPE_NAME)
    rules += Rule(TokenType.FUNCTION, CALL)
    return rules
}

private fun rulesFor(language: String): List<Rule>? = when (language) {
    "kotlin" -> cLike(KOTLIN, tripleQuoted = true, annotations = true)
    "java" -> cLike(JAVA, tripleQuoted = true, annotations = true)
    "javascript" -> cLike(JS, backtick = true)
    "typescript" -> cLike(TS, backtick = true, annotations = true)
    "c" -> cLike(C_KW, preprocessor = true)
    "cpp" -> cLike(CPP_KW, preprocessor = true)

    "python" -> listOf(
        Rule(TokenType.COMMENT, "#[^\\n]*"),
        Rule(
            TokenType.STRING,
            "(?<!\\w)(?:[rRbBuUfF]{1,2})?(?:${triple("\"")}|${triple("'")}|${quoted("\"")}|${quoted("'")})",
        ),
        Rule(TokenType.ANNOTATION, "(?<![\\w)\\]])@[A-Za-z_][\\w.]*"),
        Rule(
            TokenType.NUMBER,
            "\\b(?:0[xX][0-9a-fA-F_]+|0[bB][01_]+|0[oO][0-7_]+|\\d[\\d_]*(?:\\.\\d*)?(?:[eE][+-]?\\d+)?[jJ]?)\\b",
        ),
        Rule(TokenType.KEYWORD, words(PYTHON)),
        Rule(TokenType.TYPE, TYPE_NAME),
        Rule(TokenType.FUNCTION, CALL),
    )

    "shell" -> listOf(
        Rule(TokenType.COMMENT, "(?<!\\S)#[^\\n]*"),
        Rule(TokenType.PROPERTY, "[$]\\{[^}\\n]*\\}?|[$][A-Za-z_]\\w*|[$][0-9@#?*!$-]"),
        Rule(TokenType.STRING, "${quoted("\"", multiline = true)}|'[^']*'?"),
        Rule(TokenType.NUMBER, "\\b\\d+\\b"),
        Rule(TokenType.KEYWORD, words(SHELL)),
        Rule(TokenType.FUNCTION, "\\b[A-Za-z_][\\w-]*(?=[ \\t]*\\(\\))"),
    )

    "json" -> listOf(
        Rule(TokenType.COMMENT, "//[^\\n]*|$BLOCK_COMMENT"),
        Rule(TokenType.PROPERTY, "${quoted("\"")}(?=[ \\t\\r\\n]*:)"),
        Rule(TokenType.STRING, quoted("\"")),
        Rule(TokenType.NUMBER, "-?\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?\\b"),
        Rule(TokenType.KEYWORD, "\\b(?:true|false|null)\\b"),
    )

    "yaml" -> listOf(
        Rule(TokenType.COMMENT, "(?<!\\S)#[^\\n]*"),
        Rule(TokenType.PROPERTY, "(?<![\\w.-])[A-Za-z_][\\w.\\-/]*(?=[ \\t]*:(?:[ \\t]|[\\r\\n]|\\z))"),
        Rule(TokenType.STRING, "(?<!\\w)(?:${quoted("\"")}|${quoted("'")})"),
        Rule(TokenType.NUMBER, "(?<![\\w.-])-?\\d+(?:\\.\\d+)?(?![\\w.-])"),
        Rule(TokenType.KEYWORD, "\\b(?:true|false|null)\\b"),
    )

    "css" -> listOf(
        Rule(TokenType.COMMENT, BLOCK_COMMENT),
        Rule(TokenType.STRING, "${quoted("\"")}|${quoted("'")}"),
        Rule(TokenType.KEYWORD, "@[\\w-]+|!\\s*important\\b"),
        Rule(TokenType.NUMBER, "#[0-9a-fA-F]{3,8}(?![\\w-])"),
        Rule(TokenType.NUMBER, "(?<![\\w-])-?(?:\\d+\\.?\\d*|\\.\\d+)(?:%|[a-zA-Z]+)?"),
        Rule(TokenType.TYPE, "[.#][A-Za-z_-][\\w-]*"),
        Rule(TokenType.PROPERTY, "(?<![\\w-])-{0,2}[A-Za-z][\\w-]*(?=[ \\t]*:[^;{}]*[;}])"),
        Rule(TokenType.FUNCTION, "(?<![\\w-])[A-Za-z-]+(?=\\()"),
    )

    "markdown" -> listOf(
        Rule(TokenType.STRING, "^[ \\t]*```[\\s\\S]*?(?:^[ \\t]*```[^\\n]*|\\z)"),
        Rule(TokenType.KEYWORD, "^#{1,6}[ \\t].*"),
        Rule(TokenType.COMMENT, "^[ \\t]*>.*"),
        Rule(TokenType.STRING, "`[^`\\n]+`"),
        Rule(TokenType.TYPE, "\\*\\*[^*\\n]+\\*\\*|__[^_\\n]+__"),
        Rule(TokenType.FUNCTION, "!?\\[[^\\]\\n]*\\]\\([^)\\n]*\\)"),
        Rule(TokenType.NUMBER, "^[ \\t]*(?:[-*+]|\\d+[.)])(?=[ \\t])"),
    )

    else -> null
}

// ── XML / HTML (hand-written scanner: tags need real state, not a flat regex) ─

private val MARKUP_STOPS = charArrayOf('<', '&')

private fun tokenizeMarkup(text: String): List<TokenSpan> {
    val out = ArrayList<TokenSpan>()
    val n = text.length
    var i = 0
    while (i < n) {
        i = text.indexOfAny(MARKUP_STOPS, i)
        if (i < 0) break

        if (text[i] == '&') {
            // Entity: &amp; &#38; &#x26;
            var j = i + 1
            if (j < n && text[j] == '#') {
                j++
                if (j < n && (text[j] == 'x' || text[j] == 'X')) j++
            }
            val s = j
            while (j < n && j - s < 10 && text[j].isLetterOrDigit()) j++
            if (j > s && j < n && text[j] == ';') {
                out += TokenSpan(i, j + 1, TokenType.NUMBER)
                i = j + 1
            } else {
                i++
            }
            continue
        }

        // text[i] == '<'
        when {
            text.startsWith("<!--", i) -> {
                val close = text.indexOf("-->", i + 4)
                val end = if (close < 0) n else close + 3
                out += TokenSpan(i, end, TokenType.COMMENT)
                i = end
            }
            text.startsWith("<![CDATA[", i) -> {
                val close = text.indexOf("]]>", i + 9)
                val end = if (close < 0) n else close + 3
                out += TokenSpan(i, end, TokenType.STRING)
                i = end
            }
            i + 1 < n && (text[i + 1] == '!' || text[i + 1] == '?') -> {
                val close = text.indexOf('>', i + 2)
                val end = if (close < 0) n else close + 1
                out += TokenSpan(i, end, TokenType.KEYWORD)
                i = end
            }
            i + 1 < n && (text[i + 1].isLetter() || (text[i + 1] == '/' && i + 2 < n && text[i + 2].isLetter())) -> {
                i = scanTag(text, i, out)
            }
            else -> i++
        }
    }
    return out
}

/** Scans one tag starting at the '<' at [start]; returns the index just past what was consumed. */
private fun scanTag(text: String, start: Int, out: MutableList<TokenSpan>): Int {
    val n = text.length
    var j = start + 1
    if (text[j] == '/') j++
    while (j < n && (text[j].isLetterOrDigit() || text[j] == ':' || text[j] == '.' || text[j] == '_' || text[j] == '-')) j++
    out += TokenSpan(start, j, TokenType.TAG)

    loop@ while (j < n) {
        val ch = text[j]
        when {
            ch == '>' -> {
                out += TokenSpan(j, j + 1, TokenType.TAG)
                j++
                break@loop
            }
            ch == '/' && j + 1 < n && text[j + 1] == '>' -> {
                out += TokenSpan(j, j + 2, TokenType.TAG)
                j += 2
                break@loop
            }
            ch == '<' -> break@loop // malformed: a new tag starts here, don't swallow it
            ch == '"' || ch == '\'' -> {
                val close = text.indexOf(ch, j + 1)
                val end = if (close < 0) n else close + 1
                out += TokenSpan(j, end, TokenType.STRING)
                j = end
            }
            ch.isLetter() || ch == '_' || ch == ':' || ch == '@' -> {
                val s = j
                while (j < n && (text[j].isLetterOrDigit() || text[j] == '_' || text[j] == ':' ||
                        text[j] == '.' || text[j] == '-' || text[j] == '@')
                ) j++
                out += TokenSpan(s, j, TokenType.ATTRIBUTE)
            }
            else -> j++
        }
    }
    return j
}
