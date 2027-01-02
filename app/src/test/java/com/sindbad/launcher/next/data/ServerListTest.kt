package com.sindbad.launcher.next.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * The server list, and the addresses it is willing to keep.
 *
 * A bad address does not fail here, it fails after the JVM has started and the
 * person has waited for it, which is the most expensive place to learn about a
 * typo. So the rules live in normaliseAddress and are tested on their own: what is
 * accepted, what is cleaned up, and what is refused rather than saved.
 */
class ServerListTest {

    private lateinit var root: File
    private lateinit var list: ServerList

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "servers-${System.nanoTime()}")
        root.mkdirs()
        list = ServerList(File(root, "servers.json"))
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `a plain host and a host with a port are both kept as written`() {
        assertEquals("play.example.com", ServerList.normaliseAddress("  play.example.com "))
        assertEquals("play.example.com:25565", ServerList.normaliseAddress("play.example.com:25565"))
    }

    @Test
    fun `what a person pastes is cleaned up`() {
        assertEquals("play.example.com", ServerList.normaliseAddress("minecraft://play.example.com/"))
        assertEquals("192.168.1.20:25566", ServerList.normaliseAddress("192.168.1.20:25566"))
    }

    @Test
    fun `an ipv6 host keeps its brackets, with and without a port`() {
        assertEquals("[::1]", ServerList.normaliseAddress("[::1]"))
        assertEquals("[::1]:25565", ServerList.normaliseAddress("[::1]:25565"))
    }

    @Test
    fun `what the game could not connect to is refused`() {
        assertNull(ServerList.normaliseAddress(""))
        assertNull(ServerList.normaliseAddress("   "))
        assertNull(ServerList.normaliseAddress("play example com"))
        assertNull(ServerList.normaliseAddress("play.example.com:notaport"))
        assertNull(ServerList.normaliseAddress("play.example.com:0"))
        assertNull(ServerList.normaliseAddress("play.example.com:70000"))
        assertNull("an unbracketed ipv6 cannot be split", ServerList.normaliseAddress("::1:25565"))
        assertNull(ServerList.normaliseAddress("host/path"))
        assertNull(ServerList.normaliseAddress("[::1"))
        assertNull(ServerList.normaliseAddress("host:"))
    }

    @Test
    fun `saving, listing and removing`() {
        assertEquals(ServerSave.Done, list.add("Survival", "play.example.com"))
        assertEquals(ServerSave.Done, list.add("Creative", "creative.example.com:25566"))

        val saved = list.all()
        assertEquals(2, saved.size)
        assertEquals("Survival", saved[0].name)
        assertEquals("creative.example.com:25566", saved[1].address)

        assertTrue(list.remove("play.example.com"))
        assertEquals(listOf("creative.example.com:25566"), list.all().map { it.address })
        assertFalse("removing something that is not there changes nothing", list.remove("nope.example.com"))
    }

    @Test
    fun `the same address twice is a duplicate, not two entries`() {
        assertEquals(ServerSave.Done, list.add("Survival", "play.example.com"))
        assertEquals(ServerSave.Duplicate, list.add("Survival again", "play.example.com"))
        assertEquals(ServerSave.Duplicate, list.add("Same thing", " minecraft://play.example.com/ "))
        assertEquals(1, list.all().size)
    }

    @Test
    fun `an entry with no name is named by its address`() {
        assertEquals(ServerSave.Done, list.add("   ", "play.example.com"))
        assertEquals("play.example.com", list.all().first().name)
    }

    @Test
    fun `editing finds the entry by its address`() {
        list.add("Survival", "play.example.com")
        assertEquals(ServerSave.Done, list.update("play.example.com", "Renamed", "play.example.com"))
        assertEquals("Renamed", list.all().first().name)

        assertEquals(ServerSave.Done, list.update("play.example.com", "Renamed", "new.example.com:25565"))
        assertEquals("new.example.com:25565", list.all().first().address)
    }

    @Test
    fun `editing onto an address that is taken is a duplicate`() {
        list.add("One", "one.example.com")
        list.add("Two", "two.example.com")
        assertEquals(ServerSave.Duplicate, list.update("two.example.com", "Two", "one.example.com"))
        assertEquals(2, list.all().size)
    }

    @Test
    fun `a file that is not json reads as an empty list rather than crashing`() {
        File(root, "servers.json").writeText("not json at all")
        assertEquals(emptyList<SavedServer>(), list.all())
    }

    @Test
    fun `quick play is written where the plan reads it`() {
        val config = org.json.JSONObject("""{"id":"survival","versionId":"26.4.1"}""")
        QuickPlayTarget.forServer(config, "play.example.com:25565")
        val quick = config.getJSONObject("quickPlay")
        // The mode is snake_case on the wire; a wrong case here would be a launch
        // that quietly starts at the title screen instead of joining.
        assertEquals("server", quick.getString("mode"))
        assertEquals("play.example.com:25565", quick.getString("target"))
        assertEquals("nothing else in the config changes", "survival", config.getString("id"))
    }
}
