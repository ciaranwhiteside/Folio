package io.folio.reader

import org.junit.Assert.*
import org.junit.Test

class DocumentGrantsTest {
    private val links = mutableSetOf<String>()
    private val imports = mutableSetOf<String>()
    private val released = mutableListOf<String>()
    private val grants = DocumentGrants({}, { it in links || it in imports }, { released.add(it) })

    @Test fun failedReplacementRestoresOriginalBeforeGrantCleanup() {
        links.add("old")
        assertThrows(java.io.IOException::class.java) {
            grants.registering("new") {
                grants.replaceLink("old", "new", commit = {
                    links.remove("old")
                    links.add("new")
                    false
                }, rollback = {
                    links.remove("new")
                    links.add("old")
                })
            }
        }
        assertEquals(setOf("old"), links)
        assertEquals(listOf("new"), released)
    }

    @Test fun replacementRetainsOldFileUntilCommitAndLastImport() {
        links.add("old")
        imports.add("old")
        grants.registering("new") {
            grants.replaceLink("old", "new", commit = {
                links.remove("old")
                links.add("new")
                assertTrue(released.isEmpty())
                true
            }, rollback = { fail() })
        }
        assertTrue(released.isEmpty())
        imports.clear()
        grants.releaseIfUnused("old")
        assertEquals(listOf("old"), released)
    }

    @Test fun unlinkDuringCopyAndCancelWhileLinked() {
        for (first in listOf(links, imports)) {
            val source = if (first === links) "a" else "b"
            grants.registering(source) { links.add(source) }
            grants.registering(source) { imports.add(source) }
            first.remove(source)
            grants.releaseIfUnused(source)
            assertFalse(source in released)
            links.clear()
            imports.clear()
            grants.releaseIfUnused(source)
            assertEquals(1, released.count { it == source })
        }
    }

    @Test fun overlappingRegistrationsProtectOnlyTheirOwnDocument() {
        grants.registering("a") {
            grants.registering("a") {
                grants.releaseIfUnused("a")
                grants.releaseIfUnused("b")
            }
            assertEquals(listOf("b"), released)
            imports.add("a")
        }
        assertEquals(listOf("b"), released)
    }

    @Test fun failedRegistrationRetainsExistingImportAndReleasesUnusedGrant() {
        imports.add("a")
        for (source in listOf("a", "b")) {
            assertThrows(IllegalStateException::class.java) {
                grants.registering(source) { error("invalid archive") }
            }
        }
        assertEquals(listOf("b"), released)
    }

    @Test fun cancellationDuringPublicationDefersCleanupUntilLastUse() {
        grants.registering("a") {
            grants.releaseIfUnused("a")
            assertTrue(released.isEmpty())
        }
        grants.registering("b", checkAfter = true) { /* ticket write failed */ }
        assertEquals(listOf("a", "b"), released)
    }

    @Test fun successfulBatchDoesNotScanEveryLink() {
        val batch = DocumentGrants({}, { error("unexpected scan") }, {})
        repeat(50000) { batch.registering("file-$it") { Unit } }
    }

    @Test fun revocationDoesNotMaskOriginalError() {
        val revoked = DocumentGrants({}, { false }, { throw SecurityException() })
        assertThrows(IllegalArgumentException::class.java) {
            revoked.registering("a") { throw IllegalArgumentException() }
        }
    }
}
