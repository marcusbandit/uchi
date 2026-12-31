package com.marcusrosado.uchi

import com.marcusrosado.uchi.data.Asset
import com.marcusrosado.uchi.data.BrokenApk
import com.marcusrosado.uchi.data.Build
import com.marcusrosado.uchi.data.Device
import com.marcusrosado.uchi.data.Entry
import com.marcusrosado.uchi.data.Facts
import com.marcusrosado.uchi.data.Installed
import com.marcusrosado.uchi.data.Memo
import com.marcusrosado.uchi.data.Note
import com.marcusrosado.uchi.data.Release
import com.marcusrosado.uchi.data.Repo
import com.marcusrosado.uchi.data.Shelf
import com.marcusrosado.uchi.data.Standing
import com.marcusrosado.uchi.data.entries
import com.marcusrosado.uchi.data.has
import com.marcusrosado.uchi.data.pick
import com.marcusrosado.uchi.data.shelves
import com.marcusrosado.uchi.data.stem
import com.marcusrosado.uchi.ui.placed
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    private val fold = Device(37, listOf("arm64-v8a"), setOf("android.hardware.touchscreen"))

    private fun asset(name: String, id: Long = name.hashCode().toLong()) = Asset(id, name, 1, null, "api/$name", "open/$name")
    private fun release(tag: String, day: Int, vararg files: String, early: Boolean = false, draft: Boolean = false) =
        Release(tag, draft, early, "2026-01-%02dT00:00:00Z".format(day), "", "", files.map { asset(it) })
    private fun build(code: Long, early: Boolean = false, key: String = "a", needs: Set<String> = emptySet()) =
        Build("v$code", early, code, asset("$code.apk"), Facts("app", code, "$code", needs = needs, signers = setOf(key)))
    private fun shelf(vararg builds: Build, pkg: String = "app") = Shelf(pkg, "me/app", "App", false, builds.toList(), emptyList())
    private fun installed(code: Long, key: String = "a", pkg: String = "app", version: String = "$code") =
        Installed(pkg, pkg, code, version, setOf(key), 0, true)

    @Test fun `file names keep the same stem over releases`() {
        assertEquals("itadaki", stem("itadaki-arm64-v8a-v0.21.3-bandit.9.apk"))
        assertEquals("itadaki", stem("itadaki-v0.21.3-bandit.9.apk"))
        assertEquals("anibeam", stem("AniBeam-2.4.0.apk"))
        assertEquals("anibeam", stem("Anibeam-2.7.0-nightly.20261228.454.apk"))
        assertEquals("skema", stem("skema-3d192ec-0.8.0.apk"))
        assertEquals("notebook", stem("notebook-0.6.0-arm64.apk"))
        assertEquals("diablo-next", stem("diablo-next-0.87.0.apk"))
        assertEquals("app-release", stem("app-release.apk"))
        assertEquals("stamp", stem("stamp.apk"))
        assertEquals("facade", stem("facade-1.0.0.apk"))
    }

    @Test fun `the phone gets its own processor's build`() {
        val all = listOf("a-arm64-v8a-v1.0.apk", "a-armeabi-v7a-v1.0.apk", "a-v1.0.apk", "a-x86-v1.0.apk", "a-x86_64-v1.0.apk").map { asset(it) }
        assertEquals("a-arm64-v8a-v1.0.apk", pick(all, listOf("arm64-v8a"))?.name)
        assertEquals("a-x86_64-v1.0.apk", pick(all, listOf("x86_64", "arm64-v8a"))?.name)
        assertEquals("a-v1.0.apk", pick(all, listOf("riscv64"))?.name)
        assertNull(pick(listOf(asset("a-x86-1.0.apk")), listOf("arm64-v8a")))
    }

    @Test fun `a repository gives one shelf per app and skips drafts`() = runBlocking {
        val releases = listOf(
            release("v3", 9, "app-3.0.apk", draft = true),
            release("desktop-v9", 8, "App.AppImage"),
            release("v2-nightly", 7, "app-2.1.0-nightly.1.apk", early = true),
            release("v2", 6, "app-2.0.apk", "tool-1.0.apk"),
            release("v1", 5, "app-1.0.apk"),
        )
        val peeked = mutableListOf<String>()
        val out = shelves(Repo("app", "me/app"), releases, fold) {
            peeked += it.name
            Facts(stem(it.name), 1, "1")
        }
        assertEquals(setOf("app", "tool"), out.map { it.pkg }.toSet())
        assertEquals(listOf("v2-nightly", "v2", "v1"), out.first { it.pkg == "app" }.notes.map { it.tag })
        assertEquals(setOf("app-2.1.0-nightly.1.apk", "app-2.0.apk", "tool-1.0.apk"), peeked.toSet())
    }

    @Test fun `the version code decides, not the name`() {
        fun standing(have: Installed?, vararg b: Build) = entries(listOf(shelf(*b)), listOfNotNull(have), emptyMap(), fold).single().standing
        assertEquals(Standing.Update, standing(installed(1), build(2)))
        assertEquals(Standing.Current, standing(installed(2), build(2)))
        assertEquals(Standing.Ahead, standing(installed(3), build(2)))
        assertEquals(Standing.OtherKey, standing(installed(1, key = "b"), build(2)))
        assertEquals(Standing.Current, standing(installed(2, key = "b"), build(2)))
        assertEquals(Standing.Absent, standing(null, build(2)))
    }

    @Test fun `a release that kept its version code is still an update`() {
        fun note(tag: String) = Note(tag, false, 0, "", "")
        fun build(version: String) = build(39).let { it.copy(tag = "v$version", facts = it.facts.copy(version = version)) }
        val shelf = shelf(build("1.0-b.10")).copy(notes = listOf(note("v1.0-b.10"), note("v1.0-b.9")))
        fun entry(version: String) = entries(listOf(shelf), listOf(installed(39, version = version)), emptyMap(), fold).single()
        assertEquals(Standing.Update, entry("1.0-b.9").standing)
        assertEquals(listOf("v1.0-b.10"), entry("1.0-b.9").news.map { it.tag })
        assertEquals(Standing.Current, entry("1.0-b.10").standing)
        // A build of his own is not older for having another name.
        assertEquals(Standing.Current, entry("1.0-mine").standing)
        assertFalse(installed(39, version = "1.0-b.9").has(build("1.0-b.10")))
        assertTrue(installed(39, version = "1.0-b.10").has(build("1.0-b.10")))
        assertTrue(installed(40).has(build("1.0-b.10")))
        // Some APKs keep their version in a resource, which is not read.
        assertTrue(installed(39, version = "1.0-b.10").has(build("")))
    }

    @Test fun `early builds are for those who run one or ask for them`() {
        val shelf = shelf(build(2), build(3, early = true))
        fun code(have: Installed, channels: Map<String, Boolean> = emptyMap()) =
            entries(listOf(shelf), listOf(have), channels, fold).single().offer?.facts?.code
        assertEquals(2L, code(installed(1)))
        assertEquals(3L, code(installed(1, version = "1.0-nightly.4")))
        assertEquals(3L, code(installed(1), mapOf("app" to true)))
        assertEquals(2L, code(installed(1, version = "1.0-nightly.4"), mapOf("app" to false)))
    }

    @Test fun `apps for other machines are left out, and the family is recognised by its key`() {
        val tv = shelf(build(1, needs = setOf("android.software.leanback")), pkg = "tv")
        val phone = listOf(installed(1), installed(1, pkg = "sibling"), installed(1, key = "z", pkg = "stranger"))
        val out = entries(listOf(shelf(build(1)), tv), phone, emptyMap(), fold)
        assertEquals(mapOf("app" to Standing.Current, "sibling" to Standing.Unreleased), out.associate { it.pkg to it.standing })
    }

    @Test fun `an app is private when its repository is`() {
        fun private(shelf: Shelf) = entries(listOf(shelf), listOf(installed(1)), emptyMap(), fold).single().private
        assertTrue(private(shelf(build(1)).copy(private = true)))
        assertFalse(private(shelf(build(1))))
    }

    @Test fun `an app under a new package name replaces the old one`() {
        fun one(pkg: String, at: Long, file: String, needs: Set<String> = emptySet()) = shelf(build(1, needs = needs).copy(at = at, asset = asset(file)), pkg = pkg)
        val old = one("old", 1, "app-2.0.apk")
        fun listed(other: Shelf, vararg have: Installed) = entries(listOf(old, other), have.toList(), emptyMap(), fold).map { it.pkg }.toSet()
        assertEquals(setOf("new"), listed(one("new", 2, "app-3.0.apk")))
        assertEquals(setOf("old", "new"), listed(one("new", 2, "app-3.0.apk"), installed(1, pkg = "old")))
        assertEquals(setOf("old", "tool"), listed(one("tool", 2, "tool-3.0.apk")))
        assertEquals(setOf("old"), listed(one("tv", 2, "app-3.0.apk", setOf("android.software.leanback"))))
    }

    @Test fun `a file that cannot be read leaves the rest of the look alone`() = runBlocking {
        val releases = listOf(release("v2", 2, "app-2.0.apk"), release("v1", 1, "tool-1.0.apk"))
        val out = shelves(Repo("app", "me/app"), releases, fold) { if (it.name.startsWith("app")) throw BrokenApk("") else Facts("tool", 1, "1") }
        assertEquals(listOf("tool"), out.map { it.pkg })
    }

    @Test fun `an app whose newest file is broken is offered as it was before`() = runBlocking {
        val releases = listOf(release("v2", 2, "app-2.0.apk"), release("v1", 1, "app-1.0.apk"))
        val out = shelves(Repo("app", "me/app"), releases, fold) { if ("2.0" in it.name) throw BrokenApk("") else Facts("app", 1, "1") }
        assertEquals(listOf("v1"), out.single().builds.map { it.tag })
    }

    @Test fun `nightlies with a package name of their own stay beside the stable app`() {
        fun one(pkg: String, at: Long, early: Boolean) = shelf(build(1, early).copy(at = at, asset = asset("app-$at.0.apk")), pkg = pkg)
        fun listed(vararg all: Shelf) = entries(all.toList(), emptyList(), emptyMap(), fold).map { it.pkg }.toSet()
        assertEquals(setOf("nightly", "app"), listed(one("nightly", 1, true), one("app", 2, false)))
        assertEquals(setOf("nightly", "app"), listed(one("nightly", 3, true), one("app", 2, false)))
        assertEquals(setOf("new"), listed(one("nightly", 1, true), one("new", 2, true)))
    }

    @Test fun `a repository without apps is asked again after a push, and for a day after it`() {
        val pushed = "2026-01-01T00:00:00Z"
        val then = Instant.parse(pushed).toEpochMilli()
        val repo = Repo("app", "me/app", pushed = pushed)
        assertTrue(Memo(pushed, emptyList(), then + 90_000_000).holds(repo))
        assertFalse(Memo(pushed, emptyList(), then + 600_000).holds(repo))
        assertFalse(Memo("2025-12-01T00:00:00Z", emptyList(), then).holds(repo))
        assertFalse(Memo(pushed, emptyList(), 0).holds(repo))
        assertFalse(Memo(pushed, listOf(shelf(build(1))), then + 90_000_000).holds(repo))
    }

    @Test fun `the kana are for public apps`() {
        fun kana(shelf: Shelf) = entries(listOf(shelf), emptyList(), emptyMap(), fold).single().kana
        assertEquals("ka", kana(shelf(build(1)).copy(kana = "ka")))
        assertNull(kana(shelf(build(1)).copy(kana = "ka", private = true)))
    }

    @Test fun `each kana has room for one app, and only real ones count`() {
        fun one(pkg: String, kana: String?, have: Boolean = false) = Entry(pkg, pkg, Standing.Absent, if (have) installed(1, pkg = pkg) else null, kana = kana)
        val table = placed(listOf(one("a", "e"), one("b", "e", have = true), one("c", "si"), one("d", null)))
        assertEquals(mapOf("e" to "b"), table.mapValues { it.value.pkg })
    }

    @Test fun `Uchi is in its own list, released or not`() {
        val uchi = installed(1, key = "z", pkg = "uchi")
        assertEquals(Standing.Unreleased, entries(emptyList(), listOf(uchi, installed(1)), emptyMap(), fold, "uchi").single().standing)
        assertEquals(Standing.Update, entries(listOf(shelf(build(2, key = "z"), pkg = "uchi")), listOf(uchi), emptyMap(), fold, "uchi").single().standing)
    }
}
