import groovy.transform.Field
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@Field static ConcurrentHashMap<String, Map> MEMORY_CACHE = new ConcurrentHashMap<String, Map>()
@Field static ConcurrentHashMap<String, List<String>> WRITE_BUFFER = new ConcurrentHashMap<String, List<String>>()
@Field static ConcurrentHashMap<String, Map> HYBRID_EVENT_WINDOW = new ConcurrentHashMap<String, Map>()
@Field static final Pattern METRIC_FILE_PATTERN = ~/^rc_sensor_metrics_(\d{4}-\d{2}-\d{2})\.json(?:\.gz)?$/
@Field static final Pattern SAFE_FILE_NAME_PATTERN = ~/^[a-zA-Z0-9_\-\.]+\.(json|csv)(?:\.gz)?$/
@Field static final Pattern SENSOR_KEY_PATTERN = ~/^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+$/
@Field static final Pattern LEADING_NUMBER_PATTERN = ~/^\s*(-?\d+(?:\.\d+)?)/
@Field static final List<Map> SENSOR_CAPABILITY_CATALOG = [
    [input: "airQualitySensors",  cap: "capability.airQuality",                  attr: "airQualityIndex",  icon: "fa-wind",                   title: "Air Quality Sensors",          shortLabel: "Air Quality", defaultUnit: "AQI", decimals: 0],
    [input: "batterySensors",     cap: "capability.battery",                     attr: "battery",          icon: "fa-battery-three-quarters", title: "Battery Level Devices",        shortLabel: "Battery",     defaultUnit: "%",   decimals: 1],
    [input: "co2Sensors",         cap: "capability.carbonDioxideMeasurement",    attr: "carbonDioxide",    icon: "fa-cloud",                  title: "Carbon Dioxide (CO₂) Sensors", shortLabel: "CO₂",         defaultUnit: "ppm", decimals: 0],
    [input: "currentSensors",     cap: "capability.currentMeter",                attr: "amperage",         icon: "fa-gauge-high",             title: "Current / Amperage Meters",    shortLabel: "Current",     defaultUnit: "A",   decimals: 2],
    [input: "energySensors",      cap: "capability.energyMeter",                 attr: "energy",           icon: "fa-plug",                   title: "Energy Meters",                shortLabel: "Energy",      defaultUnit: "kWh", decimals: 2],
    [input: "humiditySensors",    cap: "capability.relativeHumidityMeasurement", attr: "humidity",         icon: "fa-droplet",                title: "Humidity Sensors",             shortLabel: "Humidity",    defaultUnit: "%",   decimals: 2],
    [input: "illuminanceSensors", cap: "capability.illuminanceMeasurement",      attr: "illuminance",      icon: "fa-sun",                    title: "Illuminance (Light) Sensors",  shortLabel: "Illuminance", defaultUnit: "lx",  decimals: 1],
    [input: "powerSensors",       cap: "capability.powerMeter",                  attr: "power",            icon: "fa-bolt",                   title: "Power Meters",                 shortLabel: "Power",       defaultUnit: "W",   decimals: 2],
    [input: "pressureSensors",    cap: "capability.pressureMeasurement",         attr: "pressure",         icon: "fa-gauge",                  title: "Pressure Sensors",             shortLabel: "Pressure",    defaultUnit: "hPa", decimals: 2],
    [input: "tempSensors",        cap: "capability.temperatureMeasurement",      attr: "temperature",      icon: "fa-temperature-half",       title: "Temperature Sensors",          shortLabel: "Temperature", defaultUnit: "°C",  decimals: 2],
    [input: "uvSensors",          cap: "capability.ultravioletIndex",            attr: "ultravioletIndex", icon: "fa-sun",                    title: "UV Index Sensors",             shortLabel: "UV Index",    defaultUnit: "UV",  decimals: 1],
    [input: "voltageSensors",     cap: "capability.voltageMeasurement",          attr: "voltage",          icon: "fa-wave-pulse",             title: "Voltage Sensors",              shortLabel: "Voltage",     defaultUnit: "V",   decimals: 2]
]

definition(
    name: "Hub Sensor Graphing",
    namespace: "rcHubSensorGraph",
    author: "Rasmus Christiansen",
    description: "Numeric sensor monitor with Hybrid Event + 1m Collection, Dark/Light Theme Auto-Toggle, resilient Chart.js rendering, native File Manager GZIP rollover, hardened endpoints, PrimeVue styling, and Child Graph View Sub-Apps.",
    category: "Utility",
    iconUrl: "",
    iconX2Url: "",
    oauth: true
)

preferences {
    page(name: "mainPage")
    page(name: "configPage")
}

mappings {
    path("/api/file") { action: [GET: "handleApiGetMetricFile"] }
    path("/api/live") { action: [GET: "handleApiLive"] }
    path("/api/clear") { action: [POST: "handleApiClear"] }
    path("/api/uploadMetricFile") { action: [POST: "handleApiUploadMetricFile"] }
    path("/api/importSensorHistory") { action: [POST: "handleApiImportSensorHistory"] }
    path("/api/views/list") { action: [GET: "handleApiListViews"] }
    path("/api/views/save") { action: [POST: "handleApiSaveView"] }
    path("/api/views/delete") { action: [POST: "handleApiDeleteView"] }
}

void debugLog(String msg) {
    if (settings?.enableDebug == true) {
        log.debug("[Hub Sensor Graphing] ${msg}")
    }
}

Boolean isTokenMatch(String expectedToken, String providedToken) {
    if (!expectedToken || !providedToken) return false
    try {
        byte[] a = expectedToken.getBytes("UTF-8")
        byte[] b = providedToken.getBytes("UTF-8")
        return MessageDigest.isEqual(a, b)
    } catch (Exception e) {
        return false
    }
}

Boolean isConstantTimeTokenValid(String providedToken) {
    return isTokenMatch(state.accessToken as String, providedToken)
}

Boolean isSafeFilename(String fileName) {
    return (fileName != null && (fileName ==~ SAFE_FILE_NAME_PATTERN))
}

Boolean isMetricFilename(String fileName) {
    return (fileName != null && (fileName ==~ METRIC_FILE_PATTERN))
}

Boolean isSensorMetricKey(String key) {
    return (key != null && (key ==~ SENSOR_KEY_PATTERN))
}

void appButtonHandler(String btn) {
    if (btn == "regenerateTokenBtn") {
        try {
            state.accessToken = null
            createAccessToken()
            debugLog("OAuth token revoked and regenerated.")
        } catch (Exception e) {
            log.error("[Hub Sensor Graphing] Failed to regenerate token: ${e.message}")
        }
    }
}

String resolveSensorUnit(def dev, String attr, String fallbackUnit) {
    try {
        String rawUnit = dev?.currentState(attr)?.unit?.toString()?.trim()
        if (attr == "temperature") {
            if (rawUnit == "F" || rawUnit == "°F") return "°F"
            if (rawUnit == "C" || rawUnit == "°C") return "°C"
            String hubScale = (location?.temperatureScale ?: "C").toString().trim().toUpperCase()
            return hubScale == "F" ? "°F" : "°C"
        }
        if (rawUnit && rawUnit != "null") {
            return rawUnit
        }
    } catch (Exception ignored) {}
    return fallbackUnit ?: ""
}

List<Map> buildActiveSensorSpecs() {
    List<Map> specs = new ArrayList<Map>()
    Set<String> seenKeys = new HashSet<String>()
    SENSOR_CAPABILITY_CATALOG.each { Map cat ->
        String inputName = cat.input as String
        String attrName = cat.attr as String
        def devList = (settings != null) ? settings[inputName] : null
        if (devList) {
            Collection devs = (devList instanceof Collection) ? (Collection) devList : [devList]
            List sortedDevs = devs.findAll { it != null && it.id != null }.sort { a, b ->
                String na = (a.displayName ?: a.label ?: a.name ?: "").toString().toLowerCase()
                String nb = (b.displayName ?: b.label ?: b.name ?: "").toString().toLowerCase()
                na <=> nb ?: (a.id.toString() <=> b.id.toString())
            }
            sortedDevs.each { dev ->
                String devId = dev.id.toString()
                String key = "s_${devId}_${attrName}"
                if (!seenKeys.contains(key)) {
                    seenKeys.add(key)
                    String devName = (dev.displayName ?: dev.label ?: dev.name ?: "Device #${devId}").toString().trim()
                    String unit = resolveSensorUnit(dev, attrName, cat.defaultUnit as String)
                    String shortLbl = cat.shortLabel as String
                    String fullLabel = unit ? "${devName} - ${shortLbl} (${unit})" : "${devName} - ${shortLbl}"
                    specs.add([
                        key       : key,
                        dev       : dev,
                        deviceId  : devId,
                        deviceName: devName,
                        attr      : attrName,
                        shortLabel: shortLbl,
                        unit      : unit,
                        decimals  : (cat.decimals != null ? (cat.decimals as Integer) : 2),
                        label     : fullLabel
                    ])
                }
            }
        }
    }
    return specs
}

Map<String, String> buildActiveMetricOptions() {
    Map<String, String> metricOptions = new LinkedHashMap<String, String>()
    buildActiveSensorSpecs().each { Map spec ->
        metricOptions[spec.key as String] = spec.label as String
    }
    return metricOptions
}

Map<String, String> buildActiveMetricUnits() {
    Map<String, String> unitMap = new LinkedHashMap<String, String>()
    buildActiveSensorSpecs().each { Map spec ->
        unitMap[spec.key as String] = (spec.unit ?: "").toString()
    }
    return unitMap
}

Integer countUniqueSelectedDevices() {
    Set<String> devIds = new HashSet<String>()
    buildActiveSensorSpecs().each { Map spec ->
        if (spec.deviceId) devIds.add(spec.deviceId.toString())
    }
    return devIds.size()
}

String getCachedStaticString(String cacheKey, Closure<String> generator) {
    String versionedKey = "${cacheKey}_s16"
    Map cached = MEMORY_CACHE.get(versionedKey)
    if (cached?.data instanceof String) {
        return (String) cached.data
    }
    String raw = generator.call() ?: ""
    String compacted = raw.readLines().collect { it.trim() }.findAll { it }.join("\n")
    MEMORY_CACHE.put(versionedKey, [time: now(), data: compacted])
    return compacted
}

Map getChildViewsSummaryMap(Boolean forceRefresh = false) {
    if (!forceRefresh) {
        Map cached = MEMORY_CACHE.get("childViewsSummary")
        if (cached?.data instanceof Map) {
            return (Map) cached.data
        }
        if (state.childViewsSummary instanceof Map) {
            Map restored = new LinkedHashMap(state.childViewsSummary as Map)
            MEMORY_CACHE.put("childViewsSummary", [time: now(), data: restored])
            return restored
        }
    }
    Map result = [:]
    try {
        getChildApps()?.each { child ->
            Map cfg = child.getEffectiveConfig() ?: [:]
            Map entry = new LinkedHashMap(cfg)
            entry.id = child.id
            entry.label = child.label ?: "Graph View #${child.id}"
            result[child.id.toString()] = entry
        }
        state.childViewsSummary = result
        MEMORY_CACHE.put("childViewsSummary", [time: now(), data: result])
    } catch (Exception e) {
        debugLog("getChildViewsSummaryMap error: ${e.message}")
    }
    return result
}

void updateCachedChildViewEntry(Long childId, Map cfg) {
    if (childId == null || cfg == null) return
    String idStr = childId.toString()
    Map summary = new LinkedHashMap(getChildViewsSummaryMap(false) ?: [:])
    Map entry = new LinkedHashMap(cfg)
    entry.id = childId
    entry.label = (cfg.label ?: "Graph View #${childId}").toString()
    if (summary[idStr] == entry) {
        return
    }
    summary[idStr] = entry
    state.childViewsSummary = summary
    MEMORY_CACHE.put("childViewsSummary", [time: now(), data: summary])
}

void removeCachedChildViewEntry(Long childId) {
    if (childId == null) return
    Map summary = new LinkedHashMap(getChildViewsSummaryMap(false) ?: [:])
    summary.remove(childId.toString())
    state.childViewsSummary = summary
    MEMORY_CACHE.put("childViewsSummary", [time: now(), data: summary])
}

Map reconcileChildViewsSummary() {
    Map cachedMap = new LinkedHashMap(getChildViewsSummaryMap(false) ?: [:])
    Map reconciled = new LinkedHashMap()
    Boolean changed = false
    try {
        List children = getChildApps() ?: []
        Set<String> liveIds = new HashSet<String>()
        children.each { child ->
            if (child?.id != null) {
                String idStr = child.id.toString()
                liveIds.add(idStr)
                Map existing = (cachedMap[idStr] instanceof Map) ? new LinkedHashMap(cachedMap[idStr] as Map) : null
                if (existing != null) {
                    String liveLabel = child.label ?: (existing.label ?: "Graph View #${child.id}").toString()
                    if (existing.label != liveLabel) {
                        existing.label = liveLabel
                        changed = true
                    }
                    existing.id = child.id
                    reconciled[idStr] = existing
                } else {
                    Map cfg = child.getEffectiveConfig() ?: [:]
                    Map entry = new LinkedHashMap(cfg)
                    entry.id = child.id
                    entry.label = child.label ?: "Graph View #${child.id}"
                    reconciled[idStr] = entry
                    changed = true
                }
            }
        }
        if (cachedMap.size() != reconciled.size() || !cachedMap.keySet().equals(liveIds)) {
            changed = true
        }
        if (changed) {
            state.childViewsSummary = reconciled
            MEMORY_CACHE.put("childViewsSummary", [time: now(), data: reconciled])
        }
        return reconciled
    } catch (Exception e) {
        debugLog("reconcileChildViewsSummary error: ${e.message}")
        return cachedMap
    }
}

String getCombinedParentCssBlock() {
    return getCachedStaticString("combinedParentCssBlock") {
        getSharedCssBlock() + "\n" + getParentAppCssBlock()
    }
}

Map getSubAppBootstrapData(Long childId = null, Map cfg = null) {
    if (childId != null && cfg != null) {
        updateCachedChildViewEntry(childId, cfg)
    }
    List<String> fileList = getActualHubFiles()
    return [
        parentId          : app.id.toString(),
        metricOptions     : buildActiveMetricOptions(),
        metricUnits       : buildActiveMetricUnits(),
        fileList          : fileList,
        availableDates    : getStoredDates(false, fileList),
        liveMetrics       : fetchCurrentMetricValues(),
        pendingLines      : getBufferedLinesForToday(),
        collectionDisabled: isAppDisabled(),
        headLinks         : getSharedBootstrapHeadLinks(),
        cssBlock          : getCombinedParentCssBlock(),
        jsPrelude         : getSharedJsPrelude(),
        dataAndLiveJs     : getSharedDataAndLiveJs()
    ]
}

Map mainPage(Map params = null) {
    debugLog("mainPage loaded with params: ${params}")
    Boolean oauthActive = true
    if (!state.accessToken) {
        try {
            createAccessToken()
            debugLog("OAuth access token generated successfully.")
        } catch (Exception e) {
            oauthActive = false
            debugLog("Failed to generate OAuth token: ${e.message}")
        }
    }

    List<String> fileList = []
    try {
        fileList = getActualHubFiles()
    } catch (Exception e) {
        debugLog("mainPage: getActualHubFiles error: ${e.message}")
    }

    List<String> availableDates = []
    try {
        availableDates = getStoredDates(false, fileList)
    } catch (Exception e) {
        debugLog("mainPage: getStoredDates error: ${e.message}")
    }

    Map liveMetrics = [lastRead: "--"]
    try {
        liveMetrics = fetchCurrentMetricValues()
    } catch (Exception e) {
        debugLog("mainPage: fetchCurrentMetricValues error: ${e.message}")
    }

    Map<String, String> metricOptions = buildActiveMetricOptions()
    if (state.nextViewId != null) {
        String currentSubSig = "${!isAppDisabled()}::${metricOptions.keySet().join(',')}"
        if (state.lastSubscribedSig != currentSubSig) {
            try {
                unsubscribe()
                subscribe(location, "systemStart", "handleSystemStart")
                if (!isAppDisabled()) {
                    subscribeSensorDevices()
                }
                state.lastSubscribedSig = currentSubSig
            } catch (Exception eSub) {
                debugLog("mainPage subscription sync error: ${eSub.message}")
            }
        }
    }
    Map savedViews = getChildViewsSummaryMap(false) ?: [:]

    dynamicPage(name: "mainPage", title: "", install: true, uninstall: true) {
        if (!oauthActive) {
            section {
                paragraph """
                    <div class="surface-card border-1 surface-border border-round-lg p-3 mb-3 flex align-items-center gap-3">
                        <span class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-warning" aria-hidden="true"><i class="fa-regular fa-triangle-exclamation text-xl"></i></span>
                        <div class="text-sm line-height-3"><strong>OAuth Setup Required:</strong> To enable the standalone fullscreen and SVG views, go to <em>Developer Tools &rarr; Apps Code</em>, open this app, click the <strong>OAuth</strong> button in the top toolbar, and click <strong>Update</strong>.</div>
                    </div>
                """
            }
        }

        if (settings?.enableCollection == false || isAppDisabled()) {
            section {
                paragraph """
                    <div class="surface-card border-1 surface-border border-round-lg p-3 mb-3 flex align-items-center gap-3">
                        <span class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-warning" aria-hidden="true"><i class="fa-regular fa-circle-pause text-xl"></i></span>
                        <div class="text-sm line-height-3"><strong>Data Collection Paused:</strong> Sensor logging is currently disabled. Historical data remains viewable below.</div>
                    </div>
                """
            }
        }

        section {
            paragraph renderAppHeaderOverview() + renderTopCollectionProxyCard(metricOptions, availableDates, liveMetrics, fileList, savedViews)

            href name: "toConfigPage",
                 title: "Sensor Collection",
                 page: "configPage",
                 description: ""

            paragraph renderBottomAccordionsHtml(metricOptions, availableDates, liveMetrics, fileList, savedViews)
        }
    }
}

String renderAppHeaderOverview() {
    return getCachedStaticString("appHeaderOverviewHtml") {
        """
        ${getSharedBootstrapHeadLinks()}
        <style class="rc-theme-style">${getCombinedParentCssBlock()}</style>
        <div class="reliability-center w-full">
            <div class="rc-hub-topbar flex justify-content-end align-items-center mb-3">
                <div class="rc-hub-topbar-actions flex flex-wrap gap-2">
                    <span class="p-button p-component p-button-icon-only p-button-rounded p-button-text home-page-icon-button flex-shrink-0 rc-help-trigger rc-topbar-help-trigger" tabindex="0" aria-label="Overview &amp; Quick Guide" data-pc-name="button" data-pc-section="root">
                        <span class="p-button-icon fa-regular fa-circle-question" data-pc-section="icon"></span>
                        <span class="p-button-label" data-pc-section="label">&nbsp;</span>
                        <span class="rc-help-popup rc-topbar-help-popup surface-card border-1 surface-border border-round-lg p-3">
                            <span class="block font-semibold text-base text-900 mb-2">Overview &amp; Quick Guide</span>
                            <span class="block text-sm text-600 line-height-3 mb-2">Monitor, record, and visualize temperature, humidity, illuminance, power, energy, battery, and other numeric sensors directly on your Hubitat hub.</span>
                            <ol class="mt-2 pt-2 pl-4 mb-0 text-sm text-900 line-height-3 border-top-1 surface-border">
                                <li class="mb-1"><strong>Configure Sensor Collection:</strong> Click the <strong>Sensors tracked</strong> card below (or the gear icon) to select which numeric sensors to log and configure retention.</li>
                                <li class="mb-1"><strong>Create &amp; Manage Graph Sub-Apps:</strong> In <strong>Sub App Management</strong>, enter a name and click <strong>Save</strong> or <strong>Save and Open new Sub App</strong>. Click <strong>Open</strong> on any Sub-App to customize graphs and copy Fullscreen or SVG URLs.</li>
                                <li class="mb-1"><strong>Monitor Live Values:</strong> Expand <strong>Live Values</strong> to inspect real-time readings across all selected sensors.</li>
                                <li><strong>Manage &amp; Export Data:</strong> Expand <strong>File Management</strong> to backfill Hubitat sensor history, export data to JSON/CSV, import backups, or reset storage.</li>
                            </ol>
                        </span>
                    </span>
                    <a href="/hub/fileManager" target="_blank" class="p-button p-component p-button-icon-only p-button-rounded p-button-text home-page-icon-button flex-shrink-0" title="Open Hubitat File Manager" aria-label="Open Hubitat File Manager" data-pc-name="button" data-pc-section="root">
                        <span class="p-button-icon fa-regular fa-folder-open" data-pc-section="icon"></span>
                        <span class="p-button-label" data-pc-section="label">&nbsp;</span>
                    </a>
                    <button type="button" id="topGearConfigBtn" class="p-button p-component p-button-icon-only p-button-rounded p-button-text home-page-icon-button flex-shrink-0" title="Sensor Collection Settings" aria-label="Sensor Collection Settings" data-pc-name="button" data-pc-section="root">
                        <span class="p-button-icon fa-regular fa-gear" data-pc-section="icon"></span>
                        <span class="p-button-label" data-pc-section="label">&nbsp;</span>
                    </button>
                </div>
            </div>
        </div>
        """
    }
}

String renderTopCollectionProxyCard(Map<String, String> metricOptions = [:], List<String> availableDates = [], Map liveMetrics = [:], List<String> fileList = [], Map savedViews = null) {
    Boolean paused = (settings?.enableCollection == false || isAppDisabled())
    Integer metricCount = metricOptions ? metricOptions.size() : 0
    Integer deviceCount = countUniqueSelectedDevices()
    Map viewsMap = (savedViews != null) ? savedViews : (getChildViewsSummaryMap(false) ?: [:])
    Integer subAppCount = viewsMap.size()
    Integer daysCount = availableDates ? availableDates.size() : 0
    Integer filesCount = fileList ? (fileList.count { isMetricFilename(it) } as Integer) : 0
    String pollStr = "Hybrid (Events + 1m)"
    String retStr = (settings?.retentionDays != null ? settings.retentionDays : 365).toString()
    String lastReadStr = (liveMetrics?.lastRead ?: "--").toString()
    String collIconCircle = paused ? "flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-warning" : "flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem reliability-healthy-icon"
    String collIconGlyph = paused ? "fa-circle-pause" : "fa-circle-check"
    String collTitle = paused ? "Collection paused" : "Sensors tracked"

    return """
        <div class="reliability-center w-full">
            <div class="grid mb-1">
                <div class="col-12 md:col-4">
                    <section id="dataCollectionProxyCard" class="surface-card border-1 surface-border border-round-lg p-3 h-full flex align-items-center gap-3 cursor-pointer" title="Click to open Sensor Collection settings">
                        <span class="${collIconCircle}" aria-hidden="true">
                            <i class="fa-regular ${collIconGlyph} text-xl"></i>
                        </span>
                        <div class="flex-1 min-w-0">
                            <div class="text-2xl font-semibold">${metricCount}</div>
                            <div class="font-medium">${collTitle}</div>
                            <div class="text-sm text-600 mt-1">${deviceCount} device${deviceCount == 1 ? '' : 's'} &middot; Click to configure</div>
                        </div>
                        <span class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0">
                            <span class="p-button-icon p-button-icon-left fa-regular fa-sliders-up"></span>
                            <span class="p-button-label">Configure</span>
                        </span>
                    </section>
                </div>
                <div class="col-12 md:col-4">
                    <section class="surface-card border-1 surface-border border-round-lg p-3 h-full flex align-items-center gap-3">
                        <span class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-warning" aria-hidden="true">
                            <i class="fa-regular fa-chart-line text-xl"></i>
                        </span>
                        <div>
                            <div id="kpiSubAppCount" class="text-2xl font-semibold">${subAppCount}</div>
                            <div class="font-medium">Graph Sub-Apps</div>
                            <div class="text-sm text-600 mt-1">Configured views &amp; dashboard URLs</div>
                        </div>
                    </section>
                </div>
                <div class="col-12 md:col-4">
                    <section class="surface-card border-1 surface-border border-round-lg p-3 h-full flex align-items-center gap-3">
                        <span class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem reliability-healthy-icon" aria-hidden="true">
                            <i class="fa-regular fa-circle-check text-xl"></i>
                        </span>
                        <div>
                            <div class="text-2xl font-semibold">${daysCount}</div>
                            <div class="font-medium">Days recorded</div>
                            <div class="text-sm text-600 mt-1">${filesCount} sensor log file${filesCount == 1 ? '' : 's'} stored on hub</div>
                        </div>
                    </section>
                </div>
            </div>
            <div class="flex flex-wrap align-items-center gap-2 text-sm text-600 mb-3" role="status">
                <span>${metricCount} sensor stream${metricCount == 1 ? '' : 's'} across ${deviceCount} device${deviceCount == 1 ? '' : 's'}</span>
                <span aria-hidden="true">&middot;</span>
                <span>Last read <span id="headerLastReadVal">${lastReadStr}</span></span>
                <span aria-hidden="true">&middot;</span>
                <span>Mode ${pollStr}</span>
                <span aria-hidden="true">&middot;</span>
                <span>Retention ${retStr} days; daily auto-compression enabled</span>
            </div>
        </div>
    """
}

Map configPage(Map params = null) {
    debugLog("configPage opened.")
    dynamicPage(name: "configPage", title: "", nextPage: "mainPage", nextText: "Done") {
        section {
            paragraph """<div class="rc-header-card native-config-hidden" style="display:none!important;">${renderConfigPageBootstrapStyles()}</div>"""
        }

        section("Collection and Retention") {
            input "enableCollection", "bool",
                title: "Enable Data Collection",
                defaultValue: true,
                width: 12

            paragraph """
                <div class="flex flex-column gap-1" style="margin-bottom: 0.85rem;">
                    <label for="pollIntervalReadOnly" class="rc-poll-interval-label font-bold pl-2 flex align-items-center mb-1">
                        <span>Collection Mode</span>
                        <span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Hybrid mode listens to live sensor events in RAM to preserve sub-minute spikes and writes aligned 1-minute snapshots (buffered in memory, flushed every 5 minutes, and GZIP-compressed nightly).</span></span>
                    </label>
                    <input type="text" id="pollIntervalReadOnly" class="p-inputtext p-component p-disabled w-full border-round-3xl" value="Hybrid (Live Events + 1-Minute Grid)" disabled readonly aria-label="Collection Mode" data-pc-name="inputtext" data-pc-section="root">
                </div>
            """

            input "retentionDays", "number",
                title: "Data Retention (Days: 1 to 3650)" + renderInlineRetentionValidation(),
                range: "1..3650",
                defaultValue: 365,
                required: false,
                width: 12
        }

        section("Sensors to Collect") {
            paragraph """<div id="rcModernSensorSelector"></div>"""
            SENSOR_CAPABILITY_CATALOG.each { Map cat ->
                input(
                    name: cat.input as String,
                    type: cat.cap as String,
                    title: cat.title as String,
                    multiple: true,
                    required: false,
                    hideWhenEmpty: true,
                    width: 12
                )
            }
        }

        section("Security & OAuth Token") {
            paragraph """
                <div class="flex align-items-center justify-content-between gap-3 flex-wrap">
                    <div class="text-sm text-600 line-height-3 mb-0" style="flex:1 1 240px;">
                        <span>Regenerate OAuth token if existing endpoints are compromised. All active embed URLs will stop functioning until updated.</span>
                    </div>
                    <div class="mgmt-btn-group">
                        <button type="button" id="proxyRegenerateOAuthBtn" class="p-button p-component reliability-action-button p-button-rounded p-button-danger px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-key"></span><span class="p-button-label">Regenerate OAuth Token</span></button>
                    </div>
                </div>
            """
            input "regenerateTokenBtn", "button", title: "Regenerate OAuth Token", width: 12
        }

        section("Logging") {
            input "enableDebug", "bool",
                title: "Enable Debug Logging",
                defaultValue: false,
                width: 12
        }
    }
}

