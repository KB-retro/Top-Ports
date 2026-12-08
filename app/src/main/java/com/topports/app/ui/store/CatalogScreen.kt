package com.topports.app.ui.store

import androidx.compose.ui.graphics.Brush

import com.topports.app.ui.components.pixelFrame
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.topports.app.ui.components.PixelDialog
import com.topports.app.ui.components.DialogButtons
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.topports.app.TopPortsApp
import com.topports.app.telegram.ChannelRepository
import com.topports.app.ui.AppViewModel
import com.topports.app.ui.SortMode
import com.topports.app.ui.FAVORITES_FILTER
import java.text.Collator
import java.util.Locale
import com.topports.app.ui.components.FitRow
import com.topports.app.ui.components.PixelButton
import com.topports.app.ui.components.PixelPanel
import com.topports.app.ui.components.PixelProgress
import com.topports.app.ui.components.PixelTag
import com.topports.app.ui.components.PixelHeart
import com.topports.app.telegram.Hearts
import com.topports.app.ui.components.PixelKeyboardDialog
import com.topports.app.ui.components.pixelCard
import com.topports.app.ui.components.keepVerticalFocus
import com.topports.app.ui.theme.Px
import com.topports.app.ui.theme.PxText
import com.topports.core.FileNames
import com.topports.core.Game
import com.topports.core.PackageKind
import androidx.compose.runtime.produceState
import java.io.File
import com.topports.app.ui.theme.pxCaps

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CatalogScreen(vm: AppViewModel) {
    val state by vm.catalog.collectAsStateWithLifecycle()
    val edgeScope = rememberCoroutineScope()
    val installed by vm.installed.collectAsStateWithLifecycle()
    val installedIds = remember(installed) { installed.map { it.game.id }.toSet() }
    val hearts by vm.hearts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val query = vm.search.trim()
    val favorites = vm.favorites
    val freeSpace = rememberFreeSpace(vm)
    // "Más corazones" ordena con los corazones de cuando se eligió el orden (o se recargó el
    // catálogo): si se reordenara con cada corazón nuevo del canal, el cursor saltaría de sitio.
    val heartsForSort = remember(vm.sortMode, state.games) { if (vm.sortMode == SortMode.POPULAR) hearts else null }
    val hideInstalled = vm.hideInstalled
    val games = remember(state.games, query, vm.sortMode, vm.systemFilter, favorites, heartsForSort, hideInstalled, installedIds) {
        val filter = vm.systemFilter
        val found = state.games.filter { game ->
            !(hideInstalled && game.id in installedIds) &&
            (filter == null || (if (filter == FAVORITES_FILTER) game.id in favorites else filter in game.tags)) &&
                (
                    query.isEmpty() || game.title.contains(query, true) ||
                        game.description.contains(query, true) || game.tags.any { it.contains(query, true) }
                    )
        }
        // Orden alfabético en español: ignora tildes y mayúsculas, la Ñ va tras la N.
        val collator = Collator.getInstance(Locale("es", "ES")).apply { strength = Collator.PRIMARY }
        when (vm.sortMode) {
            SortMode.NEWEST -> found.sortedByDescending { it.id }
            // Última actividad: archivos añadidos después, avisos y ediciones del post.
            SortMode.UPDATED -> found.sortedWith(compareByDescending<Game> { it.updated }.thenByDescending { it.id })
            SortMode.ALPHABETICAL -> found.sortedWith { a, b -> collator.compare(a.title, b.title) }
            // Agrupados por su primera etiqueta; los que no tienen ninguna, al final.
            SortMode.SYSTEM -> found.sortedWith(
                compareBy<Game> { it.tags.isEmpty() }
                    .thenComparator { a, b -> collator.compare(a.tags.firstOrNull().orEmpty(), b.tags.firstOrNull().orEmpty()) }
                    .thenComparator { a, b -> collator.compare(a.title, b.title) },
            )
            SortMode.POPULAR -> found.sortedWith(
                compareByDescending<Game> { vm.graph.channel.heartsOf(it, heartsForSort ?: hearts).second.count }.thenByDescending { it.id },
            )
            SortMode.SMALLEST -> found.sortedBy { it.size }
            SortMode.LARGEST -> found.sortedByDescending { it.size }
        }
    }
    // Sistemas del canal con cuántos juegos tiene cada uno, para el selector.
    val systems = remember(state.games) {
        state.games.flatMap { it.tags }.groupingBy { it }.eachCount().toList().sortedBy { it.first }
    }

    // Al cambiar el orden, volver al principio de la lista.
    var shownSort by remember { mutableStateOf(vm.sortMode) }
    var shownFilter by remember { mutableStateOf(vm.systemFilter) }
    LaunchedEffect(vm.sortMode, vm.systemFilter) {
        if (vm.sortMode != shownSort || vm.systemFilter != shownFilter) {
            shownSort = vm.sortMode
            shownFilter = vm.systemFilter
            vm.catalogGrid.scrollToItem(0)
        }
    }

    // Con mando: al entrar (o al volver de una ficha) se selecciona la última carátula abierta.
    val requesters = remember { HashMap<Long, FocusRequester>() }
    fun requesterFor(id: Long) = requesters.getOrPut(id) { FocusRequester() }
    val targetId = vm.lastGameId?.takeIf { id -> games.any { it.id == id } } ?: games.firstOrNull()?.id

    suspend fun focusGame(index: Int) {
        val game = games.getOrNull(index) ?: return
        val visible = vm.catalogGrid.layoutInfo.visibleItemsInfo.map { it.index }
        if (index !in visible) vm.catalogGrid.scrollToItem(index)
        delay(40)
        runCatching { requesterFor(game.id).requestFocus() }
    }

    // También al cerrar el teclado de búsqueda, para seguir con la cruceta en los resultados.
    LaunchedEffect(targetId != null, vm.searchOpen) {
        if (targetId == null || vm.searchOpen) return@LaunchedEffect
        delay(40)
        focusGame(games.indexOfFirst { it.id == targetId })
    }

    // L1 / R1: una fila de juegos arriba o abajo, esté donde esté el foco.
    LaunchedEffect(vm.catalogJump) {
        val (rows, _) = vm.catalogJump ?: return@LaunchedEffect
        if (games.isEmpty()) return@LaunchedEffect
        val columns = (vm.catalogGrid.layoutInfo.visibleItemsInfo.maxOfOrNull { it.column } ?: 0) + 1
        val current = vm.catalogFocusIndex
        val target = if (current in games.indices) (current + rows * columns).coerceIn(0, games.lastIndex)
        else vm.catalogGrid.firstVisibleItemIndex
        focusGame(target)
    }

    Column(Modifier.fillMaxSize()) {
        // Botón en lugar de campo de texto: así mover el mando no abre el teclado de Android.
        val searchButtons: @Composable (Modifier) -> Unit = { searchModifier ->
            PixelButton(
                if (vm.search.isBlank()) "Buscar (Y)" else "Buscar: ${vm.search}",
                onClick = { vm.searchOpen = true },
                color = Px.navyDark,
                textColor = if (vm.search.isBlank()) Px.grey else Px.yellow,
                small = true,
                modifier = searchModifier,
            )
            if (vm.search.isNotBlank()) {
                PixelButton("X", onClick = { vm.search = "" }, color = Px.red, textColor = Px.white, small = true)
            }
            // Favoritos, a la derecha de Buscar: muestra solo los marcados con la estrella (y vuelve a todos al pulsarlo otra vez).
            val showingFavorites = vm.systemFilter == FAVORITES_FILTER
            PixelButton(
                if (showingFavorites) "★ Favoritos ✓" else "★ Favoritos (${favorites.size})",
                onClick = {
                    when {
                        showingFavorites -> vm.systemFilter = null
                        favorites.isEmpty() -> Toast.makeText(
                            context, "Marca juegos con la estrella ☆ de su ficha", Toast.LENGTH_SHORT,
                        ).show()
                        else -> vm.systemFilter = FAVORITES_FILTER
                    }
                },
                color = if (showingFavorites) Px.orange else Px.yellow,
                textColor = Px.black,
                small = true,
            )
        }
        val filterButtons: @Composable () -> Unit = {
            PixelButton(
                "Orden: ${vm.sortMode.label} (X)",
                onClick = { vm.toggleSort() },
                color = Px.purple,
                textColor = Px.white,
                small = true,
            )
            // Siempre a la vista: dentro está también "Ocultar instalados".
            run {
                // Con Favoritos puesto no se repite aquí (ya lo dice su botón, marcado): así la fila
                // no se alarga al pulsarlo.
                val system = vm.systemFilter?.takeIf { it != FAVORITES_FILTER }
                val filtered = system != null || vm.hideInstalled
                PixelButton(
                    "Sistema: ${system ?: "Todos"}" +
                        (if (vm.hideInstalled) " · sin instalados" else "") + " (Sel)",
                    onClick = { vm.systemPickerOpen = true },
                    color = if (filtered) Px.yellow else Px.navyDark,
                    textColor = if (filtered) Px.black else Px.grey,
                    small = true,
                )
            }
            // Abre un juego cualquiera de los que se ven (con el filtro y la búsqueda actuales).
            if (games.isNotEmpty()) {
                PixelButton("Al azar", onClick = { vm.openGame(games.random().id) }, color = Px.green, small = true)
            }
            if (!state.loading) {
                PixelButton("Recargar", onClick = { vm.refreshCatalog() }, color = Px.blue, small = true)
            }
        }
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 12.dp)
                // Con el mando en los botones de arriba, la lista vuelve arriba del todo.
                .onFocusChanged { focus ->
                    if (focus.hasFocus) edgeScope.launch { vm.catalogGrid.animateScrollToItem(0) }
                },
        ) {
            if (maxWidth >= 600.dp) {
                // Horizontal: todo en una fila. "Buscar" se queda con lo que sobre, pero nunca más
                // estrecho que su texto: si no cabe todo, se encogen todos por igual.
                FitRow(Modifier.fillMaxWidth(), spacing = 8.dp, lineSpacing = 8.dp, grow = 0) {
                    searchButtons(Modifier)
                    filterButtons()
                }
            } else {
                // Vertical: la búsqueda ocupa su propia fila y los demás botones van debajo.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        searchButtons(Modifier.weight(1f))
                    }
                    FitRow(spacing = 8.dp, lineSpacing = 8.dp) {
                        filterButtons()
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                when {
                    state.loading -> "ESCANEANDO… ${state.scannedMessages} MENSAJES"
                    else -> "${games.size} ${if (games.size == 1) "JUEGO" else "JUEGOS"}" +
                        (if (state.channelTitle.isNotBlank()) " · ${state.channelTitle.uppercase()}" else "") +
                        // Espacio libre de la consola, a la vista mientras se elige qué descargar.
                        (if (freeSpace >= 0) " · LIBRE ${FileNames.formatSize(freeSpace)}" else "")
                },
                style = PxText.tiny.copy(color = Px.grey),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.loading) {
                Spacer(Modifier.height(8.dp))
                PixelProgress(null, Modifier.fillMaxWidth(), color = Px.blue)
            }
        }

        state.error?.let { error ->
            PixelPanel(Modifier.padding(12.dp).fillMaxWidth(), border = Px.red) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ERROR", style = PxText.label.copy(color = Px.red))
                    Text(error, style = PxText.body)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PixelButton("Reintentar", onClick = { vm.refreshCatalog() }, small = true)
                        PixelButton("Abrir canal", onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(ChannelRepository.telegramLink()))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }, color = Px.blue, small = true)
                    }
                }
            }
        }

        if (vm.systemPickerOpen) {
            SystemPickerDialog(vm, systems, state.games.size)
        }
        // Quitar un juego de favoritos (SELECT o mantener pulsada su carátula en Favoritos).
        vm.confirmUnfavorite?.let { id ->
            val game = state.games.firstOrNull { it.id == id }
            val close = { vm.confirmUnfavorite = null }
            PixelDialog("¿Quitar de favoritos?", onDismiss = close) {
                Text(game?.title ?: "Este juego", style = PxText.body)
                DialogButtons {
                    PixelButton("No", onClick = close, color = Px.grey, small = true)
                    PixelButton("Quitar ★", onClick = {
                        vm.removeFavorite(id)
                        close()
                    }, color = Px.red, textColor = Px.white, small = true)
                }
            }
        }

        if (vm.searchOpen) {
            PixelKeyboardDialog(
                title = "Buscar juego",
                value = vm.search,
                onValueChange = { vm.search = it },
                onDone = {
                    vm.rememberSearch()
                    vm.searchOpen = false
                },
                history = vm.searchHistory,
            )
        }

        // Cuadrícula de carátulas: 2 columnas en un móvil en vertical, 3–5 en consolas en horizontal.
        // Con el mando, en la primera y la última fila se sube o baja del todo, igual que con el dedo
        // (si no, la lista se queda a unos píxeles del borde y no se ve que se ha llegado al final).
        fun scrollToEdge(index: Int) {
            val columns = (vm.catalogGrid.layoutInfo.visibleItemsInfo.maxOfOrNull { it.column } ?: 0) + 1
            val lastRowStart = games.lastIndex - games.lastIndex % columns
            val target = when {
                index < columns -> 0
                index >= lastRowStart -> games.lastIndex
                else -> return
            }
            edgeScope.launch {
                delay(30) // después del desplazamiento automático del foco
                vm.catalogGrid.animateScrollToItem(target)
            }
        }
        // Primera lectura del canal: huecos de carátula que laten en vez de una pantalla vacía.
        if (state.loading && games.isEmpty() && state.games.isEmpty()) {
            val pulse by rememberInfiniteTransition(label = "esqueleto").animateFloat(
                initialValue = 0.35f,
                targetValue = 0.9f,
                animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
                label = "esqueleto",
            )
            LazyVerticalGrid(
                columns = CatalogColumns,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                userScrollEnabled = false,
                modifier = Modifier.fillMaxSize(),
            ) {
                items(12) { SkeletonCard(pulse) }
            }
            return@Column
        }
        LazyVerticalGrid(
            columns = CatalogColumns,
            state = vm.catalogGrid,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp), // sitio para el anillo de selección
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            // Abajo en la última fila no salta al menú lateral; arriba sí sube a Buscar/Orden.
            modifier = Modifier.fillMaxSize().keepVerticalFocus(blockUp = false),
        ) {
            itemsIndexed(games, key = { _, game -> game.id }) { index, game ->
                GameCard(
                    game,
                    installed = game.id in installedIds,
                    favorite = game.id in favorites,
                    hearts = vm.graph.channel.heartsOf(game, hearts).second,
                    onClick = { vm.openGame(game.id) },
                    // En Favoritos, mantener pulsada la carátula pide quitarla (con el mando, SELECT).
                    onLongClick = if (vm.systemFilter == FAVORITES_FILTER) {
                        { vm.confirmUnfavorite = game.id }
                    } else null,
                    modifier = Modifier
                        .focusRequester(requesterFor(game.id))
                        .onFocusChanged {
                            if (it.isFocused) {
                                vm.catalogFocusIndex = index
                                vm.catalogFocusGameId = game.id
                                scrollToEdge(index)
                            } else if (vm.catalogFocusGameId == game.id) {
                                vm.catalogFocusGameId = null
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun GameCard(
    game: Game,
    installed: Boolean,
    favorite: Boolean,
    hearts: Hearts,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .pixelCard(onClick, onLongClick = onLongClick, lift = true)
            .padding(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Px.black)) {
            // Debajo, una carátula de su sistema: se ve si el juego no tiene imagen o mientras carga.
            CoverFallback(game.tags.firstOrNull(), Modifier.fillMaxSize())
            game.images.firstOrNull()?.let { image -> TdImage(image.thumbFileId, Modifier.fillMaxSize(), placeholder = false) }
            if (installed) PixelTag("INSTALADO", Px.green, Modifier.align(Alignment.TopEnd).padding(4.dp))
            if (recentlyUpdated(game)) {
                PixelTag("ACTUALIZADO", Px.yellow, Modifier.align(Alignment.TopStart).padding(4.dp))
            } else if (recentlyPublished(game)) {
                PixelTag("NUEVO", Px.pink, Modifier.align(Alignment.TopStart).padding(4.dp))
            }
            if (favorite) PixelTag("★", Px.yellow, Modifier.align(Alignment.BottomEnd).padding(4.dp))
        }
        Spacer(Modifier.height(6.dp))
        // Etiquetas de sistema junto al título; la fila ocupa siempre lo mismo para que las
        // carátulas queden alineadas.
        // En una sola línea: si una no cabe, abreviada (#PORTSDA); si ni así, no se pone (si no,
        // se estrujaba y el texto salía en vertical, descuadrando la carátula).
        OneLineTags(game.tags.take(3), Modifier.fillMaxWidth().heightIn(min = 18.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            game.title.pxCaps(),
            style = PxText.label,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            game.packages.map { kindTag(it.name, it.kind) }.distinct().take(2).forEach { (label, color) ->
                PixelTag(label, color)
            }
            Text(FileNames.formatSize(game.size), style = PxText.small, maxLines = 1, modifier = Modifier.weight(1f))
            if (hearts.count > 0) {
                PixelHeart(filled = true, modifier = Modifier.size(width = 14.dp, height = 12.dp), color = if (hearts.mine) Px.red else Px.pink)
                Text(hearts.count.toString(), style = PxText.small, maxLines = 1)
            }
        }
    }
}

/**
 * Columnas de unos 170dp como mínimo (de 3 a 5 en consolas, más en 21:9), pero nunca menos de
 * dos: en pantallas cuadradas o estrechas las carátulas se encogen en vez de quedarse en una sola.
 */
private object CatalogColumns : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val min = 170.dp.roundToPx()
        val count = maxOf(2, (availableSize + spacing) / (min + spacing))
        val usable = availableSize - spacing * (count - 1)
        return List(count) { usable / count + if (it < usable % count) 1 else 0 }
    }
}

/** Carátula de repuesto: degradado del color de su sistema y la etiqueta en grande (#GB, #N64…). */
@Composable
private fun CoverFallback(tag: String?, modifier: Modifier) {
    val color = tag?.let { systemColor(it) } ?: Px.darkGrey
    Box(
        modifier.background(Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), Px.navyDark))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            tag?.let { "#${shortTag(it)}" } ?: "?",
            style = PxText.title.copy(color = color.copy(alpha = 0.85f)),
            maxLines = 1,
        )
    }
}

