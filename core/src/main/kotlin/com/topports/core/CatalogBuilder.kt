package com.topports.core

/**
 * Agrupa los mensajes del canal en fichas de juego.
 *
 * En el canal cada juego empieza con una foto (la carátula, con la descripción) y le
 * siguen sus archivos. Reglas, recorriendo los mensajes del más antiguo al más nuevo:
 *  - **solo una foto empieza un juego nuevo**, y solo si la ficha en curso ya tiene
 *    archivos. Archivos (con o sin texto, aunque lleguen horas después), vídeos y textos
 *    sin foto siempre van con el juego anterior;
 *  - los mensajes del mismo álbum van juntos;
 *  - antes de los archivos, fotos y textos que llegan en menos de [SAME_POST_SECONDS]
 *    son más partes del mismo post ("Configuración del mando", "Mods"…) y se añaden a la
 *    ficha; tras un aviso suelto sin archivos, una foto más tardía empieza otro juego;
 *  - un texto suelto después de los archivos (avisos) no se añade a la descripción.
 * Las fichas sin archivos (avisos, encuestas…) se descartan, y también el post de la propia
 * app (el que lleva el APK TopPorts-x.y.z.apk); lo que llegue sin foto después de él vuelve al
 * juego anterior.
 */
object CatalogBuilder {

    /** Textos e imágenes seguidos sin archivos todavía: mismo post si llegan dentro de este margen. */
    const val SAME_POST_SECONDS = 30 * 60


    private class Draft(first: ChannelMessage) {
        val ids = mutableListOf<Long>()
        val texts = mutableListOf<String>()
        val photos = mutableListOf<PhotoRef>()
        val docs = mutableListOf<RemoteFile>()
        val videos = mutableListOf<VideoRef>()
        val firstId = first.id
        val date = first.date
        var lastDate = first.date
        var lastAlbumId = 0L
        /** Post de la propia app (foto + texto + TopPorts-x.y.z.apk): no es un juego. */
        var isAppPost = false
        /** Última vez que cambiaron los archivos: archivos añadidos después o reemplazados al editar. */
        var updated = first.date

        fun touch(m: ChannelMessage) {
            // Solo cuentan los archivos: corregir el texto (una errata) no es una actualización.
            if (m.document != null) updated = maxOf(updated, m.date, m.editDate)
        }

        fun add(m: ChannelMessage) {
            ids += m.id
            m.video?.let { videos += it }
            // El pie de un archivo ("Parte 2", "Datos") solo cuenta si aún no hay descripción.
            // El texto de un vídeo es su título y ya va en VideoRef.caption.
            if (m.video == null && m.text.isNotBlank() && (m.document == null || texts.isEmpty())) {
                texts += m.text.trim()
            }
            m.photo?.let { photos += it }
            m.document?.let { docs += it }
            lastDate = m.date
            lastAlbumId = m.albumId
            touch(m)
        }

        fun hasText() = texts.isNotEmpty()

        fun hasVolumeOf(file: RemoteFile): Boolean {
            val v = FileNames.volumeOf(file.name)
            if (v.style == FileNames.SplitStyle.NONE) return false
            return docs.any { FileNames.volumeOf(it.name).baseName.equals(v.baseName, ignoreCase = true) }
        }
    }