String renderConfigPageBootstrapStyles() {
    String appIdStr = app?.id ? app.id.toString() : "0"
    Map<String, List<String>> selectedIdsByInput = new LinkedHashMap<String, List<String>>()
    List<Map> catalogMeta = SENSOR_CAPABILITY_CATALOG.collect { Map cat ->
        String inputName = cat.input as String
        def devList = (settings != null) ? settings[inputName] : null
        List<String> selIds = new ArrayList<String>()
        if (devList) {
            Collection devs = (devList instanceof Collection) ? (Collection) devList : [devList]
            devs.each { d ->
                if (d != null && d.id != null) {
                    selIds.add(d.id.toString())
                }
            }
        }
        selectedIdsByInput[inputName] = selIds
        [
            input     : inputName,
            cap       : (cat.cap as String),
            title     : (cat.title as String),
            shortLabel: (cat.shortLabel as String),
            icon      : ((cat.icon ?: "fa-chart-line") as String)
        ]
    }
    String catalogJson = groovy.json.JsonOutput.toJson(catalogMeta).replace("</script>", "<\\/script>")
    String selectedJson = groovy.json.JsonOutput.toJson(selectedIdsByInput).replace("</script>", "<\\/script>")
    String cachedBody = getCachedStaticString("configPageBootstrapStyles") {
        """
        <style class="rc-theme-style">
            ${getSharedCssBlock()}
            ${getParentAppCssBlock()}

            .mdl-cell:empty, .mdl-card:empty {
                display: none !important;
                margin: 0 !important;
                padding: 0 !important;
                height: 0 !important;
                border: none !important;
            }

            .rc-header-section-wrapper,
            .mdl-card:has(.rc-config-section-card),
            .mdl-card:has(.rc-header-card),
            .form-horizontal {
                background: transparent !important;
                border: none !important;
                box-shadow: none !important;
                padding: 0 !important;
                margin: 0 !important;
                min-height: unset !important;
                height: auto !important;
                width: 100% !important;
                max-width: 100% !important;
                display: block !important;
                box-sizing: border-box !important;
                overflow: visible !important;
            }

            .rc-config-section-card {
                padding: 1.25rem !important;
                margin: 0 0 1rem 0 !important;
                width: 100% !important;
                max-width: 100% !important;
                box-sizing: border-box !important;
                overflow: visible !important;
                display: block !important;
            }

            .rc-config-section-card h3,
            .rc-config-section-card h4,
            .rc-config-section-card legend,
            .rc-config-section-card .section-title,
            .rc-config-section-card .mdl-card__title-text,
            .rc-config-section-card .collapse-title {
                display: flex !important;
                align-items: center !important;
                gap: 0.5rem !important;
                font-family: var(--font-family) !important;
                font-size: 1.25rem !important;
                font-weight: 700 !important;
                color: var(--text-color) !important;
                margin: 0 0 1rem 0 !important;
                padding: 0 !important;
                border-bottom: none !important;
                text-transform: none !important;
                letter-spacing: normal !important;
                width: 100% !important;
                line-height: 1.4 !important;
            }

            .rc-config-section-card .mdl-cell,
            .rc-config-section-card [class*="mdl-cell--"],
            .rc-config-section-card .col-xs-12, .rc-config-section-card .col-sm-12, .rc-config-section-card .col-md-12, .rc-config-section-card .col-lg-12,
            .rc-config-section-card .col-xs-6, .rc-config-section-card .col-sm-6, .rc-config-section-card .col-md-6, .rc-config-section-card .col-md-4, .rc-config-section-card .col-md-8 {
                margin: 0 0 0.85rem 0 !important;
                padding: 0 !important;
                width: 100% !important;
                max-width: 100% !important;
                flex: 0 0 100% !important;
                min-height: unset !important;
                display: block !important;
                box-sizing: border-box !important;
            }
            .rc-config-section-card .mdl-cell:has(> h3), .rc-config-section-card .mdl-cell:has(> h4), .rc-config-section-card .mdl-cell:has(> legend),
            .rc-config-section-card .mdl-cell:has(> .section-title), .rc-config-section-card .mdl-cell:has(> .mdl-card__title-text), .rc-config-section-card .mdl-cell:has(> .collapse-title),
            .mdl-cell:has(> .rc-header-card) {
                margin: 0 !important;
            }
            .rc-config-section-card .mdl-cell:has(.p-inputswitch):not(:has(#rcModernSensorSelector)) {
                margin: 0 0 0.5rem 0 !important;
            }
            .rc-config-section-card .mdl-cell:has(#rcModernSensorSelector) {
                margin-bottom: 0 !important;
            }
            .rc-config-section-card .mdl-cell:last-child {
                margin-bottom: 0 !important;
            }

            /* Keep classic Hubitat div.capability blocks hidden off-screen with real layout box so appUI.js operates normally */
            div.capability,
            .rc-config-section-card div.capability,
            .rc-config-section-card .mdl-cell.capability {
                position: fixed !important;
                left: -9999px !important;
                top: -9999px !important;
                width: 320px !important;
                height: 24px !important;
                margin: 0 !important;
                padding: 0 !important;
                overflow: hidden !important;
                opacity: 0 !important;
                pointer-events: none !important;
                z-index: -1 !important;
            }

            .rc-config-section-card .form-group,
            .rc-config-section-card .mdl-textfield,
            .rc-config-section-card .mdl-selectfield,
            .rc-config-section-card .input-field,
            .rc-config-section-card .he-input-wrapper,
            .rc-config-section-card .SumoSelect {
                margin: 0 !important;
                padding: 0 !important;
                width: 100% !important;
                max-width: 100% !important;
                display: block !important;
                position: relative !important;
                box-sizing: border-box !important;
            }

            .rc-config-section-card .mdl-textfield:after, .rc-config-section-card .mdl-textfield:before,
            .rc-config-section-card .mdl-selectfield:after, .rc-config-section-card .mdl-selectfield:before,
            .rc-config-section-card .mdl-textfield__label:after,
            .rc-config-section-card .mdl-selectfield__icon,
            .rc-config-section-card .mdl-selectfield > i,
            .rc-config-section-card .mdl-textfield i.mdl-icon-toggle__label,
            .rc-config-section-card .SumoSelect:has(> select:not([multiple])) > .CaptionCont,
            .rc-config-section-card .SumoSelect:has(> select:not([multiple])) > .optWrapper,
            .rc-config-section-card .select-wrapper span.caret {
                display: none !important;
                content: none !important;
            }

            .rc-config-section-card .control-label,
            .rc-config-section-card label.mdl-textfield__label,
            .rc-config-section-card label.mdl-selectfield__label,
            .rc-config-section-card .rc-poll-interval-label,
            .rc-config-section-card .mdl-cell > label:not(.mdl-switch):not(.mdl-checkbox):not(.rc-pv-switch-label),
            .rc-config-section-card .form-group > label:not(.mdl-switch):not(.mdl-checkbox):not(.rc-pv-switch-label),
            .rc-config-section-card .mdl-textfield > label:not(.mdl-switch):not(.mdl-checkbox):not(.rc-pv-switch-label) {
                font-family: var(--font-family) !important;
                font-size: 1rem !important;
                font-weight: 700 !important;
                color: var(--text-color) !important;
                margin: 0 0 0.35rem 0 !important;
                padding: 0 0 0 0.5rem !important;
                display: flex !important;
                align-items: center !important;
                position: static !important;
                top: auto !important;
                left: auto !important;
                transform: none !important;
                pointer-events: auto !important;
                width: 100% !important;
                line-height: 1.4 !important;
            }

            .rc-config-section-card input.p-inputtext.border-round-3xl {
                border-radius: 1.5rem !important;
            }

            .rc-config-section-card .req-ind,
            .rc-config-section-card .required-indicator,
            .rc-config-section-card span.required-indicator,
            .rc-config-section-card .form-group .required-indicator {
                display: none !important;
            }

            .rc-config-section-card input[type="number"]::-webkit-outer-spin-button,
            .rc-config-section-card input[type="number"]::-webkit-inner-spin-button {
                -webkit-appearance: none !important;
                margin: 0 !important;
                display: none !important;
            }
            .rc-config-section-card input[type="number"] {
                -moz-appearance: textfield !important;
                appearance: textfield !important;
            }

            /* Modern PrimeVue Sensor Picker (Option A) */
            #rcModernSensorSelector {
                width: 100%;
                box-sizing: border-box;
            }
            .rc-sensor-picker-toolbar {
                display: flex;
                flex-wrap: wrap;
                align-items: center;
                justify-content: space-between;
                gap: 0.75rem;
                padding: 0.65rem 0.9rem;
                margin-bottom: 0.85rem;
                border-radius: 0.75rem;
                border: 1px solid var(--border-color);
                background: var(--surface-ground, rgba(128, 128, 128, 0.06));
            }
            .rc-sensor-picker-summary {
                display: flex;
                align-items: center;
                gap: 0.55rem;
                font-size: 0.9rem;
                color: var(--text-primary);
            }
            .rc-sensor-picker-summary i {
                font-size: 1rem;
            }
            .rc-sensor-picker-toolbar-actions {
                display: flex;
                flex-wrap: wrap;
                align-items: center;
                gap: 0.5rem;
                margin-left: auto;
            }
            .rc-sensor-search-wrap {
                position: relative;
                display: inline-flex;
                align-items: center;
                min-width: 220px;
                flex: 1 1 220px;
            }
            .rc-sensor-search-wrap > i.rc-search-icon {
                position: absolute;
                left: 0.85rem;
                color: var(--text-secondary);
                font-size: 0.85rem;
                pointer-events: none;
                z-index: 2;
            }
            #rcModernSensorSelector input.p-inputtext.rc-sensor-search-input,
            .rc-sensor-search-input {
                padding-left: 2.35rem !important;
                padding-right: 2rem !important;
                padding-top: 0.45rem !important;
                padding-bottom: 0.45rem !important;
                font-size: 0.9rem !important;
                height: 2.25rem !important;
                width: 100% !important;
                box-sizing: border-box !important;
            }
            .rc-sensor-search-clear {
                position: absolute;
                right: 0.55rem;
                background: transparent !important;
                border: none !important;
                color: var(--text-secondary);
                cursor: pointer;
                padding: 0.2rem;
                display: none;
                align-items: center;
                justify-content: center;
                line-height: 1;
                font-size: 0.85rem;
            }
            .rc-sensor-search-clear:hover {
                color: var(--text-primary);
            }
            .rc-sensor-cat-list {
                display: flex;
                flex-direction: column;
                gap: 0.55rem;
                width: 100%;
            }
            .rc-sensor-cat-card {
                border: 1px solid var(--border-color);
                border-radius: 0.75rem;
                background: var(--bg-primary);
                overflow: hidden;
                transition: border-color 0.15s ease, box-shadow 0.15s ease;
            }
            details.rc-sensor-cat-card.has-selected {
                border-color: rgba(13, 110, 253, 0.38);
            }
            [data-theme="dark"] details.rc-sensor-cat-card.has-selected,
            [data-hubitat-theme="dark"] details.rc-sensor-cat-card.has-selected {
                border-color: rgba(96, 165, 250, 0.42);
            }
            .rc-sensor-cat-summary {
                padding: 0.75rem 1rem;
                display: flex;
                align-items: center;
                justify-content: space-between;
                gap: 0.75rem;
                cursor: pointer;
                user-select: none;
                list-style: none !important;
                outline: none;
            }
            .rc-sensor-cat-summary::-webkit-details-marker,
            .rc-sensor-cat-summary::marker {
                display: none !important;
                content: "" !important;
            }
            details.rc-sensor-cat-card:not(.rc-sensor-cat-disabled) > .rc-sensor-cat-summary:hover {
                background: var(--surface-ground, rgba(128, 128, 128, 0.05));
            }
            .rc-sensor-cat-card.rc-sensor-cat-disabled {
                opacity: 0.58;
                background: var(--surface-ground, rgba(128, 128, 128, 0.04));
                cursor: not-allowed;
            }
            .rc-sensor-cat-card.rc-sensor-cat-disabled .rc-sensor-cat-summary {
                cursor: not-allowed;
            }
            .rc-sensor-cat-left {
                display: flex;
                align-items: center;
                gap: 0.75rem;
                min-width: 0;
                flex: 1 1 auto;
            }
            .rc-sensor-cat-icon {
                width: 2.25rem;
                height: 2.25rem;
                border-radius: 50%;
                display: inline-flex;
                align-items: center;
                justify-content: center;
                flex-shrink: 0;
                background: var(--surface-ground, rgba(128, 128, 128, 0.12));
                color: var(--text-secondary);
                font-size: 0.95rem;
                transition: background-color 0.15s ease, color 0.15s ease;
            }
            details.rc-sensor-cat-card.has-selected .rc-sensor-cat-icon {
                background: rgba(13, 110, 253, 0.14);
                color: #0d6efd;
            }
            [data-theme="dark"] details.rc-sensor-cat-card.has-selected .rc-sensor-cat-icon,
            [data-hubitat-theme="dark"] details.rc-sensor-cat-card.has-selected .rc-sensor-cat-icon {
                background: rgba(59, 130, 246, 0.22);
                color: #60a5fa;
            }
            .rc-sensor-cat-titles {
                display: flex;
                flex-direction: column;
                min-width: 0;
                flex: 1 1 auto;
            }
            .rc-sensor-cat-title {
                font-size: 0.96rem;
                font-weight: 600;
                color: var(--text-primary);
                line-height: 1.3;
            }
            .rc-sensor-cat-right {
                display: flex;
                align-items: center;
                gap: 0.65rem;
                flex-shrink: 0;
            }
            .rc-sensor-badge {
                display: inline-flex;
                align-items: center;
                gap: 0.35rem;
                font-size: 0.78rem;
                font-weight: 600;
                padding: 0.24rem 0.65rem;
                border-radius: 999px;
                white-space: nowrap;
                line-height: 1.25;
            }
            .rc-sensor-badge.is-active {
                background: rgba(13, 110, 253, 0.12);
                color: #0d6efd;
                border: 1px solid rgba(13, 110, 253, 0.3);
            }
            [data-theme="dark"] .rc-sensor-badge.is-active,
            [data-hubitat-theme="dark"] .rc-sensor-badge.is-active {
                background: rgba(59, 130, 246, 0.2);
                color: #60a5fa;
                border-color: rgba(96, 165, 250, 0.38);
            }
            .rc-sensor-badge.is-zero {
                background: var(--surface-ground, rgba(128, 128, 128, 0.08));
                color: var(--text-secondary);
                border: 1px solid var(--border-color);
                font-weight: 500;
            }
            .rc-sensor-badge.is-empty {
                background: transparent;
                color: var(--text-secondary);
                border: 1px dashed var(--border-color);
                font-weight: 500;
            }
            .rc-sensor-cat-chevron {
                width: 1rem;
                text-align: center;
                font-size: 0.8rem;
                color: var(--text-secondary);
                flex-shrink: 0;
            }
            .rc-sensor-cat-body {
                padding: 0.8rem 1rem 1rem 1rem;
                border-top: 1px solid var(--border-color);
                display: flex;
                flex-direction: column;
                gap: 0.7rem;
                background: var(--bg-primary);
            }
            .rc-sensor-cat-controls {
                display: flex;
                flex-wrap: wrap;
                align-items: center;
                justify-content: space-between;
                gap: 0.5rem;
            }
            .rc-sensor-cat-btns {
                display: flex;
                align-items: center;
                gap: 0.4rem;
                margin-left: auto;
            }
            .rc-sensor-mini-btn {
                font-size: 0.8rem !important;
                padding: 0.32rem 0.75rem !important;
                height: auto !important;
                min-height: 1.95rem !important;
            }
            .rc-sensor-dev-grid {
                display: flex;
                flex-direction: column;
                gap: 0.45rem;
                width: 100%;
            }
            .rc-sensor-dev-tile {
                display: flex;
                align-items: center;
                gap: 0.75rem;
                padding: 0.55rem 0.85rem;
                border: 1px solid var(--border-color);
                border-radius: 0.6rem;
                background: var(--bg-primary);
                cursor: pointer;
                user-select: none;
                width: 100%;
                box-sizing: border-box;
                min-width: 0;
                transition: background-color 0.12s ease, border-color 0.12s ease;
            }
            .rc-sensor-dev-tile:hover {
                border-color: rgba(13, 110, 253, 0.45);
            }
            .rc-sensor-dev-tile.is-selected {
                border-color: rgba(13, 110, 253, 0.5);
                background: rgba(13, 110, 253, 0.055);
            }
            [data-theme="dark"] .rc-sensor-dev-tile.is-selected,
            [data-hubitat-theme="dark"] .rc-sensor-dev-tile.is-selected {
                border-color: rgba(96, 165, 250, 0.5);
                background: rgba(59, 130, 246, 0.13);
            }
            .rc-sensor-dev-name {
                font-size: 0.9rem;
                font-weight: 500;
                color: var(--text-primary);
                line-height: 1.3;
                overflow: hidden;
                text-overflow: ellipsis;
                white-space: nowrap;
                flex: 1 1 auto;
                min-width: 0;
            }
            .rc-sensor-dev-tile.is-selected .rc-sensor-dev-name {
                font-weight: 600;
            }
            .rc-sensor-no-match {
                padding: 0.85rem;
                text-align: center;
                font-size: 0.85rem;
                color: var(--text-secondary);
                border: 1px dashed var(--border-color);
                border-radius: 0.6rem;
            }
            .rc-sensor-probing-box {
                display: flex;
                flex-direction: column;
                align-items: center;
                justify-content: center;
                text-align: center;
                width: 100%;
                min-height: 155px;
                padding: 1rem 1rem 1.65rem 1rem;
                gap: 16px;
                box-sizing: border-box;
            }
            .rc-sensor-probing-box.is-compact {
                flex-direction: row;
                min-height: unset;
                padding: 0.75rem 1rem;
                margin-top: 0.55rem;
                gap: 0.75rem;
                border: 1px dashed var(--border-color);
                border-radius: 0.75rem;
                background: var(--surface-ground, rgba(128, 128, 128, 0.04));
            }
            .rc-sensor-probing-box .rc-probing-text {
                font-size: 1.05rem;
                line-height: 1.4;
                font-weight: 400;
                color: var(--text-primary);
            }
            .rc-sensor-probing-box.is-compact .rc-probing-text {
                font-size: 0.88rem;
                color: var(--text-secondary);
                text-align: left;
            }
            .rc-sensor-probing-box .hubitat-progress-spinner {
                width: 52px !important;
                height: 52px !important;
                font-size: 20px !important;
                flex-shrink: 0;
            }
            .rc-sensor-probing-box.is-compact .hubitat-progress-spinner {
                width: 22px !important;
                height: 22px !important;
                font-size: 10px !important;
            }
            .rc-sensor-probe-done {
                margin-top: 0.65rem;
                padding: 0.75rem 1rem;
                border-radius: 0.75rem;
                border: 1px dashed var(--border-color);
                background: var(--surface-ground, rgba(128, 128, 128, 0.04));
                color: var(--text-secondary);
                font-size: 0.83rem;
                line-height: 1.45;
            }
            .rc-sensor-probe-done.is-standalone {
                margin-top: 0;
            }
            .rc-sensor-probe-done-title {
                display: flex;
                align-items: center;
                gap: 0.45rem;
                font-weight: 600;
                color: var(--text-primary);
                margin-bottom: 0.2rem;
            }
        </style>
        """
    }
    String cachedScript = getCachedStaticString("configPageBootstrapScript") {
        getConfigPageCapabilityDriverJs() + "\n" + getConfigPageSensorPickerRenderJs() + "\n" + getConfigPageBootstrapInitJs()
    }
    return "${getSharedBootstrapHeadLinks()}${cachedBody}<script>(function(){var appId='${appIdStr}';var sensorCatalog=${catalogJson};var serverSelectedByInput=${selectedJson};${getSharedJsPrelude()}${cachedScript}})();</script>"
}

String getConfigPageCapabilityDriverJs() {
    return """
                var isMutating = false;
                var cachedCapDevices = {};
                var initialSelectedSnapshot = {};
                var snapshotCaptured = false;
                var preloadQueueRunning = false;
                var probeComplete = false;
                var currentProbingLabel = '';
                var currentProbingStep = 0;
                var pickerUiApi = null;

                function clearAllBtnDeviceIgnoreFlags() {
                    var btns = document.querySelectorAll('button.btn-device[data-ignore]');
                    for (var i = 0; i < btns.length; i++) {
                        if (btns[i].getAttribute('data-ignore')) {
                            btns[i].setAttribute('data-ignore', '');
                        }
                    }
                }

                function findHiddenSensorInput(inputName) {
                    return document.getElementById('settings[' + inputName + ']') ||
                           document.querySelector('input[type="hidden"][name="settings[' + inputName + ']"]') ||
                           document.querySelector('input[name="settings[' + inputName + ']"]');
                }

                function findNativeSensorSelect(inputName) {
                    return document.querySelector('select[name="settings[' + inputName + ']"]') ||
                           document.querySelector('select[name="' + inputName + '"]') ||
                           document.querySelector('select[id="settings[' + inputName + ']"]') ||
                           document.querySelector('select[id="' + inputName + '"]');
                }

                function notifyNativeSelectChanged(sel) {
                    if (!sel) return;
                    try { if (sel.sumo && typeof sel.sumo.reload === 'function') sel.sumo.reload(); } catch (eS) {}
                    try { sel.dispatchEvent(new Event('input', { bubbles: true })); sel.dispatchEvent(new Event('change', { bubbles: true })); } catch (eE) {}
                    try { if (window.jQuery) window.jQuery(sel).trigger('change'); } catch (eJ) {}
                }

                function parseIdCsvToMap(rawStr) {
                    var map = {};
                    if (!rawStr || typeof rawStr !== 'string') return map;
                    var parts = rawStr.split(',');
                    for (var i = 0; i < parts.length; i++) {
                        var clean = parts[i].split('[').join('').split(']').join('').trim();
                        if (clean && clean !== 'null') {
                            map[clean] = true;
                        }
                    }
                    return map;
                }

                function captureInitialSelectedSnapshot() {
                    if (snapshotCaptured) return;
                    var anyHiddenFound = false;
                    for (var i = 0; i < sensorCatalog.length; i++) {
                        var inName = sensorCatalog[i].input;
                        var hid = findHiddenSensorInput(inName);
                        if (hid) {
                            anyHiddenFound = true;
                            initialSelectedSnapshot[inName] = parseIdCsvToMap(String(hid.value || ''));
                        } else if (serverSelectedByInput && Array.isArray(serverSelectedByInput[inName])) {
                            var sMap = {};
                            var sArr = serverSelectedByInput[inName];
                            for (var j = 0; j < sArr.length; j++) {
                                var sid = String(sArr[j] || '').trim();
                                if (sid) sMap[sid] = true;
                            }
                            initialSelectedSnapshot[inName] = sMap;
                        } else {
                            initialSelectedSnapshot[inName] = {};
                        }
                    }
                    if (anyHiddenFound) {
                        snapshotCaptured = true;
                    }
                }

                function getSelectedMapForInput(inputName) {
                    captureInitialSelectedSnapshot();
                    if (initialSelectedSnapshot[inputName]) {
                        return initialSelectedSnapshot[inputName];
                    }
                    var hid = findHiddenSensorInput(inputName);
                    if (hid) {
                        return parseIdCsvToMap(String(hid.value || ''));
                    }
                    return {};
                }

                function removeStaleFieldToUpdateMarkers() {
                    var stale = document.querySelectorAll('#fieldToUpdate');
                    for (var i = 0; i < stale.length; i++) {
                        try { stale[i].remove(); } catch (eRm) {}
                    }
                }

                function closeProbedPanelQuietly(devListWrap, optionsEl) {
                    if (devListWrap) {
                        devListWrap.style.display = 'none';
                    }
                    if (optionsEl) {
                        optionsEl.innerHTML = '';
                    }
                    removeStaleFieldToUpdateMarkers();
                    clearAllBtnDeviceIgnoreFlags();
                }

                function isAppUiHandlersReady() {
                    if (typeof window.selectAllCapabilityElements === 'function' || typeof window.filterCapabilityElements === 'function') {
                        return true;
                    }
                    return document.readyState === 'complete';
                }

                function syncCapabilityToHubitatInput(catInput) {
                    var entry = cachedCapDevices[catInput];
                    if (!entry || !Array.isArray(entry.devices)) return;

                    if (entry.mode === 'select') {
                        var sel = findNativeSensorSelect(catInput);
                        if (sel && sel.options) {
                            var wantSel = {};
                            entry.devices.forEach(function(d) { wantSel[d.id] = Boolean(d.selected); });
                            for (var i = 0; i < sel.options.length; i++) {
                                var o = sel.options[i];
                                var v = String(o.value || '').trim();
                                if (wantSel[v] !== undefined) {
                                    o.selected = wantSel[v];
                                    if (wantSel[v]) o.setAttribute('selected', 'selected');
                                    else o.removeAttribute('selected');
                                }
                            }
                            notifyNativeSelectChanged(sel);
                        }
                        return;
                    }

                    var selectedIds = [];
                    var selectedNames = [];
                    var nextSnap = {};
                    for (var di = 0; di < entry.devices.length; di++) {
                        var dev = entry.devices[di];
                        if (dev && dev.selected) {
                            selectedIds.push(String(dev.id));
                            selectedNames.push(String(dev.name || ('Device #' + dev.id)));
                            nextSnap[String(dev.id)] = true;
                        }
                    }
                    initialSelectedSnapshot[catInput] = nextSnap;

                    var csvVal = selectedIds.join(',');
                    var hiddenInputs = document.querySelectorAll('input[name="settings[' + catInput + ']"]');
                    if (hiddenInputs && hiddenInputs.length > 0) {
                        for (var hi = 0; hi < hiddenInputs.length; hi++) {
                            var hEl = hiddenInputs[hi];
                            hEl.value = csvVal;
                            hEl.setAttribute('value', csvVal);
                            try { hEl.dispatchEvent(new Event('input', { bubbles: true })); } catch (eIn) {}
                            try { hEl.dispatchEvent(new Event('change', { bubbles: true })); } catch (eCh) {}
                            try { if (window.jQuery) window.jQuery(hEl).trigger('change'); } catch (eJq) {}
                        }
                    } else {
                        var singleHid = findHiddenSensorInput(catInput);
                        if (singleHid) {
                            singleHid.value = csvVal;
                            singleHid.setAttribute('value', csvVal);
                        }
                    }

                    var devListText = document.getElementById(catInput + 'devlist');
                    if (devListText) {
                        devListText.innerHTML = selectedNames.length > 0
                            ? (selectedNames.map(function(n) { return escapeHtml(n); }).join('<br>') + '<br>')
                            : 'Click to set';
                    }

                    var btn = document.querySelector('button.btn-device[data-elemname="' + catInput + '"]');
                    if (btn) {
                        btn.classList.toggle('device-btn-filled', selectedIds.length > 0);
                        btn.classList.toggle('device-btn-empty', selectedIds.length === 0);
                        var capCell = btn.closest('.capability');
                        var devListWrap = capCell ? capCell.querySelector('.device-list') : null;
                        var optionsEl = document.getElementById(catInput + '-options') || (capCell ? capCell.querySelector('.modal-body') : null);
                        closeProbedPanelQuietly(devListWrap, optionsEl);
                    }
                }

                function flushAllCapabilitiesToForm() {
                    var keys = Object.keys(cachedCapDevices);
                    for (var i = 0; i < keys.length; i++) {
                        var k = keys[i];
                        if (cachedCapDevices[k] && cachedCapDevices[k].status === 'inline') {
                            syncCapabilityToHubitatInput(k);
                        }
                    }
                }

                function probeViaDomClick(targetCat, targetBtn, selectedMap, doneCb) {
                    var capCell = targetBtn.closest('.capability');
                    if (capCell && capCell.style && capCell.style.display === 'none') {
                        doneCb([]);
                        return;
                    }
                    var devListWrap = capCell ? capCell.querySelector('.device-list') : null;
                    var optionsEl = document.getElementById(targetCat.input + '-options') || (capCell ? capCell.querySelector('.modal-body') : null);
                    var preHid = findHiddenSensorInput(targetCat.input);
                    var savedCsvBeforeProbe = preHid ? String(preHid.value || '') : '';

                    var clickRetries = 0;
                    var pollTicks = 0;

                    var fireOpenClick = function() {
                        if (optionsEl) optionsEl.innerHTML = '';
                        removeStaleFieldToUpdateMarkers();
                        clearAllBtnDeviceIgnoreFlags();
                        try { targetBtn.click(); } catch (eClk) {}
                    };

                    fireOpenClick();

                    var checkPopulated = function() {
                        pollTicks++;
                        if (capCell && capCell.style && capCell.style.display === 'none') {
                            closeProbedPanelQuietly(devListWrap, optionsEl);
                            doneCb([]);
                            return;
                        }
                        var isListOpen = devListWrap && devListWrap.style.display !== 'none';
                        if (!isListOpen) {
                            if (pollTicks % 4 === 0 && clickRetries < 4) {
                                clickRetries++;
                                fireOpenClick();
                            }
                            if (pollTicks < 20) {
                                setTimeout(checkPopulated, 25);
                                return;
                            }
                        }

                        var fieldMarker = optionsEl ? optionsEl.querySelector('#fieldToUpdate') : null;
                        var cbs = optionsEl ? optionsEl.querySelectorAll('input[type="checkbox"]') : [];
                        var optTxt = optionsEl ? String(optionsEl.textContent || '').trim().toLowerCase() : '';
                        var hasNoDevsMsg = optTxt.indexOf('no devices') !== -1 || optTxt.indexOf('none available') !== -1;

                        if (!fieldMarker && cbs.length === 0 && !hasNoDevsMsg && pollTicks < 20) {
                            setTimeout(checkPopulated, 25);
                            return;
                        }

                        var extracted = [];
                        for (var ci = 0; ci < cbs.length; ci++) {
                            var cb = cbs[ci];
                            var idVal = String(cb.value || '').trim();
                            if (!idVal) continue;
                            var lblEl = cb.parentElement ? cb.parentElement.querySelector('.mdl-checkbox__label') : null;
                            var devName = String((lblEl || cb.parentElement || {}).textContent || '').trim() || ('Device #' + idVal);
                            extracted.push({
                                id: idVal,
                                name: devName,
                                selected: Boolean(selectedMap[idVal])
                            });
                        }

                        closeProbedPanelQuietly(devListWrap, optionsEl);
                        if (preHid && String(preHid.value || '') !== savedCsvBeforeProbe) {
                            preHid.value = savedCsvBeforeProbe;
                            preHid.setAttribute('value', savedCsvBeforeProbe);
                        }
                        doneCb(extracted);
                    };

                    setTimeout(checkPopulated, 25);
                }

                function startHubitatCapabilityPreload() {
                    if (preloadQueueRunning || probeComplete) return;
                    if (!isAppUiHandlersReady()) {
                        setTimeout(startHubitatCapabilityPreload, 60);
                        return;
                    }

                    var anyCapBtnOnPage = Boolean(document.querySelector('button.btn-device[data-elemname]'));
                    var doneBtnOnPage = Boolean(document.getElementById('Done') || document.querySelector('button[name*="_action"], input[name*="_action"]'));
                    if (!anyCapBtnOnPage && !doneBtnOnPage) {
                        setTimeout(startHubitatCapabilityPreload, 60);
                        return;
                    }

                    captureInitialSelectedSnapshot();

                    // Find the first unprobed sensor type in strict alphabetical order
                    var targetIdx = -1;
                    for (var i = 0; i < sensorCatalog.length; i++) {
                        if (!cachedCapDevices[sensorCatalog[i].input]) {
                            targetIdx = i;
                            break;
                        }
                    }

                    if (targetIdx === -1) {
                        probeComplete = true;
                        currentProbingLabel = '';
                        syncModernSensorPicker();
                        return;
                    }

                    var targetCat = sensorCatalog[targetIdx];
                    currentProbingLabel = targetCat.title;
                    currentProbingStep = targetIdx + 1;
                    syncModernSensorPicker();

                    var sel = findNativeSensorSelect(targetCat.input);
                    if (sel && sel.options) {
                        preloadQueueRunning = true;
                        var sDevs = [];
                        for (var si = 0; si < sel.options.length; si++) {
                            var o = sel.options[si];
                            var v = String(o.value || '').trim();
                            var t = String(o.textContent || '').trim();
                            if (!v || v === 'null' || o.disabled || t.toLowerCase() === 'no devices to connect' || t.toLowerCase() === 'click to set') continue;
                            sDevs.push({ id: v, name: t || ('Device #' + v), selected: Boolean(o.selected) });
                        }
                        sDevs.sort(function(a, b) { return a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: 'base' }); });
                        cachedCapDevices[targetCat.input] = sDevs.length > 0 ? { status: 'inline', mode: 'select', devices: sDevs } : { status: 'empty', devices: [] };
                        setTimeout(function() {
                            preloadQueueRunning = false;
                            syncModernSensorPicker();
                            startHubitatCapabilityPreload();
                        }, 20);
                        return;
                    }

                    var targetBtn = document.querySelector('button.btn-device[data-elemname="' + targetCat.input + '"]');
                    var selectedMap = getSelectedMapForInput(targetCat.input);

                    var finishCategoryProbe = function(extractedList) {
                        extractedList.sort(function(a, b) {
                            return a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: 'base' });
                        });
                        cachedCapDevices[targetCat.input] = extractedList.length > 0
                            ? { status: 'inline', mode: 'hidden-input', devices: extractedList }
                            : { status: 'empty', devices: [] };
                        setTimeout(function() {
                            preloadQueueRunning = false;
                            syncModernSensorPicker();
                            startHubitatCapabilityPreload();
                        }, 25);
                    };

                    preloadQueueRunning = true;

                    // Use Hubitat's own /device/listJson?capability=... endpoint (same as hideWhenEmpty on configPage), falling back to DOM click if needed
                    var capQuery = targetCat.cap || (targetBtn ? targetBtn.getAttribute('data-capability') : '');
                    if (capQuery && window.jQuery && typeof window.jQuery.getJSON === 'function') {
                        window.jQuery.getJSON('/device/listJson?capability=' + encodeURIComponent(capQuery))
                            .done(function(data) {
                                if (!Array.isArray(data)) {
                                    if (targetBtn) probeViaDomClick(targetCat, targetBtn, selectedMap, finishCategoryProbe);
                                    else finishCategoryProbe([]);
                                    return;
                                }
                                if (data.length === 0) {
                                    finishCategoryProbe([]);
                                    return;
                                }
                                var parsed = [];
                                var validSchema = true;
                                for (var di = 0; di < data.length; di++) {
                                    var row = data[di];
                                    var dId = '';
                                    var dName = '';
                                    if (Array.isArray(row)) {
                                        dId = String(row[0] != null ? row[0] : '').trim();
                                        dName = String(row[1] != null ? row[1] : '').trim();
                                    } else if (row && typeof row === 'object') {
                                        dId = String(row.id != null ? row.id : '').trim();
                                        dName = String(row.displayName || row.label || row.name || '').trim();
                                    }
                                    if (!dId) {
                                        validSchema = false;
                                        break;
                                    }
                                    parsed.push({
                                        id: dId,
                                        name: dName || ('Device #' + dId),
                                        selected: Boolean(selectedMap[dId])
                                    });
                                }
                                if (!validSchema && targetBtn) {
                                    probeViaDomClick(targetCat, targetBtn, selectedMap, finishCategoryProbe);
                                    return;
                                }
                                finishCategoryProbe(parsed);
                            })
                            .fail(function() {
                                if (targetBtn) probeViaDomClick(targetCat, targetBtn, selectedMap, finishCategoryProbe);
                                else finishCategoryProbe([]);
                            });
                        return;
                    }

                    if (!targetBtn) {
                        finishCategoryProbe([]);
                        return;
                    }
                    probeViaDomClick(targetCat, targetBtn, selectedMap, finishCategoryProbe);
                }

                function bindDoneFlushGuard() {
                    var formEl = document.querySelector('form');
                    if (formEl && !formEl._rcSubmitFlushBound) {
                        formEl._rcSubmitFlushBound = true;
                        formEl.addEventListener('submit', function() {
                            flushAllCapabilitiesToForm();
                        }, true);
                    }
                    var cands = Array.prototype.slice.call(document.querySelectorAll('#Done, button[name*="_action"], input[name*="_action"], button, input[type="submit"], input[type="button"]'));
                    for (var i = 0; i < cands.length; i++) {
                        var db = cands[i];
                        if (db._rcFlushBound) continue;
                        if (db.closest && db.closest('#rcModernSensorSelector, .capability, .rc-config-section-card')) continue;
                        var bTxt = String(db.value || db.textContent || '').split('\\n').join(' ').trim().toLowerCase();
                        var isActionBtn = (db.id === 'Done') ||
                                          ((db.getAttribute('name') || '').indexOf('_action') !== -1) ||
                                          bTxt === 'done' || bTxt === 'next' || bTxt === 'save';
                        if (!isActionBtn) continue;
                        db._rcFlushBound = true;
                        db.addEventListener('click', function() {
                            flushAllCapabilitiesToForm();
                        }, true);
                    }
                }

                function inspectCapabilityCell(cat) {
                    var cached = cachedCapDevices[cat.input];
                    if (!cached) {
                        return { mode: 'loading', devices: [], onAfterBatch: function() {} };
                    }
                    if (cached.status === 'empty' || !Array.isArray(cached.devices) || cached.devices.length === 0) {
                        return { mode: 'empty', devices: [], onAfterBatch: function() {} };
                    }
                    var boundDevices = cached.devices.map(function(devModel) {
                        return {
                            id: devModel.id,
                            name: devModel.name,
                            isSelected: function() { return Boolean(devModel.selected); },
                            setSelected: function(nextVal, silent) {
                                devModel.selected = Boolean(nextVal);
                                if (!silent) syncCapabilityToHubitatInput(cat.input);
                            }
                        };
                    });
                    return {
                        mode: 'inline',
                        devices: boundDevices,
                        onAfterBatch: function() { syncCapabilityToHubitatInput(cat.input); }
                    };
                }
    """
}

