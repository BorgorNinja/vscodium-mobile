package dev.vscodium.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vscodium.mobile.data.model.EditorTab

private val TITLEBAR_BG     = Color(0xFF323233)
private val FG_DIM          = Color(0xFF858585)
private val FG              = Color(0xFFCCCCCC)
private val ACCENT          = Color(0xFF007ACC)

/**
 * Slim title bar that mimics VS Code's title / breadcrumb area.
 *
 * The [background] is drawn BEFORE [statusBarsPadding] in the modifier chain,
 * so it extends behind the system status bar (same pattern as [StatusBar]).
 * The 42 dp height applies to the content row below the status-bar inset.
 */
@Composable
fun VSCTitleBar(
    folderName   : String?,
    activeTab    : EditorTab?,
    onSave       : () -> Unit,
    onSaveAll    : () -> Unit,
    onOpenFolder : () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isDirty = activeTab?.isDirty?.value == true

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(TITLEBAR_BG)
            .statusBarsPadding()
            .height(42.dp)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Breadcrumb: folder › file ●
        Row(
            modifier = Modifier.weight(1f).padding(start = 4.dp),
            verticalAlignment   = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (folderName != null) {
                Text(folderName, color = FG_DIM, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (activeTab != null) {
                    Text(" ›", color = FG_DIM, fontSize = 12.sp)
                    Text(
                        text     = activeTab.name,
                        color    = FG,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isDirty) {
                        Text("●", color = ACCENT, fontSize = 9.sp,
                            modifier = Modifier.padding(start = 2.dp))
                    }
                }
            } else {
                Text("VSCodium Mobile", color = FG_DIM, fontSize = 12.sp)
            }
        }

        // Save button — lit up when file is dirty
        if (activeTab != null) {
            IconButton(onClick = onSave, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.Save, "Save",
                    tint     = if (isDirty) ACCENT else FG_DIM,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // Overflow menu
        Box {
            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.MoreVert, "More", tint = FG_DIM, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text("Open Folder") },
                    leadingIcon = { Icon(Icons.Filled.FolderOpen, null) },
                    onClick = { menuExpanded = false; onOpenFolder() },
                )
                DropdownMenuItem(
                    text = { Text("Save All") },
                    leadingIcon = { Icon(Icons.Filled.Save, null) },
                    onClick = { menuExpanded = false; onSaveAll() },
                )
            }
        }
    }
}