    fun build(messages: List<ChannelMessage>): List<Game> {
        val drafts = mutableListOf<Draft>()
        var current: Draft? = null
        for (m in messages.sortedBy { it.id }) {
            // APK de la propia tienda: el post en curso (foto y texto aún sin archivos) es el
            // anuncio de la app y no sale en la tienda. El APK nunca es un archivo de un juego.
            if (m.document?.let { SelfUpdate.versionOf(it.name) } != null) {
                current?.takeIf { it.docs.isEmpty() }?.isAppPost = true
                continue
            }
            // Después del post de la app, los archivos y vídeos sin foto vuelven al juego anterior.
            val appPost = current?.takeIf { it.isAppPost }
            if (appPost != null && m.photo == null) {
                val sameAlbum = m.albumId != 0L && m.albumId == appPost.lastAlbumId
                if (!sameAlbum && (m.document != null || m.video != null)) {
                    drafts.lastOrNull { !it.isAppPost && it.docs.isNotEmpty() }?.add(m)
                }
                continue
            }
            val cur = current
            val startsNew = when {
                cur == null -> true
                // Tras el post de la app, la siguiente foto siempre es otro juego (aunque llegue
                // enseguida): si no, los juegos subidos seguidos se pegarían al post y desaparecerían.
                cur.isAppPost -> true
                m.albumId != 0L && m.albumId == cur.lastAlbumId -> false
                // Sin foto no hay juego nuevo: archivos, vídeos y textos van con el anterior.
                m.photo == null -> false
                cur.docs.isNotEmpty() -> true
                else -> cur.hasText() && m.date - cur.lastDate > SAME_POST_SECONDS
            }
            // Avisos de texto tras los archivos: no forman parte de la descripción del juego.
            if (!startsNew && cur != null && cur.docs.isNotEmpty() &&
                m.photo == null && m.document == null && m.video == null
            ) {
                continue
            }
            if (startsNew) {
                current = Draft(m).also { drafts += it }
            }
            current!!.add(m)
        }
        return drafts
            .filter { it.docs.isNotEmpty() && !it.isAppPost }
            .map { it.toGame() }
            .sortedByDescending { it.id }
    }

    private fun Draft.toGame(): Game {
        val packages = groupPackages(docs)
        val allText = texts.joinToString("\n\n")
        val tags = tagsOf(allText)
        // Las etiquetas se muestran aparte: fuera del título y sin líneas que solo tengan etiquetas.
        val lines = allText.lines().map { it.trim() }
            .filterNot { it.isNotEmpty() && stripTags(it).isEmpty() }
        val titleIndex = lines.indexOfFirst { cleanTitle(stripTags(it)).isNotEmpty() }
        val title = if (titleIndex >= 0) cleanTitle(stripTags(lines[titleIndex])).take(80)
        else packages.first().name.substringBeforeLast('.')
        val description = if (titleIndex >= 0) {
            lines.drop(titleIndex + 1).joinToString("\n").trim()
        } else ""
        return Game(
            id = firstId,
            title = title,
            description = description,
            date = date,
            images = photos.toList(),
            packages = packages,
            messageIds = ids.toList(),
            videos = videos.toList(),
            tags = tags,
            updated = updated,
        )
    }

    private val tagPattern = Regex("""(?<![\p{L}\p{N}_&/])#([\p{L}\p{N}_]*\p{L}[\p{L}\p{N}_]*)""")

    /** Etiquetas de sistema del post ("#N64 #X360" → N64, X360), sin repetir. */
    fun tagsOf(text: String): List<String> =
        tagPattern.findAll(text).map { it.groupValues[1].uppercase() }.distinct().toList()

    /** Quita las etiquetas de una línea. */
    fun stripTags(line: String): String =
        line.replace(tagPattern, "").replace(Regex("""\s{2,}"""), " ").trim()

    fun groupPackages(docs: List<RemoteFile>): List<GamePackage> {
        val groups = LinkedHashMap<String, MutableList<RemoteFile>>()
        for (doc in docs) {
            val base = FileNames.volumeOf(doc.name).baseName.lowercase()
            groups.getOrPut(base) { mutableListOf() } += doc
        }
        return groups.values.map { files ->
            val sorted = FileNames.sortVolumes(files.distinctBy { it.id }) { it.name }
            val first = FileNames.volumeOf(sorted.first().name)
            GamePackage(
                name = first.baseName,
                kind = FileNames.kindOf(first.baseName, first.style),
                parts = sorted,
            )
        }
    }

    private val rootHint = Regex("""ra[ií]z|memoria interna|almacenamiento interno|internal storage""", RegexOption.IGNORE_CASE)

    /** Verbos de los pasos que dicen dónde van los datos ("Descomprime…", "Copia…", "Extrae…"). */
    private val placeVerb = Regex(
        """(?iu)(?<![\p{L}])(descomprim\p{L}*|extra(?:e|er|iga|igan|ed|ído|ida)\b|copi[ae]\p{L}*|mueve\p{L}*|mover|pega\p{L}*|coloca\p{L}*|unzip|extract)""",
    )

