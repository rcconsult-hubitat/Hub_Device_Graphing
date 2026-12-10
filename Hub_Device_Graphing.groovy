import groovy.transform.Field
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@Field static ConcurrentHashMap<String, Map> MEMORY_CACHE = new ConcurrentHashMap<String, Map>()
@Field static ConcurrentHashMap<String, List<String>> WRITE_BUFFER = new ConcurrentHashMap<String, List<String>>()
@Field static ConcurrentHashMap<String, Map> HYBRID_EVENT_WINDOW = new ConcurrentHashMap<String, Map>()
@Field static ConcurrentHashMap<String, Map> BACKFILL_STATUS = new ConcurrentHashMap<String, Map>()
@Field static final String STATIC_BUNDLE_VERSION = "s54"
@Field static final Pattern LIB_MARKER_PATTERN = ~/ \/\/ library marker [A-Za-z0-9_.:-]+, line \d+/
@Field static final Pattern LINE_EDGE_WS_PATTERN = ~/(?m)^[ \t]+|[ \t]+$/
@Field static final Pattern BLANK_LINES_PATTERN = ~/\r?\n(?:\r?\n)+/
@Field static final Pattern METRIC_FILE_PATTERN = ~/^rc_device_metrics_(\d{4}-\d{2}-\d{2})\.json(?:\.gz)?$/
@Field static final Pattern SAFE_FILE_NAME_PATTERN = ~/^[a-zA-Z0-9_\-\.]+\.(json|csv)(?:\.gz)?$/
@Field static final Pattern DEVICE_KEY_PATTERN = ~/^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+$/
@Field static final Pattern ISO_DATE_PATTERN = ~/^\d{4}-\d{2}-\d{2}$/
@Field static final Pattern LEADING_NUMBER_PATTERN = ~/^\s*(-?\d+(?:\.\d+)?)/
@Field static final Pattern LOG_TOKEN_REDACT_PATTERN = Pattern.compile('(?i)(access_token|editor_key|token|api_key|apikey|secret|password|authorization)=([^\\s&",;\']+)')
@Field static final Map<String, Integer> ATTR_COLUMNAR_SCALES = [
  acceleration: 1, airQualityIndex: 1, amperage: 100, battery: 10, carbonDioxide: 1, carbonMonoxide: 1,
  contact: 1, energy: 100, humidity: 100, illuminance: 10, lock: 1, motion: 1, power: 100, presence: 1,
  pressure: 100, shock: 1, smoke: 1, sound: 1, switch: 1, temperature: 100, thermostatOperatingState: 1,
  ultravioletIndex: 10, valve: 1, voltage: 100, water: 1
]
@Field static final Map<String, Map> BINARY_ATTR_SPECS = [
  acceleration: [labels: ["Inactive", "Active"], on: ["active"], off: ["inactive"]],
  carbonMonoxide: [labels: ["Clear", "Detected"], on: ["detected", "tested"], off: ["clear"]],
  contact: [labels: ["Closed", "Open"], on: ["open"], off: ["closed"]],
  lock: [labels: ["Locked", "Unlocked"], on: ["unlocked", "unlocked with timeout"], off: ["locked"]],
  motion: [labels: ["Inactive", "Active"], on: ["active"], off: ["inactive"]],
  presence: [labels: ["Not Present", "Present"], on: ["present"], off: ["not present"]],
  shock: [labels: ["Clear", "Detected"], on: ["detected"], off: ["clear"]],
  smoke: [labels: ["Clear", "Detected"], on: ["detected", "tested"], off: ["clear"]],
  sound: [labels: ["Not Detected", "Detected"], on: ["detected"], off: ["not detected", "clear"]],
  switch: [labels: ["Off", "On"], on: ["on"], off: ["off"]],
  thermostatOperatingState: [labels: ["Idle", "Active"], on: ["heating", "cooling", "fan only", "pending heat", "pending cool"], off: ["idle", "vent economizer"]],
  valve: [labels: ["Closed", "Open"], on: ["open"], off: ["closed"]],
  water: [labels: ["Dry", "Wet"], on: ["wet"], off: ["dry"]]
]
@Field static final List<Map> DEVICE_CAPABILITY_CATALOG = [
  [input: "accelerationSensors", cap: "capability.accelerationSensor", attr: "acceleration", icon: "fa-wave-pulse", title: "Acceleration / Vibration Sensors (Active / Inactive)", shortLabel: "Acceleration", defaultUnit: "", decimals: 0, binary: true],
  [input: "airQualitySensors", cap: "capability.airQuality", attr: "airQualityIndex", icon: "fa-wind", title: "Air Quality Sensors", shortLabel: "Air Quality", defaultUnit: "AQI", decimals: 0, binary: false],
  [input: "batterySensors", cap: "capability.battery", attr: "battery", icon: "fa-battery-three-quarters", title: "Battery Level Devices", shortLabel: "Battery", defaultUnit: "%", decimals: 1, binary: false],
  [input: "co2Sensors", cap: "capability.carbonDioxideMeasurement", attr: "carbonDioxide", icon: "fa-cloud", title: "Carbon Dioxide (CO₂) Sensors", shortLabel: "CO₂", defaultUnit: "ppm", decimals: 0, binary: false],
  [input: "coDetectors", cap: "capability.carbonMonoxideDetector", attr: "carbonMonoxide", icon: "fa-triangle-exclamation", title: "Carbon Monoxide Detectors (Detected / Clear)", shortLabel: "CO Alert", defaultUnit: "", decimals: 0, binary: true],
  [input: "contactSensors", cap: "capability.contactSensor", attr: "contact", icon: "fa-door-open", title: "Contact Sensors (Open / Closed)", shortLabel: "Contact", defaultUnit: "", decimals: 0, binary: true],
  [input: "currentSensors", cap: "capability.currentMeter", attr: "amperage", icon: "fa-gauge-high", title: "Current / Amperage Meters", shortLabel: "Current", defaultUnit: "A", decimals: 2, binary: false],
  [input: "energySensors", cap: "capability.energyMeter", attr: "energy", icon: "fa-plug", title: "Energy Meters", shortLabel: "Energy", defaultUnit: "kWh", decimals: 2, binary: false],
  [input: "humiditySensors", cap: "capability.relativeHumidityMeasurement", attr: "humidity", icon: "fa-droplet", title: "Humidity Sensors", shortLabel: "Humidity", defaultUnit: "%", decimals: 2, binary: false],
  [input: "illuminanceSensors", cap: "capability.illuminanceMeasurement", attr: "illuminance", icon: "fa-lightbulb", title: "Illuminance (Light) Sensors", shortLabel: "Illuminance", defaultUnit: "lx", decimals: 1, binary: false],
  [input: "lockDevices", cap: "capability.lock", attr: "lock", icon: "fa-lock", title: "Locks (Unlocked / Locked)", shortLabel: "Lock", defaultUnit: "", decimals: 0, binary: true],
  [input: "motionSensors", cap: "capability.motionSensor", attr: "motion", icon: "fa-person-walking", title: "Motion Sensors (Active / Inactive)", shortLabel: "Motion", defaultUnit: "", decimals: 0, binary: true],
  [input: "powerSensors", cap: "capability.powerMeter", attr: "power", icon: "fa-bolt", title: "Power Meters", shortLabel: "Power", defaultUnit: "W", decimals: 2, binary: false],
  [input: "presenceSensors", cap: "capability.presenceSensor", attr: "presence", icon: "fa-location-dot", title: "Presence Sensors (Present / Not Present)", shortLabel: "Presence", defaultUnit: "", decimals: 0, binary: true],
  [input: "pressureSensors", cap: "capability.pressureMeasurement", attr: "pressure", icon: "fa-gauge", title: "Pressure Sensors", shortLabel: "Pressure", defaultUnit: "hPa", decimals: 2, binary: false],
  [input: "shockSensors", cap: "capability.shockSensor", attr: "shock", icon: "fa-burst", title: "Shock / Glass Break Sensors (Detected / Clear)", shortLabel: "Shock", defaultUnit: "", decimals: 0, binary: true],
  [input: "smokeDetectors", cap: "capability.smokeDetector", attr: "smoke", icon: "fa-fire", title: "Smoke Detectors (Detected / Clear)", shortLabel: "Smoke", defaultUnit: "", decimals: 0, binary: true],
  [input: "soundSensors", cap: "capability.soundSensor", attr: "sound", icon: "fa-volume-high", title: "Sound Sensors (Detected / Not Detected)", shortLabel: "Sound", defaultUnit: "", decimals: 0, binary: true],
  [input: "switchDevices", cap: "capability.switch", attr: "switch", icon: "fa-power-off", title: "Switches & Outlets (On / Off)", shortLabel: "Switch", defaultUnit: "", decimals: 0, binary: true],
  [input: "tempSensors", cap: "capability.temperatureMeasurement", attr: "temperature", icon: "fa-temperature-half", title: "Temperature Sensors", shortLabel: "Temperature", defaultUnit: "°C", decimals: 2, binary: false],
  [input: "thermostatOpDevices", cap: "capability.thermostatOperatingState", attr: "thermostatOperatingState", icon: "fa-sliders", title: "Thermostat Operating State (Active / Idle)", shortLabel: "Thermostat State", defaultUnit: "", decimals: 0, binary: true],
  [input: "uvSensors", cap: "capability.ultravioletIndex", attr: "ultravioletIndex", icon: "fa-sun", title: "UV Index Sensors", shortLabel: "UV Index", defaultUnit: "UV", decimals: 1, binary: false],
  [input: "valveDevices", cap: "capability.valve", attr: "valve", icon: "fa-wave-square", title: "Valves (Open / Closed)", shortLabel: "Valve", defaultUnit: "", decimals: 0, binary: true],
  [input: "voltageSensors", cap: "capability.voltageMeasurement", attr: "voltage", icon: "fa-bolt-lightning", title: "Voltage Sensors", shortLabel: "Voltage", defaultUnit: "V", decimals: 2, binary: false],
  [input: "waterSensors", cap: "capability.waterSensor", attr: "water", icon: "fa-faucet-drip", title: "Water / Leak Sensors (Wet / Dry)", shortLabel: "Water", defaultUnit: "", decimals: 0, binary: true]
]

