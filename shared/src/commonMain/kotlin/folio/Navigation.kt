package folio
enum class Navigation(val label: String) {
    English("English"),
    French("Français"),
    Spanish("Español");

    operator fun invoke(key: String): String =
        when (key) {
            "Library" ->
                when (this) {
                    English -> key
                    French -> "Livres"
                    Spanish -> "Biblioteca"
                }
            "Explore" ->
                when (this) {
                    English -> key
                    French -> "Explorer"
                    Spanish -> "Explorar"
                }
            "Saved" ->
                when (this) {
                    English -> key
                    French -> "Favoris"
                    Spanish -> "Guardados"
                }
            "History" ->
                when (this) {
                    English -> key
                    French -> "Historique"
                    Spanish -> "Historial"
                }
            "Preferences" ->
                when (this) {
                    English -> key
                    French -> "Préférences"
                    Spanish -> "Preferencias"
                }
            "Reading preferences" ->
                when (this) {
                    English -> key
                    French -> "Préférences de lecture"
                    Spanish -> "Preferencias de lectura"
                }
            "Dark mode" ->
                when (this) {
                    English -> key
                    French -> "Mode sombre"
                    Spanish -> "Modo oscuro"
                }
            "Remember history" ->
                when (this) {
                    English -> key
                    French -> "Conserver l’historique"
                    Spanish -> "Guardar historial"
                }
            "Reading tabs" ->
                when (this) {
                    English -> key
                    French -> "Onglets"
                    Spanish -> "Pestañas"
                }
            "Search your library" ->
                when (this) {
                    English -> key
                    French -> "Rechercher un article"
                    Spanish -> "Buscar en la biblioteca"
                }
            "New tab" ->
                when (this) {
                    English -> key
                    French -> "Nouvel onglet"
                    Spanish -> "Nueva pestaña"
                }
            "Reading now" ->
                when (this) {
                    English -> key
                    French -> "En cours"
                    Spanish -> "Leyendo"
                }
            "Close all" ->
                when (this) {
                    English -> key
                    French -> "Tout fermer"
                    Spanish -> "Cerrar todo"
                }
            "Close all tabs?" ->
                when (this) {
                    English -> key
                    French -> "Fermer tous les onglets ?"
                    Spanish -> "¿Cerrar todas las pestañas?"
                }
            "Done" ->
                when (this) {
                    English -> key
                    French -> "Terminé"
                    Spanish -> "Listo"
                }
            "Cancel" ->
                when (this) {
                    English -> key
                    French -> "Annuler"
                    Spanish -> "Cancelar"
                }
            "Downloads" ->
                when (this) {
                    English -> key
                    French -> "Téléchargements"
                    Spanish -> "Descargas"
                }
            "Storage" ->
                when (this) {
                    English -> key
                    French -> "Stockage"
                    Spanish -> "Almacenamiento"
                }
            "Back" ->
                when (this) {
                    English -> key
                    French -> "Retour"
                    Spanish -> "Atrás"
                }
            "Article note" ->
                when (this) {
                    English -> key
                    French -> "Note"
                    Spanish -> "Nota"
                }
            "Focus mode" ->
                when (this) {
                    English -> key
                    French -> "Mode lecture"
                    Spanish -> "Modo lectura"
                }
            "Quick styles" -> when (this) { English -> key; French -> "Styles rapides"; Spanish -> "Estilos rápidos" }
            "Book" -> when (this) { English -> key; French -> "Livre"; Spanish -> "Libro" }
            "Compact" -> when (this) { English -> key; French -> "Compact"; Spanish -> "Compacto" }
            "Large print" -> when (this) { English -> key; French -> "Grands caractères"; Spanish -> "Letra grande" }
            "Reset" ->
                when (this) {
                    English -> key
                    French -> "Réinitialiser"
                    Spanish -> "Restablecer"
                }
            "Clear search" ->
                when (this) {
                    English -> key
                    French -> "Effacer"
                    Spanish -> "Borrar búsqueda"
                }
            "My collections" ->
                when (this) {
                    English -> key
                    French -> "Mes collections"
                    Spanish -> "Mis colecciones"
                }
            else -> key
        }

    companion object {
        fun read(platform: Platform) =
            entries.firstOrNull { it.name == platform.read("navigation") } ?: English
    }
}
