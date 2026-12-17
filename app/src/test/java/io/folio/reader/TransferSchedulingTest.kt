package io.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class TransferSchedulingTest {
    @Test
    fun waitingForWifiDoesNotBlockMeteredOrLocalWork() {
        fun ticket(id: String, wifi: Boolean = false) =
            Ticket(id, id, "https://example.org/$id.zim", wifi)
        val wifi = ticket("wifi", true)
        val mobile = ticket("mobile")
        val local = ticket("file").copy(source = "content://example/file")
        val queue =
            listOf(
                ticket("paused").copy(reason = "Paused"),
                wifi,
                ticket("second", true),
                local,
                mobile,
                ticket("last"),
                local.copy(id = "another"),
            )
        assertEquals(listOf(wifi, local, mobile), queue.eligibleHeads())
        assertEquals(listOf(queue[2], local, mobile), queue.minus(wifi).eligibleHeads())
        assertEquals(listOf(wifi, local, queue[5]), queue.minus(mobile).eligibleHeads())
    }
}
