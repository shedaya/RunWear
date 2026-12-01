package com.runwear.app.makeitme

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.runwear.shared.data.repository.PreferencesRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

private typealias ReconcileOutcome = PersonalHeroService.ReconcileOutcome

/**
 * RW-137 Android client (Nov 10, 2026; DESIGN.md §4.4/§4.8/§4.9,
 * §7 S4 + S4b + S4c client half; the S4 half was superseded on
 * Nov 25, 2026 by the subscription-as-identity design — Sol's
 * ruling, Nov 7, 2026 — and the client adoption path was retired
 * by Sol's decision, Dec 1, 2026):
 *
 *  - S4: after reconcile (the bootstrap / restore / entitlement-
 *    change sync), the bank outcome the server resolved for the
 *    caller's SUBSCRIPTION is recorded (lastBankOutcome) and the
 *    profile refresh renders the restored state. Resolution is
 *    server-side — the bank is keyed to the subscription, so there
 *    is no client re-keying call anymore.
 *  - S4b: both manifests wire dataExtractionRules +
 *    fullBackupContent resources that exclude the
 *    runwear_preferences session DataStore from cloud backup AND
 *    device-to-device transfer, while allowBackup stays true.
 *  - S4c (client half): a confirmed delete-my-data discards the
 *    local session material and the identity-scoped fill state, so
 *    the deleted identity cannot re-authenticate and the next
 *    bootstrap mints a genuinely fresh anonymous session.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Rw137AndroidTest {

    // ── Fakes ──────────────────────────────────────────────────────

    private class FakeService(prefs: PreferencesRepository) :
        PersonalHeroService(prefs) {
        var fakeUid: String? = null
        var reconcileOutcome = ReconcileOutcome(completed = true)
        var deleteOutcome: DataDeleteOutcome? =
            DataDeleteOutcome(storageRemoved = 0, totalRowsRemoved = 0, accountDeleted = true)

        override suspend fun ensureSession(): Boolean = true
        override suspend fun currentUserId(): String? =
            fakeUid ?: super.currentUserId()

        override suspend fun reconcileEntitlement(): ReconcileOutcome = reconcileOutcome

        override suspend fun fetchProfile(): ProfileSnapshot = ProfileSnapshot(
            personalizationOn = false, freeGenerationsUsed = 0,
            entitled = true, gender = "UNISEX"
        )

        override suspend fun fetchReferencePaths(): List<String> = emptyList()

        override suspend fun deleteMyData(): DataDeleteOutcome? = deleteOutcome
    }

    private fun fixture(): Triple<PreferencesRepository, FakeService, PersonalHeroRepository> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = PreferencesRepository(context)
        val service = FakeService(prefs)
        val repository = PersonalHeroRepository(service, prefs, BillingManager(context))
        return Triple(prefs, service, repository)
    }

    // ── S4: the sync hook ──────────────────────────────────────────

    @Test
    fun `sync records the resolved bank outcome then refreshes the restored state`() = runBlocking {
        val (_, service, repository) = fixture()
        service.fakeUid = "dest-uid"
        service.reconcileOutcome = ReconcileOutcome(
            completed = true, bankState = "restored", bankLooks = 3, bankRefs = 2
        )
        repository.syncBillingIdentity()
        // The outcome the server resolved for the subscription is
        // recorded verbatim — the Restore Purchases message and the
        // reference-photo truth read it.
        val outcome = repository.lastBankOutcome.value
        assertEquals("restored", outcome?.state)
        assertEquals(3, outcome?.looks)
        assertEquals(2, outcome?.refs)
        assertFalse(outcome?.collision ?: true)
        // The refresh after the reconcile is what renders the
        // restored state on the existing surfaces.
        assertTrue(repository.state.value.synced)
        assertTrue(repository.state.value.entitled)
        // The resolved bank's reference photos count as server
        // references — a restored user is not prompted to
        // re-upload them.
        assertTrue(repository.hasServerReferences())
    }

    @Test
    fun `an incomplete reconcile records no bank outcome and does not refresh`() = runBlocking {
        val (_, service, repository) = fixture()
        service.fakeUid = "dest-uid"
        service.reconcileOutcome = ReconcileOutcome(completed = false)
        repository.syncBillingIdentity()
        assertNull(repository.lastBankOutcome.value)
        assertFalse(repository.state.value.synced)
    }

    // ── S4c: deletion closure (client half) ────────────────────────

    private val keyAccess = stringPreferencesKey("mim_access_token")
    private val keyRefresh = stringPreferencesKey("mim_refresh_token")
    private val keyUserId = stringPreferencesKey("mim_user_id")
    private val keyFillTarget = stringPreferencesKey("mim_fill_target_cells")

    @Test
    fun `confirmed delete-my-data discards the session and the identity fill state`() = runBlocking {
        val (prefs, service, repository) = fixture()
        // A live session + identity-scoped fill state on this phone.
        prefs.setString(keyAccess, "access-token")
        prefs.setString(keyRefresh, "refresh-token")
        prefs.setString(keyUserId, "deleted-uid")
        prefs.setString(keyFillTarget, "CELL_A,CELL_B")
        repository.noteFillDerivation(
            wireCells = listOf("CELL_A"), targetIds = setOf("CELL_A"),
            fillableIds = setOf("CELL_A")
        )
        assertEquals("deleted-uid", service.currentUserId())
        // A recorded bank outcome belongs to the deleted identity
        // too — it must not survive into the next session.
        service.reconcileOutcome = ReconcileOutcome(
            completed = true, bankState = "own", bankLooks = 1, bankRefs = 1
        )
        repository.syncBillingIdentity()
        assertEquals("own", repository.lastBankOutcome.value?.state)

        assertTrue(repository.deleteAllData())

        // Session material is gone: the deleted identity cannot
        // silently re-authenticate.
        assertNull(prefs.getString(keyAccess))
        assertNull(prefs.getString(keyRefresh))
        assertNull(prefs.getString(keyUserId))
        assertNull(service.currentUserId())
        // The persisted + in-memory fill picture went with it, so
        // nothing re-applies the deleted identity's state to the
        // next uid.
        assertNull(prefs.getString(keyFillTarget))
        assertTrue(repository.fillTargetCells.isEmpty())
        assertTrue(repository.fillWireCells.isEmpty())
        // In-memory identity state is reset.
        assertFalse(repository.state.value.entitled)
        assertFalse(repository.state.value.personalizationOn)
        assertNull(repository.lastBankOutcome.value)
        // With no stored session, the bootstrap decision is the
        // fresh-mint branch: the next session is a genuinely new
        // anonymous uid.
        assertEquals(
            SessionGuardPolicy.Action.MINT_FRESH,
            SessionGuardPolicy.decide(false, false, null)
        )
    }

    @Test
    fun `an unconfirmed delete-my-data leaves the session untouched`() = runBlocking {
        val (prefs, service, repository) = fixture()
        prefs.setString(keyAccess, "access-token")
        prefs.setString(keyRefresh, "refresh-token")
        prefs.setString(keyUserId, "live-uid")
        service.deleteOutcome = null // server did not confirm

        assertFalse(repository.deleteAllData())
        assertEquals("live-uid", service.currentUserId())
        assertEquals("access-token", prefs.getString(keyAccess))
    }

    // ── S4b: OS-backup exclusion (manifest / resource pins) ────────

    private fun sourceFile(androidRootRelative: String): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "RunWear-android/", "app/")) {
                val file = File(dir, prefix + androidRootRelative)
                if (file.exists()) return file
            }
            dir = dir.parentFile
        }
        error("source file not found: $androidRootRelative")
    }

    @Test
    fun `the excluded file is exactly the session DataStore PreferencesRepository creates`() {
        val prefsSource = sourceFile(
            "shared/src/main/java/com/runwear/shared/data/repository/PreferencesRepository.kt"
        ).readText()
        assertTrue(prefsSource.contains("name = \"runwear_preferences\""))
        // Sessions persist through this repository's generic string
        // storage (PersonalHeroService.session()).
        val serviceSource = sourceFile(
            "app/src/main/java/com/runwear/app/makeitme/PersonalHeroService.kt"
        ).readText()
        assertTrue(serviceSource.contains("stringPreferencesKey(\"mim_access_token\")"))
        assertTrue(serviceSource.contains("stringPreferencesKey(\"mim_refresh_token\")"))
        assertTrue(serviceSource.contains("stringPreferencesKey(\"mim_user_id\")"))
    }

    @Test
    fun `both manifests wire backup rules that exclude the session DataStore from backup and transfer`() {
        val modules = listOf(
            "app" to "app/src/main/AndroidManifest.xml",
            "wear" to "wear/src/main/AndroidManifest.xml"
        )
        for ((module, manifestPath) in modules) {
            val manifest = sourceFile(manifestPath).readText()
            // allowBackup stays true — everything else remains
            // backup-eligible per DESIGN §4.9; only the session
            // store is excluded.
            assertTrue("$module manifest lost allowBackup", manifest.contains("android:allowBackup=\"true\""))
            assertTrue(
                "$module manifest does not wire dataExtractionRules",
                manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\"")
            )
            assertTrue(
                "$module manifest does not wire fullBackupContent",
                manifest.contains("android:fullBackupContent=\"@xml/backup_rules\"")
            )

            val extraction = sourceFile(
                "$module/src/main/res/xml/data_extraction_rules.xml"
            ).readText()
            val cloud = extraction.substringAfter("<cloud-backup>")
                .substringBefore("</cloud-backup>")
            val transfer = extraction.substringAfter("<device-transfer>")
                .substringBefore("</device-transfer>")
            for ((domainName, section) in listOf("cloud-backup" to cloud, "device-transfer" to transfer)) {
                assertTrue(
                    "$module $domainName does not exclude the session DataStore",
                    section.contains(
                        "<exclude domain=\"file\" " +
                            "path=\"datastore/runwear_preferences.preferences_pb\" />"
                    )
                )
            }

            val legacy = sourceFile("$module/src/main/res/xml/backup_rules.xml").readText()
            assertTrue(legacy.contains("<full-backup-content>"))
            assertTrue(
                "$module legacy rules do not exclude the session DataStore",
                legacy.contains(
                    "<exclude domain=\"file\" " +
                        "path=\"datastore/runwear_preferences.preferences_pb\" />"
                )
            )
        }
    }
}
