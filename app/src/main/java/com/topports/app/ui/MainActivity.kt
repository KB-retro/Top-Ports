package com.topports.app.ui

import android.Manifest
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import com.topports.app.BuildConfig
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import com.topports.app.ui.theme.AppTheme
import com.topports.app.ui.theme.Px
import com.topports.app.ui.theme.TopPortsTheme
import com.topports.app.ui.theme.UiStyle
import com.topports.app.ui.theme.UiAnim

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Preferencias guardadas en Ajustes: tema de colores y botones A/B.
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        // Patrulla pasa a ser el tema y la paleta de todos, una sola vez: quien luego elija
        // otro en Ajustes se lo queda.
        if (!prefs.getBoolean("patrullaDefault", false)) {
            prefs.edit()
                .putString("uiStyle", UiStyle.ARCADE.name)
                .putString("theme", AppTheme.HOF.name)
                .putBoolean("patrullaDefault", true)
                .apply()
        }
        Px.theme = AppTheme.fromName(prefs.getString("theme", null))
        Px.style = UiStyle.fromName(prefs.getString("uiStyle", null))
        Px.anim = UiAnim.fromName(prefs.getString("anim", null))
        Px.crt = if (prefs.contains("crt")) prefs.getBoolean("crt", true) else null
        RetroSound.enabled = prefs.getBoolean("sounds", true)
        RetroSound.type = RetroSound.SoundType.fromName(prefs.getString("soundType", null))
        ChipMusic.init(this)
        ChipMusic.level = prefs.getInt("music", 3)
        Gamepad.swapAB = prefs.getBoolean("swapAB", false)
        lockSquareScreensToLandscape()
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (BuildConfig.DEMO) openDemoScreen()
        // Pantalla encendida mientras haya una extracción, copia o instalación (si está activado).
        lifecycleScope.launch {
            combine(vm.graph.tasks.tasks, vm.graph.tasks.keepScreenOnFlow) { tasks, keep ->
                keep && tasks.any { it.running }
            }.collect { on ->
                if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        setContent {
            TopPortsTheme {
                AppRoot(vm)
            }
        }
    }

    /**
     * Joystick derecho (ejes Z/RZ; algunos mandos usan RY): con un juego abierto desplaza la
     * descripción de forma continua. El izquierdo sigue moviendo el foco como la cruceta.
     */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val value = Gamepad.rightStickY(event)
        if (value != null) {
            // Con un juego abierto mueve su descripción; en Ajustes (Privacidad, Legal…), la lista.
            if ((vm.tab == Tab.STORE && vm.selectedGameId != null) || vm.tab == Tab.SETTINGS) {
                vm.descriptionStick = value
                if (value != 0f) return true
            } else {
                vm.descriptionStick = 0f
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    /**
     * Pantallas casi cuadradas (1:1, 8:7, 5:4): en vertical el menú inferior les roba sitio y no
     * ganan nada, así que se quedan siempre en horizontal. 4:3, 16:10, 16:9 y 21:9 giran libremente.
     */
    private fun lockSquareScreensToLandscape() {
        val (w, h) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.maximumWindowMetrics.bounds.let { it.width() to it.height() }
        } else {
            val metrics = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
        val ratio = maxOf(w, h).toFloat() / minOf(w, h).coerceAtLeast(1)
        if (ratio < 1.26f) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    /**
     * Capturas automáticas (solo modo demo): la pantalla a mostrar llega en el intent, p. ej.
     * `--es demo_tab SETTINGS --es demo_section LEGAL` o `--ez demo_game true`.
     */
    private fun openDemoScreen() {
        Gamepad.forceGamepad = intent.getBooleanExtra("demo_gamepad", false)
        // Capturas de cada estilo y tema: --es demo_style WAVES --es demo_theme SNES
        intent.getStringExtra("demo_style")?.let { Px.style = UiStyle.fromName(it) }
        intent.getStringExtra("demo_theme")?.let { Px.theme = AppTheme.fromName(it) }
        if (intent.hasExtra("demo_crt")) Px.crt = intent.getBooleanExtra("demo_crt", false)
        // Las capturas se hacen sin animación, para no pillar una pantalla a medias.
        Px.anim = UiAnim.fromName(intent.getStringExtra("demo_anim") ?: UiAnim.NONE.name)
        intent.getStringExtra("demo_tab")?.let { name -> Tab.entries.firstOrNull { it.name == name }?.let { vm.tab = it } }
        intent.getStringExtra("demo_section")?.let { name ->
            SettingsSection.entries.firstOrNull { it.name == name }?.let { vm.settingsSection = it }
        }
        if (intent.getBooleanExtra("demo_game", false)) {
            vm.graph.channel.state.value.games.firstOrNull()?.let { vm.openGame(it.id) }
        }
    }

    override fun onResume() {
        super.onResume()
        com.topports.app.work.AppForeground.visible = true
        ChipMusic.setForeground(true)
        // Al volver de dar el permiso de archivos, las descargas pasan a /TopPorts/.telegram.
        vm.graph.telegram.applyStorageLocation()
        // En pantalla: en línea para recibir los posts nuevos, y se recogen los que hayan salido.
        vm.graph.telegram.setOnline(true)
        vm.graph.channel.syncRecent()
        // Por si se ha instalado o desinstalado algo fuera de la app: marcas INSTALADO al día.
        vm.graph.updates.refresh()
    }

    override fun onPause() {
        super.onPause()
        com.topports.app.work.AppForeground.visible = false
        ChipMusic.setForeground(false)
        vm.graph.telegram.setOnline(false)
    }

    /**
     * Mandos de consolas Android (Odin, Anbernic, Retroid…):
     * A = aceptar, B = atrás, L1/R1 = fila arriba/abajo, L2/R2 = cambiar de pestaña, Y = buscar,
     * X = ordenar. La cruceta mueve el foco.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        Gamepad.playSound(event)
        val down = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        // B: a la pantalla principal de la tienda. (Los diálogos tienen su propia ventana y ahí B
        // los sigue cerrando; el botón atrás del sistema vuelve a la pantalla anterior.)
        if (Gamepad.isBackButton(event)) {
            if (down) vm.goHome()
            return true
        }
        when (event.keyCode) {
            // L2 / R2: pestaña anterior / siguiente (L1/R1 se usan para moverse entre filas).
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2 -> {
                if (down) vm.cycleTab(if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L2) -1 else 1)
                return true
            }
            // L1 / R1 en la tienda: una fila de juegos arriba / abajo aunque el foco esté en el menú.
            // Con un juego abierto: L1 / R1 desplazan la descripción, esté donde esté el foco.
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 ->
                if (vm.tab == Tab.STORE && !vm.searchOpen) {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        val dir = if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L1) -1 else 1
                        if (vm.selectedGameId == null) vm.jumpCatalogRows(dir) else vm.scrollDescription(dir)
                    }
                    return true
                } else if (vm.tab == Tab.SETTINGS) {
                    // En Ajustes: sección anterior / siguiente (Versión, Permisos… Legal).
                    if (down) vm.cycleSettingsSection(if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L1) -1 else 1)
                    return true
                }
            // Y en la tienda: abrir la búsqueda con el teclado del mando.
            KeyEvent.KEYCODE_BUTTON_Y -> if (vm.tab == Tab.STORE && vm.selectedGameId == null) {
                if (down) vm.searchOpen = true
                return true
            }
            // X en la tienda: cambiar el orden (más nuevos / A-Z / sistema).
            KeyEvent.KEYCODE_BUTTON_X -> if (vm.tab == Tab.STORE && vm.selectedGameId == null) {
                if (down) vm.toggleSort()
                return true
            }
            // SELECT en la tienda: elegir sistema (#N64, #X360…). Viendo Favoritos con un juego
            // seleccionado: quitarlo de favoritos (pide confirmar).
            KeyEvent.KEYCODE_BUTTON_SELECT -> if (vm.tab == Tab.STORE && vm.selectedGameId == null) {
                if (down) {
                    val focused = vm.catalogFocusGameId
                    if (vm.systemFilter == FAVORITES_FILTER && focused != null) vm.confirmUnfavorite = focused
                    else vm.systemPickerOpen = true
                }
                return true
            }
        }
        return super.dispatchKeyEvent(Gamepad.remap(event))
    }
}
