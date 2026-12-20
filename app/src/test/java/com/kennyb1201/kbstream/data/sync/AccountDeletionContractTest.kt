package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Account deletion (release blocker spec 2026-12-11, F6) is a Play requirement:
 * an in-app path AND a web path, both account-wide.
 *
 * These are source pins, not behaviour tests: the flow needs a signed-in
 * session, a live database function and a password, none of which a unit test
 * has. What a unit test CAN pin is the shape a refactor must not break - the
 * password check before the call, the server function as the only deleter, the
 * local cleanup that must not run on a failure, and the two surfaces that must
 * offer the row.
 */
class AccountDeletionContractTest {

    /** Walks up from the test's working directory to the repo root. */
    private fun repoFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("not found walking up from user.dir: $relative")
    }

    private fun file(path: String): String = repoFile(path).readText()

    private val sync = file("app/src/main/java/com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
    private val tvSection = file("app/src/main/java/com/kennyb1201/kbstream/ui/settings/SyncSection.kt")
    private val mobile = file("app/src/main/java/com/kennyb1201/kbstream/ui/mobile/SettingsScreenMobile.kt")
    private val sql = file("docs/supabase_account_delete.sql")
    private val page = file("docs/delete-account.html")

    /** The body of deleteAccount(), up to persistSession(), as the shipped text. */
    private val deleteBody: String by lazy {
        val start = sync.indexOf("suspend fun deleteAccount(")
        assertTrue("deleteAccount() is gone", start > 0)
        val end = sync.indexOf("private suspend fun persistSession(", start)
        assertTrue("deleteAccount()'s body cannot be delimited", end > start)
        sync.substring(start, end)
    }

    @Test
    fun theDeletionAsksForThePasswordBeforeItCallsTheServer() {
        val reauth = deleteBody.indexOf("signInWith(")
        val call = deleteBody.indexOf("rpc(\"kbstream_delete_account\")")
        assertTrue("re-authentication is gone", reauth > 0)
        assertTrue("the deletion function is no longer called", call > 0)
        assertTrue(
            "the password must be checked BEFORE anything is deleted",
            reauth < call
        )
        assertTrue(
            "a refused password must return before the call",
            deleteBody.indexOf("Password not accepted. Nothing was deleted.") in reauth..call
        )
    }

    @Test
    fun theServerFunctionIsTheOnlyDeleterAndItActsOnTheCaller() {
        assertTrue(
            "the function must run as its owner to reach auth.users",
            sql.contains("security definer")
        )
        assertTrue(
            "the caller's id must come from the JWT, never a parameter",
            sql.contains("uid uuid := auth.uid();")
        )
        assertTrue("the account itself must be deleted", sql.contains("delete from auth.users where id = uid;"))
        for (table in listOf(
            "sync_watch_history", "sync_watched_status", "sync_image_overrides",
            "sync_prefs", "sync_keys"
        )) {
            assertTrue("$table is not deleted", sql.contains("delete from public.$table"))
        }
        assertTrue(
            "only authenticated may call it",
            sql.contains("grant execute on function public.kbstream_delete_account() to authenticated;")
        )
        assertTrue(
            "anon must not be able to call it",
            sql.contains("revoke all on function public.kbstream_delete_account() from anon;")
        )
    }

    @Test
    fun aFailedDeletionChangesNothingLocally() {
        val failureReturn = deleteBody.indexOf(
            "Deletion did not finish. Nothing on this device changed - try again."
        )
        val signOut = deleteBody.indexOf("signOut(context)")
        assertTrue("the failure message is gone", failureReturn > 0)
        assertTrue("the local sign-out is gone", signOut > 0)
        assertTrue(
            "signOut() must run only AFTER the server confirmed the deletion",
            failureReturn < signOut
        )
        assertTrue(
            "a completed deletion is reported only after the local cleanup",
            deleteBody.indexOf("return DeleteAccountResult.Deleted") > signOut
        )
    }

    @Test
    fun queuedWorkForTheDeletedAccountIsDroppedNotReplayed() {
        val clear = deleteBody.indexOf("outbox.clear()")
        val forget = deleteBody.indexOf("SyncDeferredDeletes.forgetAccount(context)")
        val signOut = deleteBody.indexOf("signOut(context)")
        assertTrue("the outbox must be dropped", clear > 0)
        assertTrue("staged deletes must be forgotten", forget > 0)
        assertTrue("both must happen before signOut()", clear < signOut && forget < signOut)
        val deferred = file("app/src/main/java/com/kennyb1201/kbstream/data/sync/SyncDeferredDeletes.kt")
        assertTrue(
            "forgetAccount() must clear both identities and every stage",
            deferred.contains("fun forgetAccount(context: Context)") &&
                deferred.contains(".remove(KEY_ACCOUNT)") &&
                deferred.contains(".remove(KEY_ACCOUNT_EMAIL)") &&
                deferred.contains(".remove(KEY_DELETES)")
        )
    }

    @Test
    fun bothSettingsSurfacesOfferTheRowAndBothGatesHold() {
        val strings = file("app/src/main/res/values/strings.xml")
        assertTrue(
            "TV: the extracted delete row copy changed",
            strings.contains("<string name=\"sync_delete_account_button\">DELETE ACCOUNT…</string>")
        )
        assertTrue(
            "TV: the extracted confirm copy changed",
            strings.contains("<string name=\"sync_delete_forever\">DELETE FOREVER</string>")
        )
        for ((name, source) in listOf("TV" to tvSection, "phone" to mobile)) {
            val deleteRow = "R.string.sync_delete_account_button"
            val confirmPress = "R.string.sync_delete_forever"
            assertTrue("$name: the delete row is gone", source.contains(deleteRow))
            assertTrue("$name: the confirm press is gone", source.contains(confirmPress))
            assertTrue("$name: the confirm gate is gone", source.contains("deleteEmail.trim().equals(state.email, ignoreCase = true)"))
            assertTrue("$name: it must call the one shared flow", source.contains("SupabaseSync.deleteAccount("))
        }
    }

    @Test
    fun theWebPageDeletesWithTheUsersOwnTokenOnly() {
        assertTrue(page.contains("/auth/v1/token?grant_type=password"))
        assertTrue(page.contains("/rest/v1/rpc/kbstream_delete_account"))
        assertTrue(
            "the web page must send the user's access token, never a service key",
            page.contains("\"Authorization\": \"Bearer \" + token")
        )
        assertTrue(
            "the page must not carry a service-role key",
            !page.contains("service_role") && !page.contains("SUPABASE_SERVICE_ROLE_KEY")
        )
        val config = file("docs/delete-account-config.js")
        assertTrue("the config must stay a public anon key", !config.contains("service_role"))
    }
}
