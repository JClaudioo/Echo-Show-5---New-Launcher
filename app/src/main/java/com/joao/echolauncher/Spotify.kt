package com.joao.echolauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * O Spotify rodando no próprio Echo (4.3).
 *
 * O Echo Show 5 tem 1 GB de memória e o Spotify sozinho come uns 300 MB, então o Android
 * fecha o app depois de uns 15 minutos parado — e aí ele some da lista de caixas de som do
 * celular. Como nenhum app consegue impedir isso de fora, o launcher faz três coisas:
 *
 *  1. [alive] — sabe se ele está de pé. Enquanto o processo vive, o Spotify mantém uma sessão
 *     de mídia registrada no sistema; quando é morto, a sessão some. É esse o sinal usado aqui.
 *  2. [wake] — abre o Spotify e volta sozinho para a tela inicial assim que ele sobe, sem o
 *     usuário ter que apertar o botão de início. É o que o cartão de música e o celular chamam
 *     de "acordar".
 *  3. [keepAlive] — segura uma conexão com o serviço de mídia do Spotify. Um app com alguém
 *     conectado nele deixa de ser descartável para o Android e demora bem mais a morrer.
 *     Se o Spotify recusar a conexão, nada acontece: é só uma tentativa barata.
 */
class Spotify(private val ctx: Context, private val music: MusicWatcher) {

    private val main = Handler(Looper.getMainLooper())
    private var conn: ServiceConnection? = null
    private var waking = false

    /** O Spotify está instalado neste Echo? */
    val installed: Boolean
        get() = ctx.packageManager.getLaunchIntentForPackage(PKG) != null

    /** O Spotify está de pé (processo vivo), tocando ou não? */
    val alive: Boolean
        get() = music.activePackages().contains(PKG)

    /**
     * Abre o Spotify e espera ele registrar a sessão de mídia. Quando sobe (ou quando desiste,
     * depois de [TIMEOUT_MS]), volta para a tela inicial e chama [done].
     *
     * Chamadas repetidas enquanto já está abrindo são ignoradas, para não empilhar.
     */
    fun wake(done: (Boolean) -> Unit = {}) {
        if (alive) {
            done(true)
            return
        }
        val intent = ctx.packageManager.getLaunchIntentForPackage(PKG)
        if (intent == null) {
            done(false)
            return
        }
        if (waking) return
        waking = true
        val ok = runCatching {
            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!ok) {
            waking = false
            done(false)
            return
        }
        val inicio = android.os.SystemClock.elapsedRealtime()
        var segurado = false
        val espera = object : Runnable {
            override fun run() {
                val passou = android.os.SystemClock.elapsedRealtime() - inicio
                val subiu = alive
                // Assim que a sessão aparece já vale segurar o app de pé
                if (subiu && !segurado) {
                    keepAlive(true)
                    segurado = true
                }
                // 4.4: volta quando o Spotify subiu, mas nunca antes de ESPERA_MINIMA_MS.
                // É o tempo de ele carregar e se anunciar na rede; sair antes disso às vezes
                // deixava o Echo fora da lista de caixas de som do celular.
                if ((subiu && passou >= ESPERA_MINIMA_MS) || passou >= TIMEOUT_MS) {
                    waking = false
                    voltarParaOLauncher()
                    done(subiu)
                } else {
                    main.postDelayed(this, 500)
                }
            }
        }
        // Dá um tempo para a tela do Spotify aparecer antes da primeira conferida
        main.postDelayed(espera, 1500)
    }

    /** Está abrindo o Spotify agora (o cartão mostra "abrindo…"). */
    val opening: Boolean get() = waking

    /**
     * Liga ou desliga a conexão que segura o Spotify vivo. Fica ligada de dia e desligada à noite:
     * de madrugada ninguém vai pedir música, e os 300 MB fazem falta para o resto.
     */
    fun keepAlive(on: Boolean) {
        if (!on) {
            conn?.let { c -> runCatching { ctx.unbindService(c) } }
            conn = null
            return
        }
        if (conn != null || !installed) return
        val comp = servicoDeMidia() ?: return
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {}
            override fun onServiceDisconnected(name: ComponentName?) {}
            override fun onNullBinding(name: ComponentName?) {
                // O Spotify recusou: desiste sem insistir
                keepAlive(false)
            }
        }
        val intent = Intent(MEDIA_BROWSER).setComponent(comp)
        val ligou = runCatching {
            ctx.bindService(intent, c, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        conn = if (ligou) c else null
    }

    /** O serviço de mídia do Spotify (o mesmo que o Android Auto usa), se existir nesta versão. */
    private fun servicoDeMidia(): ComponentName? = runCatching {
        ctx.packageManager
            .queryIntentServices(Intent(MEDIA_BROWSER).setPackage(PKG), 0)
            .firstOrNull()
            ?.serviceInfo
            ?.let { ComponentName(it.packageName, it.name) }
    }.getOrNull()

    private fun voltarParaOLauncher() {
        runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    companion object {
        const val PKG = "com.spotify.music"
        private const val MEDIA_BROWSER = "android.media.browse.MediaBrowserService"
        private const val ESPERA_MINIMA_MS = 10_000L
        private const val TIMEOUT_MS = 15_000L
    }
}
