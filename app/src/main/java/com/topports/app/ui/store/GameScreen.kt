package com.topports.app.ui.store

import android.content.Intent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import com.topports.app.ui.components.pixelFrame
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.topports.app.ui.components.pixelScrollbar
import com.topports.app.ui.components.keepVerticalFocus
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.content.Context
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.topports.app.telegram.ChannelRepository
import com.topports.app.ui.AppViewModel
import com.topports.app.ui.Tab
import com.topports.app.ui.components.DialogButtons
import com.topports.app.ui.components.PixelButton
import com.topports.app.ui.components.PixelDialog
import com.topports.app.ui.components.PixelPanel
import com.topports.app.ui.components.PixelProgress
import com.topports.app.ui.components.PixelTag
import com.topports.app.ui.components.HeartButton
import com.topports.app.ui.components.SectionTitle
import com.topports.app.ui.components.pixelCard
import com.topports.app.ui.theme.Px
import com.topports.app.ui.theme.PxText
import com.topports.app.storage.Storage
import com.topports.core.CatalogBuilder
import com.topports.core.FileNames
import com.topports.core.Game
import com.topports.core.GamePackage
import com.topports.core.PackageKind
import com.topports.core.VideoRef
import com.topports.app.ui.video.VideoPlayerDialog
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date
import com.topports.app.ui.theme.pxCaps

private val urlRegex = Regex("""https?://[^\s)]+""")

