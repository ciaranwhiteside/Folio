package folio

import kotlin.math.*
import org.json.JSONObject

internal data class MapPoint(val x: Double, val y: Double) {
    companion object {
        fun at(lon: Double, lat: Double): MapPoint {
            require(lon in -180.0..180.0 && lat in -90.0..90.0)
            return MapPoint(
                (lon + 180) / 360,
                (1 - asinh(tan(lat.coerceIn(-85.05112878, 85.05112878) * PI / 180)) / PI) / 2,
            )
        }
    }
}

internal data class MapStop(val point: MapPoint, val zoom: Double, val title: String)

internal data class MapRegion(
    val nw: MapPoint,
    val se: MapPoint,
    val max: Int,
    val stop: MapStop?,
) {
    fun center(p: MapPoint) = MapPoint(p.x.coerceIn(nw.x, se.x), p.y.coerceIn(nw.y, se.y))

    val middle
        get() = MapPoint((nw.x + se.x) / 2, (nw.y + se.y) / 2)

    fun fit(width: Float, height: Float) =
        log2(min(width / (se.x - nw.x), height / (se.y - nw.y)) * .82 / 256)
            .coerceIn(0.0, max.toDouble())
}

private val locationPattern = Regex("""#lat=(-?[0-9.]+)&lon=(-?[0-9.]+)&zoom=([0-9.]+)""")

internal fun LocalZim.mapStop(name: String): MapStop {
    val html = resource("search/$name").second.decodeToString()
    val (lat, lon, z) = requireNotNull(locationPattern.find(html)).destructured
    return MapStop(
        MapPoint.at(lon.toDouble(), lat.toDouble()),
        z.toDouble().coerceIn(0.0, 18.0),
        name,
    )
}

internal fun LocalZim.mapRegion(path: String): MapRegion? {
    if (path != "index.html" && !path.startsWith("search/")) return null
    return runCatching {
            val config = JSONObject(resource("content/config.json").second.decodeToString())
            require(config.getString("zimName").startsWith("maps_"))
            val box = config.getJSONArray("boundingBox")
            val sw = box.getJSONArray(0)
            val ne = box.getJSONArray(1)
            val nw = MapPoint.at(sw.getDouble(0), ne.getDouble(1))
            val se = MapPoint.at(ne.getDouble(0), sw.getDouble(1))
            require(nw.x < se.x && nw.y < se.y)
            val maxZoom =
                JSONObject(resource("planet").second.decodeToString())
                    .getInt("maxzoom")
                    .coerceIn(0, 20)
            val stop =
                if (path.startsWith("search/"))
                    runCatching { mapStop(path.removePrefix("search/")) }.getOrNull()
                else null
            MapRegion(nw, se, maxZoom, stop)
        }
        .getOrNull()
}

internal data class TileKey(val z: Int, val x: Int, val y: Int) {
    val path
        get() = "tiles/$z/$x/$y.pbf"
}

internal fun LocalZim.tile(key: TileKey) = VectorTile.decode(resource(key.path).second)
