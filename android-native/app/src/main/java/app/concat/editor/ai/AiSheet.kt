// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ai

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.concat.editor.tr
import app.concat.editor.ui.components.AccentButton
import app.concat.editor.ui.components.ChoiceChip
import app.concat.editor.ui.components.ConcatIcon
import app.concat.editor.ui.components.GhostButton
import app.concat.editor.ui.components.PanelLabel
import app.concat.editor.ui.components.ToolPanel
import app.concat.editor.ui.editor.EditorViewModel
import app.concat.editor.ui.icons.ConcatIcons
import app.concat.editor.ui.theme.ConcatColors
import app.concat.editor.ui.theme.ConcatType
import app.concat.editor.ui.theme.Spacing

private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** The AI edit assistant: say what you want, the AI does it with the editor's own edits. */
@Composable
fun AiSheet(ai: AiViewModel, editor: EditorViewModel, onDismiss: () -> Unit) {
    val state by ai.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val shop = remember { CreditShop(context.applicationContext) }
    val packs by shop.packs.collectAsStateWithLifecycle()
    val shopNote by shop.note.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf(false) }
    val list = rememberLazyListState()

    DisposableEffect(Unit) {
        shop.start()
        onDispose { shop.end() }
    }
    LaunchedEffect(shopNote) { if (shopNote != null) ai.refresh() }
    // Back from the browser after the ChatGPT sign-in: show it.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) ai.refresh() }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o) }
    }
    LaunchedEffect(state.lines.size) { if (state.lines.isNotEmpty()) list.animateScrollToItem(state.lines.size - 1) }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) ai.send(editor, said)
    }

    ToolPanel(
        tr("AI edit"),
        onClose = onDismiss,
        scroll = false,
        actions = {
            GhostButton(if (settings) tr("Chat") else tr("AI settings"), onClick = { settings = !settings }, icon = ConcatIcons.Settings, height = 32.dp)
        },
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            // Which AI answers.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(Brush.linearGradient(listOf(ConcatColors.accent, Color(0xFF9B7BFF)))),
                    contentAlignment = Alignment.Center,
                ) { ConcatIcon(ConcatIcons.Wand, tint = ConcatColors.onAccent, size = 15.dp) }
                Text(engineLine(state), style = ConcatType.label.copy(fontSize = 12.sp), color = ConcatColors.fgMuted, maxLines = 1, modifier = Modifier.padding(start = Spacing.sm).weight(1f))
                // Always in sight: the sign-in the settings box below may hold out of view.
                if (state.engine == AiSettings.CHATGPT && state.chatgptEmail == null) {
                    AccentButton(
                        if (state.signingIn) tr("Waiting for the browser…") else tr("Sign in with ChatGPT"),
                        enabled = !state.signingIn, onClick = ai::signInChatgpt, icon = ConcatIcons.ArrowUpRight, height = 34.dp,
                    )
                }
            }

            if (settings || (!state.thinking && !AiSettings.ready(context, state.engine))) {
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    AiSettingsBody(state, ai, packs, shopNote, onBuy = { p -> context.activity()?.let { shop.buy(it, p) } })
                }
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 80.dp), state = list, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    if (state.lines.isEmpty()) item {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            PanelLabel(tr("Say what you want. The AI edits, sets the music and the export for you."))
                            for (s in SUGGESTIONS) {
                                Text(
                                    "“" + tr(s) + "”",
                                    color = ConcatColors.fg,
                                    fontSize = 13.sp,
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ConcatColors.raised)
                                        .clickable { ai.send(editor, tr(s)) }.padding(horizontal = 12.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                    items(state.lines) { line -> Bubble(line) }
                    if (state.thinking) item { Text(tr("The AI is working…"), color = ConcatColors.accent, fontSize = 13.sp) }
                }
                if (state.noCredit) AiSettingsBody(state, ai, packs, shopNote, onBuy = { p -> context.activity()?.let { shop.buy(it, p) } }, creditsOnly = true)
            }

            // What to do.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(tr("e.g. Cut on the beat and export 4K 60fps HEVC"), fontSize = 13.sp) },
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { ai.send(editor, input); input = "" }),
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = ConcatColors.fg, unfocusedTextColor = ConcatColors.fg,
                        focusedBorderColor = ConcatColors.accent, unfocusedBorderColor = ConcatColors.lineStrong,
                        cursorColor = ConcatColors.accent,
                    ),
                )
                RoundIcon(ConcatIcons.Mic, enabled = !state.thinking) {
                    runCatching {
                        voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT, tr("AI edit")))
                    }
                }
                RoundIcon(ConcatIcons.ArrowUpRight, accent = true, enabled = input.isNotBlank() && !state.thinking) {
                    settings = false
                    ai.send(editor, input)
                    input = ""
                }
            }
        }
    }
}

