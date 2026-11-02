package dev.johann.injector.ui.dashboard

enum class TileStyle { NUMBER, GAUGE, GRAPH }

data class TileConfig(val key: String, val style: TileStyle, val hidden: Boolean = false)

/**
 * Tile order, style and visibility, saved as `rpm:GAUGE,speed:NUMBER,coolant:GRAPH:hidden`.
 * Only keys the ECU actually delivers are shown; new ones join the end with a default style.
 */
object DashboardLayout {
    private val DEFAULT_GAUGES = setOf("rpm", "speed")

    fun defaultStyle(key: String) = if (key in DEFAULT_GAUGES) TileStyle.GAUGE else TileStyle.GRAPH

    fun parse(saved: String?): List<TileConfig> =
        saved.orEmpty().split(",").mapNotNull { entry ->
            val parts = entry.split(":")
            val key = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val style = parts.getOrNull(1)?.let { runCatching { TileStyle.valueOf(it) }.getOrNull() } ?: defaultStyle(key)
            TileConfig(key, style, parts.getOrNull(2) == "hidden")
        }.distinctBy { it.key }

    fun serialize(tiles: List<TileConfig>): String =
        tiles.joinToString(",") { t -> "${t.key}:${t.style.name}" + if (t.hidden) ":hidden" else "" }

    /**
     * Saved tiles for the [available] keys, in saved order; available keys not saved yet come
     * after, in [defaultOrder]. Saved keys the ECU doesn't deliver are kept in the saved string
     * (another car or adapter may have them) but not returned.
     */
    fun resolve(saved: List<TileConfig>, available: Collection<String>, defaultOrder: (Collection<String>) -> List<String>): List<TileConfig> {
        val known = saved.filter { it.key in available }
        val missing = defaultOrder(available.filter { k -> saved.none { it.key == k } }).map { TileConfig(it, defaultStyle(it)) }
        return known + missing
    }

    /** Moves [key] one place among the visible tiles; hidden ones keep their slots. */
    fun move(tiles: List<TileConfig>, key: String, delta: Int): List<TileConfig> {
        val visible = tiles.filterNot { it.hidden }
        val i = visible.indexOfFirst { it.key == key }
        val j = i + delta
        if (i < 0 || j !in visible.indices) return tiles
        val swapped = visible.toMutableList().apply { add(j, removeAt(i)) }
        var v = 0
        return tiles.map { if (it.hidden) it else swapped[v++] }
    }

    fun cycleStyle(tiles: List<TileConfig>, key: String): List<TileConfig> =
        tiles.map { if (it.key == key) it.copy(style = TileStyle.entries[(it.style.ordinal + 1) % TileStyle.entries.size]) else it }

    fun setHidden(tiles: List<TileConfig>, key: String, hidden: Boolean): List<TileConfig> =
        tiles.map { if (it.key == key) it.copy(hidden = hidden) else it }

    /** Writes [visibleChanges] back into the full saved list, keeping entries for absent keys. */
    fun merge(saved: List<TileConfig>, updated: List<TileConfig>): List<TileConfig> {
        val updatedKeys = updated.map { it.key }.toSet()
        return updated + saved.filter { it.key !in updatedKeys }
    }
}