/** Convierte las URLs del texto en enlaces pulsables. */
private fun linkify(text: String): AnnotatedString = buildAnnotatedString {
    var last = 0
    for (match in urlRegex.findAll(text)) {
        append(text.substring(last, match.range.first))
        withLink(LinkAnnotation.Url(match.value, TextLinkStyles(SpanStyle(color = Px.blue, textDecoration = TextDecoration.Underline)))) {
            append(match.value)
        }
        last = match.range.last + 1
    }
    append(text.substring(last))
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun GameScreen(vm: AppViewModel, gameId: Long) {
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    val game = catalog.games.firstOrNull { it.id == gameId }
    if (game == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (catalog.loading) "Cargando el canal…"
                    else "Este juego ya no está en el canal (se ha borrado o se ha vuelto a subir).",
                    style = PxText.body,
                )
                PixelButton("Volver", onClick = { vm.selectedGameId = null })
            }
        }
        return
    }
    val context = LocalContext.current
    // Captura abierta a pantalla completa (su posición en la galería).
    var zoomed by remember { mutableStateOf<Int?>(null) }
    // Con mando, al abrir la ficha queda seleccionado "< Volver" (arriba a la izquierda): la ficha
    // no se desplaza y se ven carátula y título; los archivos están bajando con la cruceta.
    val primaryFocus = remember { FocusRequester() }

    LaunchedEffect(game.id) {
        game.packages.forEach { vm.graph.tasks.refresh(it) }
        delay(120)
        runCatching { primaryFocus.requestFocus() }
    }

    val topBar: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelButton(
                "< Volver", onClick = { vm.selectedGameId = null }, color = Px.grey, small = true,
                modifier = Modifier.focusRequester(primaryFocus),
            )
            Spacer(Modifier.weight(1f))
            PixelButton("Ver en Telegram", onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(ChannelRepository.telegramLink(game.id)))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }, color = Px.blue, small = true)
        }
    }
    // Capturas con su proporción real (la que da Telegram), enteras y sin recortar, en cualquier
    // formato de pantalla: una sola ocupa todo el ancho; varias van en fila a la misma altura.
    val gallery: @Composable () -> Unit = {
        if (game.images.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val available = maxWidth
                val aspects = game.images.map { it.aspect.takeIf { a -> a > 0.2f } ?: (16f / 9f) }
                if (game.images.size == 1) {
                    val image = game.images.first()
                    Box(
                        Modifier
                            .fillMaxWidth()
                            // Una foto vertical no ocupa media pantalla: se encaja con bandas.
                            .aspectRatio(aspects.first().coerceAtLeast(1.2f))
                            .pixelCard(onClick = { zoomed = 0 }, fill = Px.black),
                    ) {
                        TdImage(image.thumbFileId, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                } else {
                    // Altura común: la primera captura ocupa casi todo el ancho y asoma la siguiente.
                    val height = (available * 0.82f / aspects.first()).coerceIn(110.dp, 240.dp)
                    // Con margen: la fila recorta y si no se cortaría el anillo de la captura seleccionada.
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(6.dp),
                    ) {
                        items(game.images.size) { i ->
                            val image = game.images[i]
                            Box(
                                Modifier
                                    .size(width = height * aspects[i], height = height)
                                    .pixelCard(onClick = { zoomed = i }, fill = Px.black),
                            ) {
                                TdImage(image.thumbFileId, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    // La descripción tiene su propio desplazamiento: L1/R1 (o la cruceta sobre ella) la mueven.
    val descScroll = rememberScrollState()
    val pageStep = with(LocalDensity.current) { 140.dp.toPx() }
    // Joystick derecho: desplazamiento continuo, más rápido cuanto más se empuja.
    val stickSpeed = with(LocalDensity.current) { 900.dp.toPx() }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else (now - last) / 1_000_000_000f
                last = now
                val v = vm.descriptionStick
                if (v != 0f) descScroll.dispatchRawDelta(v * abs(v) * stickSpeed * dt)
            }
        }
    }
    DisposableEffect(Unit) { onDispose { vm.descriptionStick = 0f } }
    LaunchedEffect(vm.descriptionJump) {
        val (dir, _) = vm.descriptionJump ?: return@LaunchedEffect
        descScroll.animateScrollBy(dir * pageStep, tween(180, easing = LinearEasing))
    }

    val allHearts by vm.hearts.collectAsStateWithLifecycle()
    val hearts = vm.graph.channel.heartsOf(game, allHearts).second
    val heartScope = rememberCoroutineScope()
    val header: @Composable () -> Unit = {
        // Con un fondo de imagen (Patrulla), la cabecera va en su recuadro: si no, el tamaño, la
        // fecha y los avisos quedan encima de los edificios y cuesta leerlos.
        val boxed = Px.style.spec.backdrop == com.topports.app.ui.theme.Backdrop.CITY
        Column(if (boxed) Modifier.fillMaxWidth().pixelFrame().padding(horizontal = 8.dp, vertical = 6.dp) else Modifier.fillMaxWidth()) {
        Text(game.title.pxCaps(), style = PxText.title.copy(color = Px.yellow))
        if (game.tags.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            // Si no caben en una línea, siguen en la siguiente (no se estrechan).
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                game.tags.forEach { SystemTag(it) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${FileNames.formatSize(game.size)} · " +
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(game.date * 1000L)),
                style = PxText.small,
                modifier = Modifier.weight(1f),
            )
            // Favorito: solo en este aparato (la estrella), para encontrarlo luego en la tienda.
            val favorite = game.id in vm.favorites
            PixelButton(
                if (favorite) "★" else "☆",
                onClick = { vm.toggleFavorite(game.id) },
                color = if (favorite) Px.yellow else Px.navyDark,
                textColor = if (favorite) Px.black else Px.white,
            )
            Spacer(Modifier.width(8.dp))
            // Corazón del post, el mismo que en el canal de Telegram.
            HeartButton(hearts.count, hearts.mine, onClick = {
                heartScope.launch {
                    runCatching { vm.graph.channel.toggleHeart(game) }.onFailure { e ->
                        Toast.makeText(context, e.message ?: "Error", Toast.LENGTH_SHORT).show()
                    }
                }
            })
        }
        // Requisitos: si pide más RAM de la que tiene la consola, se avisa.
        val needRam = remember(game.description) { CatalogBuilder.requiredRamGb(game.description) }
        val haveRam = remember { deviceRamGb(context) }
        if (needRam != null && haveRam > 0 && needRam > haveRam) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Pide ${ramText(needRam)} GB de RAM y esta consola tiene $haveRam GB: puede ir mal o cerrarse.",
                style = PxText.small.copy(color = Px.orange),
            )
        }
        }
        Spacer(Modifier.height(10.dp))
    }
    // Columna con los archivos: al seleccionar uno con el mando se ve entero, y con el último
    // se baja hasta el final para que quede claro que no hay más.
    val listScroll = rememberScrollState()
    val revealScope = rememberCoroutineScope()
    val revealMargin = with(LocalDensity.current) { 16.dp.toPx() }
    // Archivos antes que la descripción (pantallas bajas): el último no baja hasta el final.
    var filesFirst by remember { mutableStateOf(false) }
    fun reveal(top: Float, bottom: Float, last: Boolean) {
        revealScope.launch {
            delay(30) // después del desplazamiento automático del foco
            val view = listScroll.viewportSize.toFloat()
            val target = when {
                last && !filesFirst -> listScroll.maxValue.toFloat()
                bottom + revealMargin > listScroll.value + view -> bottom + revealMargin - view
                top - revealMargin < listScroll.value -> top - revealMargin
                else -> return@launch
            }
            listScroll.animateScrollTo(target.toInt().coerceIn(0, listScroll.maxValue))
        }
    }

    val downloads: @Composable () -> Unit = {
        SectionTitle("Archivos (${game.packages.size})")
        game.packages.forEachIndexed { index, pkg ->
            val last = index == game.packages.lastIndex && game.videos.isEmpty()
            PackageRow(vm, game, pkg) { top, bottom -> reveal(top, bottom, last) }
            Spacer(Modifier.height(10.dp))
        }
        if (game.videos.isNotEmpty()) {
            SectionTitle("Vídeos", Px.pink)
            game.videos.forEachIndexed { index, video ->
                VideoRow(vm, video) { top, bottom -> reveal(top, bottom, index == game.videos.lastIndex) }
                Spacer(Modifier.height(10.dp))
            }
        }
        PixelPanel(Modifier.fillMaxWidth(), fill = Px.navyDark, border = Px.darkGrey) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Lo primero: cada port pide los datos en un sitio (raíz, una carpeta concreta…).
                Text(
                    "Lee las instrucciones de instalación: hay juegos que usan rutas diferentes para los datos.",
                    style = PxText.small.copy(color = Px.yellow),
                )
                Text(
                    "Los datos necesitan el doble de espacio la primera vez, porque se extraen " +
                        "automáticamente: comprueba que tengas espacio suficiente.",
                    style = PxText.small,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "— FIN —",
            style = PxText.tiny.copy(color = Px.darkGrey),
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight && maxWidth >= 560.dp) {
            // Horizontal (consolas): a la izquierda capturas, título y archivos; a la derecha la
            // descripción a toda altura, con su propio scroll (L1/R1).
            Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(
                    Modifier
                        .weight(if (game.description.isNotBlank()) 0.46f else 1f)
                        .fillMaxHeight()
                        .keepVerticalFocus()
                        .pixelScrollbar(listScroll)
                        .verticalScroll(listScroll)
                        // Margen dentro de la zona con scroll, que recorta lo que sobresale: si no,
                        // los botones de arriba (Volver, Ver en Telegram) y su anillo de selección
                        // salían cortados.
                        .padding(start = 6.dp, top = 8.dp, end = 10.dp, bottom = 6.dp),
                ) {
                    topBar()
                    Spacer(Modifier.height(10.dp))
                    gallery()
                    header()
                    downloads()
                }
                if (game.description.isNotBlank()) {
                    DescriptionPanel(game.description, descScroll, Modifier.weight(0.54f).fillMaxHeight())
                }
            }
        } else {
            // En pantallas bajas y anchas (4:3, 8:7 con menú lateral) los archivos van justo debajo
            // del título, para no tener que bajar por toda la descripción hasta llegar a ellos.
            filesFirst = maxWidth > maxHeight
            val description: @Composable () -> Unit = {
                if (game.description.isNotBlank()) {
                    DescriptionPanel(game.description, descScroll, Modifier.fillMaxWidth().heightIn(max = 320.dp))
                }
            }
            Column(Modifier.fillMaxSize().keepVerticalFocus().pixelScrollbar(listScroll).verticalScroll(listScroll).padding(12.dp)) {
                topBar()
                Spacer(Modifier.height(12.dp))
                gallery()
                header()
                if (filesFirst) {
                    downloads()
                    Spacer(Modifier.height(12.dp))
                    description()
                } else {
                    description()
                    Spacer(Modifier.height(12.dp))
                    downloads()
                }
            }
        }
    }

    zoomed?.let { index ->
        ScreenshotViewer(game, index, onIndex = { zoomed = it }, onDismiss = { zoomed = null })
    }
}