/** Publicado en los tres últimos días. */
fun recentlyPublished(game: Game): Boolean =
    System.currentTimeMillis() / 1000 - game.date < 3 * 86_400

/** Hueco de carátula mientras se lee el canal por primera vez (aún sin juegos). */
@Composable
private fun SkeletonCard(alpha: Float) {
    Column(
        Modifier
            .fillMaxWidth()
            .pixelFrame(fill = Px.navy, border = Px.darkGrey, shadow = null)
            .padding(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Px.navyDark.copy(alpha = alpha)))
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth(0.4f).height(14.dp).background(Px.darkGrey.copy(alpha = alpha)))
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth(0.85f).height(14.dp).background(Px.darkGrey.copy(alpha = alpha)))
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth(0.6f).height(14.dp).background(Px.darkGrey.copy(alpha = alpha)))
    }
}

/** Actualizado (no solo publicado) en las dos últimas semanas. */
fun recentlyUpdated(game: Game): Boolean {
    val now = System.currentTimeMillis() / 1000
    return game.updated - game.date > 86_400 && now - game.updated < 14 * 86_400
}

/**
 * Etiquetas de sistema en una sola línea, por orden: cada una entera si cabe; si no, abreviada
 * ([shortTag]); y si ni así cabe, se salta. Nunca se estrechan.
 */
