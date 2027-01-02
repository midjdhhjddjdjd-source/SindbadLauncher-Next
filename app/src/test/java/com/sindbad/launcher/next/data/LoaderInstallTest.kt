package com.sindbad.launcher.next.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The seam between the app and the core's loader install.
 *
 * Two things are worth testing here and both are about drift. The request's key
 * names are a wire contract with serde, which ignores a key it does not know: a
 * misspelled `profileJson` would install a loader with no profile and fail
 * somewhere much less clear. And the core's `error` string is diagnostic, not
 * copy: the screen's words come from this app's strings, chosen by `kind`, so the
 * sentence the core writes is kept for the report and never shown.
 */
class LoaderInstallTest {

    private val request = LoaderInstallRequest(
        arch = "aarch64",
        instanceRoot = "/data/user/0/com.sindbad.launcher.next/files/instances/survival",
        loader = ModLoader.Fabric,
        loaderVersion = "0.16.5",
        baseVersionId = "26.4.1",
        profileJson = """{"id":"fabric-loader-0.16.5-26.4.1"}""",
        parentVersionJson = """{"id":"26.4.1"}""",
        assetIndexJson = "",
    )

    @Test
    fun `the request carries exactly the eight keys the core reads`() {
        val json = JSONObject(request.toJson())
        assertEquals(
            setOf(
                "arch",
                "instanceRoot",
                "loaderId",
                "loaderVersion",
                "baseVersionId",
                "profileJson",
                "parentVersionJson",
                "assetIndexJson",
            ),
            json.keys().asSequence().toSet(),
        )
        assertEquals("fabric", json.getString("loaderId"))
        assertEquals("26.4.1", json.getString("baseVersionId"))
        assertEquals("the profile goes in whole, not summarised", """{"id":"fabric-loader-0.16.5-26.4.1"}""", json.getString("profileJson"))
    }

    @Test
    fun `a ready reply gives the same plan shape and the merged profile`() {
        val reply = LoaderInstall.parseReply(
            """
            {"ok":true,"totalBytes":1234,"tasks":1,
             "plan":{"totalBytes":1234,"tasks":[
               {"id":"a","url":"https://maven.fabricmc.net/a.jar","path":"libraries/a.jar","sha1":"abc","size":10}]},
             "merged":{"id":"fabric-loader-0.16.5-26.4.1","versionDir":"fabric-loader-0.16.5-26.4.1",
                       "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient","libraries":41}}
            """.trimIndent(),
        )
        val ready = reply as LoaderInstallReply.Ready
        assertEquals(1234L, ready.plan.totalBytes)
        assertEquals(1, ready.plan.tasks.size)
        assertEquals("libraries/a.jar", ready.plan.tasks[0].path)
        assertEquals("abc", ready.plan.tasks[0].sha1)
        assertEquals("fabric-loader-0.16.5-26.4.1", ready.merged.id)
        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", ready.merged.mainClass)
        assertEquals(41, ready.merged.libraries)
    }

    @Test
    fun `a refusal keeps the core's words for the report and names the kind`() {
        // The core writes Arabic here in the build agent's draft, which is exactly
        // the drift Main ruled out: copy has one owner, and it is this app.
        val reply = LoaderInstall.parseReply(
            """{"ok":false,"kind":"parent_missing","error":"النسخة الأم مو مثبتة"}""",
        )
        val failed = reply as LoaderInstallReply.Failed
        assertEquals(LoaderFailure.ParentNotInstalled, failed.kind)
        assertEquals("kept, for the report", "النسخة الأم مو مثبتة", failed.diagnostic)
    }

    @Test
    fun `every kind the core can send is named`() {
        assertEquals(LoaderFailure.ParentNotInstalled, LoaderInstall.kindOf("parent_missing"))
        assertEquals(LoaderFailure.ProfileInvalid, LoaderInstall.kindOf("profile_invalid"))
        assertEquals(LoaderFailure.LibraryWithoutUrl, LoaderInstall.kindOf("library_without_artifact"))
        assertEquals(LoaderFailure.MissingMainClass, LoaderInstall.kindOf("main_class_missing"))
        assertEquals(LoaderFailure.WriteFailed, LoaderInstall.kindOf("write_failed"))
    }

    @Test
    fun `an unknown kind is not mapped onto a known one`() {
        // Guessing here would put the wrong sentence on a real failure, so an
        // unknown kind reads as "the core did not name why" and nothing more.
        assertNull(LoaderInstall.kindOf("surprise"))
        val failed = LoaderInstall.parseReply("""{"ok":false,"kind":"surprise","error":"?"}""")
        assertNull((failed as LoaderInstallReply.Failed).kind)
    }

    @Test
    fun `a reply that is not json is a failure, not a crash`() {
        val failed = LoaderInstall.parseReply("<html>502</html>") as LoaderInstallReply.Failed
        assertNull(failed.kind)
        assertTrue(failed.diagnostic.isNotBlank())
    }

    @Test
    fun `ok true with no plan is a failure, not an empty install`() {
        val failed = LoaderInstall.parseReply("""{"ok":true}""") as LoaderInstallReply.Failed
        assertNull("nothing invented to explain it", failed.kind)
    }
}
