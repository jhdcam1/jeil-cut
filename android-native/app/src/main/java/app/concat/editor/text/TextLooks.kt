// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.text

import org.json.JSONObject

/**
 * JEIL Cut's title looks: variety-show captions, news and sports lower
 * thirds like our broadcast programs (SmartCue, vMix CG), YouTube captions
 * and moods. [style] is the document's TextStyle without the words; sizes
 * are shares of the frame's height. [motion] is the look's own entrance.
 */
data class TextLook(
    val id: String,
    val ko: String,
    val en: String,
    val group: String,
    val font: String,
    val style: JSONObject,
    val motion: String? = null,
)

data class Motion(val id: String, val ko: String, val en: String, val json: JSONObject?)

object TextLooks {
    private fun s(
        size: Double, color: String, stroke: String = "", strokeWidth: Double = 0.0, shadow: Boolean = false,
        plate: String = "", padX: Double = 0.0, padY: Double = 0.0, radius: Double = 0.0, weight: Int = 400,
        tracking: Double = 0.0, italic: Boolean = false,
    ): JSONObject = JSONObject().put("fontSize", size).put("color", color).put("fontWeight", weight)
        .put("strokeColor", stroke.ifEmpty { "#000000" }).put("strokeWidth", strokeWidth).put("shadow", shadow)
        .put("background", plate).put("backgroundPaddingX", padX).put("backgroundPaddingY", padY).put("backgroundRadius", radius)
        .put("tracking", tracking).put("italic", italic)

    val GROUPS = listOf("variety" to ("예능" to "Variety"), "broadcast" to ("방송·스포츠" to "Broadcast"), "youtube" to ("유튜브" to "YouTube"), "mood" to ("감성" to "Mood"))

    val ALL = listOf(
        // 예능
        TextLook("variety-yellow", "예능 노랑", "Variety yellow", "variety", "blackhansans", s(0.085, "#FFE100", "#111111", 0.012, true), "pop"),
        TextLook("variety-white", "예능 흰 자막", "Variety white", "variety", "blackhansans", s(0.075, "#FFFFFF", "#111111", 0.011, true), "pop"),
        TextLook("variety-pink", "예능 핑크", "Variety pink", "variety", "jua", s(0.08, "#FF4FA0", "#FFFFFF", 0.011, true), "bounce"),
        TextLook("variety-sky", "예능 하늘", "Variety sky", "variety", "jua", s(0.08, "#38C8FF", "#0A2A55", 0.011, true), "bounce"),
        TextLook("variety-thought", "속마음 (괄호)", "Inner voice", "variety", "dohyeon", s(0.045, "#FFFFFF", "#0B2E8A", 0.004, false, "#1E5BFF", 0.018, 0.01, 0.02), "fade"),
        TextLook("variety-sfx", "효과음 쾅!", "Sound effect", "variety", "bagelfatone", s(0.11, "#FF3B30", "#FFFFFF", 0.014, true), "shake"),
        TextLook("variety-cute", "귀여운 말풍선", "Cute bubble", "variety", "cutefont", s(0.06, "#5A2A00", "#FFFFFF", 0.0, false, "#FFF3B0", 0.02, 0.012, 0.03), "bounce"),
        TextLook("variety-gag", "당황 자막", "Flustered", "variety", "gaegu", s(0.07, "#FFFFFF", "#2B2B2B", 0.01, true), "wiggle"),
        // 방송·스포츠 (SmartCue / vMix CG 하단 자막 느낌)
        TextLook("news-lower", "뉴스 하단 자막", "News lower third", "broadcast", "nanumgothic-xb", s(0.05, "#FFFFFF", "", 0.0, false, "#0B2A5BEE", 0.03, 0.014, 0.004), "slide-left"),
        TextLook("news-breaking", "속보", "Breaking", "broadcast", "nanumgothic-xb", s(0.05, "#FFFFFF", "", 0.0, false, "#D7001CEE", 0.03, 0.014, 0.004), "slide-left"),
        TextLook("sports-name", "선수 이름표", "Player name", "broadcast", "dohyeon", s(0.055, "#FFFFFF", "", 0.0, false, "#111318E6", 0.03, 0.014, 0.01), "slide-left"),
        TextLook("sports-score", "스코어", "Score", "broadcast", "blackhansans", s(0.07, "#FFD400", "", 0.0, false, "#000000D0", 0.025, 0.012, 0.012), "pop"),
        TextLook("interview", "인터뷰 이름", "Interview name", "broadcast", "nanumgothic", s(0.045, "#111111", "", 0.0, false, "#FFFFFFEE", 0.025, 0.012, 0.006, 700), "slide-up"),
        TextLook("live-tag", "LIVE 표시", "Live tag", "broadcast", "blackhansans", s(0.04, "#FFFFFF", "", 0.0, false, "#E50914", 0.02, 0.008, 0.006), "blink"),
        // 유튜브
        TextLook("yt-basic", "기본 자막", "Basic caption", "youtube", "nanumgothic-xb", s(0.05, "#FFFFFF", "#000000", 0.007, true), null),
        TextLook("yt-box", "반투명 박스 자막", "Boxed caption", "youtube", "nanumgothic", s(0.045, "#FFFFFF", "", 0.0, false, "#000000AA", 0.02, 0.01, 0.008, 700), null),
        TextLook("yt-title", "썸네일 제목", "Thumbnail title", "youtube", "blackhansans", s(0.12, "#FFFFFF", "#E50914", 0.016, true), "zoom"),
        TextLook("yt-highlight", "형광펜 강조", "Highlighter", "youtube", "dohyeon", s(0.06, "#111111", "", 0.0, false, "#CBF53F", 0.015, 0.006, 0.0), "pop"),
        // 감성
        TextLook("mood-vlog", "브이로그", "Vlog", "mood", "gowundodum", s(0.05, "#FFFFFF", "", 0.0, true, tracking = 0.002), "fade"),
        TextLook("mood-pen", "손글씨", "Handwriting", "mood", "nanumpen", s(0.08, "#FFFFFF", "", 0.0, true), "fade"),
        TextLook("mood-brush", "붓글씨 타이틀", "Brush title", "mood", "nanumbrush", s(0.11, "#FFFFFF", "#000000", 0.006, true), "zoom"),
        TextLook("mood-cinema", "시네마 명조", "Cinema serif", "mood", "nanummyeongjo", s(0.045, "#F2EDE4", "", 0.0, true, weight = 700, tracking = 0.006), "fade"),
        TextLook("mood-retro", "레트로 네온", "Retro neon", "mood", "orbit", s(0.07, "#00FFD5", "#3A0066", 0.008, true), "blink"),
        TextLook("mood-horror", "공포·미스터리", "Horror", "mood", "eastseadokdo", s(0.11, "#D10000", "#000000", 0.005, true), "shake"),
    )

