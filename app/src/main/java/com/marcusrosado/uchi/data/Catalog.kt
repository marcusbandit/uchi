package com.marcusrosado.uchi.data

import java.io.IOException
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable

/** One APK of one release, with what the APK says about itself. */
@Serializable
data class Build(val tag: String, val early: Boolean, val at: Long, val asset: Asset, val facts: Facts)

/** What a release says is new. */
@Serializable
data class Note(val tag: String, val early: Boolean, val at: Long, val html: String, val page: String)

/** An app as its repository offers it: the newest stable build, the newest early one, and the notes. */
@Serializable
data class Shelf(
    val pkg: String,
    val repo: String,
    val name: String,
    val private: Boolean,
    val builds: List<Build>,
    val notes: List<Note>,
    val kana: String? = null,
)

/** What is remembered of a repository, last asked [at] some moment. That is 0 when a file in it could not be read. */
@Serializable
data class Memo(val pushed: String?, val shelves: List<Shelf>, val at: Long = 0) {
    /**
     * One without apps is only asked again after a push. An APK can come long after the push it was
     * built from, without changing that date, so for a day nothing is certain.
     */
    fun holds(repo: Repo) = shelves.isEmpty() && pushed == repo.pushed && at - (pushed?.let { Instant.parse(it).toEpochMilli() } ?: 0) > 86_400_000
}

@Serializable
data class Catalog(
    val at: Long = 0,
    val login: String? = null,
    val memos: Map<String, Memo> = emptyMap(),
) {
    /** One shelf per app. Two repositories with the same app happen after a move, and the newer one counts. */
    val shelves: List<Shelf>
        get() = memos.values.flatMap { it.shelves }.groupBy { it.pkg }
            .map { (_, same) -> same.maxBy { s -> s.builds.maxOf { it.facts.code } } }

    /** What was read out of APKs before. A file on GitHub only changes together with its date. */
    val known: Map<Pair<Long, String>, Facts>
        get() = memos.values.flatMap { it.shelves }.flatMap { it.builds }.associate { (it.asset.id to it.asset.updated) to it.facts }
}

/** What this phone can run. */
data class Device(val sdk: Int, val abis: List<String>, val features: Set<String>) {
    fun runs(f: Facts) = f.minSdk <= sdk && (f.abis.isEmpty() || f.abis.any { it in abis }) && features.containsAll(f.needs)
}

/** What a look at GitHub brought. [trouble] is set when part of it did not work out. */
data class Look(val catalog: Catalog, val trouble: Throwable? = null)

