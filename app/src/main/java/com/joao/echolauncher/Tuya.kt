package com.joao.echolauncher

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Conversa com um aparelho Tuya (Smart Life) direto pela rede de casa, protocolo 3.3.
 * Sem nuvem: TCP na porta 6668, mensagens cifradas com AES-128 (ECB) usando a chave local.
 *
 * Cada chamada abre a conexão, manda um comando, lê as respostas e fecha.
 * Deve ser usado fora da thread principal.
 */
class TuyaDevice(
    private val id: String,
    private val ip: String,
    localKey: String,
) {
    private val key = SecretKeySpec(localKey.toByteArray(Charsets.UTF_8), "AES")
    private var seq = 1

    /** Lê o estado atual: mapa "número da função" → valor. Null se o aparelho não respondeu. */
    fun status(): JSONObject? {
        val json = JSONObject()
            .put("gwId", id).put("devId", id).put("uid", id)
            .put("t", (System.currentTimeMillis() / 1000).toString())
        return exchange(CMD_DP_QUERY, encrypt(json.toString()))
    }

    /** Envia novos valores (ex.: {"1": true, "2": 230}). Devolve o que o aparelho confirmou. */
    fun set(dps: JSONObject): JSONObject? {
        val json = JSONObject()
            .put("devId", id).put("uid", id)
            .put("t", (System.currentTimeMillis() / 1000).toString())
            .put("dps", dps)
        // Na versão 3.3, o comando de controle leva "3.3" + 12 bytes zerados antes do texto cifrado
        val body = ByteArrayOutputStream().apply {
            write("3.3".toByteArray())
            write(ByteArray(12))
            write(encrypt(json.toString()))
        }.toByteArray()
        return exchange(CMD_CONTROL, body)
    }

    // ------------------------------------------------------------------ transporte

    private fun exchange(cmd: Int, payload: ByteArray): JSONObject? {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, PORT), CONNECT_TIMEOUT_MS)
            socket.soTimeout = READ_TIMEOUT_MS
            socket.getOutputStream().apply {
                write(pack(cmd, payload))
                flush()
            }
            val input = DataInputStream(socket.getInputStream())
            val merged = JSONObject()
            var gotAny = false
            // O controle costuma voltar em duas mensagens: um "ok" vazio e depois o novo estado
            for (i in 0 until 3) {
                var data: ByteArray? = null
                try {
                    data = readPacket(input)
                } catch (_: SocketTimeoutException) {
                } catch (_: java.io.EOFException) {
                }
                if (data == null) break
                gotAny = true
                parseDps(data)?.let { dps -> dps.keys().forEach { k -> merged.put(k, dps.get(k)) } }
                // Consulta: basta a primeira resposta com dados
                if (cmd == CMD_DP_QUERY && merged.length() > 0) break
                socket.soTimeout = FOLLOW_UP_TIMEOUT_MS
            }
            return if (gotAny) merged else null
        }
    }

    private fun pack(cmd: Int, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(16 + payload.size + 8)
        buf.putInt(PREFIX)
        buf.putInt(seq++)
        buf.putInt(cmd)
        buf.putInt(payload.size + 8)
        buf.put(payload)
        val crc = CRC32().apply { update(buf.array(), 0, 16 + payload.size) }.value
        buf.putInt(crc.toInt())
        buf.putInt(SUFFIX)
        return buf.array()
    }

    /** Lê uma mensagem e devolve só o conteúdo (sem cabeçalho, código de retorno e CRC). */
    private fun readPacket(input: DataInputStream): ByteArray? {
        // Procura o início da mensagem
        var word = input.readInt()
        var guard = 0
        while (word != PREFIX) {
            word = (word shl 8) or input.readUnsignedByte()
            if (++guard > 4096) return null
        }
        input.readInt() // seq
        input.readInt() // cmd
        val length = input.readInt()
        if (length < 8 || length > 65536) return null
        val rest = ByteArray(length)
        input.readFully(rest)
        var data = rest.copyOfRange(0, length - 8) // tira CRC e sufixo
        // Respostas trazem um código de retorno de 4 bytes antes dos dados
        if (data.size >= 4 && data[0].toInt() == 0 && data[1].toInt() == 0 && data[2].toInt() == 0) {
            data = data.copyOfRange(4, data.size)
        }
        return data
    }

    private fun parseDps(data: ByteArray): JSONObject? {
        if (data.isEmpty()) return null
        var bytes = data
        if (bytes.size > 15 && String(bytes, 0, 3) == "3.3") bytes = bytes.copyOfRange(15, bytes.size)
        val text = try {
            decrypt(bytes)
        } catch (_: Exception) {
            String(bytes, Charsets.UTF_8) // algumas respostas vêm sem cifra
        }
        return try {
            JSONObject(text).optJSONObject("dps")
        } catch (_: Exception) {
            null
        }
    }

    private fun encrypt(text: String): ByteArray =
        Cipher.getInstance("AES/ECB/PKCS5Padding").run {
            init(Cipher.ENCRYPT_MODE, key)
            doFinal(text.toByteArray(Charsets.UTF_8))
        }

    private fun decrypt(bytes: ByteArray): String =
        Cipher.getInstance("AES/ECB/PKCS5Padding").run {
            init(Cipher.DECRYPT_MODE, key)
            String(doFinal(bytes), Charsets.UTF_8)
        }

    companion object {
        private const val PORT = 6668
        private const val PREFIX = 0x000055AA
        private const val SUFFIX = 0x0000AA55
        private const val CMD_CONTROL = 7
        private const val CMD_DP_QUERY = 10
        private const val CONNECT_TIMEOUT_MS = 3000
        private const val READ_TIMEOUT_MS = 3000
        private const val FOLLOW_UP_TIMEOUT_MS = 1200
    }
}