    private fun move(kind: String, sec: Double) = JSONObject().put("kind", kind).put("seconds", sec)
    private fun m(enter: String?, exit: String?, loop: String? = null, amount: Double = 1.0): JSONObject = JSONObject().apply {
        if (enter != null) put("in", move(enter, 0.4))
        if (exit != null) put("out", move(exit, 0.3))
        if (loop != null) put("loop", move(loop, 1.0).put("amount", amount))
    }

    val MOTIONS = listOf(
        Motion("none", "없음", "None", null),
        Motion("pop", "팝", "Pop", m("pop", "fade")),
        Motion("bounce", "통통", "Bounce", m("drop", "fade", "pulse", 0.6)),
        Motion("fade", "페이드", "Fade", m("fade", "fade")),
        Motion("slide-left", "옆에서 등장", "Slide in", m("slide-left", "slide-left")),
        Motion("slide-up", "아래에서 등장", "Rise", m("slide-up", "fade")),
        Motion("zoom", "줌", "Zoom", m("zoom-in", "zoom-out")),
        Motion("shake", "흔들림", "Shake", m("pop", "fade", "jitter", 1.0)),
        Motion("wiggle", "흔들흔들", "Wiggle", m("swing", "fade", "wiggle", 0.8)),
        Motion("float", "둥실둥실", "Float", m("rise", "fade", "float", 1.0)),
        Motion("heart", "두근두근", "Heartbeat", m("pop", "fade", "heartbeat", 1.0)),
        Motion("blink", "깜빡임", "Blink", m("fade", "fade", "flicker", 0.7)),
        Motion("spin", "회전 등장", "Spin in", m("spin", "fade")),
        Motion("flip", "뒤집기 등장", "Flip in", m("flip", "flip")),
    )

    fun look(id: String?) = ALL.firstOrNull { it.id == id }
    fun motion(id: String?) = MOTIONS.firstOrNull { it.id == id }
}
