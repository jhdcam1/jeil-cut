// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.text

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.concat.editor.api.Clip
import app.concat.editor.tr
import app.concat.editor.ui.components.ChoiceChip
import app.concat.editor.ui.components.PanelLabel
import app.concat.editor.ui.components.ToolPanel
import app.concat.editor.ui.components.ValueSlider
import app.concat.editor.ui.editor.EditorViewModel
import app.concat.editor.ui.editor.TEXT_COLOURS
import app.concat.editor.ui.editor.colourOf
import app.concat.editor.ui.theme.ConcatColors
import app.concat.editor.ui.theme.ConcatType
import app.concat.editor.ui.theme.Radii
import app.concat.editor.ui.theme.Spacing
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.json.JSONObject

private val KO get() = Locale.getDefault().language == "ko"
private fun name(ko: String, en: String) = if (KO) ko else en

private enum class Tab(val ko: String, val en: String) { Style("스타일", "Styles"), Font("글꼴", "Fonts"), Motion("모션", "Motion"), Look("색·크기", "Colour & size") }

/** A preview face for a JEIL font, once its file is on the phone. */
@Composable
private fun previewFamily(file: File?): FontFamily? = remember(file?.path) {
    file?.let { runCatching { FontFamily(androidx.compose.ui.text.font.Font(it)) }.getOrNull() }
}

/**
 * JEIL Cut's text tool: the words, then a look from the presets (variety,
 * broadcast, YouTube, mood), a free Korean font, a motion, and colour,
 * size, outline and plate by hand.
 */
