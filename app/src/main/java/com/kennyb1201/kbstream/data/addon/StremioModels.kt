package com.kennyb1201.kbstream.data.addon

import androidx.compose.runtime.Immutable
import com.squareup.moshi.Json
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonQualifier
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.Moshi
import java.lang.reflect.Type

// Compose stability by promise (2026-12-06): a rail tile takes one of these and
// every field is a val, so an instance is never edited in place - a change is a
// new instance from Moshi or a `copy()`. Without the annotation the list-typed
// fields (genres, links, trailers) make the class unstable to the compiler,
// which makes the tile and the whole rail around it unskippable and recomposed
// on every unrelated emission. The alternative - making every list field an
// immutable collection - would touch every call site that builds one.
@Immutable
@JsonClass(generateAdapter = true)
data class MetaPreview(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val description: String? = null,
    val logo: String? = null,
    // Stremio catalogs carry release info as a plain string (a year like
    // "2026" or a full date like "2026-12-25"); used by the Home
    // digital-release filter and the search-tile year caption.
    val releaseInfo: String? = null,

    // Some catalogs (AIOMetadata) ship a numeric `year` instead of a string
    // `releaseInfo` on their search previews, so the wire type can be an int, a
    // float, a string, or absent. [ScalarString] absorbs all three into the
    // String this field is declared as, and [yearOrNull] does the arithmetic.
    //
    // The field is String? rather than Any? on purpose, and it is not a style
    // preference: Compose cannot prove a model with an `Any` property stable,
    // so MetaPreview was inferred unstable, which made every composable that
    // takes one (the rail tile, and the whole rail above it) unstable with it —
    // skippable nowhere, recomposed on every unrelated emission. See
    // [ScalarStringAdapterFactory] for the parse side.
    @ScalarString
    val year: String? = null,
    // IMDb rating when the addon includes it in catalog/search previews
    // (Cinemeta does); powers the search-tile star-rating caption.
    @Json(name = "imdbRating") val imdbRating: String? = null,
    /**
     * TMDB's own `vote_average`, on a preview this app BUILT from its own
     * discover/list call rather than one an add-on served - i.e. every
     * built-in Home rail (the kids rows, the pinned "Top ... Today" rows, a
     * guest profile's).
     *
     * Kept apart from [imdbRating] on purpose: that field is an IMDb score and
     * the detail page prints it as one, so filling it with TMDB's average
     * would put a wrong number under an "IMDb" label. The star caption under a
     * poster reads either - see PosterCaptions - and a built-in rail has only
     * this one, which is why those tiles drew no stars at all.
     *
     * Null for every add-on preview, which is every other caller.
     */
    val tmdbRating: Double? = null
) {
    /**
     * Release year from whichever field the catalog filled: the standard
     * string `releaseInfo` or AIOMetadata's numeric `year`.
     */
    val yearOrNull: Int?
        get() = releaseInfo?.take(4)?.toIntOrNull()
            ?: year?.trim()?.take(4)?.toIntOrNull()
}

@JsonClass(generateAdapter = true)
data class CatalogResponse(
    val metas: List<MetaPreview> = emptyList()
)

