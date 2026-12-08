package com.topports.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import com.topports.app.ui.components.PxTransition
import androidx.compose.ui.graphics.graphicsLayer
import com.topports.app.ui.components.pixelFrame
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.topports.app.ui.components.DialogButtons
import com.topports.app.ui.components.PixelButton
import com.topports.app.ui.components.PixelDialog
import com.topports.app.ui.components.pixelClickable
import com.topports.app.ui.files.FileBrowserScreen
import com.topports.app.ui.installed.InstalledScreen
import com.topports.app.ui.login.LoginFlow
import com.topports.app.ui.login.MessageScreen
import com.topports.app.ui.login.SplashScreen
import com.topports.app.ui.login.TopPortsLogo
import com.topports.app.ui.store.AnnouncementDialog
import com.topports.app.ui.store.CatalogScreen
import com.topports.app.ui.store.GameScreen
import com.topports.app.ui.tasks.TasksScreen
import com.topports.app.ui.settings.SettingsScreen
import com.topports.app.ui.theme.Px
import com.topports.app.ui.theme.PxText
import org.drinkless.tdlib.TdApi
import com.topports.app.ui.components.pxBackdrop
import com.topports.app.ui.components.pxCrtOverlay

@Composable
fun AppRoot(vm: AppViewModel = viewModel()) {
    val auth by vm.auth.collectAsStateWithLifecycle()
    // Líneas de tele antigua por encima de todo en el tema Recreativa (si no se han quitado).
    Box(Modifier.fillMaxSize().pxCrtOverlay()) {
        // Fondo del tema en su propia capa: si está animado (Ondas, Neón) solo se repinta él, no
        // toda la app en cada fotograma.
        Box(Modifier.fillMaxSize().graphicsLayer().pxBackdrop())
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (!vm.graph.telegram.isConfigured) {
            MessageScreen(
                title = "Falta configurar",
                message = "Esta compilación no tiene TELEGRAM_API_ID ni TELEGRAM_API_HASH. " +
                    "Créalos en my.telegram.org y añádelos como secretos del repositorio (mira el README).",
            )
            return@Box
        }
        // Apertura: el primer fotograma va en blanco y la pantalla entra con la animación elegida.
        var opened by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { opened = true }
        val stage = when (auth) {
            null,
            is TdApi.AuthorizationStateWaitTdlibParameters,
            is TdApi.AuthorizationStateLoggingOut,
            is TdApi.AuthorizationStateClosing,
            is TdApi.AuthorizationStateClosed,
            -> RootStage.SPLASH
            is TdApi.AuthorizationStateReady -> RootStage.MAIN
            else -> RootStage.LOGIN
        }
        PxTransition(if (opened) stage else RootStage.BLANK, order = { it.ordinal }) { shown ->
            when (shown) {
                RootStage.BLANK -> Unit
                RootStage.SPLASH -> SplashScreen()
                // Mientras sale (ya con la sesión abierta) no se repinta el inicio de sesión.
                RootStage.LOGIN -> auth?.takeUnless { it is TdApi.AuthorizationStateReady }?.let { LoginFlow(vm, it) }
                RootStage.MAIN -> MainScreen(vm)
            }
        }
    }
    }
}

