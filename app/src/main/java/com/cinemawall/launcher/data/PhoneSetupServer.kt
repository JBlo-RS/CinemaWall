package com.cinemawall.launcher.data

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.SecureRandom

/**
 * A tiny web page served by the stick while Settings › Live TV & guide is open,
 * so you can paste long playlist and guide addresses from your phone instead of
 * typing them with the remote.
 *
 * Only reachable on the stick's own Wi-Fi / Ethernet address. Saving needs the
 * 6-digit code shown on the TV, and the page never sends back saved logins or
 * playlist links (they often contain your password).
 */
class PhoneSetupServer(
    private val prefs: Prefs,
    private val aiOnly: Boolean = false,
    private val onSaved: () -> Unit,
) {

    private val main = Handler(Looper.getMainLooper())
    private val random = SecureRandom()
    private val lock = Any()
    private var server: ServerSocket? = null
    private var stopped = true
    private var wrongTries = 0

    /** The code to type on the phone. Changes after 5 wrong tries. */
    val pin = mutableStateOf(newPin())

    /** Why the page can't be opened, if it can't. */
    val problem = mutableStateOf<String?>(null)

    private val boundIp = mutableStateOf<String?>(null)

    val address: String?
        get() = boundIp.value?.let { "http://$it:$PORT" }

    private fun newPin() = (0 until 6).map { random.nextInt(10) }.joinToString("")

    fun start() {
        synchronized(lock) {
            if (!stopped) return
            stopped = false
        }
        val ip = localIp()
        if (ip == null) {
            problem.value = null
            boundIp.value = null
            return
        }
        Thread {
            val s = try {
                ServerSocket(PORT, 8, InetAddress.getByName(ip))
            } catch (e: Exception) {
                main.post { problem.value = "The phone page couldn't start (port $PORT is busy). Leave this screen and come back to try again." }
                return@Thread
            }
            // stop() may have been called while we were binding.
            synchronized(lock) {
                if (stopped) { try { s.close() } catch (_: Exception) {}; return@Thread }
                server = s
            }
            main.post { boundIp.value = ip; problem.value = null }
            while (!s.isClosed) {
                val client = try { s.accept() } catch (_: Exception) { break }
                try { handle(client) } catch (_: Exception) {} finally {
                    try { client.close() } catch (_: Exception) {}
                }
            }
        }.apply { isDaemon = true; name = "phone-setup"; start() }
    }

    fun stop() {
        synchronized(lock) {
            stopped = true
            try { server?.close() } catch (_: Exception) {}
            server = null
        }
    }

    // ---------- HTTP ----------

    /** Reads one header line (ASCII), or null at the end of the stream. */
    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length > 8192) throw IllegalStateException("header too long")
            sb.append(b.toChar())
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 10_000
        val input = socket.getInputStream()
        val requestLine = readLine(input) ?: return
        val headers = HashMap<String, String>()
        for (i in 0 until 64) {
            val h = readLine(input) ?: break
            if (h.isEmpty()) break
            headers[h.substringBefore(':').trim().lowercase()] = h.substringAfter(':', "").trim()
        }
        val method = requestLine.substringBefore(' ')
        val path = requestLine.substringAfter(' ').substringBefore(' ')
        if (path != "/" && !path.startsWith("/?")) return respond(socket, 404, "Not found", page(null, false))
        if (method == "GET" || method == "HEAD") return respond(socket, 200, "OK", page(null, false))
        if (method != "POST") return respond(socket, 405, "Method Not Allowed", page("Only the setup form can be sent here.", false))

        // Refuse forms submitted by other websites (they'd name a different origin).
        val origin = headers["origin"]
        val host = headers["host"]
        if (origin != null && origin != "null" && host != null) {
            val o = try { URI(origin).let { u -> if (u.port > 0) "${u.host}:${u.port}" else u.host } } catch (_: Exception) { "" }
            if (!o.equals(host, ignoreCase = true)) return respond(socket, 403, "Forbidden", page("This form can only be sent from this page.", false))
        }

        val length = headers["content-length"]?.toIntOrNull() ?: -1
        if (length !in 0..SetupForm.MAX_BODY) return respond(socket, 413, "Payload Too Large", page("That was too much to send.", false))
        val buf = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(buf, read, length - read)
            if (n < 0) break
            read += n
        }
        val fields = SetupForm.decode(String(buf, 0, read, Charsets.UTF_8))
            ?: return respond(socket, 400, "Bad Request", page("Something in the form couldn't be read. Please try again.", false))

        val hasXt = prefs.xtServer.isNotBlank() && prefs.xtUser.isNotBlank() && prefs.xtPass.isNotBlank()
        when (val c = SetupForm.check(fields, pin.value, prefs.m3uUrl.isNotBlank(), hasXt)) {
            is SetupForm.Check.Bad -> {
                if (fields["pin"].orEmpty() != pin.value) {
                    synchronized(lock) {
                        if (++wrongTries >= 5) { wrongTries = 0; main.post { pin.value = newPin() } }
                    }
                }
                respond(socket, 400, "Bad Request", page(c.message, false))
            }
            is SetupForm.Check.Ok -> {
                val f = c.form
                main.post {
                    if (!aiOnly) {
                        prefs.sourceType = if (f.xtream) "xtream" else "m3u"
                        if (f.xtream) {
                            f.server?.let { prefs.xtServer = it }
                            f.user?.let { prefs.xtUser = it }
                            f.pass?.let { prefs.xtPass = it }
                        } else {
                            f.m3u?.let { prefs.m3uUrl = it }
                        }
                        if (f.clearEpg) prefs.epgUrl = "" else f.epg?.let { prefs.epgUrl = it }
                    }
                    if (f.clearAi) {
                        prefs.aiServerUrl = ""
                        prefs.aiApiKey = ""
                    } else {
                        f.aiUrl?.let { prefs.aiServerUrl = AiLogic.normalizeServerUrl(it) }
                        f.aiKey?.let { prefs.aiApiKey = it }
                    }
                    onSaved()
                }
                val msg = if (aiOnly) {
                    "Saved. Your TV is ready for Ask AI — tap Test connection on the TV to verify."
                } else {
                    "Saved. Your TV is loading the channels now — check the TV for the result."
                }
                respond(socket, 200, "OK", page(msg, true))
            }
        }
    }

    private fun respond(socket: Socket, code: Int, reason: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val out = socket.getOutputStream()
        out.write(
            ("HTTP/1.1 $code $reason\r\nContent-Type: text/html; charset=utf-8\r\n" +
                "Cache-Control: no-store\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\n" +
                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        out.write(bytes)
        out.flush()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun saved(has: Boolean, otherwise: String) = if (has) "Saved — leave blank to keep it" else otherwise

    private fun page(message: String?, ok: Boolean) = if (aiOnly) aiPage(message, ok) else """
<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="no-referrer">
<title>Cinema Wall setup</title>
<style>
body{margin:0;font-family:system-ui,sans-serif;background:#140d1c;color:#fff}
main{max-width:560px;margin:0 auto;padding:28px 20px}
h1{font-size:26px;margin:0 0 6px}p{color:#d8cfe0;line-height:1.5}
label{display:block;font-weight:600;margin:22px 0 8px}
input{width:100%;box-sizing:border-box;padding:14px;border-radius:12px;border:1px solid #4a3b5a;background:#1d1427;color:#fff;font-size:16px}
button{margin-top:26px;width:100%;padding:16px;border:0;border-radius:999px;background:#ffb37a;color:#140d1c;font-size:17px;font-weight:700}
.ok{background:#1f3b2a;color:#b9f2c9;padding:12px 14px;border-radius:12px}
.bad{background:#3b1f24;color:#ffb3b3;padding:12px 14px;border-radius:12px}
fieldset{border:0;padding:0;margin:22px 0 0}legend{font-weight:600;margin-bottom:8px}
.opt{display:flex;gap:10px;align-items:center;font-weight:400;margin:10px 0}.opt input{width:auto}
</style></head><body><main>
<h1>Cinema Wall setup</h1>
<p>Enter the details from your IPTV provider. They're sent straight to your TV on your home network.</p>
${if (message != null) "<p class='" + (if (ok) "ok" else "bad") + "'>" + esc(message) + "</p>" else ""}
<form method="post" action="/" autocomplete="off">
<label for="pin">Code shown on the TV</label>
<input id="pin" name="pin" inputmode="numeric" pattern="[0-9]*" maxlength="6" required placeholder="6 digits">
<fieldset>
<legend>How did your provider give you access?</legend>
<label class="opt"><input type="radio" name="src" value="xtream" ${if (prefs.isXtream) "checked" else ""}> Xtream Codes login (server, username, password)</label>
<label class="opt"><input type="radio" name="src" value="m3u" ${if (!prefs.isXtream) "checked" else ""}> M3U playlist link</label>
</fieldset>
<div id="xt">
<label for="server">Server address</label>
<input id="server" name="server" type="url" inputmode="url" autocapitalize="off" placeholder="${esc(saved(prefs.xtServer.isNotBlank(), "http://example.com:8080"))}">
<label for="user">Username</label>
<input id="user" name="user" autocapitalize="off" placeholder="${esc(saved(prefs.xtUser.isNotBlank(), ""))}">
<label for="pass">Password</label>
<input id="pass" name="pass" type="password" placeholder="${esc(saved(prefs.xtPass.isNotEmpty(), ""))}">
</div>
<div id="m3">
<label for="m3u">Playlist address (M3U)</label>
<input id="m3u" name="m3u" type="url" inputmode="url" placeholder="${esc(saved(prefs.m3uUrl.isNotBlank(), "http://…/get.php?…&type=m3u_plus"))}">
</div>
<label for="epg">TV guide address (XMLTV) — optional</label>
<input id="epg" name="epg" type="url" inputmode="url" placeholder="${esc(saved(prefs.epgUrl.isNotBlank(), "Leave blank to use your provider's guide"))}">
${if (prefs.epgUrl.isNotBlank()) "<label class=\"opt\"><input type=\"checkbox\" name=\"clear_epg\" value=\"1\"> Forget the saved guide address (use the provider's own)</label>" else ""}
<button type="submit">Send to TV</button>
</form>
<script>
function sync(){var x=document.querySelector('input[name=src]:checked').value==='xtream';
document.getElementById('xt').style.display=x?'':'none';document.getElementById('m3').style.display=x?'none':'';}
document.querySelectorAll('input[name=src]').forEach(function(r){r.addEventListener('change',sync)});sync();
</script>
</main></body></html>
""".trimIndent()

    private fun aiPage(message: String?, ok: Boolean) = """
<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="no-referrer">
<title>Cinema Wall AI setup</title>
<style>
body{margin:0;font-family:system-ui,sans-serif;background:#140d1c;color:#fff}
main{max-width:560px;margin:0 auto;padding:28px 20px}
h1{font-size:26px;margin:0 0 6px}p{color:#d8cfe0;line-height:1.5}
label{display:block;font-weight:600;margin:22px 0 8px}
input{width:100%;box-sizing:border-box;padding:14px;border-radius:12px;border:1px solid #4a3b5a;background:#1d1427;color:#fff;font-size:16px}
button{margin-top:26px;width:100%;padding:16px;border:0;border-radius:999px;background:#ffb37a;color:#140d1c;font-size:17px;font-weight:700}
.ok{background:#1f3b2a;color:#b9f2c9;padding:12px 14px;border-radius:12px}
.bad{background:#3b1f24;color:#ffb3b3;padding:12px 14px;border-radius:12px}
.opt{display:flex;gap:10px;align-items:center;font-weight:400;margin:14px 0}.opt input{width:auto}
</style></head><body><main>
<h1>Cinema Wall AI setup</h1>
<p>Paste your Vercel AI Remote address (recommended) or a direct Google Gemini API key. Saved directly on your TV over home Wi-Fi.</p>
${if (message != null) "<p class='" + (if (ok) "ok" else "bad") + "'>" + esc(message) + "</p>" else ""}
<form method="post" action="/" autocomplete="off">
<input type="hidden" name="ai_only" value="1">
<label for="pin">Code shown on the TV</label>
<input id="pin" name="pin" inputmode="numeric" pattern="[0-9]*" maxlength="6" required placeholder="6 digits">
<label for="ai_url">Vercel AI Remote address (recommended)</label>
<input id="ai_url" name="ai_url" type="url" inputmode="url" autocapitalize="off" placeholder="${esc(saved(prefs.aiServerUrl.isNotBlank(), "https://your-remote.vercel.app"))}">
<label for="ai_key">Or direct Google Gemini API key (optional)</label>
<input id="ai_key" name="ai_key" type="password" placeholder="${esc(saved(prefs.aiApiKey.isNotEmpty(), "AIza…"))}">
${if (prefs.aiServerUrl.isNotBlank() || prefs.aiApiKey.isNotBlank()) "<label class=\"opt\"><input type=\"checkbox\" name=\"clear_ai\" value=\"1\"> Clear saved AI settings</label>" else ""}
<button type="submit">Send to TV</button>
</form>
</main></body></html>
""".trimIndent()

    companion object {
        const val PORT = 8765

        /** The stick's address on the home network (Wi-Fi or Ethernet). */
        fun localIp(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual && !it.name.startsWith("tun") && !it.name.startsWith("ppp") }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }
}
