@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import folio.*
import java.io.File
import kotlin.test.*

class MapTest {
    @Test
    fun geodesyAndPins() {
        val p = MapPoint.at(89.638, 27.472)
        assertEquals("27.47200, 89.63800", p.coordinates())
        assertEquals(0.0, p.distanceTo(p), 0.00001)
        assertEquals(111195.0, MapPoint.at(0.0, 0.0).distanceTo(MapPoint.at(1.0, 0.0)), 1.0)
        assertEquals(222390.0, MapPoint.at(-179.0, 0.0).distanceTo(MapPoint.at(179.0, 0.0)), 1.0)
        var data: String? = null
        val fake =
            object : Platform by Desktop {
                override fun read(key: String) = data

                override fun write(key: String, value: String) {
                    data = value
                }
            }
        val pin = MapStop(p, 15.0, "Thimphu")
        assertTrue(SavedPins.read(fake).isEmpty())
        SavedPins.update(fake, pin, false)
        assertEquals(pin, SavedPins.read(fake).single())
        SavedPins.update(fake, pin.copy(title = "Market"), false)
        assertEquals("Market", SavedPins.read(fake).single().title)
        assertTrue(SavedPins.update(fake, pin, true).isEmpty())
    }

    @Test
    fun projectionAndLimits() {
        assertEquals(MapPoint(.5, .5), MapPoint.at(0.0, 0.0))
        assertFails { MapPoint.at(190.0, 0.0) }
        assertFails { VectorTile.decode(byteArrayOf(26, 12, 0)) }
        assertFails { VectorTile.decode(ByteArray(12) { -1 }) }
        val box = MapRegion(MapPoint(.25, .25), MapPoint(.75, .75), 14, null)
        assertEquals(box.se, box.center(MapPoint(1.0, 1.0)))
        assertTrue(box.fit(800f, 500f) > box.fit(300f, 400f))
    }

    @Test
    fun bhutan() {
        val file = File("../build/map18.zim")
        org.junit.Assume.assumeTrue(file.exists())
        ImageComposeScene(width = 1, height = 1, density = Density(1f)) {}.close()
        val region =
            LocalZim(file).use { zim ->
                val r = requireNotNull(zim.mapRegion(zim.canonical("")))
                assertTrue(zim.describe().info.endsWith("Offline map"))
                assertEquals(14, r.max)
                assertTrue("Thimphu Dzongkhag" in zim.mapPlaces("thim"))
                val town = zim.mapStop("Baksa")
                assertEquals(town, zim.mapRegion("search/Baksa")?.stop)
                assertEquals(8.0, town.zoom)
                for (z in 7..14) {
                    val scale = 1 shl z
                    val p = MapPoint.at(89.638, 27.472)
                    val tile = zim.tile(TileKey(z, (p.x * scale).toInt(), (p.y * scale).toInt()))
                    assertTrue(tile.points > 20)
                    if (z == 14) assertTrue(tile.paths.containsKey(Ink.BUILDING))
                }
                r
            }
        val scene =
            ImageComposeScene(width = 980, height = 620, density = Density(1f)) {
                MapViewer(region) { LocalZim(file) }
            }
        try {
            repeat(30) {
                scene.render().use {
                    if (it.width == 980 && it.height == 620 && it.encodeToData()!!.size > 45000) {
                        File("build/map18.png").writeBytes(it.encodeToData()!!.bytes)
                        return
                    }
                }
                Thread.sleep(120)
            }
            fail("Map did not render")
        } finally {
            scene.close()
        }
    }
}
