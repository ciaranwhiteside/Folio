@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package folio

import androidx.compose.ui.window.ComposeUIViewController

class AppleReader(store: ReaderStore) {
    private val library = PortableLibrary(store)

    fun register(identifier: String, title: String, pages: List<String>) =
        library.register(identifier, title, pages)

    fun controller() = ComposeUIViewController {
        Folio(library, pick = library.store::choosePdf)
    }
}
