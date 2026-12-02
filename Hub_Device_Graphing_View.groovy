import groovy.transform.Field
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

@Field static ConcurrentHashMap<String, String> CHILD_STATIC_CACHE = new ConcurrentHashMap<String, String>()
@Field static final String CHILD_STATIC_VERSION = "s22"
@Field static final Pattern DEVICE_KEY_PATTERN = ~/^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+$/
@Field static final Pattern HEX_COLOR_PATTERN = ~/^#[0-9a-fA-F]{6}$/
@Field static final Pattern CSS_HEIGHT_PATTERN = ~/^\d+(\.\d+)?(px|%|vh|rem|em)?$/
@Field static final Pattern ISO_DATE_PATTERN = ~/^\d{4}-\d{2}-\d{2}$/
@Field static final Pattern UNSAFE_LABEL_CHARS_PATTERN = ~/[\r\n<>]/
@Field static final Pattern LOG_TOKEN_REDACT_PATTERN = Pattern.compile('(?i)(access_token|editor_key|token|api_key|apikey|secret|password|authorization)=([^\\s&",;\']+)')

definition(
    name: "Hub Device Graphing View",
    namespace: "rcHubDeviceGraph",
    author: "Rasmus Christiansen",
    parent: "rcHubDeviceGraph:Hub Device Graphing",
    description: "Child Graph View sub-app for configuring, previewing, and rendering interactive Fullscreen and multi-graph SVG views for Hub Device Graphing.",
    category: "Utility",
    iconUrl: "",
    iconX2Url: "",
    installOnOpen: true,
    oauth: true
)

preferences {
    page(name: "childMainPage")
}

mappings {
    path("/fullscreen") { action: [GET: "renderCompactFullscreenEndpoint"] }
    path("/svg") { action: [GET: "renderCompactSvgEndpoint"] }
    path("/api/file") { action: [GET: "handleApiGetMetricFile"] }
    path("/api/filesBatch") { action: [GET: "handleApiGetMetricFilesBatch"] }
    path("/api/asset") { action: [GET: "handleApiChildStaticAsset"] }
    path("/api/live") { action: [GET: "handleChildApiLive"] }
    path("/api/updateConfig") { action: [POST: "handleApiUpdateConfig"] }
}

String getCachedChildStaticString(String cacheKey, Closure<String> generator) {
    String versionedKey = "${cacheKey}_${CHILD_STATIC_VERSION}"
    String cached = CHILD_STATIC_CACHE.get(versionedKey)
    if (cached != null) {
        return cached
    }
    String raw = generator.call() ?: ""
    String compacted = raw.readLines().collect { it.trim() }.findAll { it }.join("\n")
    CHILD_STATIC_CACHE.put(versionedKey, compacted)
    return compacted
}

String normalizeHeightSetting(def rawInput, String fallback = "320px") {
    String trimmed = (rawInput != null ? rawInput.toString() : "").trim()
    if (!trimmed) return fallback
    def m = (trimmed.toLowerCase() =~ /^(-?\d+(?:\.\d+)?)\s*(px|%|vh|rem|em)?$/)
    if (!m.matches()) return fallback
    double numVal = 320.0d
    try {
        numVal = Double.parseDouble(m.group(1))
    } catch (Exception ignored) {
        return fallback
    }
    String unit = (m.group(2) ?: "px").toLowerCase()
    if (unit == "%") {
        double clampedPct = Math.max(0.0d, Math.min(100.0d, numVal))
        long roundedInt = Math.round(clampedPct)
        if (Math.abs(clampedPct - roundedInt) < 0.001d) {
            return "${roundedInt}%"
        }
        return "${BigDecimal.valueOf(clampedPct).setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()}%"
    } else if (unit == "px") {
        long clampedPx = Math.max(100L, Math.min(10000L, Math.round(numVal)))
        return "${clampedPx}px"
    } else if (unit == "vh") {
        long clampedVh = Math.max(0L, Math.min(100L, Math.round(numVal)))
        return "${clampedVh}vh"
    }
    long clampedOther = Math.max(1L, Math.min(1000L, Math.round(numVal)))
    return "${clampedOther}${unit}"
}

String sanitizeLogMessage(def rawMsg) {
    String s = (rawMsg != null) ? rawMsg.toString() : ""
    if (!s) return ""
    String clean = s.replaceAll(LOG_TOKEN_REDACT_PATTERN, '$1=[REDACTED]')
    String tok = (state?.accessToken ?: "").toString()
    if (tok.length() >= 8 && clean.contains(tok)) {
        clean = clean.replace(tok, "[REDACTED]")
    }
    String edKey = (state?.editorKey ?: "").toString()
    if (edKey.length() >= 8 && clean.contains(edKey)) {
        clean = clean.replace(edKey, "[REDACTED]")
    }
    return clean
}

void debugLog(String msg) {
    try {
        if (parent?.isDebugEnabled() == true) {
            log.debug("[Hub Device Graphing View #${app.id}] ${sanitizeLogMessage(msg)}")
        }
    } catch (Exception ignored) {}
}

void warnLog(String msg) {
    log.warn("[Hub Device Graphing View #${app.id}] ${sanitizeLogMessage(msg)}")
}

void errorLog(String msg) {
    log.error("[Hub Device Graphing View #${app.id}] ${sanitizeLogMessage(msg)}")
}

Boolean isConstantTimeTokenValid(String providedToken) {
    String expectedToken = state.accessToken as String
    if (!expectedToken || !providedToken) return false
    try {
        return MessageDigest.isEqual(expectedToken.getBytes("UTF-8"), providedToken.getBytes("UTF-8"))
    } catch (Exception e) {
        return false
    }
}

Boolean isEditorKeyValid(String providedKey) {
    String expectedKey = state.editorKey as String
    if (!expectedKey || !providedKey) return false
    try {
        return MessageDigest.isEqual(expectedKey.getBytes("UTF-8"), providedKey.getBytes("UTF-8"))
    } catch (Exception e) {
        return false
    }
}

void installed() {
    debugLog("installed() called.")
    state.installCommitted = true
    ensureToken()
    initialize()
}

void updated() {
    debugLog("updated() called.")
    state.installCommitted = true
    ensureToken()
    initialize()
}

void uninstalled() {
    debugLog("uninstalled() called.")
    try {
        parent?.removeCachedChildViewEntry(app.id as Long)
    } catch (Exception ignored) {}
}

void initialize() {
    Map cfg = getEffectiveConfig()
    if (cfg.label && app.label != cfg.label) {
        app.updateLabel(cfg.label.toString())
    }
}

void ensureToken() {
    if (!state.accessToken) {
        try {
            createAccessToken()
            debugLog("OAuth access token generated for Child Sub-App.")
        } catch (Exception e) {
            warnLog("Failed to generate OAuth token (verify OAuth is enabled on Hub Device Graphing View in Apps Code): ${e.message}")
        }
    }
    if (!state.editorKey) {
        state.editorKey = UUID.randomUUID().toString().replace("-", "")
    }
}

void regenerateChildToken() {
    try {
        state.accessToken = null
        state.editorKey = UUID.randomUUID().toString().replace("-", "")
        createAccessToken()
        debugLog("OAuth token and editor key rotated for Child Sub-App.")
    } catch (Exception e) {
        warnLog("Failed to rotate Child Sub-App OAuth token: ${e.message}")
    }
}

Map saveViewConfigFromParent(def reqData, Integer viewNum) {
    ensureToken()
    state.viewNumber = viewNum
    Map cfg = sanitizeViewConfigPayload(reqData, null, viewNum)
    String initialLabel = (cfg.label ?: "Graph View #${viewNum}").toString()
    cfg.label = initialLabel
    state.viewConfig = cfg
    app.updateLabel(initialLabel)
    initialize()
    return cfg
}

Map sanitizeViewConfigPayload(def reqData, Map existingCfg = null, Integer viewNum = 1) {
    Map base = existingCfg ?: [:]
    Map<String, String> validMetricsMap = parent.buildActiveMetricOptions() ?: [:]
    Set<String> validMetricKeys = validMetricsMap.keySet()

    def rawMetrics = reqData?.metrics != null ? reqData.metrics : (base.metrics != null ? base.metrics : [])
    List<String> metricsList = (rawMetrics instanceof List)
        ? rawMetrics.collect { it.toString().trim() }.findAll { validMetricKeys.contains(it) }
        : rawMetrics.toString().split(",").collect { it.trim() }.findAll { validMetricKeys.contains(it) }

    def rawOrder = reqData?.metricOrder != null ? reqData.metricOrder : (base.metricOrder ?: [])
    List<String> orderList = (rawOrder instanceof List)
        ? rawOrder.collect { it.toString().trim() }.findAll { validMetricKeys.contains(it) }
        : []
    validMetricKeys.each { String k ->
        if (!orderList.contains(k)) orderList << k
    }

    Map<String, String> cleanColors = [:]
    def rawColors = (reqData?.colors instanceof Map) ? reqData.colors : (base.colors instanceof Map ? base.colors : [:])
    rawColors.each { k, v ->
        String keyStr = k.toString().trim()
        String valStr = v.toString().trim()
        if (validMetricKeys.contains(keyStr) && (valStr ==~ HEX_COLOR_PATTERN)) {
            cleanColors[keyStr] = valStr
        }
    }

    Map<String, String> cleanLabels = [:]
    def rawLabels = (reqData?.labels instanceof Map) ? reqData.labels : (base.labels instanceof Map ? base.labels : [:])
    rawLabels.each { k, v ->
        String keyStr = k.toString().trim()
        String valStr = v?.toString()?.replaceAll(UNSAFE_LABEL_CHARS_PATTERN, "")?.trim()?.take(60) ?: ""
        if (validMetricKeys.contains(keyStr) && valStr) {
            cleanLabels[keyStr] = valStr
        }
    }

    String rawHeight = (reqData?.height != null ? reqData.height : (base.height ?: "320px")).toString().trim()
    String safeHeight = normalizeHeightSetting(rawHeight, "320px")

    int parsedCols = 1
    try {
        parsedCols = Integer.parseInt((reqData?.cols ?: base.cols ?: "1").toString().trim())
    } catch (Exception ignored) {}
    String safeCols = Math.min(Math.max(parsedCols, 1), 10).toString()

    String rawSmoothing = (reqData?.smoothing ?: base.smoothing ?: "off").toString().trim().toLowerCase()
    String safeSmoothing = ["off", "light", "medium", "high"].contains(rawSmoothing) ? rawSmoothing : "off"

    String rawPreset = (reqData?.preset ?: base.preset ?: "month").toString().trim().toLowerCase()
    String safePreset = ["day", "week", "month", "year", "custom"].contains(rawPreset) ? rawPreset : "month"

    String rawFromDate = (reqData?.fromDate != null ? reqData.fromDate : (base.fromDate ?: "")).toString().trim()
    String safeFromDate = (rawFromDate ==~ ISO_DATE_PATTERN) ? rawFromDate : ""

    String rawToDate = (reqData?.toDate != null ? reqData.toDate : (base.toDate ?: "")).toString().trim()
    String safeToDate = (rawToDate ==~ ISO_DATE_PATTERN) ? rawToDate : ""

    String rawGran = (reqData?.granularity ?: base.granularity ?: "60").toString().trim()
    String safeGran = ["1", "5", "15", "60"].contains(rawGran) ? rawGran : "60"

    String rawYScale = (reqData?.yScale ?: base.yScale ?: "adjusted").toString().trim().toLowerCase()
    String safeYScale = ["full", "adjusted"].contains(rawYScale) ? rawYScale : "adjusted"

    String rawTheme = (reqData?.theme ?: base.theme ?: "auto").toString().trim().toLowerCase()
    String safeTheme = ["auto", "light", "dark"].contains(rawTheme) ? rawTheme : "auto"

    String safeShowTitles = ((reqData?.showTitles != null ? reqData.showTitles : (base.showTitles ?: "true")).toString().trim().toLowerCase() == "false") ? "false" : "true"
    String safeShowStats = ((reqData?.showStats != null ? reqData.showStats : (base.showStats ?: "true")).toString().trim().toLowerCase() == "false") ? "false" : "true"
    String safeZoom = ((reqData?.zoom != null ? reqData.zoom : (base.zoom ?: "false")).toString().trim().toLowerCase() == "true") ? "true" : "false"
    String safeSyncScrub = ((reqData?.syncScrub != null ? reqData.syncScrub : (base.syncScrub ?: "true")).toString().trim().toLowerCase() == "false") ? "false" : "true"

    String rawViewLabel = (reqData?.label != null ? reqData.label : base.label)?.toString()?.replaceAll(UNSAFE_LABEL_CHARS_PATTERN, "")?.trim()?.take(100)
    String finalLabel = rawViewLabel ?: "Graph View #${viewNum}".take(100)

    return [
        viewNumber : viewNum,
        label      : finalLabel,
        metrics    : metricsList,
        metricOrder: orderList,
        preset     : safePreset,
        fromDate   : safeFromDate,
        toDate     : safeToDate,
        granularity: safeGran,
        smoothing  : safeSmoothing,
        yScale     : safeYScale,
        showTitles : safeShowTitles,
        showStats  : safeShowStats,
        theme      : safeTheme,
        cols       : safeCols,
        height     : safeHeight,
        zoom       : safeZoom,
        syncScrub  : safeSyncScrub,
        colors     : cleanColors,
        labels     : cleanLabels,
        updatedAt  : now()
    ]
}

Map buildViewUrlsForChild(Long childId, String childToken, Map cfg) {
    String tokenParam = "access_token=${URLEncoder.encode((childToken ?: '').toString(), 'UTF-8')}"
    List<String> metrics = (cfg.metrics instanceof List) ? cfg.metrics.findAll { it != null && (it.toString() ==~ DEVICE_KEY_PATTERN) } : []
    String metricsStr = URLEncoder.encode(metrics.join(","), "UTF-8")
    String preset = URLEncoder.encode((cfg.preset ?: "month").toString(), "UTF-8")
    String fromDate = URLEncoder.encode((cfg.fromDate ?: "").toString(), "UTF-8")
    String toDate = URLEncoder.encode((cfg.toDate ?: "").toString(), "UTF-8")
    String gran = URLEncoder.encode((cfg.granularity ?: "60").toString(), "UTF-8")
    String smoothing = URLEncoder.encode((cfg.smoothing ?: "off").toString(), "UTF-8")
    String yScale = URLEncoder.encode((cfg.yScale ?: "adjusted").toString(), "UTF-8")
    String showTitles = URLEncoder.encode((cfg.showTitles ?: "true").toString(), "UTF-8")
    String showStats = URLEncoder.encode((cfg.showStats ?: "true").toString(), "UTF-8")
    String theme = URLEncoder.encode((cfg.theme ?: "auto").toString(), "UTF-8")
    String cols = URLEncoder.encode((cfg.cols ?: "1").toString(), "UTF-8")
    String height = (cfg.height ?: "320px").toString()
    String zoom = URLEncoder.encode((cfg.zoom ?: "false").toString(), "UTF-8")
    String syncScrub = URLEncoder.encode((cfg.syncScrub ?: "true").toString(), "UTF-8")

    String colorsEnc = URLEncoder.encode(groovy.json.JsonOutput.toJson(cfg.colors ?: [:]), "UTF-8")
    String labelsEnc = URLEncoder.encode(groovy.json.JsonOutput.toJson(cfg.labels ?: [:]), "UTF-8")
    String heightEnc = URLEncoder.encode(height, "UTF-8")

    String queryParams = "metrics=${metricsStr}&preset=${preset}&fromDate=${fromDate}&toDate=${toDate}&granularity=${gran}&smoothing=${smoothing}&yScale=${yScale}&showTitles=${showTitles}&showStats=${showStats}&theme=${theme}&cols=${cols}&height=${heightEnc}&zoom=${zoom}&syncScrub=${syncScrub}&colors=${colorsEnc}&labels=${labelsEnc}&${tokenParam}"

    return [
        svgUrl              : "/apps/api/${childId}/svg?${queryParams}",
        compactSvgUrl       : "/apps/api/${childId}/svg?id=${childId}&${tokenParam}",
        fullscreenUrl       : "/apps/api/${childId}/fullscreen?${queryParams}",
        compactFullscreenUrl: "/apps/api/${childId}/fullscreen?id=${childId}&${tokenParam}"
    ]
}

Map getEffectiveConfig() {
    Map cfg = (state.viewConfig instanceof Map) ? new LinkedHashMap(state.viewConfig as Map) : [:]
    if (cfg.viewNumber == null) {
        cfg.viewNumber = state.viewNumber ?: (app.id as Integer)
    }
    if (!cfg.label) {
        cfg.label = app.label ?: "Graph View #${cfg.viewNumber}"
    }
    cfg.installCommitted = (state.installCommitted == true)
    return cfg
}

def handleApiGetMetricFile() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        warnLog("Rejected unauthorized request to /api/file.")
        return render(status: 401, text: "Unauthorized")
    }
    String dateStr = (params.date ?: "").toString().trim()
    TimeZone tz = location.timeZone ?: TimeZone.getDefault()
    String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
    Boolean isImm = Boolean.valueOf(dateStr && (dateStr ==~ ISO_DATE_PATTERN) && dateStr < todayStr)
    String text = parent?.readMetricFileTextForDate(dateStr) ?: ""
    Map<String, String> hdrs = (isImm && text)
        ? ["Cache-Control": "private, max-age=604800, immutable"]
        : ["Cache-Control": "no-store"]
    return render(contentType: "text/plain; charset=utf-8", headers: hdrs, data: text)
}

def handleApiGetMetricFilesBatch() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        warnLog("Rejected unauthorized request to /api/filesBatch.")
        return render(status: 401, text: "Unauthorized")
    }
    Map payload = parent?.buildMetricFilesBatchPayload(params.from, params.to, params.dates) ?: [success: false, files: [:]]
    Boolean isImm = (payload.immutable == true)
    Map<String, String> hdrs = isImm
        ? ["Cache-Control": "private, max-age=604800, immutable"]
        : ["Cache-Control": "no-store"]
    return render(contentType: "application/json; charset=utf-8", headers: hdrs, data: groovy.json.JsonOutput.toJson(payload))
}

def handleApiChildStaticAsset() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, text: "Unauthorized")
    }
    String k = (params.k ?: "").toString().trim()
    Map<String, String> immHeaders = ["Cache-Control": "private, max-age=31536000, immutable"]
    if (k == "child_css") {
        String parentCss = parent?.getCombinedParentCssBlock() ?: ""
        return render(contentType: "text/css; charset=utf-8", headers: immHeaders, data: parentCss + "\n" + getSubAppCssBlock())
    }
    if (k == "editor_js") {
        return render(contentType: "application/javascript; charset=utf-8", headers: immHeaders, data: getChildEditorBundleJs())
    }
    if (k == "standalone_js") {
        return render(contentType: "application/javascript; charset=utf-8", headers: immHeaders, data: getChildStandaloneBundleJs())
    }
    if (k == "svg_js") {
        return render(contentType: "application/javascript; charset=utf-8", headers: immHeaders, data: getChildSvgBundleJs())
    }
    return render(status: 404, text: "Not found")
}

def handleChildApiLive() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        warnLog("Rejected unauthorized request to /api/live.")
        return render(status: 401, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Unauthorized"]))
    }
    Map payload = parent?.getLiveEndpointPayload(params.since) ?: [success: false]
    return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson(payload))
}

def handleApiUpdateConfig() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        warnLog("Rejected unauthorized request to /api/updateConfig (invalid access_token).")
        return render(status: 401, text: "Unauthorized")
    }
    if (!isEditorKeyValid(params.editor_key as String)) {
        warnLog("Rejected unauthorized request to /api/updateConfig (invalid or missing editor_key).")
        return render(status: 401, text: "Unauthorized")
    }
    try {
        ensureToken()
        Map existing = getEffectiveConfig()
        Integer viewNum = (existing.viewNumber ?: state.viewNumber ?: app.id) as Integer
        Long childId = app.id as Long
        String childToken = (state.accessToken ?: "") as String

        Map updatedConfig = sanitizeViewConfigPayload(request.JSON, existing, viewNum)
        updatedConfig.id = childId
        Map urls = buildViewUrlsForChild(childId, childToken, updatedConfig)

        state.viewConfig = updatedConfig
        if (updatedConfig.label && app.label != updatedConfig.label) {
            app.updateLabel(updatedConfig.label.toString())
        }
        parent.updateCachedChildViewEntry(childId, updatedConfig)
        debugLog("Updated config for '${updatedConfig.label}' (${(updatedConfig.metrics as List)?.size() ?: 0} sensor(s), preset: ${updatedConfig.preset}, granularity: ${updatedConfig.granularity}m, smoothing: ${updatedConfig.smoothing}).")

        return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
            success: true,
            config : updatedConfig,
            urls   : urls
        ]))
    } catch (Exception e) {
        errorLog("handleApiUpdateConfig error: ${e.message}")
        return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Failed to update Graph View configuration."]))
    }
}

Map childMainPage() {
    ensureToken()
    debugLog("childMainPage loaded.")
    String pageHtml = renderSubAppPageHtml(
        app.id as Long,
        (state.accessToken ?: "") as String,
        getEffectiveConfig()
    )
    dynamicPage(name: "childMainPage", title: "", install: true, uninstall: true) {
        section {
            paragraph pageHtml
        }
    }
}

String safeInlineJson(def obj) {
    return groovy.json.JsonOutput.toJson(obj)
        .replace("</script>", "<\\/script>")
        .replace("\u2028", "\\u2028")
        .replace("\u2029", "\\u2029")
}

String getSharedChartPreloadLinks(Boolean includeZoom = false) {
    String zoomPreloads = includeZoom ? """
<link rel="preload" href="https://cdn.jsdelivr.net/npm/hammerjs@2.0.8/hammer.min.js" as="script" integrity="sha384-Cs3dgUx6+jDxxuqHvVH8Onpyj2LF1gKZurLDlhqzuJmUqVYMJ0THTWpxK5Z086Zm" crossorigin="anonymous">
<link rel="preload" href="https://cdn.jsdelivr.net/npm/chartjs-plugin-zoom@2.0.1/dist/chartjs-plugin-zoom.min.js" as="script" integrity="sha384-zPzbVRXfR492Sd5D+HydTYCxxgHAfgVO8KERbLlpeH5unsmbAEXrscGUUqLZG9BM" crossorigin="anonymous">
    """ : ""
    return """
<link rel="preconnect" href="https://cdn.jsdelivr.net" crossorigin>
<link rel="preload" href="https://cdn.jsdelivr.net/npm/chart.js@4.4.3/dist/chart.umd.min.js" as="script" integrity="sha384-JUh163oCRItcbPme8pYnROHQMC6fNKTBWtRG3I3I0erJkzNgL7uxKlNwcrcFKeqF" crossorigin="anonymous">
${zoomPreloads}
    """
}

