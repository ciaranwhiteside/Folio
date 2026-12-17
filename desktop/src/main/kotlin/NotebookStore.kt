import folio.NotebookSnapshot
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

// Directory rename is the commit point. Until each key reaches its original
// location, the ready directory is authoritative for that key across restarts.
internal class NotebookStore(private val root: File) {
    private val ready = root.resolve("notebook.ready")
    private val keys = listOf("saved", "notes", "saved-sources")

    @Synchronized
    fun read(key: String): String? {
        require(key in keys)
        val staged = ready.resolve(key)
        val file = if (staged.isFile) staged else root.resolve(key)
        return if (file.isFile) file.readText() else null
    }

    @Synchronized
    fun finish() {
        if (!ready.exists()) return
        for (key in keys) {
            val staged = ready.resolve(key)
            if (staged.isFile)
                Files.move(staged.toPath(), root.resolve(key).toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        }
        Files.delete(ready.toPath())
    }

    @Synchronized
    fun commit(snapshot: NotebookSnapshot) {
        finish()
        val stage = Files.createTempDirectory(root.toPath(), "notebook-stage-").toFile()
        try {
            for ((key, text) in snapshot.entries) {
                stage.resolve(key).outputStream().use {
                    it.write(text.encodeToByteArray())
                    it.fd.sync()
                }
            }
            Files.move(stage.toPath(), ready.toPath(), ATOMIC_MOVE)
        } finally {
            if (stage.isDirectory) {
                for (key in keys) stage.resolve(key).delete()
                stage.delete()
            }
        }
        // A locked destination can be retried on the next launch or edit.
        try { finish() } catch (_: IOException) { }
    }
}
