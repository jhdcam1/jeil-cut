// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.text

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Free Korean faces (all SIL Open Font License 1.1, from Google Fonts),
 * fetched on first use through jeilcut.jmv1.app and kept on the phone.
 * [family] is the name inside the file, what a title names.
 */
data class JeilFont(val id: String, val ko: String, val en: String, val family: String, val file: String, val weight: Int = 400, val sizeKb: Int = 0) {
    val bundled: Boolean get() = file.isEmpty()
}

object JeilFonts {
    const val BASE = "Noto Sans CJK SC"
    val ALL = listOf(
        JeilFont("basic", "기본 고딕", "Basic Gothic", BASE, "", 700),
        JeilFont("blackhansans", "검은고딕", "Black Han Sans", "Black Han Sans", "BlackHanSans-Regular.ttf", 400, 975),
        JeilFont("dohyeon", "도현", "Do Hyeon", "Do Hyeon", "DoHyeon-Regular.ttf", 400, 859),
        JeilFont("jua", "주아", "Jua", "Jua", "Jua-Regular.ttf", 400, 2069),
        JeilFont("bagelfatone", "베이글", "Bagel Fat One", "Bagel Fat One", "BagelFatOne-Regular.ttf", 400, 1548),
        JeilFont("nanumgothic-xb", "나눔고딕 굵게", "Nanum Gothic ExtraBold", "NanumGothicExtraBold", "NanumGothic-ExtraBold.ttf", 400, 2063),
        JeilFont("nanumgothic", "나눔고딕", "Nanum Gothic", "NanumGothic", "NanumGothic-Bold.ttf", 700, 2025),
        JeilFont("nanummyeongjo", "나눔명조", "Nanum Myeongjo", "NanumMyeongjo", "NanumMyeongjo-Bold.ttf", 700, 3002),
        JeilFont("nanumpen", "나눔손글씨 펜", "Nanum Pen", "Nanum Pen", "NanumPenScript-Regular.ttf", 400, 3126),
        JeilFont("nanumbrush", "나눔손글씨 붓", "Nanum Brush", "Nanum Brush Script", "NanumBrushScript-Regular.ttf", 400, 3481),
        JeilFont("gowundodum", "고운돋움", "Gowun Dodum", "Gowun Dodum", "GowunDodum-Regular.ttf", 400, 7059),
        JeilFont("sunflower", "해바라기", "Sunflower", "Sunflower", "Sunflower-Bold.ttf", 700, 728),
        JeilFont("gugi", "구기", "Gugi", "Gugi", "Gugi-Regular.ttf", 400, 967),
        JeilFont("yeonsung", "연성", "Yeon Sung", "Yeon Sung", "YeonSung-Regular.ttf", 400, 2452),
        JeilFont("dongle", "동글", "Dongle", "Dongle", "Dongle-Bold.ttf", 700, 4371),
        JeilFont("gaegu", "개구쟁이", "Gaegu", "Gaegu", "Gaegu-Bold.ttf", 700, 2893),
        JeilFont("cutefont", "귀여운 폰트", "Cute Font", "Cute Font", "CuteFont-Regular.ttf", 400, 1003),
        JeilFont("singleday", "싱글데이", "Single Day", "Single Day", "SingleDay-Regular.ttf", 400, 797),
        JeilFont("songmyung", "송명", "Song Myung", "Song Myung", "SongMyung-Regular.ttf", 400, 1987),
        JeilFont("eastseadokdo", "동해독도", "East Sea Dokdo", "East Sea Dokdo", "EastSeaDokdo-Regular.ttf", 400, 3104),
        JeilFont("orbit", "오르빗", "Orbit", "Orbit", "Orbit-Regular.ttf", 400, 766),
        JeilFont("gamjaflower", "감자꽃", "Gamja Flower", "Gamja Flower", "GamjaFlower-Regular.ttf", 400, 12319),
    )

    fun byId(id: String?) = ALL.firstOrNull { it.id == id }
    fun byFamily(family: String?) = ALL.firstOrNull { it.family == family }

    private fun dir(context: Context) = File(context.filesDir, "fonts").apply { mkdirs() }
    fun fileOf(context: Context, font: JeilFont): File? = if (font.bundled) null else File(dir(context), font.file).takeIf { it.length() > 1000 }

    /** The face's file on the phone, fetched the first time. Null for the bundled face. */
    suspend fun ensure(context: Context, font: JeilFont): File? = withContext(Dispatchers.IO) {
        if (font.bundled) return@withContext null
        fileOf(context, font)?.let { return@withContext it }
        val out = File(dir(context), font.file)
        val part = File(dir(context), font.file + ".part")
        val c = URL("https://jeilcut.jmv1.app/fonts/${font.file}").openConnection() as HttpURLConnection
        c.connectTimeout = 20_000; c.readTimeout = 60_000
        if (c.responseCode != 200) throw IllegalStateException("font ${c.responseCode}")
        c.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
        if (part.length() < 1000) throw IllegalStateException("font empty")
        part.renameTo(out)
        out
    }
}
