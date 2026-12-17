import kotlinx.coroutines.*

internal val desktopNotices: Map<String, suspend () -> String> = buildMap {
    put("Desktop data and privacy") {
        """The desktop library keeps settings, visits and notes in .folio under your home folder. File locations are kept in Java Preferences. Downloaded files remain in .folio/downloads when you remove a collection.

Saved map pins contain unencrypted names, coordinates and zoom levels in .folio/map-pins-v1. They survive history clearing and archive removal. Use Saved in map search to edit or remove them. Copying coordinates puts them on the system clipboard.

An optional full-text index stores extracted article text in .folio/indexes. It can take additional disk space. Use Remove in the collection’s search panel to delete the index. This is independent of history.

The interactive reader starts an installed browser in a temporary session with offline routing. Your browser may still perform its own service activity. Only allow scripts from trusted publishers. Do not enter personal information. Music and video may be copied into temporary storage during playback. If you choose the system player, its own privacy settings apply.

Notebook exports contain unencrypted text. Nearby sharing makes an archive available to anyone who obtains its link on your network."""
    }
    put("Desktop components") {
        """Document reading uses Apache PDFBox. Search uses SQLite FTS5 and the Xerial JDBC driver. Media playback uses JavaCV, JavaCPP and FFmpeg. Interactive sessions use Microsoft Playwright and a local installation of Edge or Chrome. Other dependencies include Skiko, JSON-java and the Java runtime.

The Windows ZIP includes a Notices folder containing an inventory and available third-party notices. Runtime license files are also included under runtime/legal. This preview is pending a complete redistribution review."""
    }
    for ((title, file) in
        mapOf(
            "Apache License 2.0" to "Apache-2.0",
            "JSON-java · 20250517" to "json-java",
            "JavaCPP, JavaCV and presets · 1.5.14" to "javacpp",
            "FFmpeg · LGPL version 3" to "ffmpeg-lgpl",
            "FFmpeg · GPL version 3" to "ffmpeg-gpl",
            "jsoup" to "jsoup",
            "XZ for Java · 0BSD" to "xz",
            "Zstandard JNI" to "zstd-jni",
        )) {
        put(title) {
            withContext(Dispatchers.IO) {
                requireNotNull(Desktop::class.java.getResourceAsStream("/notices/$file.txt"))
                    .bufferedReader()
                    .use { it.readText() }
            }
        }
    }
}
