// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ai

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.concat.editor.api.AppliedEffect
import app.concat.editor.api.Clip
import app.concat.editor.api.ClipKind
import app.concat.editor.api.Commands
import app.concat.editor.api.PackageInfo
import app.concat.editor.api.ProjectView
import app.concat.editor.concat
import app.concat.editor.export.ExportSettings
import app.concat.editor.export.PhoneEncoders
import app.concat.editor.tr
import app.concat.editor.ui.editor.EditorViewModel
import app.concat.editor.ui.editor.cutTimes
import app.concat.editor.ui.editor.mainTrackIndex
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class AiLine(val fromUser: Boolean, val text: String, val steps: List<String> = emptyList(), val failed: Boolean = false)

data class AiUi(
    val lines: List<AiLine> = emptyList(),
    val thinking: Boolean = false,
    val engine: String = AiSettings.JEIL,
    val credits: Int = -1,
    val chatgptEmail: String? = null,
    val signingIn: Boolean = false,
    val noCredit: Boolean = false,
)

/**
 * The AI edit assistant: the user's words and a text picture of the edit go
 * to the chosen AI, which answers with what to say and a list of actions;
 * each action becomes the same edit the buttons make, one at a time.
 */
class AiViewModel(application: Application) : AndroidViewModel(application) {
    private val ctx: Application = application
    private val _ui = MutableStateFlow(AiUi())
    val ui: StateFlow<AiUi> = _ui
    private var catalogue: List<PackageInfo>? = null
    private val history = mutableListOf<Pair<String, String>>()

    init { refresh() }

    fun refresh() {
        _ui.update {
            it.copy(
                engine = AiSettings.engine(ctx),
                credits = AiSettings.credits(ctx),
                chatgptEmail = AiSettings.chatgpt(ctx)?.let { t -> t.email.ifBlank { "ChatGPT" } },
            )
        }
        if (AiSettings.engine(ctx) == AiSettings.JEIL) viewModelScope.launch {
            runCatching { AiClient.register(ctx) }
            _ui.update { it.copy(credits = AiSettings.credits(ctx)) }
        }
    }

    fun setEngine(engine: String) {
        AiSettings.setEngine(ctx, engine)
        refresh()
    }

    fun signInChatgpt() {
        if (_ui.value.signingIn) return
        _ui.update { it.copy(signingIn = true) }
        viewModelScope.launch {
            try {
                val t = ChatGptAuth.signIn(ctx)
                AiSettings.setChatgpt(ctx, t)
                AiSettings.setEngine(ctx, AiSettings.CHATGPT)
                say(AiLine(false, tr("ChatGPT is connected.") + if (t.email.isNotBlank()) " (${t.email})" else ""))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("jeil-ai", "chatgpt sign-in", e)
                say(AiLine(false, tr("ChatGPT sign-in did not finish.") + " ${e.message ?: ""}", failed = true))
            } finally {
                _ui.update { it.copy(signingIn = false) }
                refresh()
            }
        }
    }

    fun signOutChatgpt() {
        AiSettings.setChatgpt(ctx, null)
        if (AiSettings.engine(ctx) == AiSettings.CHATGPT) AiSettings.setEngine(ctx, AiSettings.JEIL)
        refresh()
    }

    fun clear() {
        history.clear()
        _ui.update { it.copy(lines = emptyList()) }
    }

    private fun say(line: AiLine) = _ui.update { it.copy(lines = (it.lines + line).takeLast(40)) }