String getConfigPageSensorPickerRenderJs() {
    return """
                function ensureModernPickerShell(mountEl) {
                    var existingRoot = document.getElementById('rcSensorPickerRoot');
                    if (existingRoot && pickerUiApi) {
                        return pickerUiApi;
                    }

                    mountEl.innerHTML = '';
                    var root = document.createElement('div');
                    root.id = 'rcSensorPickerRoot';

                    var toolbar = document.createElement('div');
                    toolbar.className = 'rc-sensor-picker-toolbar';
                    toolbar.style.display = 'none';

                    var summaryDiv = document.createElement('div');
                    summaryDiv.className = 'rc-sensor-picker-summary';

                    var actionsDiv = document.createElement('div');
                    actionsDiv.className = 'rc-sensor-picker-toolbar-actions';

                    var searchWrap = document.createElement('div');
                    searchWrap.className = 'rc-sensor-search-wrap';
                    searchWrap.innerHTML = '<i class="fa-regular fa-magnifying-glass rc-search-icon" aria-hidden="true"></i>';

                    var globalInput = document.createElement('input');
                    globalInput.type = 'text';
                    globalInput.className = 'p-inputtext p-component border-round-3xl rc-sensor-search-input';
                    globalInput.placeholder = 'Search sensors or types...';
                    globalInput.setAttribute('aria-label', 'Search sensors or types');

                    var globalClearBtn = document.createElement('button');
                    globalClearBtn.type = 'button';
                    globalClearBtn.className = 'rc-sensor-search-clear';
                    globalClearBtn.title = 'Clear search';
                    globalClearBtn.setAttribute('aria-label', 'Clear search');
                    globalClearBtn.innerHTML = '<i class="fa-regular fa-xmark"></i>';

                    searchWrap.appendChild(globalInput);
                    searchWrap.appendChild(globalClearBtn);

                    var toggleAllAccBtn = document.createElement('button');
                    toggleAllAccBtn.type = 'button';
                    toggleAllAccBtn.className = 'p-button p-component reliability-action-button p-button-rounded rc-sensor-mini-btn white-space-nowrap';
                    var toggleAllAccLabel = document.createElement('span');
                    toggleAllAccLabel.className = 'p-button-label';
                    toggleAllAccLabel.textContent = 'Expand All';
                    toggleAllAccBtn.appendChild(toggleAllAccLabel);

                    actionsDiv.appendChild(searchWrap);
                    actionsDiv.appendChild(toggleAllAccBtn);
                    toolbar.appendChild(summaryDiv);
                    toolbar.appendChild(actionsDiv);
                    root.appendChild(toolbar);

                    var catListEl = document.createElement('div');
                    catListEl.className = 'rc-sensor-cat-list';
                    catListEl.style.display = 'none';
                    root.appendChild(catListEl);

                    var globalNoMatchEl = document.createElement('div');
                    globalNoMatchEl.className = 'rc-sensor-no-match';
                    globalNoMatchEl.style.display = 'none';
                    globalNoMatchEl.textContent = 'No sensor types or devices match your search.';
                    root.appendChild(globalNoMatchEl);

                    // Standard Hubitat spinner + live probing status
                    var probingBox = document.createElement('div');
                    probingBox.className = 'rc-sensor-probing-box';
                    var spinnerEl = document.createElement('span');
                    spinnerEl.className = 'hubitat-progress-spinner';
                    spinnerEl.setAttribute('role', 'status');
                    spinnerEl.setAttribute('aria-label', 'Probing sensors');
                    var probingTextEl = document.createElement('div');
                    probingTextEl.className = 'rc-probing-text';
                    probingTextEl.textContent = 'Please wait, probing hub for sensors...';
                    probingBox.appendChild(probingTextEl);
                    probingBox.appendChild(spinnerEl);
                    root.appendChild(probingBox);

                    // Completion footer shown once all 12 supported sensor types have been probed
                    var probeDoneEl = document.createElement('div');
                    probeDoneEl.className = 'rc-sensor-probe-done';
                    probeDoneEl.style.display = 'none';
                    root.appendChild(probeDoneEl);

                    mountEl.appendChild(root);

                    var catControllers = [];
                    var renderedInputs = {};

                    var supportedNamesList = sensorCatalog.map(function(c) {
                        return String(c.title || c.shortLabel || '')
                            .replace(/\\s+Level Devices\$/i, '')
                            .replace(/\\s+Sensors\$/i, '')
                            .replace(/\\s+Meters\$/i, '')
                            .trim();
                    }).join(', ');

                    function updateTopSummaryAndExpandBtn() {
                        var streamCount = 0;
                        var uniqueDevIds = {};
                        var availCount = catControllers.length;
                        var openCount = 0;

                        catControllers.forEach(function(ctrl) {
                            if (ctrl.detailsEl && ctrl.detailsEl.open) openCount++;
                            ctrl.deviceItems.forEach(function(di) {
                                if (di.dev.isSelected()) {
                                    streamCount++;
                                    uniqueDevIds[di.id] = true;
                                }
                            });
                        });

                        var devCount = Object.keys(uniqueDevIds).length;
                        var iconCls = streamCount > 0 ? 'fa-regular fa-circle-check text-green-500' : 'fa-regular fa-circle-info text-600';
                        summaryDiv.innerHTML = '<i class="' + iconCls + '" aria-hidden="true"></i>' +
                            '<span><strong>' + streamCount + '</strong> sensor stream' + (streamCount === 1 ? '' : 's') +
                            ' selected across <strong>' + devCount + '</strong> device' + (devCount === 1 ? '' : 's') + '</span>';

                        toolbar.style.display = availCount > 0 ? 'flex' : 'none';
                        catListEl.style.display = availCount > 0 ? 'flex' : 'none';
                        toggleAllAccBtn.style.display = availCount > 0 ? '' : 'none';
                        toggleAllAccLabel.textContent = (availCount > 0 && openCount === availCount) ? 'Collapse All' : 'Expand All';
                    }

                    function applyGlobalFilter() {
                        var q = String(globalInput.value || '').trim().toLowerCase();
                        globalClearBtn.style.display = q ? 'inline-flex' : 'none';
                        var anyCatShown = false;

                        catControllers.forEach(function(ctrl) {
                            var catMatches = !q || (ctrl.title.toLowerCase().indexOf(q) !== -1) || (ctrl.shortLabel.toLowerCase().indexOf(q) !== -1);
                            var visDevs = ctrl.applyCategoryFilter();
                            if (!q) {
                                ctrl.rootEl.style.display = '';
                                ctrl.detailsEl.open = ctrl.getManualOpen();
                                ctrl.chevronSpan.textContent = ctrl.detailsEl.open ? '▲' : '▼';
                                anyCatShown = true;
                            } else if (visDevs > 0 || catMatches) {
                                ctrl.rootEl.style.display = '';
                                ctrl.detailsEl.open = (visDevs > 0);
                                ctrl.chevronSpan.textContent = ctrl.detailsEl.open ? '▲' : '▼';
                                anyCatShown = true;
                            } else {
                                ctrl.rootEl.style.display = 'none';
                            }
                        });

                        globalNoMatchEl.style.display = (catControllers.length > 0 && !anyCatShown) ? 'block' : 'none';
                        updateTopSummaryAndExpandBtn();
                    }

                    function appendCategoryAccordion(cat, info) {
                        if (renderedInputs[cat.input]) return;
                        renderedInputs[cat.input] = true;

                        var detailsEl = document.createElement('details');
                        detailsEl.className = 'rc-sensor-cat-card';
                        detailsEl.setAttribute('data-rc-cat-input', cat.input);
                        var manualOpenState = false;
                        detailsEl.open = false;

                        var summaryEl = document.createElement('summary');
                        summaryEl.className = 'rc-sensor-cat-summary';

                        var leftDiv = document.createElement('div');
                        leftDiv.className = 'rc-sensor-cat-left';
                        leftDiv.innerHTML = '<span class="rc-sensor-cat-icon" aria-hidden="true"><i class="fa-regular ' + escapeHtml(cat.icon || 'fa-chart-line') + '"></i></span>';

                        var titlesWrap = document.createElement('div');
                        titlesWrap.className = 'rc-sensor-cat-titles';
                        var titleSpan = document.createElement('span');
                        titleSpan.className = 'rc-sensor-cat-title';
                        titleSpan.textContent = cat.title;
                        titlesWrap.appendChild(titleSpan);
                        leftDiv.appendChild(titlesWrap);

                        var rightDiv = document.createElement('div');
                        rightDiv.className = 'rc-sensor-cat-right';
                        var badgeSpan = document.createElement('span');
                        badgeSpan.className = 'rc-sensor-badge is-zero';
                        var chevronSpan = document.createElement('span');
                        chevronSpan.className = 'rc-sensor-cat-chevron';
                        chevronSpan.textContent = '▼';
                        rightDiv.appendChild(badgeSpan);
                        rightDiv.appendChild(chevronSpan);

                        summaryEl.appendChild(leftDiv);
                        summaryEl.appendChild(rightDiv);
                        detailsEl.appendChild(summaryEl);

                        var bodyDiv = document.createElement('div');
                        bodyDiv.className = 'rc-sensor-cat-body';

                        var totalDevs = info.devices.length;
                        var shortLbl = cat.shortLabel || cat.title;
                        var controlsRow = document.createElement('div');
                        controlsRow.className = 'rc-sensor-cat-controls';

                        var catFilterInput = null;
                        var catFilterClear = null;
                        if (totalDevs >= 4) {
                            var catSearchWrap = document.createElement('div');
                            catSearchWrap.className = 'rc-sensor-search-wrap';
                            catSearchWrap.style.maxWidth = '300px';
                            catSearchWrap.innerHTML = '<i class="fa-regular fa-filter rc-search-icon" aria-hidden="true"></i>';

                            catFilterInput = document.createElement('input');
                            catFilterInput.type = 'text';
                            catFilterInput.className = 'p-inputtext p-component border-round-3xl rc-sensor-search-input';
                            catFilterInput.placeholder = 'Filter ' + shortLbl.toLowerCase() + ' devices...';
                            catFilterInput.setAttribute('aria-label', 'Filter ' + cat.title);

                            catFilterClear = document.createElement('button');
                            catFilterClear.type = 'button';
                            catFilterClear.className = 'rc-sensor-search-clear';
                            catFilterClear.title = 'Clear filter';
                            catFilterClear.innerHTML = '<i class="fa-regular fa-xmark"></i>';

                            catSearchWrap.appendChild(catFilterInput);
                            catSearchWrap.appendChild(catFilterClear);
                            controlsRow.appendChild(catSearchWrap);
                        }

                        var btnsWrap = document.createElement('div');
                        btnsWrap.className = 'rc-sensor-cat-btns';

                        var selAllBtn = document.createElement('button');
                        selAllBtn.type = 'button';
                        selAllBtn.className = 'p-button p-component reliability-action-button p-button-rounded rc-sensor-mini-btn white-space-nowrap';
                        selAllBtn.innerHTML = '<span class="p-button-label">Select All</span>';

                        var clrAllBtn = document.createElement('button');
                        clrAllBtn.type = 'button';
                        clrAllBtn.className = 'p-button p-component reliability-action-button p-button-rounded rc-sensor-mini-btn white-space-nowrap';
                        clrAllBtn.innerHTML = '<span class="p-button-label">Clear</span>';

                        btnsWrap.appendChild(selAllBtn);
                        btnsWrap.appendChild(clrAllBtn);
                        controlsRow.appendChild(btnsWrap);
                        bodyDiv.appendChild(controlsRow);

                        var gridDiv = document.createElement('div');
                        gridDiv.className = 'rc-sensor-dev-grid';
                        bodyDiv.appendChild(gridDiv);

                        var catNoMatchDiv = document.createElement('div');
                        catNoMatchDiv.className = 'rc-sensor-no-match';
                        catNoMatchDiv.style.display = 'none';
                        catNoMatchDiv.textContent = 'No matching devices in ' + cat.title + '.';
                        bodyDiv.appendChild(catNoMatchDiv);

                        detailsEl.appendChild(bodyDiv);
                        catListEl.appendChild(detailsEl);

                        var deviceItems = [];

                        function refreshCategoryHeader() {
                            var selCount = 0;
                            deviceItems.forEach(function(di) {
                                if (di.dev.isSelected()) selCount++;
                            });
                            badgeSpan.textContent = selCount + ' / ' + totalDevs + ' selected';
                            badgeSpan.className = 'rc-sensor-badge ' + (selCount > 0 ? 'is-active' : 'is-zero');
                            detailsEl.classList.toggle('has-selected', selCount > 0);
                            clrAllBtn.disabled = (selCount === 0);
                            clrAllBtn.classList.toggle('p-disabled', selCount === 0);
                        }

                        function syncDeviceItemVisual(di) {
                            var isSel = Boolean(di.dev.isSelected());
                            di.cb.checked = isSel;
                            di.cb.setAttribute('aria-checked', isSel ? 'true' : 'false');
                            di.sw.classList.toggle('p-highlight', isSel);
                            di.sw.setAttribute('data-p-highlight', isSel ? 'true' : 'false');
                            di.tile.classList.toggle('is-selected', isSel);
                        }

                        info.devices.forEach(function(devEntry) {
                            var isSel = Boolean(devEntry.isSelected());
                            var tile = document.createElement('div');
                            tile.className = 'rc-sensor-dev-tile' + (isSel ? ' is-selected' : '');
                            tile.title = devEntry.name;

                            var sw = document.createElement('div');
                            sw.className = 'p-inputswitch p-component p-inputswitch-fixed-width' + (isSel ? ' p-highlight' : '');
                            sw.setAttribute('data-pc-name', 'inputswitch');
                            sw.setAttribute('data-pc-section', 'root');
                            sw.setAttribute('data-p-highlight', isSel ? 'true' : 'false');
                            sw.setAttribute('data-p-disabled', 'false');
                            sw.style.position = 'relative';

                            var cb = document.createElement('input');
                            cb.type = 'checkbox';
                            cb.className = 'p-inputswitch-input';
                            cb.setAttribute('role', 'switch');
                            cb.setAttribute('aria-label', devEntry.name + ' (' + shortLbl + ')');
                            cb.setAttribute('aria-checked', isSel ? 'true' : 'false');
                            cb.checked = isSel;

                            var slider = document.createElement('span');
                            slider.className = 'p-inputswitch-slider';

                            sw.appendChild(cb);
                            sw.appendChild(slider);

                            var nameSpan = document.createElement('span');
                            nameSpan.className = 'rc-sensor-dev-name';
                            nameSpan.textContent = devEntry.name;

                            tile.appendChild(sw);
                            tile.appendChild(nameSpan);
                            gridDiv.appendChild(tile);

                            var di = {
                                dev: devEntry,
                                id: devEntry.id,
                                name: devEntry.name,
                                nameLower: devEntry.name.toLowerCase(),
                                tile: tile,
                                sw: sw,
                                cb: cb,
                                visible: true
                            };
                            deviceItems.push(di);

                            function setSelectedState(nextChecked) {
                                devEntry.setSelected(Boolean(nextChecked), false);
                                syncDeviceItemVisual(di);
                                refreshCategoryHeader();
                                updateTopSummaryAndExpandBtn();
                            }

                            cb.addEventListener('change', function(e) {
                                e.stopPropagation();
                                setSelectedState(Boolean(cb.checked));
                            });

                            tile.addEventListener('click', function(e) {
                                if (e.target === cb) return;
                                e.preventDefault();
                                e.stopPropagation();
                                setSelectedState(!devEntry.isSelected());
                            });
                        });

                        function applyCategoryFilter() {
                            var globalQ = String(globalInput.value || '').trim().toLowerCase();
                            var localQ = catFilterInput ? String(catFilterInput.value || '').trim().toLowerCase() : '';
                            if (catFilterClear) {
                                catFilterClear.style.display = localQ ? 'inline-flex' : 'none';
                            }
                            var catTitleMatchesGlobal = globalQ ? (cat.title.toLowerCase().indexOf(globalQ) !== -1 || shortLbl.toLowerCase().indexOf(globalQ) !== -1) : true;

                            var visibleCount = 0;
                            deviceItems.forEach(function(di) {
                                var passGlobal = !globalQ || catTitleMatchesGlobal || (di.nameLower.indexOf(globalQ) !== -1);
                                var passLocal = !localQ || (di.nameLower.indexOf(localQ) !== -1);
                                var show = passGlobal && passLocal;
                                di.visible = show;
                                di.tile.style.display = show ? '' : 'none';
                                if (show) visibleCount++;
                            });

                            catNoMatchDiv.style.display = (visibleCount === 0) ? 'block' : 'none';
                            gridDiv.style.display = (visibleCount === 0) ? 'none' : '';
                            return visibleCount;
                        }

                        if (catFilterInput) {
                            catFilterInput.addEventListener('input', applyCategoryFilter);
                        }
                        if (catFilterClear && catFilterInput) {
                            catFilterClear.addEventListener('click', function(e) {
                                e.preventDefault();
                                e.stopPropagation();
                                catFilterInput.value = '';
                                applyCategoryFilter();
                                catFilterInput.focus();
                            });
                        }

                        selAllBtn.addEventListener('click', function(e) {
                            e.preventDefault();
                            e.stopPropagation();
                            var changed = false;
                            deviceItems.forEach(function(di) {
                                if (di.visible && !di.dev.isSelected()) {
                                    di.dev.setSelected(true, true);
                                    syncDeviceItemVisual(di);
                                    changed = true;
                                }
                            });
                            if (changed) {
                                if (info.onAfterBatch) info.onAfterBatch();
                                refreshCategoryHeader();
                                updateTopSummaryAndExpandBtn();
                            }
                        });

                        clrAllBtn.addEventListener('click', function(e) {
                            e.preventDefault();
                            e.stopPropagation();
                            var hasActiveFilter = Boolean((globalInput.value && globalInput.value.trim()) || (catFilterInput && catFilterInput.value.trim()));
                            var changed = false;
                            deviceItems.forEach(function(di) {
                                if ((!hasActiveFilter || di.visible) && di.dev.isSelected()) {
                                    di.dev.setSelected(false, true);
                                    syncDeviceItemVisual(di);
                                    changed = true;
                                }
                            });
                            if (changed) {
                                if (info.onAfterBatch) info.onAfterBatch();
                                refreshCategoryHeader();
                                updateTopSummaryAndExpandBtn();
                            }
                        });

                        detailsEl.addEventListener('toggle', function() {
                            chevronSpan.textContent = detailsEl.open ? '▲' : '▼';
                            if (!String(globalInput.value || '').trim()) {
                                manualOpenState = detailsEl.open;
                            }
                            updateTopSummaryAndExpandBtn();
                        });

                        refreshCategoryHeader();

                        catControllers.push({
                            input: cat.input,
                            title: cat.title,
                            shortLabel: shortLbl,
                            rootEl: detailsEl,
                            detailsEl: detailsEl,
                            chevronSpan: chevronSpan,
                            deviceItems: deviceItems,
                            refreshHeader: refreshCategoryHeader,
                            applyCategoryFilter: applyCategoryFilter,
                            getManualOpen: function() { return manualOpenState; },
                            setManualOpen: function(v) { manualOpenState = Boolean(v); detailsEl.open = manualOpenState; chevronSpan.textContent = detailsEl.open ? '▲' : '▼'; }
                        });
                    }

                    function updateStatusBanners() {
                        var hasAnyAccordions = catControllers.length > 0;
                        if (!probeComplete) {
                            probeDoneEl.style.display = 'none';
                            probingBox.style.display = 'flex';
                            if (hasAnyAccordions) {
                                probingBox.classList.add('is-compact');
                                // In compact horizontal row, place spinner on left and text on right
                                if (probingBox.firstChild !== spinnerEl) {
                                    probingBox.insertBefore(spinnerEl, probingTextEl);
                                }
                            } else {
                                probingBox.classList.remove('is-compact');
                                // In initial centered hero state, match Hubitat Sub-App layout (text above spinner)
                                if (probingBox.firstChild !== probingTextEl) {
                                    probingBox.insertBefore(probingTextEl, spinnerEl);
                                }
                            }
                            if (currentProbingLabel) {
                                probingTextEl.textContent = 'Probing sensors — checking ' + currentProbingLabel + ' (' + currentProbingStep + ' of ' + sensorCatalog.length + ')...';
                            } else {
                                probingTextEl.textContent = 'Please wait, probing hub for sensors...';
                            }
                        } else {
                            probingBox.style.display = 'none';
                            probeDoneEl.style.display = 'block';
                            probeDoneEl.classList.toggle('is-standalone', !hasAnyAccordions);
                            var mainMsg = hasAnyAccordions
                                ? 'All supported sensor types have been probed — no additional sensor types or devices were found.'
                                : 'All supported sensor types have been probed — no compatible sensor types or devices were found on this hub.';
                            var iconHtml = hasAnyAccordions
                                ? '<i class="fa-regular fa-circle-check text-green-500" aria-hidden="true"></i>'
                                : '<i class="fa-regular fa-circle-info" aria-hidden="true"></i>';
                            probeDoneEl.innerHTML =
                                '<div class="rc-sensor-probe-done-title">' + iconHtml + '<span>' + escapeHtml(mainMsg) + '</span></div>' +
                                '<div>Supported sensor types: ' + escapeHtml(supportedNamesList) + '.</div>';
                        }
                    }

                    globalInput.addEventListener('input', applyGlobalFilter);
                    globalClearBtn.addEventListener('click', function(e) {
                        e.preventDefault();
                        e.stopPropagation();
                        globalInput.value = '';
                        applyGlobalFilter();
                        globalInput.focus();
                    });

                    toggleAllAccBtn.addEventListener('click', function(e) {
                        e.preventDefault();
                        e.stopPropagation();
                        var avail = catControllers.filter(function(c) { return c.rootEl.style.display !== 'none'; });
                        var allOpen = avail.length > 0 && avail.every(function(c) { return c.detailsEl.open; });
                        var nextOpen = !allOpen;
                        avail.forEach(function(c) {
                            c.setManualOpen(nextOpen);
                        });
                        updateTopSummaryAndExpandBtn();
                    });

                    pickerUiApi = {
                        syncState: function() {
                            var addedNew = false;
                            sensorCatalog.forEach(function(cat) {
                                var info = inspectCapabilityCell(cat);
                                if (info.mode === 'inline' && info.devices.length > 0 && !renderedInputs[cat.input]) {
                                    appendCategoryAccordion(cat, info);
                                    addedNew = true;
                                }
                            });
                            if (addedNew && String(globalInput.value || '').trim()) {
                                applyGlobalFilter();
                            } else {
                                updateTopSummaryAndExpandBtn();
                            }
                            updateStatusBanners();
                        }
                    };
                    return pickerUiApi;
                }

                function syncModernSensorPicker() {
                    var hostEl = document.getElementById('rcModernSensorSelector');
                    if (!hostEl || !Array.isArray(sensorCatalog)) return;

                    var mountEl = document.getElementById('rcSensorPickerMount');
                    if (!mountEl) {
                        mountEl = document.createElement('div');
                        mountEl.id = 'rcSensorPickerMount';
                        hostEl.appendChild(mountEl);
                    }

                    bindDoneFlushGuard();

                    var ui = ensureModernPickerShell(mountEl);
                    ui.syncState();

                    if (!probeComplete && !preloadQueueRunning) {
                        setTimeout(startHubitatCapabilityPreload, 30);
                    }
                }
    """
}

