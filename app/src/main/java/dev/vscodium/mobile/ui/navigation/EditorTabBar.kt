package dev.vscodium.mobile.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vscodium.mobile.data.model.EditorTab

// VS Code tab palette
private val TAB_BAR_BG      = Color(0xFF252526)
private val TAB_BG_ACTIVE   = Color(0xFF1E1E1E)
private val TAB_BG_INACTIVE = Color(0xFF2D2D2D)
private val TAB_FG_ACTIVE   = Color(0xFFFFFFFF)
private val TAB_FG_INACTIVE = Color(0xFF8C8C8C)
private val TAB_INDICATOR   = Color(0xFF007ACC)   // blue top-border on active tab
private val DIRTY_DOT       = Color(0xFFE2C08D)   // warm amber dot (VS Code style)

@Composable
fun EditorTabBar(
    tabs        : List<EditorTab>,
    activeIndex : Int,
    onSelect    : (Int) -> Unit,
    onClose     : (Int) -> Unit,
) {
    LazyRow(
        modifier = Modifier
            .background(TAB_BAR_BG)
            .height(34.dp),
    ) {
        items(tabs.size) { i ->
            TabItem(
                tab      = tabs[i],
                isActive = i == activeIndex,
                onSelect = { onSelect(i) },
                onClose  = { onClose(i) },
            )
        }
    }
}

@Composable
private fun TabItem(
    tab     : EditorTab,
    isActive: Boolean,
    onSelect: () -> Unit,
    onClose : () -> Unit,
) {
    val indicator = TAB_INDICATOR
    Row(
        modifier = Modifier
            .fillMaxHeight()
            .background(if (isActive) TAB_BG_ACTIVE else TAB_BG_INACTIVE)
            .drawBehind {
                // 2 dp active indicator at the very top (VS Code style)
                if (isActive) drawRect(
                    color    = indicator,
                    topLeft  = Offset.Zero,
                    size     = Size(size.width, 2.dp.toPx()),
                )
            }
            .clickable(onClick = onSelect)
            .padding(start = 10.dp, end = 4.dp),
        verticalAlignment   = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        FileTypeBadge(tab.language)
        Text(
            text     = tab.name,
            color    = if (isActive) TAB_FG_ACTIVE else TAB_FG_INACTIVE,
            fontSize = 12.sp,
            maxLines = 1,
        )
        // Dirty indicator dot
        if (tab.isDirty.value) {
            val dot = DIRTY_DOT
            Box(modifier = Modifier.size(7.dp).drawBehind { drawCircle(dot) })
        }
        // Close button
        IconButton(onClick = onClose, modifier = Modifier.size(20.dp)) {
            Icon(
                Icons.Filled.Close, "Close \${tab.name}",
                tint     = TAB_FG_INACTIVE,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

/**
 * Small coloured badge showing the file language in 2-letter shorthand,
 * using each language's official/conventional brand colour.
 */
@Composable
private fun FileTypeBadge(language: String) {
    val (label, bg) = langBadge(language)
    Box(
        modifier = Modifier
            .width(20.dp)
            .height(13.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text       = label,
            fontSize   = 7.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color      = Color.White,
            maxLines   = 1,
        )
    }
}

private fun langBadge(lang: String): Pair<String, Color> = when (lang) {
    "kotlin"     -> "KT" to Color(0xFF7F52FF)
    "java"       -> "JV" to Color(0xFFB07219)
    "javascript" -> "JS" to Color(0xFFD4AC00)
    "typescript" -> "TS" to Color(0xFF3178C6)
    "python"     -> "PY" to Color(0xFF3572A5)
    "c"          -> "C " to Color(0xFF555555)
    "cpp"        -> "C+" to Color(0xFFF34B7D)
    "json"       -> "{}" to Color(0xFF5A8A5A)
    "xml"        -> "XM" to Color(0xFF0A70A0)
    "html"       -> "HT" to Color(0xFFE34C26)
    "css"        -> "CS" to Color(0xFF264DE4)
    "markdown"   -> "MD" to Color(0xFF083FA1)
    "shell"      -> "SH" to Color(0xFF4EAA25)
    "yaml"       -> "YM" to Color(0xFFCB171E)
    else         -> "TX" to Color(0xFF555555)
}