    fun send(editor: EditorViewModel, words: String) {
        val text = words.trim()
        if (text.isEmpty() || _ui.value.thinking) return
        say(AiLine(true, text))
        _ui.update { it.copy(thinking = true, noCredit = false) }
        viewModelScope.launch {
            try {
                val view = editor.ui.value.view ?: throw AiException(tr("The project is not open yet."))
                val packages = catalogue ?: runCatching { ctx.concat.api.catalogue() }.getOrDefault(emptyList()).also { catalogue = it }
                val refs = Refs(view)
                val context = describe(editor, view, refs)
                val past = history.takeLast(4).joinToString("\n") { (u, a) -> "USER: $u\nASSISTANT: $a" }
                val user = buildString {
                    append("EDIT STATE (JSON):\n").append(context.toString()).append("\n\n")
                    if (past.isNotBlank()) append("EARLIER IN THIS CHAT:\n").append(past).append("\n\n")
                    append("REQUEST:\n").append(text)
                }
                val answer = AiClient.ask(ctx, systemPrompt(packages), user)
                val plan = parse(answer)
                val said = plan.optString("say").ifBlank { if ((plan.optJSONArray("actions")?.length() ?: 0) > 0) tr("Done.") else answer.take(400) }
                val steps = mutableListOf<String>()
                var failed = false
                val actions = plan.optJSONArray("actions") ?: JSONArray()
                for (i in 0 until actions.length().coerceAtMost(60)) {
                    val action = actions.optJSONObject(i) ?: continue
                    val result = perform(editor, action, packages)
                    if (result.startsWith("!")) failed = true
                    steps += result
                }
                history += text to (said + " " + actions.toString().take(600))
                say(AiLine(false, said, steps, failed))
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                say(AiLine(false, e.message ?: "", failed = true))
                if (e.noCredit) _ui.update { it.copy(noCredit = true) }
            } catch (e: Exception) {
                Log.w("jeil-ai", "ask failed", e)
                say(AiLine(false, tr("The AI did not answer.") + " ${e.message ?: ""}", failed = true))
            } finally {
                _ui.update { it.copy(thinking = false, credits = AiSettings.credits(ctx)) }
            }
        }
    }

    // -- the edit as the AI reads it --

    /** Short names for clips and lanes ("c1", "t1"), so the AI's answer stays short and exact. */
    private class Refs(view: ProjectView) {
        val clip = view.clips.sortedWith(compareBy({ it.start }, { it.trackId })).mapIndexed { i, c -> "c${i + 1}" to c.id }.toMap()
        val clipBack = clip.entries.associate { (k, v) -> v to k }
        val track = view.tracks.mapIndexed { i, t -> "t${i + 1}" to t.id }.toMap()
        val trackBack = track.entries.associate { (k, v) -> v to k }
    }

    private fun r2(v: Double) = (v * 100).roundToInt() / 100.0

    private fun describe(editor: EditorViewModel, view: ProjectView, refs: Refs): JSONObject {
        val ui = editor.ui.value
        val main = view.tracks.getOrNull(mainTrackIndex(view))?.id
        val clips = JSONArray()
        for (c in view.clips.sortedBy { it.start }) {
            val o = JSONObject().put("ref", refs.clipBack[c.id]).put("kind", c.kind.name.lowercase(Locale.ROOT))
                .put("lane", refs.trackBack[c.trackId]).put("start", r2(c.start)).put("end", r2(c.end))
                .put("name", c.name.take(40))
            if (c.speed != 1.0) o.put("speed", r2(c.speed))
            if (c.volume != 1.0) o.put("volume", r2(c.volume))
            if (c.muted) o.put("muted", true)
            if (c.opacity != 1.0) o.put("opacity", r2(c.opacity))
            if (c.fadeIn > 0) o.put("fadeIn", r2(c.fadeIn))
            if (c.fadeOut > 0) o.put("fadeOut", r2(c.fadeOut))
            if (c.flipH) o.put("flipped", true)
            if (c.scale != 1.0 || c.offsetX != 0.0 || c.offsetY != 0.0 || c.rotation != 0.0)
                o.put("transform", JSONObject().put("scale", r2(c.scale)).put("x", r2(c.offsetX)).put("y", r2(c.offsetY)).put("rotation", r2(c.rotation)))
            val effects = (c.videoEffects + c.filters).map { it.id }
            if (effects.isNotEmpty()) o.put("effects", JSONArray(effects))
            c.text?.optString("content")?.takeIf { it.isNotBlank() }?.let { o.put("text", it.take(80)) }
            clips.put(o)
        }
        val lanes = JSONArray()
        view.tracks.forEachIndexed { i, t ->
            val kinds = view.clips.filter { it.trackId == t.id }.map { it.kind }.toSet()
            val role = when {
                t.id == main -> "main"
                t.captions != null -> "captions"
                kinds.all { it == ClipKind.Audio } && kinds.isNotEmpty() -> "audio"
                kinds.all { it == ClipKind.Text } && kinds.isNotEmpty() -> "text"
                else -> "overlay"
            }
            lanes.put(JSONObject().put("ref", "t${i + 1}").put("role", role).put("muted", t.muted))
        }
        val export = ExportSettings.load(ctx)
        val codecs = ExportSettings.CODECS.filter { PhoneEncoders.supports(it) }
        return JSONObject()
            .put("project", JSONObject().put("name", view.name).put("width", view.width).put("height", view.height)
                .put("fps", r2(view.fps)).put("duration", r2(view.duration)).put("playhead", r2(ui.position))
                .put("selected", refs.clipBack[ui.selected] ?: JSONObject.NULL))
            .put("lanes", lanes).put("clips", clips)
            .put("export", export.toJson()).put("phoneCodecs", JSONArray(codecs))
    }

