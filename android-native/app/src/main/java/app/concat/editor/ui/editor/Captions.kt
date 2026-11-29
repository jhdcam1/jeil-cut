// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 Jareer Abdullah

package app.concat.editor.ui.editor

import app.concat.editor.tr

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.concat.editor.api.CaptionSegment
import app.concat.editor.api.Clip
import app.concat.editor.api.JobTracker
import app.concat.editor.api.errorMessage
import app.concat.editor.api.wasCancelled
import app.concat.editor.concat
import app.concat.editor.ui.Palette
import app.concat.editor.ui.components.ToolPanel
import app.concat.editor.ui.theme.ConcatColors
import app.concat.editor.ui.timecode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The languages offered; null is "find it by ear". */
val CAPTION_LANGUAGES: List<Pair<String?, String>> = listOf(
    null to tr("Auto"), "en" to tr("English"), "es" to tr("Spanish"), "fr" to tr("French"), "de" to tr("German"),
    "pt" to tr("Portuguese"), "it" to tr("Italian"), "nl" to tr("Dutch"), "ar" to tr("Arabic"), "hi" to tr("Hindi"),
    "ur" to tr("Urdu"), "tr" to tr("Turkish"), "ru" to tr("Russian"), "ja" to tr("Japanese"), "ko" to tr("Korean"), "zh" to tr("Chinese"),
)

enum class CaptionsStep { Setup, Hearing, Review }

data class CaptionsUi(
    val step: CaptionsStep = CaptionsStep.Setup,
    val clipId: String? = null,
    val model: String? = null,
    val language: String? = null,
    val placement: String = "bottom",
    val size: String = "medium",
    val stage: String = "",
    val fraction: Float = 0f,
    val segments: List<CaptionSegment> = emptyList(),
    val error: String? = null,
    val translating: Boolean = false,
)

/**
 * Captions for one project: `captions.transcribe` as a job, its words
 * held for correcting, then `captions.place` through the editor, one undo
 * step. The job outlives the sheet: close it while hearing and open it
 * again to find it still going.
 */
class CaptionsViewModel(application: Application, private val path: String) : AndroidViewModel(application) {
    private val api = application.concat.api
    private val _ui = MutableStateFlow(CaptionsUi())
    val ui: StateFlow<CaptionsUi> = _ui
    private val tracker = JobTracker("captions", ::handle)

    init {
        viewModelScope.launch { api.rawEvents.collect { tracker.offer(it) } }
    }

    private fun handle(event: JSONObject) {
        when (event.optString("event")) {
            "captions.progress" -> _ui.update { it.copy(stage = event.optString("stage"), fraction = event.optDouble("fraction", 0.0).toFloat()) }
            "captions.done" -> {
                tracker.stop()
                val segments = CaptionSegment.list(event.optJSONArray("segments"))
                _ui.update {
                    it.copy(
                        step = if (segments.isEmpty()) CaptionsStep.Setup else CaptionsStep.Review,
                        segments = segments,
                        error = if (segments.isEmpty()) tr("Nothing was said in that clip.") else null,
                    )
                }
            }
            "captions.failed" -> {
                tracker.stop()
                _ui.update { it.copy(step = CaptionsStep.Setup, error = if (event.wasCancelled()) null else event.errorMessage()) }
            }
        }
    }

    fun chooseClip(id: String) = _ui.update { if (it.step == CaptionsStep.Setup) it.copy(clipId = id) else it }
    fun chooseModel(id: String) = _ui.update { it.copy(model = id) }
    fun chooseLanguage(code: String?) = _ui.update { it.copy(language = code) }
    fun choosePlacement(value: String) = _ui.update { it.copy(placement = value) }
    fun chooseSize(value: String) = _ui.update { it.copy(size = value) }
    fun dismissError() = _ui.update { it.copy(error = null) }

    fun transcribe() {
        val now = _ui.value
        val clip = now.clipId ?: return
        val model = now.model ?: return
        _ui.update { it.copy(step = CaptionsStep.Hearing, stage = "starting", fraction = 0f, error = null) }
        tracker.expect()
        viewModelScope.launch {
            try {
                tracker.start(api.captionsTranscribe(path, clip, model, now.language))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                tracker.stop()
                _ui.update { it.copy(step = CaptionsStep.Setup, error = error.message ?: tr("Captions did not start.")) }
            }
        }
    }