String getSubAppJsPrelude() {
    return getCachedChildStaticString("subAppJsPrelude") {
        """
var CDN_SRI_MAP = {
'https://cdn.jsdelivr.net/npm/chart.js@4.4.3/dist/chart.umd.min.js': 'sha384-JUh163oCRItcbPme8pYnROHQMC6fNKTBWtRG3I3I0erJkzNgL7uxKlNwcrcFKeqF',
'https://cdn.jsdelivr.net/npm/hammerjs@2.0.8/hammer.min.js': 'sha384-Cs3dgUx6+jDxxuqHvVH8Onpyj2LF1gKZurLDlhqzuJmUqVYMJ0THTWpxK5Z086Zm',
'https://cdn.jsdelivr.net/npm/chartjs-plugin-zoom@2.0.1/dist/chartjs-plugin-zoom.min.js': 'sha384-zPzbVRXfR492Sd5D+HydTYCxxgHAfgVO8KERbLlpeH5unsmbAEXrscGUUqLZG9BM'
};
function loadScriptChain(urls, callback, skipReadyFlag) {
var list = Array.isArray(urls) ? urls.filter(Boolean) : [];
if (list.length === 0) {
if (!skipReadyFlag) window._rcChartLibsReady = true;
if (callback) callback();
return;
}
var remaining = 0, finished = false;
function markOneDone() {
if (finished) return;
remaining--;
if (remaining <= 0) {
finished = true;
if (!skipReadyFlag) window._rcChartLibsReady = true;
if (callback) callback();
}
}
for (var i = 0; i < list.length; i++) {
(function(currentUrl) {
var existing = document.querySelector('script[src="' + currentUrl + '"]');
if (existing && existing.getAttribute('data-loaded') === 'true') {
return;
}
remaining++;
if (existing) {
existing.addEventListener('load', markOneDone, { once: true });
existing.addEventListener('error', markOneDone, { once: true });
return;
}
var s = document.createElement('script');
s.src = currentUrl;
s.async = false;
if (CDN_SRI_MAP[currentUrl]) {
s.crossOrigin = 'anonymous';
s.integrity = CDN_SRI_MAP[currentUrl];
}
s.setAttribute('data-loading', 'true');
s.onload = function() {
s.removeAttribute('data-loading');
s.setAttribute('data-loaded', 'true');
markOneDone();
};
s.onerror = function() {
s.removeAttribute('data-loading');
markOneDone();
};
document.head.appendChild(s);
})(list[i]);
}
if (remaining === 0) {
finished = true;
if (!skipReadyFlag) window._rcChartLibsReady = true;
if (callback) callback();
}
}
        """
    }
}

String getSubAppCssBlock() {
    return getCachedChildStaticString("subAppCssBlock") {
        """
.rc-settings-grid {
display: grid;
grid-template-columns: 1fr;
gap: 0.85rem;
align-items: start;
}
.rc-settings-left, .rc-settings-right {
display: flex;
flex-direction: column;
gap: 0.85rem;
}
.rc-date-range-inline {
display: flex;
align-items: center;
gap: 0.6rem;
margin-top: 0.5rem;
padding: 0.6rem 0.75rem;
background-color: var(--surface-card, #ffffff);
border: 1px solid var(--surface-border, #dee2e6);
border-radius: 0.5rem;
}
.rc-date-range-inline .p-dropdown {
flex: 1 1 0;
min-width: 0;
}
#chartsLoadingSpinner {
display: flex;
flex-direction: column;
align-items: center;
justify-content: center;
text-align: center;
width: 100%;
min-height: 180px;
padding: 0.75rem 1rem 2.25rem 1rem;
gap: 18px;
box-sizing: border-box;
}
#chartsLoadingSpinner .rc-loading-text {
font-size: 20px;
line-height: 1.4;
font-weight: 400;
color: var(--text-color, #212529);
}
#chartsLoadingSpinner .hubitat-progress-spinner {
width: 56px !important;
height: 56px !important;
font-size: 20px !important;
}
.metric-item-row {
display: flex;
align-items: center;
justify-content: space-between;
flex-wrap: nowrap;
gap: 0.5rem;
padding: 0.45rem 0.75rem;
margin-bottom: 0;
border: 1px solid var(--surface-border, #dee2e6);
border-radius: 0.5rem;
background-color: var(--surface-card, #ffffff);
cursor: grab;
user-select: none;
box-shadow: none !important;
transition: background-color 0.15s ease, border-color 0.15s ease;
}
.metric-item-row:hover {
background-color: var(--surface-hover, rgba(0, 0, 0, 0.03));
}
.metric-item-row.dragging { opacity: 0.45; border: 1px dashed var(--primary-color, #3b82f6); }
.metric-item-row.drag-over { border-top: 2px solid var(--primary-color, #3b82f6); }
.metric-item-left { display: flex; align-items: center; gap: 0.5rem; flex: 0 1 auto; min-width: 0; }
.metric-item-right { display: flex; align-items: center; justify-content: flex-end; gap: 0.45rem; margin-left: auto; flex-shrink: 0; }
input.p-inputtext.metric-title-input, .metric-title-input {
width: 230px !important;
max-width: 250px !important;
min-width: 115px !important;
flex: 0 1 230px !important;
height: 2rem !important;
padding: 0.25rem 0.65rem !important;
font-size: 0.86rem !important;
box-sizing: border-box !important;
}
.rc-metric-filter-bar {
display: flex;
flex-wrap: nowrap;
align-items: center;
gap: 0.4rem;
padding: 0.6rem 0.75rem;
border-radius: 0.65rem;
border: 1px solid var(--surface-border, #dee2e6);
background: var(--surface-ground, rgba(128, 128, 128, 0.06));
}
.rc-metric-filter-bar > span {
display: inline-flex;
flex: 0 0 auto;
}
.rc-metric-filter-bar .p-dropdown.rc-pv-dropdown-compact {
height: 2.2rem !important;
width: auto !important;
min-width: 0 !important;
max-width: 195px !important;
flex: 0 0 auto !important;
}
.rc-metric-filter-bar .p-dropdown.rc-pv-dropdown-compact .p-dropdown-label {
width: auto !important;
flex: 0 1 auto !important;
padding: 0.32rem 0.1rem 0.32rem 0.75rem !important;
font-size: 0.85rem !important;
line-height: 1.25 !important;
}
.rc-metric-filter-bar .p-dropdown.rc-pv-dropdown-compact .p-dropdown-trigger {
width: 1.85rem !important;
}
.rc-metric-search-wrap {
position: relative;
display: inline-flex;
align-items: center;
min-width: 120px;
max-width: 300px;
flex: 1 1 180px;
}
@media (max-width: 920px) {
.rc-metric-filter-bar { flex-wrap: wrap; }
.rc-metric-search-wrap { max-width: 100%; }
}
.rc-metric-search-wrap > i.rc-search-icon {
position: absolute;
left: 0.8rem;
color: var(--text-color-secondary, #6c757d);
font-size: 0.82rem;
pointer-events: none;
z-index: 2;
}
input.p-inputtext.rc-metric-search-input, .rc-metric-search-input {
padding-left: 2.25rem !important;
padding-right: 1.9rem !important;
padding-top: 0.35rem !important;
padding-bottom: 0.35rem !important;
font-size: 0.86rem !important;
height: 2.2rem !important;
width: 100% !important;
box-sizing: border-box !important;
}
.rc-metric-search-clear {
position: absolute;
right: 0.5rem;
background: transparent !important;
border: none !important;
color: var(--text-color-secondary, #6c757d);
cursor: pointer;
padding: 0.2rem;
display: none;
align-items: center;
justify-content: center;
line-height: 1;
font-size: 0.82rem;
}
.rc-metric-search-clear:hover {
color: var(--text-color, #212529);
}
@media (max-width: 720px) {
.metric-item-row { flex-wrap: wrap; }
.metric-item-left { flex: 1 1 220px; }
input.p-inputtext.metric-title-input, .metric-title-input { flex: 1 1 160px !important; max-width: 100% !important; }
}
input.metric-color-input {
-webkit-appearance: none;
-moz-appearance: none;
appearance: none;
width: 26px !important;
height: 26px !important;
min-width: 26px !important;
max-width: 26px !important;
border: 1px solid var(--surface-border, #dee2e6) !important;
border-radius: 50% !important;
padding: 0 !important;
margin: 0 2px !important;
cursor: pointer;
background: transparent !important;
flex-shrink: 0;
overflow: hidden;
}
input.metric-color-input::-webkit-color-swatch-wrapper { padding: 0 !important; }
input.metric-color-input::-webkit-color-swatch { border: none !important; border-radius: 50% !important; }
input.metric-color-input::-moz-color-swatch { border: none !important; border-radius: 50% !important; }
.metric-order-tag {
font-size: 0.75rem !important;
font-weight: 600 !important;
color: var(--text-color-secondary, #6c757d) !important;
min-width: 22px;
text-align: right;
}
.drag-handle {
color: var(--text-color-secondary, #6c757d);
font-size: 0.95rem;
line-height: 1;
margin-right: 2px;
cursor: grab;
}
.chart-card-main {
position: relative;
background: var(--surface-card, #ffffff);
border-radius: 0.5rem;
padding: 0.85rem 1rem;
margin-bottom: 0.85rem;
border: 1px solid var(--surface-border, #dee2e6);
box-shadow: none;
min-width: 0;
box-sizing: border-box;
transition: border-color 0.15s ease, opacity 0.15s ease;
}
.chart-card-main.dragging { opacity: 0.45; border: 1px dashed var(--primary-color, #3b82f6); }
.chart-card-main.drag-over { border-top: 2px solid var(--primary-color, #3b82f6); }
.chart-card-drag-handle {
position: absolute;
top: 0.55rem;
left: 0.65rem;
z-index: 10;
color: var(--text-color-secondary, #6c757d);
font-size: 1.1rem;
line-height: 1;
padding: 0.2rem 0.35rem;
border-radius: 0.35rem;
cursor: grab;
user-select: none;
transition: color 0.15s ease, background-color 0.15s ease;
}
.chart-card-drag-handle:hover {
color: var(--text-color, #212529);
background-color: var(--surface-hover, rgba(0, 0, 0, 0.05));
}
.chart-card-drag-handle:active {
cursor: grabbing;
}
.chart-card-header {
display: flex;
justify-content: center;
align-items: center;
text-align: center;
width: 100%;
min-width: 0;
padding: 0 1.75rem;
box-sizing: border-box;
overflow-wrap: anywhere;
gap: 0.45rem;
margin-bottom: 0.5rem;
font-weight: 600 !important;
font-size: 1rem !important;
color: var(--text-color, #212529) !important;
}
.rc-chart-footer { display: flex; justify-content: space-between; align-items: center; margin-top: 0.5rem; flex-wrap: wrap; gap: 0.4rem; }
.rc-chart-badges { display: flex; gap: 0.4rem; flex-wrap: wrap; margin-left: auto; }
.rc-chart-canvas-wrap { position: relative; height: 260px; max-height: 260px; width: 100%; }
.rc-smoothing-help-popup { width: 340px !important; max-width: 85vw !important; }
        """
    }
}

String getChildEditorBundleJs() {
    return getCachedChildStaticString("childEditorBundleJs") {
        Map pBoot = parent?.getSubAppBootstrapData(null, null) ?: [:]
        StringBuilder b = new StringBuilder(32768)
        b.append(pBoot.jsPrelude ?: "")
        b.append("\n")
        b.append(getSubAppJsPrelude())
        b.append("\nwindow._rcMountDeviceChildEditor_${CHILD_STATIC_VERSION} = function(boot) {\n")
        b.append("if (boot && boot.hubTimeZone) window._rcHubTimeZone = boot.hubTimeZone;\n")
        b.append("""
var ChildEditorApp = Object.assign({
dataRevision: 1,
suiteTitle: 'Hub Device Graphing',
appTypeName: 'Hub Device Graphing View',
chartInstances: {},
loadedDataPoints: [],
metricOrder: [],
metricVisibility: {},
metricColors: {},
metricCustomLabels: {},
draggedIndex: null,
userEditedSubAppName: false,
enableZoomPan: false,
enableSyncScrub: true,
currentTheme: 'auto',
currentYScale: 'adjusted',
currentGranularity: '60',
currentSmoothing: 'off',
currentPreset: 'month',
showTitles: 'true',
showStats: 'true',
currentLayout: '1',
currentFromDate: '',
currentToDate: '',
fsHeight: '320px',
_isLoadingFiles: false,
_settingsControlsHydrated: false,
_visibleGraphsHydrated: false,
_urlsHydrated: false,
storageKey: function(key) { return 'rc_device_child_' + this.childId + '_' + key; },
        """)
        b.append(pBoot.dataAndLiveJs ?: "")
        b.append("\n")
        b.append(getSharedChartEndpointConfigJs())
        b.append("\n")
        b.append(getSharedEditorMethodsJs())
        b.append("\n")
        b.append(getDashboardChartJs(false))
        b.append("\n")
        b.append(getSubAppInitJs())
        b.append("""
}, boot || {});
window.DashboardApp = ChildEditorApp;
ChildEditorApp.init();
var initLibs = [
'https://cdn.jsdelivr.net/npm/chart.js@4.4.3/dist/chart.umd.min.js'
];
if (ChildEditorApp.enableZoomPan) {
initLibs.push(
'https://cdn.jsdelivr.net/npm/hammerjs@2.0.8/hammer.min.js',
'https://cdn.jsdelivr.net/npm/chartjs-plugin-zoom@2.0.1/dist/chartjs-plugin-zoom.min.js'
);
}
loadScriptChain(initLibs, function() {
ChildEditorApp.applySubAppTheme(ChildEditorApp.currentTheme);
ChildEditorApp.renderAllCharts();
});
};""")
        b.toString()
    }
}

String renderSubAppPageHtml(Long childId, String childToken, Map cfg) {
    Map boot = parent.getSubAppBootstrapData(childId, cfg) ?: [:]
    Map urls = buildViewUrlsForChild(childId, childToken, cfg)
    Map metricOptions = (boot.metricOptions instanceof Map) ? (Map) boot.metricOptions : [:]
    Map metricUnits = (boot.metricUnits instanceof Map) ? (Map) boot.metricUnits : [:]
    Map metricMeta = (boot.metricMeta instanceof Map) ? (Map) boot.metricMeta : [:]
    List fileList = (boot.fileList instanceof List) ? (List) boot.fileList : []
    List availableDates = (boot.availableDates instanceof List) ? (List) boot.availableDates : []
    Map liveMetrics = (boot.liveMetrics instanceof Map) ? (Map) boot.liveMetrics : [:]
    List pendingLines = (boot.pendingLines instanceof List) ? (List) boot.pendingLines : []
    Boolean collectionDisabled = (boot.collectionDisabled == true)
    Boolean rememberChildAccordions = (boot.rememberChildAccordions != false)
    Boolean includeZoom = (cfg?.zoom?.toString() == "true")
    Integer dataRev = (boot.dataRevision ?: 1) as Integer
    String hubTz = (boot.hubTimeZone ?: "UTC").toString()
    String childIdStr = childId.toString()
    String parentIdStr = (boot.parentId ?: "").toString()
    String tokenEnc = URLEncoder.encode((childToken ?: "").toString(), "UTF-8")
    String editorKeyEnc = URLEncoder.encode((state.editorKey ?: "").toString(), "UTF-8")
    String apiUpdatePath = "/apps/api/${childIdStr}/api/updateConfig?access_token=${tokenEnc}&editor_key=${editorKeyEnc}"
    String apiFilePath = "/apps/api/${childIdStr}/api/file?access_token=${tokenEnc}"
    String apiFilesBatchPath = "/apps/api/${childIdStr}/api/filesBatch?access_token=${tokenEnc}"
    String apiLivePath = "/apps/api/${childIdStr}/api/live?access_token=${tokenEnc}"

    String oauthAlert = !childToken ? """
<div class="surface-card border-1 surface-border border-round-lg p-3 mb-3 flex align-items-center gap-3">
<div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-warning">
<i class="fa-regular fa-triangle-exclamation text-xl"></i>
</div>
<div class="text-sm text-900 line-height-3">
<strong>OAuth Setup Required on Child App:</strong> Go to <em>Developer Tools &rarr; Apps Code</em>, open <strong>Hub Device Graphing View</strong>, click <strong>OAuth</strong> in the top toolbar, enable it, and click <strong>Update</strong>.
</div>
</div>
    """ : ""

    String noDevicesAlert = metricOptions.isEmpty() ? """
<div class="surface-card border-1 surface-border border-round-lg p-3 mb-3 flex align-items-center gap-3">
<div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info">
<i class="fa-regular fa-circle-info text-xl"></i>
</div>
<div class="text-sm text-900 line-height-3">
<strong>No Devices Selected Yet:</strong> Open <strong>Hub Device Graphing</strong> and click <strong>Configure</strong> to actively select desired numeric sensors and binary devices/attributes to record and graph.
</div>
</div>
    """ : ""

    String viewHeaderTitle = (cfg?.label ?: app.label ?: "Graph View #${childIdStr}").toString()
    String topNavBarHtml = """
        <div class="reliability-center w-full mb-3">
            <div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-wrap align-items-center justify-content-between gap-3">
                <div class="flex align-items-center gap-3 min-w-0">
                    <span class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info" aria-hidden="true"><i class="fa-regular fa-chart-line text-xl"></i></span>
                    <div class="min-w-0">
                        <div id="childViewHeaderTitle" class="text-xl font-bold text-900" style="overflow-wrap:anywhere;">${viewHeaderTitle.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')}</div>
                        <div class="text-sm text-600 mt-1">Hub Device Graphing &middot; Graph View</div>
                    </div>
                </div>
            </div>
        </div>
    """

    String bootJson = safeInlineJson([
        appId                  : childIdStr,
        childId                : childIdStr,
        parentId               : parentIdStr,
        installCommitted       : (state.installCommitted == true),
        hubTimeZone            : hubTz,
        dataRevision           : dataRev,
        suiteTitle             : "Hub Device Graphing",
        appTypeName            : "Hub Device Graphing View",
        serverAppLabel         : (app.label ?: viewHeaderTitle).toString(),
        apiUpdatePath          : apiUpdatePath,
        apiFilePath            : apiFilePath,
        apiFilesBatchPath      : apiFilesBatchPath,
        apiLivePath            : apiLivePath,
        cfg                    : cfg,
        urls                   : urls,
        metricOptions          : metricOptions,
        metricUnits            : metricUnits,
        metricMeta             : metricMeta,
        availableDates         : availableDates,
        fileList               : fileList,
        liveMetrics            : liveMetrics,
        pendingLines           : pendingLines,
        collectionDisabled     : collectionDisabled,
        rememberChildAccordions: rememberChildAccordions
    ])

    String parentStaticVer = (boot.staticVersion ?: "s32").toString()
    String mountFn = "_rcMountDeviceChildEditor_${CHILD_STATIC_VERSION}"

    StringBuilder sb = new StringBuilder(10240)
    sb.append(boot.headLinks ?: "")
    sb.append(getSharedChartPreloadLinks(includeZoom))
    if (childToken) {
        String cssHref = "/apps/api/${childIdStr}/api/asset?k=child_css&v=${CHILD_STATIC_VERSION}_${parentStaticVer}&access_token=${tokenEnc}"
        sb.append("<style class=\"rc-critical-style\">")
        sb.append(boot.criticalCss ?: "")
        sb.append("#chartsLoadingSpinner{display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;width:100%;min-height:180px;padding:0.75rem 1rem 2.25rem 1rem;gap:18px;box-sizing:border-box}</style>")
        sb.append("<link rel=\"stylesheet\" href=\"${cssHref}\">")
    } else {
        sb.append("<style class=\"rc-theme-style\">")
        sb.append(boot.cssBlock ?: "")
        sb.append("\n")
        sb.append(getSubAppCssBlock())
        sb.append("</style>")
    }

    sb.append("<div id=\"rcChildPageRoot\" class=\"w-full\">")
    sb.append(oauthAlert)
    sb.append(noDevicesAlert)
    sb.append(topNavBarHtml)

    // 1. Graph Settings Accordion (Top - always minimized on load)
    sb.append(renderSharedGraphSettingsAccordionHtml())

    // 2. Preview Accordion (Middle - open by default)
    sb.append("""<details id="previewAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3 hubitat-accordion" data-pc-name="card" data-pc-section="root" open><summary><div class="hubitat-summary-left"><span>Preview</span></div><span id="previewAccordionIcon" class="hubitat-accordion-icon"><i class="fa-regular fa-chevron-down"></i></span></summary><div class="rc-accordion-body"><div id="mainChartsContainer"><div id="chartsLoadingSpinner"><div class="rc-loading-text">Please wait, loading graphs ...</div><span class="hubitat-progress-spinner" role="status" aria-label="Loading"></span></div></div></div></details>""")

    // 3. Fullscreen and SVG Image URLs Accordion (Bottom - always minimized on load)
    sb.append("""<details id="urlsAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3 hubitat-accordion" data-pc-name="card" data-pc-section="root"><summary><div class="hubitat-summary-left"><span>Fullscreen and SVG Image URLs</span></div><span id="urlsAccordionIcon" class="hubitat-accordion-icon"><i class="fa-regular fa-chevron-down"></i></span></summary><div class="rc-accordion-body"><div class="flex flex-column gap-3"><div class="flex flex-column gap-1"><label for="childSvgFull" class="font-bold pl-2 flex align-items-center"><span>SVG URL (Full Parameters)</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Standalone SVG image URL with all graph and color parameters embedded directly in the query string.</span></span></label><div class="flex align-items-center gap-2 w-full"><input type="text" id="childSvgFull" class="p-inputtext p-component w-full border-round-3xl flex-1" data-pc-name="inputtext" data-pc-section="root" readonly><button type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 btn-copy-url" data-target="childSvgFull"><span class="p-button-icon p-button-icon-left fa-regular fa-copy"></span><span class="p-button-label">Copy</span></button></div></div><div class="flex flex-column gap-1"><label for="childSvgCompact" class="font-bold pl-2 flex align-items-center"><span>Compact SVG URL (App ID #${childIdStr})</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Short SVG image URL that loads this Graph View's saved settings automatically by ID. Any changes made above take effect immediately without changing this URL.</span></span></label><div class="flex align-items-center gap-2 w-full"><input type="text" id="childSvgCompact" class="p-inputtext p-component w-full border-round-3xl flex-1" data-pc-name="inputtext" data-pc-section="root" readonly><button type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 btn-copy-url" data-target="childSvgCompact"><span class="p-button-icon p-button-icon-left fa-regular fa-copy"></span><span class="p-button-label">Copy</span></button></div></div><div class="flex flex-column gap-1"><label for="childFsFull" class="font-bold pl-2 flex align-items-center"><span>Fullscreen URL (Full Parameters)</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Interactive Chart.js fullscreen page URL with all parameters embedded in the query string.</span></span></label><div class="flex align-items-center gap-2 w-full"><input type="text" id="childFsFull" class="p-inputtext p-component w-full border-round-3xl flex-1" data-pc-name="inputtext" data-pc-section="root" readonly><button type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 btn-copy-url" data-target="childFsFull"><span class="p-button-icon p-button-icon-left fa-regular fa-copy"></span><span class="p-button-label">Copy</span></button></div></div><div class="flex flex-column gap-1"><label for="childFsCompact" class="font-bold pl-2 flex align-items-center"><span>Fullscreen Compact URL (App ID #${childIdStr})</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Short interactive fullscreen URL tied to App ID #${childIdStr}. Updating settings above automatically updates this view.</span></span></label><div class="flex align-items-center gap-2 w-full"><input type="text" id="childFsCompact" class="p-inputtext p-component w-full border-round-3xl flex-1" data-pc-name="inputtext" data-pc-section="root" readonly><button type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 btn-copy-url" data-target="childFsCompact"><span class="p-button-icon p-button-icon-left fa-regular fa-copy"></span><span class="p-button-label">Copy</span></button></div></div></div></div></details>""")
    sb.append("</div>")

    if (childToken) {
        String jsUrl = "/apps/api/${childIdStr}/api/asset?k=editor_js&v=${CHILD_STATIC_VERSION}_${parentStaticVer}&access_token=${tokenEnc}"
        sb.append("""<script>(function(){var b=${bootJson},fn='${mountFn}',u='${jsUrl}';if(typeof window[fn]==='function'){window[fn](b);return;}var s=document.createElement('script');s.src=u;s.async=false;s.onload=function(){if(typeof window[fn]==='function')window[fn](b);};document.head.appendChild(s);})();</script>""")
    } else {
        sb.append("<script>(function(){")
        sb.append(getChildEditorBundleJs())
        sb.append("\nwindow['${mountFn}'](${bootJson});})();</script>")
    }

    return sb.toString()
}