String getConfigPageBootstrapInitJs() {
    return """
                function syncConfigTheme() {
                    try {
                        var checkEl = function(el) {
                            if (!el) return null;
                            var ht = el.getAttribute('data-hubitat-theme');
                            if (ht === 'dark' || ht === 'light') return ht;
                            var cls = (el.className && typeof el.className === 'string') ? el.className.toLowerCase() : '';
                            if (cls.indexOf('dark') !== -1 || el.getAttribute('data-bs-theme') === 'dark') return 'dark';
                            return null;
                        };
                        var resolved = checkEl(document.documentElement) || checkEl(document.body);
                        if (!resolved) {
                            try {
                                if (window.parent && window.parent !== window && window.parent.document) {
                                    resolved = checkEl(window.parent.document.documentElement) || checkEl(window.parent.document.body);
                                }
                            } catch (eP) {}
                        }
                        if (!resolved) {
                            var darkLinks = document.querySelectorAll('link[rel="stylesheet"][href*="dark"], style[id*="dark"]');
                            if (darkLinks && darkLinks.length > 0) resolved = 'dark';
                        }
                        if (!resolved && window.localStorage) {
                            var lsKeys = ['darkMode', 'theme', 'he_theme', 'hubitat_theme', 'uiMode', 'colorScheme'];
                            for (var k = 0; k < lsKeys.length; k++) {
                                var v = String(localStorage.getItem(lsKeys[k]) || '').toLowerCase();
                                if (v === 'true' || v === 'dark' || v.indexOf('dark') !== -1) { resolved = 'dark'; break; }
                                if (v === 'false' || v === 'light') { resolved = 'light'; break; }
                            }
                        }
                        resolved = resolved || 'light';
                        if (document.documentElement.getAttribute('data-theme') !== resolved) {
                            document.documentElement.setAttribute('data-theme', resolved);
                        }
                    } catch (eTh) {}
                }

                function applyBootstrapStyling() {
                    if (isMutating) return;
                    isMutating = true;
                    try {
                        syncConfigTheme();
                        var headerCard = document.querySelector('.rc-header-card');
                        if (headerCard) {
                            var hdrCell = headerCard.closest('.mdl-cell');
                            if (hdrCell) {
                                hdrCell.classList.add('native-config-hidden');
                                hdrCell.style.setProperty('display', 'none', 'important');
                            }
                            var parentMdlCard = headerCard.closest('.mdl-card');
                            if (parentMdlCard && !parentMdlCard.classList.contains('rc-header-section-wrapper')) {
                                parentMdlCard.classList.add('rc-header-section-wrapper');
                            }
                        }

                        var SECTION_TITLES = {
                            'collection and retention': true,
                            'collection & retention': true,
                            'sensors to collect': true,
                            'metrics to collect': true,
                            'security & oauth token': true,
                            'logging': true
                        };
                        var isFooterActionNode = function(node) {
                            if (!node) return false;
                            if (node.id === 'Done' || node.id === 'removeApp') return true;
                            return Boolean(node.querySelector && node.querySelector('#Done, #removeApp, button[id*="Done"], input[id*="Done"], button[name*="_action"], input[name*="_action"]'));
                        };
                        var rawHeadings = document.querySelectorAll('h2, h3, h4, h5, legend, .section-title, .mdl-card__title-text, .collapse-title, .panel-title');
                        var candHeadings = [];
                        rawHeadings.forEach(function(h) {
                            if (h.closest('.rc-header-card, #rcModernSensorSelector, .capability')) return;
                            var txt = String(h.textContent || '').replace(/\\s+/g, ' ').trim().toLowerCase();
                            if (SECTION_TITLES[txt]) {
                                if (candHeadings.indexOf(h) === -1) candHeadings.push(h);
                            }
                        });
                        var secHeadings = candHeadings.filter(function(h) {
                            return !candHeadings.some(function(other) {
                                return other !== h && other.contains(h);
                            });
                        });

                        secHeadings.forEach(function(h) {
                            var existingCard = h.closest('.rc-config-section-card');
                            if (existingCard) {
                                var trail = existingCard.nextElementSibling;
                                while (trail) {
                                    var nextTrail = trail.nextElementSibling;
                                    if (trail.classList && trail.classList.contains('rc-config-section-card')) break;
                                    var hasOtherSec = secHeadings.some(function(sh) { return sh !== h && (trail === sh || trail.contains(sh)); });
                                    if (hasOtherSec || isFooterActionNode(trail)) break;
                                    existingCard.appendChild(trail);
                                    trail = nextTrail;
                                }
                                return;
                            }
                            var cur = h.parentElement;
                            var highestSingleHeadingEl = h;
                            while (cur && cur !== document.body && cur.tagName !== 'FORM' && cur.tagName !== 'MAIN') {
                                if (cur.querySelector('.rc-header-card') || isFooterActionNode(cur)) break;
                                var hCount = 0;
                                for (var idx = 0; idx < secHeadings.length; idx++) {
                                    if (cur.contains(secHeadings[idx])) hCount++;
                                }
                                if (hCount > 1) break;
                                highestSingleHeadingEl = cur;
                                cur = cur.parentElement;
                            }
                            if (highestSingleHeadingEl && highestSingleHeadingEl.parentElement) {
                                var sibCheck = highestSingleHeadingEl.nextElementSibling;
                                var hasSectionSiblings = false;
                                while (sibCheck) {
                                    if (sibCheck.classList && sibCheck.classList.contains('rc-config-section-card')) break;
                                    var hitsNextSec = secHeadings.some(function(sh) { return sh !== h && (sibCheck === sh || sibCheck.contains(sh)); });
                                    if (hitsNextSec || isFooterActionNode(sibCheck)) break;
                                    hasSectionSiblings = true;
                                    break;
                                }
                                if (!hasSectionSiblings && highestSingleHeadingEl !== h) {
                                    highestSingleHeadingEl.classList.add('rc-config-section-card', 'p-card', 'p-component', 'border-1', 'surface-border', 'border-round-lg', 'shadow-none', 'mb-3');
                                } else {
                                    var sharedParent = highestSingleHeadingEl.parentElement;
                                    var cardWrap = document.createElement('div');
                                    cardWrap.className = 'rc-config-section-card p-card p-component border-1 surface-border border-round-lg shadow-none mb-3';
                                    sharedParent.insertBefore(cardWrap, highestSingleHeadingEl);
                                    var nextNode = highestSingleHeadingEl;
                                    while (nextNode) {
                                        var afterNode = nextNode.nextElementSibling;
                                        if (nextNode !== highestSingleHeadingEl) {
                                            if (nextNode.classList && nextNode.classList.contains('rc-config-section-card')) break;
                                            var hasNextHeading = secHeadings.some(function(sh) { return sh !== h && (nextNode === sh || nextNode.contains(sh)); });
                                            if (hasNextHeading || isFooterActionNode(nextNode)) break;
                                        }
                                        cardWrap.appendChild(nextNode);
                                        nextNode = afterNode;
                                    }
                                }
                            }
                        });

                        syncModernSensorPicker();

                        document.querySelectorAll('.rc-config-section-card input[type="text"]:not(.p-inputtext), .rc-config-section-card input[type="number"]:not(.p-inputtext), .rc-config-section-card input[type="password"]:not(.p-inputtext), .rc-config-section-card .mdl-textfield__input:not(.p-inputtext)').forEach(function(el) {
                            if (el.closest('.capability, #rcModernSensorSelector, .SumoSelect, .p-multiselect, .p-dropdown, .optWrapper, [role="dialog"]')) return;
                            el.classList.remove('form-control-sm', 'mdl-textfield__input', 'form-control');
                            el.classList.add('p-inputtext', 'p-component', 'w-full', 'border-round-3xl');
                            el.setAttribute('data-pc-name', 'inputtext');
                            el.setAttribute('data-pc-section', 'root');
                            if (el.value && el.value.trim() !== '') el.classList.add('p-filled');
                            var wrapper = el.closest('.mdl-textfield, .form-group, .mdl-cell');
                            if (wrapper) {
                                wrapper.classList.remove('mdl-textfield', 'mdl-js-textfield', 'mdl-textfield--floating-label', 'is-upgraded', 'is-dirty');
                                var lbl = wrapper.querySelector('label:not(.mdl-switch):not(.rc-pv-switch-label)');
                                if (lbl && !lbl.closest('.capability, #rcModernSensorSelector, .SumoSelect, .p-multiselect')) {
                                    lbl.classList.remove('mdl-textfield__label');
                                    lbl.classList.add('font-bold', 'pl-2', 'mb-1', 'flex', 'align-items-center');
                                }
                            }
                        });

                        if (window.initHubitatPrimeSwitches) {
                            window.initHubitatPrimeSwitches(document);
                        }
                        if (window.initHubitatPrimeDropdowns) {
                            window.initHubitatPrimeDropdowns(document);
                        }

                        var nativeRegenBtn = null;
                        document.querySelectorAll('.rc-config-section-card button, .rc-config-section-card input[type="button"], .rc-config-section-card input[type="submit"]').forEach(function(btn) {
                            if (btn.id === 'proxyRegenerateOAuthBtn' || btn.closest('.capability, #rcModernSensorSelector')) return;
                            var bTxt = ((btn.getAttribute('name') || '') + ' ' + (btn.getAttribute('value') || '') + ' ' + (btn.innerText || btn.textContent || '')).toLowerCase();
                            if (bTxt.indexOf('regeneratetokenbtn') !== -1 || bTxt.indexOf('regenerate oauth token') !== -1) {
                                nativeRegenBtn = btn;
                                var cell = btn.closest('.mdl-cell');
                                if (cell && !cell.querySelector('#proxyRegenerateOAuthBtn')) {
                                    cell.classList.add('native-config-hidden');
                                    cell.style.setProperty('display', 'none', 'important');
                                } else {
                                    btn.classList.add('native-config-hidden');
                                    btn.style.setProperty('display', 'none', 'important');
                                }
                            }
                        });
                        var proxyRegenBtn = document.getElementById('proxyRegenerateOAuthBtn');
                        if (proxyRegenBtn && !proxyRegenBtn._hasRegenListener) {
                            proxyRegenBtn._hasRegenListener = true;
                            proxyRegenBtn.addEventListener('click', function(e) {
                                e.preventDefault();
                                e.stopPropagation();
                                if (nativeRegenBtn) {
                                    nativeRegenBtn.click();
                                }
                            });
                        }
                    } finally {
                        isMutating = false;
                    }
                }

                if (document.readyState === 'loading') {
                    document.addEventListener('DOMContentLoaded', applyBootstrapStyling);
                } else {
                    applyBootstrapStyling();
                }
                window.addEventListener('load', function() {
                    applyBootstrapStyling();
                    setTimeout(startHubitatCapabilityPreload, 40);
                });
                setTimeout(applyBootstrapStyling, 50);
                setTimeout(applyBootstrapStyling, 200);
                setTimeout(applyBootstrapStyling, 600);

                if (window.MutationObserver) {
                    var rafPending = false;
                    var observer = new MutationObserver(function() {
                        if (isMutating || rafPending) return;
                        rafPending = true;
                        requestAnimationFrame(function() {
                            rafPending = false;
                            applyBootstrapStyling();
                        });
                    });
                    observer.observe(document.body, { childList: true, subtree: true });
                }
    """
}

String renderInlineRetentionValidation() {
    return getCachedStaticString("inlineRetentionValidation") {
        """
        <script>
            (function() {
                function setupValidation() {
                    const input = document.querySelector('input[name="settings[retentionDays]"]') || document.querySelector('input[name="retentionDays"]');
                    const form = input ? input.closest('form') : document.querySelector('form');
                    if (!input) return;

                    if (form) form.setAttribute('novalidate', 'true');
                    input.addEventListener('invalid', function(e) { e.preventDefault(); });

                    function getActionButtons() {
                        return document.querySelectorAll('input[name*="action"], button[name*="action"], input[type="submit"], button[type="submit"], .mdl-button--primary, #Done');
                    }

                    function validate() {
                        const raw = input.value.trim();
                        const val = Number(raw);
                        const isInvalid = raw === '' || isNaN(val) || !Number.isInteger(val) || val < 1 || val > 3650;
                        const buttons = getActionButtons();

                        if (isInvalid) {
                            input.classList.add('p-invalid');

                            buttons.forEach(btn => {
                                btn.disabled = true;
                                btn.setAttribute('disabled', 'disabled');
                                btn.classList.add('p-disabled');
                            });
                        } else {
                            input.classList.remove('p-invalid');

                            buttons.forEach(btn => {
                                btn.disabled = false;
                                btn.removeAttribute('disabled');
                                btn.classList.remove('p-disabled');
                            });
                        }
                    }

                    ['input', 'keyup', 'change', 'paste', 'blur'].forEach(evt => {
                        input.addEventListener(evt, validate);
                    });

                    validate();
                }

                if (document.readyState === 'loading') {
                    document.addEventListener('DOMContentLoaded', setupValidation);
                } else {
                    setupValidation();
                }
            })();
        </script>
        """
    }
}

Boolean isAppDisabled() {
    return (settings?.enableCollection == false) || (app.hasProperty("disabled") && app.disabled == true)
}

void installed() {
    debugLog("installed() called.")
    if (!state.accessToken) {
        try {
            createAccessToken()
        } catch (Exception ignored) {}
    }
    initialize()
}

void updated() {
    debugLog("updated() called.")
    flushWriteBuffer()
    if (!state.accessToken) {
        try {
            createAccessToken()
        } catch (Exception ignored) {}
    }
    unschedule()
    unsubscribe()
    initialize()
}

void initialize() {
    debugLog("initialize() started.")
    flushWriteBuffer()
    MEMORY_CACHE.clear()
    HYBRID_EVENT_WINDOW.clear()
    if (state.knownDates == null) state.knownDates = []
    if (state.nextViewId == null) state.nextViewId = 1
    state.remove("pendingAnnotations")

    subscribe(location, "systemStart", "handleSystemStart")

    if (isAppDisabled()) {
        state.lastSubscribedSig = "false::"
        debugLog("App is disabled or data collection is turned off. Schedulers and sensor subscriptions stopped.")
        return
    }

    subscribeSensorDevices()
    state.lastSubscribedSig = "true::${buildActiveMetricOptions().keySet().join(',')}"

    String pollCron = "0 * * ? * *"
    schedule(pollCron, "takeMeasurement")
    schedule("0 2 0 * * ?", "nightlyGzipCleanup")
    debugLog("Hybrid collection active: sensor events subscribed + takeMeasurement on '${pollCron}', nightlyGzipCleanup on '0 2 0 * * ?'")

    nightlyGzipCleanup()
    takeMeasurement()
}

void subscribeSensorDevices() {
    int subCount = 0
    SENSOR_CAPABILITY_CATALOG.each { Map cat ->
        String inputName = cat.input as String
        String attrName = cat.attr as String
        def devList = (settings != null) ? settings[inputName] : null
        if (devList) {
            subscribe(devList, attrName, "handleSensorEvent")
            subCount += (devList instanceof Collection ? ((Collection) devList).size() : 1)
        }
    }
    debugLog("Subscribed to ${subCount} sensor capability stream(s) for hybrid capture.")
}

Double parseNumericSensorValue(def rawVal) {
    if (rawVal == null) return null
    if (rawVal instanceof Number) {
        double d = ((Number) rawVal).doubleValue()
        return (Double.isNaN(d) || Double.isInfinite(d)) ? null : d
    }
    String s = rawVal.toString().trim()
    if (!s) return null
    try {
        double d = Double.parseDouble(s)
        return (Double.isNaN(d) || Double.isInfinite(d)) ? null : d
    } catch (Exception ignored) {
        java.util.regex.Matcher m = (s =~ LEADING_NUMBER_PATTERN)
        if (m.find()) {
            try {
                double d2 = Double.parseDouble(m.group(1))
                return (Double.isNaN(d2) || Double.isInfinite(d2)) ? null : d2
            } catch (Exception ignored2) {}
        }
    }
    return null
}

Number compactMetricNumOrNull(def rawVal, int decimals = 2) {
    Double parsed = parseNumericSensorValue(rawVal)
    if (parsed == null) return null
    double d = parsed.round(decimals)
    if (d == 0.0d) return 0
    if (d == Math.rint(d)) return (long) d
    return d
}

synchronized void recordHybridWindowEvent(String key, double dVal, long nowTime) {
    Map prev = HYBRID_EVENT_WINDOW.get(key)
    if (prev == null) {
        HYBRID_EVENT_WINDOW.put(key, [min: dVal, max: dVal, latest: dVal, count: 1, epoch: nowTime])
    } else {
        double nextMin = Math.min(prev.min as Double, dVal)
        double nextMax = Math.max(prev.max as Double, dVal)
        int nextCount = ((prev.count ?: 0) as Integer) + 1
        HYBRID_EVENT_WINDOW.put(key, [min: nextMin, max: nextMax, latest: dVal, count: nextCount, epoch: nowTime])
    }
}

void handleSensorEvent(evt) {
    if (isAppDisabled()) return
    String devId = evt?.deviceId?.toString()?.trim()
    String attr = evt?.name?.toString()?.trim()
    if (!devId || !attr) return
    Double dVal = parseNumericSensorValue(evt?.value)
    if (dVal == null) return

    String key = "s_${devId}_${attr}"
    long nowTime = now()
    recordHybridWindowEvent(key, dVal, nowTime)

    Number compactVal = compactMetricNumOrNull(dVal, 2)
    Map cachedLatest = MEMORY_CACHE.get("latestMetrics")
    if (cachedLatest?.data instanceof Map && compactVal != null) {
        TimeZone tz = location.timeZone ?: TimeZone.getDefault()
        String tsLabel = new Date(nowTime).format("MM/dd HH:mm", tz)
        Map updated = new LinkedHashMap((Map) cachedLatest.data)
        updated[key] = compactVal
        updated.lastRead = tsLabel
        MEMORY_CACHE.put("latestMetrics", [time: nowTime, data: updated])
    }
    debugLog("Hybrid sensor event captured: ${key} = ${dVal}")
}

void handleSystemStart(evt) {
    runIn(30, "nightlyGzipCleanup")
}

// Legacy v1 schedule/subscription cleanup stubs (auto-unregisters if upgrading without re-saving configPage)
void pollHubAnnotationsAsync() {
    try { unschedule("pollHubAnnotationsAsync") } catch (Exception ignored) {}
}

void handleCloudBackup(evt) {
    try { unsubscribe(location, "cloudBackup") } catch (Exception ignored) {}
}

void handleModeChange(evt) {
    try { unsubscribe(location, "mode") } catch (Exception ignored) {}
}

Boolean writeHubFileDirect(String fileName, byte[] fileBytes) {
    if (!isSafeFilename(fileName)) {
        log.error("[Hub Sensor Graphing] Security reject: writeHubFileDirect invalid filename '${fileName}'")
        return false
    }
    try {
        uploadHubFile(fileName, fileBytes)
        if (fileName.endsWith(".json") && !fileName.endsWith(".json.gz") && fileBytes != null) {
            MEMORY_CACHE.put("activeDayFileBytes", [fileName: fileName, bytes: fileBytes])
        }
        Map cachedFiles = MEMORY_CACHE.get("hubFileNames")
        if (cachedFiles?.data instanceof List) {
            List<String> list = new ArrayList<String>((List<String>) cachedFiles.data)
            if (!list.contains(fileName)) {
                list << fileName
                MEMORY_CACHE.put("hubFileNames", [time: cachedFiles.time ?: now(), data: list])
                state.cachedHubFiles = list
            }
        }
        debugLog("writeHubFileDirect: Successfully wrote ${fileName} (${fileBytes?.length ?: 0} bytes)")
        return true
    } catch (Exception e) {
        log.error("[Hub Sensor Graphing] writeHubFileDirect failed for ${fileName}: ${e.message}")
        return false
    }
}

Boolean writeHubFileDirect(String fileName, String fileContent) {
    try {
        return writeHubFileDirect(fileName, fileContent.getBytes("UTF-8"))
    } catch (Exception e) {
        log.error("[Hub Sensor Graphing] writeHubFileDirect string failed for ${fileName}: ${e.message}")
        return false
    }
}

Boolean appendHubFileDirect(String fileName, byte[] newEntryBytes) {
    if (!isSafeFilename(fileName)) {
        log.error("[Hub Sensor Graphing] Security reject: appendHubFileDirect invalid filename '${fileName}'")
        return false
    }
    ByteArrayOutputStream baos = null
    try {
        byte[] existingBytes = null
        Map cachedDay = MEMORY_CACHE.get("activeDayFileBytes")
        if (cachedDay != null && cachedDay.fileName == fileName && cachedDay.bytes instanceof byte[]) {
            existingBytes = (byte[]) cachedDay.bytes
        } else {
            try {
                existingBytes = downloadHubFile(fileName)
            } catch (Exception ignored) {}
        }

        int initialCap = (existingBytes != null ? existingBytes.length : 0) + newEntryBytes.length + 2
        baos = new ByteArrayOutputStream(initialCap)
        if (existingBytes != null && existingBytes.length > 0) {
            baos.write(existingBytes)
            if (existingBytes[existingBytes.length - 1] != (byte) 0x0A) {
                baos.write((byte) 0x0A)
            }
        }
        baos.write(newEntryBytes)
        baos.flush()
        byte[] combinedBytes = baos.toByteArray()
        Boolean res = writeHubFileDirect(fileName, combinedBytes)
        debugLog("appendHubFileDirect: Appended ${newEntryBytes.length} bytes to ${fileName} (status: ${res})")
        return res
    } catch (Exception e) {
        log.error("[Hub Sensor Graphing] appendHubFileDirect failed for ${fileName}: ${e.message}")
        return false
    } finally {
        if (baos != null) {
            try { baos.close() } catch (Exception ignored) {}
        }
    }
}

synchronized Boolean bufferOrFlushMetricLine(String fileName, String entryJsonLine, Boolean forceFlush = false) {
    List<String> buf = WRITE_BUFFER.get(fileName)
    if (buf == null) {
        buf = new ArrayList<String>()
        WRITE_BUFFER.put(fileName, buf)
    }
    buf.add(entryJsonLine)

    int flushThreshold = 5
    if (forceFlush || buf.size() >= flushThreshold) {
        flushWriteBufferForFile(fileName)
        return true
    }
    return false
}

synchronized void flushWriteBufferForFile(String fileName) {
    List<String> buf = WRITE_BUFFER.remove(fileName)
    if (buf != null && !buf.isEmpty()) {
        String combined = buf.join("")
        appendHubFileDirect(fileName, combined.getBytes("UTF-8"))
    }
}

synchronized void flushWriteBuffer() {
    Map cachedLatest = MEMORY_CACHE.get("latestMetrics")
    if (cachedLatest?.data instanceof Map) {
        state.latestMetrics = (Map) cachedLatest.data
    }
    if (WRITE_BUFFER.isEmpty()) return
    List<String> keys = new ArrayList<String>(WRITE_BUFFER.keySet())
    keys.each { String fName ->
        flushWriteBufferForFile(fName)
    }
}

List<String> getBufferedLinesForToday() {
    try {
        TimeZone tz = location.timeZone ?: TimeZone.getDefault()
        String todayRaw = "rc_sensor_metrics_${new Date(now()).format('yyyy-MM-dd', tz)}.json"
        List<String> buf = WRITE_BUFFER.get(todayRaw)
        if (buf != null && !buf.isEmpty()) {
            synchronized (buf) {
                return new ArrayList<String>(buf)
            }
        }
    } catch (Exception ignored) {}
    return []
}

void deleteHubFileDirect(String fileName) {
    if (!isSafeFilename(fileName)) {
        log.error("[Hub Sensor Graphing] Security reject: deleteHubFileDirect invalid filename '${fileName}'")
        return
    }
    try {
        WRITE_BUFFER.remove(fileName)
        Map cachedDay = MEMORY_CACHE.get("activeDayFileBytes")
        if (cachedDay != null && cachedDay.fileName == fileName) {
            MEMORY_CACHE.remove("activeDayFileBytes")
        }
        deleteHubFile(fileName)
        Map cachedFiles = MEMORY_CACHE.get("hubFileNames")
        if (cachedFiles?.data instanceof List) {
            List<String> list = new ArrayList<String>((List<String>) cachedFiles.data)
            if (list.remove(fileName)) {
                MEMORY_CACHE.put("hubFileNames", [time: cachedFiles.time ?: now(), data: list])
                state.cachedHubFiles = list
            }
        }
        debugLog("deleteHubFileDirect: Deleted ${fileName}")
    } catch (Exception e) {
        debugLog("deleteHubFileDirect failed for ${fileName}: ${e.message}")
    }
}

List<String> getActualHubFiles(Boolean forceRefresh = false) {
    long nowTime = now()
    if (!forceRefresh) {
        Map cachedFiles = MEMORY_CACHE.get("hubFileNames")
        if (cachedFiles != null && (nowTime - (cachedFiles.time as Long)) < 3600000L && cachedFiles.data instanceof List) {
            return new ArrayList<String>((List<String>) cachedFiles.data)
        }
        if (state.cachedHubFiles instanceof List && !((List) state.cachedHubFiles).isEmpty()) {
            List<String> restored = new ArrayList<String>((List<String>) state.cachedHubFiles)
            TimeZone tz = location.timeZone ?: TimeZone.getDefault()
            String todayRaw = "rc_sensor_metrics_${new Date(nowTime).format('yyyy-MM-dd', tz)}.json"
            if (WRITE_BUFFER.containsKey(todayRaw) && !restored.contains(todayRaw)) {
                restored << todayRaw
            }
            MEMORY_CACHE.put("hubFileNames", [time: nowTime, data: restored])
            return restored
        }
    }
    List<String> fileNames = []
    try {
        List hubFileList = getHubFiles()
        if (hubFileList && hubFileList instanceof List) {
            hubFileList.each { f ->
                if (f && f.name && isSafeFilename(f.name.toString())) {
                    fileNames << f.name.toString()
                }
            }
            state.cachedHubFiles = fileNames
            MEMORY_CACHE.put("hubFileNames", [time: nowTime, data: fileNames])
        }
    } catch (Exception ignored) {}
    return fileNames
}

List<String> getStoredDates(Boolean forceRefresh = false, List<String> preloadedFiles = null) {
    if (!forceRefresh && state.knownDates && state.knownDates instanceof List && !state.knownDates.isEmpty()) {
        TimeZone tz = location.timeZone ?: TimeZone.getDefault()
        String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
        String todayRaw = "rc_sensor_metrics_${todayStr}.json"
        if (WRITE_BUFFER.containsKey(todayRaw) && !state.knownDates.contains(todayStr)) {
            state.knownDates << todayStr
            state.knownDates.sort()
        }
        return (List<String>) state.knownDates
    }
    Set<String> dateSet = new HashSet<String>()
    List<String> files = (preloadedFiles != null) ? preloadedFiles : getActualHubFiles(forceRefresh)
    files.each { String fName ->
        java.util.regex.Matcher m = (fName =~ METRIC_FILE_PATTERN)
        if (m.find()) {
            dateSet.add(m.group(1))
        }
    }
    WRITE_BUFFER.keySet().each { String fName ->
        java.util.regex.Matcher m = (fName =~ METRIC_FILE_PATTERN)
        if (m.find()) {
            dateSet.add(m.group(1))
        }
    }
    List<String> sorted = dateSet.toList().sort()
    state.knownDates = sorted
    debugLog("getStoredDates: Refreshed. Found ${sorted.size()} date(s).")
    return sorted
}

byte[] gzipCompressBytes(byte[] inputBytes) {
    if (!inputBytes || inputBytes.length == 0) return new byte[0]
    ByteArrayOutputStream baos = null
    java.util.zip.GZIPOutputStream gzos = null
    ByteArrayInputStream bais = null
    try {
        int initSize = Math.max((int)(inputBytes.length / 2) + 64, 128)
        baos = new ByteArrayOutputStream(initSize)
        gzos = new java.util.zip.GZIPOutputStream(baos)
        bais = new ByteArrayInputStream(inputBytes)
        byte[] buffer = new byte[4096]
        int len
        while ((len = bais.read(buffer)) > 0) {
            gzos.write(buffer, 0, len)
        }
        gzos.finish()
        gzos.flush()
        return baos.toByteArray()
    } finally {
        if (gzos != null) try { gzos.close() } catch (Exception ignored) {}
        if (bais != null) try { bais.close() } catch (Exception ignored) {}
        if (baos != null) try { baos.close() } catch (Exception ignored) {}
    }
}

byte[] gzipDecompressBytes(byte[] compressedBytes, int maxOutputBytes = 20971520) {
    if (!compressedBytes || compressedBytes.length == 0) return new byte[0]
    ByteArrayInputStream bais = null
    java.util.zip.GZIPInputStream gzis = null
    ByteArrayOutputStream baos = null
    try {
        bais = new ByteArrayInputStream(compressedBytes)
        gzis = new java.util.zip.GZIPInputStream(bais)
        int initCap = Math.min(Math.max(compressedBytes.length * 3, 512), 1048576)
        baos = new ByteArrayOutputStream(initCap)
        byte[] buffer = new byte[4096]
        int totalRead = 0
        int len
        while ((len = gzis.read(buffer)) > 0) {
            totalRead += len
            if (totalRead > maxOutputBytes) {
                log.warn("[Hub Sensor Graphing] gzipDecompressBytes aborted: decompressed payload exceeded ${maxOutputBytes} bytes limit")
                return new byte[0]
            }
            baos.write(buffer, 0, len)
        }
        return baos.toByteArray()
    } finally {
        if (gzis != null) try { gzis.close() } catch (Exception ignored) {}
        if (bais != null) try { bais.close() } catch (Exception ignored) {}
        if (baos != null) try { baos.close() } catch (Exception ignored) {}
    }
}

void nightlyGzipCleanup() {
    if (isAppDisabled()) {
        debugLog("nightlyGzipCleanup skipped: App or collection is disabled.")
        return
    }
    try {
        flushWriteBuffer()
        TimeZone tz = location.timeZone ?: TimeZone.getDefault()
        long nowTime = now()
        String todayStr = new Date(nowTime).format("yyyy-MM-dd", tz)
        debugLog("nightlyGzipCleanup started. Today is: ${todayStr}")

        List<String> files = new ArrayList<String>(getActualHubFiles(true))
        files.each { String fName ->
            Boolean isTarget = fName.startsWith("rc_sensor_metrics_") && fName.endsWith(".json") && !fName.endsWith(".json.gz")
            if (isTarget) {
                String dateStr = fName.replace("rc_sensor_metrics_", "").replace(".json", "")
                if (dateStr.length() == 10 && dateStr < todayStr) {
                    String gzJsonName = "rc_sensor_metrics_${dateStr}.json.gz"
                    byte[] rawBytes = null
                    try {
                        rawBytes = downloadHubFile(fName)
                    } catch (Exception dlEx) {
                        debugLog("nightlyGzipCleanup: Skipped missing or unreadable file ${fName}: ${dlEx.message}")
                    }
                    if (rawBytes != null && rawBytes.length > 0) {
                        byte[] payloadBytes = rawBytes
                        try {
                            String rawText = new String(rawBytes, "UTF-8")
                            List<Map> records = parseMetricRecordsFromText(rawText, false)
                            String columnarJson = buildColumnarDeltaJson(records)
                            if (columnarJson) {
                                payloadBytes = columnarJson.getBytes("UTF-8")
                            }
                        } catch (Exception ignored) {}
                        byte[] compressed = gzipCompressBytes(payloadBytes)
                        if (compressed && compressed.length > 0) {
                            Boolean uploaded = writeHubFileDirect(gzJsonName, compressed)
                            if (uploaded) {
                                deleteHubFileDirect(fName)
                                debugLog("Columnar GZIP compressed ${fName} (${rawBytes.length}B -> ${compressed.length}B)")
                            }
                        }
                    }
                }
            }
        }

        Integer days = Math.min(Math.max((settings?.retentionDays != null ? settings?.retentionDays : 365) as Integer, 1), 3650)
        long cutoffEpoch = nowTime - (days * 24L * 60L * 60L * 1000L)
        String cutoffDateStr = new Date(cutoffEpoch).format("yyyy-MM-dd", tz)

        List<String> storedDates = new ArrayList<String>(getStoredDates(true))
        storedDates.each { String d ->
            if (d < cutoffDateStr) {
                deleteHubFileDirect("rc_sensor_metrics_${d}.json")
                deleteHubFileDirect("rc_sensor_metrics_${d}.json.gz")
                debugLog("Retention policy purged data files for ${d}")
            }
        }
        state.knownDates = []
        getStoredDates(true)
    } catch (Exception e) {
        log.error("[Hub Sensor Graphing] nightlyGzipCleanup exception: ${e.message}")
    }
}