/** Goes through every repository and finds the ones that release APKs. */
suspend fun look(github: GitHub, old: Catalog, signedIn: Boolean, device: Device): Look = coroutineScope {
    val login = if (signedIn) github.login() else null
    // Signed out, GitHub may stop answering halfway. What is known to have an app comes first, then the kana, then what is new.
    val repos = github.repos().filter { !it.fork && !it.archived }
        .sortedWith(compareByDescending<Repo> { old.memos[it.full]?.shelves?.isNotEmpty() == true }.thenByDescending { it.kana != null }.thenByDescending { it.pushed.orEmpty() })
    val limit = AtomicReference<RateLimited>()
    val known = old.known
    val gate = Semaphore(8)
    val asked = repos.map { repo ->
        async {
            val memo = old.memos[repo.full]
            if (memo?.holds(repo) == true) return@async Triple(repo, memo, null)
            try {
                val now = gate.withPermit {
                    limit.get()?.let { throw it }
                    ask(github, repo, known, device)
                }
                Triple(repo, now, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (e is RateLimited) limit.set(e)
                Triple(repo, memo, e)
            }
        }
    }.awaitAll()
    val memos = asked.mapNotNull { (repo, memo, _) -> memo?.let { repo.full to it } }.toMap()
    val troubles = asked.mapNotNull { it.third }
    Look(
        Catalog(System.currentTimeMillis(), login, memos),
        troubles.firstOrNull { it is RateLimited } ?: troubles.firstOrNull(),
    )
}

/** Looks at the single repository [name], with nothing else in the way. */
suspend fun lookAt(github: GitHub, name: String, old: Catalog, device: Device): Catalog {
    val repo = github.repo(name)
    return old.copy(memos = old.memos + (repo.full to ask(github, repo, old.known, device)))
}

private suspend fun ask(github: GitHub, repo: Repo, known: Map<Pair<Long, String>, Facts>, device: Device): Memo {
    var at = System.currentTimeMillis()
    val shelves = shelves(repo, github.releases(repo.full), device) {
        try {
            known[it.id to it.updated] ?: github.facts(it, repo.private)
        } catch (e: BrokenApk) {
            at = 0
            throw e
        }
    }
    return Memo(repo.pushed, shelves, at)
}

/** Sorts a repository's releases into apps. Only the newest readable build of each kind is opened with [peek]. */
suspend fun shelves(repo: Repo, releases: List<Release>, device: Device, peek: suspend (Asset) -> Facts): List<Shelf> {
    val out = releases.filter { !it.draft && it.published != null }.sortedByDescending { it.published }
    val byStem = LinkedHashMap<String, MutableList<Pair<Release, Asset>>>()
    for (release in out) {
        release.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }.groupBy { stem(it.name) }.forEach { (stem, variants) ->
            pick(variants, device.abis)?.let { byStem.getOrPut(stem) { mutableListOf() } += release to it }
        }
    }
    val shelves = byStem.values.flatMap { all ->
        val builds = listOf(false, true).mapNotNull { early ->
            all.filter { it.first.prerelease == early }.take(3).firstNotNullOfOrNull { (r, a) ->
                try {
                    Build(r.tag, r.prerelease, r.time, a, peek(a))
                } catch (_: BrokenApk) {
                    null
                }
            }
        }
        val notes = all.map { (r, _) -> Note(r.tag, r.prerelease, r.time, r.notes.orEmpty(), r.page) }
        builds.groupBy { it.facts.pkg }.map { (pkg, own) -> Shelf(pkg, repo.full, nameFor(repo, own), repo.private, own, notes, repo.kana) }
    }
    // A file that was renamed between releases is still the same app.
    return shelves.groupBy { it.pkg }.map { (_, same) ->
        if (same.size == 1) return@map same.single()
        val builds = same.flatMap { it.builds }
        same.first().copy(
            builds = listOfNotNull(builds.filter { !it.early }.maxByOrNull { it.at }, builds.filter { it.early }.maxByOrNull { it.at }),
            notes = same.flatMap { it.notes }.distinctBy { it.tag }.sortedByDescending { it.at },
        )
    }
}

private val Release.time get() = Instant.parse(published).epochSecond

private fun nameFor(repo: Repo, builds: List<Build>) = builds.firstNotNullOfOrNull { it.facts.label }
    ?: repo.name.replace('-', ' ').replace('_', ' ').replaceFirstChar(Char::uppercase)

private val AbiNames = listOf(
    "arm64-v8a" to "arm64-v8a", "armeabi-v7a" to "armeabi-v7a", "x86_64" to "x86_64", "arm64" to "arm64-v8a", "armv7" to "armeabi-v7a", "x86" to "x86",
)
private val Version = Regex("""[-_]?v?\d+(\.\d+)+.*$""")
private val Hash = Regex("""[-_](?=[0-9a-f]*\d)[0-9a-f]{7,40}(?=[-_]|$)""")
private val Digits = Regex("""([-_]\d+)+$""")

/** The part of a file name that stays the same from release to release. */
fun stem(file: String): String {
    var s = file.lowercase().removeSuffix(".apk")
    AbiNames.forEach { (mark, _) -> s = s.replace(Regex("[-_.]?" + Regex.escape(mark)), "") }
    return s.replace(Version, "").replace(Hash, "").replace(Digits, "").trim('-', '_')
}

/** The build for this phone's processor, else the one for all of them. */
fun pick(variants: List<Asset>, abis: List<String>): Asset? {
    fun abi(a: Asset) = AbiNames.firstOrNull { it.first in a.name.lowercase() }?.second
    return abis.firstOrNull()?.let { own -> variants.firstOrNull { abi(it) == own } }
        ?: variants.firstOrNull { abi(it) == null }
        ?: abis.firstNotNullOfOrNull { own -> variants.firstOrNull { abi(it) == own } }
}
