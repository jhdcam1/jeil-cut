// SPDX-License-Identifier: AGPL-3.0-or-later
// SPDX-FileCopyrightText: 2026 JEIL Video Vision

package app.concat.editor.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/**
 * "Sign in with ChatGPT": the same OAuth the Codex app uses (PKCE, a
 * one-shot listener on localhost:1455 for the browser's redirect). The
 * user signs in to OpenAI in their browser; the tokens stay on the phone.
 */
object ChatGptAuth {
    private const val TAG = "jeil-ai"
    private const val ISSUER = "https://auth.openai.com"
    private const val CLIENT_ID = "app_EMoamEEZ73f0CkXaXp7hrann"
    private const val PORT = 1455
    private const val REDIRECT = "http://localhost:1455/auth/callback"

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Opens the browser and waits (up to 5 minutes) for the sign-in to come back. */
    suspend fun signIn(context: Context): ChatGptTokens = withContext(Dispatchers.IO) {
        val verifier = b64(ByteArray(48).also { SecureRandom().nextBytes(it) })
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val state = b64(ByteArray(24).also { SecureRandom().nextBytes(it) })
        val got = CompletableDeferred<String>()
        val sockets = listOfNotNull(
            open(InetAddress.getByName("127.0.0.1")),
            open(InetAddress.getByName("::1")),
        )
        if (sockets.isEmpty()) throw IllegalStateException("port 1455")
        sockets.forEach { server -> Thread { serve(server, state, got) }.apply { isDaemon = true }.start() }
        try {
            val url = "$ISSUER/oauth/authorize?response_type=code&client_id=$CLIENT_ID&redirect_uri=${enc(REDIRECT)}" +
                "&scope=${enc("openid profile email offline_access")}&code_challenge=$challenge&code_challenge_method=S256" +
                "&id_token_add_organization_claims=true&codex_cli_simplified_flow=true&state=$state&originator=codex_cli_rs"
            withContext(Dispatchers.Main) {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            val code = withTimeout(5 * 60 * 1000L) { got.await() }
            val body = "grant_type=authorization_code&code=${enc(code)}&redirect_uri=${enc(REDIRECT)}&client_id=$CLIENT_ID&code_verifier=${enc(verifier)}"
            tokens(post("$ISSUER/oauth/token", body), null)
        } finally {
            sockets.forEach { runCatching { it.close() } }
        }
    }

    /** A fresh access token when the old one is near its end. */
    suspend fun fresh(context: Context): ChatGptTokens {
        val t = AiSettings.chatgpt(context) ?: throw IllegalStateException(app.concat.editor.tr("Sign in to ChatGPT first."))
        if (t.expires > System.currentTimeMillis() + 120_000) return t
        if (t.refresh.isBlank()) return t
        return withContext(Dispatchers.IO) {
            val body = "grant_type=refresh_token&refresh_token=${enc(t.refresh)}&client_id=$CLIENT_ID&scope=${enc("openid profile email")}"
            val next = tokens(post("$ISSUER/oauth/token", body), t)
            AiSettings.setChatgpt(context, next)
            next
        }
    }

    private fun open(address: InetAddress): ServerSocket? = try {
        ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(address, PORT)); soTimeout = 5 * 60 * 1000 }
    } catch (e: Exception) {
        Log.w(TAG, "listen $address:$PORT failed: ${e.message}")
        null
    }

    private fun serve(server: ServerSocket, state: String, got: CompletableDeferred<String>) {
        while (!got.isCompleted && !server.isClosed) {
            val socket: Socket = try { server.accept() } catch (e: Exception) { return }
            socket.use { s ->
                val line = BufferedReader(InputStreamReader(s.getInputStream())).readLine() ?: return@use
                val target = line.split(" ").getOrNull(1) ?: "/"
                val uri = Uri.parse("http://localhost$target")
                val code = uri.getQueryParameter("code")
                val ok = uri.path == "/auth/callback" && code != null && uri.getQueryParameter("state") == state
                val page = if (ok) DONE else FAILED
                val bytes = page.toByteArray()
                s.getOutputStream().apply {
                    write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(bytes)
                    flush()
                }
                if (ok) got.complete(code!!)
            }
        }
    }

    private fun post(url: String, form: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write(form.toByteArray()) }
        val text = (if (c.responseCode < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        if (c.responseCode >= 400) throw IllegalStateException("ChatGPT ${c.responseCode}: ${text.take(200)}")
        return JSONObject(text)
    }

    private fun claims(jwt: String): JSONObject = try {
        JSONObject(String(Base64.decode(jwt.split(".")[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)))
    } catch (e: Exception) { JSONObject() }

    private fun tokens(reply: JSONObject, old: ChatGptTokens?): ChatGptTokens {
        val access = reply.getString("access_token")
        val id = reply.optString("id_token").ifBlank { old?.idToken ?: "" }
        val idClaims = claims(id)
        val auth = idClaims.optJSONObject("https://api.openai.com/auth") ?: claims(access).optJSONObject("https://api.openai.com/auth")
        val exp = claims(access).optLong("exp", 0L).takeIf { it > 0 }?.times(1000)
            ?: (System.currentTimeMillis() + reply.optLong("expires_in", 3600) * 1000)
        return ChatGptTokens(
            access = access,
            refresh = reply.optString("refresh_token").ifBlank { old?.refresh ?: "" },
            idToken = id,
            account = auth?.optString("chatgpt_account_id").orEmpty().ifBlank { old?.account ?: "" },
            email = idClaims.optString("email").ifBlank { old?.email ?: "" },
            expires = exp,
        )
    }

    private const val STYLE = "<meta name=viewport content='width=device-width,initial-scale=1'><style>body{font-family:sans-serif;background:#050506;color:#f5f5f7;text-align:center;padding:60px 24px}a{display:inline-block;margin-top:24px;padding:14px 28px;border-radius:24px;background:#d4af6a;color:#1a1408;text-decoration:none;font-weight:600}</style>"
    private const val DONE = "<!doctype html><meta charset=utf-8>$STYLE<h2>ChatGPT 연결 완료</h2><p>제일 컷으로 돌아가세요.<br>Signed in. Go back to JEIL Cut.</p><a href='jeilcut://ai'>제일 컷으로 돌아가기</a>"
    private const val FAILED = "<!doctype html><meta charset=utf-8>$STYLE<h2>연결하지 못했습니다</h2><p>제일 컷에서 다시 시도해 주세요.</p>"
}
