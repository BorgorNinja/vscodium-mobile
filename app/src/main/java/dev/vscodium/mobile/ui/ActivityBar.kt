package dev.vscodium.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

private val ACTIVITY_BG      = Color(0xFF333333)
private val ICON_ACTIVE      = Color(0xFFCCCCCC)
private val ICON_INACTIVE    = Color(0xFF666666)
private val ACTIVE_BORDER    = Color(0xFFCCCCCC)

/**
 * VS Code-style activity bar: a narrow strip of icon buttons on the left edge.
 *
 * The active icon gets a left-edge indicator bar (like the desktop app).
 * Search is shown but disabled until implemented.
 */
@Composable
fun ActivityBar(
    explorerActive : Boolean,
    settingsActive : Boolean,
    terminalActive : Boolean,
    onExplorerClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onTerminalClick: () -> Unit,
    gitActive      : Boolean = false,
    onGitClick     : () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .width(44.dp)
            .fillMaxHeight()
            .background(ACTIVITY_BG),
        horizontalAlignment  = Alignment.CenterHorizontally,
        verticalArrangement  = Arrangement.SpaceBetween,
    ) {
        // Top: file-centric actions
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ActivityIcon(
                icon    = Icons.Filled.Folder,
                label   = "Explorer",
                active  = explorerActive,
                onClick = onExplorerClick,
            )
            ActivityIcon(
                icon    = Icons.Filled.Search,
                label   = "Search",
                active  = false,
                onClick = {},
                enabled = false,
            )
        }

        // Bottom: environment / settings
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ActivityIcon(
                icon    = Icons.Filled.Share,
                label   = "Source Control",
                active  = gitActive,
                onClick = onGitClick,
            )
            ActivityIcon(
                icon    = Icons.Filled.Terminal,
                label   = "Terminal",
                active  = terminalActive,
                onClick = onTerminalClick,
            )
            ActivityIcon(
                icon    = Icons.Filled.Settings,
                label   = "Settings",
                active  = settingsActive,
                onClick = onSettingsClick,
            )
        }
    }
}

@Composable
private fun ActivityIcon(
    icon   : ImageVector,
    label  : String,
    active : Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Box(
        modifier = Modifier.width(44.dp).height(44.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Active indicator: thin left-edge bar
        if (active) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(2.dp)
                    .height(20.dp)
                    .background(ACTIVE_BORDER),
            )
        }
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
            Icon(
                imageVector      = icon,
                contentDescription = label,
                modifier         = Modifier.size(22.dp),
                tint = when {
                    !enabled -> ICON_INACTIVE.copy(alpha = 0.3f)
                    active   -> ICON_ACTIVE
                    else     -> ICON_INACTIVE
                },
            )
        }
    }
}