void clearAllDataFiles() {
    debugLog("UI Action: Clearing all stored sensor files...")
    WRITE_BUFFER.clear()
    HYBRID_EVENT_WINDOW.clear()
    List<String> dates = getStoredDates(true)
    int deletedCount = 0
    dates.each { String d ->
        deleteHubFileDirect("rc_sensor_metrics_${d}.json")
        deleteHubFileDirect("rc_sensor_metrics_${d}.json.gz")
        deletedCount++
    }
    state.knownDates = []
    state.cachedHubFiles = []
    state.remove("pendingAnnotations")
    state.latestMetrics = [:]
    MEMORY_CACHE.clear()
    debugLog("Storage reset complete: Purged files for ${deletedCount} date(s).")
    if (!isAppDisabled()) {
        takeMeasurement()
    }
}

def handleApiClear() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, text: "Unauthorized")
    }
    clearAllDataFiles()
    return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: true]))
}

Map buildSparseMetricRecord(Map obj, Boolean filterDisabled = false) {
    long epochVal = (obj.e != null ? obj.e : (obj.epoch ?: 0)) as Long
    Map rec = new LinkedHashMap()
    rec.e = epochVal

    Set<String> activeKeys = filterDisabled ? buildActiveMetricOptions().keySet() : null
    obj.each { k, rawVal ->
        String keyStr = k?.toString()
        if (isSensorMetricKey(keyStr) && rawVal != null) {
            if (!filterDisabled || activeKeys.contains(keyStr)) {
                Number v = compactMetricNumOrNull(rawVal, 2)
                if (v != null) {
                    rec[keyStr] = v
                }
            }
        }
    }
    return rec
}

List<Map> expandColumnarRecordMap(Map colObj, Boolean filterDisabled = false) {
    if (colObj == null || colObj.v != 2 || !(colObj.e instanceof List)) return []
    List eArr = (List) colObj.e
    int n = eArr.size()
    if (n == 0) return []
    int scale = Math.max((colObj.s ?: 100) as Integer, 1)

    List<String> sensorKeys = []
    colObj.each { k, v ->
        String ks = k?.toString()
        if (isSensorMetricKey(ks) && (v instanceof List)) {
            sensorKeys << ks
        }
    }

    Map<String, Long> curVals = [:]
    sensorKeys.each { String k -> curVals[k] = 0L }
    long curE = 0L
    List<Map> out = new ArrayList<Map>(n)
    for (int i = 0; i < n; i++) {
        curE += ((eArr[i] ?: 0) as Long)
        Map row = new LinkedHashMap()
        row.e = curE
        sensorKeys.each { String k ->
            List mArr = (List) colObj[k]
            if (mArr != null && i < mArr.size()) {
                def deltaItem = mArr[i]
                if (deltaItem != null) {
                    long nextVal = (curVals[k] ?: 0L) + (deltaItem as Long)
                    curVals[k] = nextVal
                    if (scale == 1) {
                        row[k] = nextVal
                    } else {
                        double d = ((double) nextVal) / ((double) scale)
                        row[k] = (d == 0.0d) ? 0 : ((d == Math.rint(d)) ? (long) d : d)
                    }
                }
            }
        }
        out.add(filterDisabled ? buildSparseMetricRecord(row, true) : row)
    }
    return out
}

List<Map> parseMetricRecordsFromText(String text, Boolean filterDisabled = false) {
    if (!text) return []
    String trimmed = text.trim()
    if (!trimmed) return []
    groovy.json.JsonSlurper slurper = new groovy.json.JsonSlurper()
    List<Map> records = new ArrayList<Map>()
    if (trimmed.startsWith("[")) {
        try {
            def parsedArr = slurper.parseText(trimmed)
            if (parsedArr instanceof List) {
                parsedArr.each { item ->
                    if (item instanceof Map && (item.e != null || item.epoch != null)) {
                        records.add(buildSparseMetricRecord((Map) item, filterDisabled))
                    }
                }
                return records
            }
        } catch (Exception ignored) {}
    }
    trimmed.readLines().each { String line ->
        String l = line.trim()
        if (l.endsWith(",")) l = l.substring(0, l.length() - 1).trim()
        if (l.startsWith("{") && l.endsWith("}")) {
            try {
                def obj = slurper.parseText(l)
                if (obj instanceof Map) {
                    Map m = (Map) obj
                    if (m.v == 2 && m.e instanceof List) {
                        records.addAll(expandColumnarRecordMap(m, filterDisabled))
                    } else if (m.e != null || m.epoch != null) {
                        records.add(buildSparseMetricRecord(m, filterDisabled))
                    }
                }
            } catch (Exception ignored) {}
        }
    }
    return records
}

String buildColumnarDeltaJson(List<Map> records) {
    if (!records || records.isEmpty()) return ""
    Map<Long, Map> byEpoch = new TreeMap<Long, Map>()
    records.each { Map r ->
        Long ep = (r?.e != null ? r.e : r?.epoch) as Long
        if (ep != null && ep > 0L) {
            byEpoch.put(ep, r)
        }
    }
    List<Map> sorted = new ArrayList<Map>(byEpoch.values())
    int n = sorted.size()
    if (n == 0) return ""

    List<Long> eDeltas = new ArrayList<Long>(n)
    long prevE = 0L
    Set<String> allSensorKeys = new LinkedHashSet<String>()
    for (int i = 0; i < n; i++) {
        Map row = sorted[i]
        long curE = row.e as Long
        eDeltas.add(i == 0 ? curE : (curE - prevE))
        prevE = curE
        row.keySet().each { k ->
            String ks = k?.toString()
            if (isSensorMetricKey(ks)) allSensorKeys.add(ks)
        }
    }

    int scale = 100
    Map colObj = new LinkedHashMap()
    colObj.v = 2
    colObj.s = scale
    colObj.n = n
    colObj.e = eDeltas

    allSensorKeys.each { String k ->
        List deltas = new ArrayList(n)
        boolean hasAny = false
        long prevV = 0L
        for (int i = 0; i < n; i++) {
            def rawV = sorted[i][k]
            Double dVal = parseNumericSensorValue(rawV)
            if (dVal != null) {
                long sv = Math.round(dVal * scale)
                deltas.add(hasAny ? (sv - prevV) : sv)
                prevV = sv
                hasAny = true
            } else {
                deltas.add(null)
            }
        }
        if (hasAny) {
            colObj[k] = deltas
        }
    }

    return groovy.json.JsonOutput.toJson(colObj)
}

def handleApiUploadMetricFile() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, text: "Unauthorized")
    }
    try {
        flushWriteBuffer()
        def reqData = request.JSON
        String fName = reqData?.name as String
        String fContent = reqData?.content as String

        if (!isMetricFilename(fName) || fContent == null || fContent.length() > 10485760) {
            log.warn("[Hub Sensor Graphing] Rejected upload for invalid filename or oversized payload: ${fName}")
            return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Invalid sensor file or size limit exceeded"]))
        }

        List<Map> records = parseMetricRecordsFromText(fContent, false)
        if (!records || records.isEmpty()) {
            return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "No valid sensor records in payload"]))
        }

        Boolean ok = false
        java.util.regex.Matcher m = (fName =~ METRIC_FILE_PATTERN)
        if (m.matches()) {
            String dateStr = m.group(1)
            TimeZone tz = location.timeZone ?: TimeZone.getDefault()
            String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
            ok = saveMetricRecordsForDate(dateStr, records, todayStr)
            if (state.knownDates == null) state.knownDates = []
            if (ok && !state.knownDates.contains(dateStr)) {
                state.knownDates << dateStr
                state.knownDates.sort()
            }
        }
        return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: ok]))
    } catch (Exception e) {
        log.error("[Hub Sensor Graphing] handleApiUploadMetricFile exception: ${e.message}")
    }
    return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false]))
}

String readMetricFileTextForDate(String dateStr) {
    if (!dateStr || !(dateStr ==~ /^\d{4}-\d{2}-\d{2}$/)) {
        return ""
    }
    TimeZone tz = location.timeZone ?: TimeZone.getDefault()
    String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
    String rawName = "rc_sensor_metrics_${dateStr}.json"
    String gzName = "rc_sensor_metrics_${dateStr}.json.gz"
    String content = ""

    try {
        Map cachedDay = MEMORY_CACHE.get("activeDayFileBytes")
        if (cachedDay != null && cachedDay.fileName == rawName && cachedDay.bytes instanceof byte[]) {
            content = new String((byte[]) cachedDay.bytes, "UTF-8")
        } else {
            byte[] rawBytes = null
            try {
                rawBytes = downloadHubFile(rawName)
            } catch (Exception ignored) {}
            if (rawBytes != null && rawBytes.length > 0) {
                content = new String(rawBytes, "UTF-8")
            } else {
                byte[] gzBytes = null
                try {
                    gzBytes = downloadHubFile(gzName)
                } catch (Exception ignored) {}
                if (gzBytes != null && gzBytes.length > 0) {
                    byte[] decomp = gzipDecompressBytes(gzBytes)
                    if (decomp != null && decomp.length > 0) {
                        content = new String(decomp, "UTF-8")
                    }
                }
            }
        }
    } catch (Exception e) {
        debugLog("readMetricFileTextForDate error for ${dateStr}: ${e.message}")
    }

    if (dateStr == todayStr) {
        List<String> buffered = getBufferedLinesForToday()
        if (buffered && !buffered.isEmpty()) {
            String bufText = buffered.join("")
            if (content && !content.endsWith("\n")) {
                content += "\n"
            }
            content = (content ?: "") + bufText
        }
    }
    return content ?: ""
}

def handleApiGetMetricFile() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, text: "Unauthorized")
    }
    String dateStr = (params.date ?: "").toString().trim()
    if (!dateStr && params.name) {
        java.util.regex.Matcher m = (params.name.toString() =~ METRIC_FILE_PATTERN)
        if (m.matches()) dateStr = m.group(1)
    }
    String text = readMetricFileTextForDate(dateStr)
    return render(contentType: "text/plain", data: text)
}

Boolean saveMetricRecordsForDate(String dateStr, List<Map> records, String todayStr) {
    if (!dateStr || !records || records.isEmpty()) return false
    String rawName = "rc_sensor_metrics_${dateStr}.json"
    String gzName = "rc_sensor_metrics_${dateStr}.json.gz"
    if (dateStr < todayStr) {
        String columnarJson = buildColumnarDeltaJson(records)
        if (!columnarJson) return false
        byte[] rawBytes = columnarJson.getBytes("UTF-8")
        byte[] compressed = gzipCompressBytes(rawBytes)
        if (compressed && compressed.length > 0) {
            Boolean ok = writeHubFileDirect(gzName, compressed)
            if (ok) deleteHubFileDirect(rawName)
            return ok
        } else {
            Boolean ok = writeHubFileDirect(rawName, rawBytes)
            if (ok) deleteHubFileDirect(gzName)
            return ok
        }
    } else {
        Map<Long, Map> byEpoch = new TreeMap<Long, Map>()
        records.each { Map r ->
            Long ep = r.e as Long
            if (ep != null && ep > 0L) byEpoch.put(ep, r)
        }
        StringBuilder sb = new StringBuilder(byEpoch.size() * 96)
        byEpoch.values().each { Map r ->
            sb.append(groovy.json.JsonOutput.toJson(r)).append("\n")
        }
        Boolean ok = writeHubFileDirect(rawName, sb.toString())
        if (ok) deleteHubFileDirect(gzName)
        return ok
    }
}

Map importSensorHistoryRetroactively() {
    flushWriteBuffer()
    List<Map> specs = buildActiveSensorSpecs()
    if (specs.isEmpty()) {
        return [importedPoints: 0, daysUpdated: 0]
    }

    TimeZone tz = location.timeZone ?: TimeZone.getDefault()
    long nowTime = now()
    String todayStr = new Date(nowTime).format("yyyy-MM-dd", tz)
    int retDays = Math.min(Math.max((settings?.retentionDays != null ? settings.retentionDays : 365) as Integer, 1), 3650)
    int lookbackDays = Math.min(retDays, 90)
    Date startDate = new Date(nowTime - (lookbackDays * 86400000L))

    // dateStr -> (minuteEpoch -> (sensorKey -> [min, max, latest, count]))
    Map<String, Map<Long, Map<String, Map>>> bucketByDate = new TreeMap<String, Map<Long, Map<String, Map>>>()

    specs.each { Map spec ->
        def dev = spec.dev
        String attr = spec.attr as String
        String key = spec.key as String
        if (!dev || !attr) return
        def evts = null
        try {
            evts = dev.eventsSince(startDate, [max: 2000])
        } catch (Exception ignored) {
            try { evts = dev.eventsSince(startDate) } catch (Exception ignored2) {}
        }
        if (!evts) return

        List<Map> cleanEvts = []
        evts.each { evt ->
            if (evt?.name?.toString() != attr) return
            long ep = (evt?.unixTime ?: evt?.date?.time ?: 0L) as Long
            if (ep <= 0L) return
            Double dVal = parseNumericSensorValue(evt?.value)
            if (dVal != null) {
                cleanEvts << [ep: ep, val: dVal]
            }
        }
        cleanEvts.sort { a, b -> (a.ep as Long) <=> (b.ep as Long) }

        cleanEvts.each { Map ce ->
            long ep = ce.ep as Long
            double dVal = ce.val as Double
            long minEp = ((long)(ep / 60000L)) * 60000L
            String dStr = new Date(minEp).format("yyyy-MM-dd", tz)
            Map<Long, Map<String, Map>> dayMap = bucketByDate.get(dStr)
            if (dayMap == null) {
                dayMap = new TreeMap<Long, Map<String, Map>>()
                bucketByDate.put(dStr, dayMap)
            }
            Map<String, Map> slotMap = dayMap.get(minEp)
            if (slotMap == null) {
                slotMap = new LinkedHashMap<String, Map>()
                dayMap.put(minEp, slotMap)
            }
            Map prev = slotMap.get(key)
            if (prev == null) {
                slotMap.put(key, [min: dVal, max: dVal, latest: dVal, count: 1])
            } else {
                slotMap.put(key, [
                    min   : Math.min(prev.min as Double, dVal),
                    max   : Math.max(prev.max as Double, dVal),
                    latest: dVal,
                    count : ((prev.count as Integer) + 1)
                ])
            }
        }
    }

    if (bucketByDate.isEmpty()) {
        return [importedPoints: 0, daysUpdated: 0]
    }

    Map<String, Integer> decimalsByKey = [:]
    specs.each { Map s -> decimalsByKey[s.key as String] = (s.decimals ?: 2) as Integer }

    Map<String, Number> carriedValues = [:]
    int importedPoints = 0
    int daysUpdated = 0

    bucketByDate.each { String dateStr, Map<Long, Map<String, Map>> daySlots ->
        List<Map> existingRecords = []
        String existingText = readMetricFileTextForDate(dateStr)
        if (existingText) {
            existingRecords = parseMetricRecordsFromText(existingText, false)
        }

        Map<Long, Map> mergedByEpoch = new TreeMap<Long, Map>()
        existingRecords.each { Map r ->
            long rEp = (r.e ?: 0L) as Long
            if (rEp > 0L) {
                long alignedEp = ((long)(rEp / 60000L)) * 60000L
                Map existingAtSlot = mergedByEpoch.get(alignedEp)
                if (existingAtSlot == null) {
                    Map copy = new LinkedHashMap(r)
                    copy.e = alignedEp
                    mergedByEpoch.put(alignedEp, copy)
                } else {
                    r.each { rk, rv ->
                        if (rk != "e" && existingAtSlot[rk] == null && rv != null) {
                            existingAtSlot[rk] = rv
                        }
                    }
                }
            }
        }

        boolean dayChanged = false
        daySlots.each { Long minEp, Map<String, Map> slotSensors ->
            Map targetRec = mergedByEpoch.get(minEp)
            if (targetRec == null) {
                targetRec = new LinkedHashMap()
                targetRec.e = minEp
                mergedByEpoch.put(minEp, targetRec)
            }
            slotSensors.each { String sKey, Map win ->
                int dec = (decimalsByKey[sKey] != null) ? decimalsByKey[sKey] : 2
                double chosen = win.latest as Double
                if ((win.count as Integer) > 1 && carriedValues[sKey] != null) {
                    double prevV = (carriedValues[sKey] as Number).doubleValue()
                    double dMax = Math.abs((win.max as Double) - prevV)
                    double dMin = Math.abs((win.min as Double) - prevV)
                    chosen = (dMax >= dMin) ? (win.max as Double) : (win.min as Double)
                }
                Number numVal = compactMetricNumOrNull(chosen, dec)
                if (numVal != null) {
                    carriedValues[sKey] = numVal
                    if (targetRec[sKey] == null) {
                        targetRec[sKey] = numVal
                        importedPoints++
                        dayChanged = true
                    }
                }
            }
        }

        // Carry forward already-seen sensor values across merged timestamps so multi-sensor tooltips stay aligned
        mergedByEpoch.each { Long epKey, Map rec ->
            rec.each { rk, rv ->
                String rks = rk?.toString()
                if (isSensorMetricKey(rks) && rv instanceof Number) {
                    carriedValues[rks] = (Number) rv
                }
            }
            carriedValues.each { String cKey, Number cVal ->
                if (rec[cKey] == null && cVal != null) {
                    rec[cKey] = cVal
                    dayChanged = true
                }
            }
        }

        if (dayChanged && !mergedByEpoch.isEmpty()) {
            Boolean saved = saveMetricRecordsForDate(dateStr, new ArrayList<Map>(mergedByEpoch.values()), todayStr)
            if (saved) {
                daysUpdated++
                if (state.knownDates == null) state.knownDates = []
                if (!state.knownDates.contains(dateStr)) {
                    state.knownDates << dateStr
                }
            }
        }
    }

    if (state.knownDates instanceof List) {
        state.knownDates.sort()
    }
    getActualHubFiles(true)
    getStoredDates(true)

    return [importedPoints: importedPoints, daysUpdated: daysUpdated]
}

def handleApiImportSensorHistory() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Unauthorized (invalid access token)."]))
    }
    try {
        Map res = importSensorHistoryRetroactively()
        return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
            success       : true,
            importedPoints: (res.importedPoints ?: 0),
            daysUpdated   : (res.daysUpdated ?: 0)
        ]))
    } catch (Exception e) {
        String errMsg = "${e.class?.simpleName ?: 'Exception'}: ${e.message ?: e.toString()}"
        log.error("[Hub Sensor Graphing] handleApiImportSensorHistory error: ${errMsg}")
        return render(status: 500, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Failed to backfill sensor history. Check Hubitat Logs for details."]))
    }
}

def handleApiListViews() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, text: "Unauthorized")
    }
    return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
        success: true,
        savedViews: reconcileChildViewsSummary()
    ]))
}

def handleApiSaveView() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, text: "Unauthorized")
    }
    try {
        if (state.nextViewId == null) state.nextViewId = 1
        int viewNum = (state.nextViewId as Integer)
        state.nextViewId = viewNum + 1

        def childApp = addChildApp("rcHubSensorGraph", "Hub Sensor Graphing View", "Graph View #${viewNum}", [:])
        Map viewConfig = childApp.saveViewConfigFromParent(request.JSON, viewNum)
        updateCachedChildViewEntry(childApp.id as Long, viewConfig)

        debugLog("Created Child Sub-App '${viewConfig.label}' with Hubitat App ID #${childApp.id}")
        return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
            success: true,
            id: childApp.id,
            savedViews: getChildViewsSummaryMap(false)
        ]))
    } catch (Exception e) {
        log.error("[Hub Sensor Graphing] handleApiSaveView exception: ${e.message}")
        return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([
            success: false,
            error: "Failed to create Sub-App. Please verify 'Hub Sensor Graphing View' is installed and OAuth-enabled in Apps Code."
        ]))
    }
}

def handleApiDeleteView() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, text: "Unauthorized")
    }
    try {
        def reqData = request.JSON
        String viewIdStr = (reqData?.id ?: params.id ?: "").toString().trim()
        if (viewIdStr && viewIdStr.isNumber()) {
            Long childAppId = viewIdStr.toLong()
            def existingChild = getChildApps()?.find { it.id == childAppId }
            if (existingChild) {
                deleteChildApp(childAppId)
                removeCachedChildViewEntry(childAppId)
                debugLog("Deleted Child Sub-App ID #${childAppId}")
            }
        }
        return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
            success: true,
            savedViews: getChildViewsSummaryMap(false)
        ]))
    } catch (Exception e) {
        log.error("[Hub Sensor Graphing] handleApiDeleteView exception: ${e.message}")
        return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false]))
    }
}

Map fetchCurrentMetricValues() {
    Map metrics = [lastRead: "--"]

    Map cachedLatest = MEMORY_CACHE.get("latestMetrics")
    if (cachedLatest?.data instanceof Map) {
        metrics.putAll((Map) cachedLatest.data)
    } else if (state.latestMetrics instanceof Map) {
        metrics.putAll((Map) state.latestMetrics)
        MEMORY_CACHE.put("latestMetrics", [time: now(), data: new LinkedHashMap(state.latestMetrics as Map)])
    }

    List<Map> specs = buildActiveSensorSpecs()
    specs.each { Map spec ->
        String key = spec.key as String
        int dec = (spec.decimals ?: 2) as Integer
        try {
            def rawCur = spec.dev?.currentValue(spec.attr as String)
            Number curVal = compactMetricNumOrNull(rawCur, dec)
            if (curVal != null) {
                metrics[key] = curVal
            }
        } catch (Exception ignored) {}
    }

    if ((metrics.lastRead == null || metrics.lastRead == "--") && specs.size() > 0) {
        TimeZone tz = location.timeZone ?: TimeZone.getDefault()
        metrics.lastRead = new Date(now()).format("MM/dd HH:mm", tz)
    }

    return metrics
}

Map getLiveEndpointPayload() {
    return [
        success     : true,
        liveMetrics : fetchCurrentMetricValues(),
        pendingLines: getBufferedLinesForToday()
    ]
}

def handleApiLive() {
    if (!isConstantTimeTokenValid(params.access_token as String)) {
        return render(status: 401, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Unauthorized"]))
    }
    return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson(getLiveEndpointPayload()))
}

synchronized Map consumeHybridWindowEvent(String key) {
    return HYBRID_EVENT_WINDOW.remove(key)
}

void takeMeasurement() {
    if (isAppDisabled()) return

    List<Map> specs = buildActiveSensorSpecs()
    if (specs.isEmpty()) {
        debugLog("takeMeasurement skipped: No sensors configured yet.")
        return
    }

    try {
        long nowTime = now()
        TimeZone tz = location.timeZone ?: TimeZone.getDefault()
        Date nowDate = new Date(nowTime)
        String dateKey = nowDate.format("yyyy-MM-dd", tz)
        String timestamp = nowDate.format("MM/dd HH:mm", tz)

        Map prevRecorded = [:]
        Map cachedPrev = MEMORY_CACHE.get("lastRecordedSensorVals")
        if (cachedPrev?.data instanceof Map) {
            prevRecorded = (Map) cachedPrev.data
        } else if (state.latestMetrics instanceof Map) {
            prevRecorded = (Map) state.latestMetrics
        }

        Map compactEntry = new LinkedHashMap()
        compactEntry.e = nowTime
        Map latestMap = new LinkedHashMap()
        int recordedCount = 0

        specs.each { Map spec ->
            String key = spec.key as String
            int dec = (spec.decimals ?: 2) as Integer
            Map win = consumeHybridWindowEvent(key)
            Number chosenVal = null

            if (win != null) {
                double chosenD = win.latest as Double
                if ((win.count as Integer) > 1 && prevRecorded[key] instanceof Number) {
                    double prevV = ((Number) prevRecorded[key]).doubleValue()
                    double dMax = Math.abs((win.max as Double) - prevV)
                    double dMin = Math.abs((win.min as Double) - prevV)
                    chosenD = (dMax >= dMin) ? (win.max as Double) : (win.min as Double)
                }
                chosenVal = compactMetricNumOrNull(chosenD, dec)
            } else {
                try {
                    def rawCur = spec.dev?.currentValue(spec.attr as String)
                    chosenVal = compactMetricNumOrNull(rawCur, dec)
                } catch (Exception ignored) {}
            }

            if (chosenVal != null) {
                compactEntry[key] = chosenVal
                latestMap[key] = chosenVal
                recordedCount++
            }
        }

        latestMap.lastRead = timestamp
        MEMORY_CACHE.put("lastRecordedSensorVals", [time: nowTime, data: new LinkedHashMap(latestMap)])
        MEMORY_CACHE.put("latestMetrics", [time: nowTime, data: latestMap])

        if (recordedCount == 0) {
            debugLog("takeMeasurement: No numeric values reported yet by selected sensors.")
            return
        }

        String fileName = "rc_sensor_metrics_${dateKey}.json"
        Map sparseEntry = buildSparseMetricRecord(compactEntry, true)
        String entryJsonLine = groovy.json.JsonOutput.toJson(sparseEntry) + "\n"

        Boolean isNewDay = (state.knownDates == null || !state.knownDates.contains(dateKey))
        Boolean flushed = bufferOrFlushMetricLine(fileName, entryJsonLine, isNewDay)
        if (flushed) {
            state.latestMetrics = latestMap
        }

        if (state.knownDates == null) state.knownDates = []
        if (!state.knownDates.contains(dateKey)) {
            state.knownDates << dateKey
            state.knownDates.sort()
        }

        debugLog("takeMeasurement: Recorded ${recordedCount} sensor value(s) for ${timestamp} -> ${fileName}")
    } catch (Exception e) {
        log.error("[Hub Sensor Graphing] takeMeasurement exception: ${e.message}")
    }
}

String safeInlineJson(def obj) {
    return groovy.json.JsonOutput.toJson(obj)
        .replace("</script>", "<\\/script>")
        .replace("\u2028", "\\u2028")
        .replace("\u2029", "\\u2029")
}

String getSharedBootstrapHeadLinks() {
    return """<meta name="referrer" content="same-origin"><link rel="stylesheet" href="/ui2/css/vue-hub2.min.css">"""
}

