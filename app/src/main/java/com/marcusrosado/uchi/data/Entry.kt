package com.marcusrosado.uchi.data

/** An app on this phone. */
data class Installed(
    val pkg: String,
    val name: String,
    val code: Long,
    val version: String,
    val signers: Set<String>,
    val updated: Long,
    val opens: Boolean,
)

/** Whether [build] is in, or something newer. Two releases can share a code, and not every APK says its version in plain text. */
fun Installed.has(build: Build) = code > build.facts.code || code == build.facts.code && (build.facts.version.isEmpty() || version == build.facts.version)

enum class Standing {
    Update,
    Current,

    /** The phone has a newer one than GitHub. Android never goes back by itself. */
    Ahead,

    /** There is a newer one, signed with another key. Android only takes it after an uninstall. */
    OtherKey,

    /** One of the family, without a release to compare with. */
    Unreleased,
    Absent,
}

/** An app as the list shows it. [offer] is the build GitHub has for it. */
data class Entry(
    val pkg: String,
    val name: String,
    val standing: Standing,
    val installed: Installed? = null,
    val shelf: Shelf? = null,
    val offer: Build? = null,
    /** Follows early builds. Null where there are none. */
    val early: Boolean? = null,
    /** Its place in the kana table, in Latin letters. That is for public apps, and the others have none. */
    val kana: String? = null,
) {
    /** Its repository is private. Without a release nobody knows. */
    val private get() = shelf?.private == true

    /** The releases that are newer than what is installed, or all of them. */
    val news: List<Note>
        get() {
            val notes = shelf?.notes?.filter { early == true || !it.early || shelf.builds.all(Build::early) } ?: return emptyList()
            val have = installed?.version ?: return notes
            val at = notes.indexOfFirst { tagSays(it.tag, have) }
            return if (standing == Standing.Update && at > 0) notes.take(at) else notes
        }
}

private fun tagSays(tag: String, version: String) = tag == version || tag.endsWith("v$version") || tag.endsWith("-$version")

private val Shelf.last get() = builds.maxOfOrNull { it.at } ?: 0

/** Goes on under its own package name with the files [old] stopped getting. */
private fun Shelf.follows(old: Shelf, device: Device): Boolean {
    fun files(s: Shelf) = s.builds.map { stem(it.asset.name).removeSuffix("-debug").removeSuffix("-release") }
    // Nightlies under a name of their own stand beside the stable app, whichever is newer.
    val early = old.builds.all(Build::early)
    return repo == old.repo && files(this).any { it in files(old) } && builds.any { device.runs(it.facts) && it.early == early && it.at > old.last }
}

private val EarlyName = Regex("nightly|alpha|beta|canary|dev|-pr|-rc", RegexOption.IGNORE_CASE)

/**
 * Puts what GitHub has next to what the phone has. Apps signed with the same key as a released one
 * are his too, so they are listed even without a release. [self] is Uchi, which is always listed.
 */
fun entries(shelves: List<Shelf>, phone: List<Installed>, channels: Map<String, Boolean>, device: Device, self: String? = null): List<Entry> {
    val here = phone.associateBy { it.pkg }
    val listed = shelves.mapNotNull { shelf ->
        val installed = here[shelf.pkg]
        val runs = shelf.builds.filter { device.runs(it.facts) }
        if (runs.isEmpty() && installed == null) return@mapNotNull null
        // An app that got a new package name leaves its last release behind under the old one.
        if (installed == null && shelves.any { it.follows(shelf, device) }) return@mapNotNull null
        val hasEarly = runs.any { it.early }
        val hasStable = runs.any { !it.early }
        val early = channels[shelf.pkg] ?: (installed != null && follows(installed, runs))
        // Without a stable build the early one is all there is.
        val offer = runs.filter { early || !it.early || !hasStable }.maxWithOrNull(compareBy({ it.facts.code }, { it.at }))
        Entry(
            pkg = shelf.pkg,
            name = installed?.name ?: shelf.name,
            standing = standing(installed, offer, shelf.notes),
            installed = installed,
            shelf = shelf,
            offer = offer,
            early = early.takeIf { hasEarly && hasStable },
            kana = shelf.kana.takeUnless { shelf.private },
        )
    }
    val keys = shelves.flatMap { s -> s.builds.flatMap { it.facts.signers } + here[s.pkg]?.signers.orEmpty() }.toSet()
    val family = phone.filter { app -> shelves.none { it.pkg == app.pkg } && (app.pkg == self || app.signers.any(keys::contains)) }
        .map { Entry(it.pkg, it.name, Standing.Unreleased, it, kana = "u".takeIf { _ -> it.pkg == self }) }
    return (listed + family).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

private fun follows(installed: Installed, builds: List<Build>) =
    EarlyName.containsMatchIn(installed.version) || builds.any { it.early && it.facts.code == installed.code && it.facts.version == installed.version }

/** Not every release raises its version code. Then the phone has the older one when its version is from an earlier release. */
private fun Build.replaces(installed: Installed, notes: List<Note>) =
    facts.code == installed.code && !installed.has(this) && notes.indexOfFirst { tagSays(it.tag, installed.version) } > notes.indexOfFirst { it.tag == tag }

private fun standing(installed: Installed?, offer: Build?, notes: List<Note>): Standing = when {
    installed == null -> Standing.Absent
    offer == null -> Standing.Unreleased
    offer.facts.code < installed.code -> Standing.Ahead
    offer.facts.code == installed.code && !offer.replaces(installed, notes) -> Standing.Current
    offer.facts.signers.isNotEmpty() && offer.facts.signers != installed.signers -> Standing.OtherKey
    else -> Standing.Update
}