String renderSharedGraphSettingsAccordionHtml() {
    return getCachedChildStaticString("sharedGraphSettingsAccordionHtml") {
        """
<details id="graphSettingsAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3 hubitat-accordion" data-pc-name="card" data-pc-section="root">
<summary>
<div class="hubitat-summary-left"><span>Graph Settings</span></div>
<span id="graphSettingsAccordionIcon" class="hubitat-accordion-icon"><i class="fa-regular fa-chevron-down"></i></span>
</summary>
<div class="rc-accordion-body">
<div class="rc-settings-grid">
<div class="rc-settings-left">
<details id="generalSettingsAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none hubitat-accordion" data-pc-name="card" data-pc-section="root">
<summary>
<div class="hubitat-summary-left flex align-items-center">
<span>General Settings</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Configure the Graph View name, date range, granularity, smoothing, scaling, titles, stats, theme, zoom, columns, and graph height.</span></span>
</div>
<span id="generalSettingsAccordionIcon" class="hubitat-accordion-icon"><i class="fa-regular fa-chevron-down"></i></span>
</summary>
<div class="rc-accordion-body">
<div class="flex flex-column gap-1">
<label for="subAppNameInput" class="font-bold pl-2 flex align-items-center">
<span>Graph View Name</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Name of this Graph View in Hub Device Graphing and your Hubitat Apps list. Leave empty or edit as desired.</span></span>
</label>
<input type="text" id="subAppNameInput" class="p-inputtext p-component w-full border-round-3xl" placeholder="e.g. All devices" aria-label="Graph View Name" data-pc-name="inputtext" data-pc-section="root">
</div>
<div class="flex flex-column gap-1">
<label for="datePresetSelector" class="font-bold pl-2 flex align-items-center">
<span>Date Range</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Select which time window of recorded device files to load and display on the graphs.</span></span>
</label>
<select id="datePresetSelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
<option value="day">Latest Day</option>
<option value="week">Latest Week</option>
<option value="month" selected>Latest Month</option>
<option value="year">Latest Year</option>
<option value="custom">Specific Date Range...</option>
</select>
<div id="customDateRangeGroup" class="rc-date-range-inline" style="display:none;">
<select id="dateFilterFrom" class="p-inputtext p-component border-round-3xl" data-pc-name="inputtext" data-pc-section="root"></select>
<span class="text-sm text-600 font-semibold">to</span>
<select id="dateFilterTo" class="p-inputtext p-component border-round-3xl" data-pc-name="inputtext" data-pc-section="root"></select>
</div>
</div>
<div class="flex flex-column gap-1">
<label for="granularitySelector" class="font-bold pl-2 flex align-items-center">
<span>View Granularity</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Aggregate data points over 5, 15, or 60 minutes to smooth out short spikes and speed up long-range views.</span></span>
</label>
<select id="granularitySelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
<option value="1">Raw (1m)</option>
<option value="5">5-Minute Average</option>
<option value="15">15-Minute Average</option>
<option value="60" selected>1-Hour Average</option>
</select>
</div>
<div class="flex flex-column gap-1">
<label for="smoothingSelector" class="font-bold pl-2 flex align-items-center">
<span>Graph Smoothing</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup rc-smoothing-help-popup"><span class="block mb-1">Smooths the displayed graph line only — stored raw sensor data and Min/Max/Avg stats are never altered:</span><span class="block mb-1"><strong>Off:</strong> Plots exact raw/granular sensor readings with no filtering.</span><span class="block mb-1"><strong>Light:</strong> Removes brief 1–3 min sensor glitches/ticks (~7m median + moving average) while keeping fast real changes.</span><span class="block mb-1"><strong>Medium:</strong> Filters out short drafts, sensor jitter, and step noise (~15m median + weighted average) while keeping heating/cooling curves crisp.</span><span class="block"><strong>High:</strong> Applies a broad ~30–45m median + weighted trend filter for clean long-term multi-day curves.</span></span></span>
</label>
<select id="smoothingSelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
<option value="off" selected>Off (Raw Data)</option>
<option value="light">Light</option>
<option value="medium">Medium</option>
<option value="high">High</option>
</select>
</div>
<div class="flex flex-column gap-1">
<label for="yScaleSelector" class="font-bold pl-2 flex align-items-center">
<span>Y-Axis Scaling</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Full Range starts the Y-axis at 0. Adjusted Range zooms the Y-axis to ±10% around the visible min/max values.</span></span>
</label>
<select id="yScaleSelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
<option value="full">Full Range</option>
<option value="adjusted" selected>Adjusted Range (±10%)</option>
</select>
</div>
<div class="flex flex-column gap-1">
<label for="showTitlesSelector" class="font-bold pl-2 flex align-items-center">
<span>Graph Titles</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Show or hide the metric title header above each graph card.</span></span>
</label>
<select id="showTitlesSelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
<option value="true" selected>Show Titles</option>
<option value="false">Hide Titles</option>
</select>
</div>
<div class="flex flex-column gap-1">
<label for="showStatsSelector" class="font-bold pl-2 flex align-items-center">
<span>Min / Max / Avg Stats</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Show or hide the Minimum, Average, Maximum, and Latest summary badges on each graph card.</span></span>
</label>
<select id="showStatsSelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
<option value="true" selected>Show Stats</option>
<option value="false">Hide Stats</option>
</select>
</div>
<div class="flex flex-column gap-1">
<label for="syncScrubbingSelector" class="font-bold pl-2 flex align-items-center">
<span>Crosshair / Synchronized Scrubbing</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">When enabled, hovering over any graph draws a vertical time crosshair and displays synchronized tooltips across all visible graphs at that exact timestamp.</span></span>
</label>
<select id="syncScrubbingSelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
<option value="true" selected>Enabled (Sync All Tooltips &amp; Crosshairs)</option>
<option value="false">Disabled</option>
</select>
</div>
<div class="flex flex-column gap-1">
<label for="themeSelector" class="font-bold pl-2 flex align-items-center">
<span>Theme</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Choose Light or Dark mode, or Auto to follow your browser/OS color scheme.</span></span>
</label>
<select id="themeSelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
<option value="auto" selected>Auto (System Default)</option>
<option value="light">Light</option>
<option value="dark">Dark</option>
</select>
</div>
<div class="flex flex-column gap-1">
<label for="zoomPanSelector" class="font-bold pl-2 flex align-items-center">
<span>Graph Zoom &amp; Pan</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Enable mouse-wheel/pinch zooming and click-drag panning along the time axis.</span></span>
</label>
<select id="zoomPanSelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
<option value="false" selected>Disabled</option>
<option value="true">Enabled</option>
</select>
</div>
<div class="flex flex-column gap-1">
<label for="layoutSelector" class="font-bold pl-2 flex align-items-center">
<span>Columns</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Choose how many columns (1 to 10) to display per row. Additional selected sensors automatically wrap onto the next row(s).</span></span>
</label>
<select id="layoutSelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
<option value="1" selected>1 Column (Stacked)</option>
<option value="2">2 Columns</option>
<option value="3">3 Columns</option>
<option value="4">4 Columns</option>
<option value="5">5 Columns</option>
<option value="6">6 Columns</option>
<option value="7">7 Columns</option>
<option value="8">8 Columns</option>
<option value="9">9 Columns</option>
<option value="10">10 Columns</option>
</select>
</div>
<div class="flex flex-column gap-1">
<label for="fsHeightInput" class="font-bold pl-2 flex align-items-center">
<span>Graph Height</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Height of each graph in px (min 100px) or % (0% to 100% of viewport). Tap or hold Up/Down arrow keys to adjust in 1px / 1% steps with accelerating speed.</span></span>
</label>
<input type="text" id="fsHeightInput" class="p-inputtext p-component w-full border-round-3xl" value="320px" placeholder="e.g. 320px or 50%" aria-label="Graph Height" data-pc-name="inputtext" data-pc-section="root">
</div>
</div>
</details>
</div>
<div class="rc-settings-right">
<details id="visibleGraphsAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none hubitat-accordion" data-pc-name="card" data-pc-section="root">
<summary>
<div class="hubitat-summary-left flex align-items-center">
<span>Visible Graphs and Display Order</span>
<span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Toggle devices/sensors to show them, drag rows (or drag the ⠿ handle in the upper-left corner of any graph in Preview) to reorder, edit the text box to rename a graph, or click the color swatch to customize its line color.</span></span>
</div>
<span id="visibleGraphsAccordionIcon" class="hubitat-accordion-icon"><i class="fa-regular fa-chevron-down"></i></span>
</summary>
<div class="rc-accordion-body">
<div id="metricFilterToolbar" class="rc-metric-filter-bar">
<span id="metricTypeFilterMount"></span>
<span id="metricRoomFilterMount"></span>
<select id="metricSortSelector" class="p-inputtext p-component border-round-3xl rc-pv-select-compact" aria-label="Sort devices and sensors" data-pc-name="inputtext" data-pc-section="root">
<option value="custom" selected>Sort: Custom</option>
<option value="type">Sort: Type</option>
<option value="name">Sort: Name</option>
<option value="room">Sort: Room</option>
</select>
<div class="rc-metric-search-wrap">
<i class="fa-regular fa-magnifying-glass rc-search-icon" aria-hidden="true"></i>
<input type="text" id="metricFilterInput" class="p-inputtext p-component border-round-3xl rc-metric-search-input" placeholder="Filter by type, name, or room..." aria-label="Filter by type, device or sensor name, or room" data-pc-name="inputtext" data-pc-section="root">
<button type="button" id="metricFilterClearBtn" class="rc-metric-search-clear" title="Clear filter" aria-label="Clear filter"><i class="fa-regular fa-xmark"></i></button>
</div>
<button type="button" id="resetMetricListBtn" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0" style="height:2.2rem;margin-left:auto;" title="Reset all graph names, colors, order, and selection to defaults"><span class="p-button-icon p-button-icon-left fa-regular fa-rotate-left"></span><span class="p-button-label">Reset to Default</span></button>
</div>
<div id="metricOrderList" class="flex flex-column gap-2"></div>
</div>
</details>
</div>
</div>
</div>
</details>
        """
    }
}

String getSharedEditorMethodsJs() {
    return getCachedChildStaticString("sharedEditorMethodsJs") {
        """
getSuggestedSubAppName: function() {
var self = this;
return (self.cfg && self.cfg.viewNumber) ? ('Graph View #' + self.cfg.viewNumber) : (self.childId ? ('Graph View #' + self.childId) : 'Graph View');
},
updateSuggestedSubAppName: function(forceReset) {
var self = this;
var nameInput = document.getElementById('subAppNameInput');
if (!nameInput) return;
if (forceReset && !self.userEditedSubAppName) {
nameInput.value = self.getSuggestedSubAppName();
} else if (!self.userEditedSubAppName && nameInput.value.trim() === '') {
nameInput.value = self.getSuggestedSubAppName();
}
var hdrTitleEl = document.getElementById('childViewHeaderTitle');
var resolvedTitle = nameInput.value.trim() || (self.cfg && self.cfg.label ? String(self.cfg.label).trim() : '') || self.getSuggestedSubAppName();
if (hdrTitleEl && resolvedTitle !== '') hdrTitleEl.textContent = resolvedTitle;
},
syncHostPageTitleAndHeader: function() {
var self = this;
if (self._pageUnloading || self._syncingHostHeader) return;
if (window.frameElement && !window.frameElement.isConnected) return;
self._syncingHostHeader = true;
try {
var suiteTitle = self.suiteTitle || 'Hub Device Graphing';
var candidates = [];
function addCandidate(s) {
var t = String(s || '').trim();
if (t && t !== suiteTitle && candidates.indexOf(t) === -1) candidates.push(t);
}
addCandidate(self.serverAppLabel);
addCandidate(self.appTypeName);
if (self.cfg && self.cfg.label) addCandidate(self.cfg.label);
var nameInput = document.getElementById('subAppNameInput');
if (nameInput && nameInput.value) addCandidate(nameInput.value);
if (Array.isArray(self._knownChildLabels)) {
for (var hi = 0; hi < self._knownChildLabels.length; hi++) addCandidate(self._knownChildLabels[hi]);
}
self._knownChildLabels = candidates.slice();
var docs = [document];
try {
if (window.parent && window.parent !== window && window.parent.document) {
docs.push(window.parent.document);
}
} catch (eCross) {}
docs.forEach(function(doc) {
if (!doc) return;
try {
var curTitle = String(doc.title || '').trim();
var replacedTitle = false;
for (var ci = 0; ci < candidates.length; ci++) {
var cand = candidates[ci];
if (curTitle === cand) {
doc.title = suiteTitle;
replacedTitle = true;
break;
} else if (curTitle.indexOf(cand) !== -1) {
doc.title = curTitle.split(cand).join(suiteTitle);
replacedTitle = true;
break;
}
}
if (!replacedTitle && (!curTitle || doc === document)) {
doc.title = suiteTitle;
}
} catch (eTitle) {}
if (!doc.body || !doc.createTreeWalker) return;
try {
var walker = doc.createTreeWalker(doc.body, 4, null, false);
var toUpdate = [];
var node;
while ((node = walker.nextNode())) {
var p = node.parentElement;
if (!p) continue;
var tag = p.tagName ? p.tagName.toUpperCase() : '';
if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'NOSCRIPT' || tag === 'TEXTAREA' || tag === 'OPTION' || tag === 'SELECT' || tag === 'INPUT' || tag === 'BUTTON') continue;
if (p.closest && p.closest('#rcChildPageRoot, .reliability-center, .p-dropdown-panel, .rc-modal-overlay, aside, .layout-sidebar, .p-sidebar, .mdl-layout__drawer')) continue;
if (p.closest) {
var anchor = p.closest('a');
if (anchor) {
var href = String(anchor.getAttribute('href') || '');
var inBreadcrumb = Boolean(anchor.closest('.p-breadcrumb, .breadcrumb, [aria-label*="breadcrumb" i]'));
if (!inBreadcrumb && href.indexOf('installedapp') === -1) continue;
if (href === '/installedapp/list' || href.indexOf('/installedapp/list?') === 0 || href === '/') continue;
}
}
var rawVal = node.nodeValue || '';
var trimmed = rawVal.trim();
if (!trimmed || trimmed === suiteTitle) continue;
for (var k = 0; k < candidates.length; k++) {
if (trimmed === candidates[k]) {
toUpdate.push({ node: node, raw: rawVal });
break;
}
}
}
for (var u = 0; u < toUpdate.length; u++) {
var item = toUpdate[u];
var leadMatch = item.raw.match(/^\\s*/);
var trailMatch = item.raw.match(/\\s*\$/);
var nextVal = (leadMatch ? leadMatch[0] : '') + suiteTitle + (trailMatch ? trailMatch[0] : '');
if (item.node.nodeValue !== nextVal) {
item.node.nodeValue = nextVal;
}
}
} catch (eWalk) {}
});
} finally {
self._syncingHostHeader = false;
}
},
setupHostHeaderObserver: function() {
var self = this;
self.syncHostPageTitleAndHeader();
setTimeout(function() { self.syncHostPageTitleAndHeader(); }, 50);
setTimeout(function() { self.syncHostPageTitleAndHeader(); }, 200);
setTimeout(function() { self.syncHostPageTitleAndHeader(); }, 600);
if (typeof MutationObserver === 'undefined') return;
var observers = [];
var rafScheduled = false;
function onMutate() {
if (self._pageUnloading || self._syncingHostHeader || rafScheduled) return;
if (window.frameElement && !window.frameElement.isConnected) {
cleanupObservers();
return;
}
rafScheduled = true;
requestAnimationFrame(function() {
rafScheduled = false;
self.syncHostPageTitleAndHeader();
});
}
function attachDocObserver(doc) {
if (!doc || !doc.documentElement) return;
try {
var obs = new MutationObserver(onMutate);
obs.observe(doc.documentElement, { childList: true, characterData: true, subtree: true });
observers.push(obs);
} catch (eObs) {}
}
function cleanupObservers() {
self._pageUnloading = true;
while (observers.length > 0) {
try { observers.pop().disconnect(); } catch (eDisc) {}
}
}
attachDocObserver(document);
try {
if (window.parent && window.parent !== window && window.parent.document) {
attachDocObserver(window.parent.document);
}
} catch (eParentObs) {}
window.addEventListener('pagehide', cleanupObservers);
window.addEventListener('beforeunload', cleanupObservers);
},
buildViewConfigPayload: function() {
var self = this;
var active = self.metricOrder.filter(function(k) { return self.metricVisibility[k]; });
var hydrated = Boolean(self._settingsControlsHydrated);
var nameInput = hydrated ? document.getElementById('subAppNameInput') : null;
var savedLbl = (self.cfg && self.cfg.label && String(self.cfg.label).trim() !== '') ? String(self.cfg.label).trim() : '';
var chosenLabel = (nameInput && nameInput.value.trim() !== '') ? nameInput.value.trim() : (savedLbl || self.getSuggestedSubAppName());
var valOf = function(id, fallback) {
if (!hydrated) return fallback;
var el = document.getElementById(id);
return (el && el.value !== undefined) ? el.value : fallback;
};
return {
label: chosenLabel,
metrics: active,
metricOrder: self.metricOrder,
preset: valOf('datePresetSelector', self.currentPreset || 'month'),
fromDate: valOf('dateFilterFrom', self.currentFromDate || ''),
toDate: valOf('dateFilterTo', self.currentToDate || ''),
granularity: valOf('granularitySelector', self.currentGranularity || '60'),
smoothing: valOf('smoothingSelector', self.currentSmoothing || 'off'),
yScale: valOf('yScaleSelector', self.currentYScale || 'adjusted'),
showTitles: valOf('showTitlesSelector', self.showTitles || 'true'),
showStats: valOf('showStatsSelector', self.showStats || 'true'),
syncScrub: valOf('syncScrubbingSelector', self.enableSyncScrub !== false ? 'true' : 'false'),
theme: valOf('themeSelector', self.currentTheme || 'auto'),
zoom: valOf('zoomPanSelector', self.enableZoomPan ? 'true' : 'false'),
cols: valOf('layoutSelector', self.currentLayout || '1'),
height: self.sanitizeHeight(valOf('fsHeightInput', self.fsHeight || '320px') || '320px'),
colors: self.metricColors || {},
labels: self.metricCustomLabels || {}
};
},
getMetricMetaInfo: function(k) {
var raw = (this.metricMeta && this.metricMeta[k]) ? this.metricMeta[k] : null;
var defLbl = String((this.metricOptions && this.metricOptions[k]) || k);
var fallbackName = defLbl;
var fallbackType = this.getDeviceAttrFromKey ? this.getDeviceAttrFromKey(k) : '';
var dashIdx = defLbl.lastIndexOf(' - ');
if (dashIdx > 0) {
fallbackName = defLbl.substring(0, dashIdx).trim();
fallbackType = defLbl.substring(dashIdx + 3).replace(/\\s*\\([^)]+\\)\\s*\$/, '').trim();
}
var devName = String((raw && raw.name) || fallbackName || k).trim();
var typeLbl = String((raw && raw.type) || fallbackType || 'Device').trim();
var typeTitle = String((raw && raw.typeTitle) || typeLbl).trim();
var roomRaw = String((raw && raw.room) || '').trim();
var roomLbl = roomRaw || 'No Room';
return {
name: devName,
type: typeLbl,
typeTitle: typeTitle,
room: roomLbl,
isUnassignedRoom: !roomRaw
};
},
getSortedMetricKeysForMode: function(mode) {
var self = this;
var base = (self.metricOrder || []).slice();
base.sort(function(ka, kb) {
var ma = self.getMetricMetaInfo(ka);
var mb = self.getMetricMetaInfo(kb);
var na = (self.metricCustomLabels && self.metricCustomLabels[ka] && self.metricCustomLabels[ka].trim()) ? self.metricCustomLabels[ka].trim() : ma.name;
var nb = (self.metricCustomLabels && self.metricCustomLabels[kb] && self.metricCustomLabels[kb].trim()) ? self.metricCustomLabels[kb].trim() : mb.name;
var cmp = 0;
if (mode === 'type') {
cmp = ma.type.localeCompare(mb.type, undefined, { numeric: true, sensitivity: 'base' });
if (cmp === 0) cmp = na.localeCompare(nb, undefined, { numeric: true, sensitivity: 'base' });
if (cmp === 0) cmp = ma.room.localeCompare(mb.room, undefined, { numeric: true, sensitivity: 'base' });
} else if (mode === 'room') {
cmp = ma.room.localeCompare(mb.room, undefined, { numeric: true, sensitivity: 'base' });
if (cmp === 0) cmp = na.localeCompare(nb, undefined, { numeric: true, sensitivity: 'base' });
if (cmp === 0) cmp = ma.type.localeCompare(mb.type, undefined, { numeric: true, sensitivity: 'base' });
} else {
cmp = na.localeCompare(nb, undefined, { numeric: true, sensitivity: 'base' });
if (cmp === 0) cmp = ma.type.localeCompare(mb.type, undefined, { numeric: true, sensitivity: 'base' });
if (cmp === 0) cmp = ma.room.localeCompare(mb.room, undefined, { numeric: true, sensitivity: 'base' });
}
return cmp !== 0 ? cmp : String(ka).localeCompare(String(kb));
});
return base;
},
detectCurrentMetricSortMode: function() {
var self = this;
var cur = self.metricOrder || [];
if (cur.length <= 1) return 'type';
var modes = ['type', 'name', 'room'];
for (var m = 0; m < modes.length; m++) {
var cand = self.getSortedMetricKeysForMode(modes[m]);
var same = (cand.length === cur.length);
for (var i = 0; same && i < cur.length; i++) {
if (cand[i] !== cur[i]) same = false;
}
if (same) return modes[m];
}
return 'custom';
},
syncMetricSortDropdown: function(explicitMode) {
var self = this;
var sortSel = document.getElementById('metricSortSelector');
if (!sortSel) return;
var targetMode = explicitMode || self.detectCurrentMetricSortMode();
if (sortSel.value !== targetMode) {
sortSel.value = targetMode;
}
},
ensureMetricFilterControls: function() {
var self = this;
var typeMount = document.getElementById('metricTypeFilterMount');
var roomMount = document.getElementById('metricRoomFilterMount');
var filterInp = document.getElementById('metricFilterInput');
var clearBtn = document.getElementById('metricFilterClearBtn');
var sortSel = document.getElementById('metricSortSelector');
if (typeMount && !self._metricTypeMultiSelect && window.createPrimeMultiSelectDropdown) {
self._metricTypeMultiSelect = window.createPrimeMultiSelectDropdown({
allLabel: 'All Types',
emptyLabel: '0 Types',
unitPlural: 'Types',
ariaLabel: 'Filter by device and sensor type',
onChange: function() { self.renderMetricOrderList(); }
});
typeMount.innerHTML = '';
typeMount.appendChild(self._metricTypeMultiSelect.el);
}
if (roomMount && !self._metricRoomMultiSelect && window.createPrimeMultiSelectDropdown) {
self._metricRoomMultiSelect = window.createPrimeMultiSelectDropdown({
allLabel: 'All Rooms',
emptyLabel: '0 Rooms',
unitPlural: 'Rooms',
ariaLabel: 'Filter by room',
onChange: function() { self.renderMetricOrderList(); }
});
roomMount.innerHTML = '';
roomMount.appendChild(self._metricRoomMultiSelect.el);
}
var typeSet = {};
var roomSet = {};
(self.metricOrder || []).forEach(function(k) {
var m = self.getMetricMetaInfo(k);
if (m.type) typeSet[m.type] = true;
if (m.room) roomSet[m.room] = true;
});
if (self._metricTypeMultiSelect) self._metricTypeMultiSelect.setOptions(Object.keys(typeSet));
if (self._metricRoomMultiSelect) self._metricRoomMultiSelect.setOptions(Object.keys(roomSet));
if (filterInp && !filterInp._rcFilterBound) {
filterInp._rcFilterBound = true;
filterInp.addEventListener('input', function() {
if (clearBtn) clearBtn.style.display = String(filterInp.value || '').trim() ? 'inline-flex' : 'none';
self.renderMetricOrderList();
});
}
if (clearBtn && !clearBtn._rcClearBound) {
clearBtn._rcClearBound = true;
clearBtn.addEventListener('click', function(e) {
e.preventDefault();
e.stopPropagation();
if (filterInp) filterInp.value = '';
clearBtn.style.display = 'none';
self.renderMetricOrderList();
if (filterInp) filterInp.focus();
});
}
if (sortSel && !sortSel._rcSortBound) {
sortSel._rcSortBound = true;
self.syncMetricSortDropdown();
if (window.initHubitatPrimeDropdowns) window.initHubitatPrimeDropdowns(sortSel.parentElement || document);
sortSel.addEventListener('change', function() {
var chosen = String(sortSel.value || 'custom');
if (chosen === 'type' || chosen === 'name' || chosen === 'room') {
self.metricOrder = self.getSortedMetricKeysForMode(chosen);
self.renderMetricOrderList();
self.syncMetricSortDropdown(chosen);
self.updateSuggestedSubAppName(false);
if (self.renderAllCharts) self.renderAllCharts();
if (self.onConfigChanged) self.onConfigChanged(true);
}
});
}
},
doesMetricRowMatchFilter: function(k) {
var self = this;
var meta = self.getMetricMetaInfo(k);
if (self._metricTypeMultiSelect && !self._metricTypeMultiSelect.isAllowed(meta.type)) return false;
if (self._metricRoomMultiSelect && !self._metricRoomMultiSelect.isAllowed(meta.room)) return false;
var filterInp = document.getElementById('metricFilterInput');
var q = filterInp ? String(filterInp.value || '').trim().toLowerCase() : '';
if (!q) return true;
var defTitle = String((self.metricOptions && self.metricOptions[k]) || '').toLowerCase();
var custTitle = String((self.metricCustomLabels && self.metricCustomLabels[k]) || '').toLowerCase();
return (meta.type.toLowerCase().indexOf(q) !== -1) ||
(meta.typeTitle.toLowerCase().indexOf(q) !== -1) ||
(meta.name.toLowerCase().indexOf(q) !== -1) ||
(meta.room.toLowerCase().indexOf(q) !== -1) ||
(defTitle.indexOf(q) !== -1) ||
(custTitle.indexOf(q) !== -1);
},
renderMetricOrderList: function() {
var self = this;
var listEl = document.getElementById('metricOrderList');
if (!listEl) return;
self.ensureMetricFilterControls();
var toolbarEl = document.getElementById('metricFilterToolbar');
if (!self.metricOrder || self.metricOrder.length === 0) {
if (toolbarEl) toolbarEl.style.display = 'none';
listEl.innerHTML = '<div class="surface-ground border-1 surface-border border-round-lg p-3 text-center text-600 text-sm">No devices configured yet in Hub Device Graphing.</div>';
return;
}
if (toolbarEl) toolbarEl.style.display = 'flex';
var html = '';
var visibleCount = 0;
self.metricOrder.forEach(function(k, idx) {
if (!self.doesMetricRowMatchFilter(k)) return;
visibleCount++;
var isChecked = Boolean(self.metricVisibility[k]);
var checked = isChecked ? 'checked' : '';
var defaultTitle = self.metricOptions[k] || k;
var currentTitle = (self.metricCustomLabels && self.metricCustomLabels[k] !== undefined && self.metricCustomLabels[k].trim() !== '') ? self.metricCustomLabels[k] : defaultTitle;
var currentColor = self.sanitizeHexColor(self.metricColors && self.metricColors[k], self.getDefaultColor(k));
var iconClass = self.getDefaultIcon(k);
var meta = self.getMetricMetaInfo(k);
var safeTitle = escapeHtml(currentTitle);
var safeDefaultTitle = escapeHtml(defaultTitle);
var safeType = escapeHtml(meta.type);
var safeRoom = escapeHtml(meta.room);
var switchHtml = '<div class="p-inputswitch p-component p-inputswitch-fixed-width' + (isChecked ? ' p-highlight' : '') + '" data-pc-name="inputswitch" data-pc-section="root" data-p-highlight="' + (isChecked ? 'true' : 'false') + '" data-p-disabled="false" style="position: relative;">' +
'<input type="checkbox" role="switch" class="p-inputswitch-input" id="chk_' + k + '" data-metric="' + k + '" aria-checked="' + (isChecked ? 'true' : 'false') + '" data-pc-section="input" ' + checked + '>' +
'<span class="p-inputswitch-slider" data-pc-section="slider"></span>' +
'</div>';
var colorInput = '<input type="color" class="metric-color-input" data-metric="' + k + '" value="' + currentColor + '" title="Click to choose graph color">';
var titleInput = '<input type="text" class="p-inputtext p-component border-round-3xl metric-title-input" data-pc-name="inputtext" data-pc-section="root" data-metric="' + k + '" value="' + safeTitle + '" placeholder="' + safeDefaultTitle + '" aria-label="Edit graph name" title="Edit graph name">';
var typeBadge = '<span class="rc-meta-pill rc-meta-type" title="Type: ' + safeType + '"><span>' + safeType + '</span></span>';
var roomBadge = '<span class="rc-meta-pill rc-meta-room' + (meta.isUnassignedRoom ? ' is-unassigned' : '') + '" title="Room: ' + safeRoom + '"><span>' + safeRoom + '</span></span>';
html += '<div class="metric-item-row" draggable="true" data-metric="' + k + '" data-index="' + idx + '">' +
'<div class="metric-item-left">' +
'<span class="drag-handle">⠿</span>' +
switchHtml +
'<i class="fa-regular ' + iconClass + ' text-600 fa-fw flex-shrink-0"></i>' +
titleInput +
'</div>' +
'<div class="metric-item-right">' +
typeBadge +
roomBadge +
colorInput +
'<span class="metric-order-tag">#' + (idx + 1) + '</span>' +
'</div>' +
'</div>';
});
if (visibleCount === 0) {
listEl.innerHTML = '<div class="surface-ground border-1 surface-border border-round-lg p-3 text-center text-600 text-sm">No devices or sensors match the active filter.</div>';
} else {
listEl.innerHTML = html;
}
if (window.initHubitatPrimeSwitches) window.initHubitatPrimeSwitches(listEl);
listEl.querySelectorAll('input[type="checkbox"]').forEach(function(chk) {
chk.addEventListener('change', function(e) {
e.preventDefault();
e.stopPropagation();
var m = chk.getAttribute('data-metric');
self.metricVisibility[m] = chk.checked;
self.updateSuggestedSubAppName(false);
if (self.renderAllCharts) self.renderAllCharts();
if (self.onConfigChanged) self.onConfigChanged(true);
});
});
listEl.querySelectorAll('.metric-color-input').forEach(function(inp) {
inp.addEventListener('input', function() {
var m = inp.getAttribute('data-metric');
self.metricColors[m] = self.sanitizeHexColor(inp.value, self.getDefaultColor(m));
if (self.renderAllCharts) self.renderAllCharts();
if (self.onConfigChanged) self.onConfigChanged(false);
});
inp.addEventListener('change', function() {
if (self.onConfigChanged) self.onConfigChanged(true);
});
});
listEl.querySelectorAll('.metric-title-input').forEach(function(inp) {
inp.addEventListener('input', function() {
var m = inp.getAttribute('data-metric');
var val = inp.value.trim();
if (val === '' || val === (self.metricOptions[m] || m)) {
delete self.metricCustomLabels[m];
} else {
self.metricCustomLabels[m] = inp.value;
}
self.updateSuggestedSubAppName(false);
if (self.renderAllCharts) self.renderAllCharts();
if (self.onConfigChanged) self.onConfigChanged(false);
});
inp.addEventListener('change', function() {
if (self.onConfigChanged) self.onConfigChanged(true);
});
});
var resetBtn = document.getElementById('resetMetricListBtn');
if (resetBtn && !resetBtn._hasListener) {
resetBtn._hasListener = true;
resetBtn.addEventListener('click', function(e) {
e.preventDefault();
e.stopPropagation();
self.metricColors = {};
self.metricCustomLabels = {};
self.metricOrder = Object.keys(self.metricOptions);
self.metricVisibility = {};
self.metricOrder.forEach(function(k) {
self.metricVisibility[k] = false;
});
if (self._metricTypeMultiSelect) self._metricTypeMultiSelect.resetAll();
if (self._metricRoomMultiSelect) self._metricRoomMultiSelect.resetAll();
var fInp = document.getElementById('metricFilterInput');
var fClr = document.getElementById('metricFilterClearBtn');
if (fInp) fInp.value = '';
if (fClr) fClr.style.display = 'none';
self.renderMetricOrderList();
self.syncMetricSortDropdown();
self.updateSuggestedSubAppName(false);
if (self.renderAllCharts) self.renderAllCharts();
if (self.onConfigChanged) self.onConfigChanged(true);
});
}
var rows = listEl.querySelectorAll('.metric-item-row');
rows.forEach(function(row) {
row.addEventListener('dragstart', function(e) {
if (e.target && e.target.tagName && (e.target.tagName.toUpperCase() === 'INPUT')) {
e.preventDefault();
return;
}
self._draggedRowMetric = row.getAttribute('data-metric');
row.classList.add('dragging');
e.dataTransfer.effectAllowed = 'move';
try { e.dataTransfer.setData('text/plain', self._draggedRowMetric || ''); } catch (err) {}
});
row.addEventListener('dragend', function(e) {
if (e) { e.preventDefault(); e.stopPropagation(); }
row.classList.remove('dragging');
rows.forEach(function(r) { r.classList.remove('drag-over'); });
self._draggedRowMetric = null;
});
row.addEventListener('dragover', function(e) {
if (!self._draggedRowMetric) return;
e.preventDefault();
e.dataTransfer.dropEffect = 'move';
if (row.getAttribute('data-metric') !== self._draggedRowMetric) {
row.classList.add('drag-over');
}
});
row.addEventListener('dragleave', function(e) {
if (e) { e.preventDefault(); e.stopPropagation(); }
row.classList.remove('drag-over');
});
row.addEventListener('drop', function(e) {
if (!self._draggedRowMetric) return;
e.preventDefault();
e.stopPropagation();
row.classList.remove('drag-over');
var srcMetric = self._draggedRowMetric;
var tgtMetric = row.getAttribute('data-metric');
self._draggedRowMetric = null;
if (!srcMetric || !tgtMetric || srcMetric === tgtMetric) return;
var srcIdx = self.metricOrder.indexOf(srcMetric);
var tgtIdx = self.metricOrder.indexOf(tgtMetric);
if (srcIdx !== -1 && tgtIdx !== -1 && srcIdx !== tgtIdx) {
var item = self.metricOrder.splice(srcIdx, 1)[0];
self.metricOrder.splice(tgtIdx, 0, item);
self.syncMetricSortDropdown('custom');
self.renderMetricOrderList();
self.updateSuggestedSubAppName(false);
if (self.renderAllCharts) self.renderAllCharts();
if (self.onConfigChanged) self.onConfigChanged(true);
}
});
});
self.updateSuggestedSubAppName(false);
},
        """
    }
}