@Composable
fun JeilTextPanel(existing: Clip?, model: EditorViewModel, onClose: () -> Unit, caption: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val base = existing?.text
    var content by remember(existing?.id) { mutableStateOf(base?.optString("content") ?: "") }
    var look by remember(existing?.id) {
        mutableStateOf(
            JSONObject(base?.toString() ?: "{}").apply {
                remove("content")
                if (!has("fontSize")) put("fontSize", 0.07)
                if (!has("color")) put("color", "#ffffff")
                if (!has("fontWeight")) put("fontWeight", 700)
                if (!has("fontFamily")) put("fontFamily", JeilFonts.BASE)
            },
        )
    }
    var fontId by remember(existing?.id) { mutableStateOf(JeilFonts.byFamily(look.optString("fontFamily"))?.id ?: "basic") }
    var motionId by remember(existing?.id) { mutableStateOf<String?>(null) }
    var lookId by remember(existing?.id) { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(Tab.Style) }
    var busy by remember { mutableStateOf<String?>(null) }
    val files = remember { mutableStateMapOf<String, File?>().apply { JeilFonts.ALL.forEach { put(it.id, JeilFonts.fileOf(context, it)) } } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(existing?.id) { if (existing == null) focus.requestFocus() }

    fun edit(change: JSONObject.() -> Unit) { look = JSONObject(look.toString()).apply(change) }

    fun useFont(font: JeilFont, then: () -> Unit = {}) {
        if (font.bundled || files[font.id] != null) {
            fontId = font.id; edit { put("fontFamily", font.family); put("fontWeight", font.weight) }; then(); return
        }
        busy = font.id
        scope.launch {
            try {
                files[font.id] = JeilFonts.ensure(context, font)
                fontId = font.id; edit { put("fontFamily", font.family); put("fontWeight", font.weight) }; then()
            } catch (e: Exception) {
                model.note(tr("The font could not be downloaded. Check the internet."))
            } finally { busy = null }
        }
    }

    fun useLook(l: TextLook) {
        val font = JeilFonts.byId(l.font) ?: JeilFonts.ALL[0]
        useFont(font) {
            edit { l.style.keys().forEach { k -> put(k, l.style.get(k)) }; put("fontFamily", font.family) }
            lookId = l.id
            if (!caption) motionId = l.motion ?: "none"
        }
    }

    // Live preview: every change goes onto the clip at once (a new title is
    // made on the first change and then edited), so the video shows it.
    val editorUi by model.ui.collectAsStateWithLifecycle()
    var liveId by remember(existing?.id) { mutableStateOf(existing?.id) }
    var creating by remember(existing?.id) { mutableStateOf(false) }
    var before by remember(existing?.id) { mutableStateOf<String?>(null) }
    fun signature() = content.trim() + "|" + look.toString() + "|" + fontId + "|" + motionId + "|" + files[fontId]?.path
    var pushed by remember(existing?.id) { mutableStateOf(if (existing != null) signature() else "") }

    fun push() {
        if (content.isBlank() || creating) return
        val sig = signature()
        if (sig == pushed) return
        val font = JeilFonts.byId(fontId)
        val file = font?.let { files[it.id] }
        val motion = motionId?.let { TextLooks.motion(it) }
        if (liveId == null) { creating = true; before = editorUi.selected }
        model.saveStyledText(liveId, content.trim(), look, file?.let { font.family to it.absolutePath }, motion?.let { it.json ?: JSONObject() })
        pushed = sig
    }
    LaunchedEffect(creating, editorUi.selected) {
        val id = editorUi.selected
        if (creating && id != null && id != before && editorUi.view?.clip(id)?.text != null) { liveId = id; creating = false }
    }
    LaunchedEffect(content, look, fontId, motionId, busy) {
        if (busy != null) return@LaunchedEffect
        delay(if (liveId == null) 600 else 220)
        push()
    }

    fun save() {
        push()
        onClose()
    }

    ToolPanel(if (existing == null) tr("Add text") else if (caption) tr("Caption") else tr("Text"), onClose = onClose, onConfirm = { if (busy == null) save() }) {
        if (caption) PanelLabel(tr("The words are this caption's; the look changes every caption."))
        BasicTextField(
            value = content,
            onValueChange = { content = it },
            textStyle = ConcatType.title.copy(color = ConcatColors.fg),
            cursorBrush = SolidColor(ConcatColors.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            maxLines = 4,
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            decorationBox = { field ->
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radii.md)).background(ConcatColors.launchField).padding(horizontal = Spacing.md, vertical = 10.dp)) {
                    if (content.isEmpty()) Text(tr("Enter text"), style = ConcatType.title, color = ConcatColors.fgDim)
                    field()
                }
            },
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            for (t in Tab.entries) if (!(caption && t == Tab.Motion)) ChoiceChip(name(t.ko, t.en), selected = tab == t, onClick = { tab = t })
        }
        busy?.let { id -> Text(name("글꼴 받는 중… ", "Downloading font… ") + (JeilFonts.byId(id)?.let { name(it.ko, it.en) } ?: ""), color = ConcatColors.accent, fontSize = 12.sp) }

        when (tab) {
            Tab.Style -> for ((group, label) in TextLooks.GROUPS) {
                Text(name(label.first, label.second), style = ConcatType.label, color = ConcatColors.fgMuted)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    for (l in TextLooks.ALL.filter { it.group == group }) {
                        LookCard(l, files[l.font], selected = lookId == l.id) { useLook(l) }
                    }
                }
            }
            Tab.Font -> {
                PanelLabel(name("모두 무료 글꼴(OFL)이라 영상에 마음껏 써도 됩니다. 처음 고를 때 한 번 내려받아요.", "All free (OFL) fonts. Each downloads once, the first time."))
                for (row in JeilFonts.ALL.chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        for (f in row) FontChip(f, files[f.id], selected = fontId == f.id, loading = busy == f.id, modifier = Modifier.weight(1f)) { useFont(f) }
                    }
                }
            }
            Tab.Motion -> {
                PanelLabel(name("글자가 나타나고 사라지는 움직임이에요.", "How the words come on and go off."))
                for (row in TextLooks.MOTIONS.chunked(3)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        for (m in row) ChoiceChip(name(m.ko, m.en), selected = (motionId ?: "") == m.id, onClick = { motionId = m.id })
                    }
                }
            }
            Tab.Look -> {
                val weight = look.optDouble("fontWeight", 700.0)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ChoiceChip(tr("Regular"), selected = weight < 600, onClick = { edit { put("fontWeight", 400) } })
                    ChoiceChip(tr("Bold"), selected = weight >= 600 && weight < 800, onClick = { edit { put("fontWeight", 700) } })
                    ChoiceChip(tr("Black"), selected = weight >= 800, onClick = { edit { put("fontWeight", 900) } })
                }
                var size by remember(look.optDouble("fontSize")) { mutableFloatStateOf(look.optDouble("fontSize", 0.07).toFloat()) }
                ValueSlider(tr("Size"), size, 0.03f..0.2f, { "${(it * 100).toInt()}" }, onChange = { size = it }, onDone = { edit { put("fontSize", size.toDouble()) } })
                Text(name("글자 색", "Text colour"), style = ConcatType.label, color = ConcatColors.fgMuted)
                Swatches(look.optString("color")) { hex -> edit { put("color", hex) } }
                val stroke = look.optDouble("strokeWidth", 0.0) > 0
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ChoiceChip(name("외곽선 없음", "No outline"), selected = !stroke, onClick = { edit { put("strokeWidth", 0.0) } })
                    ChoiceChip(name("외곽선", "Outline"), selected = stroke, onClick = { edit { put("strokeWidth", 0.009); if (!has("strokeColor")) put("strokeColor", "#000000") } })
                    ChoiceChip(name("그림자", "Shadow"), selected = look.optBoolean("shadow"), onClick = { edit { put("shadow", !optBoolean("shadow")) } })
                }
                if (stroke) Swatches(look.optString("strokeColor")) { hex -> edit { put("strokeColor", hex) } }
                val plate = look.optString("background").isNotEmpty()
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    ChoiceChip(name("배경 없음", "No box"), selected = !plate, onClick = { edit { put("background", "") } })
                    ChoiceChip(name("배경 박스", "Box"), selected = plate, onClick = { edit { put("background", "#000000AA"); put("backgroundPaddingX", 0.02); put("backgroundPaddingY", 0.01); put("backgroundRadius", 0.008) } })
                }
                if (plate) Swatches(look.optString("background").take(7)) { hex -> edit { put("background", hex + "DD") } }
            }
        }
    }
}