    private fun systemPrompt(packages: List<PackageInfo>): String {
        val lang = Locale.getDefault().language
        val shelf = StringBuilder()
        for ((kind, list) in packages.groupBy { it.kind }) {
            shelf.append(kind).append(": ")
            shelf.append(list.take(120).joinToString(", ") { "${it.id}=${it.name}" })
            shelf.append("\n")
        }
        return """
You are the AI edit assistant inside JEIL Cut, a free phone video editor (a CapCut alternative).
You can change EVERYTHING in the edit and the export settings by returning actions. Reply with ONE JSON object only, no markdown:
{"say": "<short reply to the user in the user's language ($lang)>", "actions": [ ... ]}
Use clip refs ("c1"...) and lane refs ("t1"...) from EDIT STATE. Times are seconds on the timeline. "clip" may be "selected".
Actions (each an object with "op"):
- {"op":"select","clip":"c2"} / {"op":"seek","time":3.5} / {"op":"undo"} / {"op":"redo"}
- {"op":"split","time":4.0,"clip":"c1"}  (clip optional: splits whatever picture is under that time)
- {"op":"delete","clips":["c3"]}  {"op":"duplicate","clip":"c1"}
- {"op":"trim","clip":"c1","edge":"start"|"end","delta":-1.5}  (positive delta makes the clip longer at that edge... start delta>0 cuts the start)
- {"op":"move","clip":"c4","start":10.0}
- {"op":"speed","clip":"c1","value":2.0}  (0.1 - 10)
- {"op":"clip","clip":"c1","volume":0.5,"muted":false,"opacity":0.8,"fadeIn":0.5,"fadeOut":1.0,"flip":true}  (any subset; volume 0-2)
- {"op":"transform","clip":"c5","scale":1.2,"x":0.0,"y":-0.3,"rotation":0}  (x,y fractions of the frame, + is right/down)
- {"op":"effect","clip":"c1","id":"<package id>"}  add an effect/filter/sound effect from CATALOGUE; {"op":"clear_effects","clip":"c1"}
- {"op":"transition","id":"<transition package id>","time":5.0,"duration":1.0}  (put on a cut between two clips)
- {"op":"text","content":"Hello","time":0.0,"duration":3.0,"preset":"variety-yellow","font":"jua","motion":"pop","size":70,"color":"#FFFFFF","outline":"#000000","box":"#000000AA","bold":true}
  new title; every field but content optional. size is 30-200 (70 = normal). A preset sets font, colours, outline, box and motion at once.
- {"op":"text_edit","clip":"c6","content":"New words","preset":"news-lower","font":"nanumgothic-xb","motion":"slide-left","size":80,"color":"#FFD400"}
- {"op":"motion","clip":"c6","motion":"bounce"}  how any clip (text, sticker, picture) comes on/goes off/moves
  Title presets: ${app.concat.editor.text.TextLooks.ALL.joinToString(", ") { it.id + "=" + it.ko }}
  Fonts (free Korean): ${app.concat.editor.text.JeilFonts.ALL.joinToString(", ") { it.id + "=" + it.ko }}
  Motions: ${app.concat.editor.text.TextLooks.MOTIONS.joinToString(", ") { it.id + "=" + it.ko }}
  For Korean variety-show (예능) captions prefer variety-* presets; news/sports lower thirds use news-*/sports-*.
- {"op":"aspect","ratio":"9:16"|"16:9"|"1:1"|"4:5"|"4:3"|"21:9"}  {"op":"fps","value":30}
- {"op":"background","kind":"blur"|"color"|"none","color":"#000000","amount":0.5}
- {"op":"rename","name":"My vlog"}  {"op":"cover","time":2.0}
- Music: {"op":"beat_cut","song":"c9","every":1|2|4|8}  (cut the main video on the song's beats: every beat, 2 beats, bar, 2 bars)
  {"op":"music_volume","song":"c9","value":0.8}  {"op":"video_sound","value":0.3}  (0 mutes every video's own sound)
  {"op":"fit_music","song":"c9"}  (end the song with the video, fade out)  {"op":"fade_music","song":"c9","in":1.0,"out":2.5}
- Export: {"op":"export_settings","shortSide":480|720|1080|1440|2160,"fps":0|24|25|30|50|60,"codec":"h264"|"hevc"|"av1","rateMode":"quality"|"average","crf":17-28,"bitrateMbps":2-80,"tenBit":false,"fullRange":false}
  (any subset; fps 0 keeps the edit's rate; "quality" uses crf (lower = better), "average" uses bitrateMbps; use only codecs in phoneCodecs)
  {"op":"export"}  start the export now (only when the user asks to save/export/render).
Rules: Do only what the user asked. Several actions run in order. If something is impossible, say so and return no action for it.
Good bitrates: 1080p30 8-12 Mbps, 1080p60 12-20, 4K30 35-45, 4K60 50-80 (HEVC needs ~30% less). Shorts/Reels/TikTok = 9:16 1080p.
If the user only asks a question, answer in "say" with an empty actions list.
CATALOGUE (kind: id=name):
$shelf""".trimIndent()
    }