String getSharedJsPrelude() {
    String tzId = ((location.timeZone ?: TimeZone.getDefault()).ID ?: "UTC").toString().replace("'", "")
    return """window._rcHubTimeZone = '${tzId}';
    function escapeHtml(str) { if (!str) return ''; return String(str).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#039;'); }
    window.initHubitatPrimeSwitches = function(rootEl) {
        var root = rootEl || document;
        root.querySelectorAll('label.mdl-switch').forEach(function(swLabel) {
            if (swLabel.closest && swLabel.closest('.capability, #rcModernSensorSelector')) return;
            var cb = swLabel.querySelector('input[type="checkbox"]');
            if (!cb) return;
            var txtEl = swLabel.querySelector('.mdl-switch__label');
            var labelHtml = txtEl ? txtEl.innerHTML : '';
            var rowWrap = document.createElement('div');
            rowWrap.className = 'flex align-items-center py-1';
            var pvSwitch = document.createElement('div');
            var isChecked = Boolean(cb.checked);
            pvSwitch.className = 'p-inputswitch p-component p-inputswitch-fixed-width mr-3' + (isChecked ? ' p-highlight' : '');
            pvSwitch.setAttribute('data-pc-name', 'inputswitch');
            pvSwitch.setAttribute('data-pc-section', 'root');
            pvSwitch.setAttribute('data-p-highlight', isChecked ? 'true' : 'false');
            pvSwitch.setAttribute('data-p-disabled', cb.disabled ? 'true' : 'false');
            pvSwitch.style.position = 'relative';

            cb.classList.remove('mdl-switch__input');
            cb.classList.add('p-inputswitch-input');
            cb.setAttribute('role', 'switch');
            cb.setAttribute('aria-checked', isChecked ? 'true' : 'false');
            cb.setAttribute('data-pc-section', 'input');

            var slider = document.createElement('span');
            slider.className = 'p-inputswitch-slider';
            slider.setAttribute('data-pc-section', 'slider');

            swLabel.parentNode.insertBefore(rowWrap, swLabel);
            pvSwitch.appendChild(cb);
            pvSwitch.appendChild(slider);
            rowWrap.appendChild(pvSwitch);

            if (labelHtml) {
                var newLbl = document.createElement('label');
                if (cb.id) newLbl.setAttribute('for', cb.id);
                newLbl.className = 'ml-1 cursor-pointer pl-2 rc-pv-switch-label';
                newLbl.innerHTML = labelHtml;
                rowWrap.appendChild(newLbl);
            }
            swLabel.remove();
        });

        root.querySelectorAll('.p-inputswitch').forEach(function(pvSwitch) {
            if (pvSwitch._pvSwitchBound || (pvSwitch.closest && pvSwitch.closest('#rcModernSensorSelector'))) return;
            pvSwitch._pvSwitchBound = true;
            var cb = pvSwitch.querySelector('input[type="checkbox"]');
            if (!cb) return;
            function syncSwitchState() {
                var checked = Boolean(cb.checked);
                pvSwitch.classList.toggle('p-highlight', checked);
                pvSwitch.setAttribute('data-p-highlight', checked ? 'true' : 'false');
                cb.setAttribute('aria-checked', checked ? 'true' : 'false');
            }
            cb.addEventListener('change', syncSwitchState);
            syncSwitchState();
        });
    };

    window.initHubitatPrimeDropdowns = function(rootEl) {
        var root = rootEl || document;
        if (!window._pvDropdownOutsideBound) {
            window._pvDropdownOutsideBound = true;
            document.addEventListener('click', function(e) {
                document.querySelectorAll('.p-dropdown.p-overlay-open').forEach(function(dd) {
                    if (!dd.contains(e.target) && (!dd._pvPanel || !dd._pvPanel.contains(e.target))) {
                        if (dd._pvClose) dd._pvClose();
                    }
                });
            });
            window.addEventListener('resize', function() {
                document.querySelectorAll('.p-dropdown.p-overlay-open').forEach(function(dd) {
                    if (dd._pvPosition) dd._pvPosition();
                });
            });
            window.addEventListener('scroll', function(e) {
                document.querySelectorAll('.p-dropdown.p-overlay-open').forEach(function(dd) {
                    if (dd._pvPanel && e && e.target && dd._pvPanel.contains(e.target)) return;
                    if (dd._pvPosition) dd._pvPosition();
                });
            }, true);
        }

        root.querySelectorAll('select').forEach(function(sel) {
            if (sel.multiple) return;
            if (sel.closest && sel.closest('.capability, #rcModernSensorSelector')) return;
            if (sel._pvDropdown) {
                if (sel._pvSync) sel._pvSync();
                return;
            }
            var isCompact = Boolean(sel.closest('.rc-export-date-range'));
            var dd = document.createElement('div');
            dd.className = 'p-dropdown p-component p-inputwrapper p-inputwrapper-filled border-round-3xl ' + (isCompact ? 'rc-pv-dropdown-compact' : 'w-full');
            dd.setAttribute('data-pc-name', 'dropdown');
            dd.setAttribute('data-pc-section', 'root');
            dd.style.position = 'relative';

            var labelSpan = document.createElement('span');
            labelSpan.className = 'p-dropdown-label p-inputtext';
            labelSpan.setAttribute('tabindex', '0');
            labelSpan.setAttribute('role', 'combobox');
            labelSpan.setAttribute('aria-haspopup', 'listbox');
            labelSpan.setAttribute('aria-expanded', 'false');
            labelSpan.setAttribute('data-pc-section', 'input');

            var triggerDiv = document.createElement('div');
            triggerDiv.className = 'p-dropdown-trigger';
            triggerDiv.setAttribute('data-pc-section', 'trigger');
            triggerDiv.innerHTML = '<svg width="14" height="14" viewBox="0 0 14 14" fill="none" xmlns="http://www.w3.org/2000/svg" class="p-icon p-dropdown-trigger-icon" aria-hidden="true" data-pc-section="dropdownicon"><path d="M7.01744 10.398C6.91269 10.3985 6.8089 10.378 6.71215 10.3379C6.61541 10.2977 6.52766 10.2386 6.45405 10.1641L1.13907 4.84913C1.03306 4.69404 0.985221 4.5065 1.00399 4.31958C1.02276 4.13266 1.10693 3.95838 1.24166 3.82747C1.37639 3.69655 1.55301 3.61742 1.74039 3.60402C1.92777 3.59062 2.11386 3.64382 2.26584 3.75424L7.01744 8.47394L11.769 3.75424C11.9189 3.65709 12.097 3.61306 12.2748 3.62921C12.4527 3.64535 12.6199 3.72073 12.7498 3.84328C12.8797 3.96582 12.9647 4.12842 12.9912 4.30502C13.0177 4.48162 12.9841 4.662 12.8958 4.81724L7.58083 10.1322C7.50996 10.2125 7.42344 10.2775 7.32656 10.3232C7.22968 10.3689 7.12449 10.3944 7.01744 10.398Z" fill="currentColor"></path></svg>';

            dd.appendChild(labelSpan);
            dd.appendChild(triggerDiv);

            var panel = document.createElement('div');
            panel.className = 'p-dropdown-panel p-component';
            panel.setAttribute('data-pc-section', 'panel');
            panel.style.display = 'none';
            panel.style.position = 'fixed';
            panel.style.zIndex = '100005';

            var itemsWrapper = document.createElement('div');
            itemsWrapper.className = 'p-dropdown-items-wrapper';
            itemsWrapper.setAttribute('data-pc-section', 'wrapper');
            itemsWrapper.style.maxHeight = '220px';
            itemsWrapper.style.overflowY = 'auto';

            var ul = document.createElement('ul');
            ul.className = 'p-dropdown-items';
            ul.setAttribute('role', 'listbox');
            ul.setAttribute('data-pc-section', 'list');

            itemsWrapper.appendChild(ul);
            panel.appendChild(itemsWrapper);
            document.body.appendChild(panel);

            sel.classList.add('p-hidden-accessible');
            sel.style.display = 'none';
            sel.parentNode.insertBefore(dd, sel.nextSibling);

            sel._pvDropdown = dd;
            dd._pvPanel = panel;

            function syncFromSelect() {
                var selectedOpt = sel.options[sel.selectedIndex] || sel.options[0];
                labelSpan.textContent = selectedOpt ? selectedOpt.textContent : '';
                dd.classList.toggle('p-disabled', Boolean(sel.disabled));
                if (dd.classList.contains('p-overlay-open')) {
                    rebuildItems();
                }
            }

            function rebuildItems() {
                ul.innerHTML = '';
                Array.prototype.forEach.call(sel.options, function(opt, idx) {
                    var li = document.createElement('li');
                    var isSel = (idx === sel.selectedIndex);
                    li.className = 'p-dropdown-item' + (isSel ? ' p-highlight' : '') + (opt.disabled ? ' p-disabled' : '');
                    li.setAttribute('role', 'option');
                    li.setAttribute('aria-label', opt.textContent);
                    li.setAttribute('aria-selected', isSel ? 'true' : 'false');
                    li.setAttribute('data-p-highlight', isSel ? 'true' : 'false');
                    li.setAttribute('data-p-focused', 'false');
                    li.setAttribute('data-p-disabled', opt.disabled ? 'true' : 'false');
                    li.setAttribute('data-pc-section', 'item');
                    li.textContent = opt.textContent;
                    li.addEventListener('click', function(e) {
                        e.preventDefault();
                        e.stopPropagation();
                        if (opt.disabled) return;
                        if (sel.selectedIndex !== idx || sel.value !== opt.value) {
                            sel.selectedIndex = idx;
                            sel.value = opt.value;
                            syncFromSelect();
                            sel.dispatchEvent(new Event('change', { bubbles: true }));
                        } else {
                            syncFromSelect();
                        }
                        closePanel();
                    });
                    ul.appendChild(li);
                });
            }

            function positionPanel() {
                var rect = dd.getBoundingClientRect();
                panel.style.minWidth = rect.width + 'px';
                var spaceBelow = window.innerHeight - rect.bottom - 12;
                var spaceAbove = rect.top - 12;
                panel.style.left = rect.left + 'px';
                if (spaceBelow < 180 && spaceAbove > spaceBelow) {
                    panel.style.top = 'auto';
                    panel.style.bottom = (window.innerHeight - rect.top + 4) + 'px';
                } else {
                    panel.style.bottom = 'auto';
                    panel.style.top = (rect.bottom + 4) + 'px';
                }
            }

            function openPanel() {
                if (sel.disabled) return;
                document.querySelectorAll('.p-dropdown.p-overlay-open').forEach(function(other) {
                    if (other !== dd && other._pvClose) other._pvClose();
                });
                rebuildItems();
                panel.style.display = 'block';
                dd.classList.add('p-focus', 'p-overlay-open', 'p-inputwrapper-focus');
                labelSpan.setAttribute('aria-expanded', 'true');
                positionPanel();
                var activeLi = ul.querySelector('.p-dropdown-item.p-highlight');
                if (activeLi && activeLi.scrollIntoView) {
                    activeLi.scrollIntoView({ block: 'nearest' });
                }
            }

            function closePanel() {
                panel.style.display = 'none';
                dd.classList.remove('p-focus', 'p-overlay-open', 'p-inputwrapper-focus');
                labelSpan.setAttribute('aria-expanded', 'false');
            }

            dd._pvClose = closePanel;
            dd._pvPosition = positionPanel;
            sel._pvSync = syncFromSelect;

            dd.addEventListener('click', function(e) {
                e.preventDefault();
                e.stopPropagation();
                if (dd.classList.contains('p-overlay-open')) {
                    closePanel();
                } else {
                    openPanel();
                }
            });

            labelSpan.addEventListener('keydown', function(e) {
                if (e.key === 'Enter' || e.key === ' ' || e.key === 'ArrowDown') {
                    e.preventDefault();
                    if (!dd.classList.contains('p-overlay-open')) openPanel();
                } else if (e.key === 'Escape') {
                    closePanel();
                }
            });

            sel.addEventListener('change', syncFromSelect);
            if (window.MutationObserver) {
                var mo = new MutationObserver(function() { syncFromSelect(); });
                mo.observe(sel, { childList: true, subtree: true, attributes: true });
            }
            var valDesc = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value');
            if (valDesc && valDesc.set && valDesc.get) {
                Object.defineProperty(sel, 'value', {
                    get: function() { return valDesc.get.call(this); },
                    set: function(v) { valDesc.set.call(this, v); syncFromSelect(); },
                    configurable: true
                });
            }
            syncFromSelect();
        });
    };"""
}

String getSharedCssBlock() {
    return getCachedStaticString("sharedCssBlock") {
        """
        :root, [data-theme="light"], [data-hubitat-theme="light"] {
            --bg-primary: var(--surface-card, #ffffff);
            --text-primary: var(--text-color, #212529);
            --text-secondary: var(--text-color-secondary, #6c757d);
            --border-color: var(--surface-border, #dee2e6);
        }
        [data-theme="dark"], [data-hubitat-theme="dark"] {
            --bg-primary: var(--surface-card, #1e1e24);
            --text-primary: var(--text-color, #dedede);
            --text-secondary: var(--text-color-secondary, #9ca3af);
            --border-color: var(--surface-border, #383842);
        }

        .mdl-card { min-height: unset !important; height: auto !important; background: transparent !important; border: none !important; box-shadow: none !important; padding: 0 !important; margin: 0 !important; width: 100% !important; max-width: 100% !important; overflow: visible !important; }
        .mdl-card__supporting-text, .mdl-grid:not(.rc-config-section-card) { padding: 0 !important; margin: 0 !important; width: 100% !important; max-width: 100% !important; box-sizing: border-box !important; overflow: visible !important; }
        .page-content, .content, .mdl-layout__content { padding-top: 0 !important; margin-top: 0 !important; }
        .mdl-cell, [class*="mdl-cell--"] { padding-left: 0 !important; padding-right: 0 !important; margin: 0 !important; width: 100% !important; max-width: 100% !important; box-sizing: border-box !important; overflow: visible !important; }
        div[style*="pre-wrap"] { white-space: normal !important; }
        .native-config-hidden { display: none !important; visibility: hidden !important; height: 0 !important; margin: 0 !important; padding: 0 !important; }

        a.p-button, a.p-button:hover, a.p-button:visited,
        .mdl-card a.p-button, .mdl-card a.p-button:hover, .mdl-card a.p-button:visited {
            text-decoration: none !important;
        }

        /* Ensure PrimeVue inputs, dropdowns, and switches use standard Hubitat PrimeVue font and sizing */
        .p-inputtext, .p-dropdown-label, .p-dropdown-item, .p-button, .p-component {
            font-family: var(--font-family, Roboto, Helvetica, Arial, sans-serif);
            font-size: 1rem;
        }
        input.p-inputtext {
            font-family: var(--font-family, Roboto, Helvetica, Arial, sans-serif) !important;
            font-size: 1rem !important;
        }
        .p-dropdown {
            cursor: pointer;
            user-select: none;
            display: inline-flex;
            align-items: center;
            position: relative;
        }
        .p-dropdown .p-dropdown-label {
            flex: 1 1 auto;
            width: 1%;
            padding-right: 0 !important;
            border: 0 none !important;
            background: transparent !important;
            outline: none !important;
            box-shadow: none !important;
            white-space: nowrap;
            overflow: hidden;
            text-overflow: ellipsis;
            cursor: pointer;
        }
        .p-dropdown .p-dropdown-trigger {
            display: flex;
            align-items: center;
            justify-content: center;
            flex-shrink: 0;
            width: 2.5rem;
            color: var(--text-secondary);
        }
        .p-dropdown-panel .p-dropdown-items {
            margin: 0 !important;
            padding: 0.25rem 0 !important;
            list-style-type: none !important;
        }
        .p-dropdown-panel .p-dropdown-item {
            cursor: pointer;
            padding: 0.65rem 1rem;
            margin: 0;
            border: 0 none;
            white-space: nowrap;
            overflow: hidden;
            text-overflow: ellipsis;
        }
        .rc-pv-dropdown-compact {
            width: auto !important;
            min-width: 150px !important;
            max-width: 195px !important;
        }
        .p-inputswitch.p-inputswitch-fixed-width {
            flex-shrink: 0;
        }
        .p-inputswitch .p-inputswitch-input {
            position: absolute;
            top: 0;
            left: 0;
            width: 100%;
            height: 100%;
            opacity: 0;
            z-index: 2;
            margin: 0;
            padding: 0;
            cursor: pointer;
        }

        .rc-help-trigger {
            position: relative;
            display: inline-flex;
            align-items: center;
            justify-content: center;
            color: var(--text-secondary);
            cursor: pointer;
            line-height: 1;
            outline: none;
            overflow: visible !important;
            margin-left: 0.35rem;
        }
        .rc-help-trigger.p-button {
            margin-left: 0;
        }
        .rc-help-popup {
            visibility: hidden;
            opacity: 0;
            position: absolute;
            left: 0;
            bottom: calc(100% + 8px);
            width: 280px;
            max-width: 80vw;
            background-color: var(--bg-primary);
            color: var(--text-primary);
            border: 1px solid var(--border-color);
            border-radius: 0.5rem;
            padding: 0.65rem 0.85rem;
            font-size: 0.85rem;
            font-weight: 400;
            line-height: 1.45;
            box-shadow: 0 0.35rem 1rem rgba(0, 0, 0, 0.22);
            z-index: 99999;
            pointer-events: none;
            transition: opacity 0.15s ease, visibility 0.15s ease;
            white-space: normal;
            text-align: left;
        }
        .rc-topbar-help-popup {
            left: auto !important;
            right: 0 !important;
            bottom: auto !important;
            top: calc(100% + 8px) !important;
            width: 460px !important;
            max-width: 90vw !important;
        }
        .rc-help-trigger:hover .rc-help-popup,
        .rc-help-trigger:focus .rc-help-popup,
        .rc-help-trigger.rc-help-open .rc-help-popup {
            visibility: visible !important;
            opacity: 1 !important;
            pointer-events: auto !important;
        }

        details.hubitat-accordion {
            overflow: visible;
        }
        details.hubitat-accordion > summary {
            cursor: pointer;
            padding: 1.25rem;
            user-select: none;
            outline: none;
            display: flex;
            justify-content: space-between;
            align-items: center;
            list-style: none !important;
            font-size: 1.25rem;
            font-weight: 700;
            color: var(--text-primary);
        }
        details.hubitat-accordion > summary::-webkit-details-marker,
        details.hubitat-accordion > summary::marker {
            display: none !important;
            content: "" !important;
        }
        details.hubitat-accordion[open] > summary {
            padding-bottom: 0.75rem;
        }
        .rc-accordion-body {
            padding: 0 1.25rem 1.25rem 1.25rem;
            display: flex;
            flex-direction: column;
            gap: 0.75rem;
            width: 100%;
            box-sizing: border-box;
        }
        .hubitat-summary-right {
            display: flex;
            align-items: center;
            gap: 0.75rem;
            margin-left: auto;
        }
        .hubitat-accordion-icon {
            font-size: 0.875rem;
            color: var(--text-secondary);
            width: 1rem;
            text-align: center;
            display: inline-flex;
            align-items: center;
            justify-content: center;
            flex-shrink: 0;
        }
        #subAppMgmtAccordion > .p-card-body {
            padding: 1.25rem !important;
        }

        .rc-modal-overlay {
            position: fixed;
            inset: 0;
            height: 100%;
            width: 100%;
            left: 0;
            top: 0;
            display: none;
            align-items: center;
            justify-content: center;
            z-index: 100000;
            pointer-events: auto;
        }
        .rc-modal-overlay.rc-modal-open {
            display: flex !important;
        }
        """
    }
}

String getParentAppCssBlock() {
    return getCachedStaticString("parentAppCssBlock") {
        """
        .rc-export-date-range {
            display: flex;
            flex-wrap: wrap;
            align-items: center;
            gap: 0.5rem;
            margin-top: 0.65rem;
        }
        .rc-export-date-label {
            font-weight: 700;
            font-size: 0.875rem;
            color: var(--text-primary);
            padding-left: 0.25rem;
        }
        """
    }
}

String renderSubAppManagementAccordionHtml(Integer subAppCount = 0) {
    return """<div id="subAppMgmtAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3" data-pc-name="card" data-pc-section="root"><div class="p-card-body" data-pc-section="body"><div class="p-card-caption" data-pc-section="caption"><div class="p-card-title" data-pc-section="title"><div class="flex align-items-center justify-content-between gap-2"><span>Sub App Management</span><div class="hubitat-summary-right"><span id="subAppTotalCount" class="text-sm text-500 font-normal">${subAppCount} total</span><span class="hubitat-accordion-icon" style="visibility:hidden;" aria-hidden="true">▼</span></div></div></div></div><div class="p-card-content" data-pc-section="content"><div class="mb-3"><label class="font-bold pl-2 flex align-items-center mb-2"><span>Existing Sub-Apps</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Manage your saved Graph View Sub-Apps. Click Open to configure graphs, preview live data, or copy fullscreen and SVG URLs.</span></span></label><div id="subAppListContainer" class="flex flex-column gap-2 w-full"></div></div><div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3"><div class="flex align-items-start gap-3 flex-1 min-w-0"><div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info"><i class="fa-regular fa-plus text-xl"></i></div><div class="flex-1 min-w-0"><label for="newSubAppNameInput" class="font-bold pl-2 flex align-items-center mb-1"><span>Create New Sub-App</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Enter a name for the new Sub-App (or leave blank to auto-name), then click Save or Save and Open new Sub App.</span></span></label><input type="text" id="newSubAppNameInput" class="p-inputtext p-component w-full border-round-3xl" placeholder="Enter Sub-App name..." aria-label="Enter Sub-App name..." data-pc-name="inputtext" data-pc-section="root"></div></div><div class="flex flex-wrap align-items-center gap-2 flex-shrink-0"><button type="button" id="saveNewSubAppBtn" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-plus"></span><span class="p-button-label">Save</span></button><button type="button" id="saveAndOpenNewSubAppBtn" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-arrow-up-right-from-square"></span><span class="p-button-label">Save and Open new Sub App</span></button></div></div></div></div></div>"""
}

String getStaticBottomAccordionsAndModalHtml() {
    return getCachedStaticString("staticBottomAccordionsAndModalHtml") {
        """
        <details id="advancedAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3 hubitat-accordion" data-pc-name="card" data-pc-section="root"><summary><div class="hubitat-summary-left"><span>Live Values</span></div><div class="hubitat-summary-right"><span class="text-sm text-500 font-normal">Last Read: <span id="lastReadVal">--</span></span><span id="accordionIcon" class="hubitat-accordion-icon">▼</span></div></summary><div class="rc-accordion-body"><div id="advancedContent"></div></div></details>
        <details id="mgmtAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3 hubitat-accordion" data-pc-name="card" data-pc-section="root"><summary><div class="hubitat-summary-left"><span>File Management</span></div><span id="mgmtAccordionIcon" class="hubitat-accordion-icon">▼</span></summary><div class="rc-accordion-body flex flex-column gap-3">
            <div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3">
                <div class="flex align-items-start gap-3 flex-1 min-w-0">
                    <div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info"><i class="fa-regular fa-download text-xl"></i></div>
                    <div class="flex-1 min-w-0">
                        <div class="font-semibold text-900 text-base">Export Sensor Data</div>
                        <p class="text-sm text-600 m-0 mt-1 line-height-3">Download recorded sensor data points.</p>
                        <div id="exportDateRangeGroup" class="rc-export-date-range" style="display:none;">
                            <span class="rc-export-date-label">From</span>
                            <select id="exportDateFrom" class="p-inputtext p-component border-round-3xl" data-pc-name="inputtext" data-pc-section="root"></select>
                            <span class="rc-export-date-label">To</span>
                            <select id="exportDateTo" class="p-inputtext p-component border-round-3xl" data-pc-name="inputtext" data-pc-section="root"></select>
                        </div>
                    </div>
                </div>
                <div class="flex flex-wrap align-items-center gap-2 flex-shrink-0">
                    <button id="exportJsonBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0" style="display:none;"><span class="p-button-icon p-button-icon-left fa-regular fa-file-code"></span><span class="p-button-label">Export to JSON</span></button>
                    <button id="exportCsvBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0" style="display:none;"><span class="p-button-icon p-button-icon-left fa-regular fa-file-csv"></span><span class="p-button-label">Export to CSV</span></button>
                </div>
            </div>
            <div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3">
                <div class="flex align-items-start gap-3 flex-1 min-w-0">
                    <div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info"><i class="fa-regular fa-upload text-xl"></i></div>
                    <div class="flex-1 min-w-0">
                        <div class="font-semibold text-900 text-base">Import Sensor Data</div>
                        <p class="text-sm text-600 m-0 mt-1 line-height-3">Upload external JSON or CSV sensor files. Note: If duplicate entries exist, existing entries on Hubitat will be overwritten with the entries from the imported file.</p>
                    </div>
                </div>
                <div class="flex flex-wrap align-items-center gap-2 flex-shrink-0">
                    <button id="importJsonBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-upload"></span><span class="p-button-label">Import from JSON</span></button>
                    <button id="importCsvBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-upload"></span><span class="p-button-label">Import from CSV</span></button>
                    <input type="file" id="importJsonFileInput" accept=".json" style="display:none;">
                    <input type="file" id="importCsvFileInput" accept=".csv" style="display:none;">
                </div>
            </div>
            <div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3">
                <div class="flex align-items-start gap-3 flex-1 min-w-0">
                    <div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info"><i class="fa-regular fa-database text-xl"></i></div>
                    <div class="flex-1 min-w-0">
                        <div class="font-semibold text-900 text-base">Backfill Sensor History from Hubitat</div>
                        <p class="text-sm text-600 m-0 mt-1 line-height-3">Import existing historical device events stored in Hubitat's database for all currently selected sensors into daily sensor log files (non-destructive merge).</p>
                        <div id="importSensorHistoryError" class="text-sm mt-2 font-semibold" style="display:none; color: var(--red-500, #dc3545);"></div>
                    </div>
                </div>
                <div class="flex flex-wrap align-items-center gap-2 flex-shrink-0">
                    <button id="importSensorHistoryBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-clock-rotate-left"></span><span id="importSensorHistoryBtnLabel" class="p-button-label">Backfill sensor history</span></button>
                </div>
            </div>
            <div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3">
                <div class="flex align-items-start gap-3 flex-1 min-w-0">
                    <div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem reliability-healthy-icon"><i class="fa-regular fa-folder-open text-xl"></i></div>
                    <div class="flex-1 min-w-0"><div class="font-semibold text-900 text-base">Hubitat File Manager</div><p class="text-sm text-600 m-0 mt-1 line-height-3">Browse and manage stored sensor log files.</p></div>
                </div>
                <div class="flex flex-wrap align-items-center gap-2 flex-shrink-0">
                    <a href="/hub/fileManager" target="_blank" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 no-underline"><span class="p-button-icon p-button-icon-left fa-regular fa-folder-open"></span><span class="p-button-label">View File Manager</span></a>
                </div>
            </div>
            <div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3">
                <div class="flex align-items-start gap-3 flex-1 min-w-0">
                    <div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem reliability-attention-icon"><i class="fa-regular fa-circle-exclamation text-xl"></i></div>
                    <div class="flex-1 min-w-0"><div class="font-semibold text-900 text-base">Reset Storage</div><p class="text-sm text-600 m-0 mt-1 line-height-3">Permanently delete all historical sensor files and reset active log caches.</p></div>
                </div>
                <div class="flex flex-wrap align-items-center gap-2 flex-shrink-0">
                    <button id="clearDataBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded p-button-danger px-3 white-space-nowrap flex-shrink-0" style="display:none;"><span class="p-button-icon p-button-icon-left fa-regular fa-trash-can"></span><span class="p-button-label">Clear All Data</span></button>
                </div>
            </div>
        </div></details>
        <div id="rcConfirmModal" class="p-dialog-mask p-component-overlay p-component-overlay-enter rc-modal-overlay" data-pc-section="mask"><div class="p-dialog p-component p-confirm-dialog hubitat-confirm-dialog" role="alertdialog" aria-labelledby="rcConfirmModalTitleText" aria-modal="true" data-pc-name="dialog" data-pc-section="root" style="display: flex; flex-direction: column; pointer-events: auto;" data-pd-focustrap="true"><span class="p-hidden-accessible p-hidden-focusable" tabindex="0" role="presentation" aria-hidden="true" data-p-hidden-accessible="true" data-p-hidden-focusable="true" data-pc-section="firstfocusableelement"></span><div class="p-dialog-header" data-pc-section="header"><span id="rcConfirmModalTitleText" class="p-dialog-title" data-pc-section="title">Confirmation</span><div class="p-dialog-header-icons" data-pc-section="icons"><button id="rcConfirmModalCloseBtn" class="p-dialog-header-icon p-dialog-header-close p-link" aria-label="Close" type="button" data-pc-section="closebutton" data-pc-group-section="headericon" data-pd-ripple="true"><svg width="14" height="14" viewBox="0 0 14 14" fill="none" xmlns="http://www.w3.org/2000/svg" class="p-icon p-dialog-header-close-icon" aria-hidden="true" data-pc-section="closebuttonicon"><path d="M8.01186 7.00933L12.27 2.75116C12.341 2.68501 12.398 2.60524 12.4375 2.51661C12.4769 2.42798 12.4982 2.3323 12.4999 2.23529C12.5016 2.13827 12.4838 2.0419 12.4474 1.95194C12.4111 1.86197 12.357 1.78024 12.2884 1.71163C12.2198 1.64302 12.138 1.58893 12.0481 1.55259C11.9581 1.51625 11.8617 1.4984 11.7647 1.50011C11.6677 1.50182 11.572 1.52306 11.4834 1.56255C11.3948 1.60204 11.315 1.65898 11.2488 1.72997L6.99067 5.98814L2.7325 1.72997C2.59553 1.60234 2.41437 1.53286 2.22718 1.53616C2.03999 1.53946 1.8614 1.61529 1.72901 1.74767C1.59663 1.88006 1.5208 2.05865 1.5175 2.24584C1.5142 2.43303 1.58368 2.61419 1.71131 2.75116L5.96948 7.00933L1.71131 11.2675C1.576 11.403 1.5 11.5866 1.5 11.7781C1.5 11.9696 1.576 12.1532 1.71131 12.2887C1.84679 12.424 2.03043 12.5 2.2219 12.5C2.41338 12.5 2.59702 12.424 2.7325 12.2887L6.99067 8.03052L11.2488 12.2887C11.3843 12.424 11.568 12.5 11.7594 12.5C11.9509 12.5 12.1346 12.424 12.27 12.2887C12.4053 12.1532 12.4813 11.9696 12.4813 11.7781C12.4813 11.5866 12.4053 11.403 12.27 11.2675L8.01186 7.00933Z" fill="currentColor"></path></svg><span role="presentation" aria-hidden="true" data-p-ink="true" data-p-ink-active="false" class="p-ink" data-pc-name="ripple" data-pc-section="root"></span></button></div></div><div class="p-dialog-content" data-pc-section="content"><span class="fa-regular fa-triangle-exclamation p-confirm-dialog-icon"></span><span id="rcConfirmModalBody" class="p-confirm-dialog-message">Are you sure?</span></div><div class="p-dialog-footer" data-pc-section="footer"><button id="rcConfirmModalCancelBtn" class="p-button p-component p-confirm-dialog-reject p-button-primary" type="button" aria-label="No" autofocus="" data-pc-name="rejectbutton" data-pc-extend="button" data-pc-section="root" data-pd-ripple="true"><span class="p-button-label" data-pc-section="label">No</span><span role="presentation" aria-hidden="true" data-p-ink="true" data-p-ink-active="false" class="p-ink" data-pc-name="ripple" data-pc-section="root"></span></button><button id="rcConfirmModalConfirmBtn" class="p-button p-component p-confirm-dialog-accept p-button-text" type="button" aria-label="Yes" data-pc-name="acceptbutton" data-pc-extend="button" data-pc-section="root" data-pd-ripple="true"><span id="rcConfirmModalConfirmText" class="p-button-label" data-pc-section="label">Yes</span><span role="presentation" aria-hidden="true" data-p-ink="true" data-p-ink-active="false" class="p-ink" data-pc-name="ripple" data-pc-section="root"></span></button></div><span class="p-hidden-accessible p-hidden-focusable" tabindex="0" role="presentation" aria-hidden="true" data-p-hidden-accessible="true" data-p-hidden-focusable="true" data-pc-section="lastfocusableelement"></span></div></div>
        """
    }
}

