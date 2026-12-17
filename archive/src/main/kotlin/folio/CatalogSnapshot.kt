package folio

import org.json.JSONArray

internal fun snapshotJson(items: List<Listing>): String {
    val rows = JSONArray()
    for (b in items) rows.put(
        JSONArray(
            listOf(
                b.title,
                b.url,
                b.bytes,
                b.description,
                b.flavour,
                b.language,
                b.date,
                b.count,
                b.pictures,
                b.indexed,
            )
        )
    )
    return rows.toString()
}

internal fun snapshotListings(data: String, limit: Int = 100): List<Listing> =
    runCatching {
            val rows = JSONArray(data)
            require(rows.length() <= limit)
            List(rows.length()) { i ->
                val r = rows.getJSONArray(i)
                require(r.getString(1).startsWith("https://"))
                Listing(
                    r.getString(0),
                    r.getString(1),
                    r.getLong(2),
                    r.getString(3),
                    r.getString(4),
                    r.getString(5),
                    r.getString(6),
                    r.getInt(7),
                    r.opt(8) as? Boolean,
                    r.opt(9) as? Boolean,
                )
            }
        }
        .getOrDefault(emptyList())