String getSubAppInitJs() {
    return getCachedChildStaticString("subAppInitJs") {
        """
_saveTimer: null,
_isSaving: false,
_pendingSave: false,
init: function() {
var self = this;
var allKeys = Object.keys(self.metricOptions);
var activeList = Array.isArray(self.cfg.metrics) ? self.cfg.metrics : String(self.cfg.metrics !== undefined ? self.cfg.metrics : '').split(',').filter(Boolean);
var savedOrder = Array.isArray(self.cfg.metricOrder) && self.cfg.metricOrder.length > 0 ? self.cfg.metricOrder : activeList.slice();
self.metricOrder = savedOrder.filter(function(k) { return self.metricOptions[k]; });
allKeys.forEach(function(k) { if (self.metricOrder.indexOf(k) === -1) self.metricOrder.push(k); });
allKeys.forEach(function(k) {
self.metricVisibility[k] = (activeList.indexOf(k) !== -1);
});
self.metricColors = Object.assign({}, self.cfg.colors || {});
self.metricCustomLabels = Object.assign({}, self.cfg.labels || {});
self.currentPreset = self.cfg.preset || 'month';
self.currentGranularity = self.cfg.granularity || '60';
self.currentSmoothing = self.sanitizeSmoothing ? self.sanitizeSmoothing(self.cfg.smoothing || 'off') : (self.cfg.smoothing || 'off');
self.currentYScale = self.cfg.yScale || 'adjusted';
self.showTitles = String(self.cfg.showTitles !== 'false');
self.showStats = String(self.cfg.showStats !== 'false');
self.enableSyncScrub = (String(self.cfg.syncScrub) !== 'false');
self.currentTheme = self.cfg.theme || 'auto';
self.enableZoomPan = (String(self.cfg.zoom) === 'true');
self.currentLayout = String(self.sanitizeCols ? self.sanitizeCols(self.cfg.cols || '1') : (self.cfg.cols || '1'));
self.fsHeight = self.sanitizeHeight(self.cfg.height || '320px');
var subAppAccordions = [
{ id: 'graphSettingsAccordion', icon: 'graphSettingsAccordionIcon', defaultOpen: false },
{ id: 'generalSettingsAccordion', icon: 'generalSettingsAccordionIcon', defaultOpen: false },
{ id: 'visibleGraphsAccordion', icon: 'visibleGraphsAccordionIcon', defaultOpen: false },
{ id: 'previewAccordion', icon: 'previewAccordionIcon', defaultOpen: true },
{ id: 'urlsAccordion', icon: 'urlsAccordionIcon', defaultOpen: false }
];
var rememberAcc = (self.rememberChildAccordions !== false);
var applyAccordionInitialStates = function() {
subAppAccordions.forEach(function(item) {
var el = document.getElementById(item.id);
if (!el) return;
if (rememberAcc) {
var savedState = null;
try { savedState = localStorage.getItem(self.storageKey('acc_' + item.id)); } catch (eLs) {}
el.open = (savedState === 'true') ? true : ((savedState === 'false') ? false : Boolean(item.defaultOpen));
} else {
try { localStorage.removeItem(self.storageKey('acc_' + item.id)); } catch (eLs) {}
el.open = Boolean(item.defaultOpen);
}
});
};
applyAccordionInitialStates();
self.setupAccordionToggles(subAppAccordions);
if (rememberAcc) {
subAppAccordions.forEach(function(item) {
var el = document.getElementById(item.id);
if (!el) return;
el.addEventListener('toggle', function() {
try { localStorage.setItem(self.storageKey('acc_' + item.id), el.open ? 'true' : 'false'); } catch (eLs) {}
});
});
} else {
window.addEventListener('pageshow', function(ev) {
if (ev && ev.persisted) {
applyAccordionInitialStates();
}
});
}
var previewAcc = document.getElementById('previewAccordion');
if (previewAcc) {
previewAcc.addEventListener('toggle', function() {
if (previewAcc.open) self.renderAllCharts();
});
}
if (self.currentPreset === 'custom') {
self.currentFromDate = (self.cfg.fromDate && self.availableDates.indexOf(self.cfg.fromDate) !== -1) ? self.cfg.fromDate : (self.availableDates[0] || '');
self.currentToDate = (self.cfg.toDate && self.availableDates.indexOf(self.cfg.toDate) !== -1) ? self.cfg.toDate : (self.availableDates[self.availableDates.length - 1] || '');
} else {
var initRange = self.calculatePresetDates(self.currentPreset);
self.currentFromDate = initRange.from;
self.currentToDate = initRange.to;
}
self.setupHostHeaderObserver();
self.setupWindowResizeListener();
self.applySubAppTheme(self.currentTheme);

self.ensureGeneralSettingsHydrated = function() {
if (self._settingsControlsHydrated) return;
self._settingsControlsHydrated = true;
self.populateFormFields();
};
self.ensureVisibleGraphsHydrated = function() {
if (self._visibleGraphsHydrated) return;
self._visibleGraphsHydrated = true;
self.renderMetricOrderList();
};
self.ensureGraphSettingsHydrated = function() {
self.ensureGeneralSettingsHydrated();
self.ensureVisibleGraphsHydrated();
};
self.ensureUrlsHydrated = function() {
if (self._urlsHydrated) return;
self._urlsHydrated = true;
self.renderUrls();
self.setupCopyButtons();
};

var graphSettingsAcc = document.getElementById('graphSettingsAccordion');
var generalSettingsAcc = document.getElementById('generalSettingsAccordion');
var visibleGraphsAcc = document.getElementById('visibleGraphsAccordion');
if (graphSettingsAcc) {
if (graphSettingsAcc.open) {
if (!generalSettingsAcc || generalSettingsAcc.open) self.ensureGeneralSettingsHydrated();
if (visibleGraphsAcc && visibleGraphsAcc.open) self.ensureVisibleGraphsHydrated();
} else {
graphSettingsAcc.addEventListener('toggle', function() {
if (graphSettingsAcc.open) {
if (!generalSettingsAcc || generalSettingsAcc.open) self.ensureGeneralSettingsHydrated();
if (visibleGraphsAcc && visibleGraphsAcc.open) self.ensureVisibleGraphsHydrated();
}
});
}
}
if (generalSettingsAcc) {
generalSettingsAcc.addEventListener('toggle', function() {
if (generalSettingsAcc.open) self.ensureGeneralSettingsHydrated();
});
var genSummary = generalSettingsAcc.querySelector('summary');
if (genSummary) {
genSummary.addEventListener('mouseenter', function() { self.ensureGeneralSettingsHydrated(); }, { once: true });
genSummary.addEventListener('focusin', function() { self.ensureGeneralSettingsHydrated(); }, { once: true });
}
}
if (visibleGraphsAcc) {
visibleGraphsAcc.addEventListener('toggle', function() {
if (visibleGraphsAcc.open) self.ensureVisibleGraphsHydrated();
});
var vgSummary = visibleGraphsAcc.querySelector('summary');
if (vgSummary) {
vgSummary.addEventListener('mouseenter', function() { self.ensureVisibleGraphsHydrated(); }, { once: true });
vgSummary.addEventListener('focusin', function() { self.ensureVisibleGraphsHydrated(); }, { once: true });
}
}
var urlsAcc = document.getElementById('urlsAccordion');
if (urlsAcc) {
if (urlsAcc.open) {
self.ensureUrlsHydrated();
} else {
urlsAcc.addEventListener('toggle', function() {
if (urlsAcc.open) self.ensureUrlsHydrated();
});
}
}

self._onInitialChartsPainted = function() {
if (self._idleHydrationScheduled) return;
self._idleHydrationScheduled = true;
var runIdle = function() {
self.ensureGeneralSettingsHydrated();
self.ensureUrlsHydrated();
if (typeof window.requestIdleCallback === 'function') {
window.requestIdleCallback(function() { self.ensureVisibleGraphsHydrated(); }, { timeout: 1200 });
} else {
setTimeout(function() { self.ensureVisibleGraphsHydrated(); }, 350);
}
};
if (typeof window.requestIdleCallback === 'function') {
window.requestIdleCallback(runIdle, { timeout: 600 });
} else {
setTimeout(runIdle, 250);
}
};

self.loadSelectedDateFiles();
setTimeout(function() {
self.startLivePolling();
self.setupVisibilityListener();
self.syncHostPageTitleAndHeader();
if (window.autoCommitHubitatAppInstall) {
window.autoCommitHubitatAppInstall(self.childId, self.installCommitted);
}
}, 0);
},
applySubAppTheme: function(themePref) {
var self = this;
var resolved = self.applyThemeAttribute(themePref);
var isDark = (resolved === 'dark');
var gridColor = isDark ? 'rgba(255, 255, 255, 0.08)' : 'rgba(0, 0, 0, 0.06)';
var tickColor = isDark ? '#94a3b8' : '#6c757d';
if (typeof Chart !== 'undefined') {
Chart.defaults.color = tickColor;
Chart.defaults.borderColor = gridColor;
}
},
populateFormFields: function() {
var self = this;
var fromSelect = document.getElementById('dateFilterFrom');
var toSelect = document.getElementById('dateFilterTo');
var customRow = document.getElementById('customDateRangeGroup');
self.populateDateRangeOptions(fromSelect, toSelect);
function syncDateRangeState() {
if (self.currentPreset === 'custom') {
if (customRow) customRow.style.display = 'flex';
self.currentFromDate = (fromSelect && fromSelect.value) ? fromSelect.value : ((self.cfg.fromDate && self.availableDates.indexOf(self.cfg.fromDate) !== -1) ? self.cfg.fromDate : (self.availableDates[0] || ''));
self.currentToDate = (toSelect && toSelect.value) ? toSelect.value : ((self.cfg.toDate && self.availableDates.indexOf(self.cfg.toDate) !== -1) ? self.cfg.toDate : (self.availableDates[self.availableDates.length - 1] || ''));
} else {
if (customRow) customRow.style.display = 'none';
var range = self.calculatePresetDates(self.currentPreset);
self.currentFromDate = range.from;
self.currentToDate = range.to;
}
if (fromSelect) fromSelect.value = self.currentFromDate;
if (toSelect) toSelect.value = self.currentToDate;
}
document.getElementById('datePresetSelector').value = self.currentPreset;
if (fromSelect && self.cfg.fromDate && self.availableDates.indexOf(self.cfg.fromDate) !== -1) fromSelect.value = self.cfg.fromDate;
if (toSelect && self.cfg.toDate && self.availableDates.indexOf(self.cfg.toDate) !== -1) toSelect.value = self.cfg.toDate;
syncDateRangeState();
document.getElementById('granularitySelector').value = self.currentGranularity;
document.getElementById('smoothingSelector').value = self.currentSmoothing;
document.getElementById('yScaleSelector').value = self.currentYScale;
document.getElementById('showTitlesSelector').value = self.showTitles;
document.getElementById('showStatsSelector').value = self.showStats;
document.getElementById('syncScrubbingSelector').value = String(self.enableSyncScrub);
document.getElementById('themeSelector').value = self.currentTheme;
document.getElementById('zoomPanSelector').value = String(self.enableZoomPan);
document.getElementById('layoutSelector').value = self.currentLayout;
document.getElementById('fsHeightInput').value = self.fsHeight;
if (window.initHubitatPrimeDropdowns) window.initHubitatPrimeDropdowns(document);
var nameInput = document.getElementById('subAppNameInput');
if (nameInput) {
var savedLabel = (self.cfg && self.cfg.label && String(self.cfg.label).trim() !== '') ? String(self.cfg.label).trim() : '';
var initialName = savedLabel || self.getSuggestedSubAppName();
nameInput.value = initialName;
self.userEditedSubAppName = (savedLabel !== '' && savedLabel !== self.getSuggestedSubAppName());
var initHdrTitleEl = document.getElementById('childViewHeaderTitle');
if (initHdrTitleEl) initHdrTitleEl.textContent = initialName;
nameInput.addEventListener('input', function() {
var trimmed = nameInput.value.trim();
self.userEditedSubAppName = (trimmed !== '' && trimmed !== self.getSuggestedSubAppName());
var hdrTitleEl = document.getElementById('childViewHeaderTitle');
if (hdrTitleEl) hdrTitleEl.textContent = trimmed || self.getSuggestedSubAppName();
self.syncHostPageTitleAndHeader();
self.onConfigChanged(false);
});
nameInput.addEventListener('change', function() {
self.syncHostPageTitleAndHeader();
self.onConfigChanged(true);
});
}
var heightInput = document.getElementById('fsHeightInput');
if (heightInput) {
var postAdjustTimer = null;
var hasUnrenderedHeightChange = false;
var heldNonArrowKeys = {};
var arrowHold = { keyDown: false, repeating: false, dir: 0, accelStartTs: 0, nextStepTs: 0, timer: null };

var getNowMs = function() {
return (typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now();
};

var isAnyInputKeyHeld = function() {
if (arrowHold.keyDown) return true;
var keys = Object.keys(heldNonArrowKeys);
for (var i = 0; i < keys.length; i++) {
if (heldNonArrowKeys[keys[i]]) return true;
}
return false;
};

var cancelPostAdjustTimer = function() {
if (postAdjustTimer) {
clearTimeout(postAdjustTimer);
postAdjustTimer = null;
}
};

var clearHoldRepeatTimer = function() {
arrowHold.repeating = false;
if (arrowHold.timer) {
clearTimeout(arrowHold.timer);
arrowHold.timer = null;
}
};

var applySettledHeightUpdate = function() {
cancelPostAdjustTimer();
if (!hasUnrenderedHeightChange) return;
var raw = String(heightInput.value || '').trim();
if (!raw || !/^-?\\d+(\\.\\d+)?\\s*(px|%|vh|rem|em)?\$/i.test(raw)) {
return;
}
hasUnrenderedHeightChange = false;
self.fsHeight = self.sanitizeHeight(raw || '320px') || '320px';
self.renderAllCharts();
self.onConfigChanged(true);
};

var schedulePostReleaseRender = function() {
cancelPostAdjustTimer();
if (!hasUnrenderedHeightChange || isAnyInputKeyHeld()) {
return;
}
postAdjustTimer = setTimeout(function() {
postAdjustTimer = null;
if (isAnyInputKeyHeld()) return;
applySettledHeightUpdate();
}, 300);
};

var stepHeightOnce = function(dir) {
var rawStr = String(heightInput.value || '').trim();
var fallbackStr = String(self.fsHeight || '320px').trim();
var isPct = /%\\s*\$/.test(rawStr) || (rawStr === '' && /%\\s*\$/.test(fallbackStr));
var numMatch = rawStr.match(/-?\\d+(\\.\\d+)?/);
var fbMatch = fallbackStr.match(/-?\\d+(\\.\\d+)?/);
var curVal = numMatch ? parseFloat(numMatch[0]) : (fbMatch ? parseFloat(fbMatch[0]) : (isPct ? 50 : 320));
if (isNaN(curVal)) curVal = isPct ? 50 : 320;

var nextFormatted = '320px';
var atCap = false;
if (isPct) {
var rawNextPct = curVal + dir;
var clampedPct = Math.max(0, Math.min(100, Math.round(rawNextPct * 10) / 10));
atCap = (dir < 0 && clampedPct <= 0) || (dir > 0 && clampedPct >= 100);
nextFormatted = ((Math.abs(clampedPct - Math.round(clampedPct)) < 0.001) ? Math.round(clampedPct) : clampedPct) + '%';
} else {
var clampedPx = Math.max(100, Math.min(10000, Math.round(curVal) + dir));
atCap = (dir < 0 && clampedPx <= 100) || (dir > 0 && clampedPx >= 10000);
nextFormatted = clampedPx + 'px';
}
if (heightInput.value !== nextFormatted || self.fsHeight !== nextFormatted) {
heightInput.value = nextFormatted;
self.fsHeight = nextFormatted;
hasUnrenderedHeightChange = true;
}
return { isPct: isPct, atCap: atCap };
};

var releaseArrowHold = function(startDebounce) {
clearHoldRepeatTimer();
arrowHold.keyDown = false;
arrowHold.dir = 0;
if (startDebounce) {
schedulePostReleaseRender();
}
};

var computeAcceleratedIntervalMs = function(isPct, stepTs) {
var heldSec = Math.max(0, (stepTs - arrowHold.accelStartTs) / 1000);
if (isPct) {
return Math.max(8, 190 * Math.pow(0.34, heldSec));
}
return Math.max(0.4, 175 * Math.pow(0.28, heldSec));
};

var runHoldRepeatTick = function() {
arrowHold.timer = null;
if (!arrowHold.keyDown || !arrowHold.repeating) return;
if (document.activeElement !== heightInput || document.hidden) {
heldNonArrowKeys = {};
releaseArrowHold(true);
return;
}
var nowTs = getNowMs();
var stepsThisWake = 0;
while (nowTs >= arrowHold.nextStepTs && stepsThisWake < 12) {
cancelPostAdjustTimer();
var res = stepHeightOnce(arrowHold.dir);
stepsThisWake++;
if (res.atCap) {
clearHoldRepeatTimer();
return;
}
arrowHold.nextStepTs += computeAcceleratedIntervalMs(res.isPct, arrowHold.nextStepTs);
}
if (nowTs > arrowHold.nextStepTs) {
arrowHold.nextStepTs = nowTs;
}
var waitMs = Math.max(0, Math.floor(arrowHold.nextStepTs - getNowMs()));
arrowHold.timer = setTimeout(runHoldRepeatTick, waitMs);
};

heightInput.addEventListener('keydown', function(e) {
cancelPostAdjustTimer();
if (e.key !== 'ArrowUp' && e.key !== 'ArrowDown') {
if (arrowHold.keyDown) {
releaseArrowHold(false);
}
if (e.key && e.key !== 'Tab' && e.key !== 'Shift' && e.key !== 'Control' && e.key !== 'Alt' && e.key !== 'Meta') {
heldNonArrowKeys[e.key] = true;
}
return;
}
e.preventDefault();
var dir = (e.key === 'ArrowUp') ? 1 : -1;
if (arrowHold.keyDown && arrowHold.dir === dir) {
return;
}
clearHoldRepeatTimer();
arrowHold.keyDown = true;
arrowHold.dir = dir;
var firstRes = stepHeightOnce(dir);
if (firstRes.atCap) {
return;
}
arrowHold.repeating = true;
arrowHold.timer = setTimeout(function() {
arrowHold.timer = null;
if (!arrowHold.keyDown || !arrowHold.repeating) return;
if (document.activeElement !== heightInput || document.hidden) {
heldNonArrowKeys = {};
releaseArrowHold(true);
return;
}
cancelPostAdjustTimer();
var secondRes = stepHeightOnce(arrowHold.dir);
if (secondRes.atCap) {
clearHoldRepeatTimer();
return;
}
var nowTs = getNowMs();
arrowHold.accelStartTs = nowTs;
var firstRepeatDelay = computeAcceleratedIntervalMs(secondRes.isPct, nowTs);
arrowHold.nextStepTs = nowTs + firstRepeatDelay;
arrowHold.timer = setTimeout(runHoldRepeatTick, Math.max(0, Math.floor(firstRepeatDelay)));
}, 230);
});

heightInput.addEventListener('keyup', function(e) {
if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
var relDir = (e.key === 'ArrowUp') ? 1 : -1;
if (!arrowHold.keyDown || arrowHold.dir === relDir) {
releaseArrowHold(true);
}
return;
}
if (e.key && heldNonArrowKeys[e.key]) {
delete heldNonArrowKeys[e.key];
}
schedulePostReleaseRender();
});

window.addEventListener('blur', function() {
heldNonArrowKeys = {};
if (arrowHold.keyDown) {
releaseArrowHold(true);
} else {
schedulePostReleaseRender();
}
});

document.addEventListener('visibilitychange', function() {
if (document.hidden) {
heldNonArrowKeys = {};
if (arrowHold.keyDown) {
releaseArrowHold(true);
} else {
schedulePostReleaseRender();
}
}
});

heightInput.addEventListener('input', function() {
if (arrowHold.keyDown) {
releaseArrowHold(false);
}
cancelPostAdjustTimer();
var raw = String(heightInput.value || '').trim();
if (!raw || !/^-?\\d+(\\.\\d+)?\\s*(px|%|vh|rem|em)?\$/i.test(raw)) {
return;
}
hasUnrenderedHeightChange = true;
if (!isAnyInputKeyHeld()) {
schedulePostReleaseRender();
}
});

var commitHeightInput = function() {
heldNonArrowKeys = {};
releaseArrowHold(false);
cancelPostAdjustTimer();
var normalized = self.sanitizeHeight(heightInput.value || '320px') || '320px';
var valueDiffers = (heightInput.value !== normalized) || (self.fsHeight !== normalized);
heightInput.value = normalized;
self.fsHeight = normalized;
if (hasUnrenderedHeightChange || valueDiffers) {
hasUnrenderedHeightChange = false;
self.renderAllCharts();
self.onConfigChanged(true);
}
};
heightInput.addEventListener('change', commitHeightInput);
heightInput.addEventListener('blur', commitHeightInput);
}
self.applySubAppTheme(self.currentTheme);
if (self.setupHubitatThemeObserver) {
self.setupHubitatThemeObserver();
}
if (window.matchMedia) {
window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', function() {
if (self.currentTheme === 'auto') {
self.applySubAppTheme('auto');
self.renderAllCharts();
}
});
}
document.getElementById('datePresetSelector').addEventListener('change', function(e) {
self.currentPreset = e.target.value;
syncDateRangeState();
self.loadSelectedDateFiles();
self.onConfigChanged(true);
});
if (fromSelect) {
fromSelect.addEventListener('change', function() {
if (toSelect && fromSelect.value > toSelect.value) toSelect.value = fromSelect.value;
self.currentFromDate = fromSelect.value;
if (toSelect) self.currentToDate = toSelect.value;
self.loadSelectedDateFiles();
self.onConfigChanged(true);
});
}
if (toSelect) {
toSelect.addEventListener('change', function() {
if (fromSelect && toSelect.value < fromSelect.value) fromSelect.value = toSelect.value;
if (fromSelect) self.currentFromDate = fromSelect.value;
self.currentToDate = toSelect.value;
self.loadSelectedDateFiles();
self.onConfigChanged(true);
});
}
document.getElementById('themeSelector').addEventListener('change', function(e) {
self.currentTheme = e.target.value;
self.applySubAppTheme(self.currentTheme);
self.renderAllCharts();
self.onConfigChanged(true);
});
var fieldMap = {
granularitySelector: function(v) { self.currentGranularity = v; },
smoothingSelector: function(v) { self.currentSmoothing = self.sanitizeSmoothing ? self.sanitizeSmoothing(v) : v; },
yScaleSelector: function(v) { self.currentYScale = v; },
showTitlesSelector: function(v) { self.showTitles = v; },
showStatsSelector: function(v) { self.showStats = v; },
syncScrubbingSelector: function(v) {
self.enableSyncScrub = (v === 'true');
if (!self.enableSyncScrub && self.clearSyncScrub) self.clearSyncScrub(null);
},
zoomPanSelector: function(v) { self.enableZoomPan = (v === 'true'); },
layoutSelector: function(v) { self.currentLayout = v; }
};
Object.keys(fieldMap).forEach(function(id) {
var el = document.getElementById(id);
if (el) {
el.addEventListener('change', function() {
fieldMap[id](el.value);
if (id === 'zoomPanSelector' && self.enableZoomPan) {
self.ensureZoomLibsLoaded(function() {
self.renderAllCharts();
});
} else {
self.renderAllCharts();
}
self.onConfigChanged(true);
});
}
});
},
setupWindowResizeListener: function() {
var self = this;
if (self._hasWindowResizeListener) return;
self._hasWindowResizeListener = true;
var resizeTimer = null;
var onWinResize = function() {
if (self._pageUnloading) return;
if (resizeTimer) clearTimeout(resizeTimer);
resizeTimer = setTimeout(function() {
resizeTimer = null;
if (self.renderAllCharts) self.renderAllCharts();
}, 100);
};
window.addEventListener('resize', onWinResize);
var topWin = null;
try {
if (window.top && window.top !== window) {
topWin = window.top;
topWin.addEventListener('resize', onWinResize);
}
} catch (eTop) { topWin = null; }
var cleanupResize = function() {
if (resizeTimer) clearTimeout(resizeTimer);
window.removeEventListener('resize', onWinResize);
if (topWin) {
try { topWin.removeEventListener('resize', onWinResize); } catch (eRm) {}
}
};
window.addEventListener('pagehide', cleanupResize);
window.addEventListener('beforeunload', cleanupResize);
},
renderUrls: function() {
var self = this;
var u = self.urls || {};
document.getElementById('childSvgFull').value = window.location.origin + (u.svgUrl || '');
document.getElementById('childSvgCompact').value = window.location.origin + (u.compactSvgUrl || '');
document.getElementById('childFsFull').value = window.location.origin + (u.fullscreenUrl || '');
document.getElementById('childFsCompact').value = window.location.origin + (u.compactFullscreenUrl || '');
},
setupCopyButtons: function() {
document.querySelectorAll('.btn-copy-url').forEach(function(btn) {
btn.addEventListener('click', function(e) {
e.preventDefault();
var inp = document.getElementById(btn.getAttribute('data-target'));
if (!inp) return;
inp.select();
if (navigator.clipboard && window.isSecureContext) {
navigator.clipboard.writeText(inp.value);
} else {
document.execCommand('copy');
}
var orig = btn.getAttribute('data-orig-html') || btn.innerHTML;
btn.setAttribute('data-orig-html', orig);
btn.innerHTML = '<span class="p-button-icon p-button-icon-left fa-regular fa-check"></span><span class="p-button-label">Copied!</span>';
setTimeout(function() {
btn.innerHTML = orig;
}, 1500);
});
});
},
onConfigChanged: function(immediate) {
var self = this;
if (self._saveTimer) {
clearTimeout(self._saveTimer);
self._saveTimer = null;
}
if (immediate) {
self.saveConfigNow();
} else {
self._saveTimer = setTimeout(function() {
self._saveTimer = null;
self.saveConfigNow();
}, 150);
}
},
saveConfigNow: async function() {
var self = this;
if (self._isSaving) {
self._pendingSave = true;
return;
}
self._isSaving = true;
var payload = self.buildViewConfigPayload();
try {
var resp = await fetch(self.apiUpdatePath, {
method: 'POST',
headers: { 'Content-Type': 'application/json' },
body: JSON.stringify(payload)
});
var data = await resp.json();
if (resp.ok && data && data.success) {
self.cfg = data.config;
self.urls = data.urls;
if (self._urlsHydrated) self.renderUrls();
}
} catch (err) {
} finally {
self._isSaving = false;
if (self._pendingSave) {
self._pendingSave = false;
self.saveConfigNow();
}
}
}
        """
    }
}

