package folio

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType

// Read only the wire types and fields used by Mapbox Vector Tiles. Submessages
// are bounded slices of the original buffer, including when skipping unknown fields.
private class Wire(val bytes: ByteArray, var pos: Int = 0, val end: Int = bytes.size) {
    fun more() = pos < end

    fun number(): Int {
        var value = 0L
        for (shift in 0..63 step 7) {
            require(more())
            val b = bytes[pos++].toInt() and 255
            if (shift == 63) require(b <= 1)
            value = value or ((b and 127).toLong() shl shift)
            if (b < 128) return value.toInt()
        }
        error("Invalid varint")
    }

    fun part(): Wire {
        val size = number()
        require(size in 0..end - pos)
        val start = pos
        pos += size
        return Wire(bytes, start, pos)
    }

    fun string(): String {
        val data = part()
        return bytes.decodeToString(data.pos, minOf(data.pos + 256, data.end))
    }

    fun skip(tag: Int) {
        when (tag and 7) {
            0 -> number()
            1 -> pos += 8
            2 -> part()
            5 -> pos += 4
            else -> error("Unsupported field")
        }
        require(pos <= end)
    }

    fun delta(): Int {
        val n = number()
        return (n ushr 1) xor -(n and 1)
    }
}

internal enum class Ink {
    GREEN,
    URBAN,
    PARK,
    WATER,
    BUILDING,
    RIVER,
    BORDER,
    TRAIL,
    STREET,
    ROAD,
    HIGHWAY,
}

internal data class PlaceLabel(val name: String, val x: Float, val y: Float, val priority: Int)

internal class VectorTile {
    val paths = sortedMapOf<Ink, Path>()
    val labels = mutableListOf<PlaceLabel>()
    var points = 0
    private var features = 0

    private fun layer(data: Wire) {
        val rows = ArrayList<Wire>()
        val keys = ArrayList<String>()
        val values = ArrayList<String>()
        var layer = ""
        var extent = 4096
        while (data.more()) {
            when (val field = data.number()) {
                10 -> layer = data.string()
                18 -> {
                    require(++features <= 32000)
                    rows += data.part()
                }
                26 -> {
                    require(keys.size < 4096)
                    keys += data.string()
                }
                34 -> {
                    require(values.size < 32000)
                    val v = data.part()
                    values += if (v.more() && v.number() == 10) v.string() else ""
                }
                40 -> extent = data.number()
                else -> data.skip(field)
            }
        }
        require(extent in 1..65536)
        if (layer !in layers) return
        for (row in rows) {
            var type = 0
            var geom: Wire? = null
            var kind = ""
            var name = ""
            var english = ""
            while (row.more()) {
                when (val field = row.number()) {
                    18 -> {
                        val tags = row.part()
                        while (tags.more()) {
                            val key = keys[tags.number()]
                            val value = values[tags.number()]
                            when (key) {
                                "class" -> kind = value
                                "name" -> name = value
                                "name:en",
                                "name_en" -> english = value
                            }
                        }
                    }
                    24 -> type = row.number()
                    34 -> geom = row.part()
                    else -> row.skip(field)
                }
            }
            val g = geom ?: continue
            val ink =
                when (layer) {
                    "landcover" -> Ink.GREEN
                    "landuse" -> if (kind in urban) Ink.URBAN else Ink.GREEN
                    "park" -> Ink.PARK
                    "water" -> Ink.WATER
                    "building" -> Ink.BUILDING
                    "waterway" -> Ink.RIVER
                    "boundary" -> Ink.BORDER
                    "transportation" ->
                        when (kind) {
                            "motorway",
                            "trunk",
                            "primary" -> Ink.HIGHWAY
                            "secondary",
                            "tertiary" -> Ink.ROAD
                            "path",
                            "track",
                            "rail",
                            "service" -> Ink.TRAIL
                            else -> Ink.STREET
                        }
                    else -> null
                }
            val unit = 256f / extent
            if (ink == null) {
                val text = english.ifBlank { name }.take(44)
                if (
                    layer == "transportation_name" &&
                        type == 2 &&
                        text.isNotBlank() &&
                        labels.size < 500 &&
                        g.more() &&
                        g.number() == 9
                ) {
                    var x = g.delta()
                    var y = g.delta()
                    if (g.more()) {
                        val line = g.number()
                        if (line and 7 == 2 && line ushr 3 in 1..4096) {
                            val n = line ushr 3
                            repeat(n / 2) {
                                x += g.delta()
                                y += g.delta()
                            }
                            if (n % 2 == 1) {
                                x += g.delta() / 2
                                y += g.delta() / 2
                            }
                            labels += PlaceLabel(text, x * unit, y * unit, 5)
                        }
                    }
                }
                if (
                    type == 1 &&
                        text.isNotBlank() &&
                        labels.size < 500 &&
                        g.more() &&
                        g.number() and 7 == 1
                ) {
                    val priority =
                        when (kind) {
                            "city" -> 0
                            "town" -> 1
                            "village" -> 2
                            else -> if (layer == "place") 3 else 4
                        }
                    labels += PlaceLabel(text, g.delta() * unit, g.delta() * unit, priority)
                }
                continue
            }
            if (type != (if (ink <= Ink.BUILDING) 3 else 2)) continue
            val path = paths.getOrPut(ink) { Path().apply { fillType = PathFillType.EvenOdd } }
            var x = 0
            var y = 0
            while (g.more()) {
                val command = g.number()
                val count = command ushr 3
                require(count in 1..(300000 - points))
                points += count
                when (command and 7) {
                    1,
                    2 ->
                        repeat(count) {
                            x += g.delta()
                            y += g.delta()
                            require(x in -extent * 8..extent * 9 && y in -extent * 8..extent * 9)
                            if (command and 7 == 1) path.moveTo(x * unit, y * unit)
                            else path.lineTo(x * unit, y * unit)
                        }
                    7 -> {
                        require(count == 1)
                        path.close()
                    }
                    else -> error("Invalid geometry")
                }
            }
        }
    }

    companion object {
        private val layers =
            setOf(
                "landcover",
                "landuse",
                "park",
                "water",
                "building",
                "waterway",
                "boundary",
                "transportation",
                "transportation_name",
                "place",
                "poi",
                "mountain_peak",
            )
        private val urban = setOf("residential", "industrial", "commercial", "retail")

        fun decode(bytes: ByteArray): VectorTile {
            require(bytes.size in 1..4000000)
            val data = Wire(bytes)
            val tile = VectorTile()
            while (data.more()) {
                when (val field = data.number()) {
                    26 -> tile.layer(data.part())
                    else -> data.skip(field)
                }
            }
            return tile
        }
    }
}
