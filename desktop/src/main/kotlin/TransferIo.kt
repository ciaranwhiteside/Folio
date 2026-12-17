package io.folio.reader

import kotlinx.coroutines.asCoroutineDispatcher

// JDK socket reads on virtual threads wake on interrupt. disconnect() alone
// can wait behind the stream lock until the entire read timeout expires.
internal val transferIo = java.util.concurrent.Executor { Thread.startVirtualThread(it) }.asCoroutineDispatcher()

internal fun abortTransfer(connection: java.net.HttpURLConnection, worker: Thread) {
    worker.interrupt()
    connection.disconnect()
}