@JsonClass(generateAdapter = true)
data class VideoEntry(
    val id: String,
    val title: String? = null,
    val description: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val released: String? = null,
    val thumbnail: String? = null,
    val overview: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class Meta(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val imdbRating: String? = null,
    val runtime: String? = null,
    val language: String? = null,
    val country: String? = null,
    val awards: String? = null,
    val website: String? = null,
    val genres: List<String>? = null,
    val cast: List<String>? = null,
    val director: List<String>? = null,
    val videos: List<VideoEntry>? = null
)

@JsonClass(generateAdapter = true)
data class MetaResponse(
    val meta: Meta? = null
)

// Same promise as [MetaPreview] (2026-12-06): rows in the source picker take a
// Stream, and the fields are vals written once by Moshi or by the badge engine's
// `copy()`. See that class for why the annotation rather than immutable
// collections.
@Immutable
@JsonClass(generateAdapter = true)
data class Stream(
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,

    @Json(name = "audioUrl")
    val audioUrl: String? = null,

    @Json(name = "infoHash")
    val infoHash: String? = null,

    val fileIdx: Int? = null,

    @Json(name = "behaviorHints")
    val behaviorHints: StreamBehaviorHints? = null,

    @Json(name = "drm")
    val drm: StreamDrm? = null,

    /**
     * Headers this specific link needs, in the shape several HTTP addons in
     * the wild emit even though the spec only defines the `behaviorHints`
     * block below. Left unmodelled before, which is why an addon's own
     * Referer/User-Agent never reached the player.
     */
    val headers: Map<String, String>? = null,

    // Resolved badge chips (KB-compatible badge packs); never arrives
    // from addon JSON — attached client-side by StreamBadgeEngine.
    val badges: List<com.kennyb1201.kbstream.data.badges.StreamBadge> = emptyList(),

    /**
     * Stremio's `externalUrl`: this row is a LINK, not a file - a page the
     * viewer's browser or another app opens (2026-12-06). See
     * [externalTargetUrl] for when it is used.
     *
     * Appended last, like the client-attached [badges], so no positional
     * `Stream(...)` call changes meaning.
     */
    val externalUrl: String? = null,

    /** Stremio's `ytId`: a YouTube video id, opened through [externalTargetUrl]. */
    val ytId: String? = null,

    /**
     * SourcePicker Batch A: the add-on that produced this row, carried WITH the
     * row so no surface has to zip a parallel array by index. Filled at arrival
     * by the picker and read back from the launch payload; null for a cloud or
     * otherwise unattributed row.
     */
    val addonName: String? = null,

    /** Credential-free URL identity of [addonName]'s install (Addons B). */
    val addonKey: String? = null,

    /** Structured arrival identity: addon + hash + fileIdx + URL (+ ordinal). */
    val sourceKey: String? = null,

    /** SourcePicker Batch D5: every add-on attribution a collapsed row carries. */
    val addonNames: List<String> = emptyList(),

    /** SourcePicker Batch D5: an instant claim inherited from a deduped twin. */
    val instantHint: String? = null,

    /** SourcePicker Batch D6: release year carried by a cloud row. */
    val releaseYear: Int? = null,

    /**
     * TorBox first-try press (2027-01-01): the infohash a minted link came
     * from. A resolved row clears [infoHash] so nothing mistakes it for an
     * unplayable torrent again, but the player keeps this so an open failure
     * can re-mint one fresh CDN link for the same source.
     */
    val torBoxHash: String? = null,

    /**
     * TorBox file id preserved across link minting, so an open-failure re-mint
     * resolves the SAME file instead of falling back to another episode/quality.
     */
    val torBoxFileIdx: Int? = null
) {
    /**
     * The link to open in another app when this row is a LINK rather than a
     * file, or null when it is playable (see [externalTargetUrlOf]).
     *
     * The press handler in the shell opens this instead of launching the
     * player; before it existed, a link-only row was a press that did nothing.
     */
    val externalTargetUrl: String?
        get() = externalTargetUrlOf(url, infoHash, externalUrl, ytId)

    /**
     * Convenience accessor for the Stremio binge-watching group tag
     * (behaviorHints.bingeGroup). Addons that emit the same bingeGroup for a
     * run of episodes mean "same provider/quality — auto-continue safely";
     * an episode whose group differs signals a different link, so the player
     * may need to re-pick instead of blindly continuing.
     */
    val bingeGroup: String?
        get() = behaviorHints?.bingeGroup

    /**
     * The HTTP headers this stream's host expects on the video request — the
     * Referer / Origin / Cookie / User-Agent a direct HTTP source is gated on.
     *
     * Both places addons put them are read, with the spec'd
     * `behaviorHints.proxyHeaders.request` winning over the non-standard
     * top-level `headers` map. Stremio and the other Stremio-protocol players
     * send these; without them a host can answer a request with a throttled,
     * low-bitrate or short-lived variant of the file (or drop it mid-transfer),
     * which reads as this app buffering on a link every other app plays fine.
     *
     * The player already knows what to do with a non-empty map — it becomes
     * the OkHttp source's default request properties (and mpv's
     * `http-header-fields`) — this is just the accessor that had never been
     * wired up for addon streams.
     */
    val requestHeaders: Map<String, String>
        get() = buildMap {
            headers?.forEach { (key, value) -> put(key, value) }
            behaviorHints?.proxyHeaders?.request?.forEach { (key, value) -> put(key, value) }
        }
}

/**
 * Stremio stream behavior hints. Only the fields this app acts on are
 * modeled; unknown hint keys are ignored by Moshi and by the spec.
 */
@JsonClass(generateAdapter = true)
data class StreamBehaviorHints(
    /** Binge-watching continuity tag — see [Stream.bingeGroup]. */
    val bingeGroup: String? = null,

    /** Stream is not a direct video link (torrent / external player etc.). */
    val notWebReady: Boolean? = null,

    /** Server-provided filename hint for the stream. */
    val filename: String? = null,

    /** Server-provided video size in bytes. */
    val videoSize: Long? = null,

    /**
     * Per-stream HTTP headers, as defined by the Stremio stream spec. `request`
     * is what the client has to send for the video (see [Stream.requestHeaders]);
     * `response` is recorded but not acted on — it describes headers the addon's
     * own proxy would return, which this client never proxies through.
     */
    val proxyHeaders: StreamProxyHeaders? = null
)

@JsonClass(generateAdapter = true)
data class StreamProxyHeaders(
    val request: Map<String, String>? = null,
    val response: Map<String, String>? = null
)

@JsonClass(generateAdapter = true)
data class StreamDrm(
    val type: String? = null,
    val licenseUrl: String? = null,
    val headers: Map<String, String>? = null
)

@JsonClass(generateAdapter = true)
data class StreamResponse(
    val streams: List<Stream> = emptyList()
)

/**
 * One subtitle offer from an addon's "subtitles" resource.
 *
 * Per the Stremio spec, `id` is required and `url` points at a plain
 * SRT/VTT file. Addons in the wild occasionally skip `id`, so only `url`
 * is treated as mandatory here — an entry without a URL is unplayable.
 */
@JsonClass(generateAdapter = true)
data class SubtitleEntry(
    val id: String? = null,
    val url: String,
    val lang: String? = null,

    /** Human-friendly label, e.g. "English" or "English - OpenSubtitles". */
    val label: String? = null
)

@JsonClass(generateAdapter = true)
data class SubtitlesResponse(
    val subtitles: List<SubtitleEntry> = emptyList()
)

/**
 * A catalog exactly as it appears in an addon manifest.
 *
 * showOnHome and order are KBStream-local settings.
 *
 * They are NOT sent back to the addon.
 */
/**
 * One Stremio catalog `extra` declaration. Batch D item 3 keeps it through
 * parsing so search probing can ask only catalogs that declare a search extra.
 */
@JsonClass(generateAdapter = true)
data class ManifestCatalogExtra(
    val name: String,
    val isRequired: Boolean = false,
    val options: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ManifestCatalog(
    val type: String,
    val id: String,
    val name: String,

    val showOnHome: Boolean = true,

    val order: Int = 0,

    /**
     * User-facing display-name override set from the catalog manager.
     * When null the manifest name is used.
     */
    val customName: String? = null,

    /**
     * KB per-catalog home visibility hint (BingeCat, Ultra MAX, ...).
     * Catalogs that are only reachable via search/person deep-links
     * (director rails, "because you watched" seeds, ...) declare
     * showInHome=false so hosts don't put them on the home screen.
     * Null when the manifest doesn't declare it (treat as visible).
     */
    @Json(name = "showInHome")
    val showInHomeHint: Boolean? = null,

    /**
     * KB search-catalog marker. Search-placeholder catalogs are driven
     * through the search extra and return nothing on a plain browse call,
     * so they must never become Home rails by default.
     */
    @Json(name = "isSearch")
    val isSearchCatalog: Boolean? = null,

    /** Batch D3: declaration kept so probing follows the manifest, not a guess. */
    val extra: List<ManifestCatalogExtra>? = null
) {
    /** True only when the manifest declares a search extra for this catalog. */
    val hasSearchExtra: Boolean
        get() = extra?.any { it.name.equals("search", ignoreCase = true) } == true

    val displayName: String
        get() = customName ?: name

    /**
     * Whether this catalog is a SEARCH PLACEHOLDER rather than a browsable
     * rail. Manifests mark these with `isSearch`, but many (AIOStreams,
     * AIOMetadata) only say so in the id or name ("AI Search", "People
     * Search", "Collections Search") — a plain browse call returns nothing
     * for them, so a rail built from one is always empty. They must never
     * become a Home rail, and they are pure noise in the catalog manager,
     * where a toggle has no visible effect either way.
     *
     * Detection mirrors SearchViewModel's `isSearchStyleCatalog` so the two
     * agree on what counts as a search catalog.
     */
    val isSearchPlaceholder: Boolean
        get() = isSearchCatalog == true ||
            id.contains("search", ignoreCase = true) ||
            name.contains("search", ignoreCase = true)

    /**
     * Whether this catalog should appear on Home when first installed.
     * Hidden-by-design rails (search placeholders, director/seed catalogs)
     * stay off Home unless the user explicitly enables them.
     */
    val defaultShowOnHome: Boolean
        get() = showInHomeHint ?: !isSearchPlaceholder
}

@JsonClass(generateAdapter = true)
data class AddonManifest(
    val id: String,
    val name: String,
    val version: String? = null,
    val description: String? = null,

    /**
     * Stremio manifests may list each resource as either a plain string
     * ("catalog") or an object ({"name": "catalog", "idPrefixes": [...]};
     * AIOStreams and other addons use the object form). [ManifestResources]
     * normalizes both forms to plain names.
     */
    @ManifestResources
    val resources: List<String> = emptyList(),

    val types: List<String> = emptyList(),
    val catalogs: List<ManifestCatalog> = emptyList(),
    val logo: String? = null,
    val icon: String? = null,

    /**
     * Stremio-standard id-prefix declaration (e.g. ["tt"] for IMDB-only
     * addons, ["tvdb"] for TVDB-sourced ones). Present on manifests that
     * declare it; null on older/legacy manifests, which are treated as
     * accept-all by the meta probe ordering.
     */
    @Json(name = "idPrefixes")
    val idPrefixes: List<String>? = null,

    /** SourcePicker Batch D4: explicit capability declaration (e.g. debrid). */
    val capabilities: List<String>? = null,

    /** SourcePicker Batch D4: manifest-level debrid capability declaration. */
    @Json(name = "debrid")
    val debridCapable: Boolean? = null
) {
    /** Full resource entries from object-form manifests, with names only for
     * legacy string-form entries. */
    val resourceDetails: List<ManifestResource>
        get() = (resources as? ManifestResourceList)?.details
            ?: resources.map { ManifestResource(name = it) }
}

/** One Stremio manifest resource declaration. */
@JsonClass(generateAdapter = true)
data class ManifestResource(
    val name: String,
    val types: List<String> = emptyList(),
    @Json(name = "idPrefixes")
    val idPrefixes: List<String>? = null
)

/** A List<String> that keeps the per-resource declaration beside each name. */
internal class ManifestResourceList(
    val details: List<ManifestResource>
) : AbstractList<String>() {
    override val size: Int get() = details.size
    override fun get(index: Int): String = details[index].name
}

/**
 * Marks a list whose entries may be Stremio resource strings or resource
 * objects, so [ManifestResourcesAdapter] can normalize them.
 *
 * There is deliberately NO `@Retention(AnnotationRetention.RUNTIME)` here even
 * though RUNTIME is what this needs (and what Kotlin defaults to). Spelling the
 * annotation out makes moshi-kotlin-codegen crash the whole KSP step under KSP2
 * with
 *
 *   e: [ksp] Error preparing AddonManifest: jdk.proxy5/$ProxyNNN.value(Unknown Source)
 *   ... MoshiApiUtilKt.generator(MoshiApiUtil.kt:77)
 *
 * because its qualifier check reads `Retention.value` off a KSP2 annotation
 * proxy and the proxy does not implement that method (square/moshi#1874). That
 * fix lives only on moshi's master and has no release; leaving the retention
 * implicit keeps the qualifier working - Kotlin's default retention is already
 * RUNTIME, which is what [ManifestResourcesAdapterFactory] matches on - and
 * skips the broken check entirely. Do not add the annotation back.
 */
@JsonQualifier
annotation class ManifestResources

/**
 * Parses a Stremio manifest "resources" array whose entries may be either
 * strings or objects, returning every entry's name string.
 */
class ManifestResourcesAdapter : JsonAdapter<List<String>>() {

    override fun fromJson(reader: JsonReader): List<String>? {
        if (reader.peek() == JsonReader.Token.NULL) {
            return reader.nextNull()
        }
        val raw = reader.readJsonValue() as? List<*> ?: return emptyList()
        val details = raw.mapNotNull { entry ->
            when (entry) {
                is String -> ManifestResource(name = entry)
                is Map<*, *> -> {
                    val name = entry["name"] as? String ?: return@mapNotNull null
                    ManifestResource(
                        name = name,
                        types = (entry["types"] as? List<*>)
                            .orEmpty()
                            .filterIsInstance<String>(),
                        idPrefixes = (entry["idPrefixes"] as? List<*>)
                            ?.filterIsInstance<String>()
                    )
                }
                else -> null
            }
        }
        return ManifestResourceList(details)
    }

    override fun toJson(writer: JsonWriter, value: List<String>?) {
        writer.jsonValue(value)
    }
}

/**
 * Moshi factory that only intercepts fields annotated [ManifestResources], so
 * every other List field keeps its normal adapter.
 */
object ManifestResourcesAdapterFactory : JsonAdapter.Factory {

    override fun create(
        type: Type,
        annotations: Set<Annotation>,
        moshi: Moshi
    ): JsonAdapter<*>? {
        return if (annotations.any { it is ManifestResources }) {
            ManifestResourcesAdapter()
        } else {
            null
        }
    }
}

/**
 * A JSON value that may be written as a number, a float or a string, declared
 * as the [String] the model wants.
 *
 * Used by [MetaPreview.year], which some catalogs (AIOMetadata) send as `2026`
 * and others as `"2026"` — and which the standard String adapter rejects
 * outright when it sees a number ("Expected a string but was NUMBER"). The
 * alternative, declaring the field `Any?`, parses but makes the whole model
 * unstable to Compose: an `Any` property is unprovable, so MetaPreview is
 * inferred unstable, and every composable taking one (the poster tile, the rail
 * above it) is unstable with it and therefore never skippable.
 *
 * Deliberately no `@Retention` here, for the same KSP2 reason recorded above
 * [ManifestResources]: [ScalarStringAdapterFactory] matches on `is ScalarString`
 * rather than reading `Retention.value`, and Kotlin's default retention is
 * already RUNTIME.
 */
@JsonQualifier
annotation class ScalarString

/** Any scalar (string, int, float) read as its wire text; null stays null. */
class ScalarStringAdapter : JsonAdapter<String>() {

    override fun fromJson(reader: JsonReader): String? =
        if (reader.peek() == JsonReader.Token.NULL) {
            reader.nextNull()
        } else {
            reader.nextString()
        }

    override fun toJson(writer: JsonWriter, value: String?) {
        writer.value(value)
    }
}

/**
 * Moshi factory that only intercepts fields annotated [ScalarString], exactly
 * like [ManifestResourcesAdapterFactory] below.
 *
 * Has to be registered on every Moshi instance that builds [MetaPreview]'s
 * adapter — the addon repository's, and the catalog snapshot store's — because
 * a qualifier no factory answers is a hard failure at adapter-construction
 * time, not a silent fallback to the plain String adapter.
 */
object ScalarStringAdapterFactory : JsonAdapter.Factory {

    override fun create(
        type: Type,
        annotations: Set<Annotation>,
        moshi: Moshi
    ): JsonAdapter<*>? {
        return if (annotations.any { it is ScalarString }) {
            ScalarStringAdapter()
        } else {
            null
        }
    }
}

/**
 * Installed addon configuration.
 */
@Immutable
@JsonClass(generateAdapter = true)
data class InstalledAddon(
    val manifestUrl: String,
    val id: String,
    val name: String,
    val resources: List<String>,
    val catalogs: List<ManifestCatalog>,

    /**
     * User-facing addon name override.
     */
    val customName: String? = null,

    /**
     * Cached manifest information.
     */
    val version: String? = null,
    val description: String? = null,
    val types: List<String> = emptyList(),

    /**
     * Addon logo/icon URL from the manifest, used for the tile artwork.
     */
    val logo: String? = null,

    /**
     * Id prefixes this addon's meta resource accepts (from the manifest's
     * idPrefixes declaration), or null when the manifest declares none.
     * Used to order meta probes: prefix-matching addons are asked first so
     * e.g. a TVDB-sourced title resolves from a TVDB addon rather than an
     * IMDB-only one that happens to answer first.
     */
    val idPrefixes: List<String>? = null,

    /**
     * Soft on/off switch: a disabled addon stays installed (and synced and
     * backed up) but every runtime consumer — catalogs, streams, meta
     * probes, search, subtitles — skips it. Defaults to true so JSON saved
     * by older builds (no enabled field) loads as enabled.
     */
    val enabled: Boolean = true,

    /** Per-resource declarations from object-form manifests; empty for legacy
     * string-form manifests, which fall back to manifest-level types/prefixes. */
    val resourceDeclarations: List<ManifestResource> = emptyList(),

    /** SourcePicker Batch D4: capability declaration kept from the manifest. */
    val capabilities: List<String> = emptyList()
) {
    val displayName: String
        get() = customName
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: name
}