definition(
  name: "Hub Device Graphing",
  namespace: "rcHubDeviceGraph",
  author: "Rasmus Christiansen",
  description: "Numeric & binary sensor monitor with Hybrid Event + 1m Collection, Dark/Light Theme Auto-Toggle, resilient Chart.js rendering, native File Manager GZIP rollover, hardened endpoints, native Hubitat UI2 styling, and Child Graph Sub-Apps.",
  category: "Utility",
  iconUrl: "",
  iconX2Url: "",
  installOnOpen: true,
  oauth: true
)

preferences {
  page(name: "mainPage")
  page(name: "configPage")
}

mappings {
  path("/api/file") { action: [GET: "handleApiGetMetricFile"] }
  path("/api/filesBatch") { action: [GET: "handleApiGetMetricFilesBatch"] }
  path("/api/asset") { action: [GET: "handleApiStaticAsset"] }
  path("/api/live") { action: [GET: "handleApiLive"] }
  path("/api/clear") { action: [POST: "handleApiClear"] }
  path("/api/uploadMetricFile") { action: [POST: "handleApiUploadMetricFile"] }
  path("/api/importDeviceHistory") { action: [POST: "handleApiImportDeviceHistory"] }
  path("/api/importDeviceHistoryStatus") { action: [GET: "handleApiImportDeviceHistoryStatus"] }
  path("/api/probeDevices") { action: [POST: "handleApiProbeDevices"] }
  path("/api/views/list") { action: [GET: "handleApiListViews"] }
  path("/api/views/save") { action: [POST: "handleApiSaveView"] }
  path("/api/views/delete") { action: [POST: "handleApiDeleteView"] }
  path("/api/toggleEnabled") { action: [POST: "handleApiToggleEnabled"] }
}

Boolean isDebugEnabled() {
  return settings?.enableDebug == true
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
  if (isDebugEnabled()) {
    log.debug("[Hub Device Graphing #${app.id}] ${sanitizeLogMessage(msg)}")
  }
}

void warnLog(String msg) {
  log.warn("[Hub Device Graphing #${app.id}] ${sanitizeLogMessage(msg)}")
}

void errorLog(String msg) {
  log.error("[Hub Device Graphing #${app.id}] ${sanitizeLogMessage(msg)}")
}

