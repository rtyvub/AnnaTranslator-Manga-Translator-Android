package com.mangatranslator.app.webview

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class WebResourceKind {
    DOCUMENT,
    SCRIPT,
    IMAGE,
    STYLESHEET,
    SUBDOCUMENT,
    XHR,
    FONT,
    OTHER
}

data class FilterRuleStats(
    val totalRules: Int,
    val blockedDomainCount: Int,
    val thirdPartyDomainCount: Int,
    val pathRuleCount: Int,
    val exceptionCount: Int,
    val cosmeticRuleCount: Int,
    val hasCustomUpdates: Boolean
)

/**
 * Low-CPU, low-memory ABP / EasyList / EasyPrivacy / Manga Popunder content-blocking engine.
 *
 * Parses standard filter syntax (`||domain^`, `@@||exception^`, path tokens, `$third-party`,
 * `$script`/`$image`/`$subdocument`/`$xmlhttprequest`, `domain=a|~b`, and `##selector` cosmetic rules)
 * into an immutable O(labels) hash-indexed snapshot off the main thread.
 */
class AdBlockEngine {

    internal data class PathRule(
        val pattern: String,
        val anchoredDomain: String? = null,
        val thirdPartyOnly: Boolean? = null,
        val resourceKinds: Set<WebResourceKind>? = null,
        val includeDomains: Set<String> = emptySet(),
        val excludeDomains: Set<String> = emptySet(),
        val anchorToken: String = ""
    )

