// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ai

import android.content.Context
import android.util.Log
import app.concat.editor.BuildConfig
import app.concat.editor.tr
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class AiException(message: String, val noCredit: Boolean = false) : Exception(message)

/** One question to the AI the user picked: JEIL AI (credits), their own ChatGPT account, or their own Claude key. */
object AiClient {
    private const val TAG = "jeil-ai"
    const val SERVER = "https://jeilcut.jmv1.app"
    private val CHATGPT_MODELS = listOf("gpt-6.2-sol", "gpt-5.5", "gpt-5.6-terra", "gpt-5.4")

    suspend fun ask(context: Context, system: String, user: String): String = when (AiSettings.engine(context)) {
        AiSettings.CHATGPT -> chatgpt(context, system, user)
        AiSettings.CLAUDE -> claude(context, system, user)
        else -> jeil(context, system, user)
    }

    // -- JEIL AI: our server, paid in JEIL credits --

    suspend fun register(context: Context): JSONObject = withContext(Dispatchers.IO) {
        val reply = http("$SERVER/api/acct/register", JSONObject(), jeilHeaders(context))
        AiSettings.setCredits(context, reply.optInt("credits", 0))
        reply
    }

    private fun jeilHeaders(context: Context) = mapOf(
        "x-key" to AiSettings.wallet(context),
        "x-app" to "jeilcut/${BuildConfig.VERSION_NAME}",
    )

    private suspend fun jeil(context: Context, system: String, user: String): String = withContext(Dispatchers.IO) {
        if (AiSettings.credits(context) < 0) register(context)
        val body = JSONObject().put("system", system).put("user", user)
        val reply = try {
            http("$SERVER/api/ai/chat", body, jeilHeaders(context), timeout = 90_000)
        } catch (e: HttpError) {
            if (e.code == 401) {
                register(context)
                http("$SERVER/api/ai/chat", body, jeilHeaders(context), timeout = 90_000)
            } else if (e.code == 402) {
                throw AiException(tr("Not enough JEIL credits."), noCredit = true)
            } else if (e.code == 429) {
                throw AiException(tr("Today's AI limit is used up. Try again tomorrow."))
            } else throw AiException(tr("JEIL AI did not answer.") + " (${e.code})")
        }
        AiSettings.setCredits(context, reply.optInt("credits", AiSettings.credits(context)))
        reply.optString("text")
    }

    /** Server-confirmed credits for a store purchase (Google Play token or Samsung purchase id). */
    suspend fun confirmPurchase(context: Context, product: String, token: String): JSONObject = withContext(Dispatchers.IO) {
        val reply = http("$SERVER/api/purchase", JSONObject().put("product", product).put("token", token).put("store", BuildConfig.STORE), jeilHeaders(context))
        AiSettings.setCredits(context, reply.optInt("credits", 0))
        reply
    }

    // -- the user's own Claude key --