private val SUGGESTIONS = listOf(
    "Cut the video on every bar of the music, lower the video sound and fade the music.",
    "Make it a 9:16 short and export 1080p 60fps HEVC at 12 Mbps.",
    "Put a yellow variety-show caption 'Travel vlog' at the start for 3 seconds, popping in.",
    "Make the selected clip twice as fast and add a warm filter.",
    "Set the export to 4K 30fps, best quality, 10-bit.",
)

private fun engineLine(s: AiUi): String = when (s.engine) {
    AiSettings.CHATGPT -> tr("My ChatGPT account") + (s.chatgptEmail?.let { " · $it" } ?: " · " + tr("not signed in"))
    AiSettings.CLAUDE -> tr("My Claude API key")
    else -> tr("JEIL AI") + if (s.credits >= 0) " · ${s.credits} " + tr("credits") else ""
}

@Composable
private fun Bubble(line: AiLine) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.fromUser) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(16.dp))
                .background(if (line.fromUser) ConcatColors.accentSoft else ConcatColors.raised)
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Text(line.text, color = if (line.failed) ConcatColors.warn else ConcatColors.fg, fontSize = 14.sp)
            for (step in line.steps) {
                Text(step, color = if (step.startsWith("!")) ConcatColors.warn else ConcatColors.fgMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, accent: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape)
            .background(if (accent && enabled) ConcatColors.accent else ConcatColors.raised)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { ConcatIcon(icon, tint = if (accent && enabled) ConcatColors.onAccent else if (enabled) ConcatColors.fg else ConcatColors.fgDim, size = 20.dp) }
}

@Composable
private fun AiSettingsBody(state: AiUi, ai: AiViewModel, packs: List<CreditShop.Pack>, shopNote: String?, onBuy: (CreditShop.Pack) -> Unit, creditsOnly: Boolean = false) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ConcatColors.well)
            .border(1.dp, ConcatColors.line, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (!creditsOnly) {
            Text(tr("Which AI answers"), style = ConcatType.label, color = ConcatColors.fgMuted)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                ChoiceChip(tr("JEIL AI (credits)"), selected = state.engine == AiSettings.JEIL, onClick = { ai.setEngine(AiSettings.JEIL) })
                ChoiceChip(tr("My ChatGPT account"), selected = state.engine == AiSettings.CHATGPT, onClick = { ai.setEngine(AiSettings.CHATGPT) })
                ChoiceChip(tr("My Claude API key"), selected = state.engine == AiSettings.CLAUDE, onClick = { ai.setEngine(AiSettings.CLAUDE) })
            }
        }
        when (if (creditsOnly) AiSettings.JEIL else state.engine) {
            AiSettings.CHATGPT -> {
                if (state.chatgptEmail == null) {
                    PanelLabel(tr("Sign in with your own ChatGPT account (Plus, Pro…). It uses your plan, not JEIL credits."))
                    AccentButton(if (state.signingIn) tr("Waiting for the browser…") else tr("Sign in with ChatGPT"), enabled = !state.signingIn, onClick = ai::signInChatgpt, icon = ConcatIcons.ArrowUpRight)
                } else {
                    Text("✓ " + state.chatgptEmail, color = ConcatColors.green, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    GhostButton(tr("Sign out"), onClick = ai::signOutChatgpt)
                }
            }
            AiSettings.CLAUDE -> {
                var key by remember { mutableStateOf(AiSettings.claudeKey(context)) }
                var model by remember { mutableStateOf(AiSettings.claudeModel(context)) }
                PanelLabel(tr("Your own Anthropic API key (console.anthropic.com). Kept only on this phone."))
                OutlinedTextField(
                    value = key, onValueChange = { key = it; AiSettings.setClaudeKey(context, it) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("sk-ant-…") },
                    visualTransformation = PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ConcatColors.fg, unfocusedTextColor = ConcatColors.fg, focusedBorderColor = ConcatColors.accent),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    for (m in AiSettings.CLAUDE_MODELS) ChoiceChip(m.removePrefix("claude-").replace("-5-5", " 5.5").replaceFirstChar { it.uppercase() }, selected = model == m, onClick = { model = m; AiSettings.setClaudeModel(context, m) })
                }
            }
            else -> {
                Text(
                    tr("JEIL credits") + ": " + (if (state.credits >= 0) "${state.credits}" else "…"),
                    color = ConcatColors.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
                PanelLabel(tr("No sign-in needed. New phones get 300 free credits; one request uses 5."))
                if (packs.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        for (p in packs) AccentButton("${p.credits} · ${p.price}", onClick = { onBuy(p) })
                    }
                } else {
                    PanelLabel(tr("Credit packs open soon. You can also use your own ChatGPT account or Claude key."))
                }
                shopNote?.let { Text(it, color = ConcatColors.green, fontSize = 12.sp) }
            }
        }
    }
}