def renderCompactFullscreenEndpoint() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        warnLog("Rejected unauthorized request to /fullscreen.")
        return render(status: 401, text: "401 Unauthorized: Invalid or missing access token.")
    }
    debugLog("Rendering /fullscreen endpoint.")
    Map cfg = (params.metrics && !params.id) ? null : (getEffectiveConfig() + [id: app.id])
    String html = generateStandaloneHtml(cfg)
    return render(contentType: "text/html", data: html)
}

def renderCompactSvgEndpoint() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        warnLog("Rejected unauthorized request to /svg.")
        return render(status: 401, text: "401 Unauthorized: Invalid or missing access token.")
    }
    debugLog("Rendering /svg endpoint.")
    Map cfg = (params.metrics && !params.id) ? null : (getEffectiveConfig() + [id: app.id])
    String html = generateSvgHtml(cfg)
    return render(contentType: "text/html", data: html)
}

String getSharedChartEndpointConfigJs() {
    return getCachedChildStaticString("sharedChartEndpointConfigJs") {
        """
sanitizeHeight: function(val) {
if (val === undefined || val === null) return '';
var trimmed = String(val).trim();
if (!trimmed) return '';
var m = trimmed.match(/^(-?\\d+(?:\\.\\d+)?)\\s*(px|%|vh|rem|em)?\$/i);
if (m) {
var num = parseFloat(m[1]);
if (isNaN(num)) return '320px';
var unit = (m[2] || 'px').toLowerCase();
if (unit === '%') {
var clampedPct = Math.max(0, Math.min(100, num));
var cleanPct = (Math.abs(clampedPct - Math.round(clampedPct)) < 0.001) ? Math.round(clampedPct) : Number(clampedPct.toFixed(1));
return cleanPct + '%';
}
if (unit === 'px') {
var clampedPx = Math.max(100, Math.min(10000, Math.round(num)));
return clampedPx + 'px';
}
if (unit === 'vh') {
var clampedVh = Math.max(0, Math.min(100, Math.round(num)));
return clampedVh + 'vh';
}
return Math.max(1, Math.min(1000, Math.round(num))) + unit;
}
return '320px';
},
sanitizeHexColor: function(val, fallback) {
if (val && /^#[0-9a-fA-F]{6}\$/.test(String(val).trim())) {
return String(val).trim();
}
return fallback || '#007bff';
},
getDefaultColor: function(k) {
var palette = ['#007bff', '#e83e8c', '#20c997', '#fd7e14', '#6f42c1', '#17a2b8', '#28a745', '#dc3545', '#6610f2', '#0dcaf0', '#ffc107', '#198754'];
var keys = this.metricOptions ? Object.keys(this.metricOptions) : [];
var idx = keys.indexOf(k);
if (idx !== -1) return palette[idx % palette.length];
var h = 0, s = String(k || '');
for (var i = 0; i < s.length; i++) h = ((h << 5) - h + s.charCodeAt(i)) | 0;
return palette[Math.abs(h) % palette.length];
},
populateDateRangeOptions: function(fromSelect, toSelect) {
if (!fromSelect || !toSelect || !this.availableDates) return;
fromSelect.innerHTML = '';
toSelect.innerHTML = '';
this.availableDates.forEach(function(d) {
var o1 = document.createElement('option'); o1.value = d; o1.textContent = d; fromSelect.appendChild(o1);
var o2 = document.createElement('option'); o2.value = d; o2.textContent = d; toSelect.appendChild(o2);
});
},
calculatePresetDates: function(preset) {
if (!this.availableDates || this.availableDates.length === 0) return { from: '', to: '' };
var latest = this.availableDates[this.availableDates.length - 1];
var parts = latest.split('-');
var latestDate = new Date(parts[0], parts[1] - 1, parts[2]);
var fromDate = new Date(latestDate.getTime());
if (preset === 'week') fromDate.setDate(fromDate.getDate() - 6);
else if (preset === 'month') fromDate.setMonth(fromDate.getMonth() - 1);
else if (preset === 'year') fromDate.setFullYear(fromDate.getFullYear() - 1);
var y = fromDate.getFullYear();
var m = String(fromDate.getMonth() + 1).padStart(2, '0');
var d = String(fromDate.getDate()).padStart(2, '0');
var fromStr = y + '-' + m + '-' + d;
var filtered = this.availableDates.filter(function(dt) { return dt >= fromStr && dt <= latest; });
return { from: filtered.length > 0 ? filtered[0] : this.availableDates[0], to: latest };
},
onLivePointPolled: async function(lastReadStr, recentLines) {
var self = this;
var latestAvailableDate = (self.availableDates && self.availableDates.length > 0) ? self.availableDates[self.availableDates.length - 1] : '';
var includesLatestDate = (self.currentPreset !== 'custom') || (!latestAvailableDate) || (self.currentToDate >= latestAvailableDate);
if (includesLatestDate) {
var mergeIncomingPoints = function(incomingList) {
if (!Array.isArray(incomingList) || incomingList.length === 0) return;
incomingList.forEach(function(pt) {
var existingIdx = -1;
for (var idx = self.loadedDataPoints.length - 1; idx >= Math.max(0, self.loadedDataPoints.length - 30); idx--) {
if (self.loadedDataPoints[idx].time === pt.time || self.loadedDataPoints[idx].epoch === pt.epoch) {
existingIdx = idx;
break;
}
}
if (existingIdx !== -1) {
self.loadedDataPoints[existingIdx] = Object.assign({}, self.loadedDataPoints[existingIdx], pt);
} else {
self.loadedDataPoints.push(pt);
}
});
};
if (Array.isArray(recentLines) && recentLines.length > 0) {
mergeIncomingPoints(self.parseMetricContent(recentLines.join('\\n')));
}
if (Array.isArray(self.pendingLines) && self.pendingLines.length > 0) {
mergeIncomingPoints(self.parseMetricContent(self.pendingLines.join('\\n')));
}
if (lastReadStr && lastReadStr !== '--' && self.liveMetrics) {
var newPoint = {
epoch: Date.now(),
time: lastReadStr
};
var hasAnyDeviceVal = false;
for (var mk in self.liveMetrics) {
if (Object.prototype.hasOwnProperty.call(self.liveMetrics, mk) && /^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+\$/.test(mk)) {
var v = self.liveMetrics[mk];
if (v !== undefined && v !== null && !isNaN(v)) {
newPoint[mk] = Number(v);
hasAnyDeviceVal = true;
}
}
}
if (hasAnyDeviceVal) {
var lastLoaded = self.loadedDataPoints.length > 0 ? self.loadedDataPoints[self.loadedDataPoints.length - 1] : null;
if (lastLoaded && lastLoaded.time === newPoint.time) {
self.loadedDataPoints[self.loadedDataPoints.length - 1] = Object.assign({}, lastLoaded, newPoint);
} else {
self.loadedDataPoints.push(newPoint);
}
}
}
if (self.renderAllCharts) self.renderAllCharts();
}
},
computeNiceStep: function(spanVal) {
var safeSpan = (spanVal && spanVal > 0) ? spanVal : 1;
var rough = safeSpan / 6;
var pow10 = Math.pow(10, Math.floor(Math.log(rough) / Math.LN10));
var frac = rough / pow10;
var niceFrac = (frac <= 1) ? 1 : ((frac <= 2) ? 2 : ((frac <= 2.5) ? 2.5 : ((frac <= 5) ? 5 : 10)));
return Number((niceFrac * pow10).toPrecision(6));
},
computeYAxisConfig: function(k, allRawValues, gridColor, tickColor) {
var yAxisConfig = {
grid: { color: gridColor },
ticks: { color: tickColor }
};
var binMeta = this.getBinaryMeta ? this.getBinaryMeta(k) : null;
if (binMeta) {
var granMin = parseInt(this.currentGranularity, 10) || 1;
if (granMin <= 1) {
return {
min: 0,
max: 1,
beginAtZero: true,
grid: { color: gridColor },
ticks: {
stepSize: 1,
autoSkip: false,
color: tickColor,
callback: function(val) {
if (val === 0) return binMeta[0];
if (val === 1) return binMeta[1];
return '';
}
}
};
}
if (!allRawValues || allRawValues.length === 0) {
return {
min: 0,
max: 1,
beginAtZero: true,
grid: { color: gridColor },
ticks: {
stepSize: 0.25,
color: tickColor,
callback: function(v) { return Math.round(Number(v) * 100) + '%'; }
}
};
}
var bMin = Math.min.apply(null, allRawValues);
var bMax = Math.max.apply(null, allRawValues);
if (this.currentYScale === 'adjusted' && bMax > bMin) {
var bSpan = bMax - bMin;
var bPadMin = Math.max(0, bMin - (bSpan * 0.10));
var bPadMax = Math.min(1, bMax + (bSpan * 0.10));
var bStepPct = this.computeNiceStep((bPadMax - bPadMin) * 100);
var bStep = Math.max(0.01, bStepPct / 100);
var bAdjMin = Math.max(0, Math.floor(bPadMin / bStep) * bStep);
var bAdjMax = Math.min(1, Math.ceil(bPadMax / bStep) * bStep);
if (bAdjMax <= bAdjMin) bAdjMax = Math.min(1, bAdjMin + bStep);
if (bAdjMax <= bAdjMin) { bAdjMin = 0; bAdjMax = 1; bStep = 0.25; }
return {
min: Number(bAdjMin.toFixed(4)),
max: Number(bAdjMax.toFixed(4)),
beginAtZero: (bAdjMin === 0),
grid: { color: gridColor },
ticks: {
stepSize: Number(bStep.toFixed(4)),
color: tickColor,
callback: function(v) { return (Math.round(Number(v) * 1000) / 10) + '%'; }
}
};
}
return {
min: 0,
max: 1,
beginAtZero: true,
grid: { color: gridColor },
ticks: {
stepSize: 0.25,
color: tickColor,
callback: function(v) { return Math.round(Number(v) * 100) + '%'; }
}
};
}
if (!allRawValues || allRawValues.length === 0) {
yAxisConfig.min = 0;
yAxisConfig.max = 10;
yAxisConfig.beginAtZero = true;
return yAxisConfig;
}
var minVal = Math.min.apply(null, allRawValues);
var maxVal = Math.max.apply(null, allRawValues);
var attr = this.getDeviceAttrFromKey ? this.getDeviceAttrFromKey(k) : String(k || '');
var isBoundedPercent = (attr === 'humidity' || attr === 'battery');
var canBeNegative = (attr === 'temperature' || minVal < 0);
if (this.currentYScale === 'adjusted') {
var span = maxVal - minVal;
if (span === 0) {
span = (maxVal === 0) ? 2 : Math.max(Math.abs(maxVal) * 0.1, 1);
}
var padMin = minVal - (span * 0.10);
var padMax = maxVal + (span * 0.10);
if (!canBeNegative && minVal >= 0) {
padMin = Math.max(0, padMin);
}
if (isBoundedPercent && maxVal <= 100) {
padMax = Math.min(100, padMax);
}
var adjStep = this.computeNiceStep(padMax - padMin);
var adjMin = Math.floor(padMin / adjStep) * adjStep;
var adjMax = Math.ceil(padMax / adjStep) * adjStep;
if (!canBeNegative && minVal >= 0 && adjMin < 0) adjMin = 0;
if (isBoundedPercent && maxVal <= 100 && adjMax > 100) adjMax = 100;
if (adjMax <= adjMin) adjMax = adjMin + adjStep;
yAxisConfig.min = Number(adjMin.toFixed(4));
yAxisConfig.max = Number(adjMax.toFixed(4));
yAxisConfig.beginAtZero = false;
yAxisConfig.ticks = { stepSize: adjStep, color: tickColor };
} else {
if (isBoundedPercent && minVal >= 0 && maxVal <= 100) {
yAxisConfig.min = 0;
yAxisConfig.max = 100;
yAxisConfig.beginAtZero = true;
yAxisConfig.ticks = { stepSize: 20, color: tickColor };
} else {
var fullMin = (minVal < 0) ? (minVal * 1.05) : 0;
var fullMax = (maxVal > 0) ? (maxVal * 1.05) : (minVal < 0 ? 0 : 10);
if (fullMax === fullMin) fullMax = fullMin + 10;
var fullStep = this.computeNiceStep(fullMax - fullMin);
yAxisConfig.min = (minVal < 0) ? Number((Math.floor(fullMin / fullStep) * fullStep).toFixed(4)) : 0;
yAxisConfig.max = (maxVal <= 0 && minVal < 0) ? 0 : Number((Math.ceil(fullMax / fullStep) * fullStep).toFixed(4));
if (yAxisConfig.max <= yAxisConfig.min) yAxisConfig.max = yAxisConfig.min + fullStep;
yAxisConfig.beginAtZero = (yAxisConfig.min === 0 || yAxisConfig.max === 0);
yAxisConfig.ticks = { stepSize: fullStep, color: tickColor };
}
}
return yAxisConfig;
},
sanitizeCols: function(raw) {
var n = parseInt(String(raw || '1').trim(), 10);
if (isNaN(n) || n < 1) return 1;
if (n > 10) return 10;
return n;
},
sanitizeSmoothing: function(raw) {
var s = String(raw || 'off').trim().toLowerCase();
return (s === 'light' || s === 'medium' || s === 'high') ? s : 'off';
},
sanitizeMetricKeys: function(rawList) {
var arr = Array.isArray(rawList) ? rawList : String(rawList || '').split(',');
return arr.map(function(x) { return String(x || '').trim(); }).filter(function(k) {
return /^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+\$/.test(k);
});
},
sanitizePreset: function(raw) {
var p = String(raw || 'month').trim().toLowerCase();
return (p === 'day' || p === 'week' || p === 'month' || p === 'year' || p === 'custom') ? p : 'month';
},
sanitizeDateIso: function(raw) {
var d = String(raw || '').trim();
return /^\\d{4}-\\d{2}-\\d{2}\$/.test(d) ? d : '';
},
sanitizeGranularity: function(raw) {
var g = String(raw || '60').trim();
return (g === '1' || g === '5' || g === '15' || g === '60') ? g : '60';
},
sanitizeTheme: function(raw) {
var t = String(raw || 'auto').trim().toLowerCase();
return (t === 'auto' || t === 'light' || t === 'dark') ? t : 'auto';
},
applyEndpointConfigOrParams: function(defaultMetrics) {
var params = new URLSearchParams(window.location.search);
var cfg = this.savedConfig;
var fallbackList = this.sanitizeMetricKeys(defaultMetrics);
if (cfg && cfg.id !== undefined) {
this.activeMetrics = this.sanitizeMetricKeys(cfg.metrics !== undefined ? cfg.metrics : defaultMetrics);
this.currentPreset = this.sanitizePreset(cfg.preset || 'month');
this.currentGranularity = this.sanitizeGranularity(cfg.granularity || '60');
this.currentSmoothing = this.sanitizeSmoothing(cfg.smoothing || 'off');
this.currentYScale = (String(cfg.yScale || 'adjusted').trim().toLowerCase() === 'full') ? 'full' : 'adjusted';
this.showTitles = (String(cfg.showTitles || 'true').trim().toLowerCase() === 'false') ? 'false' : 'true';
this.showStats = (String(cfg.showStats || 'true').trim().toLowerCase() === 'false') ? 'false' : 'true';
this.currentTheme = this.sanitizeTheme(cfg.theme || 'auto');
this.layoutCols = String(this.sanitizeCols(cfg.cols || '1'));
this.customHeight = this.sanitizeHeight(cfg.height || '');
this.currentFromDate = this.sanitizeDateIso(cfg.fromDate || '');
this.currentToDate = this.sanitizeDateIso(cfg.toDate || '');
this.enableZoomPan = (String(cfg.zoom) === 'true');
this.enableSyncScrub = (String(cfg.syncScrub) !== 'false');
this.metricColors = cfg.colors || {};
this.metricCustomLabels = cfg.labels || {};
} else {
this.activeMetrics = params.has('metrics') ? this.sanitizeMetricKeys(params.get('metrics')) : fallbackList;
this.currentPreset = this.sanitizePreset(params.get('preset') || 'month');
this.currentGranularity = this.sanitizeGranularity(params.get('granularity') || '60');
this.currentSmoothing = this.sanitizeSmoothing(params.get('smoothing') || 'off');
this.currentYScale = (String(params.get('yScale') || 'adjusted').trim().toLowerCase() === 'full') ? 'full' : 'adjusted';
this.showTitles = (String(params.get('showTitles') || 'true').trim().toLowerCase() === 'false') ? 'false' : 'true';
this.showStats = (String(params.get('showStats') || 'true').trim().toLowerCase() === 'false') ? 'false' : 'true';
this.currentTheme = this.sanitizeTheme(params.get('theme') || 'auto');
this.layoutCols = String(this.sanitizeCols(params.get('cols') || '1'));
this.customHeight = this.sanitizeHeight(params.get('height') || '');
this.currentFromDate = this.sanitizeDateIso(params.get('fromDate') || '');
this.currentToDate = this.sanitizeDateIso(params.get('toDate') || '');
this.enableZoomPan = (params.get('zoom') === 'true');
this.enableSyncScrub = params.has('syncScrub') ? (params.get('syncScrub') === 'true') : true;
var parseParamJson = function(paramKey) {
try {
if (params.has(paramKey)) return JSON.parse(decodeURIComponent(params.get(paramKey))) || {};
} catch (e) {}
return {};
};
this.metricColors = parseParamJson('colors');
this.metricCustomLabels = parseParamJson('labels');
}
if (this.currentPreset !== 'custom') {
var range = this.calculatePresetDates(this.currentPreset);
this.currentFromDate = range.from;
this.currentToDate = range.to;
}
},
ensureZoomLibsLoaded: function(cb) {
if (!this.enableZoomPan) {
if (cb) cb();
return;
}
loadScriptChain([
'https://cdn.jsdelivr.net/npm/hammerjs@2.0.8/hammer.min.js',
'https://cdn.jsdelivr.net/npm/chartjs-plugin-zoom@2.0.1/dist/chartjs-plugin-zoom.min.js'
], cb, true);
},
        """
    }
}