void logsOff() {
  app.updateSetting("enableDebug", [type: "bool", value: false])
  log.info("[Hub Device Graphing #${app.id}] Debug logging automatically disabled after 30 minutes.")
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

void ensureParentTokens() {
  if (!state.accessToken) {
    try {
      createAccessToken()
    } catch (Exception e) {
      warnLog("Failed to generate OAuth token (verify OAuth is enabled in Apps Code): ${e.message}")
    }
  }
  if (!state.editorKey) {
    state.editorKey = UUID.randomUUID().toString().replace("-", "")
  }
}

Boolean isParentEditorKeyValid(String providedKey) {
  ensureParentTokens()
  return isTokenMatch(state.editorKey as String, providedKey)
}

Boolean isSafeFilename(String fileName) {
  return (fileName != null && !fileName.contains("..") && (fileName ==~ SAFE_FILE_NAME_PATTERN))
}

Boolean isMetricFilename(String fileName) {
  return (fileName != null && (fileName ==~ METRIC_FILE_PATTERN))
}

Boolean isDeviceMetricKey(String key) {
  return (key != null && (key ==~ DEVICE_KEY_PATTERN))
}

void appButtonHandler(String btn) {
  if (btn == "regenerateTokenBtn") {
    try {
      state.accessToken = null
      state.editorKey = UUID.randomUUID().toString().replace("-", "")
      createAccessToken()
      int rotatedChildren = 0
      getChildApps()?.each { child ->
        try {
          child.regenerateChildToken()
          rotatedChildren++
        } catch (Exception ce) {
          warnLog("Failed to rotate token for Child Sub-App #${child?.id}: ${ce.message}")
        }
      }
      MEMORY_CACHE.remove("childViewsSummary")
      getChildViewsSummaryMap(true)
      debugLog("OAuth tokens revoked and regenerated for parent and ${rotatedChildren} child sub-app(s).")
    } catch (Exception e) {
      errorLog("Failed to regenerate token: ${e.message}")
    }
  }
}

String getHubTimeFormat() {
  String tf = ""
  try {
    tf = (location?.getTimeFormat() ?: "24").toString().trim()
  } catch (Exception ignored) {
    tf = "24"
  }
  return (tf == "12" || tf.contains("12") || tf.toLowerCase().contains("a")) ? "12" : "24"
}

Boolean isBinaryAttr(String attr) {
  return (attr != null && BINARY_ATTR_SPECS.containsKey(attr))
}

String extractAttrFromMetricKey(String key) {
  if (!key) return ""
  int secondUnderscore = key.indexOf('_', 2)
  return (secondUnderscore > 0 && secondUnderscore + 1 < key.length()) ? key.substring(secondUnderscore + 1) : ""
}

String resolveDeviceUnit(def dev, String attr, String fallbackUnit) {
  if (isBinaryAttr(attr)) return ""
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

Boolean doesDeviceActuallySupportAttr(def dev, String attr) {
  if (dev == null || !attr) return false
  try {
    def cachedCur = dev.currentValue(attr)
    if (parseDeviceValueForAttr(attr, cachedCur) != null) return true
  } catch (Exception ignored) {}
  try {
    def st = dev.currentState(attr)
    if (st != null && parseDeviceValueForAttr(attr, st.value) != null) return true
  } catch (Exception ignored) {}
  try {
    def rawCur = readLatestDeviceAttrValue(dev, attr, true)
    if (parseDeviceValueForAttr(attr, rawCur) != null) return true
  } catch (Exception ignored) {}
  try {
    def recentEvts = dev.events([max: 5, name: attr])
    if (recentEvts) {
      for (def ev : recentEvts) {
        if (ev?.name?.toString() == attr && parseDeviceValueForAttr(attr, ev?.value) != null) {
          return true
        }
      }
    }
  } catch (Exception ignored) {}
  return false
}

Map getDeviceMetadataBundle() {
  StringBuilder sigSb = new StringBuilder(128)
  sigSb.append((location?.temperatureScale ?: "C").toString()).append("|")
  DEVICE_CAPABILITY_CATALOG.each { Map cat ->
    String inputName = cat.input as String
    String attrName = cat.attr as String
    def devList = (settings != null) ? settings[inputName] : null
    if (devList) {
      sigSb.append(inputName).append(":")
      Collection devs = (devList instanceof Collection) ? (Collection) devList : [devList]
      devs.each { d ->
        if (d != null && d.id != null) {
          String rnSig = ""
          try { rnSig = (d.roomName ?: "").toString().trim() } catch (Exception ignored) {}
          String hasCurSig = "0"
          try { if (d.currentValue(attrName) != null) hasCurSig = "1" } catch (Exception ignored) {}
          sigSb.append(d.id).append("=").append(d.displayName ?: d.label ?: d.name ?: "").append("@").append(rnSig).append("#").append(hasCurSig).append(",")
        }
      }
      sigSb.append(";")
    }
  }
  String sig = sigSb.toString()
  long nowTime = now()
  Map cached = MEMORY_CACHE.get("deviceMetaBundle")
  if (cached != null && cached.sig == sig && (nowTime - (cached.time as Long)) < 600000L && cached.data instanceof Map) {
    return (Map) cached.data
  }

  List<Map> metaList = new ArrayList<Map>()
  Map<String, String> metricOptions = new LinkedHashMap<String, String>()
  Map<String, String> unitMap = new LinkedHashMap<String, String>()
  Map<String, Map> metricMeta = new LinkedHashMap<String, Map>()
  Set<String> seenKeys = new HashSet<String>()
  Set<String> uniqueDevIds = new HashSet<String>()

  DEVICE_CAPABILITY_CATALOG.each { Map cat ->
    String inputName = cat.input as String
    String attrName = cat.attr as String
    def devList = (settings != null) ? settings[inputName] : null
    if (devList) {
      Collection devs = (devList instanceof Collection) ? (Collection) devList : [devList]
      List sortedDevs = devs.findAll { it != null && it.id != null && doesDeviceActuallySupportAttr(it, attrName) }.sort { a, b ->
        String na = (a.displayName ?: a.label ?: a.name ?: "").toString().toLowerCase()
        String nb = (b.displayName ?: b.label ?: b.name ?: "").toString().toLowerCase()
        na <=> nb ?: (a.id.toString() <=> b.id.toString())
      }
      sortedDevs.each { dev ->
        String devId = dev.id.toString()
        String key = "s_${devId}_${attrName}"
        if (!seenKeys.contains(key)) {
          seenKeys.add(key)
          uniqueDevIds.add(devId)
          String devName = (dev.displayName ?: dev.label ?: dev.name ?: "Device #${devId}").toString().trim()
          String roomName = ""
          try {
            roomName = (dev.roomName ?: "").toString().trim()
          } catch (Exception ignored) {}
          String unit = resolveDeviceUnit(dev, attrName, cat.defaultUnit as String)
          String shortLbl = cat.shortLabel as String
          String typeTitle = (cat.title ?: shortLbl).toString()
          String fullLabel = unit ? "${devName} - ${shortLbl} (${unit})" : "${devName} - ${shortLbl}"
          int dec = (cat.decimals != null ? (cat.decimals as Integer) : 2)
          metaList.add([
            key       : key,
            inputName : inputName,
            deviceId  : devId,
            deviceName: devName,
            room      : roomName,
            attr      : attrName,
            shortLabel: shortLbl,
            typeTitle : typeTitle,
            unit      : unit,
            decimals  : dec,
            binary    : (cat.binary == true),
            label     : fullLabel
          ])
        }
      }
    }
  }

  metaList.sort { Map a, Map b ->
    String la = (a.label ?: "").toString().toLowerCase()
    String lb = (b.label ?: "").toString().toLowerCase()
    la <=> lb ?: ((a.key ?: "").toString() <=> (b.key ?: "").toString())
  }
  metaList.each { Map m ->
    String k = m.key as String
    metricOptions[k] = m.label as String
    unitMap[k] = (m.unit ?: "") as String
    metricMeta[k] = [
      name     : (m.deviceName ?: "") as String,
      type     : (m.shortLabel ?: "") as String,
      typeTitle: (m.typeTitle ?: "") as String,
      room     : (m.room ?: "") as String,
      attr     : (m.attr ?: "") as String,
      binary   : (m.binary == true)
    ]
  }

  Map bundle = [
    metaList     : metaList,
    metricOptions: metricOptions,
    unitMap      : unitMap,
    metricMeta   : metricMeta,
    deviceCount  : uniqueDevIds.size()
  ]
  MEMORY_CACHE.put("deviceMetaBundle", [time: nowTime, sig: sig, data: bundle])
  return bundle
}

List<Map> buildActiveDeviceSpecs() {
  Map bundle = getDeviceMetadataBundle()
  List<Map> metaList = (List<Map>) bundle.metaList
  if (metaList == null || metaList.isEmpty()) return []

  Map<String, Object> liveDevsByInputAndId = new HashMap<String, Object>()
  Map<String, Object> liveDevsById = new HashMap<String, Object>()
  DEVICE_CAPABILITY_CATALOG.each { Map cat ->
    String inName = cat.input as String
    def devList = (settings != null) ? settings[inName] : null
    if (devList) {
      Collection devs = (devList instanceof Collection) ? (Collection) devList : [devList]
      devs.each { d ->
        if (d != null && d.id != null) {
          String did = d.id.toString()
          liveDevsByInputAndId.put("${inName}::${did}", d)
          liveDevsById.put(did, d)
        }
      }
    }
  }

  List<Map> specs = new ArrayList<Map>(metaList.size())
  metaList.each { Map meta ->
    String did = meta.deviceId as String
    String inName = meta.inputName as String
    def devObj = liveDevsByInputAndId.get("${inName}::${did}") ?: liveDevsById.get(did)
    if (devObj != null) {
      Map spec = new LinkedHashMap(meta)
      spec.dev = devObj
      specs.add(spec)
    }
  }
  return specs
}

Map<String, String> buildActiveMetricOptions() {
  return new LinkedHashMap<String, String>((Map<String, String>) getDeviceMetadataBundle().metricOptions)
}

Map<String, String> buildActiveMetricUnits() {
  return new LinkedHashMap<String, String>((Map<String, String>) getDeviceMetadataBundle().unitMap)
}

Integer countUniqueSelectedDevices() {
  return (getDeviceMetadataBundle().deviceCount ?: 0) as Integer
}

String stripLibraryMarkers(String s) {
  return s ? LIB_MARKER_PATTERN.matcher(s).replaceAll("") : ""
}

String compactStaticAsset(String raw) {
  if (!raw) return ""
  String s = stripLibraryMarkers(raw)
  s = LINE_EDGE_WS_PATTERN.matcher(s).replaceAll("")
  s = BLANK_LINES_PATTERN.matcher(s).replaceAll("\n")
  return s.trim()
}

String getCachedStaticString(String cacheKey, Closure<String> generator) {
  String versionedKey = "${cacheKey}_${STATIC_BUNDLE_VERSION}"
  Map cached = MEMORY_CACHE.get(versionedKey)
  if (cached?.data instanceof String) {
    return (String) cached.data
  }
  String compacted = compactStaticAsset(generator.call() ?: "")
  String prefix = "${cacheKey}_"
  MEMORY_CACHE.keySet().removeIf { String k -> k != null && k.startsWith(prefix) && k != versionedKey }
  MEMORY_CACHE.put(versionedKey, [time: now(), data: compacted])
  return compacted
}

Boolean isStaticCacheWarm() {
  return MEMORY_CACHE.containsKey("parentDashboardBundleJs_${STATIC_BUNDLE_VERSION}") &&
         MEMORY_CACHE.containsKey("configPageBundleJs_${STATIC_BUNDLE_VERSION}")
}

void scheduleStaticPrewarm(int delaySec = 1) {
  MEMORY_CACHE.put("__prewarm_queued_${STATIC_BUNDLE_VERSION}", [time: now(), data: true])
  runIn(Math.max(delaySec, 1), "prewarmStaticCaches", [overwrite: true])
}

void ensureStaticPrewarmScheduled(int delaySec = 1) {
  if (!isStaticCacheWarm() && MEMORY_CACHE.putIfAbsent("__prewarm_queued_${STATIC_BUNDLE_VERSION}", [time: now(), data: true]) == null) {
    try {
      runIn(Math.max(delaySec, 1), "prewarmStaticCaches", [overwrite: true])
    } catch (Exception ignored) {
      MEMORY_CACHE.remove("__prewarm_queued_${STATIC_BUNDLE_VERSION}")
    }
  }
}

void prewarmStaticCaches() {
  try {
    getAppTopbarHtml()
    getCombinedParentCssBlock()
    getSharedJsPrelude()
    getSharedDataAndLiveJs()
    getStaticBottomAccordionsAndModalHtml()
    getParentDashboardBundleJs()
    getConfigPageCssBlock()
    getConfigPageBundleJs()
    renderInlineRetentionValidation()
    reconcileChildViewsSummary()
    def children = getChildApps()
    if (children) {
      children[0]?.prewarmChildStaticCaches()
    }
    debugLog("Background static cache & Child View class prewarm completed.")
  } catch (Exception e) {
    MEMORY_CACHE.remove("__prewarm_queued_${STATIC_BUNDLE_VERSION}")
    debugLog("Static cache prewarm skipped: ${e.message}")
  }
}

Integer getDataRevision() {
  try {
    int rev = (state?.dataRevision ?: 1) as Integer
    return Math.max(rev, 1)
  } catch (Exception ignored) {
    return 1
  }
}

void evictHistoricalDayCache(String dateStr = null) {
  if (dateStr) {
    MEMORY_CACHE.remove("histDayText_${dateStr}")
    MEMORY_CACHE.remove("histDayGran_5_${dateStr}")
    MEMORY_CACHE.remove("histDayGran_15_${dateStr}")
    MEMORY_CACHE.remove("histDayGran_60_${dateStr}")
    MEMORY_CACHE.remove("sparseDayAnchor_${dateStr}")
    return
  }
  List<String> keys = new ArrayList<String>(MEMORY_CACHE.keySet())
  keys.each { String k ->
    if (k != null && (k.startsWith("histDayText_") || k.startsWith("histDayGran_") || k.startsWith("sparseDayAnchor_"))) {
      MEMORY_CACHE.remove(k)
    }
  }
}

void cacheHistoricalDownsampledText(String cacheKey, String content) {
  if (!cacheKey || !content) return
  long nowTime = now()
  MEMORY_CACHE.put(cacheKey, [time: nowTime, data: content])
  List<Map.Entry<String, Map>> granEntries = []
  MEMORY_CACHE.entrySet().each { entry ->
    if (entry.key != null && entry.key.startsWith("histDayGran_")) {
      granEntries << entry
    }
  }
  if (granEntries.size() > 90) {
    granEntries.sort { a, b -> ((a.value?.time ?: 0L) as Long) <=> ((b.value?.time ?: 0L) as Long) }
    int toRemove = granEntries.size() - 90
    for (int i = 0; i < toRemove; i++) {
      MEMORY_CACHE.remove(granEntries[i].key)
    }
  }
}

Integer bumpDataRevision() {
  int nextRev = getDataRevision() + 1
  state.dataRevision = nextRev
  evictHistoricalDayCache(null)
  return nextRev
}

void cacheHistoricalDayText(String dateStr, String content) {
  if (!dateStr || !content) return
  long nowTime = now()
  MEMORY_CACHE.put("histDayText_${dateStr}", [time: nowTime, data: content])
  List<Map.Entry<String, Map>> histEntries = []
  MEMORY_CACHE.entrySet().each { entry ->
    if (entry.key != null && entry.key.startsWith("histDayText_")) {
      histEntries << entry
    }
  }
  if (histEntries.size() > 45) {
    histEntries.sort { a, b -> ((a.value?.time ?: 0L) as Long) <=> ((b.value?.time ?: 0L) as Long) }
    int toRemove = histEntries.size() - 45
    for (int i = 0; i < toRemove; i++) {
      MEMORY_CACHE.remove(histEntries[i].key)
    }
  }
}

String getCriticalAntiFoucCss() {
  return """:root,[data-theme="light"],[data-hubitat-theme="light"]{--bg-primary:var(--surface-card,#ffffff);--surface-overlay-fb:var(--surface-overlay,var(--surface-card,#ffffff));--text-primary:var(--text-color,#212529);--text-secondary:var(--text-color-secondary,#6c757d);--border-color:var(--surface-border,#dee2e6)}[data-theme="dark"],[data-hubitat-theme="dark"]{--bg-primary:var(--surface-card,#1e1e24);--surface-overlay-fb:var(--surface-overlay,var(--surface-card,#1e1e24));--text-primary:var(--text-color,#dedede);--text-secondary:var(--text-color-secondary,#9ca3af);--border-color:var(--surface-border,#383842)}.mdl-card{min-height:unset!important;height:auto!important;background:transparent!important;border:none!important;box-shadow:none!important;padding:0!important;margin:0!important;width:100%!important;max-width:100%!important;overflow:visible!important}.mdl-card__supporting-text,.mdl-grid:not(.rc-config-section-card){padding:0!important;margin:0!important;width:100%!important;max-width:100%!important;box-sizing:border-box!important;overflow:visible!important}.page-content,.content,.mdl-layout__content{padding-top:0!important;margin-top:0!important}.mdl-cell,[class*="mdl-cell--"]{padding-left:0!important;padding-right:0!important;margin:0!important;width:100%!important;max-width:100%!important;box-sizing:border-box!important;overflow:visible!important}.native-config-hidden,a[href*="configPage"]:not(#topGearConfigBtn):not(#openConfigPageBtn),button[name*="toConfigPage"],button[name*="configPage"]:not(#topGearConfigBtn):not(#openConfigPageBtn),input[name*="toConfigPage"],.mdl-cell:has(a[href*="configPage"]:not(#topGearConfigBtn):not(#openConfigPageBtn)):not(:has(#dataCollectionProxyCard)),.mdl-cell:has([name*="toConfigPage"]):not(:has(#dataCollectionProxyCard)){display:none!important;visibility:hidden!important;height:0!important;margin:0!important;padding:0!important}.rc-help-popup{visibility:hidden;opacity:0;pointer-events:none;position:absolute}.rc-modal-overlay:not(.rc-modal-open){display:none!important}div.capability,.rc-config-section-card :is(div.capability,.mdl-cell.capability){position:fixed!important;left:-9999px!important;top:-9999px!important;width:320px!important;height:24px!important;margin:0!important;padding:0!important;overflow:hidden!important;opacity:0!important;pointer-events:none!important;z-index:-1!important}"""
}

Boolean hasCachedChildViewsSummary() {
  Map cached = MEMORY_CACHE.get("childViewsSummary")
  return (cached?.data instanceof Map) || (state.childViewsSummary instanceof Map)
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
      entry.label = child.label ?: "Graph #${child.id}"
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
  entry.label = (cfg.label ?: "Graph #${childId}").toString()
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
          String liveLabel = child.label ?: (existing.label ?: "Graph #${child.id}").toString()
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
          entry.label = child.label ?: "Graph #${child.id}"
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
  Map metaBundle = getDeviceMetadataBundle()
  Map<String, String> metricOpts = new LinkedHashMap<String, String>((Map<String, String>) (metaBundle.metricOptions ?: [:]))
  Map<String, String> unitOpts = new LinkedHashMap<String, String>((Map<String, String>) (metaBundle.unitMap ?: [:]))
  Map<String, Map> metaOpts = metaBundle.metricMeta instanceof Map ? new LinkedHashMap<String, Map>((Map<String, Map>) metaBundle.metricMeta) : new LinkedHashMap<String, Map>()
  return [
    parentId               : app.id.toString(),
    dataRevision           : getDataRevision(),
    staticVersion          : STATIC_BUNDLE_VERSION,
    hubTimeZone            : ((location.timeZone ?: TimeZone.getDefault()).ID ?: "UTC").toString().replace("'", ""),
    hubTimeFormat          : getHubTimeFormat(),
    metricOptions          : metricOpts,
    metricUnits            : unitOpts,
    metricMeta             : metaOpts,
    fileList               : fileList,
    availableDates         : getStoredDates(false, fileList),
    liveMetrics            : fetchCurrentMetricValues(false),
    pendingLines           : getBufferedLinesForToday(),
    collectionDisabled     : isAppDisabled(),
    rememberChildAccordions: isRememberChildAccordionsEnabled(),
    headLinks              : getSharedBootstrapHeadLinks(),
    criticalCss            : getCriticalAntiFoucCss(),
    cssBlock               : getCombinedParentCssBlock(),
    jsPrelude              : getSharedJsPrelude(),
    dataAndLiveJs          : getSharedDataAndLiveJs()
  ]
}

Boolean isRememberChildAccordionsEnabled() {
  return (settings?.rememberChildAccordions != false)
}

void ensureInitialInstallDefaults() {
  if (!state.initialDefaultsSeeded) {
    state.initialDefaultsSeeded = true
    try {
      if (settings?.enableCollection == null) app.updateSetting("enableCollection", [type: "bool", value: true])
      if (settings?.retentionDays == null) app.updateSetting("retentionDays", [type: "number", value: 365L])
      if (settings?.rememberChildAccordions == null) app.updateSetting("rememberChildAccordions", [type: "bool", value: true])
    } catch (Exception e) {
      debugLog("ensureInitialInstallDefaults: updateSetting error: ${e.message}")
    }
  }
  if (state.nextViewId == null) {
    state.nextViewId = 1
  }
  ensureStaticPrewarmScheduled(1)
}

Boolean isAppDisabled() {
  return (settings?.enableCollection == false) || (app.hasProperty("disabled") && app.disabled == true)
}

void installed() {
  debugLog("installed() called.")
  state.installCommitted = true
  ensureParentTokens()
  ensureInitialInstallDefaults()
  initialize()
}

void updated() {
  debugLog("updated() called.")
  state.installCommitted = true
  flushWriteBuffer()
  ensureParentTokens()
  unschedule()
  unsubscribe()
  initialize()
}

void uninstalled() {
  debugLog("uninstalled() called.")
  unschedule()
  unsubscribe()
  MEMORY_CACHE.clear()
  WRITE_BUFFER.clear()
  HYBRID_EVENT_WINDOW.clear()
  BACKFILL_STATUS.remove((app?.id ?: 0).toString())
}

void initialize() {
  debugLog("initialize() started.")
  ensureParentTokens()
  if (isDebugEnabled()) {
    runIn(1800, "logsOff")
    debugLog("Debug logging enabled (will auto-disable in 30 minutes).")
  }
  flushWriteBuffer()
  MEMORY_CACHE.clear()
  HYBRID_EVENT_WINDOW.clear()
  if (state.knownDates == null) state.knownDates = []
  if (state.nextViewId == null) state.nextViewId = 1

  subscribe(location, "systemStart", "handleSystemStart")
  scheduleStaticPrewarm(1)

  if (isAppDisabled()) {
    state.lastSubscribedSig = "v2_handleDeviceEvent::false::"
    debugLog("App is disabled or data collection is turned off. Schedulers and sensor subscriptions stopped.")
    return
  }

  subscribeSelectedDevices()
  state.lastSubscribedSig = "v2_handleDeviceEvent::true::${buildActiveMetricOptions().keySet().join(',')}"

  String pollCron = "0 * * ? * *"
  schedule(pollCron, "takeMeasurement")
  schedule("0 2 0 * * ?", "nightlyGzipCleanup")
  debugLog("Hybrid collection active: sensor events subscribed + takeMeasurement on '${pollCron}', nightlyGzipCleanup on '0 2 0 * * ?'")

  nightlyGzipCleanup()
  takeMeasurement()
}

void subscribeSelectedDevices() {
  int subCount = 0
  DEVICE_CAPABILITY_CATALOG.each { Map cat ->
    String inputName = cat.input as String
    String attrName = cat.attr as String
    def devList = (settings != null) ? settings[inputName] : null
    if (devList) {
      Collection devs = (devList instanceof Collection) ? (Collection) devList : [devList]
      List validDevs = devs.findAll { it != null && it.id != null && doesDeviceActuallySupportAttr(it, attrName) }
      if (!validDevs.isEmpty()) {
        subscribe(validDevs, attrName, "handleDeviceEvent")
        subCount += validDevs.size()
      }
    }
  }
  debugLog("Subscribed to ${subCount} device capability stream(s) for hybrid capture.")
}

void ensureDeviceSubscriptionsSynced(Map<String, String> prebuiltOptions = null) {
  Map<String, String> opts = (prebuiltOptions != null) ? prebuiltOptions : buildActiveMetricOptions()
  String currentSubSig = "v2_handleDeviceEvent::${!isAppDisabled()}::${opts.keySet().join(',')}"
  if (state.lastSubscribedSig != currentSubSig) {
    try {
      unsubscribe()
      subscribe(location, "systemStart", "handleSystemStart")
      if (!isAppDisabled()) {
        subscribeSelectedDevices()
      }
      state.lastSubscribedSig = currentSubSig
      debugLog("Synchronized device event subscriptions (${opts.size()} active stream(s)).")
    } catch (Exception eSub) {
      debugLog("ensureDeviceSubscriptionsSynced error: ${eSub.message}")
    }
  }
}

Double parseNumericDeviceValue(def rawVal) {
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

Double parseDeviceValueForAttr(String attr, def rawVal) {
  if (rawVal == null) return null
  Map binSpec = (attr != null) ? BINARY_ATTR_SPECS.get(attr) : null
  if (binSpec != null) {
    if (rawVal instanceof Boolean) return ((Boolean) rawVal) ? 1.0d : 0.0d
    if (rawVal instanceof Number) {
      double dn = ((Number) rawVal).doubleValue()
      if (Double.isNaN(dn) || Double.isInfinite(dn)) return null
      return (dn > 0.0d) ? 1.0d : 0.0d
    }
    String s = rawVal.toString().trim().toLowerCase()
    if (!s) return null
    List<String> onVals = (List<String>) binSpec.on
    List<String> offVals = (List<String>) binSpec.off
    if (onVals != null && onVals.contains(s)) return 1.0d
    if (offVals != null && offVals.contains(s)) return 0.0d
    if (s == "1" || s == "true" || s == "yes" || s == "on" || s == "open" || s == "active" || s == "present" || s == "wet" || s == "detected" || s == "unlocked") return 1.0d
    if (s == "0" || s == "false" || s == "no" || s == "off" || s == "closed" || s == "inactive" || s == "not present" || s == "dry" || s == "clear" || s == "not detected" || s == "locked" || s == "idle") return 0.0d
    if (s.startsWith("unlocked")) return 1.0d
    if (s.startsWith("locked")) return 0.0d
    return null
  }
  return parseNumericDeviceValue(rawVal)
}

Number compactDeviceValOrNull(String attr, def rawVal, int decimals = 2) {
  Double parsed = parseDeviceValueForAttr(attr, rawVal)
  if (parsed == null) return null
  if (isBinaryAttr(attr)) {
    return (parsed.doubleValue() >= 0.5d) ? 1 : 0
  }
  double d = parsed.round(decimals)
  if (d == 0.0d) return 0
  if (d == Math.rint(d)) return (long) d
  return d
}

synchronized void recordHybridWindowEvent(String key, double dVal) {
  Map prev = HYBRID_EVENT_WINDOW.get(key)
  if (prev == null) {
    HYBRID_EVENT_WINDOW.put(key, [min: dVal, max: dVal, latest: dVal, count: 1])
  } else {
    double nextMin = Math.min(prev.min as Double, dVal)
    double nextMax = Math.max(prev.max as Double, dVal)
    int nextCount = ((prev.count ?: 0) as Integer) + 1
    HYBRID_EVENT_WINDOW.put(key, [min: nextMin, max: nextMax, latest: dVal, count: nextCount])
  }
}

void handleDeviceEvent(evt) {
  if (isAppDisabled()) return
  String devId = evt?.deviceId?.toString()?.trim()
  String attr = evt?.name?.toString()?.trim()
  if (!devId || !attr) return
  Double dVal = parseDeviceValueForAttr(attr, evt?.value)
  if (dVal == null) return

  String key = "s_${devId}_${attr}"
  long nowTime = now()
  recordHybridWindowEvent(key, dVal)

  Number compactVal = compactDeviceValOrNull(attr, dVal, 2)
  Map cachedLatest = MEMORY_CACHE.get("latestMetrics")
  if (cachedLatest?.data instanceof Map && compactVal != null) {
    Map updated = new LinkedHashMap((Map) cachedLatest.data)
    updated[key] = compactVal
    updated.epoch = nowTime
    MEMORY_CACHE.put("latestMetrics", [time: nowTime, data: updated])
  }
}

void handleSystemStart(evt) {
  debugLog("Hub restart detected; scheduling nightlyGzipCleanup and static cache prewarm.")
  MEMORY_CACHE.remove("__prewarm_queued_${STATIC_BUNDLE_VERSION}")
  scheduleStaticPrewarm(8)
  runIn(30, "nightlyGzipCleanup")
}

Map<Long, Object> resolveDevicesForProbe(Collection<Long> targetIds) {
  Map<Long, Object> resolved = new LinkedHashMap<Long, Object>()
  if (!targetIds) return resolved
  Set<Long> wanted = new LinkedHashSet<Long>()
  targetIds.each { Long id ->
    if (id != null && id > 0L) wanted.add(id)
  }
  if (wanted.isEmpty()) return resolved

  DEVICE_CAPABILITY_CATALOG.each { Map cat ->
    String inName = cat.input as String
    def devList = (settings != null) ? settings[inName] : null
    if (devList) {
      Collection devs = (devList instanceof Collection) ? (Collection) devList : [devList]
      devs.each { d ->
        if (d != null && d.id != null) {
          try {
            Long lid = d.id as Long
            if (wanted.contains(lid)) resolved.put(lid, d)
          } catch (Exception ignored) {}
        }
      }
    }
  }

  List<Long> missingIds = wanted.findAll { !resolved.containsKey(it) } as List<Long>
  if (!missingIds.isEmpty()) {
    try {
      def fetched = getDevicesByIds(missingIds)
      if (fetched) {
        fetched.each { d ->
          if (d != null && d.id != null) {
            try { resolved.put(d.id as Long, d) } catch (Exception ignored) {}
          }
        }
      }
    } catch (Throwable t) {
      debugLog("resolveDevicesForProbe getDevicesByIds fallback: ${t.message}")
    }
  }
  return resolved
}

def handleApiProbeDevices() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/probeDevices.")
    return render(status: 401, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Unauthorized"]))
  }
  try {
    def reqJson = request.JSON
    String edKey = (params.editor_key ?: (reqJson instanceof Map ? reqJson.editor_key : null)) as String
    if (!isParentEditorKeyValid(edKey)) {
      warnLog("Rejected forbidden request to /api/probeDevices (invalid or missing editor_key).")
      return render(status: 403, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Forbidden"]))
    }
    def rawCandidates = (reqJson instanceof Map) ? reqJson.candidates : null
    if (!(rawCandidates instanceof Collection)) {
      return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
        success: true, supportedByInput: [:], roomsById: [:], filteredOutCount: 0
      ]))
    }
    List boundedCandidates = ((Collection) rawCandidates).take(50) as List
    Map<String, String> catalogAttrByInput = [:]
    DEVICE_CAPABILITY_CATALOG.each { Map c ->
      catalogAttrByInput[c.input as String] = c.attr as String
    }
    Set<Long> allCandidateIds = new LinkedHashSet<Long>()
    boundedCandidates.each { item ->
      if (item instanceof Map && item.ids instanceof Collection) {
        ((Collection) item.ids).take(500).each { rawId ->
          if (allCandidateIds.size() >= 1000) return
          String s = (rawId != null) ? rawId.toString().trim() : ""
          if (s.isLong()) {
            Long lid = s.toLong()
            if (lid > 0L) allCandidateIds.add(lid)
          }
        }
      }
    }
    Map<Long, Object> devicesById = resolveDevicesForProbe(allCandidateIds)
    Map<String, List<String>> supportedByInput = new LinkedHashMap<String, List<String>>()
    Map<String, List<Map>> verifiedCatalogByInput = new LinkedHashMap<String, List<Map>>()
    Map<String, String> roomsById = new LinkedHashMap<String, String>()
    if (reqJson instanceof Map && reqJson.roomsById instanceof Map) {
      ((Map) reqJson.roomsById).each { k, v ->
        String ks = (k != null) ? k.toString().trim() : ""
        String vs = (v != null) ? v.toString().trim() : ""
        if (ks.isLong() && vs) roomsById[ks] = vs
      }
    }
    Boolean clientRoomsComplete = (reqJson instanceof Map && reqJson.roomsComplete == true)
    int filteredOutCount = 0

    devicesById.each { Long lid, def dev ->
      try {
        String rn = (dev?.roomName ?: "").toString().trim()
        if (rn) roomsById[lid.toString()] = rn
      } catch (Exception ignored) {}
    }

    boundedCandidates.each { item ->
      if (!(item instanceof Map)) return
      String inName = (item.input ?: "").toString().trim()
      String attr = catalogAttrByInput[inName]
      if (!inName || !attr) return
      Map<String, String> clientNamesById = [:]
      if (item.devices instanceof Collection) {
        ((Collection) item.devices).take(500).each { dm ->
          if (dm instanceof Map && dm.id != null) {
            clientNamesById[dm.id.toString().trim()] = (dm.name ?: "").toString().trim()
          }
        }
      }
      List<String> validIds = new ArrayList<String>()
      List<Map> validDevEntries = new ArrayList<Map>()
      if (item.ids instanceof Collection) {
        ((Collection) item.ids).take(500).each { rawId ->
          String idStr = (rawId != null) ? rawId.toString().trim() : ""
          if (!idStr.isLong()) return
          Long lid = idStr.toLong()
          def dev = devicesById.get(lid)
          if (dev == null) {
            validIds.add(idStr)
            validDevEntries.add([id: idStr, name: (clientNamesById[idStr] ?: "Device #${idStr}")])
          } else if (doesDeviceActuallySupportAttr(dev, attr)) {
            validIds.add(idStr)
            String dLbl = (dev.displayName ?: dev.label ?: dev.name ?: clientNamesById[idStr] ?: "Device #${idStr}").toString().trim()
            validDevEntries.add([id: idStr, name: dLbl])
          } else {
            filteredOutCount++
          }
        }
      }
      supportedByInput[inName] = validIds
      verifiedCatalogByInput[inName] = validDevEntries
    }

    MEMORY_CACHE.put("verifiedConfigCatalog", [
      time: now(),
      data: [
        byInput         : verifiedCatalogByInput,
        roomsById       : roomsById,
        roomsComplete   : clientRoomsComplete,
        filteredOutCount: filteredOutCount
      ]
    ])

    if (filteredOutCount > 0) {
      debugLog("Filtered out ${filteredOutCount} wrongfully-declared device capability entries during configPage probe.")
    }
    return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
      success         : true,
      supportedByInput: supportedByInput,
      roomsById       : roomsById,
      filteredOutCount: filteredOutCount
    ]))
  } catch (Exception e) {
    errorLog("handleApiProbeDevices error: ${e.message}")
    return render(status: 500, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false]))
  }
}

