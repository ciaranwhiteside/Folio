package io.folio.reader

/** Android shares one persisted read grant across every use of a document URI. */
internal class DocumentGrants(
    private val acquire: (String) -> Unit,
    private val referenced: (String) -> Boolean,
    private val release: (String) -> Unit,
) {
    private val pending = mutableMapOf<String, Int>()

    private val deferred = mutableSetOf<String>()

    // Protect the interval between acquiring access and publishing a link or ticket.
    // Opening and validating a large archive must never hold the grant lock.
    fun <T> registering(source: String, checkAfter: Boolean = false, publish: () -> T): T {
        synchronized(this) {
            acquire(source)
            pending[source] = (pending[source] ?: 0) + 1
        }
        var published = false
        try {
            return publish().also { published = true }
        } finally {
            synchronized(this) {
                if (!published || checkAfter) deferred.add(source)
                val count = pending.getValue(source) - 1
                if (count == 0) {
                    pending.remove(source)
                    if (deferred.remove(source)) releaseIfUnused(source)
                } else pending[source] = count
            }
        }
    }

    fun replaceLink(previous: String?, next: String, commit: () -> Boolean, rollback: () -> Unit) {
        if (!commit()) {
            rollback()
            throw java.io.IOException("Could not save file access")
        }
        if (previous != null && previous != next) releaseIfUnused(previous)
    }

    @Synchronized
    fun releaseIfUnused(source: String) {
        if (source in pending) {
            deferred.add(source)
            return
        }
        if (!referenced(source)) {
            try {
                release(source)
            } catch (_: SecurityException) {
                // The provider or user may already have revoked the grant.
            }
        }
    }
}
