package com.cinemawall.launcher.data

import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * A tiny web page served by the stick while Settings is open, so you can
 * paste long playlist and guide addresses from your phone instead of typing
 * them with the remote. Only reachable on your home network.
 */
class PhoneSetupServer(private val prefs: Prefs, private val onSaved: () -> Unit) {

    private var server: ServerSocket? = null
    private var thread: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    val address: String?
        get() = localIp()?.let { "http://$it:$PORT" }

    fun start() {
        if (server != null) return
        thread = Thread {
            try {
                val s = ServerSocket(PORT)
                server = s
                while (!s.isClosed) {
                    val client = try { s.accept() } catch (_: Exception) { break }
                    try { handle(client) } catch (_: Exception) {} finally {
                        try { client.close() } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true; start() }
    }

    fun stop() {
        try { server?.close() } catch (_: Exception) {}
        server = null
        thread = null
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 10_000
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
        val requestLine = reader.readLine() ?: return
        var contentLength = 0
        while (true) {
            val h = reader.readLine() ?: break
            if (h.isEmpty()) break
            if (h.lowercase().startsWith("content-length:")) {
                contentLength = h.substringAfter(':').trim().toIntOrNull() ?: 0
            }
        }
        val method = requestLine.substringBefore(' ')
        var message = ""
        if (method == "POST" && contentLength in 1..200_000) {
            val buf = CharArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val n = reader.read(buf, read, contentLength - read)
                if (n < 0) break
                read += n
            }
            val form = String(buf, 0, read).split('&').associate {
                val k = URLDecoder.decode(it.substringBefore('='), "UTF-8")
                val v = URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
                k to v
            }
            val src = if (form["src"] == "xtream") "xtream" else "m3u"
            main.post {
                prefs.sourceType = src
                if (src == "xtream") {
                    prefs.xtServer = form["server"]?.trim().orEmpty()
                    prefs.xtUser = form["user"]?.trim().orEmpty()
                    // A blank password box keeps the saved one.
                    form["pass"]?.takeIf { it.isNotEmpty() }?.let { prefs.xtPass = it }
                } else {
                    prefs.m3uUrl = form["m3u"]?.trim().orEmpty()
                }
                prefs.epgUrl = form["epg"]?.trim().orEmpty()
                onSaved()
            }
            message = "Saved. Your TV is loading the channels now."
        }
        val body = page(message)
        val bytes = body.toByteArray(Charsets.UTF_8)
        val out = socket.getOutputStream()
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        out.write(bytes)
        out.flush()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun page(message: String) = """
<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Cinema Wall setup</title>
<style>
body{margin:0;font-family:system-ui,sans-serif;background:#140d1c;color:#fff}
main{max-width:560px;margin:0 auto;padding:28px 20px}
h1{font-size:26px;margin:0 0 6px}p{color:#d8cfe0;line-height:1.5}
label{display:block;font-weight:600;margin:22px 0 8px}
input{width:100%;box-sizing:border-box;padding:14px;border-radius:12px;border:1px solid #4a3b5a;background:#1d1427;color:#fff;font-size:16px}
button{margin-top:26px;width:100%;padding:16px;border:0;border-radius:999px;background:#ffb37a;color:#140d1c;font-size:17px;font-weight:700}
.ok{background:#1f3b2a;color:#b9f2c9;padding:12px 14px;border-radius:12px}
fieldset{border:0;padding:0;margin:22px 0 0}legend{font-weight:600;margin-bottom:8px}
.opt{display:flex;gap:10px;align-items:center;font-weight:400;margin:10px 0}.opt input{width:auto}
</style></head><body><main>
<h1>Cinema Wall setup</h1>
<p>Enter the details from your IPTV provider. They're sent straight to your TV on your home network.</p>
${if (message.isNotEmpty()) "<p class='ok'>" + esc(message) + "</p>" else ""}
<form method="post" action="/">
<fieldset>
<legend>How did your provider give you access?</legend>
<label class="opt"><input type="radio" name="src" value="xtream" ${if (prefs.isXtream) "checked" else ""}> Xtream Codes login (server, username, password)</label>
<label class="opt"><input type="radio" name="src" value="m3u" ${if (!prefs.isXtream) "checked" else ""}> M3U playlist link</label>
</fieldset>
<div id="xt">
<label for="server">Server address</label>
<input id="server" name="server" type="url" inputmode="url" autocomplete="off" autocapitalize="off" value="${esc(prefs.xtServer)}" placeholder="http://example.com:8080">
<label for="user">Username</label>
<input id="user" name="user" autocomplete="off" autocapitalize="off" value="${esc(prefs.xtUser)}">
<label for="pass">Password</label>
<input id="pass" name="pass" type="password" autocomplete="off" placeholder="${if (prefs.xtPass.isNotEmpty()) "Saved — leave blank to keep it" else ""}">
</div>
<div id="m3">
<label for="m3u">Playlist address (M3U)</label>
<input id="m3u" name="m3u" type="url" inputmode="url" autocomplete="off" value="${esc(prefs.m3uUrl)}" placeholder="http://…/get.php?…&amp;type=m3u_plus">
</div>
<label for="epg">TV guide address (XMLTV) — optional</label>
<input id="epg" name="epg" type="url" inputmode="url" autocomplete="off" value="${esc(prefs.epgUrl)}" placeholder="Leave blank to use your provider's guide">
<button type="submit">Send to TV</button>
</form>
<script>
function sync(){var x=document.querySelector('input[name=src]:checked').value==='xtream';
document.getElementById('xt').style.display=x?'':'none';document.getElementById('m3').style.display=x?'none':'';}
document.querySelectorAll('input[name=src]').forEach(function(r){r.addEventListener('change',sync)});sync();
</script>
</main></body></html>
""".trimIndent()

    companion object {
        const val PORT = 8765

        fun localIp(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }
}
