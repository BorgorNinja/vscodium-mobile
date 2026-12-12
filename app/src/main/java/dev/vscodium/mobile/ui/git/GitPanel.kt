package dev.vscodium.mobile.ui.git

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.vscodium.mobile.data.git.ChangeKind
import dev.vscodium.mobile.data.git.FileChange

@Composable
fun GitPanel(vm: GitViewModel, modifier: Modifier = Modifier) {
    var showClone by remember { mutableStateOf(false) }
    var showInit by remember { mutableStateOf(false) }
    var showNewBranch by remember { mutableStateOf(false) }
    var commitText by remember { mutableStateOf("") }
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }
    val st = vm.status
    val selectedDir = vm.selected

    Column(modifier = modifier.fillMaxSize().padding(12.dp)) {
        Text("Source Control", style = MaterialTheme.typography.titleMedium)

        if (vm.repos.isEmpty()) {
            Text("No repositories.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showClone = true }) { Text("Clone") }
                OutlinedButton(onClick = { showInit = true }) { Text("Init") }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                vm.repos.forEach { dir ->
                    OutlinedButton(onClick = { vm.select(dir) }) {
                        Text(dir.name + if (dir.path == selectedDir?.path) " ●" else "")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { showClone = true }) { Text("Clone") }
                OutlinedButton(onClick = { showInit = true }) { Text("Init") }
                OutlinedButton(onClick = { vm.refresh() }, enabled = !vm.busy) { Text("Refresh") }
            }

            st?.let { s ->
                Text(
                    "Branch: ${s.branch ?: "detached"}   ↑${s.ahead} ↓${s.behind}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(modifier = Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { vm.pull() }, enabled = !vm.busy) { Text("Pull") }
                    Button(onClick = { vm.push() }, enabled = !vm.busy) { Text("Push") }
                    OutlinedButton(onClick = { vm.fetch() }, enabled = !vm.busy) { Text("Fetch") }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                LazyColumn(modifier = Modifier.weight(1f, fill = true)) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Changes (${s.changes.size})", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.stageAll() }, enabled = s.unstaged.isNotEmpty()) { Text("Stage all") }
                        }
                    }
                    if (s.staged.isNotEmpty()) item { SectionHeader("Staged") }
                    items(s.staged) { ChangeRow(it, selectedPaths, { p -> selectedPaths = toggle(selectedPaths, p) }, { vm.showDiff(it.path, true) }) }
                    if (s.unstaged.isNotEmpty()) item { SectionHeader("Unstaged") }
                    items(s.unstaged) { ChangeRow(it, selectedPaths, { p -> selectedPaths = toggle(selectedPaths, p) }, { vm.showDiff(it.path, false) }) }

                    if (selectedPaths.isNotEmpty()) item {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                            OutlinedButton(onClick = { vm.stage(selectedPaths.toList()); selectedPaths = emptySet() }) { Text("Stage") }
                            OutlinedButton(onClick = { vm.unstage(selectedPaths.toList()); selectedPaths = emptySet() }) { Text("Unstage") }
                            OutlinedButton(onClick = { vm.discard(selectedPaths.toList()); selectedPaths = emptySet() }) { Text("Discard") }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = commitText,
                            onValueChange = { commitText = it },
                            label = { Text("Commit message") },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                        Button(
                            onClick = {
                                vm.commit(commitText, AUTHOR_NAME, AUTHOR_EMAIL) { commitText = "" }
                            },
                            enabled = !vm.busy && commitText.isNotBlank() && s.staged.isNotEmpty(),
                            modifier = Modifier.padding(vertical = 6.dp),
                        ) { Text("Commit") }
                    }

                    item { HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp)) }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Branches", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { showNewBranch = true }) { Text("New") }
                        }
                    }
                    items(vm.branches) { b ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { vm.checkout(b) }, enabled = b != s.branch, modifier = Modifier.weight(1f)) {
                                Text(if (b == s.branch) "● $b" else b)
                            }
                            if (b != s.branch) TextButton(onClick = { vm.deleteBranch(b, force = false) }) { Text("Delete") }
                        }
                    }

                    item { HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp)) }
                    item { Text("History", style = MaterialTheme.typography.labelLarge) }
                    items(vm.log) { c ->
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(c.message, style = MaterialTheme.typography.bodyMedium)
                            Text("${c.shortId} · ${c.author}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        vm.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
        vm.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
        if (vm.busy) Text("Working…", style = MaterialTheme.typography.bodySmall)
    }

    vm.diffText?.let { diff ->
        AlertDialog(
            onDismissRequest = { vm.clearDiff() },
            confirmButton = { TextButton(onClick = { vm.clearDiff() }) { Text("Close") } },
            title = { Text("Diff") },
            text = {
                LazyColumn(modifier = Modifier.height(360.dp)) {
                    items(diff.lines()) { line ->
                        Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
        )
    }

    if (showClone) CloneDialog(
        onDismiss = { showClone = false },
        onClone = { url, name, branch -> vm.clone(url, name, branch); showClone = false },
    )
    if (showInit) NameDialog("Init repository", "Folder name", onDismiss = { showInit = false }) { vm.init(it); showInit = false }
    if (showNewBranch) NameDialog("New branch", "Branch name", onDismiss = { showNewBranch = false }) { vm.createBranch(it); showNewBranch = false }
}

@Composable
private fun SectionHeader(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun ChangeRow(
    change: FileChange,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onOpenDiff: (FileChange) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = change.path in selected, onCheckedChange = { onToggle(change.path) })
        TextButton(onClick = { onOpenDiff(change) }, modifier = Modifier.weight(1f)) {
            Text("${change.kind.badge()}  ${change.path}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun ChangeKind.badge(): String = when (this) {
    ChangeKind.ADDED -> "A"
    ChangeKind.MODIFIED -> "M"
    ChangeKind.DELETED -> "D"
    ChangeKind.UNTRACKED -> "U"
    ChangeKind.CONFLICTING -> "!"
}

private fun toggle(set: Set<String>, item: String): Set<String> = if (item in set) set - item else set + item

@Composable
private fun CloneDialog(onDismiss: () -> Unit, onClone: (String, String, String?) -> Unit) {
    var url by remember { mutableStateOf("https://github.com/") }
    var name by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onClone(url, name, branch) }, enabled = url.isNotBlank()) { Text("Clone") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Clone repository") },
        text = {
            Column {
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("HTTPS URL") }, singleLine = true)
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Folder (optional)") }, singleLine = true)
                OutlinedTextField(value = branch, onValueChange = { branch = it }, label = { Text("Branch (optional)") }, singleLine = true)
            }
        },
    )
}

@Composable
private fun NameDialog(title: String, label: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onConfirm(value) }, enabled = value.isNotBlank()) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text(title) },
        text = { OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(label) }, singleLine = true) },
    )
}

// Commit identity. Replace with values from Settings in a follow-up.
private const val AUTHOR_NAME = "VSCodium Mobile"
private const val AUTHOR_EMAIL = "mobile@vscodium.local"
