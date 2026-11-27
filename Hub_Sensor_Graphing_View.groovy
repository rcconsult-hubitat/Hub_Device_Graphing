import groovy.transform.Field
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

@Field static ConcurrentHashMap<String, String> CHILD_STATIC_CACHE = new ConcurrentHashMap<String, String>()

definition(
    name: "Hub Sensor Graphing View",
    namespace: "rcHubSensorGraph",
    author: "Rasmus Christiansen",
    parent: "rcHubSensorGraph:Hub Sensor Graphing",
    description: "Child Graph View sub-app for configuring, previewing, and rendering interactive Fullscreen and multi-graph SVG views for Hub Sensor Graphing.",
    category: "Utility",
    iconUrl: "",
    iconX2Url: "",
    oauth: true
)

preferences {
    page(name: "childMainPage")
}

mappings {
    path("/fullscreen") { action: [GET: "renderCompactFullscreenEndpoint"] }
    path("/svg") { action: [GET: "renderCompactSvgEndpoint"] }
    path("/api/file") { action: [GET: "handleApiGetMetricFile"] }
    path("/api/live") { action: [GET: "handleChildApiLive"] }
    path("/api/updateConfig") { action: [POST: "handleApiUpdateConfig"] }
}

String getCachedChildStaticString(String cacheKey, Closure<String> generator) {
    String versionedKey = "${cacheKey}_s8"
    String cached = CHILD_STATIC_CACHE.get(versionedKey)
    if (cached != null) {
        return cached
    }
    String raw = generator.call() ?: ""
    String compacted = raw.readLines().collect { it.trim() }.findAll { it }.join("\n")
    CHILD_STATIC_CACHE.put(versionedKey, compacted)
    return compacted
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

void installed() {
    ensureToken()
    initialize()
}

void updated() {
    ensureToken()
    initialize()
}

void uninstalled() {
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
        } catch (Exception ignored) {}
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
    return cfg
}

Map sanitizeViewConfigPayload(def reqData, Map existingCfg = null, Integer viewNum = 1) {
    Map base = existingCfg ?: [:]
    Map<String, String> validMetricsMap = parent.buildActiveMetricOptions() ?: [:]
    Set<String> validMetricKeys = validMetricsMap.keySet()
    List<String> defaultMetricsList = validMetricKeys.take(Math.min(2, validMetricKeys.size())).toList()

    def rawMetrics = reqData?.metrics != null ? reqData.metrics : (base.metrics != null ? base.metrics : defaultMetricsList)
    List<String> metricsList = (rawMetrics instanceof List)
        ? rawMetrics.collect { it.toString().trim() }.findAll { validMetricKeys.contains(it) }
        : rawMetrics.toString().split(",").collect { it.trim() }.findAll { validMetricKeys.contains(it) }
    if (metricsList.isEmpty() && reqData?.metrics == null && !defaultMetricsList.isEmpty()) {
        metricsList = defaultMetricsList
    }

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
        if (validMetricKeys.contains(keyStr) && (valStr ==~ /^#[0-9a-fA-F]{6}$/)) {
            cleanColors[keyStr] = valStr
        }
    }

    Map<String, String> cleanLabels = [:]
    def rawLabels = (reqData?.labels instanceof Map) ? reqData.labels : (base.labels instanceof Map ? base.labels : [:])
    rawLabels.each { k, v ->
        String keyStr = k.toString().trim()
        String valStr = v?.toString()?.trim()?.take(60) ?: ""
        if (validMetricKeys.contains(keyStr) && valStr) {
            cleanLabels[keyStr] = valStr
        }
    }

    String rawHeight = (reqData?.height != null ? reqData.height : (base.height ?: "320px")).toString().trim()
    String safeHeight = (rawHeight ==~ /^\d+(\.\d+)?(px|%|vh|rem|em)?$/) ? rawHeight : "320px"

    int parsedCols = 1
    try {
        parsedCols = Integer.parseInt((reqData?.cols ?: base.cols ?: "1").toString().trim())
    } catch (Exception ignored) {}
    String safeCols = Math.min(Math.max(parsedCols, 1), 10).toString()

    String rawSmoothing = (reqData?.smoothing ?: base.smoothing ?: "off").toString().trim().toLowerCase()
    String safeSmoothing = ["off", "light", "medium", "high"].contains(rawSmoothing) ? rawSmoothing : "off"

    String rawPreset = (reqData?.preset ?: base.preset ?: "day").toString().trim().toLowerCase()
    String safePreset = ["day", "week", "month", "year", "custom"].contains(rawPreset) ? rawPreset : "day"

    String rawFromDate = (reqData?.fromDate != null ? reqData.fromDate : (base.fromDate ?: "")).toString().trim()
    String safeFromDate = (rawFromDate ==~ /^\d{4}-\d{2}-\d{2}$/) ? rawFromDate : ""

    String rawToDate = (reqData?.toDate != null ? reqData.toDate : (base.toDate ?: "")).toString().trim()
    String safeToDate = (rawToDate ==~ /^\d{4}-\d{2}-\d{2}$/) ? rawToDate : ""

    String rawGran = (reqData?.granularity ?: base.granularity ?: "1").toString().trim()
    String safeGran = ["1", "5", "15", "60"].contains(rawGran) ? rawGran : "1"

    String rawYScale = (reqData?.yScale ?: base.yScale ?: "full").toString().trim().toLowerCase()
    String safeYScale = ["full", "adjusted"].contains(rawYScale) ? rawYScale : "full"

    String rawTheme = (reqData?.theme ?: base.theme ?: "auto").toString().trim().toLowerCase()
    String safeTheme = ["auto", "light", "dark"].contains(rawTheme) ? rawTheme : "auto"

    String safeShowTitles = ((reqData?.showTitles != null ? reqData.showTitles : (base.showTitles ?: "true")).toString().trim().toLowerCase() == "false") ? "false" : "true"
    String safeShowStats = ((reqData?.showStats != null ? reqData.showStats : (base.showStats ?: "true")).toString().trim().toLowerCase() == "false") ? "false" : "true"
    String safeZoom = ((reqData?.zoom != null ? reqData.zoom : (base.zoom ?: "false")).toString().trim().toLowerCase() == "true") ? "true" : "false"
    String safeSyncScrub = ((reqData?.syncScrub != null ? reqData.syncScrub : (base.syncScrub ?: "true")).toString().trim().toLowerCase() == "false") ? "false" : "true"

    List<String> friendlyMetricNames = metricsList.collect { String k ->
        cleanLabels[k] ?: (validMetricsMap[k] ?: k)
    }
    String rawViewLabel = (reqData?.label != null ? reqData.label : base.label)?.toString()?.trim()?.take(100)
    String summarySuffix = friendlyMetricNames.isEmpty() ? "No Sensors" : friendlyMetricNames.join(", ")
    String finalLabel = rawViewLabel ?: "Graph View #${viewNum} (${summarySuffix})".take(100)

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
    List<String> metrics = (cfg.metrics instanceof List) ? cfg.metrics.findAll { it != null && (it.toString() ==~ /^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+$/) } : []
    String metricsStr = URLEncoder.encode(metrics.join(","), "UTF-8")
    String preset = URLEncoder.encode((cfg.preset ?: "day").toString(), "UTF-8")
    String fromDate = URLEncoder.encode((cfg.fromDate ?: "").toString(), "UTF-8")
    String toDate = URLEncoder.encode((cfg.toDate ?: "").toString(), "UTF-8")
    String gran = URLEncoder.encode((cfg.granularity ?: "1").toString(), "UTF-8")
    String smoothing = URLEncoder.encode((cfg.smoothing ?: "off").toString(), "UTF-8")
    String yScale = URLEncoder.encode((cfg.yScale ?: "full").toString(), "UTF-8")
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
    return cfg
}