    private suspend fun claude(context: Context, system: String, user: String): String = withContext(Dispatchers.IO) {
        val key = AiSettings.claudeKey(context).ifBlank { throw AiException(tr("Enter your Claude API key first.")) }
        val body = JSONObject().put("model", AiSettings.claudeModel(context)).put("max_tokens", 3000).put("system", system)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))
        val reply = try {
            http("https://api.anthropic.com/v1/messages", body, mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"), timeout = 120_000)
        } catch (e: HttpError) {
            throw AiException(if (e.code == 401) tr("The Claude API key was refused.") else "Claude ${e.code}: ${e.body.take(160)}")
        }
        val parts = reply.optJSONArray("content") ?: JSONArray()
        (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }.filter { it.optString("type") == "text" }.joinToString("") { it.optString("text") }
    }

    // -- the user's own ChatGPT account (Codex backend) --

    private suspend fun chatgpt(context: Context, system: String, user: String): String = withContext(Dispatchers.IO) {
        val t = try { ChatGptAuth.fresh(context) } catch (e: Exception) { throw AiException(e.message ?: tr("Sign in to ChatGPT first.")) }
        val models = buildList {
            AiSettings.chatgptModel(context)?.let { add(it) }
            addAll(listModels(t))
            addAll(CHATGPT_MODELS)
        }.distinct()
        var last = ""
        for (model in models.take(6)) {
            for (inlined in listOf(false, true)) {
                try {
                    val text = codex(t, model, system, user, inlined)
                    if (text.isNotBlank()) {
                        AiSettings.setChatgptModel(context, model)
                        return@withContext text
                    }
                } catch (e: HttpError) {
                    last = "${e.code} ${e.body.take(160)}"
                    if (e.code == 401) {
                        AiSettings.setChatgpt(context, null)
                        throw AiException(tr("The ChatGPT sign-in has ended. Sign in again."))
                    }
                    if (e.code == 429) throw AiException(tr("ChatGPT usage limit reached. Try again later."))
                    // 400: this model or these instructions are not taken; try the next way.
                    if (e.code == 400 && !e.body.contains("nstruction")) break
                }
            }
        }
        Log.w(TAG, "chatgpt failed: $last")
        throw AiException("ChatGPT: $last")
    }

    private fun listModels(t: ChatGptTokens): List<String> = try {
        val c = URL("https://chatgpt.com/backend-api/codex/models?client_version=0.99.0").openConnection() as HttpURLConnection
        codexHeaders(t).forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        if (c.responseCode != 200) emptyList() else {
            val arr = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("models") ?: JSONArray()
            val slugs = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("slug")?.takeIf { s -> s.isNotBlank() } }
            val liked = CHATGPT_MODELS.filter { it in slugs }
            liked + slugs.filter { it !in liked && !it.contains("mini") }
        }
    } catch (e: Exception) { emptyList() }

    private fun codexHeaders(t: ChatGptTokens) = buildMap {
        put("Authorization", "Bearer ${t.access}")
        if (t.account.isNotBlank()) put("chatgpt-account-id", t.account)
        put("OpenAI-Beta", "responses=experimental")
        put("originator", "codex_cli_rs")
    }

    private fun codex(t: ChatGptTokens, model: String, system: String, user: String, inline: Boolean): String {
        val input = JSONArray()
        if (inline) input.put(message("user", system))
        input.put(message("user", user))
        val body = JSONObject().put("model", model)
            .put("instructions", if (inline) "You are a helpful assistant inside a video editing app." else system)
            .put("input", input).put("tools", JSONArray()).put("tool_choice", "auto").put("parallel_tool_calls", false)
            .put("store", false).put("stream", true).put("include", JSONArray())
        val c = URL("https://chatgpt.com/backend-api/codex/responses").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 20_000; c.readTimeout = 120_000
        codexHeaders(t).forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.setRequestProperty("session_id", UUID.randomUUID().toString())
        c.setRequestProperty("Accept", "text/event-stream")
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        if (c.responseCode >= 400) throw HttpError(c.responseCode, c.errorStream?.bufferedReader()?.readText() ?: "")
        val out = StringBuilder()
        var done: String? = null
        c.inputStream.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val ev = runCatching { JSONObject(data) }.getOrNull() ?: continue
                when (ev.optString("type")) {
                    "response.output_text.delta" -> out.append(ev.optString("delta"))
                    "response.completed" -> done = outputText(ev.optJSONObject("response"))
                    "response.failed", "error" -> throw HttpError(400, ev.toString())
                }
            }
        }
        return out.toString().ifBlank { done ?: "" }
    }

    private fun message(role: String, text: String) = JSONObject().put("type", "message").put("role", role)
        .put("content", JSONArray().put(JSONObject().put("type", "input_text").put("text", text)))

    private fun outputText(response: JSONObject?): String {
        val items = response?.optJSONArray("output") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until items.length()) {
            val content = items.optJSONObject(i)?.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) content.optJSONObject(j)?.takeIf { it.optString("type") == "output_text" }?.let { sb.append(it.optString("text")) }
        }
        return sb.toString()
    }

    // -- plumbing --

    class HttpError(val code: Int, val body: String) : Exception("HTTP $code")

    private fun http(url: String, body: JSONObject, headers: Map<String, String>, timeout: Int = 30_000): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 20_000; c.readTimeout = timeout
        c.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        if (code >= 400) throw HttpError(code, text)
        return JSONObject(text)
    }
}