    internal class FilterIndex(
        val exceptionDomains: Set<String>,
        val exceptionPathRules: List<PathRule>,
        val blockedDomains: Set<String>,
        val blockedThirdPartyDomains: Set<String>,
        val domainScopedPathRules: Map<String, List<PathRule>>,
        val tokenizedPathRules: Map<String, List<PathRule>>,
        val fallbackPathRules: List<PathRule>,
        val globalCosmeticSelectors: List<String>,
        val domainCosmeticSelectors: Map<String, List<String>>,
        val hasCustomUpdates: Boolean
    ) {
        internal class TokenBucketEntry(
            val token: String,
            val rules: List<PathRule>
        )

        val tokenPrefixIndex: Map<Long, List<TokenBucketEntry>> = buildTokenPrefixIndex(tokenizedPathRules)

        val stats: FilterRuleStats = run {
            val domainScopedCount = domainScopedPathRules.values.sumOf { it.size }
            val tokenizedCount = tokenizedPathRules.values.sumOf { it.size }
            val pathCount = domainScopedCount + tokenizedCount + fallbackPathRules.size
            val exceptionCount = exceptionDomains.size + exceptionPathRules.size
            FilterRuleStats(
                totalRules = blockedDomains.size + blockedThirdPartyDomains.size + pathCount + exceptionCount,
                blockedDomainCount = blockedDomains.size,
                thirdPartyDomainCount = blockedThirdPartyDomains.size,
                pathRuleCount = pathCount,
                exceptionCount = exceptionCount,
                cosmeticRuleCount = globalCosmeticSelectors.size + domainCosmeticSelectors.values.sumOf { it.size },
                hasCustomUpdates = hasCustomUpdates
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initStarted = AtomicBoolean(false)
    private val loadLock = Any()
    @Volatile
    private var diskLoaded = false

    @Volatile
    private var activeIndex: FilterIndex = buildFallbackBuiltInIndex()

    fun getStats(): FilterRuleStats = activeIndex.stats

    fun hasLoadedFromDisk(): Boolean = diskLoaded

    fun initializeAsync(context: Context) {
        val appCtx = context.applicationContext
        if (!initStarted.compareAndSet(false, true)) return
        scope.launch {
            loadFromStorageAndAssets(appCtx)
        }
    }

    fun ensureLoadedSync(context: Context) {
        if (diskLoaded) return
        loadFromStorageAndAssets(context.applicationContext)
    }

    suspend fun reloadFromDisk(context: Context): FilterRuleStats = withContext(Dispatchers.IO) {
        loadFromStorageAndAssets(context.applicationContext)
        activeIndex.stats
    }

    /**
     * Fetches updated compact EasyList & EasyPrivacy rules only when explicitly triggered by the user,
     * keeping mobile RAM capped cleanly (~50k rules max) with zero background polling.
     */
    suspend fun updateFilterListsFromWeb(
        context: Context,
        httpClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    ): Result<FilterRuleStats> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val outDir = File(appCtx.filesDir, "adblock").apply { mkdirs() }
            val sources = listOf(
                "easylist_remote.txt" to "https://easylist.to/easylist/easylist.txt",
                "easyprivacy_remote.txt" to "https://easylist.to/easylist/easyprivacy.txt"
            )
            var downloadedCount = 0
            for ((filename, url) in sources) {
                val req = Request.Builder().url(url).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code} fetching $url")
                    val body = resp.body ?: error("Empty body for $url")
                    val targetFile = File(outDir, filename)
                    val tempFile = File(outDir, "$filename.tmp")
                    var kept = 0
                    tempFile.bufferedWriter().use { writer ->
                        body.charStream().buffered().useLines { lines ->
                            for (raw in lines) {
                                if (kept >= MAX_REMOTE_LINES_PER_LIST) break
                                val line = raw.trim()
                                if (line.isEmpty() || line.startsWith('!') || line.startsWith('[')) continue
                                if (line.length > 180) continue
                                // Keep fast domain anchors, path tokens, exceptions, and simple ## selectors (skip heavy regexes)
                                val isRegex = line.startsWith('/') && line.endsWith('/') && line.length > 4
                                if (isRegex || "#@#" in line || "#?#" in line || "##+js" in line) continue
                                writer.write(line)
                                writer.newLine()
                                kept++
                            }
                        }
                    }
                    if (!tempFile.renameTo(targetFile)) {
                        tempFile.copyTo(targetFile, overwrite = true)
                        tempFile.delete()
                    }
                    downloadedCount++
                }
            }
            check(downloadedCount > 0)
            loadFromStorageAndAssets(appCtx)
            activeIndex.stats
        }
    }

    private fun loadFromStorageAndAssets(context: Context) {
        synchronized(loadLock) {
            val builder = RuleIndexBuilder()
            var customUsed = false

            val bundledAssets = listOf(
                "adblock/core_ad_shield.txt",
                "adblock/core_privacy_shield.txt"
            )
            for (assetPath in bundledAssets) {
                runCatching {
                    context.assets.open(assetPath).use { input ->
                        BufferedReader(InputStreamReader(input)).use { reader ->
                            reader.lineSequence().forEach { builder.addLine(it) }
                        }
                    }
                }
            }

            val customDir = File(context.filesDir, "adblock")
            listOf("easylist_remote.txt", "easyprivacy_remote.txt").forEach { fileName ->
                val file = File(customDir, fileName)
                if (file.exists() && file.length() > 0L) {
                    customUsed = true
                    runCatching {
                        file.bufferedReader().useLines { lines ->
                            lines.forEach { builder.addLine(it) }
                        }
                    }
                }
            }

            val built = builder.build(hasCustomUpdates = customUsed)
            if (built.stats.totalRules > 0) {
                activeIndex = built
                diskLoaded = true
            }
        }
    }

    fun loadRulesForTesting(ruleLines: Sequence<String>) {
        val builder = RuleIndexBuilder()
        ruleLines.forEach { builder.addLine(it) }
        activeIndex = builder.build(hasCustomUpdates = false)
    }

    fun isBlockedDomain(host: String?): Boolean {
        val clean = normalizeHost(host) ?: return false
        val index = activeIndex
        if (matchesDomainSet(clean, index.exceptionDomains)) return false
        return matchesDomainSet(clean, index.blockedDomains)
    }

    fun isThirdPartyBlockedDomain(host: String?): Boolean {
        val clean = normalizeHost(host) ?: return false
        val index = activeIndex
        if (matchesDomainSet(clean, index.exceptionDomains)) return false
        return matchesDomainSet(clean, index.blockedDomains) || matchesDomainSet(clean, index.blockedThirdPartyDomains)
    }

    fun shouldBlockRequest(
        requestUrl: String,
        pageUrl: String?,
        allowlist: Set<String>,
        resourceKind: WebResourceKind = inferResourceKind(requestUrl, null, null),
        isMainFrame: Boolean = false
    ): Boolean {
        val parsedReq = runCatching { URI(requestUrl) }.getOrNull() ?: return false
        val scheme = parsedReq.scheme?.lowercase() ?: return false
        if (scheme == "data" || scheme == "blob" || scheme == "file" || scheme == "about") return false

        val reqHost = normalizeHost(parsedReq.host) ?: return false
        val pageHost = pageUrl?.let { raw ->
            runCatching { normalizeHost(URI(raw).host) }.getOrNull()
        }

        if (isHostAllowlisted(pageHost, allowlist) || isHostAllowlisted(reqHost, allowlist)) {
            return false
        }

        val index = activeIndex
        val lowerUrl = requestUrl.lowercase()
        val reqReg = extractRegistrableDomain(reqHost)
        val pageReg = pageHost?.let { extractRegistrableDomain(it) }
        val isThirdParty = pageReg != null && reqReg != pageReg

        // 1. Evaluate allow/exception rules first (never break CDNs, Cloudflare challenges, or fonts)
        if (matchesDomainSet(reqHost, index.exceptionDomains)) {
            return false
        }
        for (exc in index.exceptionPathRules) {
            if (matchesPathRule(exc, lowerUrl, reqHost, pageHost, isThirdParty, resourceKind)) {
                return false
            }
        }

        // 2. Domain-level blocking (`||domain^` and `||domain^$third-party`)
        val domainBlocked = matchesDomainSet(reqHost, index.blockedDomains) ||
            (isThirdParty && matchesDomainSet(reqHost, index.blockedThirdPartyDomains))
        if (domainBlocked) {
            return true
        }

        // Never block top-level main document solely by generic image/path heuristics unless it matched domain rules above
        // or explicit main-frame popup redirect rules checked separately.
        if (isMainFrame) {
            for (rule in index.domainScopedPathRules[reqHost].orEmpty()) {
                if (matchesPathRule(rule, lowerUrl, reqHost, pageHost, isThirdParty, resourceKind)) return true
            }
            return false
        }

        // 3. Protect regular comic image files on non-ad CDN domains from overly eager keyword false-positives
        if (resourceKind == WebResourceKind.IMAGE) {
            val lowerPath = (parsedReq.rawPath ?: "").lowercase()
            val explicitPixelOrAdImage = "/pagead/" in lowerPath ||
                "/ads/banner" in lowerPath ||
                "/ad-banner" in lowerPath ||
                "/ads/deliver" in lowerPath ||
                "/tracking-pixel" in lowerPath ||
                "/pixel.gif" in lowerPath ||
                (isThirdParty && (
                    "/delivery/ck.php" in lowerPath ||
                        "/afr.php" in lowerPath ||
                        "/avw.php" in lowerPath ||
                        "?zoneid=" in lowerUrl ||
                        "&zoneid=" in lowerUrl
                    ))
            if (!explicitPixelOrAdImage) {
                // Still check domain-specific path rules if the CDN host itself has scoped rules
                checkDomainScopedRules(index, reqHost, lowerUrl, pageHost, isThirdParty, resourceKind)?.let {
                    if (it) return true
                }
                return false
            }
        }

        // 4. Domain-scoped path rules (`||domain/path`)
        checkDomainScopedRules(index, reqHost, lowerUrl, pageHost, isThirdParty, resourceKind)?.let {
            if (it) return true
        }

        // 5. O(url.length) 4-char prefix lookup into tokenized path rules (zero full-map scan)
        if (index.tokenPrefixIndex.isNotEmpty() && lowerUrl.length >= 4) {
            if (matchesTokenPrefixIndex(index.tokenPrefixIndex, lowerUrl, reqHost, pageHost, isThirdParty, resourceKind)) {
                return true
            }
        }

        for (rule in index.fallbackPathRules) {
            if (matchesPathRule(rule, lowerUrl, reqHost, pageHost, isThirdParty, resourceKind)) {
                return true
            }
        }

        return false
    }

    private fun matchesTokenPrefixIndex(
        prefixIndex: Map<Long, List<FilterIndex.TokenBucketEntry>>,
        lowerUrl: String,
        reqHost: String,
        pageHost: String?,
        isThirdParty: Boolean,
        resourceKind: WebResourceKind
    ): Boolean {
        val len = lowerUrl.length
        var i = 0
        while (i <= len - 4) {
            val c0 = lowerUrl[i]
            if (!c0.isLetterOrDigit()) {
                i++
                continue
            }
            val c1 = lowerUrl[i + 1]
            if (!c1.isLetterOrDigit()) {
                i += 2
                continue
            }
            val c2 = lowerUrl[i + 2]
            if (!c2.isLetterOrDigit()) {
                i += 3
                continue
            }
            val c3 = lowerUrl[i + 3]
            if (!c3.isLetterOrDigit()) {
                i += 4
                continue
            }
            val key = packFourChars(c0, c1, c2, c3)
            val bucket = prefixIndex[key]
            if (bucket != null) {
                for (entry in bucket) {
                    if (lowerUrl.startsWith(entry.token, startIndex = i)) {
                        for (rule in entry.rules) {
                            if (matchesPathRule(rule, lowerUrl, reqHost, pageHost, isThirdParty, resourceKind)) {
                                return true
                            }
                        }
                    }
                }
            }
            i++
        }
        return false
    }

    fun extraCosmeticSelectorsForHost(pageHost: String?): String {
        val index = activeIndex
        val clean = normalizeHost(pageHost)
        val combined = LinkedHashSet<String>()
        if (clean != null) {
            var start = 0
            while (true) {
                val candidate = if (start == 0) clean else clean.substring(start)
                index.domainCosmeticSelectors[candidate]?.let { combined.addAll(it) }
                val nextDot = clean.indexOf('.', start)
                if (nextDot == -1) break
                start = nextDot + 1
            }
        }
        // Keep all matching domain selectors first, then append up to MAX_GLOBAL_COSMETIC_SELECTORS global rules
        var globalAdded = 0
        for (selector in index.globalCosmeticSelectors) {
            if (globalAdded >= MAX_GLOBAL_COSMETIC_SELECTORS) break
            if (combined.add(selector)) {
                globalAdded++
            }
        }
        return combined.joinToString(", ")
    }

    private fun checkDomainScopedRules(
        index: FilterIndex,
        reqHost: String,
        lowerUrl: String,
        pageHost: String?,
        isThirdParty: Boolean,
        kind: WebResourceKind
    ): Boolean? {
        var start = 0
        while (true) {
            val candidate = if (start == 0) reqHost else reqHost.substring(start)
            val scoped = index.domainScopedPathRules[candidate]
            if (scoped != null) {
                for (rule in scoped) {
                    if (matchesPathRule(rule, lowerUrl, reqHost, pageHost, isThirdParty, kind)) {
                        return true
                    }
                }
            }
            val nextDot = reqHost.indexOf('.', start)
            if (nextDot == -1) break
            start = nextDot + 1
        }
        return null
    }

    private fun matchesPathRule(
        rule: PathRule,
        lowerUrl: String,
        reqHost: String,
        pageHost: String?,
        isThirdParty: Boolean,
        kind: WebResourceKind
    ): Boolean {
        if (rule.thirdPartyOnly == true && !isThirdParty) return false
        if (rule.thirdPartyOnly == false && isThirdParty) return false
        if (rule.resourceKinds != null && kind !in rule.resourceKinds) return false

        if (rule.includeDomains.isNotEmpty()) {
            val hostToCheck = pageHost ?: reqHost
            if (!matchesDomainSet(hostToCheck, rule.includeDomains)) return false
        }
        if (rule.excludeDomains.isNotEmpty() && pageHost != null) {
            if (matchesDomainSet(pageHost, rule.excludeDomains)) return false
        }

        if (rule.anchoredDomain != null && !matchesSingleDomain(reqHost, rule.anchoredDomain)) {
            return false
        }

        return rule.pattern.isEmpty() || rule.pattern in lowerUrl
    }

    private fun buildFallbackBuiltInIndex(): FilterIndex {
        val builder = RuleIndexBuilder()
        listOf(
            "||doubleclick.net^",
            "||googleadservices.com^",
            "||googlesyndication.com^",
            "||googletagmanager.com^",
            "||google-analytics.com^",
            "||analytics.google.com^",
            "||pubmatic.com^",
            "||rubiconproject.com^",
            "||openx.net^",
            "||criteo.com^",
            "||criteo.net^",
            "||taboola.com^",
            "||outbrain.com^",
            "||popads.net^",
            "||popcash.net^",
            "||exoclick.com^",
            "||exosrv.com^",
            "||magsrv.com^",
            "||realsrv.com^",
            "||tsyndicate.com^",
            "||propellerads.com^",
            "||propu.sh^",
            "||monetag.com^",
            "||adsterra.com^",
            "||highperformanceformat.com^",
            "||topcreativeformat.com^",
            "||profitablecpmrate.com^",
            "||highcpmgate.com^",
            "||clickadu.com^",
            "||hilltopads.net^",
            "||hilltopads.com^",
            "||mgid.com^",
            "||adskeeper.co.uk^",
            "||adskeeper.com^",
            "||revcontent.com^",
            "||admaven.com^",
            "||acscdn.com^",
            "||alwingulla.com^",
            "||onclickalgo.com^",
            "||onclickmax.com^",
            "||adspyglass.com^",
            "||plugrush.com^",
            "||juicyads.com^",
            "||jads.co^",
            "||trafficjunky.net^",
            "||trafficjunky.com^",
            "||trafficstars.com^",
            "||eroadvertising.com^",
            "||traffichaus.com^",
            "||pemsrv.com^",
            "||syndication.realsrv.com^",
            "||clickadilla.com^",
            "||adxad.com^",
            "||pushub.net^",
            "||notifpush.com^",
            "||crakrevenue.com^",
            "||adtng.com^",
            "||a-ads.com^",
            "||ads-pixiv.net^",
            "||pixon.ads-pixiv.net^",
            "||imp.pixiv.net^",
            "||d.pixiv.org^",
            "||i-mobile.co.jp^",
            "||nend.net^",
            "||microad.jp^",
            "||fluct.jp^",
            "||genieesspv.jp^",
            "||adingo.jp^",
            "||gmossp-sp.jp^",
            "||ad-stir.com^",
            "||im-apps.net^",
            "||adf.ly^",
            "||ouo.io^",
            "||linkvertise.com^",
            "||clarity.ms^",
            "||hotjar.com^",
            "||connect.facebook.net^",
            "||pixel.facebook.com^"
        ).forEach { builder.addLine(it) }
        return builder.build(hasCustomUpdates = false)
    }

    internal class RuleIndexBuilder {
        private val exceptionDomains = HashSet<String>(64)
        private val exceptionPathRules = ArrayList<PathRule>(64)
        private val blockedDomains = HashSet<String>(512)
        private val blockedThirdPartyDomains = HashSet<String>(256)
        private val domainScopedPathRules = HashMap<String, MutableList<PathRule>>()
        private val tokenizedPathRules = HashMap<String, MutableList<PathRule>>()
        private val fallbackPathRules = ArrayList<PathRule>()
        private val globalCosmeticSelectors = LinkedHashSet<String>()
        private val domainCosmeticSelectors = HashMap<String, MutableSet<String>>()

        fun addLine(rawLine: String) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('!') || line.startsWith('[')) return

            // Cosmetic rules (`##selector` or `domain1,domain2##selector`)
            val cosmeticIdx = line.indexOf("##")
            if (cosmeticIdx != -1) {
                val selector = line.substring(cosmeticIdx + 2).trim()
                if (selector.isEmpty() || selector.startsWith("+js(")) return
                val domainsPart = line.substring(0, cosmeticIdx).trim()
                if (domainsPart.isEmpty()) {
                    globalCosmeticSelectors.add(selector)
                } else {
                    domainsPart.split(',').forEach { dom ->
                        val cleanDom = normalizeHost(dom) ?: return@forEach
                        if (!cleanDom.startsWith("~")) {
                            domainCosmeticSelectors.getOrPut(cleanDom) { LinkedHashSet() }.add(selector)
                        }
                    }
                }
                return
            }

            if ("#@#" in line || "#?#" in line) return

            val isException = line.startsWith("@@")
            val body = if (isException) line.substring(2) else line
            if (body.isEmpty()) return

            val dollarIdx = body.lastIndexOf('$')
            val patternPart: String
            val optionsPart: String
            if (dollarIdx > 0 && !body.substring(dollarIdx).contains('/')) {
                patternPart = body.substring(0, dollarIdx)
                optionsPart = body.substring(dollarIdx + 1)
            } else {
                patternPart = body
                optionsPart = ""
            }

            val parsedOptions = parseOptions(optionsPart) ?: return

            // Fast pure-domain anchor rule: `||example.com^`
            if (patternPart.startsWith("||")) {
                val rest = patternPart.substring(2)
                val endMarker = rest.indexOfFirst { it == '^' || it == '/' }
                val hostPart = (if (endMarker == -1) rest else rest.substring(0, endMarker))
                    .lowercase().removePrefix("www.")
                val remainder = if (endMarker == -1) "" else rest.substring(endMarker)
                if (hostPart.isBlank() || '*' in hostPart) return

                val isPureDomain = (remainder.isEmpty() || remainder == "^") &&
                    parsedOptions.resourceKinds == null &&
                    parsedOptions.includeDomains.isEmpty() &&
                    parsedOptions.excludeDomains.isEmpty()

                if (isPureDomain) {
                    if (isException) {
                        exceptionDomains.add(hostPart)
                    } else if (parsedOptions.thirdPartyOnly == true) {
                        blockedThirdPartyDomains.add(hostPart)
                    } else if (parsedOptions.thirdPartyOnly == null) {
                        blockedDomains.add(hostPart)
                    } else {
                        val rule = PathRule(
                            pattern = "",
                            anchoredDomain = hostPart,
                            thirdPartyOnly = parsedOptions.thirdPartyOnly
                        )
                        domainScopedPathRules.getOrPut(hostPart) { ArrayList() }.add(rule)
                    }
                    return
                }

                val cleanPath = remainder.removePrefix("^").trim('*').lowercase()
                val rule = PathRule(
                    pattern = cleanPath,
                    anchoredDomain = hostPart,
                    thirdPartyOnly = parsedOptions.thirdPartyOnly,
                    resourceKinds = parsedOptions.resourceKinds,
                    includeDomains = parsedOptions.includeDomains,
                    excludeDomains = parsedOptions.excludeDomains
                )
                if (isException) {
                    exceptionPathRules.add(rule)
                } else {
                    domainScopedPathRules.getOrPut(hostPart) { ArrayList() }.add(rule)
                }
                return
            }

            // Generic path/substring rule (`|http...` or `/path/ad*`)
            val cleanPattern = patternPart
                .removePrefix("|")
                .removeSuffix("|")
                .removeSuffix("^")
                .trim('*')
                .lowercase()
            if (cleanPattern.length < 4 || '*' in cleanPattern) return

            val anchor = extractLongestToken(cleanPattern)
            val rule = PathRule(
                pattern = cleanPattern,
                thirdPartyOnly = parsedOptions.thirdPartyOnly,
                resourceKinds = parsedOptions.resourceKinds,
                includeDomains = parsedOptions.includeDomains,
                excludeDomains = parsedOptions.excludeDomains,
                anchorToken = anchor
            )
            if (isException) {
                exceptionPathRules.add(rule)
            } else if (anchor.length >= 4) {
                tokenizedPathRules.getOrPut(anchor) { ArrayList() }.add(rule)
            } else {
                fallbackPathRules.add(rule)
            }
        }

        private data class ParsedOptions(
            val thirdPartyOnly: Boolean?,
            val resourceKinds: Set<WebResourceKind>?,
            val includeDomains: Set<String>,
            val excludeDomains: Set<String>
        )

        private fun parseOptions(raw: String): ParsedOptions? {
            if (raw.isBlank()) return ParsedOptions(null, null, emptySet(), emptySet())
            var thirdParty: Boolean? = null
            var kinds: MutableSet<WebResourceKind>? = null
            val includes = HashSet<String>()
            val excludes = HashSet<String>()

            for (tokRaw in raw.split(',')) {
                val tok = tokRaw.trim().lowercase()
                if (tok.isEmpty()) continue
                when {
                    tok == "third-party" || tok == "3p" -> thirdParty = true
                    tok == "~third-party" || tok == "first-party" || tok == "1p" -> thirdParty = false
                    tok == "script" -> (kinds ?: HashSet<WebResourceKind>().also { kinds = it }).add(WebResourceKind.SCRIPT)
                    tok == "image" -> (kinds ?: HashSet<WebResourceKind>().also { kinds = it }).add(WebResourceKind.IMAGE)
                    tok == "stylesheet" -> (kinds ?: HashSet<WebResourceKind>().also { kinds = it }).add(WebResourceKind.STYLESHEET)
                    tok == "subdocument" -> (kinds ?: HashSet<WebResourceKind>().also { kinds = it }).add(WebResourceKind.SUBDOCUMENT)
                    tok == "xmlhttprequest" || tok == "xhr" -> (kinds ?: HashSet<WebResourceKind>().also { kinds = it }).add(WebResourceKind.XHR)
                    tok == "font" -> (kinds ?: HashSet<WebResourceKind>().also { kinds = it }).add(WebResourceKind.FONT)
                    tok == "popup" || tok == "popunder" -> {
                        (kinds ?: HashSet<WebResourceKind>().also { kinds = it }).add(WebResourceKind.DOCUMENT)
                    }
                    tok.startsWith("domain=") -> {
                        tok.removePrefix("domain=").split('|').forEach { d ->
                            val clean = normalizeHost(d.removePrefix("~")) ?: return@forEach
                            if (d.startsWith("~")) excludes.add(clean) else includes.add(clean)
                        }
                    }
                    tok == "badfilter" -> return null
                }
            }
            return ParsedOptions(thirdParty, kinds, includes, excludes)
        }

        private fun extractLongestToken(pattern: String): String {
            var best = ""
            var start = -1
            for (i in pattern.indices) {
                val ch = pattern[i]
                if (ch.isLetterOrDigit()) {
                    if (start == -1) start = i
                } else if (start != -1) {
                    if (i - start > best.length) best = pattern.substring(start, i)
                    start = -1
                }
            }
            if (start != -1 && pattern.length - start > best.length) {
                best = pattern.substring(start)
            }
            return best
        }

        fun build(hasCustomUpdates: Boolean): FilterIndex {
            return FilterIndex(
                exceptionDomains = exceptionDomains,
                exceptionPathRules = exceptionPathRules,
                blockedDomains = blockedDomains,
                blockedThirdPartyDomains = blockedThirdPartyDomains,
                domainScopedPathRules = domainScopedPathRules,
                tokenizedPathRules = tokenizedPathRules,
                fallbackPathRules = fallbackPathRules,
                globalCosmeticSelectors = globalCosmeticSelectors.toList(),
                domainCosmeticSelectors = domainCosmeticSelectors.mapValues { it.value.toList() },
                hasCustomUpdates = hasCustomUpdates
            )
        }
    }

    companion object {
        private const val MAX_REMOTE_LINES_PER_LIST = 75_000
        private const val MAX_GLOBAL_COSMETIC_SELECTORS = 220

        private fun packFourChars(c0: Char, c1: Char, c2: Char, c3: Char): Long {
            return (c0.code.toLong() shl 48) or
                (c1.code.toLong() shl 32) or
                (c2.code.toLong() shl 16) or
                c3.code.toLong()
        }

        internal fun buildTokenPrefixIndex(
            tokenizedPathRules: Map<String, List<PathRule>>
        ): Map<Long, List<FilterIndex.TokenBucketEntry>> {
            if (tokenizedPathRules.isEmpty()) return emptyMap()
            val buckets = HashMap<Long, MutableList<FilterIndex.TokenBucketEntry>>(tokenizedPathRules.size)
            for ((token, rules) in tokenizedPathRules) {
                if (token.length < 4) continue
                val key = packFourChars(token[0], token[1], token[2], token[3])
                buckets.getOrPut(key) { ArrayList(2) }
                    .add(FilterIndex.TokenBucketEntry(token, rules))
            }
            return buckets
        }

        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp", "ico", "svg")
        private val SECOND_LEVEL_PUBLIC_SUFFIXES = setOf(
            "co.uk", "org.uk", "ac.uk", "com.au", "net.au", "org.au",
            "co.jp", "ne.jp", "or.jp", "co.in", "net.in", "org.in",
            "com.br", "com.mx", "co.kr", "com.tw", "com.hk", "co.id",
            "co.za", "com.sg", "com.ph", "com.vn", "co.th"
        )

        fun normalizeHost(host: String?): String? {
            val cleaned = host?.trim()?.lowercase()?.removePrefix("www.") ?: return null
            return cleaned.takeIf { it.isNotBlank() }
        }

        fun extractRegistrableDomain(host: String?): String {
            val clean = normalizeHost(host) ?: return ""
            val parts = clean.split('.').filter { it.isNotBlank() }
            if (parts.size <= 2) return clean
            val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
            return if (lastTwo in SECOND_LEVEL_PUBLIC_SUFFIXES && parts.size >= 3) {
                "${parts[parts.size - 3]}.$lastTwo"
            } else {
                lastTwo
            }
        }

        fun matchesDomainSet(host: String?, domainSet: Set<String>): Boolean {
            if (domainSet.isEmpty()) return false
            val clean = normalizeHost(host) ?: return false
            var start = 0
            while (true) {
                val candidate = if (start == 0) clean else clean.substring(start)
                if (candidate in domainSet) return true
                val nextDot = clean.indexOf('.', start)
                if (nextDot == -1) break
                start = nextDot + 1
            }
            return false
        }

        fun matchesSingleDomain(host: String?, domain: String): Boolean {
            val cleanHost = normalizeHost(host) ?: return false
            val cleanDom = normalizeHost(domain) ?: return false
            return cleanHost == cleanDom || cleanHost.endsWith(".$cleanDom")
        }

        fun isHostAllowlisted(host: String?, allowlist: Set<String>): Boolean {
            if (host.isNullOrBlank() || allowlist.isEmpty()) return false
            return matchesDomainSet(host, allowlist)
        }

        fun inferResourceKind(
            requestUrl: String,
            acceptHeader: String?,
            secFetchDest: String?
        ): WebResourceKind {
            val dest = secFetchDest?.lowercase()?.trim()
            when (dest) {
                "script" -> return WebResourceKind.SCRIPT
                "image" -> return WebResourceKind.IMAGE
                "style" -> return WebResourceKind.STYLESHEET
                "iframe", "frame", "object", "embed" -> return WebResourceKind.SUBDOCUMENT
                "font" -> return WebResourceKind.FONT
                "document" -> return WebResourceKind.DOCUMENT
            }
            val lowerUrl = requestUrl.lowercase()
            val path = lowerUrl.substringBefore('?').substringBefore('#')
            val ext = path.substringAfterLast('.', "")
            return when {
                ext == "js" || ext == "mjs" -> WebResourceKind.SCRIPT
                ext == "css" -> WebResourceKind.STYLESHEET
                ext in IMAGE_EXTENSIONS -> WebResourceKind.IMAGE
                ext in setOf("woff", "woff2", "ttf", "otf") -> WebResourceKind.FONT
                acceptHeader?.contains("text/css", ignoreCase = true) == true -> WebResourceKind.STYLESHEET
                acceptHeader?.contains("image/", ignoreCase = true) == true -> WebResourceKind.IMAGE
                else -> WebResourceKind.OTHER
            }
        }
    }
}