def handleApiGetMetricFile() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, text: "Unauthorized")
    }
    String dateStr = (params.date ?: "").toString().trim()
    String text = parent?.readMetricFileTextForDate(dateStr) ?: ""
    return render(contentType: "text/plain", data: text)
}

def handleChildApiLive() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Unauthorized"]))
    }
    Map payload = parent?.getLiveEndpointPayload() ?: [success: false]
    return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson(payload))
}

def handleApiUpdateConfig() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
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

        return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
            success: true,
            config : updatedConfig,
            urls   : urls
        ]))
    } catch (Exception e) {
        log.error("[Hub Sensor Graphing View] handleApiUpdateConfig error: ${e.message}")
        return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Failed to update Sub-App configuration."]))
    }
}

Map childMainPage() {
    ensureToken()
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
            var idx = 0;
            function next() {
                if (idx >= urls.length) {
                    if (!skipReadyFlag) window._rcChartLibsReady = true;
                    if (callback) callback();
                    return;
                }
                var currentUrl = urls[idx++];
                var existing = document.querySelector('script[src="' + currentUrl + '"]');
                if (existing && existing.getAttribute('data-loaded') === 'true') {
                    next();
                    return;
                }
                var s = document.createElement('script');
                s.src = currentUrl;
                if (CDN_SRI_MAP[currentUrl]) {
                    s.crossOrigin = 'anonymous';
                    s.integrity = CDN_SRI_MAP[currentUrl];
                }
                s.onload = function() {
                    s.setAttribute('data-loaded', 'true');
                    next();
                };
                s.onerror = next;
                document.head.appendChild(s);
            }
            next();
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
        .metric-item-left { display: flex; align-items: center; gap: 0.5rem; flex: 1; min-width: 0; }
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
            background: var(--surface-card, #ffffff);
            border-radius: 0.5rem;
            padding: 0.85rem 1rem;
            margin-bottom: 0.85rem;
            border: 1px solid var(--surface-border, #dee2e6);
            box-shadow: none;
            min-width: 0;
            box-sizing: border-box;
        }
        .chart-card-header {
            display: flex;
            justify-content: center;
            align-items: center;
            text-align: center;
            width: 100%;
            min-width: 0;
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

String renderSubAppPageHtml(Long childId, String childToken, Map cfg) {
    Map boot = parent.getSubAppBootstrapData(childId, cfg) ?: [:]
    Map urls = buildViewUrlsForChild(childId, childToken, cfg)
    Map metricOptions = (boot.metricOptions instanceof Map) ? (Map) boot.metricOptions : [:]
    Map metricUnits = (boot.metricUnits instanceof Map) ? (Map) boot.metricUnits : [:]
    List fileList = (boot.fileList instanceof List) ? (List) boot.fileList : []
    List availableDates = (boot.availableDates instanceof List) ? (List) boot.availableDates : []
    Map liveMetrics = (boot.liveMetrics instanceof Map) ? (Map) boot.liveMetrics : [:]
    List pendingLines = (boot.pendingLines instanceof List) ? (List) boot.pendingLines : []
    Boolean collectionDisabled = (boot.collectionDisabled == true)
    Boolean includeZoom = (cfg?.zoom?.toString() == "true")
    String childIdStr = childId.toString()
    String parentIdStr = (boot.parentId ?: "").toString()
    String apiUpdatePath = "/apps/api/${childIdStr}/api/updateConfig?access_token=${childToken ?: ''}"
    String apiFilePath = "/apps/api/${childIdStr}/api/file?access_token=${childToken ?: ''}"
    String apiLivePath = "/apps/api/${childIdStr}/api/live?access_token=${childToken ?: ''}"

    String cfgJson = safeInlineJson(cfg)
    String urlsJson = safeInlineJson(urls)
    String metricOptionsJson = safeInlineJson(metricOptions)
    String metricUnitsJson = safeInlineJson(metricUnits)
    String availableDatesJson = safeInlineJson(availableDates)
    String fileListJson = safeInlineJson(fileList)
    String liveMetricsJson = safeInlineJson(liveMetrics)
    String pendingLinesJson = safeInlineJson(pendingLines)

    String oauthAlert = !childToken ? """
        <div class="surface-card border-1 surface-border border-round-lg p-3 mb-3 flex align-items-center gap-3">
            <div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-warning">
                <i class="fa-regular fa-triangle-exclamation text-xl"></i>
            </div>
            <div class="text-sm text-900 line-height-3">
                <strong>OAuth Setup Required on Child App:</strong> Go to <em>Developer Tools &rarr; Apps Code</em>, open <strong>Hub Sensor Graphing View</strong>, click <strong>OAuth</strong> in the top toolbar, enable it, and click <strong>Update</strong>.
            </div>
        </div>
    """ : ""

    String noSensorsAlert = metricOptions.isEmpty() ? """
        <div class="surface-card border-1 surface-border border-round-lg p-3 mb-3 flex align-items-center gap-3">
            <div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info">
                <i class="fa-regular fa-circle-info text-xl"></i>
            </div>
            <div class="text-sm text-900 line-height-3">
                <strong>No Sensors Selected Yet:</strong> Open <strong>Hub Sensor Graphing</strong> and click <strong>Configure</strong> to select temperature, humidity, illuminance, power, or other numeric sensors to record and graph.
            </div>
        </div>
    """ : ""

    StringBuilder sb = new StringBuilder(16384)
    sb.append("<meta name=\"referrer\" content=\"same-origin\">")
    sb.append(boot.headLinks ?: "")
    sb.append(getSharedChartPreloadLinks(includeZoom))
    sb.append("<style class=\"rc-theme-style\">")
    sb.append(boot.cssBlock ?: "")
    sb.append("\n")
    sb.append(getSubAppCssBlock())
    sb.append("</style>")
    sb.append(oauthAlert)
    sb.append(noSensorsAlert)

    // 1. Graph Settings Accordion (Top - always minimized on load)
    sb.append(renderSharedGraphSettingsAccordionHtml())

    // 2. Preview Accordion (Middle - open by default)
    sb.append("""<details id="previewAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3 hubitat-accordion" data-pc-name="card" data-pc-section="root" open><summary><div class="hubitat-summary-left"><span>Preview</span></div><span id="previewAccordionIcon" class="hubitat-accordion-icon">▲</span></summary><div class="rc-accordion-body"><div id="mainChartsContainer"><div id="chartsLoadingSpinner"><div class="rc-loading-text">Please wait, loading graphs ...</div><span class="hubitat-progress-spinner" role="status" aria-label="Loading"></span></div></div></div></details>""")

    // 3. Urls for fullscreen and SVG image Accordion (Bottom - always minimized on load)
    sb.append("""<details id="urlsAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3 hubitat-accordion" data-pc-name="card" data-pc-section="root"><summary><div class="hubitat-summary-left"><span>Urls for fullscreen and SVG image</span></div><span id="urlsAccordionIcon" class="hubitat-accordion-icon">▼</span></summary><div class="rc-accordion-body"><div class="flex flex-column gap-3"><div class="flex flex-column gap-1"><label for="childSvgFull" class="font-bold pl-2 flex align-items-center"><span>SVG URL (Full Parameters)</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Standalone SVG image URL with all graph and color parameters embedded directly in the query string.</span></span></label><div class="flex align-items-center gap-2 w-full"><input type="text" id="childSvgFull" class="p-inputtext p-component w-full border-round-3xl flex-1" data-pc-name="inputtext" data-pc-section="root" readonly><button type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 btn-copy-url" data-target="childSvgFull"><span class="p-button-icon p-button-icon-left fa-regular fa-copy"></span><span class="p-button-label">Copy</span></button></div></div><div class="flex flex-column gap-1"><label for="childSvgCompact" class="font-bold pl-2 flex align-items-center"><span>Compact SVG URL (App ID #${childIdStr})</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Short SVG image URL that loads this Sub-App's saved settings automatically by ID. Any changes made above take effect immediately without changing this URL.</span></span></label><div class="flex align-items-center gap-2 w-full"><input type="text" id="childSvgCompact" class="p-inputtext p-component w-full border-round-3xl flex-1" data-pc-name="inputtext" data-pc-section="root" readonly><button type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 btn-copy-url" data-target="childSvgCompact"><span class="p-button-icon p-button-icon-left fa-regular fa-copy"></span><span class="p-button-label">Copy</span></button></div></div><div class="flex flex-column gap-1"><label for="childFsFull" class="font-bold pl-2 flex align-items-center"><span>Fullscreen URL (Full Parameters)</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Interactive Chart.js fullscreen page URL with all parameters embedded in the query string.</span></span></label><div class="flex align-items-center gap-2 w-full"><input type="text" id="childFsFull" class="p-inputtext p-component w-full border-round-3xl flex-1" data-pc-name="inputtext" data-pc-section="root" readonly><button type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 btn-copy-url" data-target="childFsFull"><span class="p-button-icon p-button-icon-left fa-regular fa-copy"></span><span class="p-button-label">Copy</span></button></div></div><div class="flex flex-column gap-1"><label for="childFsCompact" class="font-bold pl-2 flex align-items-center"><span>Fullscreen Compact URL (App ID #${childIdStr})</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Short interactive fullscreen URL tied to App ID #${childIdStr}. Updating settings above automatically updates this view.</span></span></label><div class="flex align-items-center gap-2 w-full"><input type="text" id="childFsCompact" class="p-inputtext p-component w-full border-round-3xl flex-1" data-pc-name="inputtext" data-pc-section="root" readonly><button type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 btn-copy-url" data-target="childFsCompact"><span class="p-button-icon p-button-icon-left fa-regular fa-copy"></span><span class="p-button-label">Copy</span></button></div></div></div></div></details>""")

    sb.append("<script>(function(){")
    sb.append(boot.jsPrelude ?: "")
    sb.append("\n")
    sb.append(getSubAppJsPrelude())
    sb.append("""
        var ChildEditorApp = {
            appId: '${childIdStr}',
            childId: '${childIdStr}',
            parentId: '${parentIdStr}',
            apiUpdatePath: '${apiUpdatePath}',
            apiFilePath: '${apiFilePath}',
            apiLivePath: '${apiLivePath}',
            cfg: ${cfgJson},
            urls: ${urlsJson},
            metricOptions: ${metricOptionsJson},
            metricUnits: ${metricUnitsJson},
            availableDates: ${availableDatesJson},
            fileList: ${fileListJson},
            liveMetrics: ${liveMetricsJson},
            pendingLines: ${pendingLinesJson},
            collectionDisabled: ${collectionDisabled},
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
            currentYScale: 'full',
            currentGranularity: '1',
            currentSmoothing: 'off',
            currentPreset: 'day',
            showTitles: 'true',
            showStats: 'true',
            currentLayout: '1',
            currentFromDate: '',
            currentToDate: '',
            fsHeight: '320px',
            _isLoadingFiles: false,
            storageKey: function(key) { return 'rc_sensor_child_' + this.childId + '_' + key; },
    """)
    sb.append(boot.dataAndLiveJs ?: "")
    sb.append("\n")
    sb.append(getSharedChartEndpointConfigJs())
    sb.append("\n")
    sb.append(getSharedEditorMethodsJs())
    sb.append("\n")
    sb.append(getDashboardChartJs(false))
    sb.append("\n")
    sb.append(getSubAppInitJs())
    sb.append("""};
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
    })();</script>""")

    return sb.toString()
}

String renderSharedGraphSettingsAccordionHtml() {
    return getCachedChildStaticString("sharedGraphSettingsAccordionHtml") {
        """
        <details id="graphSettingsAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3 hubitat-accordion" data-pc-name="card" data-pc-section="root">
            <summary>
                <div class="hubitat-summary-left"><span>Graph Settings</span></div>
                <span id="graphSettingsAccordionIcon" class="hubitat-accordion-icon">▼</span>
            </summary>
            <div class="rc-accordion-body">
                <div class="rc-settings-grid">
                    <div class="rc-settings-left">
                        <details id="generalSettingsAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none hubitat-accordion" data-pc-name="card" data-pc-section="root">
                            <summary>
                                <div class="hubitat-summary-left flex align-items-center">
                                    <span>General Settings</span>
                                    <span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Configure the Sub-App name, date range, granularity, smoothing, scaling, titles, stats, theme, zoom, columns, and graph height.</span></span>
                                </div>
                                <span id="generalSettingsAccordionIcon" class="hubitat-accordion-icon">▼</span>
                            </summary>
                            <div class="rc-accordion-body">
                                <div class="flex flex-column gap-1">
                                    <label for="subAppNameInput" class="font-bold pl-2 flex align-items-center">
                                        <span>Sub-App Name</span>
                                        <span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Name of this Sub-App in your Hubitat Apps list. Leave empty or edit as desired.</span></span>
                                    </label>
                                    <input type="text" id="subAppNameInput" class="p-inputtext p-component w-full border-round-3xl" placeholder="e.g. Graph View #1 (Living Room Temperature)" aria-label="Sub-App Name" data-pc-name="inputtext" data-pc-section="root">
                                </div>
                                <div class="flex flex-column gap-1">
                                    <label for="datePresetSelector" class="font-bold pl-2 flex align-items-center">
                                        <span>Date Range</span>
                                        <span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Select which time window of recorded sensor files to load and display on the graphs.</span></span>
                                    </label>
                                    <select id="datePresetSelector" class="p-inputtext p-component w-full border-round-3xl" data-pc-name="inputtext" data-pc-section="root">
                                        <option value="day" selected>Latest Day</option>
                                        <option value="week">Latest Week</option>
                                        <option value="month">Latest Month</option>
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
                                        <option value="1" selected>Raw (1m)</option>
                                        <option value="5">5-Minute Average</option>
                                        <option value="15">15-Minute Average</option>
                                        <option value="60">1-Hour Average</option>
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
                                        <option value="full" selected>Full Range</option>
                                        <option value="adjusted">Adjusted Range (±10%)</option>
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
                                        <span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Height of each graph card (e.g. 320px, 40vh, or 100%).</span></span>
                                    </label>
                                    <input type="text" id="fsHeightInput" class="p-inputtext p-component w-full border-round-3xl" value="320px" placeholder="e.g. 320px, 50vh, 100%" aria-label="Graph Height" data-pc-name="inputtext" data-pc-section="root">
                                </div>
                            </div>
                        </details>
                    </div>
                    <div class="rc-settings-right">
                        <details id="visibleGraphsAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none hubitat-accordion" data-pc-name="card" data-pc-section="root">
                            <summary>
                                <div class="hubitat-summary-left flex align-items-center">
                                    <span>Visible Graphs and Display Order</span>
                                    <span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Toggle sensors to show them, drag rows by the handle (⠿) to reorder, edit the text box to rename a graph, or click the color swatch to customize its line color.</span></span>
                                </div>
                                <span id="visibleGraphsAccordionIcon" class="hubitat-accordion-icon">▼</span>
                            </summary>
                            <div class="rc-accordion-body">
                                <div class="flex justify-content-end align-items-center">
                                    <button type="button" id="resetMetricListBtn" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0" title="Reset all graph names, colors, order, and selection to defaults"><span class="p-button-icon p-button-icon-left fa-regular fa-rotate-left"></span><span class="p-button-label">Reset to Default</span></button>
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
            var active = self.metricOrder.filter(function(k) { return self.metricVisibility[k]; });
            var prefix = (self.cfg && self.cfg.viewNumber) ? ('Graph View #' + self.cfg.viewNumber) : (self.childId ? ('Graph View #' + self.childId) : 'Graph View');
            if (active.length === 0) return prefix + ' (No Graphs)';
            var names = active.map(function(k) {
                return (self.metricCustomLabels && self.metricCustomLabels[k] && self.metricCustomLabels[k].trim() !== '') ? self.metricCustomLabels[k].trim() : (self.metricOptions[k] || k);
            });
            return prefix + ' (' + names.join(', ') + ')';
        },
        updateSuggestedSubAppName: function(forceReset) {
            var self = this;
            var nameInput = document.getElementById('subAppNameInput');
            if (!nameInput) return;
            if (forceReset) self.userEditedSubAppName = false;
            if (!self.userEditedSubAppName || nameInput.value.trim() === '') {
                nameInput.value = self.getSuggestedSubAppName();
            }
        },
        buildViewConfigPayload: function() {
            var self = this;
            var active = self.metricOrder.filter(function(k) { return self.metricVisibility[k]; });
            var nameInput = document.getElementById('subAppNameInput');
            var chosenLabel = (nameInput && nameInput.value.trim() !== '') ? nameInput.value.trim() : self.getSuggestedSubAppName();
            var valOf = function(id, fallback) {
                var el = document.getElementById(id);
                return (el && el.value !== undefined) ? el.value : fallback;
            };
            return {
                label: chosenLabel,
                metrics: active,
                metricOrder: self.metricOrder,
                preset: valOf('datePresetSelector', self.currentPreset || 'day'),
                fromDate: valOf('dateFilterFrom', self.currentFromDate || ''),
                toDate: valOf('dateFilterTo', self.currentToDate || ''),
                granularity: valOf('granularitySelector', self.currentGranularity || '1'),
                smoothing: valOf('smoothingSelector', self.currentSmoothing || 'off'),
                yScale: valOf('yScaleSelector', self.currentYScale || 'full'),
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
        renderMetricOrderList: function() {
            var self = this;
            var listEl = document.getElementById('metricOrderList');
            if (!listEl) return;
            if (!self.metricOrder || self.metricOrder.length === 0) {
                listEl.innerHTML = '<div class="surface-ground border-1 surface-border border-round-lg p-3 text-center text-600 text-sm">No sensors configured yet in Hub Sensor Graphing.</div>';
                return;
            }
            var html = '';
            self.metricOrder.forEach(function(k, idx) {
                var isChecked = Boolean(self.metricVisibility[k]);
                var checked = isChecked ? 'checked' : '';
                var defaultTitle = self.metricOptions[k] || k;
                var currentTitle = (self.metricCustomLabels && self.metricCustomLabels[k] !== undefined && self.metricCustomLabels[k].trim() !== '') ? self.metricCustomLabels[k] : defaultTitle;
                var currentColor = self.sanitizeHexColor(self.metricColors && self.metricColors[k], self.getDefaultColor(k));
                var iconClass = self.getDefaultIcon(k);
                var safeTitle = escapeHtml(currentTitle);
                var safeDefaultTitle = escapeHtml(defaultTitle);
                var switchHtml = '<div class="p-inputswitch p-component p-inputswitch-fixed-width' + (isChecked ? ' p-highlight' : '') + '" data-pc-name="inputswitch" data-pc-section="root" data-p-highlight="' + (isChecked ? 'true' : 'false') + '" data-p-disabled="false" style="position: relative;">' +
                                 '<input type="checkbox" role="switch" class="p-inputswitch-input" id="chk_' + k + '" data-metric="' + k + '" aria-checked="' + (isChecked ? 'true' : 'false') + '" data-pc-section="input" ' + checked + '>' +
                                 '<span class="p-inputswitch-slider" data-pc-section="slider"></span>' +
                                 '</div>';
                var colorInput = '<input type="color" class="metric-color-input" data-metric="' + k + '" value="' + currentColor + '" title="Click to choose graph color">';
                var titleInput = '<input type="text" class="p-inputtext p-component w-full border-round-3xl metric-title-input" data-pc-name="inputtext" data-pc-section="root" data-metric="' + k + '" value="' + safeTitle + '" placeholder="' + safeDefaultTitle + '" aria-label="Edit graph name" title="Edit graph name">';
                html += '<div class="metric-item-row" draggable="true" data-index="' + idx + '">' +
                        '<div class="metric-item-left">' +
                        '<span class="drag-handle">⠿</span>' +
                        switchHtml +
                        '<i class="fa-regular ' + iconClass + ' text-600 fa-fw"></i>' +
                        titleInput +
                        '</div>' +
                        '<div class="flex align-items-center gap-2 flex-shrink-0">' +
                        colorInput +
                        '<span class="metric-order-tag">#' + (idx + 1) + '</span>' +
                        '</div>' +
                        '</div>';
            });
            listEl.innerHTML = html;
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
                    self.metricOrder.forEach(function(k, idx) {
                        self.metricVisibility[k] = (idx < 2);
                    });
                    self.renderMetricOrderList();
                    self.updateSuggestedSubAppName(true);
                    if (self.renderAllCharts) self.renderAllCharts();
                    if (self.onConfigChanged) self.onConfigChanged(true);
                });
            }
            var rows = listEl.querySelectorAll('.metric-item-row');
            rows.forEach(function(row) {
                row.addEventListener('dragstart', function(e) {
                    self.draggedIndex = parseInt(row.getAttribute('data-index'), 10);
                    row.classList.add('dragging');
                    e.dataTransfer.effectAllowed = 'move';
                    try { e.dataTransfer.setData('text/plain', self.draggedIndex); } catch (err) {}
                });
                row.addEventListener('dragend', function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    row.classList.remove('dragging');
                    rows.forEach(function(r) { r.classList.remove('drag-over'); });
                    self.draggedIndex = null;
                });
                row.addEventListener('dragover', function(e) {
                    e.preventDefault();
                    e.dataTransfer.dropEffect = 'move';
                    row.classList.add('drag-over');
                });
                row.addEventListener('dragleave', function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    row.classList.remove('drag-over');
                });
                row.addEventListener('drop', function(e) {
                    e.preventDefault();
                    e.stopPropagation();
                    row.classList.remove('drag-over');
                    var targetIndex = parseInt(row.getAttribute('data-index'), 10);
                    if (self.draggedIndex !== null && self.draggedIndex !== targetIndex) {
                        var item = self.metricOrder.splice(self.draggedIndex, 1)[0];
                        self.metricOrder.splice(targetIndex, 0, item);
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
            var defaultKeys = allKeys.slice(0, Math.min(2, allKeys.length));
            var activeList = Array.isArray(self.cfg.metrics) ? self.cfg.metrics : (self.cfg.metrics ? String(self.cfg.metrics).split(',').filter(Boolean) : defaultKeys);
            if (Array.isArray(self.cfg.metrics) && self.cfg.metrics.length > 0 && allKeys.length > 0 && !activeList.some(function(k) { return Boolean(self.metricOptions[k]); })) {
                activeList = defaultKeys;
            }
            var savedOrder = Array.isArray(self.cfg.metricOrder) && self.cfg.metricOrder.length > 0 ? self.cfg.metricOrder : activeList.slice();
            self.metricOrder = savedOrder.filter(function(k) { return self.metricOptions[k]; });
            allKeys.forEach(function(k) { if (self.metricOrder.indexOf(k) === -1) self.metricOrder.push(k); });

            allKeys.forEach(function(k) {
                self.metricVisibility[k] = (activeList.indexOf(k) !== -1);
            });
            self.metricColors = Object.assign({}, self.cfg.colors || {});
            self.metricCustomLabels = Object.assign({}, self.cfg.labels || {});

            self.currentPreset = self.cfg.preset || 'day';
            self.currentGranularity = self.cfg.granularity || '1';
            self.currentSmoothing = self.sanitizeSmoothing ? self.sanitizeSmoothing(self.cfg.smoothing || 'off') : (self.cfg.smoothing || 'off');
            self.currentYScale = self.cfg.yScale || 'full';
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
            subAppAccordions.forEach(function(item) {
                var el = document.getElementById(item.id);
                if (!el) return;
                var savedState = null;
                try { savedState = localStorage.getItem(self.storageKey('acc_' + item.id)); } catch (eLs) {}
                el.open = (savedState === 'true') ? true : ((savedState === 'false') ? false : Boolean(item.defaultOpen));
            });

            self.setupAccordionToggles(subAppAccordions);

            subAppAccordions.forEach(function(item) {
                var el = document.getElementById(item.id);
                if (!el) return;
                el.addEventListener('toggle', function() {
                    try { localStorage.setItem(self.storageKey('acc_' + item.id), el.open ? 'true' : 'false'); } catch (eLs) {}
                });
            });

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

            self.applySubAppTheme(self.currentTheme);
            self.loadSelectedDateFiles();

            setTimeout(function() {
                self.renderMetricOrderList();
                self.populateFormFields();
                self.renderUrls();
                self.setupCopyButtons();
                self.startLivePolling();
                self.setupVisibilityListener();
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
                nameInput.value = self.cfg.label || self.getSuggestedSubAppName();
                self.userEditedSubAppName = (nameInput.value.trim() !== '' && nameInput.value.trim() !== self.getSuggestedSubAppName());
                nameInput.addEventListener('input', function() {
                    self.userEditedSubAppName = (nameInput.value.trim() !== '' && nameInput.value.trim() !== self.getSuggestedSubAppName());
                    self.onConfigChanged(false);
                });
                nameInput.addEventListener('change', function() {
                    self.onConfigChanged(true);
                });
            }

            var heightInput = document.getElementById('fsHeightInput');
            if (heightInput) {
                heightInput.addEventListener('input', function() {
                    self.fsHeight = self.sanitizeHeight(heightInput.value || '320px');
                    self.renderAllCharts();
                    self.onConfigChanged(false);
                });
                heightInput.addEventListener('change', function() {
                    self.fsHeight = self.sanitizeHeight(heightInput.value || '320px');
                    self.renderAllCharts();
                    self.onConfigChanged(true);
                });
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
                syncScrubbingSelector: function(v) { self.enableSyncScrub = (v === 'true'); },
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
                    self.renderUrls();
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
        return render(status: 401, text: "401 Unauthorized: Invalid or missing access token.")
    }
    Map cfg = (params.metrics && !params.id) ? null : (getEffectiveConfig() + [id: app.id])
    String html = generateStandaloneHtml(cfg)
    return render(contentType: "text/html", data: html)
}

def renderCompactSvgEndpoint() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, text: "401 Unauthorized: Invalid or missing access token.")
    }
    Map cfg = (params.metrics && !params.id) ? null : (getEffectiveConfig() + [id: app.id])
    String html = generateSvgHtml(cfg)
    return render(contentType: "text/html", data: html)
}

String getSharedChartEndpointConfigJs() {
    return getCachedChildStaticString("sharedChartEndpointConfigJs") {
        """
        sanitizeHeight: function(val) {
            if (!val) return '';
            var trimmed = String(val).trim();
            if (/^\\d+(\\.\\d+)?(px|%|vh|rem|em)?\$/i.test(trimmed)) {
                return trimmed;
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
        onLivePointPolled: async function(lastReadStr) {
            var self = this;
            var latestAvailableDate = (self.availableDates && self.availableDates.length > 0) ? self.availableDates[self.availableDates.length - 1] : '';
            var includesLatestDate = (self.currentPreset !== 'custom') || (!latestAvailableDate) || (self.currentToDate >= latestAvailableDate);

            if (includesLatestDate) {
                try {
                    var todayFileDate = self.formatLocalDateStr(new Date());
                    var todayRawText = self.fetchDateMetricText ? await self.fetchDateMetricText(todayFileDate, true) : '';
                    if (todayRawText) {
                        var todayParsed = self.parseMetricContent(todayRawText);
                        if (todayParsed && todayParsed.length > 0) {
                            var recentSlice = todayParsed.slice(-10);
                            recentSlice.forEach(function(persistedPt) {
                                var existingIdx = -1;
                                for (var idx = self.loadedDataPoints.length - 1; idx >= Math.max(0, self.loadedDataPoints.length - 30); idx--) {
                                    if (self.loadedDataPoints[idx].time === persistedPt.time || self.loadedDataPoints[idx].epoch === persistedPt.epoch) {
                                        existingIdx = idx;
                                        break;
                                    }
                                }
                                if (existingIdx !== -1) {
                                    self.loadedDataPoints[existingIdx] = Object.assign({}, self.loadedDataPoints[existingIdx], persistedPt);
                                } else {
                                    self.loadedDataPoints.push(persistedPt);
                                }
                            });
                        }
                    }
                } catch (e5) {}

                if (Array.isArray(self.pendingLines) && self.pendingLines.length > 0) {
                    var pendingParsed = self.parseMetricContent(self.pendingLines.join('\\n'));
                    pendingParsed.forEach(function(pPt) {
                        var existingIdx = -1;
                        for (var idx = self.loadedDataPoints.length - 1; idx >= Math.max(0, self.loadedDataPoints.length - 30); idx--) {
                            if (self.loadedDataPoints[idx].time === pPt.time || self.loadedDataPoints[idx].epoch === pPt.epoch) {
                                existingIdx = idx;
                                break;
                            }
                        }
                        if (existingIdx !== -1) {
                            self.loadedDataPoints[existingIdx] = Object.assign({}, self.loadedDataPoints[existingIdx], pPt);
                        } else {
                            self.loadedDataPoints.push(pPt);
                        }
                    });
                }

                if (lastReadStr && lastReadStr !== '--' && self.liveMetrics) {
                    var newPoint = {
                        epoch: Date.now(),
                        time: lastReadStr
                    };
                    var hasAnySensorVal = false;
                    for (var mk in self.liveMetrics) {
                        if (Object.prototype.hasOwnProperty.call(self.liveMetrics, mk) && /^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+\$/.test(mk)) {
                            var v = self.liveMetrics[mk];
                            if (v !== undefined && v !== null && !isNaN(v)) {
                                newPoint[mk] = Number(v);
                                hasAnySensorVal = true;
                            }
                        }
                    }
                    if (hasAnySensorVal) {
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
            if (!allRawValues || allRawValues.length === 0) {
                yAxisConfig.min = 0;
                yAxisConfig.max = 10;
                yAxisConfig.beginAtZero = true;
                return yAxisConfig;
            }
            var minVal = Math.min.apply(null, allRawValues);
            var maxVal = Math.max.apply(null, allRawValues);
            var attr = this.getSensorAttrFromKey ? this.getSensorAttrFromKey(k) : String(k || '');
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
            var p = String(raw || 'day').trim().toLowerCase();
            return (p === 'day' || p === 'week' || p === 'month' || p === 'year' || p === 'custom') ? p : 'day';
        },
        sanitizeDateIso: function(raw) {
            var d = String(raw || '').trim();
            return /^\\d{4}-\\d{2}-\\d{2}\$/.test(d) ? d : '';
        },
        sanitizeGranularity: function(raw) {
            var g = String(raw || '1').trim();
            return (g === '1' || g === '5' || g === '15' || g === '60') ? g : '1';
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
                var parsedCfgMetrics = this.sanitizeMetricKeys(cfg.metrics !== undefined ? cfg.metrics : defaultMetrics);
                this.activeMetrics = parsedCfgMetrics.length > 0 ? parsedCfgMetrics : fallbackList;
                this.currentPreset = this.sanitizePreset(cfg.preset || 'day');
                this.currentGranularity = this.sanitizeGranularity(cfg.granularity || '1');
                this.currentSmoothing = this.sanitizeSmoothing(cfg.smoothing || 'off');
                this.currentYScale = (String(cfg.yScale || 'full').trim().toLowerCase() === 'adjusted') ? 'adjusted' : 'full';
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
                var parsedUrlMetrics = this.sanitizeMetricKeys(params.get('metrics') || defaultMetrics);
                this.activeMetrics = parsedUrlMetrics.length > 0 ? parsedUrlMetrics : fallbackList;
                this.currentPreset = this.sanitizePreset(params.get('preset') || 'day');
                this.currentGranularity = this.sanitizeGranularity(params.get('granularity') || '1');
                this.currentSmoothing = this.sanitizeSmoothing(params.get('smoothing') || 'off');
                this.currentYScale = (String(params.get('yScale') || 'full').trim().toLowerCase() === 'adjusted') ? 'adjusted' : 'full';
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
        smoothSensorValues: function(rawArr) {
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
        renderAllCharts: function() {
            var self = this;
            if (!window._rcChartLibsReady || typeof Chart === 'undefined' || self._isLoadingFiles) {
                return;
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
                    ? 'No sensors configured yet in Hub Sensor Graphing.'
                    : 'No sensor graphs selected to display.';
                container.innerHTML = '<div class="surface-ground border-1 surface-border border-round-lg p-5 text-center text-600 text-sm">' + emptyMsg + '</div>';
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

            var customHeightStyle = '';
            var hVal = self.sanitizeHeight(self.customHeight || self.fsHeight);
            if (hVal) {
                customHeightStyle = (/^\\d+\$/.test(hVal)) ? ('height:' + hVal + 'px; max-height:' + hVal + 'px;') : ('height:' + hVal + '; max-height:' + hVal + ';');
            }

            var displayBadges = (self.showStats !== 'false');
            var displayTitles = (self.showTitles !== 'false');

            if (needsDomRebuild) {
                existingKeys.forEach(function(k) {
                    try { self.chartInstances[k].destroy(); } catch (e) {}
                });
                self.chartInstances = {};

                var html = '';
                var statBadgeCls = 'p-tag p-component surface-ground border-1 surface-border text-color font-normal gap-1';
                active.forEach(function(k) {
                    var safeKey = escapeHtml(k);
                    var defaultLabel = self.metricOptions[k] || k;
                    var rawDisplayLabel = (self.metricCustomLabels && self.metricCustomLabels[k] !== undefined && self.metricCustomLabels[k].trim() !== '') ? self.metricCustomLabels[k] : defaultLabel;
                    var displayLabel = escapeHtml(rawDisplayLabel);
                    var iconClass = escapeHtml(self.getDefaultIcon(k));
                    var headerHtml = '<div class="chart-card-header" id="headerWrap_' + safeKey + '" style="' + (displayTitles ? '' : 'display:none;') + '"><i class="fa-regular ' + iconClass + ' text-600"></i><span id="titleText_' + safeKey + '">' + displayLabel + '</span></div>';
                    var resetBtn = self.enableZoomPan ? '<button type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap btn-reset-zoom" data-metric="' + safeKey + '"><span class="p-button-icon p-button-icon-left fa-regular fa-rotate-left"></span><span class="p-button-label">Reset Zoom</span></button>' : '';
                    html += '<div class="${containerClass}" style="margin-bottom:' + (isGrid ? '0' : '1rem') + ';">' + headerHtml + '<div class="rc-chart-canvas-wrap" style="' + customHeightStyle + '"><canvas id="${canvasPrefix}' + safeKey + '"></canvas></div><div class="rc-chart-footer"><div>' + resetBtn + '</div><div class="rc-chart-badges" style="' + (displayBadges ? '' : 'display:none;') + '"><span class="' + statBadgeCls + '"><span>Max:</span><strong id="badgeMax_' + safeKey + '">--</strong></span><span class="' + statBadgeCls + '"><span>Min:</span><strong id="badgeMin_' + safeKey + '">--</strong></span><span class="' + statBadgeCls + '"><span>Avg:</span><strong id="badgeAvg_' + safeKey + '">--</strong></span></div></div></div>';
                });
                container.innerHTML = html;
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
                    var idx = (chart._activeCrosshairIndex !== undefined && chart._activeCrosshairIndex !== null) ? chart._activeCrosshairIndex : (chart.tooltip?._active && chart.tooltip._active[0] ? chart.tooltip._active[0].index : null);
                    if (idx !== null && chart.scales.x && chart.getDatasetMeta(0)?.data[idx]) {
                        var x = chart.getDatasetMeta(0).data[idx].x;
                        var topY = chart.scales.y.top;
                        var bottomY = chart.scales.y.bottom;
                        var ctx = chart.ctx;
                        ctx.save();
                        ctx.beginPath();
                        ctx.moveTo(x, topY);
                        ctx.lineTo(x, bottomY);
                        ctx.lineWidth = 1;
                        ctx.setLineDash([3, 3]);
                        ctx.strokeStyle = isDark ? 'rgba(255, 255, 255, 0.45)' : 'rgba(0, 0, 0, 0.35)';
                        ctx.stroke();
                        ctx.restore();
                    }
                }
            };

            active.forEach(function(k) {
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

                var workingPoints = self.getGranularPoints(self.loadedDataPoints, k);
                var allNullableValues = workingPoints.map(function(d) {
                    return (d[k] !== undefined && d[k] !== null && !isNaN(d[k])) ? Number(d[k]) : null;
                });
                var validRawValues = allNullableValues.filter(function(v) { return v !== null; });

                var maxEl = document.getElementById('badgeMax_' + k);
                var minEl = document.getElementById('badgeMin_' + k);
                var avgEl = document.getElementById('badgeAvg_' + k);
                if (validRawValues.length > 0) {
                    var maxVal = Math.max.apply(null, validRawValues);
                    var minVal = Math.min.apply(null, validRawValues);
                    var sumVal = validRawValues.reduce(function(a, b) { return a + b; }, 0);
                    if (maxEl) maxEl.textContent = self.formatNumber(maxVal);
                    if (minEl) minEl.textContent = self.formatNumber(minVal);
                    if (avgEl) avgEl.textContent = self.formatNumber(sumVal / validRawValues.length);
                } else {
                    if (maxEl) maxEl.textContent = '--';
                    if (minEl) minEl.textContent = '--';
                    if (avgEl) avgEl.textContent = '--';
                }

                var smoothingMode = self.sanitizeSmoothing ? self.sanitizeSmoothing(self.currentSmoothing) : 'off';
                var seriesValues = (smoothingMode !== 'off' && self.smoothSensorValues) ? self.smoothSensorValues(allNullableValues) : allNullableValues;
                var validSeriesValues = (smoothingMode !== 'off') ? seriesValues.filter(function(v) { return v !== null; }) : validRawValues;

                var labels, plotValues, finalRenderedPoints;
                if (workingPoints.length > 1000) {
                    var structuredData = workingPoints.map(function(d, idx) {
                        return { x: idx, y: seriesValues[idx], rawTime: d.time, epoch: d.epoch };
                    });
                    var decimated = self.lttbDownsample(structuredData, 1000);
                    labels = decimated.map(function(d) { return d.rawTime || ''; });
                    plotValues = decimated.map(function(d) { return d.y; });
                    finalRenderedPoints = decimated;
                } else {
                    labels = workingPoints.map(function(d) { return d.time || ''; });
                    plotValues = seriesValues;
                    finalRenderedPoints = workingPoints;
                }

                var yAxisConfig = self.computeYAxisConfig(k, validSeriesValues.length > 0 ? validSeriesValues : validRawValues, gridColor, tickColor);

                var isDense = plotValues.length > 150;
                var lineTension = (smoothingMode === 'high') ? 0.35 : ((smoothingMode === 'medium') ? 0.3 : ((smoothingMode === 'light') ? 0.25 : (isDense ? 0 : 0.2)));
                var cubicMode = (smoothingMode !== 'off') ? 'monotone' : 'default';
                var existingChart = self.chartInstances[k];

                if (existingChart) {
                    existingChart.data.labels = labels;
                    existingChart.data.datasets[0].label = rawDisplayLabel;
                    existingChart.data.datasets[0].data = plotValues;
                    existingChart.data.datasets[0].borderColor = meta.color;
                    existingChart.data.datasets[0].backgroundColor = meta.bg;
                    existingChart.data.datasets[0].tension = lineTension;
                    existingChart.data.datasets[0].cubicInterpolationMode = cubicMode;
                    existingChart.data.datasets[0].pointRadius = isDense ? 0 : 3;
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
                    if (colsChanged) {
                        try { existingChart.resize(); } catch (eRs) {}
                    }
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
                                    var lbl = displayTitles ? (context.dataset.label || '') : '';
                                    if (lbl) lbl += ': ';
                                    if (context.parsed.y !== null && context.parsed.y !== undefined) {
                                        lbl += self.formatNumber(context.parsed.y) + unitStr;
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
                                tension: lineTension,
                                cubicInterpolationMode: cubicMode,
                                pointRadius: isDense ? 0 : 3,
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

                    canvas.addEventListener('mouseleave', function() {
                        self.clearSyncScrub(null);
                    });

                    self.chartInstances[k] = newChart;
                }
            });
        },
        """
    }
}

String generateStandaloneHtml(Map savedConfigMap = null) {
    ensureToken()
    String childToken = (state.accessToken ?: params?.access_token ?: "") as String
    String apiFilePath = "/apps/api/${app.id}/api/file?access_token=${childToken}"
    String apiLivePath = "/apps/api/${app.id}/api/live?access_token=${childToken}"
    Map boot = parent.getSubAppBootstrapData(app.id as Long, savedConfigMap) ?: [:]
    Map metricOptions = (boot.metricOptions instanceof Map) ? (Map) boot.metricOptions : [:]
    Map metricUnits = (boot.metricUnits instanceof Map) ? (Map) boot.metricUnits : [:]
    List fileList = (boot.fileList instanceof List) ? (List) boot.fileList : []
    List availableDates = (boot.availableDates instanceof List) ? (List) boot.availableDates : []
    Map liveMetrics = (boot.liveMetrics instanceof Map) ? (Map) boot.liveMetrics : [:]
    List pendingLines = (boot.pendingLines instanceof List) ? (List) boot.pendingLines : []
    Boolean collectionDisabled = (boot.collectionDisabled == true)
    Boolean includeZoom = (savedConfigMap?.zoom?.toString() == "true" || params?.zoom?.toString() == "true")

    String liveMetricsJson = safeInlineJson(liveMetrics)
    String metricOptionsJson = safeInlineJson(metricOptions)
    String metricUnitsJson = safeInlineJson(metricUnits)
    String availableDatesJson = safeInlineJson(availableDates)
    String fileListJson = safeInlineJson(fileList)
    String pendingLinesJson = safeInlineJson(pendingLines)
    String savedConfigJson = safeInlineJson(savedConfigMap ?: [:])

    StringBuilder sb = new StringBuilder()
    sb.append("""
        <!DOCTYPE html>
        <html lang="en">
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta name="referrer" content="same-origin">
            <title>Hubitat Sensor Graph</title>
            <link rel="stylesheet" href="/ui2/themes/mdc-light-indigo/theme.css">
            <link rel="stylesheet" href="/ui2/css/primevue.min.css">
            <link rel="stylesheet" href="/ui2/css/primevue-overrides.min.css">
            <link rel="stylesheet" href="/ui2/css/primeicons.min.css">
            <link rel="stylesheet" href="/ui2/css/primeflex.min.css">
            <link rel="stylesheet" href="/ui2/css/fontawesome.min.css">
            <link rel="stylesheet" href="/ui2/css/fontawesome-regular.min.css">
            ${boot.headLinks ?: ""}
            ${getSharedChartPreloadLinks(includeZoom)}
            <style class="rc-theme-style">
    """)
    sb.append(boot.cssBlock ?: "")
    sb.append("\n")
    sb.append(getSubAppCssBlock())
    sb.append("""
                body { background-color: var(--surface-ground, #f4f6f9); color: var(--text-color, #212529); padding: 15px; margin: 0; font-family: var(--font-family, Roboto, system-ui, -apple-system, sans-serif); transition: background-color 0.2s ease, color 0.2s ease; }
                .chart-card { background: var(--surface-card, #ffffff); border-radius: 0.5rem; padding: 15px; border: 1px solid var(--surface-border, #dee2e6); min-width: 0; box-sizing: border-box; }
            </style>
        </head>
        <body>
            <div class="w-full p-0" id="chartsContainer"></div>
            <script>
            (function() {
    """)
    sb.append(boot.jsPrelude ?: "")
    sb.append("\n")
    sb.append(getSubAppJsPrelude())
    sb.append("""
                var StandaloneApp = {
                    apiFilePath: '${apiFilePath}',
                    apiLivePath: '${apiLivePath}',
                    metricOptions: ${metricOptionsJson},
                    metricUnits: ${metricUnitsJson},
                    availableDates: ${availableDatesJson},
                    liveMetrics: ${liveMetricsJson},
                    fileList: ${fileListJson},
                    pendingLines: ${pendingLinesJson},
                    savedConfig: ${savedConfigJson},
                    collectionDisabled: ${collectionDisabled},
                    chartInstances: {},
                    loadedDataPoints: [],
                    metricColors: {},
                    metricCustomLabels: {},
                    enableZoomPan: false,
                    enableSyncScrub: true,
                    init: function() {
                        var allK = Object.keys(this.metricOptions || {});
                        var defStr = allK.slice(0, Math.min(2, allK.length)).join(',');
                        this.applyEndpointConfigOrParams(defStr);
                        this.applyThemeAttribute(this.currentTheme);
                        this.loadSelectedDateFiles();
                        this.startLivePolling();
                        this.setupVisibilityListener();
                    },
    """)
    sb.append(boot.dataAndLiveJs ?: "")
    sb.append("\n")
    sb.append(getSharedChartEndpointConfigJs())
    sb.append("\n")
    sb.append(getDashboardChartJs(true))
    sb.append("""};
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
            })();
            </script>
        </body>
        </html>
    """)
    return sb.toString()
}

String generateSvgHtml(Map savedConfigMap = null) {
    ensureToken()
    String childToken = (state.accessToken ?: params?.access_token ?: "") as String
    String apiFilePath = "/apps/api/${app.id}/api/file?access_token=${childToken}"
    String apiLivePath = "/apps/api/${app.id}/api/live?access_token=${childToken}"
    Map boot = parent.getSubAppBootstrapData(app.id as Long, savedConfigMap) ?: [:]
    Map metricOptions = (boot.metricOptions instanceof Map) ? (Map) boot.metricOptions : [:]
    Map metricUnits = (boot.metricUnits instanceof Map) ? (Map) boot.metricUnits : [:]
    List fileList = (boot.fileList instanceof List) ? (List) boot.fileList : []
    List availableDates = (boot.availableDates instanceof List) ? (List) boot.availableDates : []
    Map liveMetrics = (boot.liveMetrics instanceof Map) ? (Map) boot.liveMetrics : [:]
    List pendingLines = (boot.pendingLines instanceof List) ? (List) boot.pendingLines : []
    Boolean collectionDisabled = (boot.collectionDisabled == true)

    String liveMetricsJson = safeInlineJson(liveMetrics)
    String metricOptionsJson = safeInlineJson(metricOptions)
    String metricUnitsJson = safeInlineJson(metricUnits)
    String availableDatesJson = safeInlineJson(availableDates)
    String fileListJson = safeInlineJson(fileList)
    String pendingLinesJson = safeInlineJson(pendingLines)
    String savedConfigJson = safeInlineJson(savedConfigMap ?: [:])

    StringBuilder sb = new StringBuilder()
    sb.append("""
        <!DOCTYPE html>
        <html lang="en">
        <head>
            <meta charset="utf-8">
            <meta name="referrer" content="same-origin">
            <title>Hubitat Sensor SVG Export</title>
            <link rel="preconnect" href="https://cdn.jsdelivr.net" crossorigin>
            ${getSharedChartPreloadLinks(false)}
            <style>
                body, html { margin: 0; padding: 0; width: 100%; height: 100%; overflow: auto; background: transparent; font-family: system-ui, -apple-system, sans-serif; }
                #svgOutputContainer { width: 100%; min-height: 100%; display: flex; align-items: flex-start; justify-content: center; }
                #svgOutputContainer svg { width: 100%; height: auto; display: block; }
                #exportCanvasHost { position: fixed; left: -10000px; top: 0; pointer-events: none; opacity: 0; }
            </style>
        </head>
        <body>
            <div id="svgOutputContainer"></div>
            <div id="exportCanvasHost"></div>
            <script>
            (function() {
    """)
    sb.append(boot.jsPrelude ?: "")
    sb.append("\n")
    sb.append(getSubAppJsPrelude())
    sb.append("""
                var SvgExportApp = {
                    apiFilePath: '${apiFilePath}',
                    apiLivePath: '${apiLivePath}',
                    metricOptions: ${metricOptionsJson},
                    metricUnits: ${metricUnitsJson},
                    availableDates: ${availableDatesJson},
                    liveMetrics: ${liveMetricsJson},
                    fileList: ${fileListJson},
                    pendingLines: ${pendingLinesJson},
                    savedConfig: ${savedConfigJson},
                    collectionDisabled: ${collectionDisabled},
                    loadedDataPoints: [],
                    metricColors: {},
                    metricCustomLabels: {},
                    init: function() {
                        var allK = Object.keys(this.metricOptions || {});
                        var defStr = allK.length > 0 ? allK[0] : '';
                        this.applyEndpointConfigOrParams(defStr);
                        this.applyThemeAttribute(this.currentTheme);
                        this.loadSelectedDateFiles();
                        this.startLivePolling();
                        this.setupVisibilityListener();
                    },
    """)
    sb.append(boot.dataAndLiveJs ?: "")
    sb.append("\n")
    sb.append(getSharedChartEndpointConfigJs())
    sb.append("\n")
    sb.append(getDashboardChartJs(true))
    sb.append("""
                    renderAllCharts: function() {
                        var self = this;
                        if (!window._rcChartLibsReady || typeof Chart === 'undefined' || self._isLoadingFiles) {
                            return;
                        }
                        var container = document.getElementById('svgOutputContainer');
                        var host = document.getElementById('exportCanvasHost');
                        if (!container || !host) return;

                        var fallbackAll = Object.keys(self.metricOptions || {});
                        var active = (self.activeMetrics && self.activeMetrics.length > 0) ? self.activeMetrics : (fallbackAll.length > 0 ? [fallbackAll[0]] : []);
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
                        var isGrid = (colsCount > 1);
                        var rowsCount = Math.ceil(active.length / colsCount);

                        var cardW = (colsCount === 1) ? 800 : ((colsCount === 2) ? 580 : 480);
                        var cardH = 400;
                        var parsedH = parseInt(self.customHeight, 10);
                        if (!isNaN(parsedH) && parsedH >= 140) {
                            cardH = parsedH;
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

                            var workingPoints = self.getGranularPoints(self.loadedDataPoints, k);
                            var allNullableValues = workingPoints.map(function(d) {
                                return (d[k] !== undefined && d[k] !== null && !isNaN(d[k])) ? Number(d[k]) : null;
                            });
                            var validRawValues = allNullableValues.filter(function(v) { return v !== null; });

                            var statsSubtitle = '';
                            if (displayBadges && validRawValues.length > 0) {
                                var maxVal = Math.max.apply(null, validRawValues);
                                var minVal = Math.min.apply(null, validRawValues);
                                var sumVal = validRawValues.reduce(function(a, b) { return a + b; }, 0);
                                var avgVal = sumVal / validRawValues.length;
                                statsSubtitle = 'Max: ' + self.formatNumber(maxVal) + '   |   Min: ' + self.formatNumber(minVal) + '   |   Avg: ' + self.formatNumber(avgVal);
                            }

                            var smoothingMode = self.sanitizeSmoothing ? self.sanitizeSmoothing(self.currentSmoothing) : 'off';
                            var seriesValues = (smoothingMode !== 'off' && self.smoothSensorValues) ? self.smoothSensorValues(allNullableValues) : allNullableValues;
                            var validSeriesValues = (smoothingMode !== 'off') ? seriesValues.filter(function(v) { return v !== null; }) : validRawValues;

                            var labels, plotValues, finalRenderedPoints;
                            if (workingPoints.length > 1000) {
                                var structuredData = workingPoints.map(function(d, pIdx) {
                                    return { x: pIdx, y: seriesValues[pIdx], rawTime: d.time, epoch: d.epoch };
                                });
                                var decimated = self.lttbDownsample(structuredData, 1000);
                                labels = decimated.map(function(d) { return d.rawTime || ''; });
                                plotValues = decimated.map(function(d) { return d.y; });
                                finalRenderedPoints = decimated;
                            } else {
                                labels = workingPoints.map(function(d) { return d.time || ''; });
                                plotValues = seriesValues;
                                finalRenderedPoints = workingPoints;
                            }

                            var yAxisConfig = self.computeYAxisConfig(k, validSeriesValues.length > 0 ? validSeriesValues : validRawValues, gridColor, tickColor);
                            var isDense = plotValues.length > 150;
                            var lineTension = (smoothingMode === 'high') ? 0.35 : ((smoothingMode === 'medium') ? 0.3 : ((smoothingMode === 'light') ? 0.25 : (isDense ? 0 : 0.2)));
                            var cubicMode = (smoothingMode !== 'off') ? 'monotone' : 'default';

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
                                        tension: lineTension,
                                        cubicInterpolationMode: cubicMode,
                                        pointRadius: isDense ? 0 : 3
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
                };
                window.DashboardApp = SvgExportApp;
                SvgExportApp.init();
                loadScriptChain([
                    'https://cdn.jsdelivr.net/npm/chart.js@4.4.3/dist/chart.umd.min.js'
                ], function() {
                    SvgExportApp.renderAllCharts();
                });
            })();
            </script>
        </body>
        </html>
    """)
    return sb.toString()
}