def handleApiListViews() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/views/list.")
    return render(status: 401, text: "Unauthorized")
  }
  return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
    success: true,
    savedViews: reconcileChildViewsSummary()
  ]))
}

def handleApiSaveView() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/views/save.")
    return render(status: 401, text: "Unauthorized")
  }
  def reqData = request.JSON
  String edKey = (params.editor_key ?: (reqData instanceof Map ? reqData.editor_key : null)) as String
  if (!isParentEditorKeyValid(edKey)) {
    warnLog("Rejected forbidden request to /api/views/save (invalid or missing editor_key).")
    return render(status: 403, contentType: "application/json", data: '{"success":false,"error":"Forbidden"}')
  }
  try {
    if (state.nextViewId == null) state.nextViewId = 1
    int viewNum = (state.nextViewId as Integer)
    state.nextViewId = viewNum + 1

    def childApp = addChildApp("rcHubDeviceGraph", "Hub Device Graphing Graph", "Graph #${viewNum}", [:])
    Map viewConfig = childApp.saveViewConfigFromParent(reqData, viewNum)
    updateCachedChildViewEntry(childApp.id as Long, viewConfig)

    debugLog("Created Child Sub-App '${viewConfig.label}' with Hubitat App ID #${childApp.id}")
    return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
      success: true,
      id: childApp.id,
      savedViews: getChildViewsSummaryMap(false)
    ]))
  } catch (Exception e) {
    errorLog("handleApiSaveView exception: ${e.message}")
    return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([
      success: false,
      error: "Failed to create Graph. Please verify 'Hub Device Graphing Graph' is installed and OAuth-enabled in Apps Code."
    ]))
  }
}