String getDashboardChartJs(Boolean isStandalone = false) {
    String cacheKey = isStandalone ? "dashboardChartJs_true" : "dashboardChartJs_false"
    return getCachedChildStaticString(cacheKey) {
        String renderTargetContainer = isStandalone ? "chartsContainer" : "mainChartsContainer"
        String canvasPrefix = isStandalone ? "chartCanvas_" : "mainCanvas_"
        String containerClass = isStandalone ? "chart-card" : "chart-card-main"

        """
lttbDownsample: function(data, threshold) {
if (threshold >= data.length || threshold === 0) return data;
var sampled = [], sampledIndex = 0;
var every = (data.length - 2) / (threshold - 2);
var a = 0, maxAreaPoint, maxArea, area, nextA;
var lastValidAY = (data[a].y !== null && data[a].y !== undefined) ? data[a].y : 0;
sampled[sampledIndex++] = data[a];
for (var i = 0; i < threshold - 2; i++) {
var avgX = 0, avgY = 0, validAvgCount = 0;
var avgRangeStart = Math.floor((i + 1) * every) + 1, avgRangeEnd = Math.floor((i + 2) * every) + 1;
avgRangeEnd = avgRangeEnd < data.length ? avgRangeEnd : data.length;
var avgRangeLength = Math.max(1, avgRangeEnd - avgRangeStart);
for (; avgRangeStart < avgRangeEnd; avgRangeStart++) {
avgX += data[avgRangeStart].x;
if (data[avgRangeStart].y !== null && data[avgRangeStart].y !== undefined) {
avgY += data[avgRangeStart].y;
validAvgCount++;
}
}
avgX /= avgRangeLength;
avgY = validAvgCount > 0 ? (avgY / validAvgCount) : lastValidAY;
var rangeOffs = Math.floor((i + 0) * every) + 1, rangeTo = Math.floor((i + 1) * every) + 1;
var pointAX = data[a].x;
var pointAY = (data[a].y !== null && data[a].y !== undefined) ? data[a].y : lastValidAY;
maxArea = -1;
maxAreaPoint = data[rangeOffs];
nextA = rangeOffs;
for (; rangeOffs < rangeTo; rangeOffs++) {
var candY = data[rangeOffs].y;
if (candY !== null && candY !== undefined) {
area = Math.abs((pointAX - avgX) * (candY - pointAY) - (pointAX - data[rangeOffs].x) * (avgY - pointAY)) * 0.5;
if (area > maxArea) { maxArea = area; maxAreaPoint = data[rangeOffs]; nextA = rangeOffs; }
}
}
if (maxAreaPoint && maxAreaPoint.y !== null && maxAreaPoint.y !== undefined) {
lastValidAY = maxAreaPoint.y;
}
sampled[sampledIndex++] = maxAreaPoint;
a = nextA;
}
sampled[sampledIndex++] = data[data.length - 1];
return sampled;
},
getGranularPoints: function(rawPoints, metricKey) {
var self = this;
var intervalMin = parseInt(this.currentGranularity, 10) || 1;
if (intervalMin <= 1 || !rawPoints || rawPoints.length === 0) return rawPoints;
var metricKeys = (this.metricOrder && this.metricVisibility)
? this.metricOrder.filter(function(k) { return Boolean(self.metricVisibility[k]); })
: ((this.activeMetrics && this.activeMetrics.length > 0) ? this.activeMetrics.slice() : Object.keys(this.metricOptions || {}));
if (metricKey && metricKeys.indexOf(metricKey) === -1) metricKeys.push(metricKey);
var lastEpoch = rawPoints[rawPoints.length - 1].epoch || 0;
var cacheKey = intervalMin + '_' + rawPoints.length + '_' + lastEpoch + '_' + metricKeys.join(',');
if (this._granularCacheKey === cacheKey && this._granularCacheData) {
return this._granularCacheData;
}
var intervalMs = intervalMin * 60 * 1000;
var aggregated = [];
var bucket = [];
var bucketEpoch = rawPoints[0].epoch;
function flushBucket(bList) {
var entry = Object.assign({}, bList[0]);
entry.time = bList[0].time;
for (var m = 0; m < metricKeys.length; m++) {
var k = metricKeys[m];
var sum = 0, validCount = 0;
for (var b = 0; b < bList.length; b++) {
if (bList[b][k] !== undefined && bList[b][k] !== null && !isNaN(bList[b][k])) {
sum += Number(bList[b][k]);
validCount++;
}
}
entry[k] = validCount > 0 ? Number((sum / validCount).toFixed(2)) : null;
}
aggregated.push(entry);
}
for (var i = 0; i < rawPoints.length; i++) {
var p = rawPoints[i];
if (p.epoch - bucketEpoch < intervalMs) {
bucket.push(p);
} else {
if (bucket.length > 0) flushBucket(bucket);
bucket = [p];
bucketEpoch = p.epoch;
}
}
if (bucket.length > 0) flushBucket(bucket);
this._granularCacheKey = cacheKey;
this._granularCacheData = aggregated;
return aggregated;
},
smoothDeviceValues: function(rawArr) {
var mode = this.sanitizeSmoothing ? this.sanitizeSmoothing(this.currentSmoothing) : String(this.currentSmoothing || 'off');
if (mode === 'off' || !Array.isArray(rawArr) || rawArr.length < 3) {
return rawArr;
}
var granMin = Math.max(parseInt(this.currentGranularity, 10) || 1, 1);
var medRadius = 1;
var avgRadius = 1;
if (mode === 'light') {
medRadius = Math.max(1, Math.round(3 / granMin));
avgRadius = Math.max(1, Math.round(3 / granMin));
} else if (mode === 'medium') {
medRadius = Math.max(2, Math.round(7 / granMin));
avgRadius = Math.max(2, Math.round(7 / granMin));
} else if (mode === 'high') {
medRadius = Math.max(3, Math.round(15 / granMin));
avgRadius = Math.max(4, Math.round(22 / granMin));
}
var n = rawArr.length;
var despiked = new Array(n);
var winBuf = new Array((medRadius * 2) + 1);
for (var i = 0; i < n; i++) {
var v = rawArr[i];
if (v === null || v === undefined || isNaN(v)) {
despiked[i] = null;
continue;
}
var lo = Math.max(0, i - medRadius);
var hi = Math.min(n - 1, i + medRadius);
var cnt = 0;
for (var j = lo; j <= hi; j++) {
var wv = rawArr[j];
if (wv !== null && wv !== undefined && !isNaN(wv)) {
var numW = Number(wv);
var ins = cnt;
while (ins > 0 && winBuf[ins - 1] > numW) {
winBuf[ins] = winBuf[ins - 1];
ins--;
}
winBuf[ins] = numW;
cnt++;
}
}
if (cnt === 0) {
despiked[i] = Number(v);
} else if ((cnt % 2) === 1) {
despiked[i] = winBuf[(cnt - 1) >> 1];
} else {
var mid = cnt >> 1;
despiked[i] = (winBuf[mid - 1] + winBuf[mid]) * 0.5;
}
}
function centeredBoxcar(src, radius) {
var out = new Array(n);
var sum = 0;
var count = 0;
var initEnd = Math.min(n - 1, radius);
for (var k = 0; k <= initEnd; k++) {
if (src[k] !== null) {
sum += src[k];
count++;
}
}
for (var idx = 0; idx < n; idx++) {
var nextAdd = idx + radius;
if (idx > 0 && nextAdd < n && src[nextAdd] !== null) {
sum += src[nextAdd];
count++;
}
var prevRem = idx - radius - 1;
if (prevRem >= 0 && src[prevRem] !== null) {
sum -= src[prevRem];
count--;
}
if (count <= 0) {
sum = 0;
out[idx] = null;
} else {
out[idx] = (src[idx] === null) ? null : (sum / count);
}
}
return out;
}
var pass1 = centeredBoxcar(despiked, avgRadius);
var pass2 = centeredBoxcar(pass1, avgRadius);
for (var r = 0; r < n; r++) {
if (pass2[r] !== null) {
pass2[r] = Math.round(pass2[r] * 100) / 100;
}
}
return pass2;
},
getPreparedMetricSeries: function(k) {
var self = this;
var binMeta = self.getBinaryMeta ? self.getBinaryMeta(k) : null;
var rawSmoothingMode = self.sanitizeSmoothing ? self.sanitizeSmoothing(self.currentSmoothing) : 'off';
var smoothingMode = binMeta ? 'off' : rawSmoothingMode;
var gran = String(self.currentGranularity || '60');
var rawPts = self.loadedDataPoints || [];
var rawLen = rawPts.length;
var firstEp = rawLen > 0 ? (rawPts[0].epoch || 0) : 0;
var lastPt = rawLen > 0 ? rawPts[rawLen - 1] : null;
var lastEp = lastPt ? (lastPt.epoch || 0) : 0;
var lastVal = (lastPt && lastPt[k] !== undefined && lastPt[k] !== null) ? String(lastPt[k]) : '';
var cacheSig = gran + '|' + smoothingMode + '|' + rawLen + '|' + firstEp + '|' + lastEp + '|' + lastVal;
if (!self._seriesCache) self._seriesCache = {};
var hit = self._seriesCache[k];
if (hit && hit.sig === cacheSig) {
return hit;
}
var binRawCount = 0, binActiveSum = 0, binTransitions = 0, binPrevVal = null, binLastVal = null;
if (binMeta && rawLen > 0) {
for (var bi = 0; bi < rawLen; bi++) {
var bvRaw = rawPts[bi][k];
if (bvRaw !== undefined && bvRaw !== null && !isNaN(bvRaw)) {
var bCur = (Number(bvRaw) >= 0.5) ? 1 : 0;
binRawCount++;
binActiveSum += bCur;
if (binPrevVal === 0 && bCur === 1) binTransitions++;
binPrevVal = bCur;
binLastVal = bCur;
}
}
}
var workingPoints = self.getGranularPoints(rawPts, k);
var allNullableValues = workingPoints.map(function(d) {
return (d[k] !== undefined && d[k] !== null && !isNaN(d[k])) ? Number(d[k]) : null;
});
var validRawValues = allNullableValues.filter(function(v) { return v !== null; });
var maxVal = null, minVal = null, avgVal = null;
if (validRawValues.length > 0) {
maxVal = validRawValues[0];
minVal = validRawValues[0];
var sumVal = 0;
for (var vi = 0; vi < validRawValues.length; vi++) {
var rv = validRawValues[vi];
if (rv > maxVal) maxVal = rv;
if (rv < minVal) minVal = rv;
sumVal += rv;
}
avgVal = sumVal / validRawValues.length;
}
var seriesValues = (smoothingMode !== 'off' && self.smoothDeviceValues) ? self.smoothDeviceValues(allNullableValues) : allNullableValues;
var validSeriesValues = (smoothingMode !== 'off') ? seriesValues.filter(function(v) { return v !== null; }) : validRawValues;
var labels, plotValues;
if (workingPoints.length > 1000) {
var structuredData = workingPoints.map(function(d, idx) {
return { x: idx, y: seriesValues[idx], rawTime: d.time, epoch: d.epoch };
});
var decimated = self.lttbDownsample(structuredData, 1000);
labels = decimated.map(function(d) { return d.rawTime || ''; });
plotValues = decimated.map(function(d) { return d.y; });
} else {
labels = workingPoints.map(function(d) { return d.time || ''; });
plotValues = seriesValues;
}
var entry = {
sig: cacheSig,
isBinary: Boolean(binMeta),
binMeta: binMeta,
binRawCount: binRawCount,
binActivePct: binRawCount > 0 ? ((binActiveSum / binRawCount) * 100) : null,
binTransitions: binTransitions,
binLastState: (binMeta && binLastVal !== null) ? (binLastVal === 1 ? binMeta[1] : binMeta[0]) : '--',
smoothingMode: smoothingMode,
validRawValues: validRawValues,
validSeriesValues: validSeriesValues,
maxVal: maxVal,
minVal: minVal,
avgVal: avgVal,
labels: labels,
plotValues: plotValues
};
self._seriesCache[k] = entry;
return entry;
},
resetChartZoom: function(metricKey, e) {
if (e) {
if (typeof e.preventDefault === 'function') e.preventDefault();
if (typeof e.stopPropagation === 'function') e.stopPropagation();
}
var app = window.DashboardApp || this;
var chart = app.chartInstances[metricKey];
if (chart && typeof chart.resetZoom === 'function') {
chart.resetZoom();
}
},
syncScrubIndex: function(sourceChart, targetIndex) {
var self = this;
if (!self.enableSyncScrub || !self.chartInstances) return;
Object.keys(self.chartInstances).forEach(function(k) {
var chart = self.chartInstances[k];
if (chart && chart !== sourceChart && chart.data && chart.data.datasets && chart.data.datasets.length > 0) {
var meta = chart.getDatasetMeta(0);
if (meta && meta.data && meta.data[targetIndex]) {
var point = meta.data[targetIndex];
chart.tooltip.setActiveElements([{ datasetIndex: 0, index: targetIndex }], { x: point.x, y: point.y });
chart._activeCrosshairIndex = targetIndex;
chart.draw();
}
}
});
},
clearSyncScrub: function(sourceChart) {
var self = this;
if (!self.chartInstances) return;
Object.keys(self.chartInstances).forEach(function(k) {
var chart = self.chartInstances[k];
if (chart && chart !== sourceChart) {
chart.tooltip.setActiveElements([], {});
chart._activeCrosshairIndex = null;
chart.draw();
}
});
},
setupPreviewCardDragReorder: function(container) {
var self = this;
if (!container) return;
var cards = container.querySelectorAll('.chart-card-main[data-metric]');
cards.forEach(function(card) {
var handle = card.querySelector('.chart-card-drag-handle');
if (handle) {
handle.addEventListener('mousedown', function() { card.setAttribute('draggable', 'true'); });
handle.addEventListener('mouseup', function() { card.removeAttribute('draggable'); });
handle.addEventListener('mouseleave', function() { if (!card.classList.contains('dragging')) card.removeAttribute('draggable'); });
}
card.addEventListener('dragstart', function(e) {
var mKey = card.getAttribute('data-metric');
if (!mKey) { e.preventDefault(); return; }
self._draggedChartMetric = mKey;
card.classList.add('dragging');
if (e.dataTransfer) {
e.dataTransfer.effectAllowed = 'move';
try { e.dataTransfer.setData('text/plain', mKey); } catch (err) {}
}
});
card.addEventListener('dragend', function(e) {
if (e) { e.preventDefault(); e.stopPropagation(); }
card.classList.remove('dragging');
card.removeAttribute('draggable');
cards.forEach(function(c) { c.classList.remove('drag-over'); });
self._draggedChartMetric = null;
});
card.addEventListener('dragover', function(e) {
if (!self._draggedChartMetric) return;
e.preventDefault();
if (e.dataTransfer) e.dataTransfer.dropEffect = 'move';
if (card.getAttribute('data-metric') !== self._draggedChartMetric) {
card.classList.add('drag-over');
}
});
card.addEventListener('dragleave', function(e) {
if (e) { e.preventDefault(); e.stopPropagation(); }
card.classList.remove('drag-over');
});
card.addEventListener('drop', function(e) {
if (!self._draggedChartMetric) return;
e.preventDefault();
e.stopPropagation();
card.classList.remove('drag-over');
var srcMetric = self._draggedChartMetric;
var tgtMetric = card.getAttribute('data-metric');
self._draggedChartMetric = null;
if (!srcMetric || !tgtMetric || srcMetric === tgtMetric) return;
var srcIdx = self.metricOrder.indexOf(srcMetric);
var tgtIdx = self.metricOrder.indexOf(tgtMetric);
if (srcIdx !== -1 && tgtIdx !== -1 && srcIdx !== tgtIdx) {
var moved = self.metricOrder.splice(srcIdx, 1)[0];
var newTgtIdx = self.metricOrder.indexOf(tgtMetric);
if (srcIdx < tgtIdx) {
self.metricOrder.splice(newTgtIdx + 1, 0, moved);
} else {
self.metricOrder.splice(newTgtIdx, 0, moved);
}
if (self._visibleGraphsHydrated) {
if (self.syncMetricSortDropdown) self.syncMetricSortDropdown('custom');
if (self.renderMetricOrderList) self.renderMetricOrderList();
}
if (self._settingsControlsHydrated && self.updateSuggestedSubAppName) self.updateSuggestedSubAppName(false);
self.renderAllCharts();
if (self.onConfigChanged) self.onConfigChanged(true);
}
});
});
},
resolveCanvasHeightInfo: function(rawHeight) {
var hVal = this.sanitizeHeight(rawHeight);
if (!hVal) {
return { px: 260, style: 'height:260px; max-height:260px;', raw: '260px' };
}
var getSafeViewportHeight = function() {
if (${isStandalone}) {
return Math.max(200, window.innerHeight || document.documentElement.clientHeight || 760);
}
var vpH = 760;
try {
if (window.top && window.top !== window && window.top.innerHeight > 100) {
vpH = window.top.innerHeight;
} else if (window.screen && window.screen.availHeight > 100) {
vpH = Math.round(window.screen.availHeight * 0.85);
} else if (window.innerHeight > 100) {
vpH = Math.min(window.innerHeight, 1080);
}
} catch (eVp) {
if (window.screen && window.screen.availHeight > 100) {
vpH = Math.round(window.screen.availHeight * 0.85);
}
}
return Math.max(200, vpH);
};
var lower = hVal.toLowerCase();
var targetPx = 260;
if (lower.slice(-1) === '%') {
var pct = Math.max(0, Math.min(100, parseFloat(lower) || 0));
if (pct <= 0) {
return { px: 0, style: 'height:0px; max-height:0px; min-height:0px; overflow:hidden; visibility:hidden;', raw: '0%' };
}
var refH = Math.max(160, getSafeViewportHeight() - 110);
targetPx = Math.max(1, Math.round(refH * (pct / 100)));
return { px: targetPx, style: 'height:' + targetPx + 'px; max-height:' + targetPx + 'px;', raw: hVal };
}
if (lower.slice(-2) === 'vh') {
var vhVal = Math.max(0, Math.min(100, parseFloat(lower) || 0));
if (vhVal <= 0) {
return { px: 0, style: 'height:0px; max-height:0px; min-height:0px; overflow:hidden; visibility:hidden;', raw: '0vh' };
}
targetPx = Math.max(1, Math.round(getSafeViewportHeight() * (vhVal / 100)));
return { px: targetPx, style: 'height:' + targetPx + 'px; max-height:' + targetPx + 'px;', raw: hVal };
}
if (lower.slice(-3) === 'rem' || lower.slice(-2) === 'em') {
var emNum = Math.max(1, parseFloat(lower) || 20);
targetPx = Math.max(100, Math.round(emNum * 16));
return { px: targetPx, style: 'height:' + targetPx + 'px; max-height:' + targetPx + 'px;', raw: hVal };
}
targetPx = Math.max(100, Math.min(10000, Math.round(parseFloat(lower) || 320)));
return { px: targetPx, style: 'height:' + targetPx + 'px; max-height:' + targetPx + 'px;', raw: targetPx + 'px' };
},
renderAllCharts: function() {
var self = this;
if (!window._rcChartLibsReady || typeof Chart === 'undefined' || self._isLoadingFiles) {
return;
}
var renderToken = (self._chartRenderToken = (self._chartRenderToken || 0) + 1);
if (self._progressiveRenderRaf) {
cancelAnimationFrame(self._progressiveRenderRaf);
self._progressiveRenderRaf = null;
}
var container = document.getElementById('${renderTargetContainer}');
if (!container) return;
var active = (self.metricOrder && self.metricVisibility) ? self.metricOrder.filter(function(k) { return self.metricVisibility[k]; }) : (self.activeMetrics || []);
if (active.length === 0) {
Object.keys(self.chartInstances).forEach(function(k) {
try { self.chartInstances[k].destroy(); } catch (e) {}
});
self.chartInstances = {};
var emptyMsg = (self.metricOptions && Object.keys(self.metricOptions).length === 0)
? 'No devices or sensors configured yet in Hub Device Graphing.'
: 'No graphs selected to display.';
container.innerHTML = '<div class="surface-ground border-1 surface-border border-round-lg p-5 text-center text-600 text-sm">' + emptyMsg + '</div>';
if (self._onInitialChartsPainted) self._onInitialChartsPainted();
return;
}
var colsCount = self.sanitizeCols ? self.sanitizeCols(self.layoutCols || self.currentLayout || '1') : (parseInt(self.layoutCols || self.currentLayout || '1', 10) || 1);
var isGrid = (colsCount > 1);
var colsChanged = (self._lastRenderedCols !== undefined && self._lastRenderedCols !== colsCount);
self._lastRenderedCols = colsCount;
if (isGrid) {
container.style.display = 'grid';
container.style.gridTemplateColumns = 'repeat(' + colsCount + ', minmax(0, 1fr))';
container.style.gap = '1rem';
} else {
container.style.display = 'flex';
container.style.flexDirection = 'column';
container.style.gridTemplateColumns = '';
container.style.gap = '0';
}
var existingKeys = Object.keys(self.chartInstances);
var hasResetBtns = Boolean(container.querySelector('.btn-reset-zoom'));
var hasSpinner = Boolean(container.querySelector('#chartsLoadingSpinner'));
var zoomStateChanged = (self.enableZoomPan !== hasResetBtns);
var needsDomRebuild = hasSpinner ||
zoomStateChanged ||
existingKeys.length !== active.length ||
active.some(function(k, idx) { return existingKeys[idx] !== k; });
var heightInfo = self.resolveCanvasHeightInfo(self.customHeight || self.fsHeight);
var customHeightStyle = heightInfo.style;
var displayBadges = (self.showStats !== 'false');
var displayTitles = (self.showTitles !== 'false');
var containerW = container.clientWidth || 0;
var heightChanged = (self._lastRenderedHeightPx !== undefined && self._lastRenderedHeightPx !== heightInfo.px) ||
(self._lastRenderedHeightRaw !== undefined && self._lastRenderedHeightRaw !== heightInfo.raw);
var widthChanged = (self._lastRenderedContainerW !== undefined && containerW > 0 && Math.abs(self._lastRenderedContainerW - containerW) > 2);
var chromeChanged = (self._lastShowTitles !== undefined && self._lastShowTitles !== displayTitles) ||
(self._lastShowStats !== undefined && self._lastShowStats !== displayBadges);
self._lastRenderedHeightPx = heightInfo.px;
self._lastRenderedHeightRaw = heightInfo.raw;
if (containerW > 0) self._lastRenderedContainerW = containerW;
self._lastShowTitles = displayTitles;
self._lastShowStats = displayBadges;
var hasMissingCanvases = !needsDomRebuild && active.some(function(k) { return !document.getElementById('${canvasPrefix}' + k); });
if (hasMissingCanvases) needsDomRebuild = true;
var domMatchesActiveCards = !hasSpinner && !zoomStateChanged && !hasMissingCanvases &&
container.querySelectorAll('.${containerClass}[data-metric]').length === active.length &&
Array.prototype.every.call(container.querySelectorAll('.${containerClass}[data-metric]'), function(el, idx) {
return el.getAttribute('data-metric') === active[idx];
});
if (needsDomRebuild && existingKeys.length === 0 && domMatchesActiveCards) {
needsDomRebuild = false;
}
if (needsDomRebuild) {
existingKeys.forEach(function(k) {
try { self.chartInstances[k].destroy(); } catch (e) {}
});
self.chartInstances = {};
var html = '';
var statBadgeCls = 'p-tag p-component surface-ground border-1 surface-border text-color font-normal gap-1';
var isPreviewEditor = Boolean(!${isStandalone} && self.metricOrder && self.metricVisibility);
active.forEach(function(k) {
var safeKey = escapeHtml(k);
var defaultLabel = self.metricOptions[k] || k;
var rawDisplayLabel = (self.metricCustomLabels && self.metricCustomLabels[k] !== undefined && self.metricCustomLabels[k].trim() !== '') ? self.metricCustomLabels[k] : defaultLabel;
var displayLabel = escapeHtml(rawDisplayLabel);
var iconClass = escapeHtml(self.getDefaultIcon(k));
var binMeta = self.getBinaryMeta ? self.getBinaryMeta(k) : null;
var lbl1 = binMeta ? (escapeHtml(binMeta[1]) + ':') : 'Max:';
var lbl2 = binMeta ? 'Events:' : 'Min:';
var lbl3 = binMeta ? 'Last:' : 'Avg:';
var dragHandleHtml = isPreviewEditor ? '<span class="chart-card-drag-handle" title="Drag to reorder graph" aria-label="Drag to reorder graph">⠿</span>' : '';
var headerHtml = '<div class="chart-card-header" id="headerWrap_' + safeKey + '" style="' + (displayTitles ? '' : 'display:none;') + '"><i class="fa-regular ' + iconClass + ' text-600"></i><span id="titleText_' + safeKey + '">' + displayLabel + '</span></div>';
var resetBtn = self.enableZoomPan ? '<button type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap btn-reset-zoom" data-metric="' + safeKey + '"><span class="p-button-icon p-button-icon-left fa-regular fa-rotate-left"></span><span class="p-button-label">Reset Zoom</span></button>' : '';
html += '<div class="${containerClass}" data-metric="' + safeKey + '" style="margin-bottom:' + (isGrid ? '0' : '1rem') + ';">' + dragHandleHtml + headerHtml + '<div class="rc-chart-canvas-wrap" style="' + customHeightStyle + '"><canvas id="${canvasPrefix}' + safeKey + '"></canvas></div><div class="rc-chart-footer"><div>' + resetBtn + '</div><div class="rc-chart-badges" style="' + (displayBadges ? '' : 'display:none;') + '"><span class="' + statBadgeCls + '"><span id="badgeMaxLbl_' + safeKey + '">' + lbl1 + '</span><strong id="badgeMax_' + safeKey + '">--</strong></span><span class="' + statBadgeCls + '"><span id="badgeMinLbl_' + safeKey + '">' + lbl2 + '</span><strong id="badgeMin_' + safeKey + '">--</strong></span><span class="' + statBadgeCls + '"><span id="badgeAvgLbl_' + safeKey + '">' + lbl3 + '</span><strong id="badgeAvg_' + safeKey + '">--</strong></span></div></div></div>';
});
container.innerHTML = html;
if (isPreviewEditor && self.setupPreviewCardDragReorder) {
self.setupPreviewCardDragReorder(container);
}
container.querySelectorAll('.btn-reset-zoom').forEach(function(btn) {
btn.addEventListener('click', function(ev) {
var mk = btn.getAttribute('data-metric');
if (mk) self.resetChartZoom(mk, ev);
});
});
} else {
active.forEach(function(k) {
var headerEl = document.getElementById('headerWrap_' + k);
if (headerEl) headerEl.style.display = displayTitles ? 'flex' : 'none';
var titleTextEl = document.getElementById('titleText_' + k);
if (titleTextEl) {
var defaultLabel = self.metricOptions[k] || k;
var rawDisplayLabel = (self.metricCustomLabels && self.metricCustomLabels[k] !== undefined && self.metricCustomLabels[k].trim() !== '') ? self.metricCustomLabels[k] : defaultLabel;
titleTextEl.textContent = rawDisplayLabel;
}
var wrapEl = document.getElementById('${canvasPrefix}' + k)?.parentElement;
if (wrapEl && customHeightStyle) {
wrapEl.style.cssText = customHeightStyle;
}
var cardEl = wrapEl ? wrapEl.parentElement : null;
if (cardEl) {
cardEl.style.marginBottom = isGrid ? '0' : '1rem';
}
});
container.querySelectorAll('.rc-chart-badges').forEach(function(el) {
el.style.display = displayBadges ? 'flex' : 'none';
});
}
if (heightInfo.px <= 0) {
Object.keys(self.chartInstances).forEach(function(k) {
try { self.chartInstances[k].destroy(); } catch (e) {}
});
self.chartInstances = {};
active.forEach(function(k) {
var prepZero = self.getPreparedMetricSeries(k);
var maxLblEl = document.getElementById('badgeMaxLbl_' + k);
var minLblEl = document.getElementById('badgeMinLbl_' + k);
var avgLblEl = document.getElementById('badgeAvgLbl_' + k);
var maxEl = document.getElementById('badgeMax_' + k);
var minEl = document.getElementById('badgeMin_' + k);
var avgEl = document.getElementById('badgeAvg_' + k);
if (prepZero.isBinary && prepZero.binMeta) {
if (maxLblEl) maxLblEl.textContent = prepZero.binMeta[1] + ':';
if (minLblEl) minLblEl.textContent = 'Events:';
if (avgLblEl) avgLblEl.textContent = 'Last:';
if (prepZero.binRawCount > 0) {
if (maxEl) maxEl.textContent = self.formatNumber(prepZero.binActivePct) + '%';
if (minEl) minEl.textContent = String(prepZero.binTransitions);
if (avgEl) avgEl.textContent = prepZero.binLastState;
} else {
if (maxEl) maxEl.textContent = '--';
if (minEl) minEl.textContent = '--';
if (avgEl) avgEl.textContent = '--';
}
} else {
if (maxLblEl) maxLblEl.textContent = 'Max:';
if (minLblEl) minLblEl.textContent = 'Min:';
if (avgLblEl) avgLblEl.textContent = 'Avg:';
if (prepZero.validRawValues.length > 0) {
if (maxEl) maxEl.textContent = self.formatNumber(prepZero.maxVal);
if (minEl) minEl.textContent = self.formatNumber(prepZero.minVal);
if (avgEl) avgEl.textContent = self.formatNumber(prepZero.avgVal);
} else {
if (maxEl) maxEl.textContent = '--';
if (minEl) minEl.textContent = '--';
if (avgEl) avgEl.textContent = '--';
}
}
});
return;
}
if (!needsDomRebuild && (colsChanged || heightChanged || widthChanged || chromeChanged)) {
active.forEach(function(k) {
if (self.chartInstances[k]) {
try { self.chartInstances[k].destroy(); } catch (eD) {}
delete self.chartInstances[k];
}
var oldCanvas = document.getElementById('${canvasPrefix}' + k);
var wrapEl = oldCanvas ? oldCanvas.parentElement : null;
if (wrapEl) {
if (customHeightStyle) wrapEl.style.cssText = customHeightStyle;
wrapEl.innerHTML = '<canvas id="${canvasPrefix}' + escapeHtml(k) + '"></canvas>';
}
});
}
var isDark = (document.documentElement.getAttribute('data-theme') === 'dark');
var gridColor = isDark ? 'rgba(255, 255, 255, 0.08)' : 'rgba(0, 0, 0, 0.06)';
var tickColor = isDark ? '#94a3b8' : '#6c757d';
var zoomPluginConfig = self.enableZoomPan ? {
zoom: {
wheel: { enabled: true },
pinch: { enabled: true },
mode: 'x'
},
pan: {
enabled: true,
mode: 'x'
}
} : false;
var crosshairPlugin = {
id: 'syncCrosshairScrubber',
afterDraw: function(chart) {
if (!self.enableSyncScrub) return;
var idx = (chart._activeCrosshairIndex !== undefined && chart._activeCrosshairIndex !== null) ? chart._activeCrosshairIndex : (chart.tooltip?._active && chart.tooltip._active[0] ? chart.tooltip._active[0].index : null);
if (idx !== null && chart.scales.x && chart.getDatasetMeta(0)?.data[idx]) {
var x = chart.getDatasetMeta(0).data[idx].x;
var topY = chart.scales.y.top;
var bottomY = chart.scales.y.bottom;
var darkNow = (document.documentElement.getAttribute('data-theme') === 'dark');
var ctx = chart.ctx;
ctx.save();
ctx.beginPath();
ctx.moveTo(x, topY);
ctx.lineTo(x, bottomY);
ctx.lineWidth = 1;
ctx.setLineDash([3, 3]);
ctx.strokeStyle = darkNow ? 'rgba(255, 255, 255, 0.45)' : 'rgba(0, 0, 0, 0.35)';
ctx.stroke();
ctx.restore();
}
}
};
if (!self._lastXRangeSigByMetric) self._lastXRangeSigByMetric = {};
var renderSingleMetricChart = function(k) {
var chosenColor = self.sanitizeHexColor(self.metricColors && self.metricColors[k], self.getDefaultColor(k));
var bgAlpha = 'rgba(0, 123, 255, 0.15)';
if (chosenColor.startsWith('#') && chosenColor.length === 7) {
var cr = parseInt(chosenColor.slice(1,3), 16);
var cg = parseInt(chosenColor.slice(3,5), 16);
var cb = parseInt(chosenColor.slice(5,7), 16);
bgAlpha = 'rgba(' + cr + ',' + cg + ',' + cb + ',' + (isDark ? '0.18' : '0.15') + ')';
}
var meta = { color: chosenColor, bg: bgAlpha };
var defaultLabel = self.metricOptions[k] || k;
var rawDisplayLabel = (self.metricCustomLabels && self.metricCustomLabels[k] !== undefined && self.metricCustomLabels[k].trim() !== '') ? self.metricCustomLabels[k] : defaultLabel;
var unitStr = (self.metricUnits && self.metricUnits[k]) ? (' ' + self.metricUnits[k]) : '';
var prep = self.getPreparedMetricSeries(k);
var maxLblEl = document.getElementById('badgeMaxLbl_' + k);
var minLblEl = document.getElementById('badgeMinLbl_' + k);
var avgLblEl = document.getElementById('badgeAvgLbl_' + k);
var maxEl = document.getElementById('badgeMax_' + k);
var minEl = document.getElementById('badgeMin_' + k);
var avgEl = document.getElementById('badgeAvg_' + k);
if (prep.isBinary && prep.binMeta) {
if (maxLblEl) maxLblEl.textContent = prep.binMeta[1] + ':';
if (minLblEl) minLblEl.textContent = 'Events:';
if (avgLblEl) avgLblEl.textContent = 'Last:';
if (prep.binRawCount > 0) {
if (maxEl) maxEl.textContent = self.formatNumber(prep.binActivePct) + '%';
if (minEl) minEl.textContent = String(prep.binTransitions);
if (avgEl) avgEl.textContent = prep.binLastState;
} else {
if (maxEl) maxEl.textContent = '--';
if (minEl) minEl.textContent = '--';
if (avgEl) avgEl.textContent = '--';
}
} else {
if (maxLblEl) maxLblEl.textContent = 'Max:';
if (minLblEl) minLblEl.textContent = 'Min:';
if (avgLblEl) avgLblEl.textContent = 'Avg:';
if (prep.validRawValues.length > 0) {
if (maxEl) maxEl.textContent = self.formatNumber(prep.maxVal);
if (minEl) minEl.textContent = self.formatNumber(prep.minVal);
if (avgEl) avgEl.textContent = self.formatNumber(prep.avgVal);
} else {
if (maxEl) maxEl.textContent = '--';
if (minEl) minEl.textContent = '--';
if (avgEl) avgEl.textContent = '--';
}
}
var smoothingMode = prep.smoothingMode;
var labels = prep.labels;
var plotValues = prep.plotValues;
var yAxisConfig = self.computeYAxisConfig(k, prep.validSeriesValues.length > 0 ? prep.validSeriesValues : prep.validRawValues, gridColor, tickColor);
var nonNullCount = prep.validSeriesValues.length;
var isDense = nonNullCount > 150;
var isBin = Boolean(prep.isBinary && prep.binMeta);
var isRawGran = (parseInt(self.currentGranularity, 10) || 1) <= 1;
var steppedMode = (isBin && isRawGran) ? 'before' : false;
var lineTension = isBin ? (isRawGran ? 0 : (isDense ? 0 : 0.15)) : ((smoothingMode === 'high') ? 0.35 : ((smoothingMode === 'medium') ? 0.3 : ((smoothingMode === 'light') ? 0.25 : (isDense ? 0 : 0.2))));
var cubicMode = (!isBin && smoothingMode !== 'off') ? 'monotone' : 'default';
var ptRadius = (nonNullCount === 1) ? 4 : (isBin ? (isDense ? 0 : (isRawGran ? 2 : 3)) : (isDense ? 0 : 3));
var existingChart = self.chartInstances[k];
var xRangeSig = String(self.currentGranularity || '60') + '|' + String(self.currentFromDate || '') + '|' + String(self.currentToDate || '') + '|' + labels.length;
var xRangeChanged = (self._lastXRangeSigByMetric[k] !== undefined && self._lastXRangeSigByMetric[k] !== xRangeSig);
self._lastXRangeSigByMetric[k] = xRangeSig;
if (existingChart) {
if (xRangeChanged && typeof existingChart.resetZoom === 'function') {
try { existingChart.resetZoom('none'); } catch (eRz) {}
}
if (existingChart._lastSeriesSig !== prep.sig) {
existingChart.data.labels = labels;
existingChart.data.datasets[0].data = plotValues;
existingChart._lastSeriesSig = prep.sig;
}
existingChart.data.datasets[0].label = rawDisplayLabel;
existingChart.data.datasets[0].borderColor = meta.color;
existingChart.data.datasets[0].backgroundColor = meta.bg;
existingChart.data.datasets[0].stepped = steppedMode;
existingChart.data.datasets[0].tension = lineTension;
existingChart.data.datasets[0].cubicInterpolationMode = cubicMode;
existingChart.data.datasets[0].pointRadius = ptRadius;
existingChart.data.datasets[0].spanGaps = true;
existingChart.options.scales.x = Object.assign(existingChart.options.scales.x || {}, {
type: 'category',
grid: { color: gridColor },
ticks: { color: tickColor }
});
existingChart.options.scales.y = yAxisConfig;
if (!existingChart.options.plugins) {
existingChart.options.plugins = {};
}
existingChart.options.plugins.legend = { display: false };
existingChart.options.plugins.zoom = zoomPluginConfig;
existingChart.update('none');
} else {
var canvas = document.getElementById('${canvasPrefix}' + k);
if (!canvas) return;
var ctx = canvas.getContext('2d');
var pluginsConfig = {
legend: { display: false },
tooltip: {
mode: 'index',
intersect: false,
callbacks: {
label: function(context) {
var showT = (self.showTitles !== 'false');
var lbl = showT ? (context.dataset.label || '') : '';
if (lbl) lbl += ': ';
var yv = context.parsed.y;
if (yv !== null && yv !== undefined && !isNaN(yv)) {
var bm = self.getBinaryMeta ? self.getBinaryMeta(k) : null;
if (bm) {
var gMin = parseInt(self.currentGranularity, 10) || 1;
if (gMin <= 1) {
lbl += (yv >= 0.5) ? bm[1] : bm[0];
} else {
lbl += (Math.round(yv * 1000) / 10) + '% ' + bm[1];
}
} else {
var uStr = (self.metricUnits && self.metricUnits[k]) ? (' ' + self.metricUnits[k]) : '';
lbl += self.formatNumber(yv) + uStr;
}
} else {
lbl += '--';
}
return lbl;
}
}
}
};
if (zoomPluginConfig) {
pluginsConfig.zoom = zoomPluginConfig;
}
var newChart = new Chart(ctx, {
type: 'line',
data: {
labels: labels,
datasets: [{
label: rawDisplayLabel,
data: plotValues,
borderColor: meta.color,
backgroundColor: meta.bg,
fill: true,
spanGaps: true,
stepped: steppedMode,
tension: lineTension,
cubicInterpolationMode: cubicMode,
pointRadius: ptRadius,
pointHoverRadius: 5
}]
},
plugins: [crosshairPlugin],
options: {
responsive: true,
maintainAspectRatio: false,
animation: false,
layout: {
padding: {
bottom: 24
}
},
interaction: {
mode: 'index',
intersect: false
},
onHover: function(evt, activeElements, chart) {
if (activeElements && activeElements.length > 0) {
self.syncScrubIndex(chart, activeElements[0].index);
} else {
self.clearSyncScrub(chart);
}
},
scales: {
x: {
type: 'category',
grid: { color: gridColor },
ticks: { color: tickColor }
},
y: yAxisConfig
},
plugins: pluginsConfig
}
});
newChart._lastSeriesSig = prep.sig;
canvas.addEventListener('mouseleave', function() {
self.clearSyncScrub(null);
});
self.chartInstances[k] = newChart;
}
};

var immediateBudget = Math.max(4, colsCount * 2);
var newlyCreated = 0;
var deferredKeys = [];
for (var aIdx = 0; aIdx < active.length; aIdx++) {
var mKey = active[aIdx];
if (self.chartInstances[mKey]) {
renderSingleMetricChart(mKey);
} else if (newlyCreated < immediateBudget) {
newlyCreated++;
renderSingleMetricChart(mKey);
} else {
deferredKeys.push(mKey);
}
}

if (deferredKeys.length === 0) {
if (self._onInitialChartsPainted) self._onInitialChartsPainted();
return;
}

var chunkSize = Math.max(3, colsCount);
var pumpDeferred = function() {
if (self._chartRenderToken !== renderToken) return;
var count = 0;
while (deferredKeys.length > 0 && count < chunkSize) {
renderSingleMetricChart(deferredKeys.shift());
count++;
}
if (deferredKeys.length > 0) {
self._progressiveRenderRaf = requestAnimationFrame(pumpDeferred);
} else {
self._progressiveRenderRaf = null;
if (self._onInitialChartsPainted) self._onInitialChartsPainted();
}
};
self._progressiveRenderRaf = requestAnimationFrame(pumpDeferred);
},
        """
    }
}