@Composable
private fun Swatches(current: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (hex in TEXT_COLOURS + listOf("#38c8ff", "#ff4fa0", "#1e5bff", "#0b2a5b", "#d7001c")) {
            val picked = current.take(7).equals(hex, ignoreCase = true)
            Box(
                Modifier.size(30.dp).clip(CircleShape)
                    .border(if (picked) 2.dp else 1.dp, if (picked) ConcatColors.accent else ConcatColors.lineStrong, CircleShape)
                    .padding(if (picked) 4.dp else 0.dp).clip(CircleShape).background(colourOf(hex))
                    .clickable { onPick(hex) },
            )
        }
    }
}

private fun hexColour(hex: String, fallback: Color): Color = try {
    val h = hex.removePrefix("#")
    when (h.length) {
        6 -> Color(0xFF000000 or h.toLong(16))
        8 -> Color((h.substring(6, 8).toLong(16) shl 24) or h.substring(0, 6).toLong(16))
        else -> fallback
    }
} catch (e: Exception) { fallback }

/** A preset drawn roughly as the video will show it: fill, outline, plate, in its font once it is on the phone. */
@Composable
private fun LookCard(l: TextLook, file: File?, selected: Boolean, onClick: () -> Unit) {
    val family = previewFamily(file)
    val st = l.style
    val fill = hexColour(st.optString("color"), Color.White)
    val plate = st.optString("background").takeIf { it.isNotEmpty() }?.let { hexColour(it, Color.Transparent) }
    val strokeW = st.optDouble("strokeWidth", 0.0)
    val textStyle = TextStyle(fontSize = 17.sp, fontFamily = family, fontWeight = if (family == null) FontWeight.Black else FontWeight.Normal)
    val sample = name(l.ko, l.en)
    Column(
        Modifier.width(118.dp).clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF2A2F3A))
            .border(if (selected) 2.dp else 1.dp, if (selected) ConcatColors.accent else ConcatColors.line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.height(34.dp).clip(RoundedCornerShape(6.dp)).then(if (plate != null) Modifier.background(plate).padding(horizontal = 6.dp) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (strokeW > 0) Text(sample, maxLines = 1, overflow = TextOverflow.Clip, style = textStyle.copy(color = hexColour(st.optString("strokeColor"), Color.Black), drawStyle = Stroke(width = 6f)))
            Text(sample, maxLines = 1, overflow = TextOverflow.Clip, style = textStyle.copy(color = fill))
        }
    }
}

@Composable
private fun FontChip(f: JeilFont, file: File?, selected: Boolean, loading: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val family = previewFamily(file)
    Row(
        modifier.height(46.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) ConcatColors.accentSoft else ConcatColors.raised)
            .border(if (selected) 1.5.dp else 0.dp, if (selected) ConcatColors.accent else ConcatColors.raised, RoundedCornerShape(10.dp))
            .clickable(enabled = !loading, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name(f.ko, f.en), modifier = Modifier.weight(1f), color = ConcatColors.fg, fontSize = 16.sp, fontFamily = family, maxLines = 1)
        Text(
            when {
                loading -> "…"
                f.bundled || file != null -> ""
                else -> "↓ ${if (f.sizeKb >= 1024) "%.1fMB".format(f.sizeKb / 1024.0) else "${f.sizeKb}KB"}"
            },
            color = ConcatColors.fgMuted, fontSize = 11.sp,
        )
    }
}
