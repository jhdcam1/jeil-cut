// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ai

import android.content.Context
import java.security.SecureRandom

/** Which AI answers the AI edit assistant, and what each one needs, kept on the phone only. */
object AiSettings {
    private const val PREFS = "jeil_ai"
    const val JEIL = "jeil"
    const val CHATGPT = "chatgpt"
    const val CLAUDE = "claude"

    val CLAUDE_MODELS = listOf("claude-haiku-5-5", "claude-sonnet-5-5", "claude-opus-5-5")

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun engine(context: Context): String = prefs(context).getString("engine", JEIL) ?: JEIL
    fun setEngine(context: Context, engine: String) = prefs(context).edit().putString("engine", engine).apply()

    fun claudeKey(context: Context): String = prefs(context).getString("claude_key", "") ?: ""
    fun setClaudeKey(context: Context, key: String) = prefs(context).edit().putString("claude_key", key.trim()).apply()
    fun claudeModel(context: Context): String = prefs(context).getString("claude_model", CLAUDE_MODELS[1]) ?: CLAUDE_MODELS[1]
    fun setClaudeModel(context: Context, model: String) = prefs(context).edit().putString("claude_model", model).apply()

    /** This phone's JEIL credit wallet number: random, made once, no name or account behind it. */
    fun wallet(context: Context): String {
        val p = prefs(context)
        p.getString("wallet", null)?.let { return it }
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val key = bytes.joinToString("") { "%02x".format(it) }
        p.edit().putString("wallet", key).apply()
        return key
    }

    fun credits(context: Context): Int = prefs(context).getInt("credits", -1)
    fun setCredits(context: Context, credits: Int) = prefs(context).edit().putInt("credits", credits).apply()

    // -- ChatGPT sign-in, as the Codex app keeps it --
    fun chatgpt(context: Context): ChatGptTokens? {
        val p = prefs(context)
        val access = p.getString("cg_access", null) ?: return null
        return ChatGptTokens(
            access = access,
            refresh = p.getString("cg_refresh", "") ?: "",
            idToken = p.getString("cg_id", "") ?: "",
            account = p.getString("cg_account", "") ?: "",
            email = p.getString("cg_email", "") ?: "",
            expires = p.getLong("cg_expires", 0L),
        )
    }

    fun setChatgpt(context: Context, t: ChatGptTokens?) {
        val e = prefs(context).edit()
        if (t == null) {
            listOf("cg_access", "cg_refresh", "cg_id", "cg_account", "cg_email", "cg_expires", "cg_model").forEach { e.remove(it) }
        } else {
            e.putString("cg_access", t.access).putString("cg_refresh", t.refresh).putString("cg_id", t.idToken)
                .putString("cg_account", t.account).putString("cg_email", t.email).putLong("cg_expires", t.expires)
        }
        e.apply()
    }

    fun chatgptModel(context: Context): String? = prefs(context).getString("cg_model", null)
    fun setChatgptModel(context: Context, model: String?) = prefs(context).edit().putString("cg_model", model).apply()

    fun ready(context: Context, engine: String = engine(context)): Boolean = when (engine) {
        CHATGPT -> chatgpt(context) != null
        CLAUDE -> claudeKey(context).isNotBlank()
        else -> true
    }
}

data class ChatGptTokens(
    val access: String,
    val refresh: String,
    val idToken: String,
    val account: String,
    val email: String,
    val expires: Long,
)