    /** Una ruta con al menos una "/": "/TopPorts/DKC", "TopPorts/MetroidDread", "/Ports". */
    private val pathToken = Regex("""(?<![\p{L}\p{N}_.:/-])(/[\p{L}\p{N}_.-]+(?:/[\p{L}\p{N}_.-]+)*|[\p{L}\p{N}_.-]+(?:/[\p{L}\p{N}_.-]+)+)/?""")

    /** Prefijos con los que algunos posts escriben la raíz de la memoria interna. */
    private val rootPrefixes = listOf("storage/emulated/0/", "sdcard/", "internal storage/", "almacenamiento interno/")

    /** Dónde piden las instrucciones poner los datos: una carpeta, la raíz o nada. */
    sealed interface InstallTarget {
        data object Root : InstallTarget
        /** Ruta desde la raíz de la memoria interna, sin "/" al principio ("TopPorts/DKC"). */
        data class Folder(val path: String) : InstallTarget
    }

    /**
     * Lee de las instrucciones dónde van los datos: "Descomprime los datos en /TopPorts/DKC" →
     * carpeta "TopPorts/DKC"; "descomprimir en la raíz de la memoria interna" → raíz. Solo mira
     * las frases con un verbo de colocar (descomprimir, copiar, extraer…): "da permiso para leer la
     * memoria interna" no cuenta. Si el paso parte la ruta en la línea siguiente, la busca ahí.
     */
    fun installTarget(description: String): InstallTarget? {
        val lines = description.lines()
        for ((i, line) in lines.withIndex()) {
            val verb = placeVerb.find(line) ?: continue
            var rest = line.substring(verb.range.last + 1)
            if (folderIn(rest) == null && !rootHint.containsMatchIn(rest)) rest += " " + lines.getOrElse(i + 1) { "" }
            folderIn(rest)?.let { return InstallTarget.Folder(it) }
            if (rootHint.containsMatchIn(rest)) return InstallTarget.Root
        }
        return null
    }

    /** La primera ruta de [text] que sirve como carpeta de datos (sin enlaces ni Android/…). */
    private fun folderIn(text: String): String? = pathToken.findAll(text).map { it.groupValues[1] }.firstNotNullOfOrNull { raw ->
        if ("http" in raw.lowercase() || raw.substringBefore('/').contains('.')) return@firstNotNullOfOrNull null
        var path = raw.trim('/')
        rootPrefixes.forEach { prefix -> if (path.lowercase().startsWith(prefix)) path = path.substring(prefix.length) }
        // Android/obb y Android/data los coloca la app sola al extraer.
        path.takeIf { it.isNotEmpty() && !it.lowercase().startsWith("android/") && it.lowercase() != "android" }
    }

    /**
     * ¿Las instrucciones piden descomprimir en la raíz de la memoria interna?
     * ("descomprimir el archivo comprimido en la raiz de la memoria interna")
     */
    fun wantsStorageRoot(description: String): Boolean = installTarget(description) == InstallTarget.Root

    private val ramWord = Regex("""(?iu)\bRAM\b""")
    private val gbAmount = Regex("""(?iu)(\d{1,2}(?:[.,]\d)?)\s*GB\b""")

    /**
     * RAM que piden los requisitos, en GB ("📱 Requisitos: 6 GB de RAM", "RAM: 8GB"). Solo mira las
     * líneas que dicen RAM y, si hay varias cantidades ("10 GB libres, 6 GB de RAM"), la más
     * cercana a la palabra. Null si no lo dice.
     */
    fun requiredRamGb(description: String): Double? {
        for (line in description.lines()) {
            val ram = ramWord.find(line) ?: continue
            val best = gbAmount.findAll(line).minByOrNull { m ->
                if (m.range.first > ram.range.last) m.range.first - ram.range.last else ram.range.first - m.range.last
            } ?: continue
            val gb = best.groupValues[1].replace(',', '.').toDoubleOrNull() ?: continue
            if (gb in 1.0..32.0) return gb
        }
        return null
    }

    /** Quita marcas de formato y adornos típicos del título ("**Juego**", "🎮 Juego"). */
    fun cleanTitle(line: String): String =
        line.replace(Regex("""[*_`~#>|]"""), "")
            .replace(Regex("""^[^\p{L}\p{N}]+"""), "")
            .trim()
}
