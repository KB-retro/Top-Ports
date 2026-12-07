package com.topports.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogBuilderTest {

    private fun photo(id: Int) = PhotoRef(id, id + 1000)
    private fun doc(id: Int, name: String, size: Long = 100) = RemoteFile(id, name, size)

    @Test
    fun photoWithCaptionFollowedByFiles() {
        val games = CatalogBuilder.build(
            listOf(
                ChannelMessage(1, 1000, text = "**🎮 Max Payne Port**\nPort para Android\nRequiere 3GB", photo = photo(1)),
                ChannelMessage(2, 1010, document = doc(10, "MaxPayne.7z.001", 2_000)),
                ChannelMessage(3, 1020, text = "Parte 2", document = doc(11, "MaxPayne.7z.002", 1_000)),
                ChannelMessage(4, 5000, text = "Half-Life port", photo = photo(2)),
                ChannelMessage(5, 5010, document = doc(12, "HalfLife.apk")),
            ),
        )
        assertEquals(2, games.size)
        val hl = games[0]
        val mp = games[1]
        assertEquals("Half-Life port", hl.title)
        assertEquals("Max Payne Port", mp.title)
        assertEquals("Port para Android\nRequiere 3GB", mp.description)
        assertEquals(1, mp.packages.size)
        assertEquals(PackageKind.ARCHIVE, mp.packages[0].kind)
        assertEquals(listOf(10, 11), mp.packages[0].parts.map { it.id })
        assertEquals(3_000L, mp.size)
        assertEquals(PackageKind.APK, hl.packages[0].kind)
    }

    /** Posts reales del canal: foto con descripción + álbum de archivos o archivos sueltos. */
    @Test
    fun realChannelPosts() {
        val mb = 1024L * 1024
        val games = CatalogBuilder.build(
            listOf(
                ChannelMessage(
                    10, 1000,
                    text = "Super Mario Sunshine\n\nControles:\nFísicos y táctiles.\n\nIdioma:\nMulti- Castellano 🇪🇸",
                    photo = photo(1),
                ),
                ChannelMessage(11, 1000, document = doc(20, "Mareshine-2.0.0.apk", 12 * mb)),
                ChannelMessage(12, 1001, document = doc(21, "Super Mario Sunshine (USA).iso", 1392 * mb)),
                ChannelMessage(13, 1001, document = doc(22, "Super Mario Sunshine (Europe).iso", 1392 * mb)),
                ChannelMessage(
                    20, 9000,
                    text = "Dynasty Warriors 5\n\nInstalar apk, descomprimir el archivo comprimido en la raiz de la memoria interna, y abrir la aplicación.",
                    photo = photo(2),
                ),
                ChannelMessage(21, 9001, albumId = 99, document = doc(30, "DW5-Android-v1.5.apk", 19 * mb)),
                ChannelMessage(22, 9001, albumId = 99, document = doc(31, "DW5.zip.001", 3900 * mb)),
                ChannelMessage(23, 9001, albumId = 99, document = doc(32, "DW5.zip.002", 383 * mb)),
            ),
        )
        assertEquals(listOf("Dynasty Warriors 5", "Super Mario Sunshine"), games.map { it.title })

        val dw5 = games[0]
        assertEquals(listOf(PackageKind.APK, PackageKind.ARCHIVE), dw5.packages.map { it.kind })
        assertEquals("DW5.zip", dw5.packages[1].name)
        assertEquals(listOf(31, 32), dw5.packages[1].parts.map { it.id })
        assertTrue(CatalogBuilder.wantsStorageRoot(dw5.description))

        val mario = games[1]
        assertEquals(listOf(PackageKind.APK, PackageKind.OTHER, PackageKind.OTHER), mario.packages.map { it.kind })
        assertEquals(false, CatalogBuilder.wantsStorageRoot(mario.description))
    }

    /** Post con vídeo de configuración entre la descripción y los archivos (Mortal Kombat 9). */
    @Test
    fun installVideoDoesNotStartNewGame() {
        val games = CatalogBuilder.build(
            listOf(
                ChannelMessage(1, 1000, text = "Mortal Kombat Komplete Edition\n\nIdioma:\nMulti - Castellano", photo = photo(1)),
                ChannelMessage(
                    2, 1000, text = "Configuración y rendimiento",
                    video = VideoRef(fileId = 50, thumbFileId = 51, durationSeconds = 260, caption = "Configuración y rendimiento"),
                ),
                ChannelMessage(3, 1001, document = doc(60, "MK9Recomp-snapdragon.apk")),
                ChannelMessage(4, 1001, document = doc(61, "MK9Recomp-mali.apk")),
            ),
        )
        val mk = games.single()
        assertEquals("Mortal Kombat Komplete Edition", mk.title)
        assertEquals("Idioma:\nMulti - Castellano", mk.description)
        assertEquals(2, mk.packages.size)
        assertEquals(listOf("Configuración y rendimiento"), mk.videos.map { it.caption })
    }

    /** Post con secciones de configuración del mando y mods antes de los archivos. */
    @Test
    fun controllerAndModsSectionsStayInSameGame() {
        val games = CatalogBuilder.build(
            listOf(
                ChannelMessage(1, 1000, text = "GTA San Andreas Definitive\n\nPort nativo", photo = photo(1)),
                ChannelMessage(2, 1060, text = "Configuración del mando:\nA saltar, B correr", photo = photo(2)),
                ChannelMessage(3, 1120, text = "Mods incluidos:\n- Texturas HD"),
                ChannelMessage(4, 1180, document = doc(70, "GTASA.apk")),
                ChannelMessage(5, 1181, document = doc(71, "GTASA-data.zip")),
                // Otro juego después: sí es una ficha nueva.
                ChannelMessage(6, 1300, text = "Bully", photo = photo(3)),
                ChannelMessage(7, 1310, document = doc(72, "Bully.apk")),
            ),
        )
        assertEquals(listOf("Bully", "GTA San Andreas Definitive"), games.map { it.title })
        val gta = games[1]
        assertEquals(2, gta.images.size)
        assertEquals(2, gta.packages.size)
        assertTrue(gta.description.contains("Configuración del mando"))
        assertTrue(gta.description.contains("Mods incluidos"))
    }

    /** Sin foto no hay juego nuevo: archivos sueltos, con texto o muy posteriores van con el anterior. */
    @Test
    fun filesWithoutPhotoStayWithPreviousGame() {
        val games = CatalogBuilder.build(
            listOf(
                ChannelMessage(1, 1000, text = "Resident Evil 4\n\nPort", photo = photo(1)),
                ChannelMessage(2, 1010, document = doc(80, "RE4.apk")),
                ChannelMessage(3, 1020, text = "Datos del juego", document = doc(81, "RE4-data.7z")),
                ChannelMessage(4, 1030, text = "Recordad dar like"),
                // Horas después, un parche sin foto: sigue siendo de Resident Evil 4.
                ChannelMessage(5, 90_000, text = "Parche 1.1", document = doc(82, "RE4-patch.zip")),
                ChannelMessage(6, 95_000, text = "Silent Hill 2", photo = photo(2)),
                ChannelMessage(7, 95_010, document = doc(83, "SH2.apk")),
            ),
        )
        assertEquals(listOf("Silent Hill 2", "Resident Evil 4"), games.map { it.title })
        val re4 = games[1]
        assertEquals(listOf("RE4.apk", "RE4-data.7z", "RE4-patch.zip"), re4.packages.map { it.name })
        assertEquals("Port", re4.description)
    }

    @Test
    fun albumStaysTogether() {
        val games = CatalogBuilder.build(
            listOf(
                ChannelMessage(1, 100, albumId = 7, text = "Juego", photo = photo(1)),
                ChannelMessage(2, 100, albumId = 7, photo = photo(2)),
                ChannelMessage(3, 100, albumId = 7, text = "otro texto", photo = photo(3)),
                ChannelMessage(4, 110, document = doc(9, "juego.apk")),
            ),
        )
        assertEquals(1, games.size)
        assertEquals(3, games[0].images.size)
    }

    @Test
    fun postsWithoutFilesAreDropped() {
        val games = CatalogBuilder.build(
            listOf(
                ChannelMessage(1, 100, text = "Bienvenidos al canal"),
                ChannelMessage(2, 100_000, text = "Juego A", photo = photo(1)),
                ChannelMessage(3, 100_010, document = doc(5, "a.apk")),
                ChannelMessage(4, 200_000, text = "Mañana más ports"),
            ),
        )
        assertEquals(listOf("Juego A"), games.map { it.title })
    }

    @Test
    fun hashtagsBecomeTagsAndLeaveTheTitle() {
        val games = CatalogBuilder.build(
            listOf(
                ChannelMessage(1, 100, text = "#N64\nMario 64 Port #n64 #Port\nRequiere https://x.com/a#b", photo = photo(1)),
                ChannelMessage(2, 110, document = doc(5, "mario.apk")),
                ChannelMessage(3, 200, text = "Halo 3 #X360", photo = photo(2)),
                ChannelMessage(4, 210, document = doc(6, "halo.apk")),
            ),
        )
        val (halo, mario) = games
        assertEquals("Mario 64 Port", mario.title)
        assertEquals(listOf("N64", "PORT"), mario.tags)
        assertEquals("Requiere https://x.com/a#b", mario.description)
        assertEquals("Halo 3", halo.title)
        assertEquals(listOf("X360"), halo.tags)
    }

    @Test
    fun updatedOnlyCountsFileChanges() {
        val day = 86_400
        val games = CatalogBuilder.build(
            listOf(
                // Errata corregida en el texto: no es una actualización.
                ChannelMessage(1, 100, text = "Juego A", photo = photo(1), editDate = 9 * day),
                ChannelMessage(2, 110, document = doc(5, "a-v1.apk")),
                ChannelMessage(3, 200, text = "Juego B", photo = photo(2)),
                // APK reemplazado editando el mensaje.
                ChannelMessage(4, 210, document = doc(6, "b.apk"), editDate = 5 * day),
                // Parche subido días después.
                ChannelMessage(5, 7 * day, document = doc(7, "b-parche.zip")),
                // Aviso de texto: tampoco cuenta.
                ChannelMessage(6, 8 * day, text = "Actualizado a v1.1"),
            ),
        )
        val (b, a) = games
        assertEquals(110, a.updated)
        assertEquals(7 * day, b.updated)
    }

    @Test
    fun fileOnlyPostUsesFileNameAsTitle() {
        val games = CatalogBuilder.build(listOf(ChannelMessage(1, 100, document = doc(1, "Doom 3.zip"))))
        assertEquals("Doom 3", games.single().title)
    }

    @Test
    fun separatesApkAndDataPackages() {
        val pkgs = CatalogBuilder.groupPackages(
            listOf(doc(1, "Juego.apk"), doc(2, "Datos.part2.rar"), doc(3, "Datos.part1.rar")),
        )
        assertEquals(2, pkgs.size)
        assertEquals(PackageKind.APK, pkgs[0].kind)
        assertEquals(listOf(3, 2), pkgs[1].parts.map { it.id })
        assertTrue(pkgs[1].isMultiPart)
    }

    /** La RAM de los requisitos, con distintas formas de escribirla. */
    @Test
    fun requiredRamFromRequirements() {
        assertEquals(6.0, CatalogBuilder.requiredRamGb("🎮 Juego\n📱 Requisitos: 6 GB de RAM\n⚙️ Instalación"))
        assertEquals(8.0, CatalogBuilder.requiredRamGb("RAM: 8GB"))
        assertEquals(4.0, CatalogBuilder.requiredRamGb("Requisitos: 12 GB libres, 4GB RAM"))
        assertEquals(3.5, CatalogBuilder.requiredRamGb("Mínimo 3,5 gb de ram"))
        assertEquals(null, CatalogBuilder.requiredRamGb("Ocupa 10 GB\nSin requisitos"))
        assertEquals(null, CatalogBuilder.requiredRamGb("Usa la memoria RAMIFICADA 4 GB"))
    }

    /** Dónde piden las instrucciones los datos: carpeta, raíz o nada. */
    @Test
    fun installTargetFromInstructions() {
        val metroid = "⚙️ Instalación:\n1. Instala el APK.\n2. Descomprime los datos en /TopPorts/MetroidDread\n" +
            "3. Abre el juego y da permiso para leer la memoria interna."
        assertEquals(CatalogBuilder.InstallTarget.Folder("TopPorts/MetroidDread"), CatalogBuilder.installTarget(metroid))
        assertEquals(false, CatalogBuilder.wantsStorageRoot(metroid))

        // Sin "/" delante y con la ruta en la línea siguiente.
        val split = "2. Descomprime los datos en\nTopPorts/DKC\n3. Juega."
        assertEquals(CatalogBuilder.InstallTarget.Folder("TopPorts/DKC"), CatalogBuilder.installTarget(split))

        // /sdcard/ es la raíz de la memoria interna.
        assertEquals(
            CatalogBuilder.InstallTarget.Folder("Ports/Juego"),
            CatalogBuilder.installTarget("Copia la carpeta en /sdcard/Ports/Juego"),
        )

        val root = "Instalar apk, descomprimir el archivo comprimido en la raiz de la memoria interna, y abrir la aplicación."
        assertEquals(CatalogBuilder.InstallTarget.Root, CatalogBuilder.installTarget(root))

        // "memoria interna" sin verbo de colocar no es la raíz.
        assertEquals(null, CatalogBuilder.installTarget("1. Instala el APK.\n2. Da permiso para leer la memoria interna."))
        // Android/obb lo hace la app sola; los enlaces no son rutas.
        assertEquals(null, CatalogBuilder.installTarget("Copia el OBB en Android/obb/com.juego"))
        assertEquals(null, CatalogBuilder.installTarget("Descarga y extrae desde https://t.me/canal/12"))
    }
}