def handleApiDeleteView() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/views/delete.")
    return render(status: 401, text: "Unauthorized")
  }
  def reqData = request.JSON
  String edKey = (params.editor_key ?: (reqData instanceof Map ? reqData.editor_key : null)) as String
  if (!isParentEditorKeyValid(edKey)) {
    warnLog("Rejected forbidden request to /api/views/delete (invalid or missing editor_key).")
    return render(status: 403, contentType: "application/json", data: '{"success":false,"error":"Forbidden"}')
  }
  try {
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
    errorLog("handleApiDeleteView exception: ${e.message}")
    return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false]))
  }
}

def handleApiToggleEnabled() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/toggleEnabled.")
    return render(status: 401, contentType: "application/json", data: '{"success":false,"error":"Unauthorized"}')
  }
  Map reqData = (request.JSON instanceof Map) ? (Map) request.JSON : [:]
  String edKey = (params.editor_key ?: reqData?.editor_key) as String
  if (!isParentEditorKeyValid(edKey)) {
    warnLog("Rejected forbidden request to /api/toggleEnabled (invalid or missing editor_key).")
    return render(status: 403, contentType: "application/json", data: '{"success":false,"error":"Forbidden"}')
  }
  try {
    Boolean hubDisabled = (app.hasProperty("disabled") && app.disabled == true)
    Boolean curEnabled = (settings?.enableCollection != false) && !hubDisabled
    Boolean nextEnabled = (reqData.enabled != null) ? (reqData.enabled == true) : !curEnabled
    app.updateSetting("enableCollection", [value: nextEnabled ? "true" : "false", type: "bool"])
    Boolean effectiveEnabled = nextEnabled && !hubDisabled
    if (!effectiveEnabled) {
      flushWriteBuffer()
      unschedule("takeMeasurement")
      unschedule("nightlyGzipCleanup")
      unsubscribe()
      subscribe(location, "systemStart", "handleSystemStart")
      HYBRID_EVENT_WINDOW.clear()
      state.lastSubscribedSig = "v2_handleDeviceEvent::false::"
      log.info("[Hub Device Graphing #${app.id}] Data collection disabled (via UI).")
    } else {
      unsubscribe()
      subscribe(location, "systemStart", "handleSystemStart")
      subscribeSelectedDevices()
      state.lastSubscribedSig = "v2_handleDeviceEvent::true::${buildActiveMetricOptions().keySet().join(',')}"
      schedule("0 * * ? * *", "takeMeasurement")
      schedule("0 2 0 * * ?", "nightlyGzipCleanup")
      runIn(1, "takeMeasurement")
      log.info("[Hub Device Graphing #${app.id}] Data collection enabled (via UI).")
    }
    return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
      success    : true,
      enabled    : effectiveEnabled,
      paused     : !effectiveEnabled,
      hubDisabled: hubDisabled
    ]))
  } catch (Exception e) {
    errorLog("handleApiToggleEnabled exception: ${e.message}")
    return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Failed to toggle data collection."]))
  }
}