String renderBottomAccordionsHtml(Map<String, String> metricOptions, List<String> availableDates, Map liveMetrics, List<String> fileList, Map preloadedViews = null) {
    String apiFilePath = "/apps/api/${app.id}/api/file?access_token=${state.accessToken}"
    String apiLivePath = "/apps/api/${app.id}/api/live?access_token=${state.accessToken}"
    String apiClearPath = "/apps/api/${app.id}/api/clear?access_token=${state.accessToken}"
    String apiUploadPath = "/apps/api/${app.id}/api/uploadMetricFile?access_token=${state.accessToken}"
    String apiImportSensorHistoryPath = "/apps/api/${app.id}/api/importSensorHistory?access_token=${state.accessToken}"
    String apiListViewsPath = "/apps/api/${app.id}/api/views/list?access_token=${state.accessToken}"
    String apiSaveViewPath = "/apps/api/${app.id}/api/views/save?access_token=${state.accessToken}"
    String apiDeleteViewPath = "/apps/api/${app.id}/api/views/delete?access_token=${state.accessToken}"

    Boolean collectionDisabled = isAppDisabled()
    String appIdStr = app.id.toString()
    Map savedViews = (preloadedViews != null) ? preloadedViews : (getChildViewsSummaryMap(false) ?: [:])
    List<String> pendingLines = getBufferedLinesForToday()
    Map<String, String> metricUnits = buildActiveMetricUnits()

    String liveMetricsJson = safeInlineJson(liveMetrics)
    String metricOptionsJson = safeInlineJson(metricOptions)
    String metricUnitsJson = safeInlineJson(metricUnits)
    String availableDatesJson = safeInlineJson(availableDates)
    String fileListJson = safeInlineJson(fileList)
    String savedViewsJson = safeInlineJson(savedViews)
    String pendingLinesJson = safeInlineJson(pendingLines)

    StringBuilder sb = new StringBuilder(16384)

    // 1. Sub App Management Card
    sb.append(renderSubAppManagementAccordionHtml(savedViews ? savedViews.size() : 0))

    // 2. Cached Live Values, File Management, and Confirmation Modal HTML
    sb.append(getStaticBottomAccordionsAndModalHtml())

    sb.append("<script>(function(){")
    sb.append(getSharedJsPrelude())
    sb.append("""
        var DashboardApp = {
            appId: '${appIdStr}',
            isParentMainPage: true,
            apiFilePath: '${apiFilePath}',
            apiLivePath: '${apiLivePath}',
            apiClearPath: '${apiClearPath}',
            apiUploadPath: '${apiUploadPath}',
            apiImportSensorHistoryPath: '${apiImportSensorHistoryPath}',
            apiListViewsPath: '${apiListViewsPath}',
            apiSaveViewPath: '${apiSaveViewPath}',
            apiDeleteViewPath: '${apiDeleteViewPath}',
            metricOptions: ${metricOptionsJson},
            metricUnits: ${metricUnitsJson},
            availableDates: ${availableDatesJson},
            liveMetrics: ${liveMetricsJson},
            fileList: ${fileListJson},
            savedViews: ${savedViewsJson},
            pendingLines: ${pendingLinesJson},
            collectionDisabled: ${collectionDisabled},
            loadedDataPoints: [],
            currentPreset: 'custom',
            currentFromDate: '',
            currentToDate: '',
            storageKey: function(key) { return 'rc_sensor_' + this.appId + '_' + key; },
            init: function() {
                var self = this;
                var liveAccEl = document.getElementById('advancedAccordion');
                if (liveAccEl) liveAccEl.open = false;
                var mgmtAccEl = document.getElementById('mgmtAccordion');
                if (mgmtAccEl) mgmtAccEl.open = false;
                this.setupAccordionToggles([
                    { id: 'advancedAccordion', icon: 'accordionIcon' },
                    { id: 'mgmtAccordion', icon: 'mgmtAccordionIcon' }
                ]);
                if (liveAccEl) {
                    liveAccEl.addEventListener('toggle', function() {
                        if (liveAccEl.open) {
                            if (self.renderAdvancedContent) self.renderAdvancedContent(self.liveMetrics);
                            self.fetchLivePoint();
                        }
                    });
                }
                this.applyThemeAttribute('auto');
                this.setupHubitatThemeObserver();
                this.setupSubAppManagement();
                if (this.availableDates && this.availableDates.length > 0) {
                    this.currentFromDate = this.availableDates[0];
                    this.currentToDate = this.availableDates[this.availableDates.length - 1];
                }
                this.updateVisibilityAndRender();
                if (window.initHubitatPrimeDropdowns) window.initHubitatPrimeDropdowns(document);
                this.setupActionButtons();
                this.startLivePolling();
                this.setupVisibilityListener();
                this.setupSyntheticProxy();
            },
    """)
    sb.append(getSharedDataAndLiveJs())
    sb.append(getParentManagementJs())
    sb.append(getDashboardActionJs())
    sb.append("}; window.DashboardApp = DashboardApp; DashboardApp.init(); })();</script>")

    return sb.toString()
}

String getSharedDataAndLiveJs() {
    return getCachedStaticString("sharedDataAndLiveJs") {
        """
        formatLocalDateStr: function(dtObj) {
            var d = dtObj || new Date();
            var ts = d.getTime();
            var offsetMs = this.getHubTzOffsetMs ? this.getHubTzOffsetMs(ts) : -(d.getTimezoneOffset() * 60000);
            var adj = new Date(ts + offsetMs);
            var y = adj.getUTCFullYear();
            var m = adj.getUTCMonth() + 1;
            var day = adj.getUTCDate();
            return y + '-' + (m < 10 ? '0' + m : m) + '-' + (day < 10 ? '0' + day : day);
        },
        getHubTzOffsetMs: function(epochMs) {
            var hourKey = Math.floor(epochMs / 3600000);
            if (!this._tzOffsetCache) this._tzOffsetCache = {};
            var cached = this._tzOffsetCache[hourKey];
            if (cached !== undefined) return cached;
            var offsetMs = -(new Date(epochMs).getTimezoneOffset() * 60000);
            var tzId = this.hubTimeZone || window._rcHubTimeZone;
            if (tzId && typeof Intl !== 'undefined' && Intl.DateTimeFormat) {
                try {
                    if (!this._hubDtf || this._hubDtfTz !== tzId) {
                        this._hubDtfTz = tzId;
                        this._hubDtf = new Intl.DateTimeFormat('en-US', {
                            timeZone: tzId,
                            year: 'numeric', month: '2-digit', day: '2-digit',
                            hour: '2-digit', minute: '2-digit', second: '2-digit',
                            hour12: false
                        });
                    }
                    var parts = this._hubDtf.formatToParts(new Date(epochMs));
                    var p = {};
                    for (var i = 0; i < parts.length; i++) p[parts[i].type] = parts[i].value;
                    var hr = Number(p.hour);
                    if (hr === 24) hr = 0;
                    var asUtc = Date.UTC(Number(p.year), Number(p.month) - 1, Number(p.day), hr, Number(p.minute), Number(p.second));
                    var baseSec = Math.floor(epochMs / 1000) * 1000;
                    offsetMs = asUtc - baseSec;
                } catch (eTz) {}
            }
            this._tzOffsetCache[hourKey] = offsetMs;
            return offsetMs;
        },
        formatEpochToHubTime: function(epochMs) {
            if (!epochMs) return '';
            var offsetMs = this.getHubTzOffsetMs(epochMs);
            var adj = new Date(epochMs + offsetMs);
            var m = adj.getUTCMonth() + 1;
            var d = adj.getUTCDate();
            var hh = adj.getUTCHours();
            var mm = adj.getUTCMinutes();
            return (m < 10 ? '0' + m : m) + '/' + (d < 10 ? '0' + d : d) + ' ' + (hh < 10 ? '0' + hh : hh) + ':' + (mm < 10 ? '0' + mm : mm);
        },
        formatNumber: function(num) {
            if (num === undefined || num === null || isNaN(num)) return '0';
            return Number(num).toLocaleString(undefined, { minimumFractionDigits: 0, maximumFractionDigits: 2 });
        },
        getSensorAttrFromKey: function(k) {
            var m = String(k || '').match(/^s_[^_]+_(.+)\$/);
            return m ? m[1] : String(k || '');
        },
        getDefaultIcon: function(k) {
            var attr = this.getSensorAttrFromKey ? this.getSensorAttrFromKey(k) : String(k || '');
            var icons = {
                temperature: 'fa-temperature-half',
                humidity: 'fa-droplet',
                illuminance: 'fa-sun',
                power: 'fa-bolt',
                energy: 'fa-plug',
                battery: 'fa-battery-three-quarters',
                pressure: 'fa-gauge',
                carbonDioxide: 'fa-cloud',
                airQualityIndex: 'fa-wind',
                voltage: 'fa-wave-pulse',
                amperage: 'fa-gauge-high',
                ultravioletIndex: 'fa-sun'
            };
            return icons[attr] || 'fa-chart-line';
        },
        detectHubitatTheme: function() {
            try {
                var checkElFlags = function(el) {
                    if (!el) return null;
                    if (el.getAttribute('data-hubitat-theme') === 'dark') return 'dark';
                    if (el.getAttribute('data-hubitat-theme') === 'light') return 'light';
                    var cls = (el.className && typeof el.className === 'string') ? el.className.toLowerCase() : '';
                    if (cls.indexOf('dark') !== -1 || el.getAttribute('data-bs-theme') === 'dark') return 'dark';
                    return null;
                };
                var docEl = document.documentElement;
                var bodyEl = document.body;
                var docFlag = checkElFlags(docEl) || checkElFlags(bodyEl);
                if (docFlag) return docFlag;
                try {
                    if (window.parent && window.parent !== window && window.parent.document) {
                        var pFlag = checkElFlags(window.parent.document.documentElement) || checkElFlags(window.parent.document.body);
                        if (pFlag) return pFlag;
                    }
                } catch (eParent) {}
                var darkLinks = document.querySelectorAll('link[rel="stylesheet"][href*="dark"], style[id*="dark"]');
                if (darkLinks && darkLinks.length > 0) return 'dark';
                var lsKeys = ['darkMode', 'theme', 'he_theme', 'hubitat_theme', 'uiMode', 'colorScheme'];
                for (var k = 0; k < lsKeys.length; k++) {
                    var lsVal = localStorage.getItem(lsKeys[k]);
                    if (lsVal) {
                        var v = String(lsVal).toLowerCase();
                        if (v === 'true' || v === 'dark' || v.indexOf('dark') !== -1) return 'dark';
                        if (v === 'false' || v === 'light') return 'light';
                    }
                }
                var getLum = function(colorStr) {
                    if (!colorStr || colorStr === 'transparent' || colorStr === 'rgba(0, 0, 0, 0)') return null;
                    var m = colorStr.match(/rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)(?:,\\s*([\\d.]+))?\\)/);
                    if (!m) return null;
                    if (m[4] !== undefined && parseFloat(m[4]) < 0.2) return null;
                    var r = parseInt(m[1], 10), g = parseInt(m[2], 10), b = parseInt(m[3], 10);
                    return (0.299 * r) + (0.587 * g) + (0.114 * b);
                };
                var candidates = [];
                var selList = ['body', 'html', 'main', '.mdl-layout__content', '.page-content', '.content', '.mdl-layout', '.wrapper', '#app'];
                for (var s = 0; s < selList.length; s++) {
                    var found = document.querySelector(selList[s]);
                    if (found && candidates.indexOf(found) === -1) candidates.push(found);
                }
                try {
                    if (window.parent && window.parent !== window && window.parent.document) {
                        if (window.parent.document.body) candidates.push(window.parent.document.body);
                        if (window.parent.document.documentElement) candidates.push(window.parent.document.documentElement);
                    }
                } catch (eP2) {}
                for (var i = 0; i < candidates.length; i++) {
                    var el = candidates[i];
                    if (!el) continue;
                    var cs = window.getComputedStyle(el);
                    var bgLum = getLum(cs ? cs.backgroundColor : '');
                    if (bgLum !== null && bgLum < 128) return 'dark';
                }
                if (bodyEl) {
                    var bodyCs = window.getComputedStyle(bodyEl);
                    var fgLum = getLum(bodyCs ? bodyCs.color : '');
                    if (fgLum !== null && fgLum > 150) return 'dark';
                }
            } catch (e) {}
            return (window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches) ? 'dark' : 'light';
        },
        applyThemeAttribute: function(themePref) {
            var resolved = (themePref === 'dark' || themePref === 'light') ? themePref : (this.detectHubitatTheme ? this.detectHubitatTheme() : ((window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches) ? 'dark' : 'light'));
            if (document.documentElement.getAttribute('data-theme') !== resolved) {
                document.documentElement.setAttribute('data-theme', resolved);
            }
            if ((themePref === 'dark' || themePref === 'light') && document.documentElement.getAttribute('data-hubitat-theme') !== resolved) {
                document.documentElement.setAttribute('data-hubitat-theme', resolved);
            }
            return resolved;
        },
        setupAccordionToggles: function(accList) {
            accList.forEach(function(item) {
                var el = document.getElementById(item.id);
                var icon = document.getElementById(item.icon);
                if (!el) return;
                if (icon) icon.textContent = el.open ? '▲' : '▼';
                el.addEventListener('toggle', function() {
                    if (icon) icon.textContent = el.open ? '▲' : '▼';
                });
            });
            if (!window._rcHelpTriggersBound) {
                window._rcHelpTriggersBound = true;
                document.addEventListener('click', function(e) {
                    var trig = e.target && e.target.closest ? e.target.closest('.rc-help-trigger') : null;
                    var inPopup = e.target && e.target.closest ? e.target.closest('.rc-help-popup') : null;
                    if (inPopup) return;
                    var allTrigs = document.querySelectorAll('.rc-help-trigger.rc-help-open');
                    if (trig) {
                        e.preventDefault();
                        e.stopPropagation();
                        var wasOpen = trig.classList.contains('rc-help-open');
                        allTrigs.forEach(function(t) { t.classList.remove('rc-help-open'); });
                        if (wasOpen) {
                            if (typeof trig.blur === 'function') trig.blur();
                        } else {
                            trig.classList.add('rc-help-open');
                        }
                    } else {
                        allTrigs.forEach(function(t) { t.classList.remove('rc-help-open'); });
                    }
                });
                document.addEventListener('keydown', function(e) {
                    if (e.key === 'Escape') {
                        document.querySelectorAll('.rc-help-trigger.rc-help-open').forEach(function(t) {
                            t.classList.remove('rc-help-open');
                            if (typeof t.blur === 'function') t.blur();
                        });
                    }
                });
            }
        },
        isHtmlResponseText: function(txt) {
            if (!txt) return false;
            var s = String(txt).trim().slice(0, 120).toLowerCase();
            return s.indexOf('<!doctype') !== -1 || s.indexOf('<html') !== -1 || s.indexOf('<head') !== -1 || s.indexOf('<body') !== -1;
        },
        fetchDateMetricText: async function(d, bustCache) {
            var self = this;
            var gzName = 'rc_sensor_metrics_' + d + '.json.gz';
            var rawName = 'rc_sensor_metrics_' + d + '.json';
            var hasGz = self.fileList && (self.fileList.indexOf(gzName) !== -1);
            var hasRaw = self.fileList && (self.fileList.indexOf(rawName) !== -1);

            if (!hasGz && !hasRaw && !self.apiFilePath) return '';

            if (!window._rcUseApiFileFallback && (hasGz || hasRaw)) {
                var url = hasGz ? ('/local/' + gzName) : ('/local/' + rawName);
                var fetchUrl = bustCache ? (url + '?t=' + Date.now()) : url;
                try {
                    var resp = await fetch(fetchUrl);
                    var cType = (resp.headers && resp.headers.get) ? (resp.headers.get('content-type') || '').toLowerCase() : '';
                    if (resp.ok && !resp.redirected && cType.indexOf('text/html') === -1) {
                        var text = '';
                        if (url.endsWith('.gz')) {
                            var ds = new DecompressionStream('gzip');
                            var decompressedStream = resp.body.pipeThrough(ds);
                            text = await new Response(decompressedStream).text();
                        } else {
                            text = await resp.text();
                        }
                        if (text && !self.isHtmlResponseText(text)) {
                            return text;
                        }
                    }
                    window._rcUseApiFileFallback = true;
                } catch (eLocal) {
                    window._rcUseApiFileFallback = true;
                }
            }

            if (self.apiFilePath) {
                try {
                    var sep = self.apiFilePath.indexOf('?') !== -1 ? '&' : '?';
                    var apiUrl = self.apiFilePath + sep + 'date=' + encodeURIComponent(d) + (bustCache ? ('&t=' + Date.now()) : '');
                    var apiResp = await fetch(apiUrl);
                    if (apiResp.ok && !apiResp.redirected) {
                        var apiText = await apiResp.text();
                        if (apiText && !self.isHtmlResponseText(apiText)) {
                            return apiText;
                        }
                    }
                } catch (eApi) {}
            }
            return '';
        },
        fetchLivePoint: async function() {
            var self = this;
            if (self.collectionDisabled || !self.apiLivePath) return;
            var liveAcc = document.getElementById('advancedAccordion');
            var isLiveAccOpen = Boolean(liveAcc && liveAcc.open);
            if (self.isParentMainPage && !isLiveAccOpen) return;
            try {
                var sep = self.apiLivePath.indexOf('?') !== -1 ? '&' : '?';
                var resp = await fetch(self.apiLivePath + sep + 't=' + Date.now());
                if (!resp.ok || resp.redirected) return;
                var rawText = await resp.text();
                if (!rawText || self.isHtmlResponseText(rawText)) return;
                var data = JSON.parse(rawText);
                if (data && data.success && data.liveMetrics) {
                    self.liveMetrics = Object.assign(self.liveMetrics || {}, data.liveMetrics);
                    if (Array.isArray(data.pendingLines)) {
                        self.pendingLines = data.pendingLines;
                    }
                    if (self.renderAdvancedContent) self.renderAdvancedContent(self.liveMetrics);
                    if (!self.isParentMainPage && self.onLivePointPolled) {
                        await self.onLivePointPolled(self.liveMetrics.lastRead || '--');
                    }
                }
            } catch (e) {}
        },
        startLivePolling: function() {
            var self = this;
            if (self.renderAdvancedContent) self.renderAdvancedContent(self.liveMetrics);
            if (self.collectionDisabled) return;
            var liveAcc = document.getElementById('advancedAccordion');
            if (liveAcc && liveAcc.open) {
                setTimeout(function() { self.fetchLivePoint(); }, 50);
            }
            if (window._rcPollingTimer) clearInterval(window._rcPollingTimer);
            window._rcPollingTimer = setInterval(function() {
                if (!document.hidden) self.fetchLivePoint();
            }, 60000);
        },
        setupVisibilityListener: function() {
            var self = this;
            if (window._rcVisibilityHandler) document.removeEventListener('visibilitychange', window._rcVisibilityHandler);
            window._rcVisibilityHandler = function() {
                if (!document.hidden) self.fetchLivePoint();
            };
            document.addEventListener('visibilitychange', window._rcVisibilityHandler);
        },
        normalizePoint: function(raw) {
            if (!raw) return null;
            var epoch = raw.epoch !== undefined ? Number(raw.epoch) : (raw.e !== undefined ? Number(raw.e) : 0);
            if (!epoch) return null;
            var time = raw.time || raw.t || this.formatEpochToHubTime(epoch);
            if (!time) return null;
            var out = {
                epoch: epoch,
                time: time
            };
            for (var k in raw) {
                if (Object.prototype.hasOwnProperty.call(raw, k) && /^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+\$/.test(k)) {
                    var v = raw[k];
                    if (v !== undefined && v !== null && v !== '' && !isNaN(v)) {
                        out[k] = Number(v);
                    }
                }
            }
            return out;
        },
        parseColumnarMetricObj: function(obj) {
            if (!obj || obj.v !== 2 || !Array.isArray(obj.e)) return [];
            var n = obj.e.length;
            if (n === 0) return [];
            var scale = Number(obj.s) || 100;
            var result = new Array(n);
            var eArr = obj.e;
            var sensorKeys = [];
            var curVals = {};
            for (var k in obj) {
                if (Object.prototype.hasOwnProperty.call(obj, k) && /^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+\$/.test(k) && Array.isArray(obj[k])) {
                    sensorKeys.push(k);
                    curVals[k] = 0;
                }
            }
            var curE = 0;
            for (var i = 0; i < n; i++) {
                curE += (eArr[i] || 0);
                var pt = {
                    epoch: curE,
                    time: this.formatEpochToHubTime(curE)
                };
                for (var sIdx = 0; sIdx < sensorKeys.length; sIdx++) {
                    var sk = sensorKeys[sIdx];
                    var deltaItem = obj[sk][i];
                    if (deltaItem !== null && deltaItem !== undefined) {
                        curVals[sk] += Number(deltaItem);
                        pt[sk] = (scale === 1) ? curVals[sk] : (curVals[sk] / scale);
                    }
                }
                result[i] = pt;
            }
            return result;
        },
        parseMetricContent: function(text) {
            var self = this;
            var trimmed = text ? text.trim() : '';
            if (!trimmed) return [];
            if (trimmed.startsWith('{"v":2')) {
                try {
                    var colObj = JSON.parse(trimmed);
                    if (colObj && colObj.v === 2 && Array.isArray(colObj.e)) {
                        return self.parseColumnarMetricObj(colObj);
                    }
                } catch (eCol) {}
            }
            var jsonList = [];
            if (trimmed.startsWith('[')) {
                try {
                    var parsedArr = JSON.parse(trimmed);
                    if (Array.isArray(parsedArr)) {
                        for (var i = 0; i < parsedArr.length; i++) {
                            var normArr = self.normalizePoint(parsedArr[i]);
                            if (normArr) jsonList.push(normArr);
                        }
                        return jsonList;
                    }
                } catch (eArr) {}
            }
            var lines = trimmed.split(/\\r?\\n/);
            for (var j = 0; j < lines.length; j++) {
                var l = lines[j].trim();
                if (l.endsWith(',')) l = l.slice(0, -1).trim();
                if (l.length > 0 && l.startsWith('{') && l.endsWith('}')) {
                    try {
                        var obj = JSON.parse(l);
                        if (obj && obj.v === 2 && Array.isArray(obj.e)) {
                            var expanded = self.parseColumnarMetricObj(obj);
                            for (var k = 0; k < expanded.length; k++) jsonList.push(expanded[k]);
                        } else {
                            var norm = self.normalizePoint(obj);
                            if (norm) jsonList.push(norm);
                        }
                    } catch (err) {}
                }
            }
            return jsonList;
        },
        loadSelectedDateFiles: async function() {
            var self = this;
            if (!self.availableDates || self.availableDates.length === 0) {
                self._isLoadingFiles = false;
                self.loadedDataPoints = [];
                if (self.updateVisibilityAndRender) self.updateVisibilityAndRender();
                else if (self.renderAllCharts) self.renderAllCharts();
                return;
            }
            self._isLoadingFiles = true;
            var fromVal = self.currentFromDate || self.availableDates[0];
            var toVal = self.currentToDate || self.availableDates[self.availableDates.length - 1];
            var selectedDates = self.availableDates.filter(function(d) { return d >= fromVal && d <= toVal; });
            var todayStr = self.formatLocalDateStr(new Date());
            window._rcDateFileCache = window._rcDateFileCache || {};

            var batchResults = new Array(selectedDates.length);
            var nextDateIdx = 0;
            var maxConcurrent = Math.min(8, selectedDates.length);
            async function fetchSingleDate(d) {
                var isToday = (d === todayStr);
                if (!isToday && window._rcDateFileCache[d]) {
                    return window._rcDateFileCache[d];
                }
                var text = await self.fetchDateMetricText(d, isToday);
                if (text) {
                    var parsed = self.parseMetricContent(text);
                    if (!isToday && parsed.length > 0) {
                        window._rcDateFileCache[d] = parsed;
                    }
                    return parsed;
                }
                return [];
            }
            var workers = [];
            for (var w = 0; w < maxConcurrent; w++) {
                workers.push((async function() {
                    while (nextDateIdx < selectedDates.length) {
                        var idx = nextDateIdx++;
                        batchResults[idx] = await fetchSingleDate(selectedDates[idx]);
                    }
                })());
            }
            await Promise.all(workers);
            var combined = [];
            for (var b = 0; b < batchResults.length; b++) combined = combined.concat(batchResults[b]);
            if (selectedDates.indexOf(todayStr) !== -1 && Array.isArray(self.pendingLines) && self.pendingLines.length > 0) {
                var pendingParsed = self.parseMetricContent(self.pendingLines.join('\\n'));
                for (var pIdx = 0; pIdx < pendingParsed.length; pIdx++) {
                    var pPt = pendingParsed[pIdx];
                    var dup = false;
                    for (var cIdx = Math.max(0, combined.length - 25); cIdx < combined.length; cIdx++) {
                        if (combined[cIdx].epoch === pPt.epoch || combined[cIdx].time === pPt.time) {
                            dup = true;
                            break;
                        }
                    }
                    if (!dup) combined.push(pPt);
                }
            }
            self.loadedDataPoints = combined.filter(function(item) { return item && Number(item.epoch) > 0 && item.time; }).sort(function(a, b) { return (a.epoch || 0) - (b.epoch || 0); });
            if (self.loadedDataPoints.length > 0 && self.liveMetrics && self.liveMetrics.lastRead === '--') {
                var latestPt = self.loadedDataPoints[self.loadedDataPoints.length - 1];
                self.liveMetrics.lastRead = latestPt.time || '--';
                Object.keys(self.metricOptions || {}).forEach(function(k) {
                    if (latestPt[k] !== undefined && latestPt[k] !== null) self.liveMetrics[k] = latestPt[k];
                });
                if (self.renderAdvancedContent) self.renderAdvancedContent(self.liveMetrics);
            }
            self._isLoadingFiles = false;
            if (self.updateVisibilityAndRender) self.updateVisibilityAndRender();
            else if (self.renderAllCharts) self.renderAllCharts();
        },
        """
    }
}

