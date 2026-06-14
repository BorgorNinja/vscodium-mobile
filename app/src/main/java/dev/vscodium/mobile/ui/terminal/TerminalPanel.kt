package dev.vscodium.mobile.ui.terminal

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.vscodium.mobile.terminal.TerminalViewModel
import dev.vscodium.mobile.terminal.TermuxConnectionState

// ── Termux-like dark palette ────────────────────────────────────────────────
private val TERM_BG        = Color(0xFF1A1A1A)
private val TERM_HEADER_BG = Color(0xFF252526)
private val TERM_INPUT_BG  = Color(0xFF1E1E1E)
private val TERM_TEXT      = Color(0xFFCCCCCC)
private val TERM_GREEN     = Color(0xFF4CAF50)
private val TERM_PROMPT    = Color(0xFF66BB6A)
private val TERM_ERROR     = Color(0xFFEF5350)
private val TERM_DIM       = Color(0xFF666666)

/**
 * Strips ANSI / VT100 escape sequences so raw terminal output renders cleanly
 * in a Compose Text() without littering the display with control characters.
 */
private fun stripAnsi(raw: String): String =
    raw.replace(Regex("\u001B\\[[0-9;?]*[A-Za-z]"), "")
       .replace(Regex("\u001B[()][AB012]"), "")
       .replace(Regex("\u001B[=>]"), "")
       .replace("\r\n", "\n")
       .replace("\r", "\n")

