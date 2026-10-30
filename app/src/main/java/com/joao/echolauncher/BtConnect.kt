package com.joao.echolauncher

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.util.Log

/**
 * 3.10: o Echo conecta no celular pelo Bluetooth (pedido pelo botão "Conectar" do S24).
 * O Android não deixa o celular iniciar isso por um app comum; no Echo, a função fica escondida
 * (precisa do "adb shell settings put global hidden_api_policy 1", feito uma vez).
 */
object BtConnect {
    private const val A2DP_SINK = 11   // BluetoothProfile.A2DP_SINK (escondido)
    private const val TAG = "EchoBt"

    /** Resultado da última tentativa, para o /status ("" = nenhuma). */
    @Volatile var last: String = ""
        private set

    /** O celular a conectar: o pareado que é um telefone (prefere o S24). */
    private fun phone(adapter: BluetoothAdapter): BluetoothDevice? {
        val phones = adapter.bondedDevices.filter {
            it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.PHONE
        }
        return phones.firstOrNull { it.name?.contains("S24", ignoreCase = true) == true } ?: phones.firstOrNull()
    }

    fun connect(ctx: Context) {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null) {
            last = "sem bluetooth"
            return
        }
        if (!adapter.isEnabled) runCatching { adapter.enable() }
        val dev = phone(adapter)
        if (dev == null) {
            last = "nenhum celular pareado"
            return
        }
        last = "conectando"
        val ok = adapter.getProfileProxy(ctx.applicationContext, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                last = runCatching {
                    // Deixa o celular sempre permitido e pede a conexão
                    runCatching {
                        proxy.javaClass.getMethod("setConnectionPolicy", BluetoothDevice::class.java, Int::class.javaPrimitiveType)
                            .invoke(proxy, dev, 100)
                    }
                    val r = proxy.javaClass.getMethod("connect", BluetoothDevice::class.java).invoke(proxy, dev)
                    if (r == true) "ok" else "recusado"
                }.getOrElse {
                    Log.w(TAG, "connect", it)
                    "erro: ${it.cause?.message ?: it.message}"
                }
                adapter.closeProfileProxy(profile, proxy)
            }

            override fun onServiceDisconnected(profile: Int) {}
        }, A2DP_SINK)
        if (!ok) last = "perfil indisponível"
    }
}
