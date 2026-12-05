package com.joao.echolauncher

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Um bloco do Deck (vem da lista de ações cadastradas no PC). */
data class PcAcao(
    val id: String,
    val aba: String,
    val titulo: String,
    val sub: String,
    val icone: String,
    val tipo: String,
    /** Só para os blocos de ligar/desligar (Não perturbe, microfone). */
    val ligado: Boolean?,
    /** Cenas: o que ela faz (os chips do bloco). */
    val passos: List<String> = emptyList(),
    /** Cenas: "pausar" quando a cena pede para pausar a música (a do Echo, o próprio Echo pausa). */
    val musica: String = "",
    /** 4.2 · cenas: abrir a tela do foco quando a cena termina (escolhido no editor do PC). */
    val abrirFoco: Boolean = false,
    /** 4.8 · Apps do PC: em qual monitor o app abre ("principal", "arzopa"…). Vazio = onde o PC decidir. */
    val monitor: String = "",
)

/** 4.1 · cena rodando no PC (passo a passo). */
data class PcCena(
    val id: String,
    /** Muda a cada vez que a cena roda (para o Echo saber que é outra vez). */
    val run: String,
    val titulo: String,
    val icone: String,
    /** (título, estado: espera | agora | ok | erro, observação) */
    val passos: List<Triple<String, String, String>>,
    val terminou: Boolean,
    val desfeita: Boolean,
)

/** 4.1 · aviso do GitHub: APK compilado (ou erro na compilação). */
data class PcAviso(
    val id: String,
    val nome: String,
    val ok: Boolean,
    val quando: Long,
    val passo: String,
    val tamanho: String,
    /** novo | baixando | baixado | erro */
    val estado: String,
    val caminho: String,
)

/** 4.1 · monitores e janelas da frente (para o desenho da aba Janelas). */
data class PcJanelas(
    /** (x, y, largura, altura, principal) */
    val monitores: List<PcRet>,
    val janelas: List<PcJanela>,
)

data class PcRet(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val principal: Boolean,
    val arzopa: Boolean,
)

data class PcJanela(
    val nome: String,
    val monitor: Int,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val frente: Boolean,
)

/** O foco do planner, como o PC informa (foco.json). */
data class PcFoco(
    /** foco | pausa | pausado | parado */
    val estado: String,
    val modo: String,
    val inicio: Long,
    val fim: Long,
    val restante: Long,
    val acumulado: Long,
    val titulo: String,
    val trilha: String,
    /** Diferença entre o relógio do Echo e o do PC (ms). */
    val desvio: Long,
) {
    val ativo get() = estado == "foco" || estado == "pausa" || estado == "pausado"

    /** Minutos do bloco no modo (0 = livre, cronômetro subindo). */
    val minutosModo: Int
        get() =
            when {
                estado == "pausa" -> modo.substringAfter('/', "0").toIntOrNull() ?: 0
                else -> modo.substringBefore('/').toIntOrNull() ?: 0
            }

    /** Milissegundos que faltam (com fim) ou que já passaram (modo livre). */
    fun mostrador(agora: Long = System.currentTimeMillis()): Long {
        val pcAgora = agora - desvio
        return when {
            estado == "pausado" && restante > 0 -> restante
            estado == "pausado" -> acumulado
            fim > 0 -> (fim - pcAgora).coerceAtLeast(0)
            else -> acumulado + (pcAgora - inicio).coerceAtLeast(0)
        }
    }
}

data class PcEstado(
    val nome: String,
    val cpu: Int?,
    val ram: Int?,
    val temp: Int?,
    val foco: PcFoco?,
    val acoes: List<PcAcao>,
    val cena: PcCena? = null,
    val aviso: PcAviso? = null,
    val janelas: PcJanelas? = null,
)

/**
 * Conversa com o PC Deck (servidor no PC, porta 8771) pela rede de casa.
 * - acha o PC sozinho (procura na rede o /api/ping) e guarda o endereço;
 * - pareia com o código de 6 dígitos que o PC mostra e guarda o token;
 * - busca o estado (foco, blocos, CPU/RAM) e manda as ações.
 * Tudo em segundo plano; [onChange] é chamado na thread principal.
 */
