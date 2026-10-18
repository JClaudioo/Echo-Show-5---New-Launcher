package com.joao.echolauncher

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Senha do receptor (3.2): só celulares permitidos comandam o Echo pela rede.
 * Cada celular manda um código próprio (`dev`) e o nome (`name`) em todo pedido.
 * O primeiro pedido de um celular novo abre um aviso no Echo: Permitir guarda o código;
 * Recusar (ou 30 s sem resposta) não guarda nada.
 */
class CasaPairing(private val activity: Activity) {
    private val prefs = activity.getSharedPreferences("casa_devices", android.content.Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var prompt: View? = null
    private var promptDev: String? = null
    private val deniedUntil = HashMap<String, Long>()

    fun isAllowed(dev: String?): Boolean =
        !dev.isNullOrBlank() && prefs.getStringSet(KEY, emptySet())!!.contains(dev)

    /** Celular desconhecido: mostra o aviso (se não estiver aberto e não foi recusado agora há pouco). */
    fun ask(dev: String, name: String) {
        if (prompt != null) return
        if ((deniedUntil[dev] ?: 0L) > System.currentTimeMillis()) return
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val v = LayoutInflater.from(activity).inflate(R.layout.pair_panel, root, false)
        v.findViewById<TextView>(R.id.pairTitle).text = "${name.ifBlank { "Um celular" }} quer controlar o Echo"
        v.findViewById<View>(R.id.pairAllow).setOnClickListener { allow(dev) }
        v.findViewById<View>(R.id.pairDeny).setOnClickListener { deny(dev) }
        root.addView(v)
        prompt = v
        promptDev = dev
        main.postDelayed(timeout, 30_000)
    }

    private val timeout = Runnable { promptDev?.let { deny(it) } }

    private fun allow(dev: String) {
        val set = HashSet(prefs.getStringSet(KEY, emptySet())!!)
        set.add(dev)
        prefs.edit().putStringSet(KEY, set).apply()
        dismiss()
    }

    private fun deny(dev: String) {
        deniedUntil[dev] = System.currentTimeMillis() + 60_000 // não pergunta de novo por 1 min
        dismiss()
    }

    private fun dismiss() {
        main.removeCallbacks(timeout)
        prompt?.let { (it.parent as? ViewGroup)?.removeView(it) }
        prompt = null
        promptDev = null
    }

    /** Esquece todos os celulares (uso pelo adb: veja o README). */
    fun forgetAll() = prefs.edit().remove(KEY).apply()

    companion object {
        private const val KEY = "allowed"
    }
}