def readLatestDeviceAttrValue(def dev, String attr, Boolean skipCache = false) {
  if (dev == null || !attr) return null
  if (skipCache) {
    try {
      return dev.currentValue(attr, true)
    } catch (Exception ignored) {}
  }
  try {
    return dev.currentValue(attr)
  } catch (Exception ignored2) {
    if (!skipCache) {
      try { return dev.currentValue(attr, true) } catch (Exception ignored3) {}
    }
  }
  return null
}

Map fetchCurrentMetricValues(Boolean forceLiveRead = false) {
  Map metrics = [epoch: 0L]

  Map cachedLatest = MEMORY_CACHE.get("latestMetrics")
  if (cachedLatest?.data instanceof Map) {
    metrics.putAll((Map) cachedLatest.data)
  } else if (state.latestMetrics instanceof Map) {
    metrics.putAll((Map) state.latestMetrics)
    MEMORY_CACHE.put("latestMetrics", [time: now(), data: new LinkedHashMap(state.latestMetrics as Map)])
  }

  List<Map> specs = buildActiveDeviceSpecs()
  specs.each { Map spec ->
    String key = spec.key as String
    if (!forceLiveRead && metrics[key] != null) {
      return
    }
    String attr = spec.attr as String
    int dec = (spec.decimals != null ? (spec.decimals as Integer) : 2)
    try {
      def rawCur = readLatestDeviceAttrValue(spec.dev, attr, forceLiveRead)
      Number curVal = compactDeviceValOrNull(attr, rawCur, dec)
      if (curVal != null) {
        metrics[key] = curVal
      }
    } catch (Exception ignored) {}
  }

  if (!metrics.epoch && specs.size() > 0) {
    metrics.epoch = now()
  }

  return metrics
}