    private fun parse(answer: String): JSONObject {
        val start = answer.indexOf('{')
        if (start < 0) return JSONObject().put("say", answer.trim())
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until answer.length) {
            val ch = answer[i]
            if (inString) {
                if (escaped) escaped = false else if (ch == '\\') escaped = true else if (ch == '"') inString = false
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return runCatching { JSONObject(answer.substring(start, i + 1)) }.getOrElse { JSONObject().put("say", answer.trim()) } }
            }
        }
        return JSONObject().put("say", answer.trim())
    }

    // -- the actions --

    private suspend fun perform(editor: EditorViewModel, a: JSONObject, packages: List<PackageInfo>): String {
        val op = a.optString("op")
        val view = editor.ui.value.view ?: return "! $op"
        val refs = Refs(view)
        fun clipOf(key: String = "clip"): Clip? {
            val r = a.optString(key)
            val id = if (r == "selected" || r.isBlank()) editor.ui.value.selected else refs.clip[r] ?: r
            return view.clip(id)
        }
        fun song(): Clip? = clipOf("song")?.takeIf { it.kind == ClipKind.Audio } ?: view.clips.filter { it.kind == ClipKind.Audio }.minByOrNull { it.start }
        suspend fun edit(label: String, body: suspend (ProjectView) -> JSONObject?): String {
            val cmd = body(view) ?: return "! $label"
            val err = editor.aiEdit(label) { api, path, _ -> api.apply(path, cmd) }
            return if (err == null) "✓ $label" else "! $label: $err"
        }
        fun num(k: String, d: Double) = if (a.has(k)) a.optDouble(k, d) else d
        return when (op) {
            "select" -> { editor.select(clipOf()?.id); "✓ " + tr("Select") }
            "seek" -> { editor.scrubTo(num("time", 0.0).coerceIn(0.0, view.duration)); "✓ " + tr("Playhead") }
            "undo" -> { editor.undo(); "✓ " + tr("Undo") }
            "redo" -> { editor.redo(); "✓ " + tr("Redo") }
            "split" -> {
                val t = num("time", editor.ui.value.position)
                val target = clipOf()?.let { listOf(it) } ?: run {
                    val main = view.tracks.getOrNull(mainTrackIndex(view))?.id
                    view.clips.filter { it.trackId == main && t > it.start + 0.04 && t < it.end - 0.04 }
                }
                if (target.isEmpty()) "! " + tr("Split") else edit(tr("Split")) { Commands.splitClips(target.map { it.id }, t) }
            }
            "delete" -> {
                val ids = buildList {
                    a.optJSONArray("clips")?.let { arr -> for (i in 0 until arr.length()) (refs.clip[arr.optString(i)] ?: arr.optString(i)).let { add(it) } }
                    if (isEmpty()) clipOf()?.id?.let { add(it) }
                }.filter { view.clip(it) != null }
                if (ids.isEmpty()) "! " + tr("Delete") else { editor.select(null); edit(tr("Delete")) { Commands.removeClips(ids, ripple = a.optBoolean("ripple", true)) } }
            }
            "duplicate" -> clipOf()?.let { c -> edit(tr("Duplicate")) { Commands.duplicateClips(listOf(c.id)) } } ?: "! " + tr("Duplicate")
            "trim" -> clipOf()?.let { c ->
                val edge = if (a.optString("edge") == "start") "start" else "end"
                edit(tr("Trim")) { Commands.trimClip(c.id, edge, num("delta", 0.0), ripple = true) }
            } ?: "! " + tr("Trim")
            "move" -> clipOf()?.let { c -> edit(tr("Move")) { Commands.moveClips(listOf(Triple(c.id, num("start", c.start).coerceAtLeast(0.0), c.trackId))) } } ?: "! " + tr("Move")
            "speed" -> clipOf()?.let { c -> edit(tr("Speed")) { Commands.setClipSpeed(c.id, num("value", 1.0).coerceIn(0.1, 10.0)) } } ?: "! " + tr("Speed")
            "clip" -> clipOf()?.let { c ->
                val patch = JSONObject()
                if (a.has("volume")) patch.put("volume", num("volume", 1.0).coerceIn(0.0, 2.0))
                if (a.has("muted")) patch.put("muted", a.optBoolean("muted"))
                if (a.has("opacity")) patch.put("opacity", num("opacity", 1.0).coerceIn(0.0, 1.0))
                if (a.has("fadeIn")) patch.put("fadeIn", num("fadeIn", 0.0).coerceIn(0.0, c.duration / 2))
                if (a.has("fadeOut")) patch.put("fadeOut", num("fadeOut", 0.0).coerceIn(0.0, c.duration / 2))
                if (a.has("flip")) patch.put("flipH", a.optBoolean("flip"))
                if (patch.length() == 0) "! " + tr("Clip") else edit(tr("Clip")) { Commands.updateClip(c.id, patch) }
            } ?: "! " + tr("Clip")
            "transform" -> clipOf()?.let { c ->
                edit(tr("Move")) { Commands.setClipTransform(c.id, num("scale", c.scale).coerceIn(0.05, 10.0), num("x", c.offsetX), num("y", c.offsetY), num("rotation", c.rotation)) }
            } ?: "! " + tr("Move")
            "effect" -> {
                val c = clipOf()
                val pkg = packages.firstOrNull { it.id == a.optString("id") } ?: packages.firstOrNull { it.name.equals(a.optString("id"), true) }
                if (c == null || pkg == null || pkg.kind == "transition") "! " + tr("Effects")
                else {
                    val field = if (pkg.kind == "audio") "filters" else "videoEffects"
                    val chain = (if (field == "filters") c.filters else c.videoEffects).map { it.raw }
                    edit(pkg.name) { Commands.setChain(c.id, field, chain + AppliedEffect.fresh(pkg.id)) }
                }
            }
            "clear_effects" -> clipOf()?.let { c ->
                edit(tr("Remove")) { Commands.batch(listOf(Commands.setChain(c.id, "videoEffects", emptyList()), Commands.setChain(c.id, "filters", emptyList()))) }
            } ?: "! " + tr("Remove")
            "transition" -> {
                val pkg = packages.firstOrNull { it.id == a.optString("id") && it.kind == "transition" } ?: packages.firstOrNull { it.kind == "transition" }
                if (pkg == null) "! " + tr("Transitions") else {
                    val d = num("duration", 1.0).coerceIn(0.2, 3.0)
                    edit(tr("Transition")) { Commands.addTransitionClip(pkg.id, pkg.name, (num("time", editor.ui.value.position) - d / 2).coerceAtLeast(0.0), d) }
                }
            }
            "text", "text_edit" -> {
                val target = if (op == "text_edit") clipOf()?.takeIf { it.text != null } ?: return "! " + tr("Text") else null
                val content = a.optString("content").ifBlank { target?.text?.optString("content") ?: "" }.ifBlank { return "! " + tr("Text") }
                val preset = app.concat.editor.text.TextLooks.look(a.optString("preset"))
                val look = JSONObject(target?.text?.toString() ?: "{}").apply {
                    remove("content")
                    if (target == null) { put("fontSize", 0.07); put("color", "#FFFFFF"); put("fontWeight", 700); put("fontFamily", app.concat.editor.text.JeilFonts.BASE) }
                    preset?.style?.let { st -> st.keys().forEach { k -> put(k, st.get(k)) } }
                    if (a.has("size")) put("fontSize", (num("size", 64.0) / 1000.0).coerceIn(0.02, 0.25))
                    a.optString("color").takeIf { it.isNotBlank() }?.let { put("color", it) }
                    if (a.optBoolean("bold", false)) put("fontWeight", 800)
                    a.optString("outline").takeIf { it.isNotBlank() }?.let { put("strokeColor", it); put("strokeWidth", 0.009) }
                    a.optString("box").takeIf { it.isNotBlank() }?.let { put("background", it); put("backgroundPaddingX", 0.02); put("backgroundPaddingY", 0.01); put("backgroundRadius", 0.008) }
                }
                val font = app.concat.editor.text.JeilFonts.byId(a.optString("font").ifBlank { preset?.font })
                var fontPair: Pair<String, String>? = null
                if (font != null) {
                    look.put("fontFamily", font.family); if (!font.bundled) look.put("fontWeight", font.weight)
                    if (!font.bundled) {
                        val file = try { app.concat.editor.text.JeilFonts.ensure(ctx, font) } catch (e: Exception) { null }
                        if (file != null) fontPair = font.family to file.absolutePath else look.put("fontFamily", app.concat.editor.text.JeilFonts.BASE)
                    }
                }
                val motion = app.concat.editor.text.TextLooks.motion(a.optString("motion").ifBlank { preset?.motion ?: "" })?.json
                val style = JSONObject(look.toString()).put("content", content)
                val pre = listOfNotNull(fontPair?.let { Commands.addFont(it.first, it.second) })
                val label = (preset?.let { if (Locale.getDefault().language == "ko") it.ko else it.en } ?: tr("Text"))
                val err = editor.aiEdit(label) { api, path, v ->
                    if (target != null) {
                        api.apply(path, Commands.batch(pre + Commands.updateClip(target.id, JSONObject().put("text", style)) +
                            listOfNotNull(motion?.let { Commands.updateClip(target.id, JSONObject().put("motion", it)) })))
                    } else {
                        val start = num("time", editor.ui.value.position).coerceIn(0.0, v.duration.coerceAtLeast(0.0))
                        var next = api.apply(path, Commands.batch(pre + Commands.addTextClip(start, style, if (a.has("duration")) num("duration", 3.0) else null)))
                        val id = next.createdId
                        if (id != null && motion != null) next = api.apply(path, Commands.updateClip(id, JSONObject().put("motion", motion)))
                        next
                    }
                }
                if (err == null) "✓ $label" + (font?.let { " · " + if (Locale.getDefault().language == "ko") it.ko else it.en } ?: "") else "! $label: $err"
            }
            "motion" -> clipOf()?.let { c ->
                val mo = app.concat.editor.text.TextLooks.motion(a.optString("motion"))
                if (mo == null) "! " + tr("Animation") else edit(tr("Animation")) { Commands.updateClip(c.id, JSONObject().put("motion", mo.json ?: JSONObject.NULL)) }
            } ?: "! " + tr("Animation")
            "aspect" -> {
                val parts = a.optString("ratio").split(":", "/", "x").mapNotNull { it.trim().toDoubleOrNull() }
                if (parts.size != 2 || parts[0] <= 0 || parts[1] <= 0) "! " + tr("Aspect") else {
                    val short = minOf(view.width, view.height).coerceAtLeast(720)
                    val (w, h) = if (parts[0] >= parts[1]) (short * parts[0] / parts[1]).even() to short else short to (short * parts[1] / parts[0]).even()
                    val err = editor.aiEdit(tr("Aspect")) { api, path, v -> api.setVideo(path, w, h, v.rateNum, v.rateDen) }
                    if (err == null) "✓ " + tr("Aspect") + " ${a.optString("ratio")}" else "! " + tr("Aspect")
                }
            }
            "fps" -> {
                val fps = a.optInt("value", 30).coerceIn(1, 120)
                val err = editor.aiEdit("FPS") { api, path, v -> api.setVideo(path, v.width, v.height, fps.toLong(), 1L) }
                if (err == null) "✓ ${fps}fps" else "! fps"
            }
            "background" -> {
                val bg = when (a.optString("kind")) {
                    "blur" -> JSONObject().put("kind", "blur").put("amount", num("amount", 0.5))
                    "color" -> JSONObject().put("kind", "color").put("color", a.optString("color").ifBlank { "#000000" })
                    else -> JSONObject().put("kind", "none")
                }
                edit(tr("Background")) { v -> Commands.setTimelineBackground(v.timelineId, bg) }
            }
            "rename" -> a.optString("name").takeIf { it.isNotBlank() }?.let { editor.rename(it); "✓ " + tr("Rename") } ?: "! " + tr("Rename")
            "cover" -> edit(tr("Cover")) { Commands.setCover(time = num("time", editor.ui.value.position)) }
            "beat_cut" -> {
                val s = song() ?: return "! " + tr("Put a song on the timeline first: the beats are found in it.")
                val file = view.media.firstOrNull { it.id == s.mediaId }?.path ?: return "! " + tr("Cut on the beat")
                val beats = try { withContext(Dispatchers.IO) { ctx.concat.api.mediaBeats(file) } } catch (e: Exception) { return "! " + tr("The beat could not be found in this song.") }
                val every = a.optInt("every", 2).let { if (it in listOf(1, 2, 4, 8)) it else 2 }
                val times = cutTimes(beats, s, view, every)
                if (times.isEmpty()) return "! " + tr("Cut on the beat")
                val main = view.tracks.getOrNull(mainTrackIndex(view))?.id
                val pictures = view.clips.filter { it.trackId == main && (it.kind == ClipKind.Video || it.kind == ClipKind.Image) }
                val cmds = times.sortedDescending().mapNotNull { t -> pictures.firstOrNull { t > it.start + 0.04 && t < it.end - 0.04 }?.let { Commands.splitClips(listOf(it.id), t) } }
                val bpm = beats.tempo?.let { " · %.0f BPM".format(it) } ?: ""
                editor.select(null)
                edit(tr("Cut on the beat") + " ${cmds.size + 1}$bpm") { Commands.batch(cmds) }
            }
            "music_volume" -> song()?.let { s -> edit(tr("Music volume")) { Commands.updateClip(s.id, JSONObject().put("volume", num("value", 1.0).coerceIn(0.0, 2.0))) } } ?: "! " + tr("Music volume")
            "video_sound" -> {
                val vids = view.clips.filter { it.kind == ClipKind.Video }
                if (vids.isEmpty()) "! " + tr("Video sound") else edit(tr("Video sound")) { Commands.batch(vids.map { Commands.updateClip(it.id, JSONObject().put("volume", num("value", 0.3).coerceIn(0.0, 2.0))) }) }
            }
            "fit_music" -> song()?.let { s ->
                val end = view.pictureEnd
                if (end <= s.start + 0.5 || s.end <= end + 0.01) "✓ " + tr("The music already ends with the video.")
                else edit(tr("Fit music")) { Commands.batch(listOf(Commands.trimClip(s.id, "end", end - s.end, ripple = false), Commands.updateClip(s.id, JSONObject().put("fadeOut", 2.0)))) }
            } ?: "! " + tr("Fit music")
            "fade_music" -> song()?.let { s ->
                val most = s.duration / 2
                edit(tr("Fade")) { Commands.updateClip(s.id, JSONObject().put("fadeIn", num("in", 1.0).coerceIn(0.0, most)).put("fadeOut", num("out", 2.5).coerceIn(0.0, most))) }
            } ?: "! " + tr("Fade")
            "export_settings" -> {
                val old = ExportSettings.load(ctx)
                val codec = a.optString("codec").takeIf { it in ExportSettings.CODECS } ?: old.codec
                val usable = if (PhoneEncoders.supports(codec)) codec else "h264"
                val next = old.copy(
                    shortSide = a.optInt("shortSide", old.shortSide).let { s -> ExportSettings.SIZES.minByOrNull { kotlin.math.abs(it - s) } ?: 1080 },
                    fps = a.optInt("fps", old.fps).let { f -> ExportSettings.RATES.minByOrNull { kotlin.math.abs(it - f) } ?: 0 },
                    codec = usable,
                    rateMode = a.optString("rateMode").takeIf { it == "quality" || it == "average" } ?: if (a.has("bitrateMbps")) "average" else old.rateMode,
                    crf = a.optInt("crf", old.crf).coerceIn(14, 32),
                    bitrateMbps = num("bitrateMbps", old.bitrateMbps).coerceIn(1.0, 120.0),
                    tenBit = if (a.has("tenBit")) a.optBoolean("tenBit") && PhoneEncoders.supportsTenBit(usable) else old.tenBit,
                    fullRange = if (a.has("fullRange")) a.optBoolean("fullRange") else old.fullRange,
                )
                ExportSettings.save(ctx, next)
                val rate = if (next.rateMode == "average") "${next.bitrateMbps.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }}Mbps" else "CRF ${next.crf}"
                "✓ " + tr("Export settings") + ": ${ExportSettings.sizeLabel(next.shortSide)} · ${if (next.fps == 0) tr("Same as project") else "${next.fps}fps"} · ${next.codec.uppercase(Locale.ROOT)} · $rate" +
                    if (usable != codec) " (" + tr("this phone has no") + " ${codec.uppercase(Locale.ROOT)})" else ""
            }
            "export" -> { editor.export(ExportSettings.load(ctx)); "✓ " + tr("Export started") }
            else -> "! $op"
        }
    }

    private fun Double.even(): Int = (this / 2).roundToInt() * 2
}
