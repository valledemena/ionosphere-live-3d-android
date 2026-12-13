package com.valledemena.ionosphere.core

/**
 * Modelo puro del menu lateral del HUD (paridad F8 con el desktop).
 *
 * Sin imports de Android ni de OpenGL: la UI solo consume este catalogo.
 * Cada entrada tiene un id estable (nunca cambia aunque cambie la etiqueta),
 * una etiqueta visible y un grupo. Los ids siguen el patron
 * `dominio.elemento` (p. ej. `layer.aurora`).
 *
 * El catalogo incluye los interruptores actuales de `HudStore` (aurora,
 * magnetosfera, viento solar, ruta HF, satelites, WSPR, grade, paneles de
 * Parker/Voyager/Geospace/Solar imagery) y los toggles base del globo
 * (Tierra, atmosfera, estrellas, terminador, TEC, cortina, volumen,
 * iso-bandas). Es un catalogo declarado: no crea ni altera ningun flag.
 */
object MenuGroup {

    /** Grupos del menu lateral, en el orden en que se muestran. */
    enum class Group { GLOBE, LAYERS, SPACE_WEATHER, RADIO, PANELS, POST, DEBUG }

    /** Entrada del menu: id estable, etiqueta visible y grupo. */
    data class Entry(val id: String, val label: String, val group: Group)

    /** Catalogo completo, agrupado por [Group] en el orden de declaracion. */
    val entries: List<Entry> = listOf(
        // ---- Globo: toggles base ----
        Entry("globe.earth", "Tierra", Group.GLOBE),
        Entry("globe.atmosphere", "Atmosfera", Group.GLOBE),
        Entry("globe.stars", "Estrellas", Group.GLOBE),
        Entry("globe.terminator", "Terminador", Group.GLOBE),
        // ---- Capas 3D ----
        Entry("layer.aurora", "Aurora", Group.LAYERS),
        Entry("layer.magnetosphere", "Magnetosfera", Group.LAYERS),
        Entry("layer.solar_wind", "Viento solar", Group.LAYERS),
        Entry("layer.satellites", "Satelites", Group.LAYERS),
        Entry("layer.tec", "TEC", Group.LAYERS),
        Entry("layer.curtain", "Cortina", Group.LAYERS),
        Entry("layer.volume", "Volumen", Group.LAYERS),
        Entry("layer.iso_bands", "Iso-bandas", Group.LAYERS),
        // ---- Meteo espacial ----
        Entry("sw.geospace", "Geospace", Group.SPACE_WEATHER),
        Entry("sw.solar_imagery", "Solar imagery", Group.SPACE_WEATHER),
        // ---- Radio ----
        Entry("radio.hf", "Ruta HF", Group.RADIO),
        Entry("radio.wspr", "WSPR", Group.RADIO),
        // ---- Paneles ----
        Entry("panel.parker", "Parker", Group.PANELS),
        Entry("panel.voyager", "Voyager", Group.PANELS),
        // ---- Post-proceso ----
        Entry("post.grade", "Grade", Group.POST),
        // ---- Debug ----
        Entry("debug.fps", "FPS", Group.DEBUG),
    )

    /**
     * Entradas agrupadas: un par por cada [Group] en orden de declaracion,
     * con su lista (vacia si el grupo no tiene entradas). La concatenacion de
     * las listas reproduce [entries] salvo por el reagrupado.
     */
    fun byGroup(): List<Pair<Group, List<Entry>>> =
        Group.entries.map { g -> g to entries.filter { it.group == g } }

    /** Titulo visible del grupo. */
    fun title(g: Group): String = when (g) {
        Group.GLOBE -> "Globo"
        Group.LAYERS -> "Capas"
        Group.SPACE_WEATHER -> "Meteo espacial"
        Group.RADIO -> "Radio"
        Group.PANELS -> "Paneles"
        Group.POST -> "Post-proceso"
        Group.DEBUG -> "Debug"
    }

    /** Entrada por id exacto (case-sensitive); null si no existe. */
    fun find(id: String): Entry? = entries.firstOrNull { it.id == id }
}