List<String> getRecentFlushedLinesSince(long sinceEpoch) {
  if (sinceEpoch <= 0L) return []
  List<String> recent = new ArrayList<String>()
  long threshold = Math.max(0L, sinceEpoch - 60000L)
  try {
    TimeZone tz = location.timeZone ?: TimeZone.getDefault()
    String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
    String rawName = "rc_device_metrics_${todayStr}.json"
    String content = null
    Map cachedDay = MEMORY_CACHE.get("activeDayFileBytes")
    if (cachedDay != null && cachedDay.fileName == rawName && cachedDay.bytes instanceof byte[]) {
      content = new String((byte[]) cachedDay.bytes, "UTF-8")
    } else {
      try {
        byte[] rawBytes = downloadHubFile(rawName)
        if (rawBytes != null && rawBytes.length > 0) {
          MEMORY_CACHE.put("activeDayFileBytes", [fileName: rawName, bytes: rawBytes])
          content = new String(rawBytes, "UTF-8")
        }
      } catch (Exception ignored) {}
    }
    if (content) {
      List<String> lines = content.readLines()
      for (int i = lines.size() - 1; i >= 0; i--) {
        String l = lines[i].trim()
        if (!l) continue
        if (l.startsWith('{"e":')) {
          int pos = 5
          int len = l.length()
          while (pos < len && Character.isDigit(l.charAt(pos))) {
            pos++
          }
          if (pos > 5) {
            long ep = Long.parseLong(l.substring(5, pos))
            if (ep >= threshold) {
              recent.add(0, l)
            } else {
              break
            }
          }
        }
      }
    }
  } catch (Exception ignored) {}
  return recent
}