@Composable
private fun OneLineTags(tags: List<String>, modifier: Modifier = Modifier) {
    androidx.compose.ui.layout.Layout(
        content = {
            // Por cada etiqueta, la entera y la corta; la medida decide cuál se pone.
            tags.forEach { tag ->
                SystemTag(tag)
                PixelTag("#${shortTag(tag)}", systemColor(tag))
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val gap = 4.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity)
        val placeables = measurables.map { it.measure(loose) }
        val shown = mutableListOf<androidx.compose.ui.layout.Placeable>()
        var used = 0
        for (i in tags.indices) {
            val start = if (shown.isEmpty()) 0 else used + gap
            val pick = listOf(placeables[2 * i], placeables[2 * i + 1])
                .firstOrNull { start + it.width <= constraints.maxWidth } ?: continue
            shown += pick
            used = start + pick.width
        }
        val height = maxOf(constraints.minHeight, shown.maxOfOrNull { it.height } ?: 0)
        layout(constraints.maxWidth, height) {
            var x = 0
            shown.forEach { p -> p.placeRelative(x, 0); x += p.width + gap }
        }
    }
}

/** Abreviaturas de las etiquetas del canal para cuando no caben enteras. */
private val tagShortNames = mapOf(
    "PORTSDEAUTOR" to "PORTSDA",
    "DUALSCREEN" to "DUAL",
    "GAMECUBE" to "GC",
    "NINTENDODS" to "NDS",
    "PLAYSTATION2" to "PS2",
    "PLAY4" to "PS4",
    "SUPERNINTENDO" to "SNES",
    "SWITCH" to "NSW",
    "ARCADE" to "ARC",
)

/** "PORTSDEAUTOR" → "PORTSDA"; las que no están en la lista, cortadas a 6 letras si son largas. */
private fun shortTag(tag: String): String {
    tagShortNames[tag.uppercase()]?.let { return it }
    return if (tag.length > 7) tag.take(6) else tag
}

/** Etiqueta de sistema ("#N64"), con un color fijo para cada sistema. */
@Composable
fun SystemTag(tag: String, modifier: Modifier = Modifier) {
    PixelTag("#$tag", systemColor(tag), modifier)
}

fun systemColor(tag: String): Color {
    val colors = listOf(Px.blue, Px.pink, Px.orange, Px.lavender, Px.green, Px.yellow)
    return colors[Math.floorMod(tag.hashCode(), colors.size)]
}

/** Elegir sistema: todos o solo los juegos con una etiqueta. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SystemPickerDialog(vm: AppViewModel, systems: List<Pair<String, Int>>, total: Int) {
    val close = { vm.systemPickerOpen = false }
    PixelDialog("Sistema", onDismiss = close, wide = true, widthFraction = 0.8f) {
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            // Mostrar u ocultar los juegos ya instalados (se aplica junto con el sistema elegido).
            PixelButton(
                if (vm.hideInstalled) "Instalados: ocultos" else "Instalados: se ven",
                onClick = { vm.toggleHideInstalled() },
                color = if (vm.hideInstalled) Px.green else Px.navyDark,
                textColor = if (vm.hideInstalled) Px.black else Px.white,
                small = true,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelButton(
                    "Todos ($total)",
                    onClick = { vm.systemFilter = null; close() },
                    color = if (vm.systemFilter == null) Px.orange else Px.navyDark,
                    textColor = if (vm.systemFilter == null) Px.black else Px.white,
                    small = true,
                )
                if (vm.favorites.isNotEmpty()) {
                    PixelButton(
                        "★ Favoritos (${vm.favorites.size})",
                        onClick = { vm.systemFilter = FAVORITES_FILTER; close() },
                        color = if (vm.systemFilter == FAVORITES_FILTER) Px.orange else Px.yellow,
                        textColor = Px.black,
                        small = true,
                    )
                }
                systems.forEach { (tag, count) ->
                    PixelButton(
                        "#$tag ($count)",
                        onClick = { vm.systemFilter = tag; close() },
                        color = if (vm.systemFilter == tag) Px.orange else systemColor(tag),
                        textColor = Px.black,
                        small = true,
                    )
                }
            }
        }
    }
}

/** Etiqueta y color según el tipo de archivo. */
fun kindTag(name: String, kind: PackageKind): Pair<String, Color> = when (kind) {
    PackageKind.APK -> "APK" to Px.green
    PackageKind.APK_BUNDLE -> "XAPK" to Px.green
    PackageKind.OBB -> "OBB" to Px.pink
    PackageKind.OTHER -> "FILE" to Px.grey
    PackageKind.ARCHIVE -> when (FileNames.extension(FileNames.volumeOf(name).baseName)) {
        "7z" -> "7Z" to Px.orange
        "rar" -> "RAR" to Px.purple
        "zip" -> "ZIP" to Px.yellow
        else -> "ARC" to Px.orange
    }
}

/** Imagen de Telegram: se descarga con TDLib y se muestra con Coil. */
@Composable
fun TdImage(
    fileId: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    // Sin fondo mientras carga (p. ej. encima de la miniatura).
    placeholder: Boolean = true,
) {
    val context = LocalContext.current
    val path by produceState<String?>(null, fileId) {
        val graph = (context.applicationContext as TopPortsApp).graph
        value = runCatching { graph.telegram.downloadNow(fileId, track = false) }.getOrNull()
    }
    val current = path
    if (current != null) {
        // Aparece con un fundido corto en vez de saltar de golpe.
        AsyncImage(
            model = coil.request.ImageRequest.Builder(context).data(File(current)).crossfade(180).build(),
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else if (placeholder) {
        Box(modifier.background(Px.navyDark))
    }
}