String getParentManagementJs() {
    return getCachedStaticString("parentManagementJs") {
        """
        setupHubitatThemeObserver: function() {
            var self = this;
            var refreshTheme = function() {
                self.applyThemeAttribute('auto');
            };
            if (typeof MutationObserver !== 'undefined') {
                var obs = new MutationObserver(refreshTheme);
                if (document.documentElement) obs.observe(document.documentElement, { attributes: true, attributeFilter: ['class', 'data-bs-theme', 'data-hubitat-theme'] });
                if (document.body) obs.observe(document.body, { attributes: true, attributeFilter: ['class', 'data-bs-theme', 'data-hubitat-theme'] });
            }
            if (window.matchMedia) {
                window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', refreshTheme);
            }
        },
        setupSyntheticProxy: function() {
            function findNativeElement() {
                var all = document.querySelectorAll('a, button, input[type="submit"], input[type="button"]');
                for (var i = 0; i < all.length; i++) {
                    var el = all[i];
                    if (el.id === 'dataCollectionProxyCard' || el.closest('#dataCollectionProxyCard') || el.id === 'topGearConfigBtn') continue;
                    var txt = (el.innerText || el.textContent || el.value || '').trim();
                    var href = el.getAttribute('href') || '';
                    var name = el.getAttribute('name') || '';
                    if (txt === 'Sensor Collection' || txt === 'Metric Collection' || href.indexOf('configPage') !== -1 || name === 'toConfigPage' || name.indexOf('configPage') !== -1) return el;
                }
                return null;
            }
            function hideNativeRow() {
                var el = findNativeElement();
                if (el) {
                    var cell = el.closest('.mdl-cell') || el.closest('.form-group') || el.parentElement;
                    if (cell && cell !== document.body && !cell.contains(document.getElementById('dataCollectionProxyCard'))) {
                        cell.classList.add('native-config-hidden');
                        cell.style.setProperty('display', 'none', 'important');
                    } else {
                        el.classList.add('native-config-hidden');
                        el.style.setProperty('display', 'none', 'important');
                    }
                }
            }
            hideNativeRow();
            setTimeout(hideNativeRow, 50);
            setTimeout(hideNativeRow, 250);
            function openConfigPage(e) {
                if (e) {
                    e.preventDefault();
                    e.stopPropagation();
                }
                var target = findNativeElement();
                if (target) {
                    if (typeof target.click === 'function') target.click();
                    else {
                        var evt = new MouseEvent('click', { bubbles: true, cancelable: true, view: window });
                        target.dispatchEvent(evt);
                    }
                } else {
                    var form = document.querySelector('form');
                    if (form) {
                        var hidden = document.createElement('input');
                        hidden.type = 'hidden';
                        hidden.name = 'action_configPage';
                        hidden.value = 'Sensor Collection';
                        form.appendChild(hidden);
                        form.submit();
                    } else {
                        window.location.href = window.location.pathname + '?page=configPage';
                    }
                }
            }
            var proxyCard = document.getElementById('dataCollectionProxyCard');
            if (proxyCard) proxyCard.addEventListener('click', openConfigPage);
            var topGearBtn = document.getElementById('topGearConfigBtn');
            if (topGearBtn) topGearBtn.addEventListener('click', openConfigPage);
        },
        showConfirmModal: function(options) {
            var modal = document.getElementById('rcConfirmModal');
            var titleEl = document.getElementById('rcConfirmModalTitleText');
            var bodyEl = document.getElementById('rcConfirmModalBody');
            var closeBtn = document.getElementById('rcConfirmModalCloseBtn');
            var cancelBtn = document.getElementById('rcConfirmModalCancelBtn');
            var confirmBtn = document.getElementById('rcConfirmModalConfirmBtn');
            var confirmTextEl = document.getElementById('rcConfirmModalConfirmText');
            if (!modal || !confirmBtn || !cancelBtn) {
                if (window.confirm(options.message || 'Are you sure?')) {
                    if (typeof options.onConfirm === 'function') options.onConfirm();
                }
                return;
            }
            if (titleEl) titleEl.textContent = options.title || 'Confirmation';
            if (bodyEl) bodyEl.innerHTML = options.htmlMessage || escapeHtml(options.message || 'Are you sure?');
            var cText = options.confirmText || 'Yes';
            if (confirmTextEl) confirmTextEl.textContent = cText;
            confirmBtn.setAttribute('aria-label', cText);

            function closeModal() {
                modal.classList.remove('rc-modal-open');
                document.removeEventListener('keydown', onKeyDown);
            }
            function onKeyDown(evt) {
                if (evt.key === 'Escape') closeModal();
            }

            if (closeBtn) {
                closeBtn.onclick = function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    closeModal();
                };
            }
            cancelBtn.onclick = function(e) {
                if (e) { e.preventDefault(); e.stopPropagation(); }
                closeModal();
            };
            modal.onclick = function(e) {
                if (e && e.target === modal) closeModal();
            };
            confirmBtn.onclick = function(e) {
                if (e) { e.preventDefault(); e.stopPropagation(); }
                closeModal();
                if (typeof options.onConfirm === 'function') options.onConfirm();
            };

            document.addEventListener('keydown', onKeyDown);
            modal.classList.add('rc-modal-open');
            try { cancelBtn.focus(); } catch (err) {}
        },
        renderSubAppList: function() {
            var self = this;
            var container = document.getElementById('subAppListContainer');
            if (!container) return;
            var viewsMap = self.savedViews || {};
            var ids = Object.keys(viewsMap).sort(function(a, b) { return Number(a) - Number(b); });
            var kpiCountEl = document.getElementById('kpiSubAppCount');
            if (kpiCountEl) kpiCountEl.textContent = String(ids.length);
            var totalCountEl = document.getElementById('subAppTotalCount');
            if (totalCountEl) totalCountEl.textContent = ids.length + ' total';

            if (ids.length === 0) {
                container.innerHTML = '<div class="surface-ground border-1 surface-border border-round-lg p-3 text-center text-600 text-sm">No Sub-Apps created yet. Enter a name below and click Save to create one.</div>';
                return;
            }
            var presetLabels = {
                day: 'Latest Day',
                week: 'Latest Week',
                month: 'Latest Month',
                year: 'Latest Year',
                custom: 'Specific Date Range'
            };
            var granLabels = {
                '1': 'Raw (1m)',
                '5': '5-Minute Average',
                '15': '15-Minute Average',
                '60': '1-Hour Average'
            };
            var themeLabels = {
                auto: 'Auto',
                light: 'Light',
                dark: 'Dark'
            };
            var allMetricKeys = Object.keys(self.metricOptions || {});
            var fallbackFirstKey = allMetricKeys.length > 0 ? allMetricKeys[0] : '';

            var html = '';
            var tagCls = 'inline-block border-round text-xs font-semibold px-2 py-1 surface-ground border-1 surface-border text-900';
            ids.forEach(function(id) {
                var v = viewsMap[id] || {};
                var childId = v.id || id;
                var label = v.label || ('Graph View #' + childId);

                var presetKey = String(v.preset || 'day');
                var dateRangeStr = presetLabels[presetKey] || presetKey;
                if (presetKey === 'custom') {
                    var fDate = v.fromDate || '--';
                    var tDate = v.toDate || '--';
                    dateRangeStr = fDate + ' to ' + tDate;
                }

                var granKey = String(v.granularity || '1');
                var granStr = granLabels[granKey] || (granKey + 'm');
                var smoothLabels = { off: 'Off', light: 'Light', medium: 'Medium', high: 'High' };
                var smoothKey = String(v.smoothing || 'off').toLowerCase();
                var smoothStr = 'Smoothing: ' + (smoothLabels[smoothKey] || 'Off');

                var yScaleStr = (String(v.yScale || 'full') === 'adjusted') ? 'Y-Scale: Adjusted (±10%)' : 'Y-Scale: Full Range';
                var titlesStr = (String(v.showTitles || 'true') === 'false') ? 'Titles: Hidden' : 'Titles: Shown';
                var statsStr = (String(v.showStats || 'true') === 'false') ? 'Stats: Hidden' : 'Stats: Shown';
                var syncScrubStr = (String(v.syncScrub || 'true') === 'false') ? 'Crosshair: Off' : 'Crosshair: Synced';
                var themeStr = 'Theme: ' + (themeLabels[String(v.theme || 'auto')] || String(v.theme || 'auto'));
                var zoomStr = (String(v.zoom || 'false') === 'true') ? 'Zoom: On' : 'Zoom: Off';
                var colsNum = Math.min(Math.max(parseInt(String(v.cols || '1'), 10) || 1, 1), 10);
                var layoutStr = (colsNum === 1) ? '1 Column (Stacked)' : (colsNum + ' Columns');
                var heightStr = 'Height: ' + String(v.height || '320px');

                var metricsArr = Array.isArray(v.metrics) ? v.metrics : String(v.metrics || fallbackFirstKey).split(',').filter(Boolean);
                var metricNames = metricsArr.map(function(k) {
                    return (v.labels && v.labels[k]) ? v.labels[k] : (self.metricOptions && self.metricOptions[k] ? self.metricOptions[k] : k);
                }).join(', ');
                if (!metricNames) metricNames = 'None';

                var configUrl = '/installedapp/configure/' + encodeURIComponent(childId);
                html += '<div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3">' +
                        '<div class="flex align-items-start gap-3 flex-1 min-w-0">' +
                        '<div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info"><i class="fa-regular fa-chart-line text-xl"></i></div>' +
                        '<div class="flex-1 min-w-0">' +
                        '<a href="' + configUrl + '" class="font-semibold text-900 text-base no-underline hover:underline">' + escapeHtml(label) + '</a>' +
                        '<div class="flex flex-wrap gap-1 mt-2">' +
                        '<span class="' + tagCls + '">' + escapeHtml(dateRangeStr) + '</span>' +
                        '<span class="' + tagCls + '">' + escapeHtml(granStr) + '</span>' +
                        '<span class="' + tagCls + '">' + escapeHtml(smoothStr) + '</span>' +
                        '<span class="' + tagCls + '">' + escapeHtml(layoutStr) + '</span>' +
                        '<span class="' + tagCls + '">' + escapeHtml(heightStr) + '</span>' +
                        '<span class="' + tagCls + '">' + escapeHtml(yScaleStr) + '</span>' +
                        '<span class="' + tagCls + '">' + escapeHtml(themeStr) + '</span>' +
                        '<span class="' + tagCls + '">' + escapeHtml(titlesStr) + '</span>' +
                        '<span class="' + tagCls + '">' + escapeHtml(statsStr) + '</span>' +
                        '<span class="' + tagCls + '">' + escapeHtml(syncScrubStr) + '</span>' +
                        '<span class="' + tagCls + '">' + escapeHtml(zoomStr) + '</span>' +
                        '</div>' +
                        '<div class="text-sm text-600 line-height-3 mt-1"><strong class="text-900 font-semibold">Visible Graphs:</strong> ' + escapeHtml(metricNames) + '</div>' +
                        '</div>' +
                        '</div>' +
                        '<div class="flex flex-wrap align-items-center gap-2 flex-shrink-0">' +
                        '<a href="' + configUrl + '" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 no-underline"><span class="p-button-icon p-button-icon-left fa-regular fa-arrow-up-right-from-square"></span><span class="p-button-label">Open</span></a>' +
                        '<button type="button" class="p-button p-component reliability-action-button p-button-rounded p-button-danger px-3 white-space-nowrap flex-shrink-0 btn-delete-subapp" data-id="' + escapeHtml(childId) + '" data-label="' + escapeHtml(label) + '"><span class="p-button-icon p-button-icon-left fa-regular fa-trash-can"></span><span class="p-button-label">Delete</span></button>' +
                        '</div>' +
                        '</div>';
            });
            container.innerHTML = html;

            container.querySelectorAll('.btn-delete-subapp').forEach(function(btn) {
                btn.addEventListener('click', function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    var targetId = btn.getAttribute('data-id');
                    var targetLabel = btn.getAttribute('data-label') || ('Sub-App #' + targetId);
                    self.showConfirmModal({
                        title: 'Confirmation',
                        htmlMessage: 'This will remove <strong>' + escapeHtml(targetLabel) + '</strong>. Are you sure?',
                        confirmText: 'Yes',
                        onConfirm: async function() {
                            btn.disabled = true;
                            btn.innerHTML = '<span class="p-button-label">Deleting...</span>';
                            try {
                                var resp = await fetch(self.apiDeleteViewPath, {
                                    method: 'POST',
                                    headers: { 'Content-Type': 'application/json' },
                                    body: JSON.stringify({ id: targetId })
                                });
                                var data = await resp.json();
                                if (resp.ok && data && data.success) {
                                    self.savedViews = data.savedViews || {};
                                    self.renderSubAppList();
                                } else {
                                    btn.disabled = false;
                                    btn.innerHTML = '<span class="p-button-icon p-button-icon-left fa-regular fa-trash-can"></span><span class="p-button-label">Delete</span>';
                                }
                            } catch (err) {
                                btn.disabled = false;
                                btn.innerHTML = '<span class="p-button-icon p-button-icon-left fa-regular fa-trash-can"></span><span class="p-button-label">Delete</span>';
                            }
                        }
                    });
                });
            });
        },
        lazyRefreshSubAppList: async function() {
            var self = this;
            if (!self.apiListViewsPath || self._isRefreshingViews) return;
            self._isRefreshingViews = true;
            try {
                var sep = self.apiListViewsPath.indexOf('?') !== -1 ? '&' : '?';
                var resp = await fetch(self.apiListViewsPath + sep + 't=' + Date.now());
                if (resp.ok) {
                    var data = await resp.json();
                    if (data && data.success && data.savedViews) {
                        var prevJson = JSON.stringify(self.savedViews || {});
                        var nextJson = JSON.stringify(data.savedViews || {});
                        if (prevJson !== nextJson) {
                            self.savedViews = data.savedViews;
                            self.renderSubAppList();
                        }
                    }
                }
            } catch (err) {
            } finally {
                self._isRefreshingViews = false;
            }
        },
        setupSubAppManagement: function() {
            var self = this;
            self.renderSubAppList();
            setTimeout(function() { self.lazyRefreshSubAppList(); }, 100);
            window.addEventListener('pageshow', function() {
                setTimeout(function() { self.lazyRefreshSubAppList(); }, 50);
            });
            document.addEventListener('visibilitychange', function() {
                if (!document.hidden) self.lazyRefreshSubAppList();
            });
            var nameInput = document.getElementById('newSubAppNameInput');
            var saveBtn = document.getElementById('saveNewSubAppBtn');
            var saveOpenBtn = document.getElementById('saveAndOpenNewSubAppBtn');

            async function createSubApp(openAfterSave, triggerBtn) {
                if (!triggerBtn) return;
                if (saveBtn) saveBtn.disabled = true;
                if (saveOpenBtn) saveOpenBtn.disabled = true;
                var origHtml = triggerBtn.getAttribute('data-orig-html') || triggerBtn.innerHTML;
                triggerBtn.setAttribute('data-orig-html', origHtml);
                triggerBtn.innerHTML = '<span class="p-button-label">Saving...</span>';

                var customLabel = (nameInput && nameInput.value.trim() !== '') ? nameInput.value.trim() : '';
                try {
                    var resp = await fetch(self.apiSaveViewPath, {
                        method: 'POST',
                        headers: { 'Content-Type': 'application/json' },
                        body: JSON.stringify({ label: customLabel })
                    });
                    var data = await resp.json();
                    if (resp.ok && data && data.success) {
                        if (openAfterSave && data.id) {
                            window.location.href = '/installedapp/configure/' + encodeURIComponent(data.id);
                            return;
                        }
                        self.savedViews = data.savedViews || {};
                        self.renderSubAppList();
                        if (nameInput) nameInput.value = '';
                        triggerBtn.innerHTML = '<span class="p-button-icon p-button-icon-left fa-regular fa-check"></span><span class="p-button-label">Saved!</span>';
                        setTimeout(function() {
                            triggerBtn.innerHTML = origHtml;
                            if (saveBtn) saveBtn.disabled = false;
                            if (saveOpenBtn) saveOpenBtn.disabled = false;
                        }, 1500);
                    } else {
                        alert(data && data.error ? data.error : 'Failed to create Child Sub-App. Ensure Hub Sensor Graphing View is installed and OAuth-enabled in Apps Code.');
                        triggerBtn.innerHTML = origHtml;
                        if (saveBtn) saveBtn.disabled = false;
                        if (saveOpenBtn) saveOpenBtn.disabled = false;
                    }
                } catch (err) {
                    triggerBtn.innerHTML = origHtml;
                    if (saveBtn) saveBtn.disabled = false;
                    if (saveOpenBtn) saveOpenBtn.disabled = false;
                }
            }

            if (saveBtn) {
                saveBtn.addEventListener('click', function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    createSubApp(false, saveBtn);
                });
            }
            if (saveOpenBtn) {
                saveOpenBtn.addEventListener('click', function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    createSubApp(true, saveOpenBtn);
                });
            }
        },
        renderAdvancedContent: function(metrics) {
            var lastReadText = (metrics && metrics.lastRead) ? metrics.lastRead : '--';
            var lastReadSpan = document.getElementById('lastReadVal');
            if (lastReadSpan) lastReadSpan.textContent = lastReadText;
            var headerLastReadSpan = document.getElementById('headerLastReadVal');
            if (headerLastReadSpan) headerLastReadSpan.textContent = lastReadText;
            var liveAccEl = document.getElementById('advancedAccordion');
            if (liveAccEl && !liveAccEl.open) return;
            var contentEl = document.getElementById('advancedContent');
            if (!contentEl) return;
            var keys = Object.keys(this.metricOptions || {});
            if (keys.length === 0) {
                contentEl.innerHTML = '<div class="surface-ground border-1 surface-border border-round-lg p-3 text-center text-600 text-sm">No sensors selected yet. Click <strong>Configure</strong> above to choose numeric sensors to monitor.</div>';
                return;
            }
            var html = '<table class="w-full table-spacing-normal">';
            for (var i = 0; i < keys.length; i++) {
                var k = keys[i];
                var rawLbl = this.metricOptions[k] || k;
                var cleanLbl = rawLbl.replace(/\\s*\\([^)]+\\)\\s*\$/, '');
                var unit = (this.metricUnits && this.metricUnits[k]) ? this.metricUnits[k] : '';
                var val = metrics ? metrics[k] : undefined;
                var displayVal = (val !== undefined && val !== null && !isNaN(val)) ? (this.formatNumber(val) + (unit ? (' ' + unit) : '')) : '--';
                var iconClass = this.getDefaultIcon(k);
                html += '<tr class="py-1">' +
                        '<td class="py-1 px-3 border-round-xl bg-hubitat-neutral-10" style="overflow-wrap: anywhere;">' +
                        '<div class="flex align-items-center justify-content-between gap-3">' +
                        '<span class="font-semibold flex align-items-center gap-2 text-900">' +
                        '<i class="fa-regular ' + iconClass + ' text-600 fa-fw"></i>' +
                        '<span>' + escapeHtml(cleanLbl) + '</span>' +
                        '</span>' +
                        '<span class="text-right">' + escapeHtml(displayVal) + '</span>' +
                        '</div>' +
                        '</td>' +
                        '</tr>';
            }
            html += '</table>';
            contentEl.innerHTML = html;
        },
        """
    }
}

String getDashboardActionJs() {
    return getCachedStaticString("dashboardActionJs") {
        """
        updateVisibilityAndRender: function() {
            var exportCsvBtn = document.getElementById('exportCsvBtn');
            var exportJsonBtn = document.getElementById('exportJsonBtn');
            var exportRangeGroup = document.getElementById('exportDateRangeGroup');
            var clearBtn = document.getElementById('clearDataBtn');

            var hasFiles = Boolean(this.availableDates && this.availableDates.length > 0);

            if (clearBtn) clearBtn.style.display = hasFiles ? 'inline-flex' : 'none';
            if (exportCsvBtn) exportCsvBtn.style.display = hasFiles ? 'inline-flex' : 'none';
            if (exportJsonBtn) exportJsonBtn.style.display = hasFiles ? 'inline-flex' : 'none';
            if (exportRangeGroup) exportRangeGroup.style.display = hasFiles ? 'flex' : 'none';

            if (hasFiles) {
                this.renderExportDateOptions();
            }
        },
        renderExportDateOptions: function() {
            var fromSel = document.getElementById('exportDateFrom');
            var toSel = document.getElementById('exportDateTo');
            var dates = this.availableDates || [];
            if (!fromSel || !toSel || dates.length === 0) return;

            if (!this.currentFromDate || dates.indexOf(this.currentFromDate) === -1) {
                this.currentFromDate = dates[0];
            }
            if (!this.currentToDate || dates.indexOf(this.currentToDate) === -1) {
                this.currentToDate = dates[dates.length - 1];
            }
            if (this.currentFromDate > this.currentToDate) {
                this.currentToDate = this.currentFromDate;
            }

            fromSel.innerHTML = '';
            for (var i = 0; i < dates.length; i++) {
                var dFrom = dates[i];
                if (dFrom <= this.currentToDate) {
                    var optF = document.createElement('option');
                    optF.value = dFrom;
                    optF.textContent = dFrom;
                    if (dFrom === this.currentFromDate) optF.selected = true;
                    fromSel.appendChild(optF);
                }
            }

            toSel.innerHTML = '';
            for (var j = 0; j < dates.length; j++) {
                var dTo = dates[j];
                if (dTo >= this.currentFromDate) {
                    var optT = document.createElement('option');
                    optT.value = dTo;
                    optT.textContent = dTo;
                    if (dTo === this.currentToDate) optT.selected = true;
                    toSel.appendChild(optT);
                }
            }
            if (window.initHubitatPrimeDropdowns) window.initHubitatPrimeDropdowns(document);
        },
        buildSparsePointObj: function(item) {
            var rec = { e: item.epoch };
            for (var k in item) {
                if (Object.prototype.hasOwnProperty.call(item, k) && /^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+\$/.test(k)) {
                    var v = item[k];
                    if (v !== undefined && v !== null && !isNaN(v)) {
                        rec[k] = Number(v);
                    }
                }
            }
            return rec;
        },
        processImportedPoints: async function(importedPoints, btnEl, e) {
            var self = this;
            if (e) { e.preventDefault(); e.stopPropagation(); }

            if (!importedPoints || importedPoints.length === 0) {
                if (btnEl) {
                    btnEl.textContent = '⚠ No Data Found';
                    setTimeout(function() { btnEl.innerHTML = btnEl.getAttribute('data-original-html') || btnEl.getAttribute('data-original-text'); btnEl.disabled = false; }, 2000);
                }
                return;
            }

            self.loadedDataPoints = [];
            var grouped = {};
            importedPoints.forEach(function(item) {
                var dt = new Date(Number(item.epoch));
                if (isNaN(dt.getTime())) return;
                var dateKey = self.formatLocalDateStr(dt);
                if (!grouped[dateKey]) grouped[dateKey] = [];
                grouped[dateKey].push(item);
            });

            var dateKeys = Object.keys(grouped);

            for (var j = 0; j < dateKeys.length; j++) {
                var dk = dateKeys[j];
                var incomingLinesForDay = grouped[dk];
                var existingLinesForDay = [];
                var existingText = await self.fetchDateMetricText(dk, true);
                if (existingText) {
                    existingLinesForDay = self.parseMetricContent(existingText);
                }

                var lineMap = {};
                existingLinesForDay.forEach(function(item) {
                    if (item && item.epoch) lineMap[item.epoch] = item;
                });

                incomingLinesForDay.forEach(function(item) {
                    if (item && item.epoch) {
                        lineMap[item.epoch] = Object.assign({}, lineMap[item.epoch] || {}, item);
                    }
                });

                var mergedLines = Object.values(lineMap).sort(function(a, b) {
                    return (Number(a.epoch) || 0) - (Number(b.epoch) || 0);
                });

                var fileContent = mergedLines.map(function(item) {
                    return JSON.stringify(self.buildSparsePointObj(item));
                }).join('\\n') + '\\n';

                await fetch(self.apiUploadPath, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({
                        name: 'rc_sensor_metrics_' + dk + '.json',
                        content: fileContent
                    })
                });
            }

            if (btnEl) {
                btnEl.textContent = '✓ Imported (' + importedPoints.length + ')';
                setTimeout(function() {
                    btnEl.innerHTML = btnEl.getAttribute('data-original-html') || btnEl.getAttribute('data-original-text');
                    btnEl.disabled = false;
                    window.location.reload();
                }, 1500);
            }
        },
        parseCsvMetricFile: function(csvText) {
            var self = this;
            var lines = csvText.split(/\\r?\\n/).filter(function(l) { return l.trim().length > 0; });
            if (lines.length < 2) return [];

            function parseCsvLine(str) {
                var result = []; var cur = '', inQuotes = false;
                for (var i = 0; i < str.length; i++) {
                    var c = str[i];
                    if (c === '"') {
                        if (inQuotes && str[i + 1] === '"') { cur += '"'; i++; }
                        else inQuotes = !inQuotes;
                    } else if (c === ',' && !inQuotes) {
                        result.push(cur.trim()); cur = '';
                    } else { cur += c; }
                }
                result.push(cur.trim());
                return result;
            }

            var rawHeaders = parseCsvLine(lines[0]);
            var headers = rawHeaders.map(function(h) { return h.toLowerCase().replace(/[^a-z0-9_]/g, ''); });
            var headersAlphaNum = rawHeaders.map(function(h) { return h.toLowerCase().replace(/[^a-z0-9]/g, ''); });
            var records = [];

            for (var i = 1; i < lines.length; i++) {
                var cols = parseCsvLine(lines[i]);
                if (cols.length < 2) continue;
                var row = {};
                for (var c = 0; c < headers.length; c++) {
                    var colName = headersAlphaNum[c];
                    var rawHeaderClean = headers[c];
                    var colVal = cols[c] !== undefined ? cols[c] : '';
                    if (colName === 'epoch' || colName === 'e') row.epoch = Number(colVal);
                    else if (colName === 'timestamp' || colName === 'time' || colName === 't') row.time = colVal;
                    else if (/^s_[a-z0-9]+_[a-z0-9]+\$/.test(rawHeaderClean)) {
                        if (colVal !== '' && !isNaN(colVal)) row[rawHeaders[c].trim()] = Number(colVal);
                    } else {
                        var matchedKey = null;
                        Object.keys(self.metricOptions).forEach(function(k) {
                            var titleClean = (self.metricOptions[k] || k).toLowerCase().replace(/[^a-z0-9]/g, '');
                            var keyClean = k.toLowerCase().replace(/[^a-z0-9]/g, '');
                            if (colName === keyClean || colName === titleClean) matchedKey = k;
                        });
                        if (matchedKey && colVal !== '' && !isNaN(colVal)) row[matchedKey] = Number(colVal);
                    }
                }
                var norm = self.normalizePoint(row);
                if (norm) records.push(norm);
            }
            return records;
        },
        setupActionButtons: function() {
            var self = this;
            var fromSel = document.getElementById('exportDateFrom');
            var toSel = document.getElementById('exportDateTo');
            if (fromSel) {
                fromSel.addEventListener('change', function() {
                    self.currentFromDate = fromSel.value;
                    if (self.currentToDate < self.currentFromDate) {
                        self.currentToDate = self.currentFromDate;
                    }
                    self.loadedDataPoints = [];
                    self.renderExportDateOptions();
                });
            }
            if (toSel) {
                toSel.addEventListener('change', function() {
                    self.currentToDate = toSel.value;
                    if (self.currentFromDate > self.currentToDate) {
                        self.currentFromDate = self.currentToDate;
                    }
                    self.loadedDataPoints = [];
                    self.renderExportDateOptions();
                });
            }
            var exportJsonBtn = document.getElementById('exportJsonBtn');
            if (exportJsonBtn) {
                exportJsonBtn.addEventListener('click', async function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    if (!self.loadedDataPoints || self.loadedDataPoints.length === 0) {
                        var origHtml = exportJsonBtn.innerHTML;
                        exportJsonBtn.disabled = true;
                        exportJsonBtn.textContent = 'Loading Data...';
                        try {
                            await self.loadSelectedDateFiles();
                        } finally {
                            exportJsonBtn.disabled = false;
                            exportJsonBtn.innerHTML = origHtml;
                        }
                    }
                    if (!self.loadedDataPoints || self.loadedDataPoints.length === 0) {
                        alert('No sensor data available in the selected date range to export.');
                        return;
                    }
                    var jsonContent = JSON.stringify(self.loadedDataPoints, null, 2);
                    var blob = new Blob([jsonContent], { type: 'application/json;charset=utf-8;' });
                    var link = document.createElement('a');
                    var url = URL.createObjectURL(blob);
                    var rangeStr = (self.currentFromDate && self.currentToDate) ? (self.currentFromDate === self.currentToDate ? self.currentFromDate : (self.currentFromDate + '_to_' + self.currentToDate)) : self.formatLocalDateStr(new Date());
                    link.setAttribute('href', url);
                    link.setAttribute('download', 'rc_sensor_metrics_' + rangeStr + '.json');
                    link.style.visibility = 'hidden';
                    document.body.appendChild(link);
                    link.click();
                    document.body.removeChild(link);
                    URL.revokeObjectURL(url);
                });
            }
            var exportCsvBtn = document.getElementById('exportCsvBtn');
            if (exportCsvBtn) {
                exportCsvBtn.addEventListener('click', async function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    if (!self.loadedDataPoints || self.loadedDataPoints.length === 0) {
                        var origHtml = exportCsvBtn.innerHTML;
                        exportCsvBtn.disabled = true;
                        exportCsvBtn.textContent = 'Loading Data...';
                        try {
                            await self.loadSelectedDateFiles();
                        } finally {
                            exportCsvBtn.disabled = false;
                            exportCsvBtn.innerHTML = origHtml;
                        }
                    }
                    if (!self.loadedDataPoints || self.loadedDataPoints.length === 0) {
                        alert('No sensor data available in the selected date range to export.');
                        return;
                    }
                    function quoteCsvCell(val) {
                        var s = String(val !== undefined && val !== null ? val : '');
                        if (/^[=+\\-@\\t\\r]/.test(s) && !/^-\\d+(\\.\\d+)?\$/.test(s)) {
                            s = "'" + s;
                        }
                        return '"' + s.replace(/"/g, '""') + '"';
                    }
                    var allMetricKeys = Object.keys(self.metricOptions);
                    var header = 'Epoch,Timestamp';
                    allMetricKeys.forEach(function(k) { header += ',' + quoteCsvCell(self.metricOptions[k] || k); });

                    var csvContent = header + '\\n';
                    for (var i = 0; i < self.loadedDataPoints.length; i++) {
                        var row = self.loadedDataPoints[i];
                        var line = Number(row.epoch || 0) + ',' + quoteCsvCell(row.time || '');
                        allMetricKeys.forEach(function(k) {
                            var val = row[k] !== undefined && row[k] !== null ? Number(row[k]) : '';
                            line += ',' + (val === '' || isNaN(val) ? '' : val);
                        });
                        csvContent += line + '\\n';
                    }
                    var blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8;' });
                    var link = document.createElement('a');
                    var url = URL.createObjectURL(blob);
                    var rangeStr = (self.currentFromDate && self.currentToDate) ? (self.currentFromDate === self.currentToDate ? self.currentFromDate : (self.currentFromDate + '_to_' + self.currentToDate)) : self.formatLocalDateStr(new Date());
                    link.setAttribute('href', url);
                    link.setAttribute('download', 'rc_sensor_metrics_' + rangeStr + '.csv');
                    link.style.visibility = 'hidden';
                    document.body.appendChild(link);
                    link.click();
                    document.body.removeChild(link);
                    URL.revokeObjectURL(url);
                });
            }

            var importJsonBtn = document.getElementById('importJsonBtn');
            var importJsonFileInput = document.getElementById('importJsonFileInput');
            if (importJsonBtn && importJsonFileInput) {
                importJsonBtn.addEventListener('click', function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    importJsonFileInput.value = '';
                    importJsonFileInput.click();
                });
                importJsonFileInput.addEventListener('change', function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    var file = e.target.files && e.target.files[0];
                    if (!file) return;
                    importJsonBtn.disabled = true;
                    importJsonBtn.setAttribute('data-original-html', importJsonBtn.innerHTML);
                    importJsonBtn.setAttribute('data-original-text', 'Import from JSON');
                    importJsonBtn.textContent = 'Importing...';
                    var reader = new FileReader();
                    reader.onload = function(evt) {
                        var points = self.parseMetricContent(evt.target.result);
                        self.processImportedPoints(points, importJsonBtn, e);
                    };
                    reader.readAsText(file);
                });
            }

            var importCsvBtn = document.getElementById('importCsvBtn');
            var importCsvFileInput = document.getElementById('importCsvFileInput');
            if (importCsvBtn && importCsvFileInput) {
                importCsvBtn.addEventListener('click', function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    importCsvFileInput.value = '';
                    importCsvFileInput.click();
                });
                importCsvFileInput.addEventListener('change', function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    var file = e.target.files && e.target.files[0];
                    if (!file) return;
                    importCsvBtn.disabled = true;
                    importCsvBtn.setAttribute('data-original-html', importCsvBtn.innerHTML);
                    importCsvBtn.setAttribute('data-original-text', 'Import from CSV');
                    importCsvBtn.textContent = 'Importing...';
                    var reader = new FileReader();
                    reader.onload = function(evt) {
                        var points = self.parseCsvMetricFile(evt.target.result);
                        self.processImportedPoints(points, importCsvBtn, e);
                    };
                    reader.readAsText(file);
                });
            }

            var importSensorBtn = document.getElementById('importSensorHistoryBtn');
            var importSensorLabel = document.getElementById('importSensorHistoryBtnLabel');
            var importSensorErr = document.getElementById('importSensorHistoryError');
            if (importSensorBtn && self.apiImportSensorHistoryPath) {
                importSensorBtn.addEventListener('click', async function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    importSensorBtn.disabled = true;
                    if (importSensorErr) {
                        importSensorErr.style.display = 'none';
                        importSensorErr.textContent = '';
                    }
                    if (importSensorLabel) importSensorLabel.textContent = 'Backfilling...';
                    else importSensorBtn.textContent = 'Backfilling...';
                    try {
                        var resp = await fetch(self.apiImportSensorHistoryPath, { method: 'POST' });
                        var rawText = await resp.text();
                        var data = null;
                        try { data = rawText ? JSON.parse(rawText) : null; } catch (eJson) {}
                        if (resp.ok && data && data.success) {
                            var pts = Number(data.importedPoints || 0);
                            var days = Number(data.daysUpdated || 0);
                            var msg = '✓ Backfilled ' + pts + ' reading' + (pts === 1 ? '' : 's') + ' (' + days + ' day' + (days === 1 ? '' : 's') + ')';
                            if (importSensorLabel) importSensorLabel.textContent = msg;
                            else importSensorBtn.textContent = msg;
                            if (days > 0) {
                                setTimeout(function() { window.location.reload(); }, 1200);
                            }
                        } else {
                            var errDetail = (data && data.error) ? data.error : ('HTTP ' + resp.status);
                            if (importSensorLabel) importSensorLabel.textContent = 'Backfill failed';
                            else importSensorBtn.textContent = 'Backfill failed';
                            if (importSensorErr) {
                                importSensorErr.textContent = 'Error: ' + errDetail;
                                importSensorErr.style.display = 'block';
                            }
                        }
                    } catch (err) {
                        if (importSensorLabel) importSensorLabel.textContent = 'Backfill failed';
                        else importSensorBtn.textContent = 'Backfill failed';
                        if (importSensorErr) {
                            importSensorErr.textContent = 'Error: ' + (err && err.message ? err.message : String(err));
                            importSensorErr.style.display = 'block';
                        }
                    } finally {
                        importSensorBtn.disabled = false;
                    }
                });
            }

            var clearBtn = document.getElementById('clearDataBtn');
            if (clearBtn) {
                clearBtn.addEventListener('click', function(e) {
                    if (e) { e.preventDefault(); e.stopPropagation(); }
                    self.showConfirmModal({
                        title: 'Confirmation',
                        htmlMessage: 'This will permanently remove all historical daily data files. Are you sure?',
                        confirmText: 'Yes',
                        onConfirm: async function() {
                            clearBtn.disabled = true;
                            clearBtn.textContent = 'Clearing...';
                            try {
                                await fetch(self.apiClearPath, { method: 'POST' });
                            } catch (err) {}
                            window.location.reload();
                        }
                    });
                });
            }
        }
        """
    }
}