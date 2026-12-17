package io.folio.reader

import kotlinx.coroutines.Dispatchers

internal val transferIo = Dispatchers.IO
internal fun abortTransfer(connection: java.net.HttpURLConnection, @Suppress("UNUSED_PARAMETER") worker: Thread) {
    connection.disconnect()
}