@Composable
fun TerminalPanel(
    modifier: Modifier = Modifier,
    currentFolder: String? = null,
) {
    val context   = LocalContext.current
    val viewModel: TerminalViewModel = viewModel()
    val rawOutput by viewModel.output.collectAsState()
    val state     by viewModel.connectionState.collectAsState()
    val error     by viewModel.error.collectAsState()
    val history   by viewModel.history.collectAsState()
    val installed = remember { viewModel.isTermuxInstalled(context) }

    var input   by remember { mutableStateOf("") }
    var histIdx by remember { mutableStateOf(-1) }
    val scroll  = rememberScrollState()
    val output  = remember(rawOutput) { stripAnsi(rawOutput) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) viewModel.launchSession(context, currentFolder) }

    LaunchedEffect(output) { scroll.animateScrollTo(scroll.maxValue) }

    Column(modifier = modifier.background(TERM_BG)) {

        // ── Header ──────────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TERM_HEADER_BG)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                "TERMINAL",
                color = TERM_DIM,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 1.5.sp,
                modifier = Modifier.weight(1f),
            )
            if (currentFolder != null && state == TermuxConnectionState.CONNECTED) {
                Text(
                    "~/${currentFolder.substringAfterLast("/")}",
                    color = TERM_PROMPT,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                )
            }
            Surface(
                color = when (state) {
                    TermuxConnectionState.CONNECTED  -> Color(0xFF1B5E20)
                    TermuxConnectionState.CONNECTING -> Color(0xFF1A237E)
                    TermuxConnectionState.ERROR      -> Color(0xFFB71C1C)
                    else                             -> Color(0xFF333333)
                },
                shape = RoundedCornerShape(3.dp),
            ) {
                Text(
                    state.chipLabel(),
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            IconButton(onClick = { viewModel.clearOutput() }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Filled.ClearAll, "Clear", tint = TERM_DIM, modifier = Modifier.size(16.dp))
            }
            if (state == TermuxConnectionState.CONNECTED) {
                IconButton(onClick = { viewModel.disconnect() }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Filled.Stop, "Stop", tint = TERM_ERROR, modifier = Modifier.size(16.dp))
                }
            } else {
                IconButton(
                    onClick = {
                        if (viewModel.hasPermission(context)) {
                            viewModel.launchSession(context, currentFolder)
                        } else {
                            permLauncher.launch(viewModel.permissionName())
                        }
                    },
                    enabled = installed,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(Icons.Filled.PlayArrow, "Start", tint = TERM_GREEN, modifier = Modifier.size(16.dp))
                }
            }
        }

        HorizontalDivider(color = Color(0xFF333333), thickness = 0.5.dp)

        // ── Output — heightIn keeps it visible even when keyboard is open ──
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp, max = 220.dp)
                .verticalScroll(scroll)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = when {
                    !installed    -> "Termux not installed. Install Termux to use the terminal."
                    error != null -> error.orEmpty()
                    output.isEmpty() ->
                        "▶  tap ▶ to start a session" +
                        if (currentFolder != null) "\n   will cd to: $currentFolder" else ""
                    else -> output
                },
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize   = 13.sp,
                    lineHeight = 19.sp,
                    color = when {
                        !installed || error != null -> TERM_ERROR
                        output.isEmpty()            -> TERM_DIM
                        else                        -> TERM_TEXT
                    },
                ),
            )
        }

        HorizontalDivider(color = Color(0xFF333333), thickness = 0.5.dp)

        // ── Quick-keys row (only while connected) ───────────────────────────
        if (state == TermuxConnectionState.CONNECTED) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(TERM_HEADER_BG)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val btnStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = TERM_TEXT)
                val btnPad   = PaddingValues(horizontal = 7.dp, vertical = 0.dp)

                @Composable
                fun Key(label: String, action: () -> Unit) {
                    TextButton(onClick = action, contentPadding = btnPad, modifier = Modifier.height(26.dp)) {
                        Text(label, style = btnStyle)
                    }
                }

                Key("Tab")    { viewModel.sendRaw("\t") }
                Key("Ctrl+C") { viewModel.sendRaw("\u0003") }
                Key("Ctrl+D") { viewModel.sendRaw("\u0004") }
                Key("↑") {
                    if (history.isNotEmpty()) {
                        histIdx = (histIdx + 1).coerceAtMost(history.lastIndex)
                        input = history[histIdx]
                    }
                }
                Key("↓") {
                    if (histIdx > 0) { histIdx--; input = history[histIdx] }
                    else { histIdx = -1; input = "" }
                }
                Key("~")    { input += "~/" }
                Key("/")    { input += "/" }
                Key("|")    { input += " | " }
                Key("&&")   { input += " && " }
                Key("ls")   { viewModel.sendCommand("ls"); input = "" }
                Key("pwd")  { viewModel.sendCommand("pwd"); input = "" }
                Key("clear"){ viewModel.clearOutput(); viewModel.sendRaw("clear\n") }
            }
            HorizontalDivider(color = Color(0xFF333333), thickness = 0.5.dp)
        }

        // ── Input row ───────────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TERM_INPUT_BG)
                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("$", color = TERM_PROMPT, fontFamily = FontFamily.Monospace, fontSize = 14.sp)

            BasicTextField(
                value = input,
                onValueChange = { input = it; histIdx = -1 },
                modifier = Modifier.weight(1f),
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize   = 13.sp,
                    color      = TERM_TEXT,
                ),
                singleLine    = true,
                enabled       = state == TermuxConnectionState.CONNECTED,
                cursorBrush   = SolidColor(TERM_GREEN),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (input.isNotBlank()) {
                        viewModel.sendCommand(input)
                        input = ""; histIdx = -1
                    }
                }),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth()) {
                        if (input.isEmpty()) {
                            Text(
                                "type a command…",
                                color = TERM_DIM,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                            )
                        }
                        inner()
                    }
                },
            )

            IconButton(
                onClick = {
                    if (input.isNotBlank()) {
                        viewModel.sendCommand(input)
                        input = ""; histIdx = -1
                    }
                },
                enabled  = state == TermuxConnectionState.CONNECTED,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Filled.Send, "Send",
                    tint = if (state == TermuxConnectionState.CONNECTED) TERM_GREEN else TERM_DIM,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun TermuxConnectionState.chipLabel() = when (this) {
    TermuxConnectionState.DISCONNECTED -> "offline"
    TermuxConnectionState.CONNECTING   -> "connecting…"
    TermuxConnectionState.CONNECTED    -> "● live"
    TermuxConnectionState.ERROR        -> "✕ error"
}