/**
 * Capturas a pantalla completa. Izquierda/derecha o L1/R1 (o tocar a los lados) pasan de una a
 * otra; B, A o tocar en el centro cierran.
 */
@Composable
private fun ScreenshotViewer(game: Game, index: Int, onIndex: (Int) -> Unit, onDismiss: () -> Unit) {
    val count = game.images.size
    val current = index.coerceIn(0, (count - 1).coerceAtLeast(0))
    val image = game.images.getOrNull(current) ?: return
    fun go(step: Int) { if (count > 1) onIndex((current + step + count) % count) }
    val focus = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Px.black)
                .focusRequester(focus)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.nativeKeyEvent.keyCode) {
                        android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_BUTTON_L1 -> { go(-1); true }
                        android.view.KeyEvent.KEYCODE_DPAD_RIGHT, android.view.KeyEvent.KEYCODE_BUTTON_R1 -> { go(1); true }
                        android.view.KeyEvent.KEYCODE_BUTTON_A, android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                        android.view.KeyEvent.KEYCODE_ENTER -> { onDismiss(); true }
                        else -> false
                    }
                },
        ) {
            // La miniatura mientras llega la grande, para no ver la pantalla en negro.
            TdImage(image.thumbFileId, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            TdImage(image.fullFileId, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, placeholder = false)
            // Tocar: a los lados cambia de captura, en el centro cierra.
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().clickable(enabled = count > 1) { go(-1) })
                Box(Modifier.weight(2f).fillMaxHeight().clickable { onDismiss() })
                Box(Modifier.weight(1f).fillMaxHeight().clickable(enabled = count > 1) { go(1) })
            }
            if (count > 1) {
                Text(
                    "◀ L1   ${current + 1} / $count   R1 ▶",
                    style = PxText.small.copy(color = Px.white),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                        .background(Px.black.copy(alpha = 0.7f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/**
 * Descripción en un recuadro con su propio desplazamiento. L1/R1 la mueven desde cualquier
 * parte de la ficha; si está seleccionada con la cruceta (marco amarillo), arriba/abajo
 * también, y manteniendo pulsado baja de forma continua. Al llegar al final, la cruceta
 * pasa al siguiente elemento.
 */
@Composable
private fun DescriptionPanel(text: String, scroll: ScrollState, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val step = with(LocalDensity.current) { 90.dp.toPx() }
    Box(
        modifier
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val down = when (event.key) {
                    Key.DirectionDown -> true
                    Key.DirectionUp -> false
                    else -> return@onPreviewKeyEvent false
                }
                val canMove = if (down) scroll.canScrollForward else scroll.canScrollBackward
                if (!canMove) return@onPreviewKeyEvent false
                val delta = if (down) step else -step
                scope.launch {
                    if (event.nativeKeyEvent.repeatCount > 0) scroll.scrollBy(delta / 2)
                    else scroll.animateScrollBy(delta, tween(150, easing = LinearEasing))
                }
                true
            }
            .focusable(interactionSource = interaction)
            .pixelFrame(
                fill = Px.navyDark,
                border = if (focused) Px.focus else Px.white,
                shadow = if (focused) Px.focus else Px.black,
                focused = focused,
            ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(start = 10.dp, end = 18.dp, top = 10.dp, bottom = 22.dp),
        ) {
            Text(linkify(text), style = PxText.body)
        }
        // Barra de desplazamiento pixel y aviso de que queda texto.
        if (scroll.maxValue > 0) {
            Canvas(Modifier.matchParentSize().padding(vertical = 6.dp, horizontal = 4.dp)) {
                val w = 6.dp.toPx()
                val x = size.width - w
                drawRect(Px.navy, Offset(x, 0f), Size(w, size.height))
                val visible = size.height / (size.height + scroll.maxValue)
                val thumbH = (size.height * visible).coerceAtLeast(12.dp.toPx())
                val y = (size.height - thumbH) * scroll.value / scroll.maxValue
                drawRect(if (focused) Px.focus else Px.blue, Offset(x, y), Size(w, thumbH))
            }
            if (scroll.canScrollForward) {
                Text(
                    "▼ MÁS (R1 / STICK)",
                    style = PxText.tiny.copy(color = Px.yellow),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PackageRow(
    vm: AppViewModel,
    game: Game,
    pkg: GamePackage,
    focus: FocusRequester? = null,
    onFocused: (top: Float, bottom: Float) -> Unit = { _, _ -> },
) {
    // Solo las partes de este paquete: la ficha no se redibuja con el progreso de otras descargas.
    val partsOf = { all: Map<Int, org.drinkless.tdlib.TdApi.File> ->
        pkg.parts.mapNotNull { p -> all[p.id]?.let { p.id to it } }.toMap()
    }
    // (Con [pkg] entero y no solo su clave: tras reiniciarse TDLib los ids de las partes cambian.)
    val files by remember(pkg) { vm.files.map(partsOf).distinctUntilChanged() }
        .collectAsStateWithLifecycle(partsOf(vm.files.value))
    val context = LocalContext.current
    val info = vm.graph.tasks.downloadInfo(pkg, files)
    val (tag, color) = kindTag(pkg.name, pkg.kind)
    var confirmDelete by remember { mutableStateOf(false) }
    var chooseDest by remember { mutableStateOf(false) }
    // Elegir destino para guardar el archivo tal cual (sin extraer).
    var chooseSaveDest by remember { mutableStateOf(false) }
    // Comprimido en partes que se extrae solo: dónde, se elige al pulsar Descargar.
    var chooseDownloadDest by remember { mutableStateOf(false) }
    // Dónde se guardó la última vez (si los archivos siguen ahí).
    val saving by vm.graph.tasks.saving.collectAsStateWithLifecycle()
    val moving = pkg.key in saving
    // En la cola de descargas, esperando su turno (o la WiFi).
    val queuedKeys by vm.graph.tasks.queued.collectAsStateWithLifecycle()
    val waitingWifi by vm.graph.tasks.waitingWifi.collectAsStateWithLifecycle()
    val storageProblem by vm.graph.tasks.storageProblem.collectAsStateWithLifecycle()
    val speeds by vm.graph.tasks.speeds.collectAsStateWithLifecycle()
    val queued = pkg.key in queuedKeys && !info.active && !info.complete
    val queueLabel = when {
        storageProblem != null -> "Esperando carpeta"
        waitingWifi -> "Esperando WiFi"
        else -> "En cola"
    }
    // Se mira el disco en segundo plano; [savedVersion] avisa cuando cambia.
    val savedVersion by vm.graph.tasks.savedVersion.collectAsStateWithLifecycle()
    val savedDir = remember(info.complete, files, moving, savedVersion) {
        if (vm.graph.tasks.savedFilesCached(pkg) != null) vm.graph.installs.savedDir(pkg.key) else null
    }
    val downloadErrors by vm.graph.tasks.downloadErrors.collectAsStateWithLifecycle()
    val downloadError = downloadErrors[pkg.key]
    // Comprimido que se extrajo solo al descargarse (ya no está la descarga, sí la carpeta).
    val unpackedDir = remember(info.started, moving) {
        vm.graph.installs.unpackedDir(pkg.key, pkg.name)?.takeIf { !info.started && !moving && File(it).isDirectory }
    }
    val primary = if (focus != null) Modifier.focusRequester(focus) else Modifier
    var bounds by remember { mutableStateOf(0f to 0f) }

    PixelPanel(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.positionInParent().y to it.positionInParent().y + it.size.height }
            .onFocusChanged { if (it.hasFocus) onFocused(bounds.first, bounds.second) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PixelTag(tag, color)
                Spacer(Modifier.width(8.dp))
                Text(pkg.name, style = PxText.body, modifier = Modifier.weight(1f))
            }
            Text(
                buildString {
                    append(FileNames.formatSize(pkg.size))
                    if (pkg.isMultiPart) append(" · ${pkg.parts.size} partes")
                },
                style = PxText.small,
            )

            if (info.started && !info.complete) {
                PixelProgress(info.fraction, Modifier.fillMaxWidth())
                Text(
                    "${FileNames.formatSize(info.downloaded)} / ${FileNames.formatSize(info.total)} " +
                        when {
                            info.active -> FileNames.speedText(speeds[pkg.key] ?: 0L, info.total - info.downloaded)
                                .let { if (it.isEmpty()) "· descargando" else "· $it" }
                            queued -> "· ${queueLabel.lowercase()}"
                            else -> "· en pausa"
                        },
                    style = PxText.small,
                )
            }

            // Antes de descargar: aviso si no cabe (descarga + extracción de los comprimidos).
            val freeSpace = rememberFreeSpace(vm)
            if (!info.complete && !info.active && !moving && savedDir == null && freeSpace >= 0) {
                val needed = vm.graph.tasks.spaceNeeded(pkg, info.downloaded)
                if (needed > freeSpace) {
                    Text(
                        "No cabe: hace falta ${FileNames.formatSize(needed)} y quedan ${FileNames.formatSize(freeSpace)}",
                        style = PxText.small.copy(color = Px.red),
                    )
                }
            }
            downloadError?.let { Text(it, style = PxText.small.copy(color = Px.red)) }
            // Dónde se extraerá al terminar (elegido al pulsar Descargar).
            if (info.started && !info.complete) {
                vm.graph.installs.pendingSaves().firstOrNull { it.pkgKey == pkg.key }
                    ?.let { vm.graph.tasks.extractTarget(it) }
                    ?.let { Text("Se extraerá en: ${Storage.displayPath(context, it)}", style = PxText.small.copy(color = Px.yellow)) }
            }
            // Tarjeta SD fuera o sin permiso: la descarga espera (ver Ajustes → Almacenamiento).
            if (queued) storageProblem?.let { Text(it, style = PxText.small.copy(color = Px.red)) }
            if (moving) {
                Text("Pasando a la carpeta del juego…", style = PxText.small.copy(color = Px.yellow))
            } else if (savedDir != null) {
                Text("En $savedDir", style = PxText.small.copy(color = Px.green))
            } else if (unpackedDir != null) {
                Text("Extraído en $unpackedDir", style = PxText.small.copy(color = Px.green))
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Un único botón principal que cambia de texto (Descargar → Pausar → Instalar…):
                // así el mando no pierde la selección al cambiar el estado.
                val (label, mainColor) = when {
                    moving -> "Moviendo…" to Px.grey
                    info.complete -> when (pkg.kind) {
                        PackageKind.APK -> "Instalar"
                        PackageKind.ARCHIVE, PackageKind.APK_BUNDLE -> "Extraer e instalar"
                        PackageKind.OBB -> "Copiar OBB"
                        PackageKind.OTHER -> "Guardar"
                    } to Px.green
                    info.active -> "Pausar" to Px.yellow
                    // En cola: pulsarlo la saca de la cola (queda en pausa).
                    queued -> queueLabel to Px.grey
                    info.started -> "Continuar" to Px.orange
                    else -> "Descargar" to Px.orange
                }
                PixelButton(label, onClick = {
                    when {
                        moving -> Unit
                        info.complete -> if (pkg.kind == PackageKind.APK || pkg.kind == PackageKind.OBB) {
                            // El APK y el OBB no usan la carpeta del juego: no se crea vacía.
                            startInstall(vm, context, game, pkg, Storage.topPortsDir(context))
                        } else {
                            chooseDest = true
                        }
                        info.active || queued -> vm.graph.tasks.pause(pkg)
                        // La primera vez: dónde extraerlo al terminar. Al continuar, donde se dijo.
                        !info.started && vm.graph.tasks.willAutoExtract(pkg) -> chooseDownloadDest = true
                        else -> download(vm, context, game, pkg)
                    }
                }, color = mainColor, small = true, modifier = primary)
                // Hay ports cuyo lanzador carga el .zip/.7z directamente: guardarlo sin extraer.
                if (info.complete && !moving && savedDir == null &&
                    (pkg.kind == PackageKind.ARCHIVE || pkg.kind == PackageKind.APK_BUNDLE)
                ) {
                    PixelButton("Guardar sin extraer", onClick = { chooseSaveDest = true }, color = Px.blue, small = true)
                }
                if ((info.started || info.complete) && !moving) {
                    // A medias es "Cancelar" (para y borra lo bajado); terminada, "Borrar".
                    PixelButton(if (info.complete) "Borrar" else "Cancelar", onClick = { confirmDelete = true },
                        color = Px.red, textColor = Px.white, small = true)
                }
                (savedDir ?: unpackedDir)?.let { dir ->
                    PixelButton("Abrir carpeta", onClick = { vm.openFolder(dir) }, color = Px.yellow, small = true)
                }
            }
        }
    }

    if (chooseDest) {
        val save = pkg.kind == PackageKind.OTHER
        DestinationDialog(vm, game, pkg, save = save, onDismiss = { chooseDest = false }) { dest, wrapper ->
            startInstall(vm, context, game, pkg, dest, save, wrapper)
        }
    }
    if (chooseSaveDest) {
        DestinationDialog(vm, game, pkg, save = true, onDismiss = { chooseSaveDest = false }) { dest, wrapper ->
            startInstall(vm, context, game, pkg, dest, save = true, wrapper = wrapper)
        }
    }
    if (chooseDownloadDest) {
        DestinationDialog(vm, game, pkg, save = false, atDownload = true, onDismiss = { chooseDownloadDest = false }) { dest, wrapper ->
            // En la carpeta del juego no se apunta nada: es lo de siempre (y sigue a la carpeta de juegos).
            download(vm, context, game, pkg, extractTo = if (wrapper) null else dest)
        }
    }

    if (confirmDelete) {
        val cancelling = !info.complete
        PixelDialog(if (cancelling) "¿Cancelar descarga?" else "¿Borrar descarga?", onDismiss = { confirmDelete = false }) {
            Text(
                if (cancelling) "Se para la descarga de ${pkg.name} y se borra lo ya descargado."
                else "Se borrará ${pkg.name} del móvil para liberar espacio. Lo ya instalado o extraído no se toca.",
                style = PxText.body,
            )
            DialogButtons {
                PixelButton("No", onClick = { confirmDelete = false }, color = Px.grey, small = true)
                PixelButton(if (cancelling) "Cancelar descarga" else "Borrar", onClick = {
                    confirmDelete = false
                    vm.graph.tasks.deleteDownload(pkg)
                }, color = Px.red, textColor = Px.white, small = true)
            }
        }
    }
}

/** Vídeo del post (tutorial): se descarga de Telegram y se abre con el reproductor del móvil. */
@Composable
private fun VideoRow(vm: AppViewModel, video: VideoRef, onFocused: (top: Float, bottom: Float) -> Unit = { _, _ -> }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val files by vm.files.collectAsStateWithLifecycle()
    var loading by remember { mutableStateOf(false) }
    var playingPath by remember { mutableStateOf<String?>(null) }
    val file = files[video.fileId]
    var bounds by remember { mutableStateOf(0f to 0f) }
    PixelPanel(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.positionInParent().y to it.positionInParent().y + it.size.height }
            .onFocusChanged { if (it.hasFocus) onFocused(bounds.first, bounds.second) },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 96.dp, height = 56.dp).background(Px.black)) {
                video.thumbFileId?.let { TdImage(it, Modifier.fillMaxSize()) }
                Text("▶", style = PxText.title.copy(color = Px.white), modifier = Modifier.align(Alignment.Center))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(video.caption, style = PxText.body)
                Text("%d:%02d".format(video.durationSeconds / 60, video.durationSeconds % 60), style = PxText.small)
                if (loading && file != null) {
                    val total = if (file.size > 0) file.size else file.expectedSize
                    PixelProgress(if (total > 0) file.local.downloadedSize.toFloat() / total else null, Modifier.fillMaxWidth(), color = Px.pink)
                }
                PixelButton(if (loading) "Cargando…" else "Ver vídeo", onClick = {
                    if (loading) return@PixelButton
                    loading = true
                    scope.launch {
                        val path = runCatching { vm.graph.telegram.downloadNow(video.fileId, priority = 32) }.getOrNull()
                        loading = false
                        if (path == null) {
                            Toast.makeText(context, "No se pudo descargar el vídeo", Toast.LENGTH_SHORT).show()
                        } else {
                            playingPath = path
                        }
                    }
                }, color = Px.pink, small = true, enabled = !loading)
            }
        }
    }
    playingPath?.let { path ->
        VideoPlayerDialog(File(path), video.caption, onClose = { playingPath = null })
    }
}

private fun startInstall(
    vm: AppViewModel, context: Context, game: Game, pkg: GamePackage, dest: File, save: Boolean = false, wrapper: Boolean = false,
) {
    if (save) vm.graph.tasks.savePackage(game, pkg, dest) else vm.graph.tasks.installPackage(game, pkg, dest, wrapper)
    Toast.makeText(context, "Mira el progreso en TAREAS", Toast.LENGTH_SHORT).show()
    vm.tab = Tab.TASKS
}

/**
 * Dónde extraer/guardar: la carpeta del juego (en la carpeta de juegos), la raíz de la memoria
 * interna u otra carpeta elegida con el explorador. [save]: copiar sin extraer. [atDownload]: se
 * pregunta al pulsar Descargar y se extrae ahí al terminar. [onPick] recibe la carpeta y si es la
 * del juego (que se salta si el comprimido ya trae la suya).
 */
@Composable
private fun DestinationDialog(
    vm: AppViewModel,
    game: Game,
    pkg: GamePackage,
    save: Boolean,
    atDownload: Boolean = false,
    onDismiss: () -> Unit,
    onPick: (dest: File, gameFolder: Boolean) -> Unit,
) {
    val context = LocalContext.current
    // Lo que dicen las instrucciones del post: una carpeta ("/TopPorts/DKC") o la raíz.
    val target = remember(game.description) { if (save) null else CatalogBuilder.installTarget(game.description) }
    val wantsRoot = target == CatalogBuilder.InstallTarget.Root
    val postFolder = (target as? CatalogBuilder.InstallTarget.Folder)?.let { postFolderFile(context, it.path) }
    val hasAccess = Storage.hasAllFilesAccess(context)
    val gameDir = Storage.displayPath(context, File(Storage.topPortsDir(context), vm.graph.installs.gameFolderName(game.id, game.title)))
    val verb = if (save) "guardar" else "extraer"
    PixelDialog("¿Dónde $verb?", onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (wantsRoot) {
                Text("Las instrucciones del post piden la raíz de la memoria interna.", style = PxText.body.copy(color = Px.yellow))
            }
            if (postFolder != null) {
                Text("Las instrucciones del post piden esta carpeta:", style = PxText.body.copy(color = Px.yellow))
                PixelButton(Storage.displayPath(context, postFolder), onClick = {
                    onDismiss()
                    onPick(postFolder, false)
                }, color = Px.green, enabled = hasAccess, small = true, modifier = Modifier.fillMaxWidth())
            }
            if (atDownload) {
                Text("Se extraerá ahí al terminar la descarga. Mira antes las instrucciones del post.", style = PxText.small)
            }
            if (!save) {
                Text("Si el comprimido ya trae su carpeta, se usa esa (sin carpetas repetidas).", style = PxText.small)
            }
            if (!hasAccess) {
                Text("Para usar la raíz o elegir otra carpeta, da permiso de acceso a todos los archivos.", style = PxText.small)
                PixelButton("Dar permiso", onClick = {
                    runCatching { context.startActivity(Storage.allFilesAccessIntent(context)) }
                }, color = Px.yellow, small = true, modifier = Modifier.fillMaxWidth())
            }
            val rootButton: @Composable () -> Unit = {
                PixelButton("Raíz de la memoria interna", onClick = {
                    onDismiss()
                    onPick(Storage.externalRoot, false)
                }, color = if (wantsRoot) Px.green else Px.blue, enabled = hasAccess, small = true, modifier = Modifier.fillMaxWidth())
            }
            val folderButton: @Composable () -> Unit = {
                PixelButton(gameDir, onClick = {
                    onDismiss()
                    onPick(vm.graph.installs.gameDir(context, game.id, game.title), true)
                }, color = if (wantsRoot || postFolder != null) Px.blue else Px.green, small = true, modifier = Modifier.fillMaxWidth())
            }
            // La opción recomendada va primero.
            if (wantsRoot) { rootButton(); folderButton() } else { folderButton(); rootButton() }
            PixelButton("Otra carpeta…", onClick = {
                onDismiss()
                vm.pickFolder(
                    AppViewModel.FolderPick(
                        if (save) "ELIGE DÓNDE GUARDAR" else "ELIGE DÓNDE EXTRAER",
                        "${pkg.name}: entra en la carpeta (o créala con Nueva carpeta) y pulsa Usar esta carpeta. " +
                            "Se $verb tal cual, sin crear otra carpeta.",
                    ) { dir ->
                        if (!dir.canWrite()) "Android no deja escribir en esta carpeta"
                        else { onPick(dir, false); null }
                    },
                    Storage.topPortsDir(context),
                )
            }, color = Px.blue, enabled = hasAccess, small = true, modifier = Modifier.fillMaxWidth())
            PixelButton("Cancelar", onClick = onDismiss, color = Px.grey, small = true, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * Carpeta que pide el post. "TopPorts/…" va a la carpeta de juegos (que puede estar en la SD);
 * cualquier otra ruta, desde la raíz de la memoria interna.
 */
private fun postFolderFile(context: Context, path: String): File {
    val first = path.substringBefore('/')
    return if (first.equals("TopPorts", ignoreCase = true)) {
        val rest = path.substringAfter('/', "")
        if (rest.isEmpty()) Storage.topPortsDir(context) else File(Storage.topPortsDir(context), rest)
    } else {
        File(Storage.externalRoot, path)
    }
}

private fun download(vm: AppViewModel, context: Context, game: Game, pkg: GamePackage, extractTo: File? = null) {
    vm.graph.tasks.download(game, pkg, extractTo) { error ->
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            Toast.makeText(context, error, Toast.LENGTH_LONG).show()
        }
    }
}

/**
 * RAM de la consola en GB redondeados hacia arriba: Android cuenta menos de la nominal (una de
 * 8 GB dice unos 7,4), así que se sube al entero. 0 si no se sabe.
 */
private fun deviceRamGb(context: android.content.Context): Int {
    val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return 0
    val info = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    if (info.totalMem <= 0) return 0
    return kotlin.math.ceil(info.totalMem / (1024.0 * 1024 * 1024)).toInt()
}

private fun ramText(gb: Double): String = if (gb % 1.0 == 0.0) gb.toInt().toString() else gb.toString().replace('.', ',')