class PcDeck(
    context: Context,
) {
    enum class Status { BUSCANDO, NAO_ACHOU, PAREAR, OK, DESLIGADO }

    private val prefs = context.getSharedPreferences("pcdeck", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    var onChange: () -> Unit = {}

    @Volatile var status: Status = if (prefs.getString("host", null) == null) Status.BUSCANDO else Status.OK
        private set

    @Volatile var estado: PcEstado? = null
        private set

    @Volatile private var ocupado = false
    private var falhas = 0

    private val host get() = prefs.getString("host", null)
    private val token get() = prefs.getString("token", null)

    /** Atualiza o estado (chamar de tempos em tempos; ignora se ainda estiver no meio de outra). */
    fun atualizar() {
        if (ocupado) return
        ocupado = true
        io.execute {
            try {
                if (host == null) descobrir()
                val h = host
                if (h == null) {
                    status = Status.NAO_ACHOU
                } else if (token == null) {
                    // achou o PC, mas ainda não pareou: confere se ele está ligado
                    status = if (ping(h)) Status.PAREAR else Status.DESLIGADO
                } else {
                    val (code, body) = http(h, "GET", "/api/estado", null, 2500)
                    when (code) {
                        200 -> {
                            estado = parseEstado(JSONObject(body))
                            status = Status.OK
                            falhas = 0
                        }
                        401 -> {
                            prefs.edit().remove("token").apply()
                            status = Status.PAREAR
                        }
                        else -> status = Status.DESLIGADO
                    }
                }
            } catch (e: Exception) {
                status = Status.DESLIGADO
                // o PC pode ter mudado de endereço (roteador): depois de algumas falhas procura de novo
                falhas++
                if (falhas >= 6) {
                    falhas = 0
                    val achou = descobrir(manterSeNaoAchar = true)
                    if (achou) status = Status.OK
                }
            } finally {
                ocupado = false
                main.post { onChange() }
            }
        }
    }

    /** Procura o PC de novo (botão "Procurar de novo"). */
    fun procurarDeNovo() {
        prefs.edit().remove("host").apply()
        status = Status.BUSCANDO
        main.post { onChange() }
        atualizar()
    }

    fun parear(
        codigo: String,
        pronto: (Boolean, String) -> Unit,
    ) {
        val h = host ?: return pronto(false, "PC não encontrado na rede")
        io.execute {
            val r =
                try {
                    val corpo = JSONObject().put("codigo", codigo).put("nome", "Echo do quarto").toString()
                    val (code, body) = http(h, "POST", "/api/parear", corpo, 4000)
                    val j = JSONObject(body)
                    if (code == 200 && j.optString("token").isNotEmpty()) {
                        prefs.edit().putString("token", j.getString("token")).apply()
                        status = Status.OK
                        true to "Pareado com ${j.optString("pc", "o PC")}"
                    } else {
                        false to j.optString("erro", "Não deu certo")
                    }
                } catch (e: Exception) {
                    false to "Sem resposta do PC"
                }
            main.post {
                pronto(r.first, r.second)
                if (r.first) atualizar()
            }
        }
    }

    fun acao(
        id: String,
        pronto: (Boolean, String?) -> Unit = { _, _ -> },
    ) = enviar("/api/acao", JSONObject().put("id", id).toString(), pronto)

    fun foco(
        cmd: String,
        pronto: (Boolean, String?) -> Unit = { _, _ -> },
    ) = enviar("/api/foco", JSONObject().put("cmd", cmd).toString(), pronto)

    /** Desfaz a última cena (volta o Não perturbe e as janelas). */
    fun desfazerCena(pronto: (Boolean, String?) -> Unit = { _, _ -> }) =
        enviar("/api/cena", JSONObject().put("cmd", "desfazer").toString(), pronto)

    /** Aviso do GitHub: baixar | abrir | depois. */
    fun aviso(
        id: String,
        acao: String,
        pronto: (Boolean, String?) -> Unit = { _, _ -> },
    ) = enviar("/api/aviso", JSONObject().put("id", id).put("acao", acao).toString(), pronto)

    private fun enviar(
        caminho: String,
        corpo: String,
        pronto: (Boolean, String?) -> Unit,
    ) {
        val h = host ?: return pronto(false, "PC não encontrado")
        io.execute {
            val r: Pair<Boolean, String?> =
                try {
                    val (code, body) = http(h, "POST", caminho, corpo, 4000)
                    if (code == 200) true to null else false to JSONObject(body).optString("erro", "Erro $code")
                } catch (e: Exception) {
                    false to "Sem resposta do PC"
                }
            main.post {
                pronto(r.first, r.second)
                // depois de uma ação, busca o estado de novo para os blocos mostrarem o resultado
                main.postDelayed({ atualizar() }, 600)
            }
        }
    }

    // ------------------------------------------------------------------ rede

    private fun http(
        h: String,
        metodo: String,
        caminho: String,
        corpo: String?,
        timeout: Int,
    ): Pair<Int, String> {
        val conn = URL("http://$h:$PORTA$caminho").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = metodo
            conn.connectTimeout = timeout
            conn.readTimeout = timeout
            conn.useCaches = false
            token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            if (corpo != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(corpo.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val texto = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "{}"
            return code to texto
        } finally {
            conn.disconnect()
        }
    }

    private fun ping(
        h: String,
        timeout: Int = 1500,
    ): Boolean =
        try {
            val (code, body) = http(h, "GET", "/api/ping", null, timeout)
            code == 200 && JSONObject(body).optBoolean("ok")
        } catch (e: Exception) {
            false
        }

    /** Procura na rede de casa (mesma faixa do Echo) quem responde o /api/ping do PC Deck. */
    private fun descobrir(manterSeNaoAchar: Boolean = false): Boolean {
        val meu = ipLocal() ?: return false
        val base = meu.substringBeforeLast('.')
        val achado = AtomicReference<String?>(null)
        val pool = Executors.newFixedThreadPool(32)
        for (i in 1..254) {
            val ip = "$base.$i"
            if (ip == meu) continue
            pool.execute {
                if (achado.get() == null && ping(ip, 500)) achado.compareAndSet(null, ip)
            }
        }
        pool.shutdown()
        pool.awaitTermination(12, TimeUnit.SECONDS)
        pool.shutdownNow()
        val ip = achado.get()
        if (ip != null) {
            prefs.edit().putString("host", ip).apply()
            return true
        }
        if (!manterSeNaoAchar) prefs.edit().remove("host").apply()
        return false
    }

    private fun ipLocal(): String? =
        try {
            NetworkInterface
                .getNetworkInterfaces()
                .toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
                ?.hostAddress
        } catch (e: Exception) {
            null
        }

    // ------------------------------------------------------------------ JSON

    private fun parseEstado(j: JSONObject): PcEstado {
        val pc = j.optJSONObject("pc") ?: JSONObject()
        val f = j.optJSONObject("foco")
        val foco =
            f?.let {
                val agoraPc = it.optLong("agora", 0)
                PcFoco(
                    estado = it.optString("estado", "parado"),
                    modo = it.optString("modo", "livre"),
                    inicio = it.optLong("inicio", 0),
                    fim = if (it.isNull("fim")) 0 else it.optLong("fim", 0),
                    restante = if (it.isNull("restante")) 0 else it.optLong("restante", 0),
                    acumulado = it.optLong("acumulado", 0),
                    titulo = it.optString("titulo", ""),
                    trilha = it.optString("trilha", ""),
                    desvio = if (agoraPc > 0) System.currentTimeMillis() - agoraPc else 0,
                )
            }
        val lista = mutableListOf<PcAcao>()
        val arr = j.optJSONArray("acoes")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                lista +=
                    PcAcao(
                        id = a.optString("id"),
                        aba = a.optString("aba", "estudo"),
                        titulo = a.optString("titulo"),
                        sub = a.optString("sub"),
                        icone = a.optString("icone"),
                        tipo = a.optString("tipo"),
                        ligado = if (a.has("ligado") && !a.isNull("ligado")) a.optBoolean("ligado") else null,
                        passos = a.optJSONArray("passos")?.let { ps -> (0 until ps.length()).map { ps.optString(it) } } ?: emptyList(),
                        musica = a.optString("musica", ""),
                        abrirFoco = a.optBoolean("abrir_foco", false),
                        monitor = a.optString("monitor", ""),
                    )
            }
        }

        fun int(k: String) = if (pc.has(k) && !pc.isNull(k)) pc.optInt(k) else null
        val cena =
            j.optJSONObject("cena")?.let { c ->
                val ps = c.optJSONArray("passos")
                PcCena(
                    id = c.optString("id"),
                    run = c.optString("run"),
                    titulo = c.optString("titulo"),
                    icone = c.optString("icone", "cena"),
                    passos =
                        if (ps == null) {
                            emptyList()
                        } else {
                            (0 until ps.length()).mapNotNull { i ->
                                ps
                                    .optJSONObject(
                                        i,
                                    )?.let { Triple(it.optString("titulo"), it.optString("estado", "espera"), it.optString("obs")) }
                            }
                        },
                    terminou = !c.isNull("fim") && c.optLong("fim", 0) > 0,
                    desfeita = c.optBoolean("desfeita"),
                )
            }
        val aviso =
            j.optJSONObject("aviso")?.let { a ->
                PcAviso(
                    id = a.optString("id"),
                    nome = a.optString("nome"),
                    ok = a.optBoolean("ok"),
                    quando = a.optLong("quando"),
                    passo = a.optString("passo"),
                    tamanho = a.optString("tamanho"),
                    estado = a.optString("estado", "novo"),
                    caminho = a.optString("caminho"),
                )
            }
        val janelas =
            j.optJSONObject("janelas")?.let { jj ->
                val ms = jj.optJSONArray("monitores")
                val js = jj.optJSONArray("janelas")
                PcJanelas(
                    monitores =
                        if (ms == null) {
                            emptyList()
                        } else {
                            (0 until ms.length()).mapNotNull { i ->
                                ms.optJSONObject(i)?.let {
                                    PcRet(
                                        it.optInt("x"),
                                        it.optInt("y"),
                                        it.optInt("w"),
                                        it.optInt("h"),
                                        it.optBoolean("principal"),
                                        it.optBoolean("arzopa"),
                                    )
                                }
                            }
                        },
                    janelas =
                        if (js == null) {
                            emptyList()
                        } else {
                            (0 until js.length()).mapNotNull { i ->
                                js.optJSONObject(i)?.let {
                                    PcJanela(
                                        it.optString("nome"),
                                        it.optInt("m"),
                                        it.optInt("x"),
                                        it.optInt("y"),
                                        it.optInt("w"),
                                        it.optInt("h"),
                                        it.optBoolean("frente"),
                                    )
                                }
                            }
                        },
                )
            }
        return PcEstado(pc.optString("nome", "PC"), int("cpu"), int("ram"), int("temp"), foco, lista, cena, aviso, janelas)
    }

    companion object {
        const val PORTA = 8771
    }
}