Map getLiveEndpointPayload(def rawSince = null) {
  long sinceEpoch = 0L
  if (rawSince != null) {
    try {
      sinceEpoch = Long.parseLong(rawSince.toString().trim())
    } catch (Exception ignored) {}
  }
  return [
    success     : true,
    liveMetrics : fetchCurrentMetricValues(true),
    pendingLines: getBufferedLinesForToday(),
    recentLines : (sinceEpoch > 0L) ? getRecentFlushedLinesSince(sinceEpoch) : []
  ]
}

def handleApiLive() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/live.")
    return render(status: 401, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Unauthorized"]))
  }
  return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson(getLiveEndpointPayload(params.since)))
}

synchronized Map consumeHybridWindowEvent(String key) {
  return HYBRID_EVENT_WINDOW.remove(key)
}

void takeMeasurement() {
  ensureStaticPrewarmScheduled(2)
  if (isAppDisabled()) {
    ensureDeviceSubscriptionsSynced()
    return
  }
  ensureDeviceSubscriptionsSynced()

  List<Map> specs = buildActiveDeviceSpecs()
  if (specs.isEmpty()) {
    debugLog("takeMeasurement skipped: No devices configured yet.")
    return
  }

  try {
    long nowTime = now()
    TimeZone tz = location.timeZone ?: TimeZone.getDefault()
    Date nowDate = new Date(nowTime)
    String dateKey = nowDate.format("yyyy-MM-dd", tz)

    Map prevRecorded = [:]
    Map cachedPrev = MEMORY_CACHE.get("lastRecordedDeviceVals")
    if (cachedPrev?.data instanceof Map) {
      prevRecorded = (Map) cachedPrev.data
    } else if (state.latestMetrics instanceof Map) {
      prevRecorded = (Map) state.latestMetrics
    }

    Map compactEntry = new LinkedHashMap()
    compactEntry.e = nowTime
    Map latestMap = new LinkedHashMap()
    int recordedCount = 0
    int hybridCount = 0

    specs.each { Map spec ->
      String key = spec.key as String
      String attr = spec.attr as String
      Boolean isBin = (spec.binary == true) || isBinaryAttr(attr)
      int dec = (spec.decimals != null ? (spec.decimals as Integer) : 2)
      Map win = consumeHybridWindowEvent(key)
      Number chosenVal = null

      if (win != null) {
        hybridCount++
        double chosenD = win.latest as Double
        if ((win.count as Integer) > 1) {
          if (prevRecorded[key] instanceof Number) {
            double prevV = ((Number) prevRecorded[key]).doubleValue()
            double dMax = Math.abs((win.max as Double) - prevV)
            double dMin = Math.abs((win.min as Double) - prevV)
            chosenD = (dMax >= dMin) ? (win.max as Double) : (win.min as Double)
          } else if (isBin) {
            chosenD = win.max as Double
          }
        }
        chosenVal = compactDeviceValOrNull(attr, chosenD, dec)
      } else {
        try {
          def rawCur = readLatestDeviceAttrValue(spec.dev, attr, true)
          chosenVal = compactDeviceValOrNull(attr, rawCur, dec)
        } catch (Exception readEx) {
          debugLog("takeMeasurement: Failed reading '${attr}' on device '${key}': ${readEx.message}")
        }
      }

      if (chosenVal != null) {
        compactEntry[key] = chosenVal
        latestMap[key] = chosenVal
        recordedCount++
      }
    }

    Map fullValsOnly = new LinkedHashMap(latestMap)
    latestMap.epoch = nowTime
    MEMORY_CACHE.put("lastRecordedDeviceVals", [time: nowTime, data: new LinkedHashMap(latestMap)])
    MEMORY_CACHE.put("latestMetrics", [time: nowTime, data: latestMap])

    if (recordedCount == 0) {
      debugLog("takeMeasurement: No numeric values reported yet by selected sensors.")
      return
    }

    Boolean isNewDay = (state.knownDates == null || !state.knownDates.contains(dateKey))
    String anchorCacheKey = "sparseDayAnchor_${dateKey}"
    if (isNewDay) {
      new ArrayList<String>(MEMORY_CACHE.keySet()).each { String ck ->
        if (ck.startsWith("sparseDayAnchor_") && ck != anchorCacheKey) {
          MEMORY_CACHE.remove(ck)
        }
      }
    }
    Map anchor = MEMORY_CACHE.get(anchorCacheKey)
    Map prevAnchorVals = (anchor?.vals instanceof Map) ? (Map) anchor.vals : null
    int anchorCount = (anchor?.count != null) ? (anchor.count as int) : 999
    Boolean forceKeyframe = isNewDay || (prevAnchorVals == null) || (anchorCount >= 59) || (prevAnchorVals.keySet() != fullValsOnly.keySet())

    Map entryToWrite = null
    if (forceKeyframe) {
      entryToWrite = compactEntry
      MEMORY_CACHE.put(anchorCacheKey, [time: nowTime, vals: new LinkedHashMap(fullValsOnly), count: 0])
    } else {
      Map sparseEntry = new LinkedHashMap()
      sparseEntry.e = nowTime
      sparseEntry._sp = 1
      fullValsOnly.each { k, v ->
        def prevV = prevAnchorVals[k]
        if (!(prevV instanceof Number) || ((Number) prevV).doubleValue() != ((Number) v).doubleValue()) {
          sparseEntry[k] = v
        }
      }
      entryToWrite = sparseEntry
      MEMORY_CACHE.put(anchorCacheKey, [time: nowTime, vals: new LinkedHashMap(fullValsOnly), count: anchorCount + 1])
    }

    String fileName = "rc_device_metrics_${dateKey}.json"
    String entryJsonLine = groovy.json.JsonOutput.toJson(entryToWrite) + "\n"

    Boolean flushed = bufferOrFlushMetricLine(fileName, entryJsonLine, isNewDay)
    if (flushed) {
      state.latestMetrics = latestMap
    }

    if (state.knownDates == null) state.knownDates = []
    if (!state.knownDates.contains(dateKey)) {
      state.knownDates << dateKey
      state.knownDates.sort()
    }

    if (isDebugEnabled()) {
      debugLog("takeMeasurement: Recorded ${recordedCount} sensor value(s) (${hybridCount} via live events) for ${dateKey} -> ${fileName}")
    }
  } catch (Exception e) {
    errorLog("takeMeasurement exception: ${e.message}")
  }
}

#include rcHubDeviceGraph.HubDeviceGraphingConfigUI
#include rcHubDeviceGraph.HubDeviceGraphingDashboardJS
#include rcHubDeviceGraph.HubDeviceGraphingDashboardUI
#include rcHubDeviceGraph.HubDeviceGraphingStorage