String getChildStandaloneBundleJs() {
    return getCachedChildStaticString("childStandaloneBundleJs") {
        Map pBoot = parent?.getSubAppBootstrapData(null, null) ?: [:]
        StringBuilder b = new StringBuilder(32768)
        b.append(pBoot.jsPrelude ?: "")
        b.append("\n")
        b.append(getSubAppJsPrelude())
        b.append("\nwindow._rcMountDeviceStandalone_${CHILD_STATIC_VERSION} = function(boot) {\n")
        b.append("if (boot && boot.hubTimeZone) window._rcHubTimeZone = boot.hubTimeZone;\n")
        b.append("""
var StandaloneApp = Object.assign({
dataRevision: 1,
chartInstances: {},
loadedDataPoints: [],
metricColors: {},
metricCustomLabels: {},
enableZoomPan: false,
enableSyncScrub: true,
init: function() {
var self = this;
var pn = window.location.pathname || '';
if (/\\/fullscreen\\/?\$/.test(pn) && self.queryTokenEnc !== undefined) {
var baseP = pn.replace(/\\/fullscreen\\/?\$/, '');
var tq = self.queryTokenEnc ? ('?access_token=' + self.queryTokenEnc) : '';
self.apiFilePath = baseP + '/api/file' + tq;
self.apiFilesBatchPath = baseP + '/api/filesBatch' + tq;
self.apiLivePath = baseP + '/api/live' + tq;
}
this.applyEndpointConfigOrParams('');
this.applyThemeAttribute(this.currentTheme);
this.loadSelectedDateFiles();
this.startLivePolling();
this.setupVisibilityListener();
var fsResizeTimer = null;
window.addEventListener('resize', function() {
if (fsResizeTimer) clearTimeout(fsResizeTimer);
fsResizeTimer = setTimeout(function() {
fsResizeTimer = null;
self.renderAllCharts();
}, 100);
});
},
        """)
        b.append(pBoot.dataAndLiveJs ?: "")
        b.append("\n")
        b.append(getSharedChartEndpointConfigJs())
        b.append("\n")
        b.append(getDashboardChartJs(true))
        b.append("""
}, boot || {});
window.DashboardApp = StandaloneApp;
StandaloneApp.init();
var initLibs = [
'https://cdn.jsdelivr.net/npm/chart.js@4.4.3/dist/chart.umd.min.js'
];
if (StandaloneApp.enableZoomPan) {
initLibs.push(
'https://cdn.jsdelivr.net/npm/hammerjs@2.0.8/hammer.min.js',
'https://cdn.jsdelivr.net/npm/chartjs-plugin-zoom@2.0.1/dist/chartjs-plugin-zoom.min.js'
);
}
loadScriptChain(initLibs, function() {
StandaloneApp.renderAllCharts();
});
};""")
        b.toString()
    }
}

