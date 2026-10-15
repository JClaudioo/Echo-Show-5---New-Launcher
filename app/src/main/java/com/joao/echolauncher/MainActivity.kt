package com.joao.echolauncher

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Um app que aparece na grade. */
data class AppEntry(
    val label: String,
    val component: ComponentName,
    val icon: Drawable
) {
    /** Chave salva nas preferências para identificar o favorito. */
    val key: String get() = component.flattenToString()
}

class MainActivity : Activity() {

    private lateinit var grid: GridView
    private lateinit var emptyView: TextView
    private lateinit var dateView: TextView
    private lateinit var tabFavorites: TextView
    private lateinit var tabAll: TextView
    private lateinit var prefs: SharedPreferences

    private val adapter = AppAdapter()
    private var allApps: List<AppEntry> = emptyList()
    private var showingFavorites = true

    private val dateFormat = SimpleDateFormat("EEEE, d 'de' MMMM", Locale("pt", "BR"))

    /** Atualiza a data a cada minuto (e quando a data/fuso muda). */
    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateDate()
    }

    /** Recarrega a lista quando um app é instalado/removido. */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = loadApps()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Tela sempre ligada: o Echo fica na tomada funcionando como display.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        prefs = getSharedPreferences("launcher", MODE_PRIVATE)
        showingFavorites = prefs.getBoolean("showingFavorites", true)

        grid = findViewById(R.id.grid)
        emptyView = findViewById(R.id.empty)
        dateView = findViewById(R.id.date)
        tabFavorites = findViewById(R.id.tabFavorites)
        tabAll = findViewById(R.id.tabAll)

        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, position, _ -> launch(adapter.getItem(position)) }
        grid.setOnItemLongClickListener { _, _, position, _ ->
            toggleFavorite(adapter.getItem(position))
            true
        }

        tabFavorites.setOnClickListener { selectTab(favorites = true) }
        tabAll.setOnClickListener { selectTab(favorites = false) }

        findViewById<View>(R.id.btnSettings).setOnClickListener {
            startSafely(Intent(Settings.ACTION_SETTINGS), getString(R.string.settings))
        }

        registerReceiver(packageReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })

        loadApps()
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        updateDate()
        registerReceiver(timeReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
        })
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(timeReceiver)
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(packageReceiver)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    /** Botão Home pressionado com o launcher já aberto: volta para os favoritos. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        grid.smoothScrollToPosition(0)
    }

    /** Sendo a tela inicial, o "voltar" não faz nada. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!showingFavorites) selectTab(favorites = true)
    }

    // ---------------------------------------------------------------- apps

    private fun loadApps() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        allApps = packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map {
                AppEntry(
                    label = it.loadLabel(packageManager).toString(),
                    component = ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                    icon = it.loadIcon(packageManager)
                )
            }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
        refreshGrid()
    }

    private fun favorites(): Set<String> = prefs.getStringSet("favorites", emptySet()) ?: emptySet()

    private fun refreshGrid() {
        val favs = favorites()
        val list = if (showingFavorites) allApps.filter { it.key in favs } else allApps
        adapter.items = list

        tabFavorites.isSelected = showingFavorites
        tabAll.isSelected = !showingFavorites
        emptyView.visibility = if (showingFavorites && list.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun selectTab(favorites: Boolean) {
        showingFavorites = favorites
        prefs.edit().putBoolean("showingFavorites", favorites).apply()
        refreshGrid()
        grid.setSelection(0)
    }

    private fun toggleFavorite(app: AppEntry) {
        val favs = favorites().toMutableSet()
        val msg = if (favs.remove(app.key)) {
            getString(R.string.removed_favorite, app.label)
        } else {
            favs.add(app.key)
            getString(R.string.added_favorite, app.label)
        }
        // Grava um conjunto novo (o retornado por getStringSet não pode ser alterado).
        prefs.edit().putStringSet("favorites", HashSet(favs)).apply()
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        refreshGrid()
    }

    private fun launch(app: AppEntry) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        startSafely(intent, app.label)
    }

    private fun startSafely(intent: Intent, label: String) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.cannot_open, label), Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------- display

    private fun updateDate() {
        val text = dateFormat.format(Date())
        dateView.text = text.replaceFirstChar { it.uppercase() }
    }

    /** Modo tela cheia "imersivo": esconde barra de status e de navegação. */
    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }

    // ------------------------------------------------------------- adapter

    private inner class AppAdapter : BaseAdapter() {
        var items: List<AppEntry> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView
                ?: LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            val app = items[position]
            view.findViewById<ImageView>(R.id.icon).setImageDrawable(app.icon)
            view.findViewById<TextView>(R.id.label).text = app.label
            return view
        }
    }
}