    fun cancel() {
        val job = tracker.job
        if (job == null) {
            tracker.stop()
            _ui.update { it.copy(step = CaptionsStep.Setup) }
            return
        }
        viewModelScope.launch {
            try {
                api.captionsCancel(job)
            } catch (error: Exception) {
                tracker.stop()
                _ui.update { it.copy(step = CaptionsStep.Setup) }
            }
        }
    }

    fun editSegment(index: Int, text: String) = _ui.update { ui ->
        ui.copy(segments = ui.segments.mapIndexed { i, segment -> if (i == index) segment.copy(text = text) else segment })
    }

    /** Every heard line into [lang] at once, by the AI the user chose for AI edit. */
    fun translate(lang: String) {
        val lines = _ui.value.segments
        if (lines.isEmpty() || _ui.value.translating) return
        _ui.update { it.copy(translating = true, error = null) }
        viewModelScope.launch {
            try {
                val name = mapOf("ko" to "Korean", "en" to "English", "ja" to "Japanese", "zh" to "Simplified Chinese")[lang] ?: lang
                val system = "You translate video captions. Reply with ONE JSON array of strings only: the same number of items, in the same order, each translated into $name. Keep them short and natural for subtitles."
                val user = org.json.JSONArray(lines.map { it.text }).toString()
                val answer = app.concat.editor.ai.AiClient.ask(getApplication<Application>(), system, user)
                val from = answer.indexOf('['); val to = answer.lastIndexOf(']')
                val arr = org.json.JSONArray(answer.substring(from, to + 1))
                if (arr.length() != lines.size) throw IllegalStateException(tr("The translation came back with a different number of lines."))
                _ui.update { ui -> ui.copy(segments = ui.segments.mapIndexed { i, seg -> seg.copy(text = arr.optString(i, seg.text)) }) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _ui.update { it.copy(error = tr("Translation failed.") + " " + (error.message ?: "")) }
            } finally {
                _ui.update { it.copy(translating = false) }
            }
        }
    }

    fun discard() = _ui.update { it.copy(step = CaptionsStep.Setup, segments = emptyList()) }

    /** The words, as corrected, over their clip as titles. */
    fun place(editor: EditorViewModel, done: () -> Unit) {
        val now = _ui.value
        val clip = now.clipId ?: return
        val segments = now.segments.filter { it.text.isNotBlank() }
        if (segments.isEmpty()) return
        editor.edit(tr("Captions")) { api.captionsPlace(path, clip, segments, now.placement, now.size) }
        _ui.update { it.copy(step = CaptionsStep.Setup, segments = emptyList()) }
        done()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptionsSheet(captions: CaptionsViewModel, editor: EditorViewModel, preferClip: String?, onDismiss: () -> Unit) {
    val ui by captions.ui.collectAsStateWithLifecycle()
    val editorUi by editor.ui.collectAsStateWithLifecycle()
    val store = editor.models
    val models by store.state.collectAsStateWithLifecycle()
    val view = editorUi.view
    val sound: List<Clip> = view?.clips?.filter { it.kind.hasSound } ?: emptyList()

    LaunchedEffect(Unit) {
        store.refresh()
        if (ui.language == null && java.util.Locale.getDefault().language == "ko") captions.chooseLanguage("ko")
    }
    LaunchedEffect(preferClip, sound.size) {
        val wanted = preferClip?.takeIf { id -> sound.any { it.id == id } } ?: ui.clipId?.takeIf { id -> sound.any { it.id == id } }
        (wanted ?: sound.firstOrNull()?.id)?.let(captions::chooseClip)
    }
    LaunchedEffect(models.info.transcribers) {
        val current = models.info.transcribers.firstOrNull { it.id == ui.model }
        val wrongTongue = java.util.Locale.getDefault().language != "en" && current?.englishOnly == true &&
            models.info.transcribers.any { it.downloaded && !it.englishOnly }
        if (ui.model == null || wrongTongue || models.info.transcribers.none { it.id == ui.model && it.downloaded }) {
            val english = java.util.Locale.getDefault().language == "en"
            val got = models.info.transcribers.filter { it.downloaded }
            (if (english) got.firstOrNull() else got.firstOrNull { !it.englishOnly } ?: got.firstOrNull())?.let { captions.chooseModel(it.id) }
        }
    }

    ToolPanel(tr("Auto captions"), onClose = onDismiss, scroll = false, padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ui.error?.let { Text(it, color = ConcatColors.warn, fontSize = 12.sp) }
            when (ui.step) {
                CaptionsStep.Setup -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (sound.isEmpty()) {
                        SectionLabel(tr("Add a video or a sound with speech in it first."))
                    } else {
                        SectionLabel(tr("Clip"))
                        ChoiceChips(sound.map { it.id }, ui.clipId ?: "", { id ->
                            val clip = sound.first { it.id == id }
                            "${clip.name.ifBlank { clip.kind.name }.take(18)} · ${timecode(clip.start, view?.fps ?: 30.0)}"
                        }, captions::chooseClip)
                    }
                    SectionLabel(tr("Speech model"))
                    ModelPicker(models.info.transcribers, ui.model, models.downloads, { captions.chooseModel(it.id) }, store::download)
                    val englishOnly = models.info.transcribers.firstOrNull { it.id == ui.model }?.englishOnly == true
                    if (englishOnly && java.util.Locale.getDefault().language != "en") {
                        Text(tr("This model hears English only. For Korean speech, download a Multilingual model and choose it."), color = ConcatColors.warn, fontSize = 12.sp)
                    }
                    if (!englishOnly) {
                        SectionLabel(tr("Language"))
                        ChoiceChips(CAPTION_LANGUAGES, CAPTION_LANGUAGES.first { it.first == ui.language }, { it.second }) {
                            captions.chooseLanguage(it.first)
                        }
                    }
                    SectionLabel(tr("Placement"))
                    ChoiceChips(listOf("top", "middle", "bottom"), ui.placement, { tr(it.replaceFirstChar(Char::uppercase)) }, captions::choosePlacement)
                    SectionLabel(tr("Size"))
                    ChoiceChips(listOf("small", "medium", "large"), ui.size, { tr(it.replaceFirstChar(Char::uppercase)) }, captions::chooseSize)
                }
                    val ready = models.info.transcribers.any { it.id == ui.model && it.downloaded }
                    if (!ready) SectionLabel(tr("Download a speech model above, then tap it to choose it."))
                    Button(
                        onClick = captions::transcribe,
                        enabled = ui.clipId != null && ready,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(tr("Transcribe")) }
                }
                CaptionsStep.Hearing -> {
                    JobProgress(ui.stage, ui.fraction)
                    SectionLabel(tr("It carries on if you close this panel."))
                    OutlinedButton(onClick = captions::cancel, modifier = Modifier.fillMaxWidth()) { Text(tr("Cancel")) }
                }
                CaptionsStep.Review -> {
                    SectionLabel(tr("Lines heard:") + " ${ui.segments.size}. " + tr("Correct any before placing them."))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("AI translate") + ":", color = Palette.muted, fontSize = 12.sp)
                        for ((code, label) in listOf("ko" to "한국어", "en" to "English", "ja" to "日本語", "zh" to "中文")) {
                            OutlinedButton(onClick = { captions.translate(code) }, enabled = !ui.translating) { Text(label, fontSize = 12.sp) }
                        }
                    }
                    if (ui.translating) Text(tr("Translating…"), color = ConcatColors.accent, fontSize = 12.sp)
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(ui.segments) { index, segment ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    timecode(segment.start, view?.fps ?: 30.0),
                                    color = Palette.muted,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                                OutlinedTextField(
                                    value = segment.text,
                                    onValueChange = { captions.editSegment(index, it) },
                                    modifier = Modifier.weight(1f),
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                    maxLines = 3,
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = captions::discard, modifier = Modifier.weight(1f)) { Text(tr("Discard")) }
                        Button(
                            onClick = { captions.place(editor, onDismiss) },
                            enabled = ui.segments.any { it.text.isNotBlank() },
                            modifier = Modifier.weight(1f),
                        ) { Text(tr("Place")) }
                    }
                }
            }
            Spacer(Modifier.navigationBarsPadding().padding(bottom = 8.dp))
        }
    }
}
