package io.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class TransferSchedulingTest {
    @Test
    fun reselectingTheSameDocumentRecoversOnlyStoppedImports() {
        val uri = "content://files/document/42"
        val stopped = Ticket("saved", "Local ZIM", uri, false, reason = "Access lost", generation = 4)
        val expected = stopped.copy(reason = "", label = "Atlas.zim")
        assertEquals(expected, stopped.reselected(uri, "Atlas.zim"))
        assertEquals(null, stopped.reselected("content://files/document/43", "Atlas.zim"))
        assertEquals(null, expected.reselected(uri, "Atlas.zim"))
        assertEquals(null, stopped.copy(removing = true).reselected(uri, "Atlas.zim"))
        val remote = stopped.copy(source = "https://example.org/Atlas.zim")
        assertEquals(null, remote.reselected(remote.source, "Atlas.zim"))
    }

    @Test
    fun localNamesHidePathsAndRejectDirectionOverrides() {
        assertEquals("Atlas.zim", localImportLabel("shared/private/At\u202Elas\n.zim"))
        assertEquals("Local ZIM", localImportLabel("folder\\\t"))
        assertEquals("雪.zim", localImportLabel("雪.zim"))
        assertEquals("a".repeat(159), localImportLabel("a".repeat(159) + "📒"))
    }

    @Test
    fun networkWaitDoesNotHidePauseOrOverrideLocalWork() {
        val item = Ticket("id", "Title", "https://example.invalid/file", true)
        assertEquals("Waiting for a connection", item.waitStatus(Connection.Offline, "Retrying"))
        assertEquals("Waiting for internet access", item.waitStatus(Connection.Unvalidated))
        assertEquals("Waiting for an unmetered connection", item.waitStatus(Connection.Metered))
        assertEquals("Waiting for an unmetered connection", item.waitStatus(Connection.UnvalidatedMetered))
        assertEquals("Waiting for internet access", item.copy(wifi = false).waitStatus(Connection.UnvalidatedMetered))
        assertEquals("Retrying", item.waitStatus(Connection.Unmetered, "Retrying"))
        assertEquals("Paused", item.copy(reason = "Paused").waitStatus(Connection.Offline))
        assertEquals("Queued", item.copy(wifi = false).waitStatus(Connection.Metered))
        assertEquals("Queued", item.copy(source = "content://file").waitStatus(Connection.Offline))
    }

    @Test
    fun legacyTicketsRemainEligibleAfterUpgrade() {
        val row = Ticket("id", "Title", "https://example.org/file", true)
        val legacy = org.json.JSONObject(row.encode()).apply { remove("retryAt") }
        assertEquals(row, Ticket.decode(row.id, legacy.toString()))
    }

    @Test
    fun independentRetriesSurviveRestartWithoutBlockingFreshWork() {
        val retry = Ticket("a", "One", "https://example.org/a", true, retryAt = 1)
        val later = retry.copy(id = "b", retryAt = System.currentTimeMillis() + 300000)
        val paused = later.copy(id = "paused", reason = "Paused")
        val fresh = retry.copy(id = "c", retryAt = 0)
        val queue = listOf(retry, later, paused, fresh, fresh.copy(id = "d"))
            .map { Ticket.decode(it.id, it.encode()) }
        assertEquals(listOf(fresh), queue.eligibleHeads())
        assertEquals(listOf(retry, later, fresh), queue.eligibleHeads(restoreRetries = true))
        assertEquals("Interrupted · Waiting to retry", retry.waitStatus(Connection.Unmetered))
        org.junit.Assert.assertTrue(later.waitStatus(Connection.Unmetered, "Server busy")
            .startsWith("Server busy · Retry after "))
        assertEquals("Waiting for an unmetered connection", later.waitStatus(Connection.Metered))
        assertEquals("Paused", paused.waitStatus(Connection.Offline))
    }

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