@Composable
private fun MainScreen(vm: AppViewModel) {
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val updates by vm.updates.collectAsStateWithLifecycle()
    val catalogState by vm.catalog.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { vm.loadCatalogIfNeeded() }
    // Atrás (o B): cerrar la ficha, volver a la pestaña anterior y, en la tienda, pedir
    // una segunda pulsación antes de salir en lugar de minimizar la app de golpe.
    val context = LocalContext.current
    var lastExitPress by remember { mutableLongStateOf(0L) }
    BackHandler {
        when {
            vm.tab == Tab.STORE && vm.selectedGameId != null -> vm.selectedGameId = null
            vm.goBackTab() -> Unit
            vm.tab != Tab.STORE -> vm.tab = Tab.STORE
            else -> {
                val now = SystemClock.uptimeMillis()
                if (now - lastExitPress < 2000) {
                    context.findActivity()?.moveTaskToBack(true)
                } else {
                    lastExitPress = now
                    Toast.makeText(context, "Pulsa atrás otra vez para salir", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val content: @Composable (Modifier) -> Unit = { modifier ->
        // Cada cambio de pestaña o abrir/cerrar una ficha pasa con la animación de Ajustes.
        PxTransition(
            ScreenKey(vm.tab, vm.selectedGameId.takeIf { vm.tab == Tab.STORE }),
            modifier,
            order = { it.tab.ordinal * 2 + if (it.gameId != null) 1 else 0 },
        ) { key ->
            when (key.tab) {
                Tab.STORE -> {
                    val id = key.gameId
                    if (id == null) CatalogScreen(vm) else GameScreen(vm, id)
                }
                Tab.INSTALLED -> InstalledScreen(vm)
                Tab.FILES -> FileBrowserScreen(vm)
                Tab.TASKS -> TasksScreen(vm)
                Tab.SETTINGS -> SettingsScreen(vm)
            }
        }
    }
    val tabButton: @Composable (Tab, Modifier) -> Unit = { tab, modifier ->
        val running = when (tab) {
            Tab.TASKS -> tasks.count { it.running }
            // Juegos instalados con actualización: la pestaña lo dice y se marca en verde.
            Tab.INSTALLED -> updates.size
            // Versión nueva de la propia app: se avisa en Ajustes.
            Tab.SETTINGS -> if (catalogState.appUpdate != null) 1 else 0
            else -> 0
        }
        PixelButton(
            text = if (running > 0) "${tab.label} $running" else tab.label,
            onClick = {
                if (vm.tab == tab && tab == Tab.STORE) vm.selectedGameId = null
                vm.tab = tab
            },
            // Con actualizaciones pendientes, la pestaña se marca en verde.
            color = when {
                vm.tab == tab -> Px.orange
                (tab == Tab.INSTALLED || tab == Tab.SETTINGS) && running > 0 -> Px.green
                else -> Px.navyDark
            },
            textColor = if (vm.tab == tab || ((tab == Tab.INSTALLED || tab == Tab.SETTINGS) && running > 0)) Px.black else Px.grey,
            small = true,
            modifier = modifier,
        )
    }

    // "Salir", la última opción del menú: cierra la app del todo (pide confirmar).
    var confirmExit by remember { mutableStateOf(false) }
    val exitButton: @Composable (Modifier) -> Unit = { modifier ->
        PixelButton("Salir", onClick = { confirmExit = true }, color = Px.darkGrey, textColor = Px.white, small = true, modifier = modifier)
    }
    // Pestañas más el botón Salir: lo que cuenta para repartir el alto del menú.
    val menuItems = Tab.entries.size + 1

    // Se vuelve a mirar al conectar o quitar un mando (cambia la configuración, sin reiniciar la app).
    val hasGamepad = remember(LocalConfiguration.current) { Gamepad.hasGamepad() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Consolas (Odin 2 Portal, RG477M…), pantallas cuadradas (1:1, 8:7) y móviles en
        // horizontal: menú lateral. Solo los formatos más altos que anchos usan la barra inferior.
        val landscape = maxWidth >= maxHeight
        // Medidas guardadas aquí: dentro de Row/Column no se pueden leer las de BoxWithConstraints.
        val screenHeight = maxHeight
        val screenWidth = maxWidth
        if (landscape) {
            // El menú se adapta a la pantalla: 16:9 y 16:10 lo ven completo; 4:3 bajas y 21:9 quitan
            // la ayuda y encogen el logo; si aun así no caben, las pestañas se desplazan.
            val compactWidth = maxWidth < 640.dp
            // La ayuda de botones sale siempre que haya mando (consolas); en móviles sin mando no.
            val railWidth = if (compactWidth) 136.dp else 164.dp
            // El menú es un panel con el marco del tema (esquinas, borde y sombra), separado del borde.
            val railMargin = 8.dp
            val railPadding = if (compactWidth) 6.dp else 10.dp
            // Misma altura de pestaña en todos los temas. 38 dp es lo mínimo para que quepa el texto
            // con el marco más grueso (doble línea, ventana).
            val tabHeight = if (maxHeight >= 600.dp) 42.dp else 38.dp
            // Logo igual de grande en todos los formatos (16:9, 16:10, 4:3): siempre el máximo (el
            // ancho del menú) y las pestañas se reparten el alto que sobre; solo si de verdad no
            // cabe, encoge. La ayuda de controles está en Ajustes → Mando.
            val logoMax = minOf(140.dp, railWidth - railMargin - 12.dp - railPadding * 2)
            val tabsBlock = tabHeight * menuItems + 12.dp
            val available = screenHeight - railPadding * 2 - railMargin * 2 - 12.dp - 16.dp
            val logoSize = (available - tabsBlock - 4.dp * (menuItems - 1)).coerceIn(44.dp, logoMax)
            val tabSpacing = ((available - tabsBlock - logoSize) / menuItems).coerceIn(4.dp, 14.dp)
            val density = LocalDensity.current
            var tabsHeight by remember { mutableStateOf(0.dp) }
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxHeight()
                        .width(railWidth)
                        .padding(start = railMargin, top = railMargin, bottom = railMargin)
                        .pixelFrame(fill = Px.navy, border = Px.white)
                        .padding(railPadding),
                    // El hueco que sobre se reparte por igual arriba, entre bloques y abajo.
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Logo del canal sin fondo, recoloreado con la paleta.
                    TopPortsLogo(size = logoSize)
                    // Si en una pantalla muy baja no caben, las pestañas se desplazan.
                    Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        Column(
                            Modifier
                                .onSizeChanged { tabsHeight = with(density) { it.height.toDp() } }
                                // Sitio para el anillo de selección: si no, la zona con scroll lo corta.
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(tabSpacing),
                        ) {
                            Tab.entries.forEach { tab -> tabButton(tab, Modifier.fillMaxWidth().height(tabHeight)) }
                            exitButton(Modifier.fillMaxWidth().height(tabHeight))
                        }
                    }
                }
                content(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxWidth().background(Px.navy).padding(horizontal = 12.dp, vertical = 8.dp)
                        .pixelClickable {
                            vm.tab = Tab.STORE
                            vm.selectedGameId = null
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    BrandTitle(screenWidth)
                }
                Box(Modifier.fillMaxWidth().height(3.dp).background(Px.black))
                content(Modifier.weight(1f).fillMaxWidth())
                Box(Modifier.fillMaxWidth().height(3.dp).background(Px.black))
                // Seis pestañas no caben en un móvil en vertical: la barra se desplaza y siempre
                // deja a la vista la pestaña abierta (si no, AJUSTES quedaba cortada en el borde).
                val barScroll = rememberScrollState()
                val tabSpans = remember { mutableStateMapOf<Tab, Pair<Int, Int>>() }
                var barWidth by remember { mutableIntStateOf(0) }
                LaunchedEffect(vm.tab, barWidth, tabSpans[vm.tab]) {
                    val (start, end) = tabSpans[vm.tab] ?: return@LaunchedEffect
                    val target = (start + end) / 2 - barWidth / 2
                    barScroll.animateScrollTo(target.coerceIn(0, barScroll.maxValue))
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Px.navy)
                        .onSizeChanged { barWidth = it.width }
                        .horizontalScroll(barScroll)
                        // Al menos tan ancha como la pantalla: si las pestañas caben, van centradas.
                        .widthIn(min = screenWidth)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    Tab.entries.forEach { tab ->
                        tabButton(
                            tab,
                            Modifier.onGloballyPositioned {
                                val x = it.positionInParent().x.toInt()
                                tabSpans[tab] = x to x + it.size.width
                            },
                        )
                    }
                    exitButton(Modifier)
                }
            }
        }
    }

    if (confirmExit) ExitDialog(vm, context, onDismiss = { confirmExit = false })

    // Aviso de novedades del canal: una vez por aviso nuevo (o a mano desde Ajustes → Versión).
    catalogState.announcement?.let { announcement ->
        if (announcement.id > vm.seenAnnouncementId || vm.announcementOpen) {
            AnnouncementDialog(vm, announcement)
        }
    }
}

/** Pantallas de primer nivel, para animar la apertura y el paso del inicio de sesión a la tienda. */
private enum class RootStage { BLANK, SPLASH, LOGIN, MAIN }

/** Pantalla del contenido: pestaña y, en la tienda, la ficha abierta. */
private data class ScreenKey(val tab: Tab, val gameId: Long?)

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * Título de la barra de arriba en vertical, como el logo de Patrulla Retro: "TOP PORTS" con letra
 * de brocha inclinada y "ANDROID" con las letras separadas en una franja. El tamaño sale del ancho
 * de la pantalla, así cabe igual en un móvil estrecho que en una tableta.
 */
@Composable
private fun BrandTitle(screenWidth: androidx.compose.ui.unit.Dp) {
    // Rojo y azul del logo con la paleta Patrulla; con las demás, sus colores de siempre.
    val patrulla = Px.theme == com.topports.app.ui.theme.AppTheme.HOF
    val brush = if (patrulla) androidx.compose.ui.graphics.Color(0xFFE11D2E) else Px.orange
    val band = if (patrulla) androidx.compose.ui.graphics.Color(0xFF5BC0EB) else Px.blue
    val big = (screenWidth.value / 10f).coerceIn(24f, 40f)
    val outline = androidx.compose.ui.graphics.Shadow(
        androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.85f),
        androidx.compose.ui.geometry.Offset(3f, 3f),
        blurRadius = 1f,
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "TOP PORTS",
            style = androidx.compose.ui.text.TextStyle(
                fontFamily = com.topports.app.ui.theme.BrandFont,
                fontSize = big.sp,
                lineHeight = (big * 1.05f).sp,
                letterSpacing = 0.02.em,
                color = brush,
                shadow = outline,
            ),
            maxLines = 1,
        )
        Text(
            "ANDROID",
            style = androidx.compose.ui.text.TextStyle(
                fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Black,
                fontSize = (big * 0.36f).sp,
                lineHeight = (big * 0.46f).sp,
                letterSpacing = 0.55.em,
                color = androidx.compose.ui.graphics.Color.White,
            ),
            maxLines = 1,
            modifier = Modifier
                .offset(y = (-big * 0.12f).dp)
                .background(band, androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                .border(1.5.dp, androidx.compose.ui.graphics.Color(0xFF0B3D91), androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                .padding(start = (big * 0.5f).dp, end = (big * 0.3f).dp, top = 1.dp, bottom = 1.dp),
        )
    }
}