String generateStandaloneHtml(Map savedConfigMap = null) {
    ensureToken()
    String childToken = (state.accessToken ?: params?.access_token ?: "") as String
    String tokenEnc = URLEncoder.encode(childToken, "UTF-8")
    String childIdStr = app.id.toString()
    String apiFilePath = "/apps/api/${childIdStr}/api/file?access_token=${tokenEnc}"
    String apiFilesBatchPath = "/apps/api/${childIdStr}/api/filesBatch?access_token=${tokenEnc}"
    String apiLivePath = "/apps/api/${childIdStr}/api/live?access_token=${tokenEnc}"
    Map boot = parent.getSubAppBootstrapData(app.id as Long, savedConfigMap) ?: [:]
    Map metricOptions = (boot.metricOptions instanceof Map) ? (Map) boot.metricOptions : [:]
    Map metricUnits = (boot.metricUnits instanceof Map) ? (Map) boot.metricUnits : [:]
    Map metricMeta = (boot.metricMeta instanceof Map) ? (Map) boot.metricMeta : [:]
    List fileList = (boot.fileList instanceof List) ? (List) boot.fileList : []
    List availableDates = (boot.availableDates instanceof List) ? (List) boot.availableDates : []
    Map liveMetrics = (boot.liveMetrics instanceof Map) ? (Map) boot.liveMetrics : [:]
    List pendingLines = (boot.pendingLines instanceof List) ? (List) boot.pendingLines : []
    Boolean collectionDisabled = (boot.collectionDisabled == true)
    Boolean includeZoom = (savedConfigMap?.zoom?.toString() == "true" || params?.zoom?.toString() == "true")
    Integer dataRev = (boot.dataRevision ?: 1) as Integer
    String hubTz = (boot.hubTimeZone ?: "UTC").toString()

    String bootJson = safeInlineJson([
        parentId          : (boot.parentId ?: "").toString(),
        hubTimeZone       : hubTz,
        dataRevision      : dataRev,
        queryTokenEnc     : tokenEnc,
        apiFilePath       : apiFilePath,
        apiFilesBatchPath : apiFilesBatchPath,
        apiLivePath       : apiLivePath,
        metricOptions     : metricOptions,
        metricUnits       : metricUnits,
        metricMeta        : metricMeta,
        availableDates    : availableDates,
        liveMetrics       : liveMetrics,
        fileList          : fileList,
        pendingLines      : pendingLines,
        savedConfig       : (savedConfigMap ?: [:]),
        collectionDisabled: collectionDisabled
    ])

    String parentStaticVer = (boot.staticVersion ?: "s32").toString()
    String mountFn = "_rcMountDeviceStandalone_${CHILD_STATIC_VERSION}"
    String relCssUrl = "api/asset?k=child_css&v=${CHILD_STATIC_VERSION}_${parentStaticVer}&access_token=${tokenEnc}"
    String relJsUrl = "api/asset?k=standalone_js&v=${CHILD_STATIC_VERSION}_${parentStaticVer}&access_token=${tokenEnc}"

    StringBuilder sb = new StringBuilder(8192)
    sb.append("""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Hub Device Graphing</title>
<link rel="stylesheet" href="/ui2/css/primevue.min.css">
<link rel="stylesheet" href="/ui2/css/primeflex.min.css">
<link rel="stylesheet" href="/ui2/css/fontawesome.min.css">
<link rel="stylesheet" href="/ui2/css/fontawesome-regular.min.css">
${boot.headLinks ?: ""}
${getSharedChartPreloadLinks(includeZoom)}""")
    if (childToken) {
        sb.append("""<link rel="stylesheet" href="${relCssUrl}">""")
    } else {
        sb.append("<style class=\"rc-theme-style\">")
        sb.append(boot.cssBlock ?: "")
        sb.append("\n")
        sb.append(getSubAppCssBlock())
        sb.append("</style>")
    }
    sb.append("""<style>body{background-color:var(--surface-ground,#f4f6f9);color:var(--text-color,#212529);padding:15px;margin:0;font-family:var(--font-family,Roboto,system-ui,-apple-system,sans-serif);transition:background-color 0.2s ease,color 0.2s ease}.chart-card{background:var(--surface-card,#ffffff);border-radius:0.5rem;padding:15px;border:1px solid var(--surface-border,#dee2e6);min-width:0;box-sizing:border-box}</style>
</head>
<body>
<div class="w-full p-0" id="chartsContainer"></div>""")
    if (childToken) {
        sb.append("""<script>(function(){var b=${bootJson},fn='${mountFn}';var s=document.createElement('script');s.src='${relJsUrl}';s.async=false;s.onload=function(){if(typeof window[fn]==='function')window[fn](b);};document.head.appendChild(s);})();</script>""")
    } else {
        sb.append("<script>(function(){")
        sb.append(getChildStandaloneBundleJs())
        sb.append("\nwindow['${mountFn}'](${bootJson});})();</script>")
    }
    sb.append("</body></html>")
    return sb.toString()
}

String getChildSvgBundleJs() {
    return getCachedChildStaticString("childSvgBundleJs") {
        Map pBoot = parent?.getSubAppBootstrapData(null, null) ?: [:]
        StringBuilder b = new StringBuilder(32768)
        b.append(pBoot.jsPrelude ?: "")
        b.append("\n")
        b.append(getSubAppJsPrelude())
        b.append("\nwindow._rcMountDeviceSvg_${CHILD_STATIC_VERSION} = function(boot) {\n")
        b.append("if (boot && boot.hubTimeZone) window._rcHubTimeZone = boot.hubTimeZone;\n")
        b.append("""
var SvgExportApp = Object.assign({
dataRevision: 1,
loadedDataPoints: [],
metricColors: {},
metricCustomLabels: {},
init: function() {
var self = this;
var pn = window.location.pathname || '';
if (/\\/svg\\/?\$/.test(pn) && self.queryTokenEnc !== undefined) {
var baseP = pn.replace(/\\/svg\\/?\$/, '');
var tq = self.queryTokenEnc ? ('?access_token=' + self.queryTokenEnc) : '';
self.apiFilePath = baseP + '/api/file' + tq;
self.apiFilesBatchPath = baseP + '/api/filesBatch' + tq;
self.apiLivePath = baseP + '/api/live' + tq;
}
this.applyEndpointConfigOrParams('');
this.applyThemeAttribute(this.currentTheme);
this.loadSelectedDateFiles();
this.startLivePolling();
this.setupVisibilityListener();
var fsResizeTimer = null;
window.addEventListener('resize', function() {
if (fsResizeTimer) clearTimeout(fsResizeTimer);
fsResizeTimer = setTimeout(function() {
fsResizeTimer = null;
self.renderAllCharts();
}, 100);
});
},
        """)
        b.append(pBoot.dataAndLiveJs ?: "")
        b.append("\n")
        b.append(getSharedChartEndpointConfigJs())
        b.append("\n")
        b.append(getDashboardChartJs(true))
        b.append("""
renderAllCharts: function() {
var self = this;
if (!window._rcChartLibsReady || typeof Chart === 'undefined' || self._isLoadingFiles) {
return;
}
var container = document.getElementById('svgOutputContainer');
var host = document.getElementById('exportCanvasHost');
if (!container || !host) return;
var active = Array.isArray(self.activeMetrics) ? self.activeMetrics : [];
var isDark = (document.documentElement.getAttribute('data-theme') === 'dark');
document.body.style.backgroundColor = isDark ? '#0f172a' : '#f4f6f9';
var bgColor = isDark ? '#1e293b' : '#ffffff';
var surfaceBg = isDark ? '#0f172a' : '#f4f6f9';
var borderColor = isDark ? '#334155' : '#e2e8f0';
var gridColor = isDark ? 'rgba(255, 255, 255, 0.08)' : 'rgba(0, 0, 0, 0.06)';
var tickColor = isDark ? '#94a3b8' : '#6c757d';
var titleColor = isDark ? '#f8fafc' : '#2c3e50';
if (active.length === 0) {
container.innerHTML = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 160" width="100%" height="100%"><rect x="0" y="0" width="800" height="160" fill="' + surfaceBg + '"/><text x="400" y="85" text-anchor="middle" fill="' + tickColor + '" font-family="system-ui, sans-serif" font-size="15">No sensors selected to display.</text></svg>';
return;
}
var colsCount = self.sanitizeCols ? self.sanitizeCols(self.layoutCols || self.currentLayout || '1') : (parseInt(self.layoutCols || self.currentLayout || '1', 10) || 1);
var rowsCount = Math.ceil(active.length / colsCount);
var cardW = (colsCount === 1) ? 800 : ((colsCount === 2) ? 580 : 480);
var cardH = 400;
var hRaw = String(self.customHeight || '').trim();
if (/%\$/.test(hRaw)) {
var pctVal = Math.max(0, Math.min(100, parseFloat(hRaw) || 0));
if (pctVal <= 0) {
container.innerHTML = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 1" width="100%" height="0"></svg>';
return;
}
cardH = Math.max(100, Math.round(760 * (pctVal / 100)));
} else {
var parsedH = parseInt(hRaw, 10);
if (!isNaN(parsedH) && parsedH >= 100) {
cardH = Math.min(10000, parsedH);
}
}
var pad = 12;
var gap = 14;
var totalW = (colsCount * cardW) + ((colsCount - 1) * gap) + (pad * 2);
var totalH = (rowsCount * cardH) + ((rowsCount - 1) * gap) + (pad * 2);
var displayTitles = (self.showTitles !== 'false');
var displayBadges = (self.showStats !== 'false');
host.innerHTML = '';
var svgParts = [];
svgParts.push('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + totalW + ' ' + totalH + '" width="100%" height="100%">');
svgParts.push('<rect x="0" y="0" width="' + totalW + '" height="' + totalH + '" fill="' + surfaceBg + '"/>');
active.forEach(function(k, idx) {
var colIdx = idx % colsCount;
var rowIdx = Math.floor(idx / colsCount);
var xOffset = pad + colIdx * (cardW + gap);
var yOffset = pad + rowIdx * (cardH + gap);
var chosenColor = self.sanitizeHexColor(self.metricColors && self.metricColors[k], self.getDefaultColor(k));
var bgAlpha = 'rgba(0, 123, 255, 0.15)';
if (chosenColor.startsWith('#') && chosenColor.length === 7) {
var cr = parseInt(chosenColor.slice(1,3), 16);
var cg = parseInt(chosenColor.slice(3,5), 16);
var cb = parseInt(chosenColor.slice(5,7), 16);
bgAlpha = 'rgba(' + cr + ',' + cg + ',' + cb + ',' + (isDark ? '0.18' : '0.15') + ')';
}
var defaultLabel = self.metricOptions[k] || k;
var displayLabel = (self.metricCustomLabels && self.metricCustomLabels[k] !== undefined && self.metricCustomLabels[k].trim() !== '') ? self.metricCustomLabels[k] : defaultLabel;
var prep = self.getPreparedMetricSeries(k);
var statsSubtitle = '';
if (displayBadges) {
if (prep.isBinary && prep.binMeta && prep.binRawCount > 0) {
statsSubtitle = prep.binMeta[1] + ': ' + self.formatNumber(prep.binActivePct) + '%   |   Events: ' + prep.binTransitions + '   |   Last: ' + prep.binLastState;
} else if (!prep.isBinary && prep.validRawValues.length > 0) {
statsSubtitle = 'Max: ' + self.formatNumber(prep.maxVal) + '   |   Min: ' + self.formatNumber(prep.minVal) + '   |   Avg: ' + self.formatNumber(prep.avgVal);
}
}
var smoothingMode = prep.smoothingMode;
var labels = prep.labels;
var plotValues = prep.plotValues;
var yAxisConfig = self.computeYAxisConfig(k, prep.validSeriesValues.length > 0 ? prep.validSeriesValues : prep.validRawValues, gridColor, tickColor);
var nonNullCount = prep.validSeriesValues.length;
var isDense = nonNullCount > 150;
var isBin = Boolean(prep.isBinary && prep.binMeta);
var isRawGran = (parseInt(self.currentGranularity, 10) || 1) <= 1;
var steppedMode = (isBin && isRawGran) ? 'before' : false;
var lineTension = isBin ? (isRawGran ? 0 : (isDense ? 0 : 0.15)) : ((smoothingMode === 'high') ? 0.35 : ((smoothingMode === 'medium') ? 0.3 : ((smoothingMode === 'light') ? 0.25 : (isDense ? 0 : 0.2))));
var cubicMode = (!isBin && smoothingMode !== 'off') ? 'monotone' : 'default';
var ptRadius = (nonNullCount === 1) ? 4 : (isBin ? (isDense ? 0 : (isRawGran ? 2 : 3)) : (isDense ? 0 : 3));
var canvas = document.createElement('canvas');
canvas.width = cardW;
canvas.height = cardH;
canvas.style.width = cardW + 'px';
canvas.style.height = cardH + 'px';
host.appendChild(canvas);
var bgPlugin = {
id: 'customCanvasBg_' + idx,
beforeDraw: function(ch) {
var c = ch.ctx;
c.save();
c.fillStyle = bgColor;
c.fillRect(0, 0, ch.width, ch.height);
c.strokeStyle = borderColor;
c.lineWidth = 1;
c.strokeRect(0.5, 0.5, ch.width - 1, ch.height - 1);
c.restore();
}
};
var chartInstance = new Chart(canvas.getContext('2d'), {
type: 'line',
data: {
labels: labels,
datasets: [{
label: displayLabel,
data: plotValues,
borderColor: chosenColor,
backgroundColor: bgAlpha,
fill: true,
spanGaps: true,
stepped: steppedMode,
tension: lineTension,
cubicInterpolationMode: cubicMode,
pointRadius: ptRadius
}]
},
plugins: [bgPlugin],
options: {
responsive: false,
maintainAspectRatio: false,
animation: false,
devicePixelRatio: 2,
layout: { padding: { top: 14, right: 16, bottom: 14, left: 14 } },
scales: {
x: { type: 'category', grid: { color: gridColor }, ticks: { color: tickColor } },
y: yAxisConfig
},
plugins: {
legend: { display: false },
title: {
display: displayTitles,
text: displayLabel,
color: titleColor,
align: 'center',
font: { size: 15, weight: '600' },
padding: { top: 2, bottom: displayBadges ? 2 : 10 }
},
subtitle: {
display: Boolean(displayBadges && statsSubtitle),
text: statsSubtitle,
color: tickColor,
align: 'end',
font: { size: 12, weight: '500' },
padding: { bottom: 8 }
}
}
}
});
var pngDataUrl = canvas.toDataURL('image/png');
chartInstance.destroy();
svgParts.push('<image x="' + xOffset + '" y="' + yOffset + '" width="' + cardW + '" height="' + cardH + '" href="' + pngDataUrl + '"/>');
});
host.innerHTML = '';
svgParts.push('</svg>');
container.innerHTML = svgParts.join('');
}
}, boot || {});
window.DashboardApp = SvgExportApp;
SvgExportApp.init();
loadScriptChain([
'https://cdn.jsdelivr.net/npm/chart.js@4.4.3/dist/chart.umd.min.js'
], function() {
SvgExportApp.renderAllCharts();
});
};""")
        b.toString()
    }
}

String generateSvgHtml(Map savedConfigMap = null) {
    ensureToken()
    String childToken = (state.accessToken ?: params?.access_token ?: "") as String
    String tokenEnc = URLEncoder.encode(childToken, "UTF-8")
    String childIdStr = app.id.toString()
    String apiFilePath = "/apps/api/${childIdStr}/api/file?access_token=${tokenEnc}"
    String apiFilesBatchPath = "/apps/api/${childIdStr}/api/filesBatch?access_token=${tokenEnc}"
    String apiLivePath = "/apps/api/${childIdStr}/api/live?access_token=${tokenEnc}"
    Map boot = parent.getSubAppBootstrapData(app.id as Long, savedConfigMap) ?: [:]
    Map metricOptions = (boot.metricOptions instanceof Map) ? (Map) boot.metricOptions : [:]
    Map metricUnits = (boot.metricUnits instanceof Map) ? (Map) boot.metricUnits : [:]
    Map metricMeta = (boot.metricMeta instanceof Map) ? (Map) boot.metricMeta : [:]
    List fileList = (boot.fileList instanceof List) ? (List) boot.fileList : []
    List availableDates = (boot.availableDates instanceof List) ? (List) boot.availableDates : []
    Map liveMetrics = (boot.liveMetrics instanceof Map) ? (Map) boot.liveMetrics : [:]
    List pendingLines = (boot.pendingLines instanceof List) ? (List) boot.pendingLines : []
    Boolean collectionDisabled = (boot.collectionDisabled == true)
    Integer dataRev = (boot.dataRevision ?: 1) as Integer
    String hubTz = (boot.hubTimeZone ?: "UTC").toString()

    String bootJson = safeInlineJson([
        parentId          : (boot.parentId ?: "").toString(),
        hubTimeZone       : hubTz,
        dataRevision      : dataRev,
        queryTokenEnc     : tokenEnc,
        apiFilePath       : apiFilePath,
        apiFilesBatchPath : apiFilesBatchPath,
        apiLivePath       : apiLivePath,
        metricOptions     : metricOptions,
        metricUnits       : metricUnits,
        metricMeta        : metricMeta,
        availableDates    : availableDates,
        liveMetrics       : liveMetrics,
        fileList          : fileList,
        pendingLines      : pendingLines,
        savedConfig       : (savedConfigMap ?: [:]),
        collectionDisabled: collectionDisabled
    ])

    String parentStaticVer = (boot.staticVersion ?: "s32").toString()
    String mountFn = "_rcMountDeviceSvg_${CHILD_STATIC_VERSION}"
    String relJsUrl = "api/asset?k=svg_js&v=${CHILD_STATIC_VERSION}_${parentStaticVer}&access_token=${tokenEnc}"

    StringBuilder sb = new StringBuilder(8192)
    sb.append("""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="referrer" content="same-origin">
<title>Hubitat Device SVG Export</title>
${getSharedChartPreloadLinks(false)}
<style>body,html{margin:0;padding:0;width:100%;height:100%;overflow:auto;background:transparent;font-family:system-ui,-apple-system,sans-serif}#svgOutputContainer{width:100%;min-height:100%;display:flex;align-items:flex-start;justify-content:center}#svgOutputContainer svg{width:100%;height:auto;display:block}#exportCanvasHost{position:fixed;left:-10000px;top:0;pointer-events:none;opacity:0}</style>
</head>
<body>
<div id="svgOutputContainer"></div>
<div id="exportCanvasHost"></div>""")
    if (childToken) {
        sb.append("""<script>(function(){var b=${bootJson},fn='${mountFn}';var s=document.createElement('script');s.src='${relJsUrl}';s.async=false;s.onload=function(){if(typeof window[fn]==='function')window[fn](b);};document.head.appendChild(s);})();</script>""")
    } else {
        sb.append("<script>(function(){")
        sb.append(getChildSvgBundleJs())
        sb.append("\nwindow['${mountFn}'](${bootJson});})();</script>")
    }
    sb.append("</body></html>")
    return sb.toString()
}