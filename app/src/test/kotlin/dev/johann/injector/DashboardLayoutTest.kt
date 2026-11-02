package dev.johann.injector

import dev.johann.injector.ui.dashboard.DashboardLayout
import dev.johann.injector.ui.dashboard.TileConfig
import dev.johann.injector.ui.dashboard.TileStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardLayoutTest {
    private val order = { keys: Collection<String> -> keys.sorted() }

    @Test fun `round trip and defaults`() {
        val tiles = listOf(TileConfig("rpm", TileStyle.GAUGE), TileConfig("coolant", TileStyle.NUMBER, hidden = true))
        assertEquals("rpm:GAUGE,coolant:NUMBER:hidden", DashboardLayout.serialize(tiles))
        assertEquals(tiles, DashboardLayout.parse("rpm:GAUGE,coolant:NUMBER:hidden"))
        assertEquals(listOf(TileConfig("speed", TileStyle.GAUGE), TileConfig("maf", TileStyle.GRAPH)), DashboardLayout.parse("speed,maf:BOGUS"))
        assertEquals(emptyList<TileConfig>(), DashboardLayout.parse(null))
    }

    @Test fun `resolve keeps saved order, appends new keys, skips absent ones`() {
        val saved = DashboardLayout.parse("maf:NUMBER,fuel_rate:GRAPH,rpm:GAUGE")
        val resolved = DashboardLayout.resolve(saved, listOf("rpm", "maf", "speed", "coolant"), order)
        assertEquals(listOf("maf", "rpm", "coolant", "speed"), resolved.map { it.key })
        assertEquals(TileStyle.NUMBER, resolved.first().style)
    }

    @Test fun `move steps over hidden tiles, which keep their slot`() {
        val tiles = DashboardLayout.parse("a:GRAPH,b:GRAPH:hidden,c:GRAPH,d:GRAPH")
        assertEquals("c:GRAPH,b:GRAPH:hidden,a:GRAPH,d:GRAPH", DashboardLayout.serialize(DashboardLayout.move(tiles, "a", 1)))
        assertEquals(tiles, DashboardLayout.move(tiles, "a", -1)) // already first
    }

    @Test fun `style cycles and merge keeps keys this car lacks`() {
        val tiles = DashboardLayout.parse("rpm:GRAPH")
        // number → gauge → graph → number
        assertEquals(TileStyle.NUMBER, DashboardLayout.cycleStyle(tiles, "rpm").single().style)
        assertEquals(TileStyle.GAUGE, DashboardLayout.cycleStyle(DashboardLayout.cycleStyle(tiles, "rpm"), "rpm").single().style)
        val saved = DashboardLayout.parse("fuel_rate:GAUGE,rpm:GRAPH")
        val merged = DashboardLayout.merge(saved, listOf(TileConfig("rpm", TileStyle.GAUGE)))
        assertEquals("rpm:GAUGE,fuel_rate:GAUGE", DashboardLayout.serialize(merged))
    }
}
