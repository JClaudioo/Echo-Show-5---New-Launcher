package com.joao.echolauncher

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Receptor do Modo Casa (3.1.1): um servidorzinho HTTP na rede de casa (porta 8765),
 * para o launcher do S24 ler o estado e mandar comandos. Também se anuncia na rede
 * (NSD / mDNS, serviço "_echocasa._tcp") para o celular achar o Echo sem precisar do IP.
 *
 * Os pedidos chegam em threads próprias; o trabalho de verdade roda na thread principal
 * pela função [handle], que devolve a resposta em JSON.
 */
class CasaServer(
    private val context: Context,
    private val handle: (path: String, params: Map<String, String>) -> JSONObject,
) {
    private val main = Handler(Looper.getMainLooper())
    private var server: ServerSocket? = null
    private var nsd: NsdManager? = null
    private var nsdListener: NsdManager.RegistrationListener? = null

    fun start() {
        if (server != null) return
        thread(name = "casa-server", isDaemon = true) {
            try {
                val s = ServerSocket(PORT)
                server = s
                while (!s.isClosed) {
                    val client = try { s.accept() } catch (_: Exception) { break }
                    thread(name = "casa-client", isDaemon = true) { serve(client) }
                }
            } catch (_: Exception) {
                server = null
            }
        }
        advertise()
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        nsdListener?.let { l -> runCatching { nsd?.unregisterService(l) } }
        nsdListener = null
    }

    private fun advertise() {
        val manager = context.getSystemService(NsdManager::class.java) ?: return
        nsd = manager
        val info = NsdServiceInfo().apply {
            serviceName = SERVICE_NAME
            serviceType = SERVICE_TYPE
            port = PORT
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }
        nsdListener = listener
        runCatching { manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    private fun serve(socket: Socket) {
        socket.use { s ->
            try {
                s.soTimeout = 4000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                // Ignora os cabeçalhos
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val target = requestLine.split(" ").getOrNull(1) ?: "/"
                val path = target.substringBefore("?")
                val params = parseQuery(target.substringAfter("?", "")) +
                    ("_ip" to (s.inetAddress?.hostAddress ?: ""))

                // Executa na thread principal e espera até 3 s
                var result: JSONObject? = null
                val latch = CountDownLatch(1)
                main.post {
                    result = runCatching { handle(path, params) }
                        .getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "erro") }
                    latch.countDown()
                }
                latch.await(3, TimeUnit.SECONDS)
                val body = (result ?: JSONObject().put("ok", false).put("error", "ocupado")).toString()
                val bytes = body.toByteArray(Charsets.UTF_8)
                val out = s.getOutputStream()
                out.write(
                    ("HTTP/1.1 200 OK\r\n" +
                        "Content-Type: application/json; charset=utf-8\r\n" +
                        "Content-Length: ${bytes.size}\r\n" +
                        "Connection: close\r\n\r\n").toByteArray(Charsets.UTF_8),
                )
                out.write(bytes)
                out.flush()
            } catch (_: Exception) {
            }
        }
    }

    private fun parseQuery(q: String): Map<String, String> =
        q.split("&").filter { it.isNotEmpty() }.associate { pair ->
            val k = pair.substringBefore("=")
            val v = pair.substringAfter("=", "")
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }

    companion object {
        const val PORT = 8765
        const val SERVICE_TYPE = "_echocasa._tcp"
        const val SERVICE_NAME = "EchoCasa"
    }
}
