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
@Field static final String STATIC_BUNDLE_VERSION = "s35"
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
  description: "Numeric & binary sensor monitor with Hybrid Event + 1m Collection, Dark/Light Theme Auto-Toggle, resilient Chart.js rendering, native File Manager GZIP rollover, hardened endpoints, native Hubitat UI2 styling, and Child Graph View Sub-Apps.",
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
  return clean
}

void debugLog(String msg) {
  if (isDebugEnabled()) {
    log.debug("[Hub Device Graphing] ${sanitizeLogMessage(msg)}")
  }
}

void warnLog(String msg) {
  log.warn("[Hub Device Graphing] ${sanitizeLogMessage(msg)}")
}

void errorLog(String msg) {
  log.error("[Hub Device Graphing] ${sanitizeLogMessage(msg)}")
}

void logsOff() {
  app.updateSetting("enableDebug", [type: "bool", value: false])
  log.info("[Hub Device Graphing] Debug logging automatically disabled after 30 minutes.")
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

Boolean isDeviceMetricKey(String key) {
  return (key != null && (key ==~ DEVICE_KEY_PATTERN))
}

void appButtonHandler(String btn) {
  if (btn == "regenerateTokenBtn") {
    try {
      state.accessToken = null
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

Map<String, Map> buildActiveMetricMeta() {
  Map rawMeta = (Map) getDeviceMetadataBundle().metricMeta
  return rawMeta != null ? new LinkedHashMap<String, Map>(rawMeta) : new LinkedHashMap<String, Map>()
}

Integer countUniqueSelectedDevices() {
  return (getDeviceMetadataBundle().deviceCount ?: 0) as Integer
}

String getCachedStaticString(String cacheKey, Closure<String> generator) {
  String versionedKey = "${cacheKey}_${STATIC_BUNDLE_VERSION}"
  Map cached = MEMORY_CACHE.get(versionedKey)
  if (cached?.data instanceof String) {
    return (String) cached.data
  }
  String raw = generator.call() ?: ""
  String compacted = raw.readLines().collect { it.trim() }.findAll { it }.join("\n")
  MEMORY_CACHE.put(versionedKey, [time: now(), data: compacted])
  return compacted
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
    return
  }
  List<String> keys = new ArrayList<String>(MEMORY_CACHE.keySet())
  keys.each { String k ->
    if (k != null && k.startsWith("histDayText_")) {
      MEMORY_CACHE.remove(k)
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
  return """:root,[data-theme="light"],[data-hubitat-theme="light"]{--bg-primary:var(--surface-card,#ffffff);--text-primary:var(--text-color,#212529);--text-secondary:var(--text-color-secondary,#6c757d);--border-color:var(--surface-border,#dee2e6)}[data-theme="dark"],[data-hubitat-theme="dark"]{--bg-primary:var(--surface-card,#1e1e24);--text-primary:var(--text-color,#dedede);--text-secondary:var(--text-color-secondary,#9ca3af);--border-color:var(--surface-border,#383842)}.mdl-card{min-height:unset!important;height:auto!important;background:transparent!important;border:none!important;box-shadow:none!important;padding:0!important;margin:0!important;width:100%!important;max-width:100%!important;overflow:visible!important}.mdl-card__supporting-text,.mdl-grid:not(.rc-config-section-card){padding:0!important;margin:0!important;width:100%!important;max-width:100%!important;box-sizing:border-box!important;overflow:visible!important}.page-content,.content,.mdl-layout__content{padding-top:0!important;margin-top:0!important}.mdl-cell,[class*="mdl-cell--"]{padding-left:0!important;padding-right:0!important;margin:0!important;width:100%!important;max-width:100%!important;box-sizing:border-box!important;overflow:visible!important}.native-config-hidden{display:none!important;visibility:hidden!important;height:0!important;margin:0!important;padding:0!important}div.capability,.rc-config-section-card :is(div.capability,.mdl-cell.capability){position:fixed!important;left:-9999px!important;top:-9999px!important;width:320px!important;height:24px!important;margin:0!important;padding:0!important;overflow:hidden!important;opacity:0!important;pointer-events:none!important;z-index:-1!important}"""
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
  Map metaBundle = getDeviceMetadataBundle()
  Map<String, String> metricOpts = new LinkedHashMap<String, String>((Map<String, String>) (metaBundle.metricOptions ?: [:]))
  Map<String, String> unitOpts = new LinkedHashMap<String, String>((Map<String, String>) (metaBundle.unitMap ?: [:]))
  Map<String, Map> metaOpts = metaBundle.metricMeta instanceof Map ? new LinkedHashMap<String, Map>((Map<String, Map>) metaBundle.metricMeta) : new LinkedHashMap<String, Map>()
  return [
    parentId               : app.id.toString(),
    dataRevision           : getDataRevision(),
    staticVersion          : STATIC_BUNDLE_VERSION,
    hubTimeZone            : ((location.timeZone ?: TimeZone.getDefault()).ID ?: "UTC").toString().replace("'", ""),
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
}

Map mainPage(Map params = null) {
  debugLog("mainPage loaded.")
  Boolean oauthActive = true
  if (!state.accessToken) {
    try {
      createAccessToken()
      debugLog("OAuth access token generated successfully.")
    } catch (Exception e) {
      oauthActive = false
      warnLog("Failed to generate OAuth token (verify OAuth is enabled in Apps Code): ${e.message}")
    }
  }
  ensureInitialInstallDefaults()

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
  if (!state.weeklyStorageCalculatedOnce) {
    try {
      recalculateWeeklyStorageKb()
    } catch (Exception e) {
      debugLog("mainPage: recalculateWeeklyStorageKb error: ${e.message}")
    }
  }

  Map metaBundle = getDeviceMetadataBundle()
  Map<String, String> metricOptions = new LinkedHashMap<String, String>((Map<String, String>) (metaBundle.metricOptions ?: [:]))
  Map<String, String> metricUnits = new LinkedHashMap<String, String>((Map<String, String>) (metaBundle.unitMap ?: [:]))
  Integer deviceCount = (metaBundle.deviceCount ?: 0) as Integer

  Map liveMetrics = [lastRead: "--"]
  try {
    Map cachedLatest = MEMORY_CACHE.get("latestMetrics")
    if (cachedLatest?.data instanceof Map && ((Map) cachedLatest.data).lastRead) {
      liveMetrics.putAll((Map) cachedLatest.data)
    } else if (state.latestMetrics instanceof Map && ((Map) state.latestMetrics).lastRead) {
      liveMetrics.putAll((Map) state.latestMetrics)
    } else if (!metricOptions.isEmpty()) {
      liveMetrics = fetchCurrentMetricValues(false)
    }
  } catch (Exception e) {
    debugLog("mainPage: fetchCurrentMetricValues error: ${e.message}")
  }

  if (state.nextViewId != null) {
    ensureDeviceSubscriptionsSynced(metricOptions)
  }
  Boolean viewsPreloaded = hasCachedChildViewsSummary()
  Map savedViews = viewsPreloaded ? (getChildViewsSummaryMap(false) ?: [:]) : [:]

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
<div class="text-sm line-height-3"><strong>Data Collection Paused:</strong> Device logging is currently disabled. Historical data remains viewable below.</div>
</div>
"""
      }
    }

    if (metricOptions.isEmpty()) {
      section {
        paragraph """
<div class="surface-card border-1 surface-border border-round-lg p-3 mb-3 flex align-items-center gap-3">
<span class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info" aria-hidden="true"><i class="fa-regular fa-circle-info text-xl"></i></span>
<div class="text-sm line-height-3"><strong>No Devices Selected Yet:</strong> None are selected by default. Click <strong>Configure</strong> below (or the gear icon) to actively select the desired numeric sensors and binary devices/attributes to monitor and graph.</div>
</div>
"""
      }
    }

    section {
      paragraph renderAppHeaderOverview() + renderTopCollectionProxyCard(metricOptions, availableDates, liveMetrics, fileList, savedViews, viewsPreloaded, deviceCount)

      href name: "toConfigPage",
         title: "Device Collection",
         page: "configPage",
         description: ""

      paragraph renderBottomAccordionsHtml(metricOptions, availableDates, liveMetrics, fileList, savedViews, viewsPreloaded, metricUnits)
    }
  }
}

String getAppTopbarHtml() {
  return getCachedStaticString("appTopbarHtml") {
    """<div class="reliability-center w-full"><div class="rc-hub-topbar flex justify-content-end align-items-center mb-3"><div class="rc-hub-topbar-actions flex flex-wrap gap-2"><span class="p-button p-component p-button-icon-only p-button-rounded p-button-text home-page-icon-button flex-shrink-0 rc-help-trigger rc-topbar-help-trigger" tabindex="0" aria-label="Overview &amp; Quick Guide"><span class="p-button-icon fa-regular fa-circle-question"></span><span class="p-button-label">&nbsp;</span><span class="rc-help-popup rc-topbar-help-popup surface-card border-1 surface-border border-round-lg p-3"><span class="block font-semibold text-base text-900 mb-2">Overview &amp; Quick Guide</span><span class="block text-sm text-600 line-height-3 mb-2">Monitor, record, and visualize both numeric sensors (temperature, humidity, illuminance, power, energy, battery, etc.) and binary devices/attributes (contact, motion, switches, locks, water, presence, etc.) directly on your Hubitat hub.</span><ol class="mt-2 pt-2 pl-4 mb-0 text-sm text-900 line-height-3 border-top-1 surface-border"><li class="mb-1"><strong>Configure Device &amp; Sensor Collection:</strong> Click the <strong>Streams tracked</strong> card below (or the gear icon) to actively select which devices and attributes to log and configure retention.</li><li class="mb-1"><strong>Create &amp; Manage Graph Views:</strong> In <strong>Graph View Management</strong>, enter a name and click <strong>Save</strong> or <strong>Save and Open View</strong>. Click any Graph View to customize graphs, drag to reorder, and copy Fullscreen or SVG URLs.</li><li class="mb-1"><strong>Monitor Live Values:</strong> Expand <strong>Live Values</strong> to inspect real-time readings and states across all selected devices.</li><li><strong>Manage &amp; Export Data:</strong> Expand <strong>File Management</strong> to backfill Hubitat event history, export data to JSON/CSV, import backups, or reset storage.</li></ol></span></span><a href="/hub/fileManager" target="_blank" class="p-button p-component p-button-icon-only p-button-rounded p-button-text home-page-icon-button flex-shrink-0" title="Open Hubitat File Manager" aria-label="Open Hubitat File Manager"><span class="p-button-icon fa-regular fa-folder-open"></span><span class="p-button-label">&nbsp;</span></a><button type="button" id="topGearConfigBtn" class="p-button p-component p-button-icon-only p-button-rounded p-button-text home-page-icon-button flex-shrink-0" title="Device &amp; Sensor Collection Settings" aria-label="Device &amp; Sensor Collection Settings"><span class="p-button-icon fa-regular fa-gear"></span><span class="p-button-label">&nbsp;</span></button></div></div></div>"""
  }
}

String renderAppHeaderOverview() {
  String rawTok = (state.accessToken ?: "").toString()
  if (rawTok) {
    String tokenEnc = URLEncoder.encode(rawTok, "UTF-8")
    String cssHref = "/apps/api/${app.id}/api/asset?k=parent_css&v=${STATIC_BUNDLE_VERSION}&access_token=${tokenEnc}"
    return """${getSharedBootstrapHeadLinks()}<style class="rc-critical-style">${getCriticalAntiFoucCss()}</style><link rel="stylesheet" href="${cssHref}">${getAppTopbarHtml()}"""
  }
  return """${getSharedBootstrapHeadLinks()}<style class="rc-theme-style">${getCombinedParentCssBlock()}</style>${getAppTopbarHtml()}"""
}

String renderTopCollectionProxyCard(Map<String, String> metricOptions = [:], List<String> availableDates = [], Map liveMetrics = [:], List<String> fileList = [], Map savedViews = null, Boolean viewsLoaded = true, Integer precomputedDeviceCount = null) {
  Boolean paused = (settings?.enableCollection == false || isAppDisabled())
  Integer metricCount = metricOptions ? metricOptions.size() : 0
  Integer deviceCount = (precomputedDeviceCount != null) ? precomputedDeviceCount : countUniqueSelectedDevices()
  Map viewsMap = (savedViews != null) ? savedViews : (hasCachedChildViewsSummary() ? (getChildViewsSummaryMap(false) ?: [:]) : [:])
  String subAppCountStr = (viewsLoaded == false) ? "--" : viewsMap.size().toString()
  Integer daysCount = availableDates ? availableDates.size() : 0
  Integer filesCount = fileList ? (fileList.count { isMetricFilename(it) } as Integer) : 0
  String pollStr = "Hybrid (Events + 1m)"
  String retStr = (settings?.retentionDays != null ? settings.retentionDays : 365).toString()
  String lastReadStr = (liveMetrics?.lastRead ?: "--").toString()
  String weeklyStorageStr = formatWeeklyStorageConsumption()
  String collIconCircle = paused ? "flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-warning" : (metricCount == 0 ? "flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info" : "flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem reliability-healthy-icon")
  String collIconGlyph = paused ? "fa-circle-pause" : "fa-wave-pulse"
  String collTitle = paused ? "Collection paused" : "Streams tracked"

  return """
<div class="reliability-center w-full"><div class="grid mb-1"><div class="col-12 md:col-4"><section id="dataCollectionProxyCard" class="surface-card border-1 surface-border border-round-lg p-3 h-full flex align-items-center gap-3 cursor-pointer" title="Click to open Device &amp; Sensor Collection settings"><span class="${collIconCircle}" aria-hidden="true"><i class="fa-regular ${collIconGlyph} text-xl"></i></span><div class="flex-1 min-w-0"><div id="kpiDeviceStreamCount" class="text-2xl font-semibold">${metricCount}</div><div class="font-medium">${collTitle}</div><div id="kpiDeviceSummary" class="text-sm text-600 mt-1">${deviceCount} device${deviceCount == 1 ? '' : 's'} &middot; Click to configure</div></div><span class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-sliders-up"></span><span class="p-button-label">Configure</span></span></section></div><div class="col-12 md:col-4"><section class="surface-card border-1 surface-border border-round-lg p-3 h-full flex align-items-center gap-3"><span class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-warning" aria-hidden="true"><i class="fa-regular fa-chart-line text-xl"></i></span><div><div id="kpiSubAppCount" class="text-2xl font-semibold">${subAppCountStr}</div><div class="font-medium">Graph Views</div><div class="text-sm text-600 mt-1">Configured views &amp; dashboard URLs</div></div></section></div><div class="col-12 md:col-4"><section class="surface-card border-1 surface-border border-round-lg p-3 h-full flex align-items-center gap-3"><span class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info" aria-hidden="true"><i class="fa-regular fa-calendar-days text-xl"></i></span><div><div id="kpiDaysCount" class="text-2xl font-semibold">${daysCount}</div><div class="font-medium">Days recorded</div><div id="kpiFilesSummary" class="text-sm text-600 mt-1">${filesCount} device log file${filesCount == 1 ? '' : 's'} stored on hub</div></div></section></div></div><div class="flex flex-wrap align-items-center gap-2 text-sm text-600 mb-3" role="status"><span id="statusStreamSummary">${metricCount} attribute stream${metricCount == 1 ? '' : 's'} across ${deviceCount} device${deviceCount == 1 ? '' : 's'}</span><span aria-hidden="true">&middot;</span><span>Last read <span id="headerLastReadVal">${lastReadStr}</span></span><span aria-hidden="true">&middot;</span><span>Mode ${pollStr}</span><span aria-hidden="true">&middot;</span><span>Retention ${retStr} days; daily auto-compression enabled</span><span aria-hidden="true">&middot;</span><span>Average weekly storage consumption <span id="headerWeeklyStorageVal">${weeklyStorageStr}</span></span></div></div>
"""
}

Map configPage(Map params = null) {
  debugLog("configPage opened.")
  if (!state.accessToken) {
    try {
      createAccessToken()
    } catch (Exception ignored) {}
  }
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

    section("Devices & Sensors to Collect") {
      paragraph """<div id="rcModernDeviceSelector"></div>"""
      DEVICE_CAPABILITY_CATALOG.each { Map cat ->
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

    section("Graph Views") {
      input "rememberChildAccordions", "bool",
        title: "Remember expanded/collapsed accordions when opening a Graph View (when disabled, all accordions start minimized except Preview)",
        defaultValue: true,
        width: 12
    }

    section("Security & OAuth Token") {
      paragraph """
<div class="flex align-items-center justify-content-between gap-3 flex-wrap">
<div class="text-base text-900 line-height-3 mb-0" style="flex:1 1 240px; color: var(--text-primary);">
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
        title: "Enable Debug Logging (automatically turns off after 30 minutes)",
        defaultValue: false,
        width: 12
    }
  }
}

String getConfigPageCssBlock() {
  return getCachedStaticString("configPageCssBlock") {
    """${getSharedCssBlock()} ${getParentAppCssBlock()} .mdl-cell:empty,.mdl-card:empty{display:none !important;margin:0 !important;padding:0 !important;height:0 !important;border:none !important}.rc-header-section-wrapper,.mdl-card:has(.rc-config-section-card),.mdl-card:has(.rc-header-card),.form-horizontal{background:transparent !important;border:none !important;box-shadow:none !important;padding:0 !important;margin:0 !important;min-height:unset !important;height:auto !important;width:100% !important;max-width:100% !important;display:block !important;box-sizing:border-box !important;overflow:visible !important}.rc-config-section-card{padding:1.25rem !important;margin:0 0 1rem 0 !important;width:100% !important;max-width:100% !important;box-sizing:border-box !important;overflow:visible !important;display:block !important;font-family:var(--font-family,Roboto,Helvetica,Arial,sans-serif) !important;font-size:1rem !important;color:var(--text-primary) !important}.rc-config-section-card :is(h3,h4,legend,.section-title,.mdl-card__title-text,.collapse-title){display:flex !important;align-items:center !important;gap:0.5rem !important;font-family:var(--font-family) !important;font-size:1.25rem !important;font-weight:700 !important;color:var(--text-color) !important;margin:0 0 1rem 0 !important;padding:0 !important;border-bottom:none !important;text-transform:none !important;letter-spacing:normal !important;width:100% !important;line-height:1.4 !important}.rc-config-section-card :is(.mdl-cell,[class*="mdl-cell--"],.col-xs-12,.col-sm-12,.col-md-12,.col-lg-12,.col-xs-6,.col-sm-6,.col-md-6,.col-md-4,.col-md-8){margin:0 0 0.85rem 0 !important;padding:0 !important;width:100% !important;max-width:100% !important;flex:0 0 100% !important;min-height:unset !important;display:block !important;box-sizing:border-box !important}.rc-config-section-card .mdl-cell:has(>:is(h3,h4,legend,.section-title,.mdl-card__title-text,.collapse-title)),.mdl-cell:has(>.rc-header-card){margin:0 !important}.rc-config-section-card .mdl-cell:has(.p-inputswitch):not(:has(#rcModernDeviceSelector)){margin:0 0 0.5rem 0 !important}.rc-config-section-card .mdl-cell:has(#rcModernDeviceSelector),.rc-config-section-card .mdl-cell:last-child{margin-bottom:0 !important}div.capability,.rc-config-section-card :is(div.capability,.mdl-cell.capability){position:fixed !important;left:-9999px !important;top:-9999px !important;width:320px !important;height:24px !important;margin:0 !important;padding:0 !important;overflow:hidden !important;opacity:0 !important;pointer-events:none !important;z-index:-1 !important}.rc-config-section-card :is(.form-group,.mdl-textfield,.mdl-selectfield,.input-field,.he-input-wrapper,.SumoSelect){margin:0 !important;padding:0 !important;width:100% !important;max-width:100% !important;display:block !important;position:relative !important;box-sizing:border-box !important}.rc-config-section-card :is(.mdl-textfield:after,.mdl-textfield:before,.mdl-selectfield:after,.mdl-selectfield:before,.mdl-textfield__label:after,.mdl-selectfield__icon,.mdl-selectfield>i,.mdl-textfield i.mdl-icon-toggle__label,.SumoSelect:has(>select:not([multiple]))>.CaptionCont,.SumoSelect:has(>select:not([multiple]))>.optWrapper,.select-wrapper span.caret,.req-ind,.required-indicator){display:none !important;content:none !important}.rc-config-section-card :is(.control-label,label.mdl-textfield__label,label.mdl-selectfield__label,.rc-poll-interval-label,.mdl-cell>label,.form-group>label,.mdl-textfield>label):not(.mdl-switch):not(.mdl-checkbox):not(.rc-pv-switch-label){font-family:var(--font-family) !important;font-size:1rem !important;font-weight:700 !important;color:var(--text-color) !important;margin:0 0 0.35rem 0 !important;padding:0 0 0 0.5rem !important;display:flex !important;align-items:center !important;position:static !important;top:auto !important;left:auto !important;transform:none !important;pointer-events:auto !important;width:100% !important;line-height:1.4 !important}.rc-config-section-card input.p-inputtext.border-round-3xl{border-radius:1.5rem !important}.rc-config-section-card input[type="number"]::-webkit-outer-spin-button,.rc-config-section-card input[type="number"]::-webkit-inner-spin-button{-webkit-appearance:none !important;margin:0 !important;display:none !important}.rc-config-section-card input[type="number"]{-moz-appearance:textfield !important;appearance:textfield !important}#rcModernDeviceSelector{width:100%;box-sizing:border-box}.rc-device-picker-toolbar{display:flex;flex-wrap:nowrap;align-items:center;justify-content:space-between;gap:0.5rem;padding:0.6rem 0.75rem;margin-bottom:0.75rem;border-radius:0.65rem;border:1px solid var(--border-color);background:var(--surface-ground,rgba(128,128,128,0.06))}.rc-device-picker-summary{display:flex;align-items:center;gap:0.45rem;font-size:0.86rem;color:var(--text-primary);white-space:nowrap;flex:0 1 auto;min-width:0;overflow:hidden;text-overflow:ellipsis}.rc-device-picker-summary span{overflow:hidden;text-overflow:ellipsis}.rc-device-picker-summary i{font-size:0.95rem;flex-shrink:0}.rc-device-picker-toolbar-actions{display:flex;flex-wrap:nowrap;align-items:center;justify-content:flex-end;gap:0.4rem;flex:1 1 auto;min-width:0;margin-left:auto}.rc-device-picker-toolbar-actions .p-dropdown.rc-pv-dropdown-compact{height:2.2rem !important;width:auto !important;min-width:0 !important;max-width:195px !important;flex:0 0 auto !important}.rc-device-picker-toolbar-actions .p-dropdown.rc-pv-dropdown-compact .p-dropdown-label{width:auto !important;flex:0 1 auto !important;padding:0.32rem 0.1rem 0.32rem 0.75rem !important;font-size:0.85rem !important;line-height:1.25 !important}.rc-device-picker-toolbar-actions .p-dropdown.rc-pv-dropdown-compact .p-dropdown-trigger{width:1.85rem !important}.rc-device-search-wrap{position:relative;display:inline-flex;align-items:center;min-width:120px;max-width:260px;flex:1 1 180px}@media (max-width:920px){.rc-device-picker-toolbar,.rc-device-picker-toolbar-actions{flex-wrap:wrap}.rc-device-search-wrap{max-width:100%}}.rc-device-search-wrap>i.rc-search-icon{position:absolute;left:0.8rem;color:var(--text-secondary);font-size:0.82rem;pointer-events:none;z-index:2}#rcModernDeviceSelector input.p-inputtext.rc-device-search-input,.rc-device-search-input{padding-left:2.25rem !important;padding-right:1.9rem !important;padding-top:0.35rem !important;padding-bottom:0.35rem !important;font-size:0.86rem !important;height:2.2rem !important;width:100% !important;box-sizing:border-box !important}.rc-device-search-clear{position:absolute;right:0.5rem;background:transparent !important;border:none !important;color:var(--text-secondary);cursor:pointer;padding:0.2rem;display:none;align-items:center;justify-content:center;line-height:1;font-size:0.82rem}.rc-device-search-clear:hover{color:var(--text-primary)}.rc-device-cat-list{display:flex;flex-direction:column;gap:0.5rem;width:100%}.rc-device-cat-card{border:1px solid var(--border-color);border-radius:0.5rem;background:var(--bg-primary);overflow:hidden;box-shadow:none !important}.rc-device-cat-summary{padding:0.65rem 0.85rem;display:flex;align-items:center;justify-content:space-between;gap:0.5rem;cursor:pointer;user-select:none;list-style:none !important;outline:none}.rc-device-cat-summary::-webkit-details-marker,.rc-device-cat-summary::marker{display:none !important;content:"" !important}details.rc-device-cat-card>.rc-device-cat-summary:hover{background:var(--surface-hover,rgba(0,0,0,0.03))}[data-theme="dark"] details.rc-device-cat-card>.rc-device-cat-summary:hover,[data-hubitat-theme="dark"] details.rc-device-cat-card>.rc-device-cat-summary:hover{background:var(--surface-hover,rgba(255,255,255,0.04))}.rc-device-cat-left{display:flex;align-items:center;gap:0.5rem;min-width:0;flex:1 1 auto}.rc-device-cat-titles{display:flex;flex-direction:column;min-width:0;flex:1 1 auto}.rc-device-cat-title{font-size:0.95rem;font-weight:600;color:var(--text-primary);line-height:1.35}.rc-device-cat-right{display:flex;align-items:center;gap:0.5rem;flex-shrink:0}.rc-device-badge-zero{color:var(--text-secondary)}.rc-device-cat-chevron{width:1rem;text-align:center;font-size:0.875rem;color:var(--text-secondary);flex-shrink:0;display:inline-flex;align-items:center;justify-content:center;transition:transform 0.18s ease}details.rc-device-cat-card[open]>.rc-device-cat-summary .rc-device-cat-chevron{transform:rotate(180deg)}.rc-device-cat-body{padding:0 0.85rem 0.85rem 0.85rem;display:flex;flex-direction:column;gap:0.5rem;background:var(--bg-primary)}.rc-device-cat-controls{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:0.5rem}.rc-device-cat-btns{display:flex;align-items:center;gap:0.4rem;margin-left:auto}.rc-device-mini-btn{font-size:0.85rem !important;padding:0 0.85rem !important;height:2.2rem !important;min-height:2.2rem !important}.rc-device-dev-grid{display:flex;flex-direction:column;gap:0.5rem;width:100%}.rc-device-dev-tile{display:flex;align-items:center;justify-content:space-between;flex-wrap:nowrap;gap:0.5rem;padding:0.45rem 0.75rem;min-height:2.9rem;margin-bottom:0;border:1px solid var(--border-color);border-radius:0.5rem;background-color:var(--bg-primary);cursor:pointer;user-select:none;width:100%;box-sizing:border-box;min-width:0;box-shadow:none !important;transition:background-color 0.15s ease,border-color 0.15s ease}.rc-device-dev-tile:hover{background-color:var(--surface-hover,rgba(0,0,0,0.03))}[data-theme="dark"] .rc-device-dev-tile:hover,[data-hubitat-theme="dark"] .rc-device-dev-tile:hover{background-color:var(--surface-hover,rgba(255,255,255,0.04))}.rc-picker-item-left{display:flex;align-items:center;gap:0.5rem;flex:1 1 auto;min-width:0}.rc-device-dev-name{font-size:0.86rem;font-weight:400;color:var(--text-primary);line-height:1.35;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;flex:1 1 auto;min-width:0}.rc-device-dev-meta{display:flex;align-items:center;justify-content:flex-end;gap:0.45rem;margin-left:auto;flex-shrink:0}@media (max-width:720px){.rc-device-dev-tile{flex-wrap:wrap}.rc-picker-item-left{flex:1 1 200px}}.rc-device-no-match{padding:0.85rem;text-align:center;font-size:0.875rem;color:var(--text-secondary);border:1px solid var(--border-color);border-radius:0.5rem;background:var(--surface-ground,rgba(128,128,128,0.06))}.rc-device-probing-box{display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;width:100%;min-height:155px;padding:1rem 1rem 1.65rem 1rem;gap:16px;box-sizing:border-box}.rc-device-probing-box.is-compact{flex-direction:row;min-height:unset;padding:0.75rem 1rem;margin-top:0.55rem;gap:0.75rem;border:1px dashed var(--border-color);border-radius:0.75rem;background:var(--surface-ground,rgba(128,128,128,0.04))}.rc-device-probing-box .rc-probing-text{font-size:1.05rem;line-height:1.4;font-weight:400;color:var(--text-primary)}.rc-device-probing-box.is-compact .rc-probing-text{font-size:0.88rem;color:var(--text-secondary);text-align:left}.rc-device-probing-box .hubitat-progress-spinner{width:52px !important;height:52px !important;font-size:20px !important;flex-shrink:0}.rc-device-probing-box.is-compact .hubitat-progress-spinner{width:22px !important;height:22px !important;font-size:10px !important}.rc-device-probe-done{margin-top:0.65rem;padding:0.75rem 1rem;border-radius:0.75rem;border:1px dashed var(--border-color);background:var(--surface-ground,rgba(128,128,128,0.04));color:var(--text-secondary);font-size:0.83rem;line-height:1.45}.rc-device-probe-done.is-standalone{margin-top:0}.rc-device-probe-done-title{display:flex;align-items:center;gap:0.45rem;font-weight:600;color:var(--text-primary);margin-bottom:0.2rem}"""
  }
}

String getConfigPageBundleJs() {
  return getCachedStaticString("configPageBundleJs") {
    """${getSharedJsPrelude()}
window._rcMountDeviceConfig_${STATIC_BUNDLE_VERSION}=function(boot){
var appId=String((boot&&boot.appId)||'0');
var apiProbeDevicesPath=String((boot&&boot.apiProbeDevicesPath)||'');
var deviceCatalog=(boot&&Array.isArray(boot.deviceCatalog))?boot.deviceCatalog:[];
var serverSelectedByInput=(boot&&boot.serverSelectedByInput)||{};
var serverRoomsById=(boot&&boot.serverRoomsById)||{};
var serverPreverifiedCatalog=(boot&&boot.preverifiedCatalog)||null;
if(boot&&boot.hubTimeZone)window._rcHubTimeZone=boot.hubTimeZone;
""" + getConfigPageCapabilityDriverJs() + "\n" + getConfigPageDevicePickerRenderJs() + "\n" + getConfigPageBootstrapInitJs() + "\n};"
  }
}

String renderConfigPageBootstrapStyles() {
  String appIdStr = app?.id ? app.id.toString() : "0"
  String rawTok = (state.accessToken ?: "").toString()
  String tokenEnc = URLEncoder.encode(rawTok, "UTF-8")
  String probePath = rawTok ? "/apps/api/${appIdStr}/api/probeDevices?access_token=${tokenEnc}" : ""
  String tzId = ((location.timeZone ?: TimeZone.getDefault()).ID ?: "UTC").toString().replace("'", "")
  Map metaBundle = getDeviceMetadataBundle()
  List<Map> activeMetaList = (metaBundle.metaList instanceof List) ? (List<Map>) metaBundle.metaList : []
  Map<String, List<String>> selectedIdsByInput = new LinkedHashMap<String, List<String>>()
  Map<String, String> selectedRoomsById = new LinkedHashMap<String, String>()
  DEVICE_CAPABILITY_CATALOG.each { Map cat ->
    selectedIdsByInput[cat.input as String] = new ArrayList<String>()
  }
  activeMetaList.each { Map m ->
    String inName = (m.inputName ?: "").toString()
    String did = (m.deviceId ?: "").toString()
    if (inName && did && selectedIdsByInput.containsKey(inName)) {
      List<String> ids = selectedIdsByInput[inName]
      if (!ids.contains(did)) ids.add(did)
      String rn = (m.room ?: "").toString().trim()
      if (rn) selectedRoomsById[did] = rn
    }
  }
  List<Map> catalogMeta = DEVICE_CAPABILITY_CATALOG.collect { Map cat ->
    [
      input     : (cat.input as String),
      cap       : (cat.cap as String),
      attr      : (cat.attr as String),
      title     : (cat.title as String),
      shortLabel: (cat.shortLabel as String),
      icon      : ((cat.icon ?: "fa-chart-line") as String),
      binary    : (cat.binary == true)
    ]
  }
  Map preverified = null
  Map cachedProbe = MEMORY_CACHE.get("verifiedConfigCatalog")
  if (cachedProbe != null && (now() - ((cachedProbe.time ?: 0L) as Long)) < 3600000L && cachedProbe.data instanceof Map) {
    preverified = (Map) cachedProbe.data
  }
  String bootJson = safeInlineJson([
    appId                : appIdStr,
    hubTimeZone          : tzId,
    apiProbeDevicesPath  : probePath,
    deviceCatalog        : catalogMeta,
    serverSelectedByInput: selectedIdsByInput,
    serverRoomsById      : selectedRoomsById,
    preverifiedCatalog   : preverified
  ])
  String mountFn = "_rcMountDeviceConfig_${STATIC_BUNDLE_VERSION}"
  if (rawTok) {
    String cssUrl = "/apps/api/${appIdStr}/api/asset?k=config_css&v=${STATIC_BUNDLE_VERSION}&access_token=${tokenEnc}"
    String jsUrl = "/apps/api/${appIdStr}/api/asset?k=config_js&v=${STATIC_BUNDLE_VERSION}&access_token=${tokenEnc}"
    return """${getSharedBootstrapHeadLinks()}<style class="rc-critical-style">${getCriticalAntiFoucCss()}</style><link rel="stylesheet" href="${cssUrl}"><script>(function(){var b=${bootJson},fn='${mountFn}',u='${jsUrl}';if(typeof window[fn]==='function'){window[fn](b);return;}var s=document.createElement('script');s.src=u;s.async=false;s.onload=function(){if(typeof window[fn]==='function')window[fn](b);};document.head.appendChild(s);})();</script>"""
  }
  return """${getSharedBootstrapHeadLinks()}<style class="rc-theme-style">${getConfigPageCssBlock()}</style><script>(function(){${getConfigPageBundleJs()}window['${mountFn}'](${bootJson});})();</script>"""
}

String getConfigPageCapabilityDriverJs() {
  return """
var isMutating=false;var configDomObserver=null;var cachedCapDevices={};var initialSelectedSnapshot={};var snapshotCaptured=false;var preloadQueueRunning=false;var probeComplete=false;var currentProbingLabel='';var currentProbingPhaseText='';var currentProbingStep=0;var filteredUnsupportedCount=0;var pickerUiApi=null;var deviceRoomMap=Object.assign({},typeof serverRoomsById==='object'&&serverRoomsById?serverRoomsById:{});var roomDirectoryLoaded=false;var roomDirectoryLoading=false;var roomLoadCallbacks=[];function resolveDeviceRoomLabel(devId){var r=String(deviceRoomMap[String(devId)]||'').trim();return r||'No Room';}function extractRoomsFromPayload(node,fallbackRoom){var found=0;if(!node)return 0;if(Array.isArray(node)){for(var i=0;i<node.length;i++)found+=extractRoomsFromPayload(node[i],fallbackRoom);return found;}if(typeof node==='object'){var dObj=(node.data&&typeof node.data==='object')?node.data:node;var rName=String(dObj.roomName||dObj.room||fallbackRoom||'').trim();if(dObj.id!=null&&(dObj.displayName!=null||dObj.label!=null||dObj.name!=null||dObj.roomName!=null||fallbackRoom)){var idStr=String(dObj.id).trim();if(idStr&&rName){deviceRoomMap[idStr]=rName;found++;}}if(Array.isArray(node.deviceIds)&&node.name){var rn=String(node.name).trim();if(rn){for(var j=0;j<node.deviceIds.length;j++){var did=String(node.deviceIds[j]).trim();if(did){deviceRoomMap[did]=rn;found++;}}}}if(Array.isArray(node.devices))found+=extractRoomsFromPayload(node.devices,node.name?String(node.name).trim():fallbackRoom);if(Array.isArray(node.rooms))found+=extractRoomsFromPayload(node.rooms,fallbackRoom);if(Array.isArray(node.children))found+=extractRoomsFromPayload(node.children,rName||fallbackRoom);}return found;}function flushRoomLoadCallbacks(){var cbs=roomLoadCallbacks.slice();roomLoadCallbacks=[];for(var i=0;i<cbs.length;i++){try{cbs[i]();}catch(eCb){}}}function loadHubDeviceRooms(doneCb){if(typeof doneCb==='function'){if(roomDirectoryLoaded){doneCb();return;}roomLoadCallbacks.push(doneCb);}if(roomDirectoryLoaded||roomDirectoryLoading)return;roomDirectoryLoading=true;var tryUrls=['/hub2/devicesList','/device/list/data','/hub2/roomsList'];var uIdx=0;function finishRooms(){roomDirectoryLoading=false;roomDirectoryLoaded=true;flushRoomLoadCallbacks();if(pickerUiApi&&pickerUiApi.onRoomsUpdated)pickerUiApi.onRoomsUpdated();}function tryNext(){if(uIdx>=tryUrls.length){finishRooms();return;}var url=tryUrls[uIdx++];fetch(url,{headers:{'X-Requested-With':'XMLHttpRequest'}}).then(function(r){return r.ok?r.json():null;}).then(function(json){var cnt=extractRoomsFromPayload(json,'');if(cnt>0||uIdx>=tryUrls.length){finishRooms();}else{tryNext();}}).catch(function(){tryNext();});}tryNext();}function clearAllBtnDeviceIgnoreFlags(){var btns=document.querySelectorAll('button.btn-device[data-ignore]');for(var i=0;i<btns.length;i++){if(btns[i].getAttribute('data-ignore')){btns[i].setAttribute('data-ignore','');}}}function findHiddenDeviceInput(inputName){var exact=document.getElementById('settings['+inputName+']');if(exact&&exact.tagName==='INPUT'&&exact.type!=='checkbox'&&exact.type!=='radio')return exact;return document.querySelector('input[type="hidden"][name="settings['+inputName+']"]')||document.querySelector('input:not([type="checkbox"]):not([type="radio"])[name="settings['+inputName+']"]');
}function findNativeDeviceSelect(inputName){return document.querySelector('select[name="settings['+inputName+']"]')||document.querySelector('select[name="'+inputName+'"]')||document.querySelector('select[id="settings['+inputName+']"]')||document.querySelector('select[id="'+inputName+'"]');}function notifyNativeSelectChanged(sel){if(!sel)return;try{if(sel.sumo&&typeof sel.sumo.reload==='function')sel.sumo.reload();}catch(eS){}try{sel.dispatchEvent(new Event('input',{bubbles:true}));sel.dispatchEvent(new Event('change',{bubbles:true}));}catch(eE){}
try{if(window.jQuery)window.jQuery(sel).trigger('change');}catch(eJ){}}function parseIdCsvToMap(rawStr){var map={};if(!rawStr||typeof rawStr!=='string')return map;var parts=rawStr.split(',');for(var i=0;i<parts.length;i++){var clean=parts[i].split('[').join('').split(']').join('').trim();if(clean&&clean!=='null'){map[clean]=true;}}return map;}function captureInitialSelectedSnapshot(){if(snapshotCaptured)return;var anyDomFound=false;for(var i=0;i<deviceCatalog.length;i++){var inName=deviceCatalog[i].input;var sel=findNativeDeviceSelect(inName);var hid=findHiddenDeviceInput(inName);
if(sel&&sel.options&&sel.options.length>0){anyDomFound=true;var selOptMap={};for(var oi=0;oi<sel.options.length;oi++){var opt=sel.options[oi];var ov=String(opt.value||'').trim();if(ov&&ov!=='null'&&opt.selected)selOptMap[ov]=true;}initialSelectedSnapshot[inName]=selOptMap;}else if(hid){anyDomFound=true;initialSelectedSnapshot[inName]=parseIdCsvToMap(String(hid.value||''));}else if(serverSelectedByInput&&Array.isArray(serverSelectedByInput[inName])){var sMap={};var sArr=serverSelectedByInput[inName];for(var j=0;j<sArr.length;j++){var sid=String(sArr[j]||'').trim();if(sid)sMap[sid]=true;}initialSelectedSnapshot[inName]=sMap;}else{initialSelectedSnapshot[inName]={};}}if(anyDomFound){snapshotCaptured=true;}}function getSelectedMapForInput(inputName){captureInitialSelectedSnapshot();if(initialSelectedSnapshot[inputName]){return initialSelectedSnapshot[inputName];
}var sel=findNativeDeviceSelect(inputName);if(sel&&sel.options&&sel.options.length>0){var m={};for(var i=0;i<sel.options.length;i++){var o=sel.options[i];var v=String(o.value||'').trim();if(v&&v!=='null'&&o.selected)m[v]=true;}return m;}var hid=findHiddenDeviceInput(inputName);if(hid){return parseIdCsvToMap(String(hid.value||''));}return{};}function removeStaleFieldToUpdateMarkers(){var stale=document.querySelectorAll('#fieldToUpdate');for(var i=0;i<stale.length;i++){try{stale[i].remove();}catch(eRm){}}}function closeProbedPanelQuietly(devListWrap,optionsEl){if(devListWrap){devListWrap.style.display='none';}if(optionsEl){optionsEl.innerHTML='';}removeStaleFieldToUpdateMarkers();clearAllBtnDeviceIgnoreFlags();}function isAppUiHandlersReady(){if(typeof window.selectAllCapabilityElements==='function'||typeof window.filterCapabilityElements==='function'){return true;
}return document.readyState==='complete';}function syncCapabilityToHubitatInput(catInput){var entry=cachedCapDevices[catInput];if(!entry||!Array.isArray(entry.devices))return;var sel=findNativeDeviceSelect(catInput);var wantSel={};var selectedIds=[];var selectedNames=[];var nextSnap={};for(var di=0;di<entry.devices.length;di++){var dev=entry.devices[di];if(dev){wantSel[String(dev.id)]=Boolean(dev.selected);if(dev.selected){selectedIds.push(String(dev.id));selectedNames.push(String(dev.name||('Device #'+dev.id)));nextSnap[String(dev.id)]=true;}}}initialSelectedSnapshot[catInput]=nextSnap;if(sel&&sel.options){for(var i=0;i<sel.options.length;i++){var o=sel.options[i];var v=String(o.value||'').trim();if(v&&v!=='null'&&!o.disabled){var isW=Boolean(wantSel[v]);o.selected=isW;if(isW)o.setAttribute('selected','selected');else o.removeAttribute('selected');
}}notifyNativeSelectChanged(sel);}var csvVal=selectedIds.join(',');var hiddenInputs=document.querySelectorAll('input[type="hidden"][name="settings['+catInput+']"]');if(hiddenInputs&&hiddenInputs.length>0){for(var hi=0;hi<hiddenInputs.length;hi++){var hEl=hiddenInputs[hi];
hEl.value=csvVal;hEl.setAttribute('value',csvVal);try{hEl.dispatchEvent(new Event('input',{bubbles:true}));}catch(eIn){}try{hEl.dispatchEvent(new Event('change',{bubbles:true}));}catch(eCh){}try{if(window.jQuery)window.jQuery(hEl).trigger('change');}catch(eJq){}}}else if(!sel){var singleHid=findHiddenDeviceInput(catInput);if(singleHid){singleHid.value=csvVal;singleHid.setAttribute('value',csvVal);}else{var formEl=document.querySelector('form[action*="/installedapp/"]')||byId('formApp')||document.querySelector('form');if(formEl){var dynHid=mkEl('input');dynHid.type='hidden';dynHid.id='settings['+catInput+']';dynHid.name='settings['+catInput+']';dynHid.value=csvVal;dynHid.setAttribute('value',csvVal);formEl.appendChild(dynHid);}}}var devListText=document.getElementById(catInput+'devlist');if(devListText){devListText.innerHTML=selectedNames.length>0?(selectedNames.map(function(n){return escapeHtml(n);
}).join('<br>')+'<br>'):'Click to set';}var btn=document.querySelector('button.btn-device[data-elemname="'+catInput+'"]');if(btn){btn.classList.toggle('device-btn-filled',selectedIds.length>0);btn.classList.toggle('device-btn-empty',selectedIds.length===0);var capCell=btn.closest('.capability');var devListWrap=capCell?capCell.querySelector('.device-list'):null;var optionsEl=document.getElementById(catInput+'-options')||(capCell?capCell.querySelector('.modal-body'):null);closeProbedPanelQuietly(devListWrap,optionsEl);}}function flushAllCapabilitiesToForm(){var keys=Object.keys(cachedCapDevices);
for(var i=0;i<keys.length;i++){var k=keys[i];if(cachedCapDevices[k]&&cachedCapDevices[k].status==='inline'){syncCapabilityToHubitatInput(k);}}}function probeViaDomClick(targetCat,targetBtn,selectedMap,doneCb){var capCell=targetBtn.closest('.capability');if(capCell&&capCell.style&&capCell.style.display==='none'){doneCb([]);return;}var devListWrap=capCell?capCell.querySelector('.device-list'):null;var optionsEl=document.getElementById(targetCat.input+'-options')||(capCell?capCell.querySelector('.modal-body'):null);var preHid=findHiddenDeviceInput(targetCat.input);
var savedCsvBeforeProbe=preHid?String(preHid.value||''):'';var clickRetries=0;var pollTicks=0;var fireOpenClick=function(){if(optionsEl)optionsEl.innerHTML='';removeStaleFieldToUpdateMarkers();clearAllBtnDeviceIgnoreFlags();try{targetBtn.click();}catch(eClk){}};fireOpenClick();var checkPopulated=function(){pollTicks++;if(capCell&&capCell.style&&capCell.style.display==='none'){closeProbedPanelQuietly(devListWrap,optionsEl);doneCb([]);return;}var isListOpen=devListWrap&&devListWrap.style.display!=='none';if(!isListOpen){if(pollTicks%4===0&&clickRetries<4){clickRetries++;
fireOpenClick();}if(pollTicks<20){setTimeout(checkPopulated,25);return;}}var fieldMarker=optionsEl?optionsEl.querySelector('#fieldToUpdate'):null;var cbs=optionsEl?optionsEl.querySelectorAll('input[type="checkbox"]'):[];var optTxt=optionsEl?String(optionsEl.textContent||'').trim().toLowerCase():'';var hasNoDevsMsg=optTxt.indexOf('no devices')!==-1||optTxt.indexOf('none available')!==-1;if(!fieldMarker&&cbs.length===0&&!hasNoDevsMsg&&pollTicks<20){setTimeout(checkPopulated,25);return;}var extracted=[];for(var ci=0;ci<cbs.length;ci++){var cb=cbs[ci];
var idVal=String(cb.value||'').trim();if(!idVal)continue;var lblEl=cb.parentElement?cb.parentElement.querySelector('.mdl-checkbox__label'):null;var devName=String((lblEl||cb.parentElement||{}).textContent||'').trim()||('Device #'+idVal);extracted.push({id:idVal,name:devName,selected:Boolean(selectedMap[idVal])});}closeProbedPanelQuietly(devListWrap,optionsEl);if(preHid&&String(preHid.value||'')!==savedCsvBeforeProbe){preHid.value=savedCsvBeforeProbe;preHid.setAttribute('value',savedCsvBeforeProbe);}doneCb(extracted);};setTimeout(checkPopulated,25);
}function startHubitatCapabilityPreload(){if(preloadQueueRunning||probeComplete)return;if(!isAppUiHandlersReady()){setTimeout(startHubitatCapabilityPreload,60);return;}var anyCapBtnOnPage=Boolean(document.querySelector('button.btn-device[data-elemname]'));var doneBtnOnPage=Boolean(document.getElementById('Done')||document.querySelector('button[name*="_action"], input[name*="_action"]'));if(!anyCapBtnOnPage&&!doneBtnOnPage){setTimeout(startHubitatCapabilityPreload,60);return;}captureInitialSelectedSnapshot();if(serverPreverifiedCatalog&&serverPreverifiedCatalog.byInput&&typeof serverPreverifiedCatalog.byInput==='object'){if(serverPreverifiedCatalog.roomsById&&typeof serverPreverifiedCatalog.roomsById==='object'){Object.keys(serverPreverifiedCatalog.roomsById).forEach(function(did){var rn=String(serverPreverifiedCatalog.roomsById[did]||'').trim();if(did&&rn)deviceRoomMap[did]=rn;});if(serverPreverifiedCatalog.roomsComplete===true)roomDirectoryLoaded=true;}if(!roomDirectoryLoaded)loadHubDeviceRooms();filteredUnsupportedCount=Number(serverPreverifiedCatalog.filteredOutCount||0);for(var pci=0;pci<deviceCatalog.length;pci++){var pcat=deviceCatalog[pci],selMap=getSelectedMapForInput(pcat.input),cachedArr=serverPreverifiedCatalog.byInput[pcat.input];if(Array.isArray(cachedArr)&&cachedArr.length>0){var hydrated=cachedArr.map(function(d){var idS=String(d.id||'').trim();return{id:idS,name:String(d.name||('Device #'+idS)),selected:Boolean(selMap[idS])};}).sort(function(a,b){return a.name.localeCompare(b.name,undefined,{numeric:true,sensitivity:'base'});});cachedCapDevices[pcat.input]={status:'inline',mode:'cached',devices:hydrated};}else{cachedCapDevices[pcat.input]={status:'empty',devices:[]};}}preloadQueueRunning=false;probeComplete=true;currentProbingLabel='';currentProbingPhaseText='';syncModernDevicePicker();return;}loadHubDeviceRooms();preloadQueueRunning=true;var domFallbackQueue=[];var rawProbedByInput={};
var pendingHttp=0;var uiSyncScheduled=false;function schedulePickerSync(){if(uiSyncScheduled)return;uiSyncScheduled=true;requestAnimationFrame(function(){uiSyncScheduled=false;syncModernDevicePicker();});}function storeProbedResult(catInput,mode,list){list.sort(function(a,b){return a.name.localeCompare(b.name,undefined,{numeric:true,sensitivity:'base'});});cachedCapDevices[catInput]=list.length>0?{status:'inline',mode:mode,devices:list}:{status:'empty',devices:[]};schedulePickerSync();}function stageRawProbed(catInput,mode,list){rawProbedByInput[catInput]={mode:mode,list:Array.isArray(list)?list:[]};}function commitAllRawFallback(){loadHubDeviceRooms();for(var fi=0;fi<deviceCatalog.length;fi++){var fc=deviceCatalog[fi];if(cachedCapDevices[fc.input])continue;var re=rawProbedByInput[fc.input]||{mode:'hidden-input',list:[]};storeProbedResult(fc.input,re.mode,re.list);}preloadQueueRunning=false;probeComplete=true;currentProbingLabel='';currentProbingPhaseText='';syncModernDevicePicker();}function verifyAndCommitProbedResults(){var probeCands=[];for(var pi=0;pi<deviceCatalog.length;pi++){var pc=deviceCatalog[pi];var rawE=rawProbedByInput[pc.input];if(rawE&&Array.isArray(rawE.list)&&rawE.list.length>0){probeCands.push({input:pc.input,attr:pc.attr||'',ids:rawE.list.map(function(x){return String(x.id);}),devices:rawE.list.map(function(x){return{id:String(x.id),name:String(x.name||'')};})});}}if(!apiProbeDevicesPath||probeCands.length===0){commitAllRawFallback();return;}currentProbingPhaseText='Verifying supported device attributes...';syncModernDevicePicker();var posted=false;function doPostProbe(){if(posted)return;posted=true;fetch(apiProbeDevicesPath,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({candidates:probeCands,roomsById:deviceRoomMap,roomsComplete:roomDirectoryLoaded})}).then(function(r){return r.ok?r.json():null;}).then(function(res){if(!res||!res.success||!res.supportedByInput||typeof res.supportedByInput!=='object'){commitAllRawFallback();return;}if(res.roomsById&&typeof res.roomsById==='object'){Object.keys(res.roomsById).forEach(function(did){var rn=String(res.roomsById[did]||'').trim();if(did&&rn)deviceRoomMap[did]=rn;});}filteredUnsupportedCount=Number(res.filteredOutCount||0);for(var ci=0;ci<deviceCatalog.length;ci++){var cat=deviceCatalog[ci];if(cachedCapDevices[cat.input])continue;var re=rawProbedByInput[cat.input]||{mode:'hidden-input',list:[]};var supArr=res.supportedByInput[cat.input];if(!Array.isArray(supArr)){storeProbedResult(cat.input,re.mode,re.list);continue;}var allowMap={};for(var si=0;si<supArr.length;si++)allowMap[String(supArr[si])]=true;var hadExcludedSelected=false;var snapMap=initialSelectedSnapshot[cat.input]||{};Object.keys(snapMap).forEach(function(sid){if(!allowMap[sid]){delete snapMap[sid];hadExcludedSelected=true;}});var filtered=re.list.filter(function(item){if(!allowMap[String(item.id)]){if(item.selected)hadExcludedSelected=true;return false;}return true;});storeProbedResult(cat.input,re.mode,filtered);if(hadExcludedSelected){syncCapabilityToHubitatInput(cat.input);}}preloadQueueRunning=false;probeComplete=true;currentProbingLabel='';currentProbingPhaseText='';syncModernDevicePicker();}).catch(function(){commitAllRawFallback();});}if(roomDirectoryLoaded){doPostProbe();}else{var rTimer=setTimeout(doPostProbe,600);loadHubDeviceRooms(function(){clearTimeout(rTimer);doPostProbe();});}}function runDomFallbackQueue(){if(domFallbackQueue.length===0){verifyAndCommitProbedResults();return;}var nextItem=domFallbackQueue.shift();currentProbingLabel=nextItem.cat.title;currentProbingStep=nextItem.idx+1;syncModernDevicePicker();probeViaDomClick(nextItem.cat,nextItem.btn,nextItem.selectedMap,function(extracted){stageRawProbed(nextItem.cat.input,'hidden-input',extracted);setTimeout(runDomFallbackQueue,20);});}function onHttpItemFinished(){pendingHttp--;if(pendingHttp<=0){runDomFallbackQueue();}}for(var i=0;i<deviceCatalog.length;i++){var cat=deviceCatalog[i];if(cachedCapDevices[cat.input])continue;
var sel=findNativeDeviceSelect(cat.input);if(sel&&sel.options){var sDevs=[];for(var si=0;si<sel.options.length;si++){var o=sel.options[si];var v=String(o.value||'').trim();var t=String(o.textContent||'').trim();if(!v||v==='null'||o.disabled||t.toLowerCase()==='no devices to connect'||t.toLowerCase()==='click to set')continue;sDevs.push({id:v,name:t||('Device #'+v),selected:Boolean(o.selected)});}stageRawProbed(cat.input,'select',sDevs);continue;}(function(targetCat,catIdx){var targetBtn=document.querySelector('button.btn-device[data-elemname="'+targetCat.input+'"]');
var selectedMap=getSelectedMapForInput(targetCat.input);var capQuery=(targetBtn&&targetBtn.getAttribute('data-capability'))||targetCat.cap||'';if(!capQuery){if(targetBtn)domFallbackQueue.push({cat:targetCat,idx:catIdx,btn:targetBtn,selectedMap:selectedMap});else stageRawProbed(targetCat.input,'hidden-input',[]);return;}pendingHttp++;fetch('/device/listJson?capability='+encodeURIComponent(capQuery),{headers:{'X-Requested-With':'XMLHttpRequest'}}).then(function(resp){return resp.ok?resp.json():null;}).then(function(data){if(!Array.isArray(data)){if(targetBtn)domFallbackQueue.push({cat:targetCat,idx:catIdx,btn:targetBtn,selectedMap:selectedMap}
);else stageRawProbed(targetCat.input,'hidden-input',[]);onHttpItemFinished();return;}if(data.length===0){stageRawProbed(targetCat.input,'hidden-input',[]);onHttpItemFinished();return;}var parsed=[];var validSchema=true;for(var di=0;di<data.length;di++){var row=data[di];var dId='';var dName='';if(Array.isArray(row)){dId=String(row[0]!=null?row[0]:'').trim();dName=String(row[1]!=null?row[1]:'').trim();}else if(row&&typeof row==='object'){dId=String(row.id!=null?row.id:'').trim();dName=String(row.displayName||row.label||row.name||'').trim();var dRoom=String(row.roomName||row.room||'').trim();if(dId&&dRoom)deviceRoomMap[dId]=dRoom;
}if(!dId){validSchema=false;break;}parsed.push({id:dId,name:dName||('Device #'+dId),selected:Boolean(selectedMap[dId])});}if(!validSchema&&targetBtn){domFallbackQueue.push({cat:targetCat,idx:catIdx,btn:targetBtn,selectedMap:selectedMap});}else{stageRawProbed(targetCat.input,'hidden-input',parsed);}onHttpItemFinished();}).catch(function(){if(targetBtn)domFallbackQueue.push({cat:targetCat,idx:catIdx,btn:targetBtn,selectedMap:selectedMap});else stageRawProbed(targetCat.input,'hidden-input',[]);onHttpItemFinished();});})(cat,i);}if(pendingHttp===0){runDomFallbackQueue();
}}function bindDoneFlushGuard(){var formEl=document.querySelector('form');if(formEl&&!formEl._rcSubmitFlushBound){formEl._rcSubmitFlushBound=true;formEl.addEventListener('submit',function(){flushAllCapabilitiesToForm();},true);}var cands=Array.prototype.slice.call(document.querySelectorAll('#Done, button[name*="_action"], input[name*="_action"], button, input[type="submit"], input[type="button"]'));for(var i=0;i<cands.length;i++){var db=cands[i];if(db._rcFlushBound)continue;if(db.closest&&db.closest('#rcModernDeviceSelector, .capability, .rc-config-section-card'))continue;
var bTxt=String(db.value||db.textContent||'').split('\\n').join(' ').trim().toLowerCase();var isActionBtn=(db.id==='Done')||((db.getAttribute('name')||'').indexOf('_action')!==-1)||bTxt==='done'||bTxt==='next'||bTxt==='save';if(!isActionBtn)continue;db._rcFlushBound=true;db.addEventListener('click',function(){flushAllCapabilitiesToForm();},true);}}function inspectCapabilityCell(cat){var cached=cachedCapDevices[cat.input];if(!cached){return{mode:'loading',devices:[],onAfterBatch:function(){}};}if(cached.status==='empty'||!Array.isArray(cached.devices)||cached.devices.length===0){return{mode:'empty',devices:[],onAfterBatch:function(){}
};}var boundDevices=cached.devices.map(function(devModel){return{id:devModel.id,name:devModel.name,isSelected:function(){return Boolean(devModel.selected);},setSelected:function(nextVal,silent){devModel.selected=Boolean(nextVal);if(!silent)syncCapabilityToHubitatInput(cat.input);}};});return{mode:'inline',devices:boundDevices,onAfterBatch:function(){syncCapabilityToHubitatInput(cat.input);}};}
"""
}

String getConfigPageDevicePickerRenderJs() {
  return """
function ensureModernPickerShell(mountEl){var existingRoot=byId('rcDevicePickerRoot');if(existingRoot&&pickerUiApi)return pickerUiApi;mountEl.innerHTML='';var root=mkEl('div'),toolbar=mkEl('div','rc-device-picker-toolbar'),summaryDiv=mkEl('div','rc-device-picker-summary'),actionsDiv=mkEl('div','rc-device-picker-toolbar-actions');root.id='rcDevicePickerRoot';toolbar.style.display='none';
var activeKindFilter='all',kindDropdown=window.createPrimeSingleSelectDropdown({options:[['all','All'],['numeric','Numeric'],['binary','Binary']],value:'all',ariaLabel:'Filter sensor type',onChange:function(v){var nk=String(v||'all');if(nk===activeKindFilter)return;activeKindFilter=nk;applyGlobalFilter();}});
var roomMultiSelect=window.createPrimeMultiSelectDropdown({allLabel:'All Rooms',emptyLabel:'0 Rooms',unitPlural:'Rooms',ariaLabel:'Filter by room',onChange:applyGlobalFilter});
var activeSortOrder='type',sortDropdown=window.createPrimeSingleSelectDropdown({options:[['type','Sort by Type'],['name','Sort by Name'],['room','Sort by Room']],value:'type',ariaLabel:'Sort order',onChange:function(v){var ns=String(v||'type');if(ns===activeSortOrder)return;activeSortOrder=ns;rebuildPickerView();applyGlobalFilter();}});
var searchWrap=mkEl('div','rc-device-search-wrap'),globalInput=mkEl('input','p-inputtext p-component border-round-3xl rc-device-search-input'),globalClearBtn=mkEl('button','rc-device-search-clear');searchWrap.innerHTML='<i class="fa-regular fa-magnifying-glass rc-search-icon" aria-hidden="true"></i>';globalInput.type='text';globalInput.placeholder='Filter by type, name, or room...';globalInput.setAttribute('aria-label','Filter by type, name, or room');globalClearBtn.type='button';globalClearBtn.title='Clear filter';globalClearBtn.setAttribute('aria-label','Clear filter');globalClearBtn.innerHTML='<i class="fa-regular fa-xmark"></i>';searchWrap.appendChild(globalInput);searchWrap.appendChild(globalClearBtn);
var btnCls='p-button p-component reliability-action-button p-button-rounded rc-device-mini-btn white-space-nowrap',globalSelAllBtn=mkEl('button',btnCls),globalClrBtn=mkEl('button',btnCls),toggleAllAccBtn=mkEl('button',btnCls),toggleAllAccLabel=mkEl('span','p-button-label');globalSelAllBtn.type=globalClrBtn.type=toggleAllAccBtn.type='button';globalSelAllBtn.innerHTML='<span class="p-button-label">Select All</span>';globalClrBtn.innerHTML='<span class="p-button-label">Clear</span>';toggleAllAccLabel.textContent='Expand All';toggleAllAccBtn.appendChild(toggleAllAccLabel);
[kindDropdown.el,roomMultiSelect.el,sortDropdown.el,searchWrap,globalSelAllBtn,globalClrBtn,toggleAllAccBtn].forEach(function(n){actionsDiv.appendChild(n);});toolbar.appendChild(summaryDiv);toolbar.appendChild(actionsDiv);root.appendChild(toolbar);
var catListEl=mkEl('div','rc-device-cat-list'),globalNoMatchEl=mkEl('div','rc-device-no-match'),probingBox=mkEl('div','rc-device-probing-box'),spinnerEl=mkEl('span','hubitat-progress-spinner'),probingTextEl=mkEl('div','rc-probing-text'),probeDoneEl=mkEl('div','rc-device-probe-done');catListEl.style.display=globalNoMatchEl.style.display=probeDoneEl.style.display='none';globalNoMatchEl.textContent='No device types or devices match your filter.';spinnerEl.setAttribute('role','status');spinnerEl.setAttribute('aria-label','Probing devices');probingTextEl.textContent='Please wait, probing hub for compatible devices...';probingBox.appendChild(probingTextEl);probingBox.appendChild(spinnerEl);[catListEl,globalNoMatchEl,probingBox,probeDoneEl].forEach(function(n){root.appendChild(n);});mountEl.appendChild(root);
var allStreams=[],addedCapInputs={},manualOpenByGroupKey={},groupControllers=[],allItemViews=[],supportedNamesList=deviceCatalog.map(function(c){return String(c.shortLabel||c.title||'').trim();}).join(', ');
function refreshRoomFilterOptions(){var rs={};for(var i=0;i<allStreams.length;i++)rs[resolveDeviceRoomLabel(allStreams[i].id)]=true;roomMultiSelect.setOptions(Object.keys(rs));}
function flushAffectedInputs(m){var ks=Object.keys(m);for(var i=0;i<ks.length;i++)syncCapabilityToHubitatInput(ks[i]);}
function cmpStream(a,b){var c=natCmp(a.name,b.name);return c!==0?c:natCmp(a.shortLabel,b.shortLabel);}
function createTileView(st,showTypeBadge,onToggleExtra){var isSel=Boolean(st.dev.isSelected()),tile=mkEl('div','rc-device-dev-tile'),leftWrap=mkEl('div','rc-picker-item-left'),sw=mkEl('div','p-inputswitch p-component p-inputswitch-fixed-width'+(isSel?' p-highlight':'')),cb=mkEl('input','p-inputswitch-input'),slider=mkEl('span','p-inputswitch-slider'),iconEl=mkEl('i','fa-regular '+(st.icon||'fa-chart-line')+' text-600 fa-fw flex-shrink-0'),nameSpan=mkEl('span','rc-device-dev-name'),metaWrap=mkEl('div','rc-device-dev-meta'),lbl=st.name+' ('+st.shortLabel+')';tile.title=lbl;sw.setAttribute('data-pc-name','inputswitch');sw.setAttribute('data-pc-section','root');sw.setAttribute('data-p-highlight',isSel?'true':'false');sw.setAttribute('data-p-disabled','false');sw.style.position='relative';cb.type='checkbox';cb.setAttribute('role','switch');cb.setAttribute('aria-label',lbl);cb.setAttribute('aria-checked',isSel?'true':'false');cb.setAttribute('data-pc-section','input');cb.checked=isSel;slider.setAttribute('data-pc-section','slider');iconEl.setAttribute('aria-hidden','true');sw.appendChild(cb);sw.appendChild(slider);nameSpan.textContent=st.name;leftWrap.appendChild(sw);leftWrap.appendChild(iconEl);leftWrap.appendChild(nameSpan);if(showTypeBadge){var tp=mkEl('span','rc-meta-pill rc-meta-type');tp.title='Type: '+st.shortLabel;tp.innerHTML='<span>'+escapeHtml(st.shortLabel)+'</span>';metaWrap.appendChild(tp);}var roomPill=mkEl('span'),syncRoomBadge=function(){var rl=resolveDeviceRoomLabel(st.id);roomPill.className='rc-meta-pill rc-meta-room'+(rl==='No Room'?' is-unassigned':'');roomPill.title='Room: '+rl;roomPill.textContent=rl;};syncRoomBadge();metaWrap.appendChild(roomPill);tile.appendChild(leftWrap);tile.appendChild(metaWrap);var iv={stream:st,tile:tile,sw:sw,cb:cb,visible:true,syncVisual:function(){var s=Boolean(st.dev.isSelected());cb.checked=s;cb.setAttribute('aria-checked',s?'true':'false');sw.classList.toggle('p-highlight',s);sw.setAttribute('data-p-highlight',s?'true':'false');},syncRoom:syncRoomBadge};function setSel(nx){st.dev.setSelected(Boolean(nx),false);iv.syncVisual();if(onToggleExtra)onToggleExtra();updateTopSummaryAndExpandBtn();}cb.addEventListener('change',function(e){e.stopPropagation();setSel(Boolean(cb.checked));});tile.addEventListener('click',function(e){if(e.target===cb)return;e.preventDefault();e.stopPropagation();setSel(!st.dev.isSelected());});allItemViews.push(iv);return iv;}
function buildAccordionGroup(gKey,titleText,iconCls,streams,showTypeBadge){var detailsEl=mkEl('details','rc-device-cat-card'),manualOpen=Boolean(manualOpenByGroupKey[gKey]),summaryEl=mkEl('summary','rc-device-cat-summary'),leftDiv=mkEl('div','rc-device-cat-left'),titlesWrap=mkEl('div','rc-device-cat-titles'),titleSpan=mkEl('span','rc-device-cat-title'),rightDiv=mkEl('div','rc-device-cat-right'),badgeSpan=mkEl('span','rc-meta-pill rc-device-badge-zero'),chevronSpan=mkEl('span','rc-device-cat-chevron'),bodyDiv=mkEl('div','rc-device-cat-body'),controlsRow=mkEl('div','rc-device-cat-controls'),btnsWrap=mkEl('div','rc-device-cat-btns'),selAllBtn=mkEl('button',btnCls),clrAllBtn=mkEl('button',btnCls),gridDiv=mkEl('div','rc-device-dev-grid'),catNoMatchDiv=mkEl('div','rc-device-no-match');detailsEl.open=manualOpen;leftDiv.innerHTML='<i class="fa-regular '+escapeHtml(iconCls||'fa-chart-line')+' text-600 fa-fw flex-shrink-0" aria-hidden="true"></i>';titleSpan.textContent=titleText;titlesWrap.appendChild(titleSpan);leftDiv.appendChild(titlesWrap);chevronSpan.innerHTML='<i class="fa-regular fa-chevron-down"></i>';rightDiv.appendChild(badgeSpan);rightDiv.appendChild(chevronSpan);summaryEl.appendChild(leftDiv);summaryEl.appendChild(rightDiv);detailsEl.appendChild(summaryEl);selAllBtn.type=clrAllBtn.type='button';selAllBtn.innerHTML='<span class="p-button-label">Select All</span>';clrAllBtn.innerHTML='<span class="p-button-label">Clear</span>';btnsWrap.appendChild(selAllBtn);btnsWrap.appendChild(clrAllBtn);controlsRow.appendChild(btnsWrap);bodyDiv.appendChild(controlsRow);bodyDiv.appendChild(gridDiv);catNoMatchDiv.style.display='none';catNoMatchDiv.textContent='No matching devices in '+titleText+'.';bodyDiv.appendChild(catNoMatchDiv);detailsEl.appendChild(bodyDiv);catListEl.appendChild(detailsEl);var itemViews=[];function refreshHeader(){var selCount=0,visCnt=0,visSel=0;for(var i=0;i<itemViews.length;i++){var iv=itemViews[i],isS=iv.stream.dev.isSelected();if(isS)selCount++;if(iv.visible){visCnt++;if(isS)visSel++;}}badgeSpan.textContent=selCount+' / '+streams.length+' selected';badgeSpan.className='rc-meta-pill '+(selCount>0?'rc-meta-type':'rc-device-badge-zero');var allVis=(visCnt===0||visSel===visCnt),noClr=(visSel===0&&selCount===0);selAllBtn.disabled=allVis;selAllBtn.classList.toggle('p-disabled',allVis);clrAllBtn.disabled=noClr;clrAllBtn.classList.toggle('p-disabled',noClr);catNoMatchDiv.style.display=(visCnt===0)?'block':'none';gridDiv.style.display=(visCnt===0)?'none':'';}for(var si=0;si<streams.length;si++){var ivc=createTileView(streams[si],showTypeBadge,refreshHeader);itemViews.push(ivc);gridDiv.appendChild(ivc.tile);}selAllBtn.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();var t={};for(var i=0;i<itemViews.length;i++){var iv=itemViews[i];if(iv.visible&&!iv.stream.dev.isSelected()){iv.stream.dev.setSelected(true,true);iv.syncVisual();t[iv.stream.input]=true;}}if(Object.keys(t).length>0){flushAffectedInputs(t);refreshHeader();updateTopSummaryAndExpandBtn();}});clrAllBtn.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();var hf=isAnyFilterActive(),t={};for(var i=0;i<itemViews.length;i++){var iv=itemViews[i];if((!hf||iv.visible)&&iv.stream.dev.isSelected()){iv.stream.dev.setSelected(false,true);iv.syncVisual();t[iv.stream.input]=true;}}if(Object.keys(t).length>0){flushAffectedInputs(t);refreshHeader();updateTopSummaryAndExpandBtn();}});detailsEl.addEventListener('toggle',function(){if(!String(globalInput.value||'').trim()){manualOpen=detailsEl.open;manualOpenByGroupKey[gKey]=manualOpen;}updateTopSummaryAndExpandBtn();});refreshHeader();groupControllers.push({groupKey:gKey,rootEl:detailsEl,detailsEl:detailsEl,itemViews:itemViews,refreshHeader:refreshHeader,getManualOpen:function(){return manualOpen;},setManualOpen:function(v){manualOpen=Boolean(v);manualOpenByGroupKey[gKey]=manualOpen;detailsEl.open=manualOpen;}});}
function rebuildPickerView(){catListEl.innerHTML='';groupControllers=[];allItemViews=[];if(allStreams.length===0)return;if(activeSortOrder==='name'){var sn=allStreams.slice().sort(cmpStream),fg=mkEl('div','rc-device-dev-grid');for(var ni=0;ni<sn.length;ni++)fg.appendChild(createTileView(sn[ni],true,null).tile);catListEl.appendChild(fg);return;}if(activeSortOrder==='room'){var byRoom={};for(var ri=0;ri<allStreams.length;ri++){var st=allStreams[ri],rName=resolveDeviceRoomLabel(st.id);(byRoom[rName]||(byRoom[rName]=[])).push(st);}Object.keys(byRoom).sort(natCmp).forEach(function(rn){buildAccordionGroup('room:'+rn,rn,rn==='No Room'?'fa-circle-minus':'fa-location-dot',byRoom[rn].sort(cmpStream),true);});return;}var byInput={};for(var ti=0;ti<allStreams.length;ti++){var ts=allStreams[ti];(byInput[ts.input]||(byInput[ts.input]=[])).push(ts);}for(var ci=0;ci<deviceCatalog.length;ci++){var cat=deviceCatalog[ci],cList=byInput[cat.input];if(!cList||cList.length===0)continue;cList.sort(function(a,b){return natCmp(a.name,b.name);});buildAccordionGroup('type:'+cat.input,cat.title,cat.icon||'fa-chart-line',cList,false);}}
function isAnyFilterActive(){return Boolean(String(globalInput.value||'').trim()||activeKindFilter!=='all'||!roomMultiSelect.isAllSelected());}
function doesStreamMatch(st,q){if(!((activeKindFilter==='all')||(activeKindFilter==='binary'&&st.binary)||(activeKindFilter==='numeric'&&!st.binary)))return false;var rl=resolveDeviceRoomLabel(st.id);if(!roomMultiSelect.isAllowed(rl))return false;return!q||(st.typeLower.indexOf(q)!==-1)||(st.nameLower.indexOf(q)!==-1)||(rl.toLowerCase().indexOf(q)!==-1);}
function updateTopSummaryAndExpandBtn(){var streamCount=0,uniqueDevIds={},visItemCnt=0,visSelCnt=0;for(var i=0;i<allItemViews.length;i++){var iv=allItemViews[i],isS=iv.stream.dev.isSelected();if(isS){streamCount++;uniqueDevIds[iv.stream.id]=true;}if(iv.visible){visItemCnt++;if(isS)visSelCnt++;}}var devCount=Object.keys(uniqueDevIds).length,iconCls=streamCount>0?'fa-regular fa-circle-check text-green-500':'fa-regular fa-circle-info text-600',nextSumHtml='<i class="'+iconCls+'" aria-hidden="true"></i><span><strong>'+streamCount+'</strong> attribute stream'+(streamCount===1?'':'s')+' selected across <strong>'+devCount+'</strong> device'+(devCount===1?'':'s')+'</span>';if(summaryDiv._lastHtml!==nextSumHtml){summaryDiv._lastHtml=nextSumHtml;summaryDiv.innerHTML=nextSumHtml;}toolbar.style.display=allStreams.length>0?'flex':'none';if(activeSortOrder==='name'){catListEl.style.display=visItemCnt>0?'flex':'none';toggleAllAccBtn.style.display='none';}else{var visCats=groupControllers.filter(function(c){return c.rootEl.style.display!=='none';}),openCount=0;visCats.forEach(function(c){if(c.detailsEl&&c.detailsEl.open)openCount++;});catListEl.style.display=visCats.length>0?'flex':'none';toggleAllAccBtn.style.display=visCats.length>0?'':'none';toggleAllAccLabel.textContent=(visCats.length>0&&openCount===visCats.length)?'Collapse All':'Expand All';}var allVis=(visItemCnt===0||visSelCnt===visItemCnt),noneVis=(visSelCnt===0);globalSelAllBtn.disabled=allVis;globalSelAllBtn.classList.toggle('p-disabled',allVis);globalClrBtn.disabled=noneVis;globalClrBtn.classList.toggle('p-disabled',noneVis);}
function applyGlobalFilter(){var q=String(globalInput.value||'').trim().toLowerCase(),anyShown=false;globalClearBtn.style.display=q?'inline-flex':'none';if(activeSortOrder==='name'){for(var i=0;i<allItemViews.length;i++){var iv=allItemViews[i],m=doesStreamMatch(iv.stream,q);iv.visible=m;iv.tile.style.display=m?'':'none';if(m)anyShown=true;}}else{for(var gi=0;gi<groupControllers.length;gi++){var ctrl=groupControllers[gi],gVis=0;for(var ii=0;ii<ctrl.itemViews.length;ii++){var giv=ctrl.itemViews[ii],gm=doesStreamMatch(giv.stream,q);giv.visible=gm;giv.tile.style.display=gm?'':'none';if(gm)gVis++;}if(gVis>0){ctrl.rootEl.style.display='';ctrl.detailsEl.open=q?true:ctrl.getManualOpen();anyShown=true;}else ctrl.rootEl.style.display='none';ctrl.refreshHeader();}}globalNoMatchEl.style.display=(allStreams.length>0&&!anyShown)?'block':'none';updateTopSummaryAndExpandBtn();}
function updateStatusBanners(){var hasAny=allStreams.length>0;if(!probeComplete){probeDoneEl.style.display='none';probingBox.style.display='flex';if(hasAny){probingBox.classList.add('is-compact');if(probingBox.firstChild!==spinnerEl)probingBox.insertBefore(spinnerEl,probingTextEl);}else{probingBox.classList.remove('is-compact');if(probingBox.firstChild!==probingTextEl)probingBox.insertBefore(probingTextEl,spinnerEl);}probingTextEl.textContent=currentProbingPhaseText||(currentProbingLabel?('Probing devices — checking '+currentProbingLabel+' ('+currentProbingStep+' of '+deviceCatalog.length+')...'):'Please wait, probing hub for compatible devices...');}else{probingBox.style.display='none';probeDoneEl.style.display='block';probeDoneEl.classList.toggle('is-standalone',!hasAny);var mainMsg='All supported numeric & binary capabilities have been probed — '+(hasAny?'no additional device types were found.':'no compatible devices were found on this hub.'),iconHtml=hasAny?'<i class="fa-regular fa-circle-check text-green-500" aria-hidden="true"></i>':'<i class="fa-regular fa-circle-info" aria-hidden="true"></i>',exclNote=filteredUnsupportedCount>0?('<div style="margin-top:0.15rem;">Automatically hidden: <strong>'+filteredUnsupportedCount+'</strong> capability entr'+(filteredUnsupportedCount===1?'y':'ies')+' declared by drivers without actual attribute data on the device.</div>'):'',nextDoneHtml='<div class="rc-device-probe-done-title">'+iconHtml+'<span>'+escapeHtml(mainMsg)+'</span></div>'+exclNote+'<div>Supported attributes: '+escapeHtml(supportedNamesList)+'.</div>';if(probeDoneEl._lastHtml!==nextDoneHtml){probeDoneEl._lastHtml=nextDoneHtml;probeDoneEl.innerHTML=nextDoneHtml;}}}
globalInput.addEventListener('input',applyGlobalFilter);globalClearBtn.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();globalInput.value='';applyGlobalFilter();globalInput.focus();});globalSelAllBtn.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();var t={};for(var i=0;i<allItemViews.length;i++){var iv=allItemViews[i];if(iv.visible&&!iv.stream.dev.isSelected()){iv.stream.dev.setSelected(true,true);iv.syncVisual();t[iv.stream.input]=true;}}if(Object.keys(t).length>0){flushAffectedInputs(t);groupControllers.forEach(function(c){c.refreshHeader();});updateTopSummaryAndExpandBtn();}});globalClrBtn.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();var t={};for(var i=0;i<allItemViews.length;i++){var iv=allItemViews[i];if(iv.visible&&iv.stream.dev.isSelected()){iv.stream.dev.setSelected(false,true);iv.syncVisual();t[iv.stream.input]=true;}}if(Object.keys(t).length>0){flushAffectedInputs(t);groupControllers.forEach(function(c){c.refreshHeader();});updateTopSummaryAndExpandBtn();}});toggleAllAccBtn.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();var avail=groupControllers.filter(function(c){return c.rootEl.style.display!=='none';}),nx=!(avail.length>0&&avail.every(function(c){return c.detailsEl.open;}));avail.forEach(function(c){c.setManualOpen(nx);});updateTopSummaryAndExpandBtn();});
pickerUiApi={syncState:function(){var addedNew=false;deviceCatalog.forEach(function(cat){var info=inspectCapabilityCell(cat);if(info.mode==='inline'&&info.devices.length>0&&!addedCapInputs[cat.input]){addedCapInputs[cat.input]=true;var sl=cat.shortLabel||cat.title;info.devices.forEach(function(de){allStreams.push({key:cat.input+'::'+de.id,input:cat.input,title:cat.title,shortLabel:sl,icon:cat.icon||'fa-chart-line',binary:Boolean(cat.binary),dev:de,id:de.id,name:de.name,nameLower:de.name.toLowerCase(),typeLower:(String(cat.title||'')+' '+String(sl||'')).toLowerCase(),onAfterBatch:info.onAfterBatch});});addedNew=true;}});if(addedNew){refreshRoomFilterOptions();rebuildPickerView();applyGlobalFilter();}else updateTopSummaryAndExpandBtn();updateStatusBanners();},onRoomsUpdated:function(){if(allStreams.length===0)return;refreshRoomFilterOptions();if(activeSortOrder==='room')rebuildPickerView();else for(var i=0;i<allItemViews.length;i++)allItemViews[i].syncRoom();applyGlobalFilter();}};return pickerUiApi;}function syncModernDevicePicker(){var hostEl=byId('rcModernDeviceSelector');if(!hostEl||!Array.isArray(deviceCatalog))return;var mountEl=byId('rcDevicePickerMount');if(!mountEl){mountEl=mkEl('div');mountEl.id='rcDevicePickerMount';hostEl.appendChild(mountEl);}bindDoneFlushGuard();ensureModernPickerShell(mountEl).syncState();if(!probeComplete&&!preloadQueueRunning)setTimeout(startHubitatCapabilityPreload,30);}
"""
}

String getConfigPageBootstrapInitJs() {
  return """
function syncConfigTheme(){try{var checkEl=function(el){if(!el)return null;var ht=el.getAttribute('data-hubitat-theme');if(ht==='dark'||ht==='light')return ht;var cls=(el.className&&typeof el.className==='string')?el.className.toLowerCase():'';if(cls.indexOf('dark')!==-1||el.getAttribute('data-bs-theme')==='dark')return 'dark';return null;};var resolved=checkEl(document.documentElement)||checkEl(document.body);if(!resolved){try{if(window.parent&&window.parent!==window&&window.parent.document){resolved=checkEl(window.parent.document.documentElement)||checkEl(window.parent.document.body);
}}catch(eP){}}if(!resolved){var darkLinks=document.querySelectorAll('link[rel="stylesheet"][href*="dark"], style[id*="dark"]');if(darkLinks&&darkLinks.length>0)resolved='dark';}if(!resolved&&window.localStorage){var lsKeys=['darkMode','theme','he_theme','hubitat_theme','uiMode','colorScheme'];for(var k=0;k<lsKeys.length;k++){var v=String(localStorage.getItem(lsKeys[k])||'').toLowerCase();if(v==='true'||v==='dark'||v.indexOf('dark')!==-1){resolved='dark';break;}if(v==='false'||v==='light'){resolved='light';break;}}}resolved=resolved||'light';if(document.documentElement.getAttribute('data-theme')!==resolved){document.documentElement.setAttribute('data-theme',resolved);
}}catch(eTh){}}function applyBootstrapStyling(){if(isMutating)return;isMutating=true;try{syncConfigTheme();var headerCard=document.querySelector('.rc-header-card');if(headerCard){var hdrCell=headerCard.closest('.mdl-cell');if(hdrCell){hdrCell.classList.add('native-config-hidden');hdrCell.style.setProperty('display','none','important');}var parentMdlCard=headerCard.closest('.mdl-card');if(parentMdlCard&&!parentMdlCard.classList.contains('rc-header-section-wrapper')){parentMdlCard.classList.add('rc-header-section-wrapper');}}var SECTION_TITLES={'collection and retention':true,'collection & retention':true,'sensors to collect':true,'devices & sensors to collect':true,'devices and sensors to collect':true,'graph views':true,'security & oauth token':true,'logging':true}
;var isFooterActionNode=function(node){if(!node)return false;if(node.id==='Done'||node.id==='removeApp')return true;return Boolean(node.querySelector&&node.querySelector('#Done, #removeApp, button[id*="Done"], input[id*="Done"], button[name*="_action"], input[name*="_action"]'));};var rawHeadings=document.querySelectorAll('h2, h3, h4, h5, legend, .section-title, .mdl-card__title-text, .collapse-title, .panel-title');var candHeadings=[];rawHeadings.forEach(function(h){if(h.closest('.rc-header-card, #rcModernDeviceSelector, .capability'))return;var txt=String(h.textContent||'').replace(/\\s+/g,' ').trim().toLowerCase();
if(SECTION_TITLES[txt]){if(candHeadings.indexOf(h)===-1)candHeadings.push(h);}});var secHeadings=candHeadings.filter(function(h){return!candHeadings.some(function(other){return other!==h&&other.contains(h);});});secHeadings.forEach(function(h){var existingCard=h.closest('.rc-config-section-card');if(existingCard){var trail=existingCard.nextElementSibling;while(trail){var nextTrail=trail.nextElementSibling;if(trail.classList&&trail.classList.contains('rc-config-section-card'))break;var hasOtherSec=secHeadings.some(function(sh){return sh!==h&&(trail===sh||trail.contains(sh));
});if(hasOtherSec||isFooterActionNode(trail))break;existingCard.appendChild(trail);trail=nextTrail;}return;}var cur=h.parentElement;var highestSingleHeadingEl=h;while(cur&&cur!==document.body&&cur.tagName!=='FORM'&&cur.tagName!=='MAIN'){if(cur.querySelector('.rc-header-card')||isFooterActionNode(cur))break;var hCount=0;for(var idx=0;idx<secHeadings.length;idx++){if(cur.contains(secHeadings[idx]))hCount++;}if(hCount>1)break;highestSingleHeadingEl=cur;cur=cur.parentElement;}if(highestSingleHeadingEl&&highestSingleHeadingEl.parentElement){var sibCheck=highestSingleHeadingEl.nextElementSibling;
var hasSectionSiblings=false;while(sibCheck){if(sibCheck.classList&&sibCheck.classList.contains('rc-config-section-card'))break;var hitsNextSec=secHeadings.some(function(sh){return sh!==h&&(sibCheck===sh||sibCheck.contains(sh));});if(hitsNextSec||isFooterActionNode(sibCheck))break;hasSectionSiblings=true;break;}if(!hasSectionSiblings&&highestSingleHeadingEl!==h){highestSingleHeadingEl.classList.add('rc-config-section-card','p-card','p-component','border-1','surface-border','border-round-lg','shadow-none','mb-3');}else{var sharedParent=highestSingleHeadingEl.parentElement;
var cardWrap=document.createElement('div');cardWrap.className='rc-config-section-card p-card p-component border-1 surface-border border-round-lg shadow-none mb-3';sharedParent.insertBefore(cardWrap,highestSingleHeadingEl);var nextNode=highestSingleHeadingEl;while(nextNode){var afterNode=nextNode.nextElementSibling;if(nextNode!==highestSingleHeadingEl){if(nextNode.classList&&nextNode.classList.contains('rc-config-section-card'))break;var hasNextHeading=secHeadings.some(function(sh){return sh!==h&&(nextNode===sh||nextNode.contains(sh));});if(hasNextHeading||isFooterActionNode(nextNode))break;
}cardWrap.appendChild(nextNode);nextNode=afterNode;}}}});syncModernDevicePicker();document.querySelectorAll('.rc-config-section-card input[type="text"]:not(.p-inputtext), .rc-config-section-card input[type="number"]:not(.p-inputtext), .rc-config-section-card input[type="password"]:not(.p-inputtext), .rc-config-section-card .mdl-textfield__input:not(.p-inputtext)').forEach(function(el){if(el.closest('.capability, #rcModernDeviceSelector, .SumoSelect, .p-multiselect, .p-dropdown, .optWrapper, [role="dialog"]'))return;el.classList.remove('form-control-sm','mdl-textfield__input','form-control');
el.classList.add('p-inputtext','p-component','w-full','border-round-3xl');el.setAttribute('data-pc-name','inputtext');el.setAttribute('data-pc-section','root');if(el.value&&el.value.trim()!=='')el.classList.add('p-filled');var wrapper=el.closest('.mdl-textfield, .form-group, .mdl-cell');if(wrapper){wrapper.classList.remove('mdl-textfield','mdl-js-textfield','mdl-textfield--floating-label','is-upgraded','is-dirty');var lbl=wrapper.querySelector('label:not(.mdl-switch):not(.rc-pv-switch-label)');if(lbl&&!lbl.closest('.capability, #rcModernDeviceSelector, .SumoSelect, .p-multiselect')){lbl.classList.remove('mdl-textfield__label');
lbl.classList.add('font-bold','pl-2','mb-1','flex','align-items-center');}}});if(window.initHubitatPrimeSwitches){window.initHubitatPrimeSwitches(document);}if(window.initHubitatPrimeDropdowns){window.initHubitatPrimeDropdowns(document);}var nativeRegenBtn=null;document.querySelectorAll('.rc-config-section-card button, .rc-config-section-card input[type="button"], .rc-config-section-card input[type="submit"]').forEach(function(btn){if(btn.id==='proxyRegenerateOAuthBtn'||btn.closest('.capability, #rcModernDeviceSelector'))return;var bTxt=((btn.getAttribute('name')||'')+' '+(btn.getAttribute('value')||'')+' '+(btn.innerText||btn.textContent||'')).toLowerCase();
if(bTxt.indexOf('regeneratetokenbtn')!==-1||bTxt.indexOf('regenerate oauth token')!==-1){nativeRegenBtn=btn;var cell=btn.closest('.mdl-cell');if(cell&&!cell.querySelector('#proxyRegenerateOAuthBtn')){cell.classList.add('native-config-hidden');cell.style.setProperty('display','none','important');}else{btn.classList.add('native-config-hidden');btn.style.setProperty('display','none','important');}}});var proxyRegenBtn=document.getElementById('proxyRegenerateOAuthBtn');if(proxyRegenBtn&&!proxyRegenBtn._hasRegenListener){proxyRegenBtn._hasRegenListener=true;
proxyRegenBtn.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();if(nativeRegenBtn){nativeRegenBtn.click();}});}}finally{Promise.resolve().then(function(){if(configDomObserver)configDomObserver.takeRecords();isMutating=false;});}}if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',applyBootstrapStyling);}else{applyBootstrapStyling();}window.addEventListener('load',function(){applyBootstrapStyling();setTimeout(startHubitatCapabilityPreload,40);});setTimeout(applyBootstrapStyling,50);setTimeout(applyBootstrapStyling,200);setTimeout(applyBootstrapStyling,600);if(window.MutationObserver){var rafPending=false;
configDomObserver=new MutationObserver(function(mutations){if(!byId('rcModernDeviceSelector')&&!document.querySelector('.rc-header-card')){configDomObserver.disconnect();return;}if(isMutating||rafPending)return;var hasExternalMutation=false;for(var mi=0;mi<mutations.length;mi++){var t=mutations[mi].target,el=(t&&t.nodeType===1)?t:(t?t.parentElement:null);if(!el||!el.closest||!el.closest('#rcModernDeviceSelector, .p-dropdown-panel, .rc-pv-ms-panel')){hasExternalMutation=true;break;}}if(!hasExternalMutation)return;rafPending=true;requestAnimationFrame(function(){rafPending=false;applyBootstrapStyling();});});configDomObserver.observe(document.body,{childList:true,subtree:true});}
"""
}

String renderInlineRetentionValidation() {
  return getCachedStaticString("inlineRetentionValidation") {
    """<script>(function(){function s(){var inp=document.querySelector('input[name="settings[retentionDays]"],input[name="retentionDays"]');if(!inp)return;var f=inp.closest('form')||document.querySelector('form');if(f)f.setAttribute('novalidate','true');inp.addEventListener('invalid',function(e){e.preventDefault();});function v(){var raw=inp.value.trim(),n=Number(raw),bad=raw===''||isNaN(n)||!Number.isInteger(n)||n<1||n>3650;inp.classList.toggle('p-invalid',bad);document.querySelectorAll('input[name*="action"],button[name*="action"],input[type="submit"],button[type="submit"],.mdl-button--primary,#Done').forEach(function(b){b.disabled=bad;if(bad)b.setAttribute('disabled','disabled');else b.removeAttribute('disabled');b.classList.toggle('p-disabled',bad);});}['input','keyup','change','paste','blur'].forEach(function(ev){inp.addEventListener(ev,v);});v();}if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',s);else s();})();</script>"""
  }
}

Boolean isAppDisabled() {
  return (settings?.enableCollection == false) || (app.hasProperty("disabled") && app.disabled == true)
}

void installed() {
  debugLog("installed() called.")
  state.installCommitted = true
  if (!state.accessToken) {
    try {
      createAccessToken()
    } catch (Exception ignored) {}
  }
  ensureInitialInstallDefaults()
  initialize()
}

void updated() {
  debugLog("updated() called.")
  state.installCommitted = true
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

Number compactMetricNumOrNull(def rawVal, int decimals = 2) {
  Double parsed = parseNumericDeviceValue(rawVal)
  if (parsed == null) return null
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
    TimeZone tz = location.timeZone ?: TimeZone.getDefault()
    String tsLabel = new Date(nowTime).format("MM/dd HH:mm", tz)
    Map updated = new LinkedHashMap((Map) cachedLatest.data)
    updated[key] = compactVal
    updated.lastRead = tsLabel
    MEMORY_CACHE.put("latestMetrics", [time: nowTime, data: updated])
  }
}

void handleSystemStart(evt) {
  debugLog("Hub restart detected; scheduling nightlyGzipCleanup in 30s.")
  runIn(30, "nightlyGzipCleanup")
}

Boolean writeHubFileDirect(String fileName, byte[] fileBytes, Boolean quiet = false) {
  if (!isSafeFilename(fileName)) {
    errorLog("Security reject: writeHubFileDirect invalid filename '${fileName}'")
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
    } else if (state.cachedHubFiles instanceof List) {
      List<String> sList = new ArrayList<String>((List<String>) state.cachedHubFiles)
      if (!sList.contains(fileName)) {
        sList << fileName
        state.cachedHubFiles = sList
      }
    }
    if (!quiet) {
      debugLog("writeHubFileDirect: Wrote ${fileName} (${fileBytes?.length ?: 0} bytes)")
    }
    return true
  } catch (Exception e) {
    errorLog("writeHubFileDirect failed for ${fileName}: ${e.message}")
    return false
  }
}

Boolean writeHubFileDirect(String fileName, String fileContent) {
  try {
    return writeHubFileDirect(fileName, fileContent.getBytes("UTF-8"), false)
  } catch (Exception e) {
    errorLog("writeHubFileDirect string failed for ${fileName}: ${e.message}")
    return false
  }
}

Boolean appendHubFileDirect(String fileName, byte[] newEntryBytes) {
  if (!isSafeFilename(fileName)) {
    errorLog("Security reject: appendHubFileDirect invalid filename '${fileName}'")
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
    Boolean res = writeHubFileDirect(fileName, combinedBytes, true)
    debugLog("Flushed ${newEntryBytes.length}B to ${fileName} (total ${combinedBytes.length}B, ok: ${res})")
    return res
  } catch (Exception e) {
    errorLog("appendHubFileDirect failed for ${fileName}: ${e.message}")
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
    String todayRaw = "rc_device_metrics_${new Date(now()).format('yyyy-MM-dd', tz)}.json"
    List<String> buf = WRITE_BUFFER.get(todayRaw)
    if (buf != null && !buf.isEmpty()) {
      synchronized (buf) {
        return new ArrayList<String>(buf)
      }
    }
  } catch (Exception ignored) {}
  return []
}

void deleteHubFileDirect(String fileName, Boolean ignoreMissing = false) {
  if (!isSafeFilename(fileName)) {
    errorLog("Security reject: deleteHubFileDirect invalid filename '${fileName}'")
    return
  }
  try {
    WRITE_BUFFER.remove(fileName)
    Map cachedDay = MEMORY_CACHE.get("activeDayFileBytes")
    if (cachedDay != null && cachedDay.fileName == fileName) {
      MEMORY_CACHE.remove("activeDayFileBytes")
    }
    Map cachedFiles = MEMORY_CACHE.get("hubFileNames")
    if (ignoreMissing && cachedFiles?.data instanceof List && !((List) cachedFiles.data).contains(fileName)) {
      return
    }
    deleteHubFile(fileName)
    java.util.regex.Matcher mDel = (fileName =~ METRIC_FILE_PATTERN)
    if (mDel.matches()) {
      evictHistoricalDayCache(mDel.group(1))
    }
    if (cachedFiles?.data instanceof List) {
      List<String> list = new ArrayList<String>((List<String>) cachedFiles.data)
      if (list.remove(fileName)) {
        MEMORY_CACHE.put("hubFileNames", [time: cachedFiles.time ?: now(), data: list])
        state.cachedHubFiles = list
      }
    }
    debugLog("deleteHubFileDirect: Deleted ${fileName}")
  } catch (Exception e) {
    if (!ignoreMissing) {
      debugLog("deleteHubFileDirect failed for ${fileName}: ${e.message}")
    }
  }
}

List<String> getActualHubFiles(Boolean forceRefresh = false) {
  long nowTime = now()
  TimeZone tz = location.timeZone ?: TimeZone.getDefault()
  String todayRaw = "rc_device_metrics_${new Date(nowTime).format('yyyy-MM-dd', tz)}.json"
  if (!forceRefresh) {
    Map cachedFiles = MEMORY_CACHE.get("hubFileNames")
    if (cachedFiles != null && (nowTime - (cachedFiles.time as Long)) < 900000L && cachedFiles.data instanceof List) {
      List<String> list = new ArrayList<String>((List<String>) cachedFiles.data)
      if (WRITE_BUFFER.containsKey(todayRaw) && !list.contains(todayRaw)) {
        list << todayRaw
      }
      return list
    }
  }
  List<String> fileNames = []
  try {
    List hubFileList = getHubFiles()
    if (hubFileList instanceof List) {
      hubFileList.each { f ->
        if (f && f.name && isSafeFilename(f.name.toString())) {
          fileNames << f.name.toString()
        }
      }
      if (WRITE_BUFFER.containsKey(todayRaw) && !fileNames.contains(todayRaw)) {
        fileNames << todayRaw
      }
      state.cachedHubFiles = fileNames
      MEMORY_CACHE.put("hubFileNames", [time: nowTime, data: fileNames])
      return fileNames
    }
  } catch (Exception ignored) {}
  if (state.cachedHubFiles instanceof List && !((List) state.cachedHubFiles).isEmpty()) {
    List<String> restored = ((List) state.cachedHubFiles).collect { it?.toString() }.findAll { isSafeFilename(it) }
    if (WRITE_BUFFER.containsKey(todayRaw) && !restored.contains(todayRaw)) {
      restored << todayRaw
    }
    return restored
  }
  return fileNames
}

List<String> getStoredDates(Boolean forceRefresh = false, List<String> preloadedFiles = null) {
  if (!forceRefresh && preloadedFiles == null && state.knownDates && state.knownDates instanceof List && !state.knownDates.isEmpty()) {
    TimeZone tz = location.timeZone ?: TimeZone.getDefault()
    String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
    String todayRaw = "rc_device_metrics_${todayStr}.json"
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
        warnLog("gzipDecompressBytes aborted: decompressed payload exceeded ${maxOutputBytes} bytes limit")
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

String formatWeeklyStorageConsumption() {
  def raw = state?.avgWeeklyStorageKb
  if (raw == null) return "--"
  try {
    double d = (raw as Number).doubleValue()
    if (Double.isNaN(d) || Double.isInfinite(d) || d < 0.0d) return "--"
    if (d == 0.0d) return "0 KB"
    if (d == Math.rint(d)) return "${String.format(java.util.Locale.US, '%,d', (long) d)} KB"
    return "${String.format(java.util.Locale.US, '%,.1f', d)} KB"
  } catch (Exception ignored) {
    return "--"
  }
}

Double recalculateWeeklyStorageKb() {
  TimeZone tz = location.timeZone ?: TimeZone.getDefault()
  long nowTime = now()
  String todayStr = new Date(nowTime).format("yyyy-MM-dd", tz)

  List<String> last7Dates = new ArrayList<String>(7)
  Calendar cal = Calendar.getInstance(tz)
  cal.setTimeInMillis(nowTime)
  for (int i = 7; i >= 1; i--) {
    Calendar c = (Calendar) cal.clone()
    c.add(Calendar.DAY_OF_YEAR, -i)
    last7Dates.add(c.getTime().format("yyyy-MM-dd", tz))
  }
  String windowStartStr = last7Dates[0]

  Map<String, Long> gzBytesByDate = new LinkedHashMap<String, Long>()
  Map<String, Long> rawBytesByDate = new LinkedHashMap<String, Long>()
  String earliestCompletedDate = null

  try {
    List hubFileList = getHubFiles()
    if (hubFileList instanceof List) {
      hubFileList.each { f ->
        String fName = f?.name?.toString()
        if (!fName) return
        java.util.regex.Matcher m = (fName =~ METRIC_FILE_PATTERN)
        if (!m.matches()) return
        String dateStr = m.group(1)
        if (!dateStr || dateStr >= todayStr) return

        long sz = 0L
        if (f.size != null) {
          String sStr = f.size.toString().trim()
          if (sStr.isNumber()) {
            sz = sStr.toLong()
          }
        }
        if (earliestCompletedDate == null || dateStr < earliestCompletedDate) {
          earliestCompletedDate = dateStr
        }
        if (fName.endsWith(".gz")) {
          gzBytesByDate[dateStr] = sz
        } else {
          rawBytesByDate[dateStr] = sz
        }
      }
    }
  } catch (Exception e) {
    debugLog("recalculateWeeklyStorageKb error: ${e.message}")
  }

  state.weeklyStorageCalculatedOnce = true

  if (earliestCompletedDate == null) {
    state.avgWeeklyStorageKb = null
    debugLog("recalculateWeeklyStorageKb: No completed daily files (< ${todayStr}) available yet.")
    return null
  }

  String effectiveStartStr = (earliestCompletedDate > windowStartStr) ? earliestCompletedDate : windowStartStr
  int windowDayCount = 0
  long totalWindowBytes = 0L
  last7Dates.each { String dStr ->
    if (dStr >= effectiveStartStr) {
      windowDayCount++
      if (gzBytesByDate.containsKey(dStr)) {
        totalWindowBytes += (gzBytesByDate[dStr] ?: 0L)
      } else if (rawBytesByDate.containsKey(dStr)) {
        totalWindowBytes += (rawBytesByDate[dStr] ?: 0L)
      }
    }
  }

  if (windowDayCount <= 0) {
    state.avgWeeklyStorageKb = null
    return null
  }

  double avgDailyKb = (totalWindowBytes / (double) windowDayCount) / 1024.0d
  double avgWeeklyKb = avgDailyKb * 7.0d
  Double roundedWeeklyKb = (avgWeeklyKb > 0.0d && avgWeeklyKb < 0.1d) ? 0.1d : (avgWeeklyKb as Double).round(1)
  state.avgWeeklyStorageKb = roundedWeeklyKb
  debugLog("recalculateWeeklyStorageKb: ${totalWindowBytes}B across ${windowDayCount} day(s) -> avg ${avgDailyKb.round(2)} KB/day, ${roundedWeeklyKb} KB/week")
  return roundedWeeklyKb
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
      Boolean isTarget = fName.startsWith("rc_device_metrics_") && fName.endsWith(".json") && !fName.endsWith(".json.gz")
      if (isTarget) {
        String dateStr = fName.replace("rc_device_metrics_", "").replace(".json", "")
        if (dateStr.length() == 10 && dateStr < todayStr) {
          String gzJsonName = "rc_device_metrics_${dateStr}.json.gz"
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
        deleteHubFileDirect("rc_device_metrics_${d}.json", true)
        deleteHubFileDirect("rc_device_metrics_${d}.json.gz", true)
        debugLog("Retention policy purged data files for ${d}")
      }
    }
    state.knownDates = []
    getStoredDates(true)
    recalculateWeeklyStorageKb()
  } catch (Exception e) {
    errorLog("nightlyGzipCleanup exception: ${e.message}")
  }
}

void clearAllDataFiles() {
  debugLog("UI Action: Clearing all stored device files...")
  WRITE_BUFFER.clear()
  HYBRID_EVENT_WINDOW.clear()
  List<String> dates = getStoredDates(true)
  int deletedCount = 0
  dates.each { String d ->
    deleteHubFileDirect("rc_device_metrics_${d}.json", true)
    deleteHubFileDirect("rc_device_metrics_${d}.json.gz", true)
    deletedCount++
  }
  state.knownDates = []
  state.cachedHubFiles = []
  state.latestMetrics = [:]
  state.avgWeeklyStorageKb = null
  state.weeklyStorageCalculatedOnce = true
  MEMORY_CACHE.clear()
  bumpDataRevision()
  debugLog("Storage reset complete: Purged files for ${deletedCount} date(s).")
  if (!isAppDisabled()) {
    takeMeasurement()
  }
}

def handleApiClear() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/clear.")
    return render(status: 401, text: "Unauthorized")
  }
  clearAllDataFiles()
  return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: true, dataRevision: getDataRevision()]))
}

Map buildSparseMetricRecord(Map obj, Boolean filterDisabled = false) {
  long epochVal = (obj.e != null ? obj.e : (obj.epoch ?: 0)) as Long
  Map rec = new LinkedHashMap()
  rec.e = epochVal

  Set<String> activeKeys = filterDisabled ? buildActiveMetricOptions().keySet() : null
  obj.each { k, rawVal ->
    String keyStr = k?.toString()
    if (isDeviceMetricKey(keyStr) && rawVal != null) {
      if (!filterDisabled || activeKeys.contains(keyStr)) {
        String attrName = extractAttrFromMetricKey(keyStr)
        Number v = compactDeviceValOrNull(attrName, rawVal, 2)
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
  int defaultScale = Math.max((colObj.s ?: 100) as Integer, 1)
  Map keyScales = (colObj.ks instanceof Map) ? (Map) colObj.ks : [:]

  List<String> deviceKeys = []
  Map<String, Integer> resolvedScales = [:]
  colObj.each { k, v ->
    String ks = k?.toString()
    if (isDeviceMetricKey(ks) && (v instanceof List)) {
      deviceKeys << ks
      int kScale = (keyScales[ks] != null) ? Math.max(keyScales[ks] as Integer, 1) : defaultScale
      resolvedScales[ks] = kScale
    }
  }

  Map<String, Long> curVals = [:]
  deviceKeys.each { String k -> curVals[k] = 0L }
  long curE = 0L
  List<Map> out = new ArrayList<Map>(n)
  for (int i = 0; i < n; i++) {
    curE += ((eArr[i] ?: 0) as Long)
    Map row = new LinkedHashMap()
    row.e = curE
    deviceKeys.each { String k ->
      List mArr = (List) colObj[k]
      if (mArr != null && i < mArr.size()) {
        def deltaItem = mArr[i]
        if (deltaItem != null) {
          long nextVal = (curVals[k] ?: 0L) + (deltaItem as Long)
          curVals[k] = nextVal
          int kScale = resolvedScales[k] ?: defaultScale
          if (kScale == 1) {
            row[k] = nextVal
          } else {
            double d = ((double) nextVal) / ((double) kScale)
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
  Set<String> allDeviceKeys = new LinkedHashSet<String>()
  for (int i = 0; i < n; i++) {
    Map row = sorted[i]
    long curE = row.e as Long
    eDeltas.add(i == 0 ? curE : (curE - prevE))
    prevE = curE
    row.keySet().each { k ->
      String ks = k?.toString()
      if (isDeviceMetricKey(ks)) allDeviceKeys.add(ks)
    }
  }

  int defaultScale = 100
  Map<String, Integer> keyScales = new LinkedHashMap<String, Integer>()
  Map colObj = new LinkedHashMap()
  colObj.v = 2
  colObj.s = defaultScale
  colObj.n = n
  colObj.e = eDeltas

  allDeviceKeys.each { String k ->
    String attrName = extractAttrFromMetricKey(k)
    int kScale = (ATTR_COLUMNAR_SCALES[attrName] ?: defaultScale) as Integer
    List deltas = new ArrayList(n)
    boolean hasAny = false
    long prevV = 0L
    for (int i = 0; i < n; i++) {
      def rawV = sorted[i][k]
      Double dVal = parseDeviceValueForAttr(attrName, rawV)
      if (dVal != null) {
        long sv = Math.round(dVal * kScale)
        deltas.add(hasAny ? (sv - prevV) : sv)
        prevV = sv
        hasAny = true
      } else {
        deltas.add(null)
      }
    }
    if (hasAny) {
      colObj[k] = deltas
      if (kScale != defaultScale) {
        keyScales[k] = kScale
      }
    }
  }
  if (!keyScales.isEmpty()) {
    colObj.ks = keyScales
  }

  return groovy.json.JsonOutput.toJson(colObj)
}

def handleApiUploadMetricFile() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/uploadMetricFile.")
    return render(status: 401, text: "Unauthorized")
  }
  try {
    flushWriteBuffer()
    def reqData = request.JSON
    String fName = reqData?.name as String
    String fContent = reqData?.content as String

    if (!isMetricFilename(fName) || fContent == null || fContent.length() > 10485760) {
      warnLog("Rejected upload for invalid filename or oversized payload: ${fName}")
      return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Invalid device file or size limit exceeded"]))
    }

    List<Map> records = parseMetricRecordsFromText(fContent, false)
    if (!records || records.isEmpty()) {
      return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "No valid device records in payload"]))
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
      if (ok && dateStr < todayStr) {
        state.weeklyStorageCalculatedOnce = false
        bumpDataRevision()
      } else if (ok) {
        evictHistoricalDayCache(dateStr)
      }
      debugLog("Uploaded ${records.size()} sensor record(s) into ${fName} (saved: ${ok}).")
    }
    return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: ok, dataRevision: getDataRevision()]))
  } catch (Exception e) {
    errorLog("handleApiUploadMetricFile exception: ${e.message}")
  }
  return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false]))
}

String readMetricFileTextForDate(String dateStr) {
  if (!dateStr || !(dateStr ==~ ISO_DATE_PATTERN)) {
    return ""
  }
  TimeZone tz = location.timeZone ?: TimeZone.getDefault()
  String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
  Boolean isPastDay = (dateStr < todayStr)
  if (isPastDay) {
    Map cachedHist = MEMORY_CACHE.get("histDayText_${dateStr}")
    if (cachedHist?.data instanceof String && ((String) cachedHist.data).length() > 0) {
      cachedHist.time = now()
      return (String) cachedHist.data
    }
  }
  String rawName = "rc_device_metrics_${dateStr}.json"
  String gzName = "rc_device_metrics_${dateStr}.json.gz"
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

  if (isPastDay && content) {
    cacheHistoricalDayText(dateStr, content)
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
    warnLog("Rejected unauthorized request to /api/file.")
    return render(status: 401, text: "Unauthorized")
  }
  String dateStr = (params.date ?: "").toString().trim()
  if (!dateStr && params.name) {
    java.util.regex.Matcher m = (params.name.toString() =~ METRIC_FILE_PATTERN)
    if (m.matches()) dateStr = m.group(1)
  }
  TimeZone tz = location.timeZone ?: TimeZone.getDefault()
  String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
  Boolean isImm = Boolean.valueOf(dateStr && (dateStr ==~ ISO_DATE_PATTERN) && dateStr < todayStr)
  String text = readMetricFileTextForDate(dateStr)
  Map<String, String> hdrs = (isImm && text)
    ? ["Cache-Control": "private, max-age=604800, immutable"]
    : ["Cache-Control": "no-store"]
  return render(contentType: "text/plain; charset=utf-8", headers: hdrs, data: text)
}

Map buildMetricFilesBatchPayload(def rawFrom, def rawTo, def rawDates) {
  TimeZone tz = location.timeZone ?: TimeZone.getDefault()
  String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
  List<String> targetDates = []
  String datesCsv = (rawDates ?: "").toString().trim()
  if (datesCsv) {
    datesCsv.split(",").each { String tok ->
      String d = tok.trim()
      if ((d ==~ ISO_DATE_PATTERN) && !targetDates.contains(d)) {
        targetDates << d
      }
    }
  } else {
    String fromStr = (rawFrom ?: "").toString().trim()
    String toStr = (rawTo ?: "").toString().trim()
    List<String> stored = getStoredDates(false)
    stored.each { String d ->
      if ((!fromStr || d >= fromStr) && (!toStr || d <= toStr)) {
        targetDates << d
      }
    }
  }
  if (targetDates.size() > 90) {
    targetDates = targetDates.takeRight(90)
  }
  Map<String, String> filesMap = new LinkedHashMap<String, String>()
  targetDates.each { String d ->
    String txt = readMetricFileTextForDate(d)
    if (txt) {
      filesMap[d] = txt
    }
  }
  Boolean allImmutable = (!targetDates.isEmpty() && targetDates.every { String d -> d < todayStr })
  return [
    success  : true,
    rev      : getDataRevision(),
    immutable: allImmutable,
    files    : filesMap
  ]
}

def handleApiGetMetricFilesBatch() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/filesBatch.")
    return render(status: 401, text: "Unauthorized")
  }
  Map payload = buildMetricFilesBatchPayload(params.from, params.to, params.dates)
  Boolean isImm = (payload.immutable == true)
  Map<String, String> hdrs = isImm
    ? ["Cache-Control": "private, max-age=604800, immutable"]
    : ["Cache-Control": "no-store"]
  return render(contentType: "application/json; charset=utf-8", headers: hdrs, data: groovy.json.JsonOutput.toJson(payload))
}

def handleApiStaticAsset() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    return render(status: 401, text: "Unauthorized")
  }
  String k = (params.k ?: "").toString().trim()
  Map<String, String> immHeaders = ["Cache-Control": "private, max-age=31536000, immutable"]
  if (k == "parent_css") {
    return render(contentType: "text/css; charset=utf-8", headers: immHeaders, data: getCombinedParentCssBlock())
  }
  if (k == "parent_js") {
    return render(contentType: "application/javascript; charset=utf-8", headers: immHeaders, data: getParentDashboardBundleJs())
  }
  if (k == "config_css") {
    return render(contentType: "text/css; charset=utf-8", headers: immHeaders, data: getConfigPageCssBlock())
  }
  if (k == "config_js") {
    return render(contentType: "application/javascript; charset=utf-8", headers: immHeaders, data: getConfigPageBundleJs())
  }
  return render(status: 404, text: "Not found")
}

Boolean saveMetricRecordsForDate(String dateStr, List<Map> records, String todayStr) {
  if (!dateStr || !records || records.isEmpty()) return false
  evictHistoricalDayCache(dateStr)
  String rawName = "rc_device_metrics_${dateStr}.json"
  String gzName = "rc_device_metrics_${dateStr}.json.gz"
  if (dateStr < todayStr) {
    String columnarJson = buildColumnarDeltaJson(records)
    if (!columnarJson) return false
    byte[] rawBytes = columnarJson.getBytes("UTF-8")
    byte[] compressed = gzipCompressBytes(rawBytes)
    if (compressed && compressed.length > 0) {
      Boolean ok = writeHubFileDirect(gzName, compressed)
      if (ok) deleteHubFileDirect(rawName, true)
      return ok
    } else {
      Boolean ok = writeHubFileDirect(rawName, rawBytes)
      if (ok) deleteHubFileDirect(gzName, true)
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
    if (ok) deleteHubFileDirect(gzName, true)
    return ok
  }
}

void updateBackfillStatus(Map patch) {
  String k = (app?.id ?: 0).toString()
  Map prev = BACKFILL_STATUS.get(k) ?: [:]
  Map next = new LinkedHashMap(prev)
  if (patch != null) next.putAll(patch)
  next.updatedAt = now()
  BACKFILL_STATUS.put(k, next)
}

Map importDeviceHistoryRetroactively() {
  long tStart = now()
  updateBackfillStatus([
    running       : true,
    phase         : "starting",
    message       : "Preparing backfill...",
    current       : 0,
    total         : 0,
    importedPoints: 0,
    daysUpdated   : 0
  ])
  try {
    flushWriteBuffer()
    List<Map> specs = buildActiveDeviceSpecs()
    int totalSpecs = specs.size()
    if (totalSpecs == 0) {
      debugLog("importDeviceHistoryRetroactively skipped: No devices selected.")
      List<String> emptyFiles = getActualHubFiles(false)
      List<String> emptyDates = getStoredDates(false, emptyFiles)
      int emptyMetricFiles = emptyFiles ? (emptyFiles.count { isMetricFilename(it) } as Integer) : 0
      updateBackfillStatus([
        running       : false,
        phase         : "done",
        message       : "No devices selected",
        importedPoints: 0,
        daysUpdated   : 0
      ])
      return [
        importedPoints: 0,
        daysUpdated   : 0,
        streamsScanned: 0,
        availableDates: emptyDates,
        fileList      : emptyFiles,
        filesCount    : emptyMetricFiles,
        weeklyStorage : formatWeeklyStorageConsumption()
      ]
    }

    TimeZone tz = location.timeZone ?: TimeZone.getDefault()
    long nowTime = now()
    String todayStr = new Date(nowTime).format("yyyy-MM-dd", tz)
    int retDays = Math.min(Math.max((settings?.retentionDays != null ? settings.retentionDays : 365) as Integer, 1), 3650)
    Date startDate = new Date(nowTime - ((long) retDays * 86400000L))

    // dateStr -> (minuteEpoch -> (sensorKey -> [min, max, latest, count]))
    Map<String, Map<Long, Map<String, Map>>> bucketByDate = new TreeMap<String, Map<Long, Map<String, Map>>>()

    specs.eachWithIndex { Map spec, int idx ->
      updateBackfillStatus([
        running       : true,
        phase         : "scanning",
        message       : "Scanning streams (${idx + 1}/${totalSpecs})...",
        current       : idx + 1,
        total         : totalSpecs,
        importedPoints: 0,
        daysUpdated   : 0
      ])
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
        Double dVal = parseDeviceValueForAttr(attr, evt?.value)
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
      List<String> curFiles = getActualHubFiles(false)
      List<String> curDates = getStoredDates(false, curFiles)
      int curMetricFiles = curFiles ? (curFiles.count { isMetricFilename(it) } as Integer) : 0
      updateBackfillStatus([
        running       : false,
        phase         : "done",
        message       : "✓ Up to date (0 entries added)",
        importedPoints: 0,
        daysUpdated   : 0
      ])
      return [
        importedPoints: 0,
        daysUpdated   : 0,
        streamsScanned: totalSpecs,
        availableDates: curDates,
        fileList      : curFiles,
        filesCount    : curMetricFiles,
        weeklyStorage : formatWeeklyStorageConsumption()
      ]
    }

    Map<String, Integer> decimalsByKey = [:]
    Set<String> binaryKeys = new HashSet<String>()
    specs.each { Map s ->
      String sk = s.key as String
      decimalsByKey[sk] = (s.decimals != null ? (s.decimals as Integer) : 2)
      if (s.binary == true || isBinaryAttr(s.attr as String)) {
        binaryKeys.add(sk)
      }
    }

    Map<String, Number> carriedValues = [:]
    int importedPoints = 0
    int daysUpdated = 0
    int totalDays = bucketByDate.size()
    int dayIdx = 0

    bucketByDate.each { String dateStr, Map<Long, Map<String, Map>> daySlots ->
      dayIdx++
      updateBackfillStatus([
        running       : true,
        phase         : "saving",
        message       : "Merging day ${dayIdx}/${totalDays} (${importedPoints} added)...",
        current       : dayIdx,
        total         : totalDays,
        importedPoints: importedPoints,
        daysUpdated   : daysUpdated
      ])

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
      Map<String, Number> slotPrevValues = new LinkedHashMap<String, Number>(carriedValues)
      daySlots.each { Long minEp, Map<String, Map> slotDevices ->
        Map targetRec = mergedByEpoch.get(minEp)
        if (targetRec == null) {
          targetRec = new LinkedHashMap()
          targetRec.e = minEp
          mergedByEpoch.put(minEp, targetRec)
        }
        slotDevices.each { String sKey, Map win ->
          int dec = (decimalsByKey[sKey] != null) ? decimalsByKey[sKey] : 2
          String sAttr = extractAttrFromMetricKey(sKey)
          double chosen = win.latest as Double
          if ((win.count as Integer) > 1) {
            if (slotPrevValues[sKey] != null) {
              double prevV = (slotPrevValues[sKey] as Number).doubleValue()
              double dMax = Math.abs((win.max as Double) - prevV)
              double dMin = Math.abs((win.min as Double) - prevV)
              chosen = (dMax >= dMin) ? (win.max as Double) : (win.min as Double)
            } else if (binaryKeys.contains(sKey)) {
              chosen = win.max as Double
            }
          }
          Number numVal = compactDeviceValOrNull(sAttr, chosen, dec)
          if (numVal != null) {
            slotPrevValues[sKey] = numVal
            if (targetRec[sKey] == null) {
              targetRec[sKey] = numVal
              importedPoints++
              dayChanged = true
            }
          }
        }
      }

      // Carry forward already-seen sensor values chronologically so multi-sensor tooltips stay aligned
      mergedByEpoch.each { Long epKey, Map rec ->
        rec.each { rk, rv ->
          String rks = rk?.toString()
          if (isDeviceMetricKey(rks) && rv instanceof Number) {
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
        updateBackfillStatus([
          running       : true,
          phase         : "saving",
          message       : "Saving day ${dayIdx}/${totalDays} (${importedPoints} added)...",
          current       : dayIdx,
          total         : totalDays,
          importedPoints: importedPoints,
          daysUpdated   : daysUpdated
        ])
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
    List<String> updatedFiles = getActualHubFiles(true)
    List<String> updatedDates = getStoredDates(true, updatedFiles)
    if (daysUpdated > 0) {
      bumpDataRevision()
      recalculateWeeklyStorageKb()
    }
    int metricFilesCount = updatedFiles ? (updatedFiles.count { isMetricFilename(it) } as Integer) : 0
    String doneMsg = (importedPoints > 0)
      ? "✓ Backfilled ${importedPoints} ${importedPoints == 1 ? 'entry' : 'entries'} (${daysUpdated} ${daysUpdated == 1 ? 'day' : 'days'})"
      : "✓ Up to date (0 entries added)"
    updateBackfillStatus([
      running       : false,
      phase         : "done",
      message       : doneMsg,
      importedPoints: importedPoints,
      daysUpdated   : daysUpdated
    ])
    debugLog("Backfill complete: imported ${importedPoints} entry/entries across ${daysUpdated} day(s) from ${totalSpecs} stream(s) in ${now() - tStart}ms.")

    return [
      importedPoints: importedPoints,
      daysUpdated   : daysUpdated,
      streamsScanned: totalSpecs,
      dataRevision  : getDataRevision(),
      availableDates: updatedDates,
      fileList      : updatedFiles,
      filesCount    : metricFilesCount,
      weeklyStorage : formatWeeklyStorageConsumption()
    ]
  } finally {
    String k = (app?.id ?: 0).toString()
    Map cur = BACKFILL_STATUS.get(k)
    if (cur?.running == true) {
      updateBackfillStatus([running: false])
    }
  }
}

def handleApiImportDeviceHistory() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/importDeviceHistory.")
    return render(status: 401, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Unauthorized (invalid access token)."]))
  }
  try {
    Map res = importDeviceHistoryRetroactively()
    return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
      success       : true,
      importedPoints: (res.importedPoints ?: 0),
      daysUpdated   : (res.daysUpdated ?: 0),
      streamsScanned: (res.streamsScanned ?: 0),
      dataRevision  : (res.dataRevision ?: getDataRevision()),
      availableDates: (res.availableDates ?: []),
      fileList      : (res.fileList ?: []),
      filesCount    : (res.filesCount ?: 0),
      weeklyStorage : (res.weeklyStorage ?: "--")
    ]))
  } catch (Exception e) {
    String errMsg = "${e.class?.simpleName ?: 'Exception'}: ${e.message ?: e.toString()}"
    errorLog("handleApiImportDeviceHistory error: ${errMsg}")
    return render(status: 500, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Failed to backfill device history. Check Hubitat Logs for details."]))
  }
}

def handleApiImportDeviceHistoryStatus() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/importDeviceHistoryStatus.")
    return render(status: 401, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Unauthorized"]))
  }
  Map st = BACKFILL_STATUS.get((app?.id ?: 0).toString()) ?: [running: false, phase: "idle", message: "", importedPoints: 0, daysUpdated: 0]
  Map resp = new LinkedHashMap(st)
  resp.success = true
  return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson(resp))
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
    def rawCandidates = (reqJson instanceof Map) ? reqJson.candidates : null
    if (!(rawCandidates instanceof Collection)) {
      return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([
        success: true, supportedByInput: [:], roomsById: [:], filteredOutCount: 0
      ]))
    }
    Map<String, String> catalogAttrByInput = [:]
    DEVICE_CAPABILITY_CATALOG.each { Map c ->
      catalogAttrByInput[c.input as String] = c.attr as String
    }
    Set<Long> allCandidateIds = new LinkedHashSet<Long>()
    rawCandidates.each { item ->
      if (item instanceof Map && item.ids instanceof Collection) {
        item.ids.each { rawId ->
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

    rawCandidates.each { item ->
      if (!(item instanceof Map)) return
      String inName = (item.input ?: "").toString().trim()
      String attr = catalogAttrByInput[inName]
      if (!inName || !attr) return
      Map<String, String> clientNamesById = [:]
      if (item.devices instanceof Collection) {
        item.devices.each { dm ->
          if (dm instanceof Map && dm.id != null) {
            clientNamesById[dm.id.toString().trim()] = (dm.name ?: "").toString().trim()
          }
        }
      }
      List<String> validIds = new ArrayList<String>()
      List<Map> validDevEntries = new ArrayList<Map>()
      if (item.ids instanceof Collection) {
        item.ids.each { rawId ->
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
  try {
    if (state.nextViewId == null) state.nextViewId = 1
    int viewNum = (state.nextViewId as Integer)
    state.nextViewId = viewNum + 1

    def childApp = addChildApp("rcHubDeviceGraph", "Hub Device Graphing View", "Graph View #${viewNum}", [:])
    Map viewConfig = childApp.saveViewConfigFromParent(request.JSON, viewNum)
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
      error: "Failed to create Graph View. Please verify 'Hub Device Graphing View' is installed and OAuth-enabled in Apps Code."
    ]))
  }
}

def handleApiDeleteView() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/views/delete.")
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
    errorLog("handleApiDeleteView exception: ${e.message}")
    return render(status: 400, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false]))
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
  Map metrics = [lastRead: "--"]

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

  if ((metrics.lastRead == null || metrics.lastRead == "--") && specs.size() > 0) {
    TimeZone tz = location.timeZone ?: TimeZone.getDefault()
    metrics.lastRead = new Date(now()).format("MM/dd HH:mm", tz)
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
    String timestamp = nowDate.format("MM/dd HH:mm", tz)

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
        } catch (Exception ignored) {}
      }

      if (chosenVal != null) {
        compactEntry[key] = chosenVal
        latestMap[key] = chosenVal
        recordedCount++
      }
    }

    latestMap.lastRead = timestamp
    MEMORY_CACHE.put("lastRecordedDeviceVals", [time: nowTime, data: new LinkedHashMap(latestMap)])
    MEMORY_CACHE.put("latestMetrics", [time: nowTime, data: latestMap])

    if (recordedCount == 0) {
      debugLog("takeMeasurement: No numeric values reported yet by selected sensors.")
      return
    }

    String fileName = "rc_device_metrics_${dateKey}.json"
    String entryJsonLine = groovy.json.JsonOutput.toJson(compactEntry) + "\n"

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

    debugLog("takeMeasurement: Recorded ${recordedCount} sensor value(s) (${hybridCount} via live events) for ${timestamp} -> ${fileName}")
  } catch (Exception e) {
    errorLog("takeMeasurement exception: ${e.message}")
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
  return """
window._rcHubTimeZone='${tzId}';function escapeHtml(s){return s?String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;').replace(/'/g,'&#039;'):'';}function byId(id){return document.getElementById(id);}function mkEl(t,c){var e=document.createElement(t);if(c)e.className=c;return e;}function natCmp(a,b){return String(a||'').localeCompare(String(b||''),undefined,{numeric:true,sensitivity:'base'});}function ensurePvOutsideListeners(){if(window._pvDropdownOutsideBound)return;window._pvDropdownOutsideBound=true;document.addEventListener('click',function(e){document.querySelectorAll('.p-dropdown.p-overlay-open').forEach(function(dd){if(!dd.contains(e.target)&&(!dd._pvPanel||!dd._pvPanel.contains(e.target))&&dd._pvClose)dd._pvClose();});});window.addEventListener('resize',function(){document.querySelectorAll('.p-dropdown.p-overlay-open').forEach(function(dd){if(dd._pvPosition)dd._pvPosition();});});window.addEventListener('scroll',function(e){document.querySelectorAll('.p-dropdown.p-overlay-open').forEach(function(dd){if(dd._pvPanel&&e&&e.target&&dd._pvPanel.contains(e.target))return;if(dd._pvPosition)dd._pvPosition();});},true);}window.initHubitatPrimeSwitches=function(rootEl){var root=rootEl||document;root.querySelectorAll('label.mdl-switch').forEach(function(swLabel){if(swLabel.closest&&swLabel.closest('.capability, #rcModernDeviceSelector'))return;var cb=swLabel.querySelector('input[type="checkbox"]');if(!cb)return;var txtEl=swLabel.querySelector('.mdl-switch__label'),labelHtml=txtEl?txtEl.innerHTML:'',rowWrap=mkEl('div','flex align-items-center py-1'),isChecked=Boolean(cb.checked),pvSwitch=mkEl('div','p-inputswitch p-component p-inputswitch-fixed-width mr-3'+(isChecked?' p-highlight':''));pvSwitch.setAttribute('data-p-highlight',isChecked?'true':'false');pvSwitch.setAttribute('data-p-disabled',cb.disabled?'true':'false');pvSwitch.style.position='relative';cb.classList.remove('mdl-switch__input');cb.classList.add('p-inputswitch-input');cb.setAttribute('role','switch');cb.setAttribute('aria-checked',isChecked?'true':'false');var slider=mkEl('span','p-inputswitch-slider');swLabel.parentNode.insertBefore(rowWrap,swLabel);pvSwitch.appendChild(cb);pvSwitch.appendChild(slider);rowWrap.appendChild(pvSwitch);if(labelHtml){var newLbl=mkEl('label','ml-1 cursor-pointer pl-2 rc-pv-switch-label');if(cb.id)newLbl.setAttribute('for',cb.id);newLbl.innerHTML=labelHtml;rowWrap.appendChild(newLbl);}swLabel.remove();});root.querySelectorAll('.p-inputswitch').forEach(function(pvSwitch){if(pvSwitch._pvSwitchBound||(pvSwitch.closest&&pvSwitch.closest('#rcModernDeviceSelector')))return;pvSwitch._pvSwitchBound=true;var cb=pvSwitch.querySelector('input[type="checkbox"]');if(!cb)return;function sync(){var c=Boolean(cb.checked);pvSwitch.classList.toggle('p-highlight',c);pvSwitch.setAttribute('data-p-highlight',c?'true':'false');cb.setAttribute('aria-checked',c?'true':'false');}cb.addEventListener('change',sync);sync();});};window._rcPvChevronSvg='<svg width="14" height="14" viewBox="0 0 14 14" fill="none" xmlns="http://www.w3.org/2000/svg" class="p-icon p-dropdown-trigger-icon" aria-hidden="true"><path d="M7.017 10.4a.8.8 0 0 1-.56-.23L1.14 4.85a.75.75 0 0 1 1.13-1.1l4.75 4.72 4.75-4.72a.75.75 0 1 1 1.13 1.06L7.58 10.13a.8.8 0 0 1-.56.27Z" fill="currentColor"/></svg>';window.initHubitatPrimeDropdowns=function(rootEl){var root=rootEl||document;ensurePvOutsideListeners();root.querySelectorAll('select').forEach(function(sel){if(sel.multiple||(sel.closest&&sel.closest('.capability'))||(sel.closest&&sel.closest('#rcModernDeviceSelector')&&!sel.classList.contains('rc-pv-select')))return;if(sel._pvDropdown){if(sel._pvSync)sel._pvSync();return;}var isCompact=Boolean(sel.closest('.rc-export-date-range')||sel.classList.contains('rc-pv-select-compact')),dd=mkEl('div','p-dropdown p-component p-inputwrapper p-inputwrapper-filled border-round-3xl '+(isCompact?'rc-pv-dropdown-compact':'w-full')),labelSpan=mkEl('span','p-dropdown-label p-inputtext'),triggerDiv=mkEl('div','p-dropdown-trigger'),panel=mkEl('div','p-dropdown-panel p-component'),itemsWrapper=mkEl('div','p-dropdown-items-wrapper'),ul=mkEl('ul','p-dropdown-items'),renderedSig='';dd.style.position='relative';labelSpan.setAttribute('tabindex','0');labelSpan.setAttribute('role','combobox');labelSpan.setAttribute('aria-haspopup','listbox');labelSpan.setAttribute('aria-expanded','false');triggerDiv.innerHTML=window._rcPvChevronSvg;dd.appendChild(labelSpan);dd.appendChild(triggerDiv);panel.style.cssText='display:none;position:fixed;z-index:100005';itemsWrapper.style.cssText='max-height:220px;overflow-y:auto';ul.setAttribute('role','listbox');itemsWrapper.appendChild(ul);panel.appendChild(itemsWrapper);document.body.appendChild(panel);sel.classList.add('p-hidden-accessible');sel.style.display='none';sel.parentNode.insertBefore(dd,sel.nextSibling);sel._pvDropdown=dd;dd._pvPanel=panel;function getOptSig(){var parts=[];for(var i=0;i<sel.options.length;i++){var op=sel.options[i];parts.push(op.value+'::'+op.textContent+'::'+(op.disabled?'1':'0'));}return parts.join('|');}function syncHighlightOnly(){var lis=ul.children;for(var i=0;i<lis.length;i++){var isSel=(i===sel.selectedIndex);lis[i].classList.toggle('p-highlight',isSel);lis[i].setAttribute('aria-selected',isSel?'true':'false');}}function syncFromSelect(){var o=sel.options[sel.selectedIndex]||sel.options[0];labelSpan.textContent=o?o.textContent:'';dd.classList.toggle('p-disabled',Boolean(sel.disabled));if(dd.classList.contains('p-overlay-open')){if(ul.children.length===sel.options.length&&renderedSig===getOptSig())syncHighlightOnly();else rebuildItems();}}function rebuildItems(){ul.innerHTML='';renderedSig=getOptSig();Array.prototype.forEach.call(sel.options,function(opt,idx){var isSel=(idx===sel.selectedIndex),li=mkEl('li','p-dropdown-item'+(isSel?' p-highlight':'')+(opt.disabled?' p-disabled':''));li.setAttribute('role','option');li.setAttribute('aria-label',opt.textContent);li.setAttribute('aria-selected',isSel?'true':'false');li.textContent=opt.textContent;li.addEventListener('mousedown',function(e){e.preventDefault();});li.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();if(opt.disabled)return;var changed=(sel.selectedIndex!==idx||sel.value!==opt.value);closePanel();if(changed){sel.selectedIndex=idx;sel.value=opt.value;syncFromSelect();sel.dispatchEvent(new Event('change',{bubbles:true}));}else syncFromSelect();});ul.appendChild(li);});}function positionPanel(){var r=dd.getBoundingClientRect(),sb=window.innerHeight-r.bottom-12,sa=r.top-12;panel.style.minWidth=r.width+'px';panel.style.left=r.left+'px';if(sb<180&&sa>sb){panel.style.top='auto';panel.style.bottom=(window.innerHeight-r.top+4)+'px';}else{panel.style.bottom='auto';panel.style.top=(r.bottom+4)+'px';}}function openPanel(){if(sel.disabled)return;document.querySelectorAll('.p-dropdown.p-overlay-open').forEach(function(o){if(o!==dd&&o._pvClose)o._pvClose();});rebuildItems();panel.style.display='block';dd.classList.add('p-focus','p-overlay-open','p-inputwrapper-focus');labelSpan.setAttribute('aria-expanded','true');positionPanel();var aLi=ul.querySelector('.p-dropdown-item.p-highlight');if(aLi&&aLi.scrollIntoView)aLi.scrollIntoView({block:'nearest'});}function closePanel(){panel.style.display='none';dd.classList.remove('p-focus','p-overlay-open','p-inputwrapper-focus');labelSpan.setAttribute('aria-expanded','false');}dd._pvClose=closePanel;dd._pvPosition=positionPanel;sel._pvSync=syncFromSelect;dd.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();if(dd.classList.contains('p-overlay-open'))closePanel();else openPanel();});labelSpan.addEventListener('keydown',function(e){if(e.key==='Enter'||e.key===' '||e.key==='ArrowDown'){e.preventDefault();if(!dd.classList.contains('p-overlay-open'))openPanel();}else if(e.key==='Escape')closePanel();});sel.addEventListener('change',syncFromSelect);if(window.MutationObserver){new MutationObserver(syncFromSelect).observe(sel,{childList:true,subtree:true,attributes:true});}var vd=Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype,'value');if(vd&&vd.set&&vd.get){Object.defineProperty(sel,'value',{get:function(){return vd.get.call(this);},set:function(v){vd.set.call(this,v);syncFromSelect();},configurable:true});}syncFromSelect();});};window.createPrimeSingleSelectDropdown=function(opts){ensurePvOutsideListeners();var cfg=opts||{},items=Array.isArray(cfg.options)?cfg.options.map(function(p){return Array.isArray(p)?{value:String(p[0]),label:String(p[1])}:{value:String(p.value),label:String(p.label)};}):[],curVal=cfg.value!==undefined?String(cfg.value):(items[0]?items[0].value:''),dd=mkEl('div','p-dropdown p-component p-inputwrapper p-inputwrapper-filled border-round-3xl rc-pv-dropdown-compact'),labelSpan=mkEl('span','p-dropdown-label p-inputtext'),triggerDiv=mkEl('div','p-dropdown-trigger'),panel=mkEl('div','p-dropdown-panel p-component'),itemsWrapper=mkEl('div','p-dropdown-items-wrapper'),ul=mkEl('ul','p-dropdown-items');dd.style.position='relative';labelSpan.setAttribute('tabindex','0');labelSpan.setAttribute('role','combobox');labelSpan.setAttribute('aria-haspopup','listbox');labelSpan.setAttribute('aria-expanded','false');if(cfg.ariaLabel)labelSpan.setAttribute('aria-label',cfg.ariaLabel);triggerDiv.innerHTML=window._rcPvChevronSvg;dd.appendChild(labelSpan);dd.appendChild(triggerDiv);panel.style.cssText='display:none;position:fixed;z-index:100005';itemsWrapper.style.cssText='max-height:220px;overflow-y:auto';ul.setAttribute('role','listbox');itemsWrapper.appendChild(ul);panel.appendChild(itemsWrapper);document.body.appendChild(panel);dd._pvPanel=panel;function syncLabel(){var found=items[0]||null;for(var i=0;i<items.length;i++){if(items[i].value===curVal){found=items[i];break;}}labelSpan.textContent=found?found.label:'';var lis=ul.children;for(var j=0;j<lis.length;j++){var isS=(items[j]&&items[j].value===curVal);lis[j].classList.toggle('p-highlight',Boolean(isS));lis[j].setAttribute('aria-selected',isS?'true':'false');}}function rebuildItems(){ul.innerHTML='';items.forEach(function(it){var isS=(it.value===curVal),li=mkEl('li','p-dropdown-item'+(isS?' p-highlight':''));li.setAttribute('role','option');li.setAttribute('aria-label',it.label);li.setAttribute('aria-selected',isS?'true':'false');li.textContent=it.label;li.addEventListener('mousedown',function(e){e.preventDefault();});li.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();var changed=(curVal!==it.value);curVal=it.value;syncLabel();closePanel();if(changed&&typeof cfg.onChange==='function')cfg.onChange(curVal);});ul.appendChild(li);});}function positionPanel(){var r=dd.getBoundingClientRect(),sb=window.innerHeight-r.bottom-12,sa=r.top-12;panel.style.minWidth=Math.max(r.width,155)+'px';panel.style.left=Math.min(r.left,Math.max(8,window.innerWidth-Math.max(r.width,165)-12))+'px';if(sb<180&&sa>sb){panel.style.top='auto';panel.style.bottom=(window.innerHeight-r.top+4)+'px';}else{panel.style.bottom='auto';panel.style.top=(r.bottom+4)+'px';}}function openPanel(){document.querySelectorAll('.p-dropdown.p-overlay-open').forEach(function(o){if(o!==dd&&o._pvClose)o._pvClose();});if(ul.children.length!==items.length)rebuildItems();else syncLabel();panel.style.display='block';dd.classList.add('p-focus','p-overlay-open','p-inputwrapper-focus');labelSpan.setAttribute('aria-expanded','true');positionPanel();}function closePanel(){panel.style.display='none';dd.classList.remove('p-focus','p-overlay-open','p-inputwrapper-focus');labelSpan.setAttribute('aria-expanded','false');}dd._pvClose=closePanel;dd._pvPosition=positionPanel;dd.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();if(dd.classList.contains('p-overlay-open'))closePanel();else openPanel();});labelSpan.addEventListener('keydown',function(e){if(e.key==='Enter'||e.key===' '||e.key==='ArrowDown'){e.preventDefault();if(!dd.classList.contains('p-overlay-open'))openPanel();}else if(e.key==='Escape')closePanel();});rebuildItems();syncLabel();return{el:dd,getValue:function(){return curVal;},setValue:function(v,silent){curVal=String(v);syncLabel();if(!silent&&typeof cfg.onChange==='function')cfg.onChange(curVal);}};};window.createPrimeMultiSelectDropdown=function(opts){ensurePvOutsideListeners();var cfg=opts||{},options=[],allMode=true,excluded={},included={},dd=mkEl('div','p-dropdown p-component p-inputwrapper p-inputwrapper-filled border-round-3xl rc-pv-dropdown-compact rc-pv-multiselect'),labelSpan=mkEl('span','p-dropdown-label p-inputtext'),triggerDiv=mkEl('div','p-dropdown-trigger'),panel=mkEl('div','p-dropdown-panel p-component rc-pv-ms-panel'),hdrRow=mkEl('div','rc-pv-ms-header'),hdrBox=mkEl('span','rc-pv-ms-chk is-checked'),hdrLbl=mkEl('span','rc-pv-ms-hdr-lbl'),itemsWrapper=mkEl('div','p-dropdown-items-wrapper'),ul=mkEl('ul','p-dropdown-items');dd.style.position='relative';labelSpan.setAttribute('tabindex','0');labelSpan.setAttribute('role','combobox');labelSpan.setAttribute('aria-haspopup','listbox');labelSpan.setAttribute('aria-expanded','false');if(cfg.ariaLabel)labelSpan.setAttribute('aria-label',cfg.ariaLabel);triggerDiv.innerHTML=window._rcPvChevronSvg;dd.appendChild(labelSpan);dd.appendChild(triggerDiv);panel.style.cssText='display:none;position:fixed;z-index:100005';hdrBox.innerHTML='<i class="fa-regular fa-check"></i>';hdrLbl.textContent='Select All';hdrRow.appendChild(hdrBox);hdrRow.appendChild(hdrLbl);hdrRow.addEventListener('mousedown',function(e){e.preventDefault();});itemsWrapper.style.cssText='max-height:220px;overflow-y:auto';ul.setAttribute('role','listbox');itemsWrapper.appendChild(ul);panel.appendChild(hdrRow);panel.appendChild(itemsWrapper);document.body.appendChild(panel);dd._pvPanel=panel;function isChecked(v){return allMode?!excluded[v]:Boolean(included[v]);}function getCheckedList(){var out=[];for(var i=0;i<options.length;i++)if(isChecked(options[i]))out.push(options[i]);return out;}function syncLabel(){if(options.length===0){labelSpan.textContent=cfg.allLabel||'All';hdrBox.classList.add('is-checked');return;}var sel=getCheckedList();if(sel.length===options.length){allMode=true;excluded={};included={};labelSpan.textContent=cfg.allLabel||'All';hdrBox.classList.add('is-checked');}else{hdrBox.classList.remove('is-checked');labelSpan.textContent=sel.length===0?(cfg.emptyLabel||'None'):(sel.length===1?sel[0]:(sel.length+' '+(cfg.unitPlural||'Selected')));}
}function rebuildItems(){ul.innerHTML='';options.forEach(function(optVal){var chk=isChecked(optVal),li=mkEl('li','p-dropdown-item rc-pv-ms-item'+(chk?' p-highlight':'')),box=mkEl('span','rc-pv-ms-chk'+(chk?' is-checked':'')),txt=mkEl('span','rc-pv-ms-lbl'),onlyBtn=mkEl('button','rc-pv-ms-only');li.setAttribute('role','option');li.setAttribute('aria-selected',chk?'true':'false');box.innerHTML='<i class="fa-regular fa-check"></i>';txt.textContent=optVal;onlyBtn.type='button';onlyBtn.textContent='Only';onlyBtn.title='Select only '+optVal;onlyBtn.addEventListener('mousedown',function(e){e.preventDefault();e.stopPropagation();});onlyBtn.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();allMode=false;excluded={};included={};included[optVal]=true;syncLabel();rebuildItems();if(cfg.onChange)cfg.onChange();});li.appendChild(box);li.appendChild(txt);li.appendChild(onlyBtn);li.addEventListener('mousedown',function(e){e.preventDefault();});li.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();var next=!isChecked(optVal);if(allMode){if(next)delete excluded[optVal];else excluded[optVal]=true;}else{if(next)included[optVal]=true;else delete included[optVal];}syncLabel();rebuildItems();if(cfg.onChange)cfg.onChange();});ul.appendChild(li);});}hdrRow.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();var sel=getCheckedList();allMode=!(options.length>0&&sel.length===options.length);excluded={};included={};syncLabel();rebuildItems();if(cfg.onChange)cfg.onChange();});function positionPanel(){var r=dd.getBoundingClientRect(),sb=window.innerHeight-r.bottom-12,sa=r.top-12;panel.style.minWidth=Math.max(r.width,195)+'px';panel.style.left=Math.min(r.left,Math.max(8,window.innerWidth-Math.max(r.width,205)-12))+'px';if(sb<200&&sa>sb){panel.style.top='auto';panel.style.bottom=(window.innerHeight-r.top+4)+'px';}else{panel.style.bottom='auto';panel.style.top=(r.bottom+4)+'px';}}function openPanel(){document.querySelectorAll('.p-dropdown.p-overlay-open').forEach(function(o){if(o!==dd&&o._pvClose)o._pvClose();});rebuildItems();panel.style.display='block';dd.classList.add('p-focus','p-overlay-open','p-inputwrapper-focus');labelSpan.setAttribute('aria-expanded','true');positionPanel();}function closePanel(){panel.style.display='none';dd.classList.remove('p-focus','p-overlay-open','p-inputwrapper-focus');labelSpan.setAttribute('aria-expanded','false');}dd._pvClose=closePanel;dd._pvPosition=positionPanel;dd.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();if(dd.classList.contains('p-overlay-open'))closePanel();else openPanel();});labelSpan.addEventListener('keydown',function(e){if(e.key==='Enter'||e.key===' '||e.key==='ArrowDown'){e.preventDefault();if(!dd.classList.contains('p-overlay-open'))openPanel();}else if(e.key==='Escape')closePanel();});syncLabel();return{el:dd,setOptions:function(arr){var seen={},clean=[];(arr||[]).forEach(function(x){var s=String(x||'').trim();if(s&&!seen[s]){seen[s]=true;clean.push(s);}});clean.sort(natCmp);options=clean;syncLabel();if(dd.classList.contains('p-overlay-open'))rebuildItems();},isAllSelected:function(){return options.length===0||getCheckedList().length===options.length;},isAllowed:function(val){return options.length===0||isChecked(String(val||'').trim());},resetAll:function(){allMode=true;excluded={};included={};syncLabel();if(dd.classList.contains('p-overlay-open'))rebuildItems();}};};window.autoCommitHubitatAppInstall=function(appId,alreadyCommitted){if(!appId)return;var targetId=String(appId),flag='rc_install_committed_'+targetId;if(alreadyCommitted===true){try{localStorage.setItem(flag,'true');}catch(eA){}return;}try{if(localStorage.getItem(flag)==='true'||sessionStorage.getItem(flag)==='true')return;}catch(eS){}setTimeout(function(){try{var bp=new URLSearchParams(),form=document.querySelector('form[action*="/installedapp/"]')||byId('formApp')||document.querySelector('form'),fId=form?form.querySelector('input[name="id"]'):null;if(form&&(!fId||String(fId.value)===targetId)){new FormData(form).forEach(function(v,k){if(typeof v==='string')bp.append(k,v);});}bp.set('id',targetId);bp.set('formAction','update');if(!bp.get('_action_update'))bp.set('_action_update','Done');fetch('/installedapp/update/json',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded; charset=UTF-8','X-Requested-With':'XMLHttpRequest'},body:bp.toString()}).then(function(r){if(r&&r.ok){try{localStorage.setItem(flag,'true');sessionStorage.setItem(flag,'true');}catch(e2){}}}).catch(function(){});}catch(eC){}},150);};
"""
}

String getSharedCssBlock() {
  return getCachedStaticString("sharedCssBlock") {
    """
:root,[data-theme="light"],[data-hubitat-theme="light"]{--bg-primary:var(--surface-card,#ffffff);--text-primary:var(--text-color,#212529);--text-secondary:var(--text-color-secondary,#6c757d);--border-color:var(--surface-border,#dee2e6)}[data-theme="dark"],[data-hubitat-theme="dark"]{--bg-primary:var(--surface-card,#1e1e24);--text-primary:var(--text-color,#dedede);--text-secondary:var(--text-color-secondary,#9ca3af);--border-color:var(--surface-border,#383842)}.mdl-card{min-height:unset !important;height:auto !important;background:transparent !important;border:none !important;box-shadow:none !important;padding:0 !important;margin:0 !important;width:100% !important;max-width:100% !important;overflow:visible !important}.mdl-card__supporting-text,.mdl-grid:not(.rc-config-section-card){padding:0 !important;margin:0 !important;width:100% !important;max-width:100% !important;box-sizing:border-box !important;overflow:visible !important}.page-content,.content,.mdl-layout__content{padding-top:0 !important;margin-top:0 !important}.mdl-cell,[class*="mdl-cell--"]{padding-left:0 !important;padding-right:0 !important;margin:0 !important;width:100% !important;max-width:100% !important;box-sizing:border-box !important;overflow:visible !important}div[style*="pre-wrap"]{white-space:normal !important}.native-config-hidden{display:none !important;visibility:hidden !important;height:0 !important;margin:0 !important;padding:0 !important}a.p-button,a.p-button:hover,a.p-button:visited,.mdl-card a.p-button,.mdl-card a.p-button:hover,.mdl-card a.p-button:visited{text-decoration:none !important}.p-inputtext,.p-dropdown-label,.p-dropdown-item,.p-button,.p-component{font-family:var(--font-family,Roboto,Helvetica,Arial,sans-serif);font-size:1rem}input.p-inputtext{font-family:var(--font-family,Roboto,Helvetica,Arial,sans-serif) !important;font-size:1rem !important}.p-dropdown{cursor:pointer;user-select:none;display:inline-flex;align-items:center;position:relative}.p-dropdown .p-dropdown-label{flex:1 1 auto;width:1%;padding-right:0 !important;border:0 none !important;background:transparent !important;outline:none !important;box-shadow:none !important;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;cursor:pointer}.p-dropdown .p-dropdown-trigger{display:flex;align-items:center;justify-content:center;flex-shrink:0;width:2.5rem;color:var(--text-secondary)}.p-dropdown-panel .p-dropdown-items{margin:0 !important;padding:0.25rem 0 !important;list-style-type:none !important}.p-dropdown-panel .p-dropdown-item{cursor:pointer;padding:0.65rem 1rem;margin:0;border:0 none;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.rc-pv-dropdown-compact{width:auto !important;min-width:0 !important;max-width:215px !important;flex-shrink:0}.rc-pv-dropdown-compact .p-dropdown-label{width:auto !important;flex:0 1 auto !important;padding:0.32rem 0.15rem 0.32rem 0.75rem !important}.rc-pv-dropdown-compact .p-dropdown-trigger{width:1.85rem !important}.rc-pv-ms-header{display:flex;align-items:center;gap:0.6rem;padding:0.55rem 0.9rem;border-bottom:1px solid var(--border-color);cursor:pointer;user-select:none;font-weight:600;font-size:0.86rem;color:var(--text-primary)}.rc-pv-ms-header:hover{background:var(--surface-ground,rgba(128,128,128,0.08))}.rc-pv-ms-item{display:flex !important;align-items:center;gap:0.6rem;padding:0.5rem 0.9rem !important;font-size:0.88rem}.rc-pv-ms-chk{width:1.1rem;height:1.1rem;border-radius:0.25rem;border:1.5px solid var(--border-color);display:inline-flex;align-items:center;justify-content:center;flex-shrink:0;font-size:0.68rem;color:transparent;background:var(--bg-primary);transition:background-color 0.12s ease,border-color 0.12s ease}.rc-pv-ms-chk.is-checked{background:#0d6efd;border-color:#0d6efd;color:#ffffff}[data-theme="dark"] .rc-pv-ms-chk.is-checked,[data-hubitat-theme="dark"] .rc-pv-ms-chk.is-checked{background:#3b82f6;border-color:#3b82f6;color:#ffffff}.rc-pv-ms-lbl{flex:1 1 auto;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.rc-pv-ms-only{border:1px solid var(--border-color);background:var(--bg-primary);color:var(--text-secondary);border-radius:999px;font-size:0.68rem;font-weight:600;padding:0.1rem 0.45rem;cursor:pointer;opacity:0;transition:opacity 0.12s ease;flex-shrink:0;line-height:1.25}.rc-pv-ms-item:hover .rc-pv-ms-only{opacity:1}.rc-pv-ms-only:hover{color:var(--text-primary);border-color:rgba(13,110,253,0.5)}.rc-meta-pill{display:inline-flex;align-items:center;gap:0.3rem;font-size:0.75rem;font-weight:500;padding:0.18rem 0.55rem;border-radius:999px;white-space:nowrap;line-height:1.25;border:1px solid var(--border-color);background:var(--surface-ground,rgba(128,128,128,0.08));color:var(--text-primary);max-width:165px;overflow:hidden;text-overflow:ellipsis}.rc-meta-pill i{font-size:0.72rem;opacity:0.85;flex-shrink:0}.rc-meta-pill span{overflow:hidden;text-overflow:ellipsis}.rc-meta-type{background:rgba(13,110,253,0.09);border-color:rgba(13,110,253,0.25);color:#0d6efd}[data-theme="dark"] .rc-meta-type,[data-hubitat-theme="dark"] .rc-meta-type{background:rgba(59,130,246,0.18);border-color:rgba(96,165,250,0.32);color:#93c5fd}.rc-meta-room.is-unassigned{opacity:0.62;font-style:italic}.p-inputswitch.p-inputswitch-fixed-width{flex-shrink:0}.p-inputswitch .p-inputswitch-input{position:absolute;top:0;left:0;width:100%;height:100%;opacity:0;z-index:2;margin:0;padding:0;cursor:pointer}.rc-pv-switch-label{font-family:var(--font-family,Roboto,Helvetica,Arial,sans-serif);font-size:1rem;font-weight:400;color:var(--text-primary);line-height:1.4}.rc-help-trigger{position:relative;display:inline-flex;align-items:center;justify-content:center;color:var(--text-secondary);cursor:pointer;line-height:1;outline:none;overflow:visible !important;margin-left:0.35rem}.rc-help-trigger.p-button{margin-left:0}.rc-help-popup{visibility:hidden;opacity:0;position:absolute;left:0;bottom:calc(100%  +  8px);width:320px;max-width:82vw;background-color:var(--bg-primary);color:var(--text-primary);border:1px solid var(--border-color);border-radius:0.5rem;padding:0.65rem 0.85rem;font-size:0.85rem;font-weight:400;line-height:1.45;box-shadow:0 0.35rem 1rem rgba(0,0,0,0.22);z-index:99999;pointer-events:none;transition:opacity 0.15s ease,visibility 0.15s ease;white-space:normal;text-align:left}.rc-topbar-help-popup{left:auto !important;right:0 !important;bottom:auto !important;top:calc(100%  +  8px) !important;width:460px !important;max-width:90vw !important}.rc-help-trigger:hover .rc-help-popup,.rc-help-trigger:focus .rc-help-popup,.rc-help-trigger.rc-help-open .rc-help-popup{visibility:visible !important;opacity:1 !important;pointer-events:auto !important}details.hubitat-accordion{overflow:visible}details.hubitat-accordion>summary{cursor:pointer;padding:1.25rem;user-select:none;outline:none;display:flex;justify-content:space-between;align-items:center;list-style:none !important;font-size:1.25rem;font-weight:700;color:var(--text-primary)}details.hubitat-accordion>summary::-webkit-details-marker,details.hubitat-accordion>summary::marker{display:none !important;content:"" !important}details.hubitat-accordion[open]>summary{padding-bottom:0.75rem}.rc-accordion-body{padding:0 1.25rem 1.25rem 1.25rem;display:flex;flex-direction:column;gap:0.75rem;width:100%;box-sizing:border-box}.hubitat-summary-right{display:flex;align-items:center;gap:0.75rem;margin-left:auto}.hubitat-accordion-icon{font-size:0.875rem;color:var(--text-secondary);width:1rem;text-align:center;display:inline-flex;align-items:center;justify-content:center;flex-shrink:0;transition:transform 0.18s ease}details.hubitat-accordion[open]>summary>.hubitat-accordion-icon,details.hubitat-accordion[open]>summary>.hubitat-summary-right>.hubitat-accordion-icon{transform:rotate(180deg)}#subAppMgmtAccordion>.p-card-body{padding:1.25rem !important}.reliability-healthy-icon{background-color:rgba(25,135,84,0.14);color:#198754}[data-theme="dark"] .reliability-healthy-icon,[data-hubitat-theme="dark"] .reliability-healthy-icon{background-color:rgba(34,197,94,0.2);color:#4ade80}.reliability-attention-icon{background-color:rgba(220,53,69,0.14);color:#dc3545}[data-theme="dark"] .reliability-attention-icon,[data-hubitat-theme="dark"] .reliability-attention-icon{background-color:rgba(248,113,113,0.2);color:#f87171}.rc-modal-overlay{position:fixed;inset:0;height:100%;width:100%;left:0;top:0;display:none;align-items:center;justify-content:center;z-index:100000;pointer-events:auto}.rc-modal-overlay.rc-modal-open{display:flex !important}@keyframes rcSpin{to{transform:rotate(360deg)}}.rc-icon-spin{display:inline-block;animation:rcSpin 0.85s linear infinite}
"""
  }
}

String getParentAppCssBlock() {
  return getCachedStaticString("parentAppCssBlock") {
    """
.rc-export-date-range{display:flex;flex-wrap:wrap;align-items:center;gap:0.5rem;margin-top:0.65rem}.rc-export-date-label{font-weight:700;font-size:0.875rem;color:var(--text-primary);padding-left:0.25rem}
"""
  }
}

String renderSubAppManagementAccordionHtml(Integer subAppCount = 0, Boolean viewsLoaded = true) {
  String totalText = (viewsLoaded == false) ? "Loading..." : "${subAppCount} total"
  return """<div id="subAppMgmtAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3"><div class="p-card-body"><div class="p-card-caption"><div class="p-card-title"><div class="flex align-items-center justify-content-between gap-2"><span>Graph View Management</span><div class="hubitat-summary-right"><span id="subAppTotalCount" class="text-sm text-500 font-normal">${totalText}</span></div></div></div></div><div class="p-card-content"><div class="mb-3"><label class="font-bold pl-2 flex align-items-center mb-2"><span>Existing Graph Views</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Manage your saved Graph Views. Click a Graph View to configure graphs, preview live data, or copy fullscreen and SVG URLs.</span></span></label><div id="subAppListContainer" class="flex flex-column gap-2 w-full"></div></div><div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3"><div class="flex align-items-start gap-3 flex-1 min-w-0"><div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info"><i class="fa-regular fa-plus text-xl"></i></div><div class="flex-1 min-w-0"><label for="newSubAppNameInput" class="font-bold pl-2 flex align-items-center mb-1"><span>Create New Graph View</span><span class="rc-help-trigger" tabindex="0"><i class="fa-regular fa-circle-question"></i><span class="rc-help-popup">Enter a name for the new Graph View (or leave blank to auto-name), then click Save or Save and Open View.</span></span></label><input type="text" id="newSubAppNameInput" class="p-inputtext p-component w-full border-round-3xl" placeholder="Enter Graph View name..." aria-label="Enter Graph View name..."></div></div><div class="flex flex-wrap align-items-center gap-2 flex-shrink-0"><button type="button" id="saveNewSubAppBtn" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-plus"></span><span class="p-button-label">Save</span></button><button type="button" id="saveAndOpenNewSubAppBtn" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-arrow-up-right-from-square"></span><span class="p-button-label">Save and Open View</span></button></div></div></div></div></div>"""
}

String getStaticBottomAccordionsAndModalHtml() {
  return getCachedStaticString("staticBottomAccordionsAndModalHtml") {
    """<details id="advancedAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3 hubitat-accordion"><summary><div class="hubitat-summary-left"><span>Live Values</span></div><div class="hubitat-summary-right"><span class="text-sm text-500 font-normal">Last Read: <span id="lastReadVal">--</span></span><span id="accordionIcon" class="hubitat-accordion-icon"><i class="fa-regular fa-chevron-down"></i></span></div></summary><div class="rc-accordion-body"><div id="advancedContent"></div></div></details><details id="mgmtAccordion" class="p-card p-component border-1 surface-border border-round-lg shadow-none mb-3 hubitat-accordion"><summary><div class="hubitat-summary-left"><span>File Management</span></div><span id="mgmtAccordionIcon" class="hubitat-accordion-icon"><i class="fa-regular fa-chevron-down"></i></span></summary><div class="rc-accordion-body flex flex-column gap-3"><div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3"><div class="flex align-items-start gap-3 flex-1 min-w-0"><div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info"><i class="fa-regular fa-download text-xl"></i></div><div class="flex-1 min-w-0"><div class="font-semibold text-900 text-base">Export Device Data</div><p class="text-sm text-600 m-0 mt-1 line-height-3">Download recorded device data points.</p><div id="exportDateRangeGroup" class="rc-export-date-range" style="display:none;"><span class="rc-export-date-label">From</span><select id="exportDateFrom" class="p-inputtext p-component border-round-3xl"></select><span class="rc-export-date-label">To</span><select id="exportDateTo" class="p-inputtext p-component border-round-3xl"></select></div></div></div><div class="flex flex-wrap align-items-center gap-2 flex-shrink-0"><button id="exportJsonBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0" style="display:none;"><span class="p-button-icon p-button-icon-left fa-regular fa-file-code"></span><span class="p-button-label">Export to JSON</span></button><button id="exportCsvBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0" style="display:none;"><span class="p-button-icon p-button-icon-left fa-regular fa-file-csv"></span><span class="p-button-label">Export to CSV</span></button></div></div><div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3"><div class="flex align-items-start gap-3 flex-1 min-w-0"><div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info"><i class="fa-regular fa-upload text-xl"></i></div><div class="flex-1 min-w-0"><div class="font-semibold text-900 text-base">Import Device Data</div><p class="text-sm text-600 m-0 mt-1 line-height-3">Upload external JSON or CSV device files. Note: If duplicate entries exist, existing entries on Hubitat will be overwritten with the entries from the imported file.</p></div></div><div class="flex flex-wrap align-items-center gap-2 flex-shrink-0"><button id="importJsonBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-file-code"></span><span class="p-button-label">Import from JSON</span></button><button id="importCsvBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span class="p-button-icon p-button-icon-left fa-regular fa-file-csv"></span><span class="p-button-label">Import from CSV</span></button><input type="file" id="importJsonFileInput" accept=".json" style="display:none;"><input type="file" id="importCsvFileInput" accept=".csv" style="display:none;"></div></div><div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3"><div class="flex align-items-start gap-3 flex-1 min-w-0"><div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info"><i class="fa-regular fa-database text-xl"></i></div><div class="flex-1 min-w-0"><div class="font-semibold text-900 text-base">Backfill Device History from Hubitat</div><p class="text-sm text-600 m-0 mt-1 line-height-3">Import existing historical device events stored in Hubitat's database for all currently selected sensors into daily device log files (non-destructive merge).</p><div id="importDeviceHistoryError" class="text-sm mt-2 font-semibold" style="display:none;color:var(--red-500,#dc3545);"></div></div></div><div class="flex flex-wrap align-items-center gap-2 flex-shrink-0"><button id="importDeviceHistoryBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0"><span id="importDeviceHistoryBtnIcon" class="p-button-icon p-button-icon-left fa-regular fa-clock-rotate-left"></span><span id="importDeviceHistoryBtnLabel" class="p-button-label">Backfill device history</span></button></div></div><div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3"><div class="flex align-items-start gap-3 flex-1 min-w-0"><div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem reliability-healthy-icon"><i class="fa-regular fa-folder-open text-xl"></i></div><div class="flex-1 min-w-0"><div class="font-semibold text-900 text-base">Hubitat File Manager</div><p class="text-sm text-600 m-0 mt-1 line-height-3">Browse and manage stored device log files.</p></div></div><div class="flex flex-wrap align-items-center gap-2 flex-shrink-0"><a href="/hub/fileManager" target="_blank" class="p-button p-component reliability-action-button p-button-rounded px-3 white-space-nowrap flex-shrink-0 no-underline"><span class="p-button-icon p-button-icon-left fa-regular fa-folder-open"></span><span class="p-button-label">View File Manager</span></a></div></div><div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3"><div class="flex align-items-start gap-3 flex-1 min-w-0"><div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-danger"><i class="fa-regular fa-triangle-exclamation text-xl"></i></div><div class="flex-1 min-w-0"><div class="font-semibold text-900 text-base">Reset Storage</div><p class="text-sm text-600 m-0 mt-1 line-height-3">Permanently delete all historical device files and reset active log caches.</p></div></div><div class="flex flex-wrap align-items-center gap-2 flex-shrink-0"><button id="clearDataBtn" type="button" class="p-button p-component reliability-action-button p-button-rounded p-button-danger px-3 white-space-nowrap flex-shrink-0" style="display:none;"><span class="p-button-icon p-button-icon-left fa-regular fa-trash-can"></span><span class="p-button-label">Clear All Data</span></button></div></div></div></details><div id="rcConfirmModal" class="p-dialog-mask p-component-overlay p-component-overlay-enter rc-modal-overlay"><div class="p-dialog p-component p-confirm-dialog hubitat-confirm-dialog" role="alertdialog" aria-labelledby="rcConfirmModalTitleText" aria-modal="true" style="display:flex;flex-direction:column;pointer-events:auto;"><div class="p-dialog-header"><span id="rcConfirmModalTitleText" class="p-dialog-title">Confirmation</span><div class="p-dialog-header-icons"><button id="rcConfirmModalCloseBtn" class="p-dialog-header-icon p-dialog-header-close p-link" aria-label="Close" type="button"><i class="fa-regular fa-xmark"></i></button></div></div><div class="p-dialog-content"><span id="rcConfirmModalIcon" class="fa-regular fa-triangle-exclamation p-confirm-dialog-icon"></span><span id="rcConfirmModalBody" class="p-confirm-dialog-message">Are you sure?</span></div><div class="p-dialog-footer"><button id="rcConfirmModalCancelBtn" class="p-button p-component p-confirm-dialog-reject p-button-primary" type="button" aria-label="No" autofocus=""><span class="p-button-label">No</span></button><button id="rcConfirmModalConfirmBtn" class="p-button p-component p-confirm-dialog-accept p-button-text" type="button" aria-label="Yes"><span id="rcConfirmModalConfirmText" class="p-button-label">Yes</span></button></div></div></div>"""
  }
}

String getParentDashboardBundleJs() {
  return getCachedStaticString("parentDashboardBundleJs") {
    StringBuilder b = new StringBuilder(32768)
    b.append(getSharedJsPrelude())
    b.append("\nwindow._rcMountDeviceParentDashboard_${STATIC_BUNDLE_VERSION}=function(boot){\n")
    b.append("if(boot&&boot.hubTimeZone)window._rcHubTimeZone=boot.hubTimeZone;\n")
    b.append("""var DashboardApp=Object.assign({appId:'0',isParentMainPage:true,installCommitted:false,dataRevision:1,viewsLoaded:true,loadedDataPoints:[],currentPreset:'custom',currentFromDate:'',currentToDate:'',storageKey:function(k){return 'rc_device_'+this.appId+'_'+k;},init:function(){var self=this,liveAccEl=byId('advancedAccordion'),mgmtAccEl=byId('mgmtAccordion');if(liveAccEl)liveAccEl.open=false;if(mgmtAccEl)mgmtAccEl.open=false;this.setupAccordionToggles([{id:'advancedAccordion',icon:'accordionIcon'},{id:'mgmtAccordion',icon:'mgmtAccordionIcon'}]);if(liveAccEl)liveAccEl.addEventListener('toggle',function(){if(liveAccEl.open){if(self.renderAdvancedContent)self.renderAdvancedContent(self.liveMetrics);self.fetchLivePoint();}});this.applyThemeAttribute('auto');this.setupHubitatThemeObserver();this.setupSubAppManagement();if(this.availableDates&&this.availableDates.length>0){this.currentFromDate=this.availableDates[0];this.currentToDate=this.availableDates[this.availableDates.length-1];}this.updateVisibilityAndRender();if(window.initHubitatPrimeDropdowns)window.initHubitatPrimeDropdowns(document);this.setupActionButtons();this.startLivePolling();this.setupVisibilityListener();this.setupSyntheticProxy();if(window.autoCommitHubitatAppInstall){window.autoCommitHubitatAppInstall(this.appId,this.installCommitted);var vm=this.savedViews||{};Object.keys(vm).forEach(function(cid){window.autoCommitHubitatAppInstall(cid,Boolean(vm[cid]&&vm[cid].installCommitted));});}},""")
    b.append(getSharedDataAndLiveJs())
    b.append(getParentManagementJs())
    b.append(getDashboardActionJs())
    b.append("},boot||{});window.DashboardApp=DashboardApp;DashboardApp.init();};")
    b.toString()
  }
}

String renderBottomAccordionsHtml(Map<String, String> metricOptions, List<String> availableDates, Map liveMetrics, List<String> fileList, Map preloadedViews = null, Boolean viewsLoaded = true, Map<String, String> prebuiltUnits = null) {
  String rawTok = (state.accessToken ?: "").toString()
  String tokenEnc = URLEncoder.encode(rawTok, "UTF-8")
  String apiFilePath = "/apps/api/${app.id}/api/file?access_token=${tokenEnc}"
  String apiFilesBatchPath = "/apps/api/${app.id}/api/filesBatch?access_token=${tokenEnc}"
  String apiLivePath = "/apps/api/${app.id}/api/live?access_token=${tokenEnc}"
  String apiClearPath = "/apps/api/${app.id}/api/clear?access_token=${tokenEnc}"
  String apiUploadPath = "/apps/api/${app.id}/api/uploadMetricFile?access_token=${tokenEnc}"
  String apiImportDeviceHistoryPath = "/apps/api/${app.id}/api/importDeviceHistory?access_token=${tokenEnc}"
  String apiImportDeviceHistoryStatusPath = "/apps/api/${app.id}/api/importDeviceHistoryStatus?access_token=${tokenEnc}"
  String apiListViewsPath = "/apps/api/${app.id}/api/views/list?access_token=${tokenEnc}"
  String apiSaveViewPath = "/apps/api/${app.id}/api/views/save?access_token=${tokenEnc}"
  String apiDeleteViewPath = "/apps/api/${app.id}/api/views/delete?access_token=${tokenEnc}"

  Boolean collectionDisabled = isAppDisabled()
  String appIdStr = app.id.toString()
  String tzId = ((location.timeZone ?: TimeZone.getDefault()).ID ?: "UTC").toString().replace("'", "")
  Map savedViews = (preloadedViews != null) ? preloadedViews : (hasCachedChildViewsSummary() ? (getChildViewsSummaryMap(false) ?: [:]) : [:])
  Boolean initialViewsLoaded = (viewsLoaded != false)
  List<String> pendingLines = getBufferedLinesForToday()
  Map<String, String> metricUnits = (prebuiltUnits != null) ? prebuiltUnits : buildActiveMetricUnits()
  Integer dataRev = getDataRevision()

  String bootJson = safeInlineJson([
    appId                            : appIdStr,
    parentId                         : appIdStr,
    hubTimeZone                      : tzId,
    isParentMainPage                 : true,
    installCommitted                 : (state.installCommitted == true),
    dataRevision                     : dataRev,
    apiFilePath                      : apiFilePath,
    apiFilesBatchPath                : apiFilesBatchPath,
    apiLivePath                      : apiLivePath,
    apiClearPath                     : apiClearPath,
    apiUploadPath                    : apiUploadPath,
    apiImportDeviceHistoryPath       : apiImportDeviceHistoryPath,
    apiImportDeviceHistoryStatusPath : apiImportDeviceHistoryStatusPath,
    apiListViewsPath                 : apiListViewsPath,
    apiSaveViewPath                  : apiSaveViewPath,
    apiDeleteViewPath                : apiDeleteViewPath,
    metricOptions                    : metricOptions,
    metricUnits                      : metricUnits,
    availableDates                   : availableDates,
    liveMetrics                      : liveMetrics,
    fileList                         : fileList,
    savedViews                       : savedViews,
    viewsLoaded                      : initialViewsLoaded,
    pendingLines                     : pendingLines,
    collectionDisabled               : collectionDisabled
  ])

  StringBuilder sb = new StringBuilder(8192)
  sb.append(renderSubAppManagementAccordionHtml(savedViews ? savedViews.size() : 0, initialViewsLoaded))
  sb.append(getStaticBottomAccordionsAndModalHtml())

  String mountFn = "_rcMountDeviceParentDashboard_${STATIC_BUNDLE_VERSION}"
  if (rawTok) {
    String jsUrl = "/apps/api/${appIdStr}/api/asset?k=parent_js&v=${STATIC_BUNDLE_VERSION}&access_token=${tokenEnc}"
    sb.append("""<script>(function(){var b=${bootJson},fn='${mountFn}',u='${jsUrl}';if(typeof window[fn]==='function'){window[fn](b);return;}var s=document.createElement('script');s.src=u;s.async=false;s.onload=function(){if(typeof window[fn]==='function')window[fn](b);};document.head.appendChild(s);})();</script>""")
  } else {
    sb.append("<script>(function(){")
    sb.append(getParentDashboardBundleJs())
    sb.append("\nwindow['${mountFn}'](${bootJson});})();</script>")
  }
  return sb.toString()
}

String getSharedDataAndLiveJs() {
  return getCachedStaticString("sharedDataAndLiveJs") {
    """
formatLocalDateStr:function(dtObj){var d=dtObj||new Date();var ts=d.getTime();var offsetMs=this.getHubTzOffsetMs?this.getHubTzOffsetMs(ts):-(d.getTimezoneOffset()*60000);var adj=new Date(ts+offsetMs);var y=adj.getUTCFullYear();var m=adj.getUTCMonth()+1;var day=adj.getUTCDate();return y+'-'+(m<10?'0'+m:m)+'-'+(day<10?'0'+day:day);},getHubTzOffsetMs:function(epochMs){var hourKey=Math.floor(epochMs /3600000);if(!this._tzOffsetCache)this._tzOffsetCache={};var cached=this._tzOffsetCache[hourKey];if(cached!==undefined)return cached;var offsetMs=-(new Date(epochMs).getTimezoneOffset()*60000);
var tzId=this.hubTimeZone||window._rcHubTimeZone;if(tzId&&typeof Intl!=='undefined'&&Intl.DateTimeFormat){try{if(!this._hubDtf||this._hubDtfTz!==tzId){this._hubDtfTz=tzId;this._hubDtf=new Intl.DateTimeFormat('en-US',{timeZone:tzId,year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',second:'2-digit',hour12:false});}var parts=this._hubDtf.formatToParts(new Date(epochMs));var p={};for(var i=0;i<parts.length;i++)p[parts[i].type]=parts[i].value;var hr=Number(p.hour);if(hr===24)hr=0;var asUtc=Date.UTC(Number(p.year),Number(p.month)-1,Number(p.day),hr,Number(p.minute),Number(p.second));
var baseSec=Math.floor(epochMs /1000)*1000;offsetMs=asUtc-baseSec;}catch(eTz){}}this._tzOffsetCache[hourKey]=offsetMs;return offsetMs;},formatEpochToHubTime:function(epochMs){if(!epochMs)return '';var offsetMs=this.getHubTzOffsetMs(epochMs);var adj=new Date(epochMs+offsetMs);var m=adj.getUTCMonth()+1;var d=adj.getUTCDate();var hh=adj.getUTCHours();var mm=adj.getUTCMinutes();return(m<10?'0'+m:m)+'/'+(d<10?'0'+d:d)+' '+(hh<10?'0'+hh:hh)+':'+(mm<10?'0'+mm:mm);},formatNumber:function(num){if(num===undefined||num===null||isNaN(num))return '0';return Number(num).toLocaleString(undefined,{minimumFractionDigits:0,maximumFractionDigits:2}
);},getDeviceAttrFromKey:function(k){var m=String(k||'').match(/^s_[^_]+_(.+)\$/);return m?m[1]:String(k||'');},getBinaryMeta:function(k){var attr=this.getDeviceAttrFromKey?this.getDeviceAttrFromKey(k):String(k||'');var map={acceleration:['Inactive','Active'],carbonMonoxide:['Clear','Detected'],contact:['Closed','Open'],lock:['Locked','Unlocked'],motion:['Inactive','Active'],presence:['Not Present','Present'],shock:['Clear','Detected'],smoke:['Clear','Detected'],sound:['Not Detected','Detected'],switch:['Off','On'],thermostatOperatingState:['Idle','Active'],valve:['Closed','Open'],water:['Dry','Wet']};return map[attr]||null;},getDefaultIcon:function(k){var attr=this.getDeviceAttrFromKey?this.getDeviceAttrFromKey(k):String(k||'');var icons={acceleration:'fa-wave-pulse',airQualityIndex:'fa-wind',amperage:'fa-gauge-high',battery:'fa-battery-three-quarters',carbonDioxide:'fa-cloud',carbonMonoxide:'fa-triangle-exclamation',contact:'fa-door-open',energy:'fa-plug',humidity:'fa-droplet',illuminance:'fa-lightbulb',lock:'fa-lock',motion:'fa-person-walking',power:'fa-bolt',presence:'fa-location-dot',pressure:'fa-gauge',shock:'fa-burst',smoke:'fa-fire',sound:'fa-volume-high',switch:'fa-power-off',temperature:'fa-temperature-half',thermostatOperatingState:'fa-sliders',ultravioletIndex:'fa-sun',valve:'fa-wave-square',voltage:'fa-bolt-lightning',water:'fa-faucet-drip'};return icons[attr]||'fa-chart-line';
},detectHubitatTheme:function(){try{var checkElFlags=function(el){if(!el)return null;if(el.getAttribute('data-hubitat-theme')==='dark')return 'dark';if(el.getAttribute('data-hubitat-theme')==='light')return 'light';var cls=(el.className&&typeof el.className==='string')?el.className.toLowerCase():'';if(cls.indexOf('dark')!==-1||el.getAttribute('data-bs-theme')==='dark')return 'dark';return null;};var docEl=document.documentElement;var bodyEl=document.body;var docFlag=checkElFlags(docEl)||checkElFlags(bodyEl);if(docFlag)return docFlag;try{if(window.parent&&window.parent!==window&&window.parent.document){var pFlag=checkElFlags(window.parent.document.documentElement)||checkElFlags(window.parent.document.body);
if(pFlag)return pFlag;}}catch(eParent){}var darkLinks=document.querySelectorAll('link[rel="stylesheet"][href*="dark"], style[id*="dark"]');if(darkLinks&&darkLinks.length>0)return 'dark';var lsKeys=['darkMode','theme','he_theme','hubitat_theme','uiMode','colorScheme'];for(var k=0;k<lsKeys.length;k++){var lsVal=localStorage.getItem(lsKeys[k]);if(lsVal){var v=String(lsVal).toLowerCase();if(v==='true'||v==='dark'||v.indexOf('dark')!==-1)return 'dark';if(v==='false'||v==='light')return 'light';}}var getLum=function(colorStr){if(!colorStr||colorStr==='transparent'||colorStr==='rgba(0, 0, 0, 0)')return null;
var m=colorStr.match(/rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)(?:,\\s*([\\d.]+))?\\)/);if(!m)return null;if(m[4]!==undefined&&parseFloat(m[4])<0.2)return null;var r=parseInt(m[1],10),g=parseInt(m[2],10),b=parseInt(m[3],10);return(0.299*r)+(0.587*g)+(0.114*b);};var candidates=[];var selList=['body','html','main','.mdl-layout__content','.page-content','.content','.mdl-layout','.wrapper','#app'];for(var s=0;s<selList.length;s++){var found=document.querySelector(selList[s]);if(found&&candidates.indexOf(found)===-1)candidates.push(found);}try{if(window.parent&&window.parent!==window&&window.parent.document){if(window.parent.document.body)candidates.push(window.parent.document.body);
if(window.parent.document.documentElement)candidates.push(window.parent.document.documentElement);}}catch(eP2){}for(var i=0;i<candidates.length;i++){var el=candidates[i];if(!el)continue;var cs=window.getComputedStyle(el);var bgLum=getLum(cs?cs.backgroundColor:'');if(bgLum!==null&&bgLum<128)return 'dark';}if(bodyEl){var bodyCs=window.getComputedStyle(bodyEl);var fgLum=getLum(bodyCs?bodyCs.color:'');if(fgLum!==null&&fgLum>150)return 'dark';}}catch(e){}return(window.matchMedia&&window.matchMedia('(prefers-color-scheme: dark)').matches)?'dark':'light';
},applyThemeAttribute:function(themePref){var resolved=(themePref==='dark'||themePref==='light')?themePref:(this.detectHubitatTheme?this.detectHubitatTheme():((window.matchMedia&&window.matchMedia('(prefers-color-scheme: dark)').matches)?'dark':'light'));if(document.documentElement.getAttribute('data-theme')!==resolved){document.documentElement.setAttribute('data-theme',resolved);}if((themePref==='dark'||themePref==='light')&&document.documentElement.getAttribute('data-hubitat-theme')!==resolved){document.documentElement.setAttribute('data-hubitat-theme',resolved);
}return resolved;},setupAccordionToggles:function(accList){accList.forEach(function(item){var el=document.getElementById(item.id);var icon=document.getElementById(item.icon);if(!el)return;if(icon&&!icon.querySelector('i'))icon.innerHTML='<i class="fa-regular fa-chevron-down"></i>';});if(!window._rcHelpTriggersBound){window._rcHelpTriggersBound=true;document.addEventListener('click',function(e){var trig=e.target&&e.target.closest?e.target.closest('.rc-help-trigger'):null;var inPopup=e.target&&e.target.closest?e.target.closest('.rc-help-popup'):null;
if(inPopup)return;var allTrigs=document.querySelectorAll('.rc-help-trigger.rc-help-open');if(trig){e.preventDefault();e.stopPropagation();var wasOpen=trig.classList.contains('rc-help-open');allTrigs.forEach(function(t){t.classList.remove('rc-help-open');});if(wasOpen){if(typeof trig.blur==='function')trig.blur();}else{trig.classList.add('rc-help-open');}}else{allTrigs.forEach(function(t){t.classList.remove('rc-help-open');});}});document.addEventListener('keydown',function(e){if(e.key==='Escape'){document.querySelectorAll('.rc-help-trigger.rc-help-open').forEach(function(t){t.classList.remove('rc-help-open');
if(typeof t.blur==='function')t.blur();});}});}},isHtmlResponseText:function(txt){if(!txt)return false;var s=String(txt).trim().slice(0,120).toLowerCase();return s.indexOf('<!doctype')!==-1||s.indexOf('<html')!==-1||s.indexOf('<head')!==-1||s.indexOf('<body')!==-1;},fetchDateMetricText:async function(d,bustCache){var self=this;var gzName='rc_device_metrics_'+d+'.json.gz';var rawName='rc_device_metrics_'+d+'.json';var hasGz=self.fileList&&(self.fileList.indexOf(gzName)!==-1);var hasRaw=self.fileList&&(self.fileList.indexOf(rawName)!==-1);if(!hasGz&&!hasRaw&&!self.apiFilePath)return '';
if(window._rcUseApiFileFallback===undefined){try{window._rcUseApiFileFallback=(sessionStorage.getItem('rc_use_api_file_fallback')==='1');}catch(eSs){window._rcUseApiFileFallback=false;}}
if(!window._rcUseApiFileFallback&&(hasGz||hasRaw)){var url=hasGz?('/local/'+gzName):('/local/'+rawName);var fetchUrl=bustCache?(url+'?t='+Date.now()):(url+'?rev='+encodeURIComponent(self.dataRevision||1));try{var resp=await fetch(fetchUrl);var cType=(resp.headers&&resp.headers.get)?(resp.headers.get('content-type')||'').toLowerCase():'';if(resp.ok&&!resp.redirected&&cType.indexOf('text/html')===-1){var text='';if(url.endsWith('.gz')){var ds=new DecompressionStream('gzip');var decompressedStream=resp.body.pipeThrough(ds);text=await new Response(decompressedStream).text();}else{text=await resp.text();
}if(text&&!self.isHtmlResponseText(text)){return text;}}window._rcUseApiFileFallback=true;try{sessionStorage.setItem('rc_use_api_file_fallback','1');}catch(eS1){}}catch(eLocal){window._rcUseApiFileFallback=true;try{sessionStorage.setItem('rc_use_api_file_fallback','1');}catch(eS2){}}}if(self.apiFilePath){try{var sep=self.apiFilePath.indexOf('?')!==-1?'&':'?';var cacheParam=bustCache?('&t='+Date.now()):('&rev='+encodeURIComponent(self.dataRevision||1));var apiUrl=self.apiFilePath+sep+'date='+encodeURIComponent(d)+cacheParam;var apiResp=await fetch(apiUrl);if(apiResp.ok&&!apiResp.redirected){var apiText=await apiResp.text();if(apiText&&!self.isHtmlResponseText(apiText)){return apiText;}}}catch(eApi){}}return '';},fetchBatchDateMetrics:async function(datesArr,rawOutMap){var self=this;if(!self.apiFilesBatchPath||!Array.isArray(datesArr)||datesArr.length===0)return false;try{var sep=self.apiFilesBatchPath.indexOf('?')!==-1?'&':'?';var batchUrl=self.apiFilesBatchPath+sep+'dates='+encodeURIComponent(datesArr.join(','))+'&rev='+encodeURIComponent(self.dataRevision||1);var resp=await fetch(batchUrl);if(!resp.ok||resp.redirected)return false;var rawTxt=await resp.text();if(!rawTxt||self.isHtmlResponseText(rawTxt))return false;var payload=JSON.parse(rawTxt);if(!payload||!payload.success||!payload.files||typeof payload.files!=='object')return false;if(payload.rev)self.dataRevision=payload.rev;var appNs='dev_'+String(self.parentId||self.appId||'0')+'_r',revPrefix=appNs+String(self.dataRevision||1)+'_' ,pk=self.getAllowedParseKeys(),fCachePrefix=revPrefix+pk.sig+'_';window._rcDateRawCache=window._rcDateRawCache||{};window._rcDateFileCache=window._rcDateFileCache||{};for(var i=0;i<datesArr.length;i++){var d=datesArr[i],fTxt=typeof payload.files[d]==='string'?payload.files[d]:'';window._rcDateRawCache[revPrefix+d]=fTxt;window._rcDateFileCache[fCachePrefix+d]=fTxt?self.parseMetricContent(fTxt):[];if(rawOutMap)rawOutMap[revPrefix+d]=fTxt;}return true;}catch(eBatch){return false;}},_idbOpen:function(){if(window._rcGraphIdbPromise!==undefined)return window._rcGraphIdbPromise;if(typeof indexedDB==='undefined'||!indexedDB){window._rcGraphIdbPromise=Promise.resolve(null);return window._rcGraphIdbPromise;}window._rcGraphIdbPromise=new Promise(function(resolve){var settled=false,timer=setTimeout(function(){if(!settled){settled=true;resolve(null);}},450);try{var req=indexedDB.open('rc_graph_day_cache_v1',1);req.onupgradeneeded=function(ev){try{var db=ev.target.result;if(!db.objectStoreNames.contains('days'))db.createObjectStore('days');}catch(eU){}};req.onsuccess=function(ev){if(!settled){settled=true;clearTimeout(timer);resolve(ev.target.result||null);}};req.onerror=function(){if(!settled){settled=true;clearTimeout(timer);resolve(null);}};req.onblocked=function(){if(!settled){settled=true;clearTimeout(timer);resolve(null);}};}catch(eO){if(!settled){settled=true;clearTimeout(timer);resolve(null);}}});return window._rcGraphIdbPromise;},_idbGetMany:async function(keys){if(!keys||keys.length===0)return{};var db=await this._idbOpen();if(!db)return{};return new Promise(function(resolve){var out={},pending=keys.length,done=false;function finish(){if(!done){done=true;resolve(out);}}try{var tx=db.transaction('days','readonly'),st=tx.objectStore('days');tx.onabort=finish;tx.onerror=finish;for(var i=0;i<keys.length;i++){(function(k){var r=st.get(k);r.onsuccess=function(){if(typeof r.result==='string')out[k]=r.result;if(--pending<=0)finish();};r.onerror=function(){if(--pending<=0)finish();};})(keys[i]);}}catch(eTx){finish();}});},_idbPutMany:async function(entries,appPrefix,keepPrefix){var ks=entries?Object.keys(entries):[];if(ks.length===0)return;var db=await this._idbOpen();if(!db)return;try{var tx=db.transaction('days','readwrite'),st=tx.objectStore('days');for(var i=0;i<ks.length;i++){st.put(entries[ks[i]],ks[i]);}if(appPrefix&&keepPrefix&&!window['_rcIdbPruned_'+keepPrefix]&&typeof IDBKeyRange!=='undefined'){window['_rcIdbPruned_'+keepPrefix]=true;var rng=IDBKeyRange.bound(appPrefix,appPrefix+String.fromCharCode(65535)),curReq=st.openCursor(rng);curReq.onsuccess=function(ev){var cur=ev.target.result;if(cur){var ck=String(cur.key||'');if(ck.indexOf(keepPrefix)!==0){try{cur.delete();}catch(eD){}}cur.continue();}};}}catch(eW){}},getPointProto:function(){if(!this._ptProto){var appRef=this,p={};Object.defineProperty(p,'time',{get:function(){return this._t!==undefined?this._t:(this._t=appRef.formatEpochToHubTime(this.epoch));},set:function(v){this._t=v;},enumerable:true,configurable:true});this._ptProto=p;}return this._ptProto;},getAllowedParseKeys:function(){if(this.isParentMainPage)return{sig:'all',map:null};if(Array.isArray(this.activeMetrics)&&!this.childId){var m={},s=this.activeMetrics.slice().sort();for(var i=0;i<s.length;i++)m[s[i]]=true;return{sig:'vis:'+s.join(','),map:m};}if(this.metricOptions&&typeof this.metricOptions==='object'){var ok=Object.keys(this.metricOptions);return{sig:'opt:'+ok.length,map:this.metricOptions};}return{sig:'all',map:null};},fetchLivePoint:async function(){var self=this;
if(self.collectionDisabled||!self.apiLivePath)return;var liveAcc=document.getElementById('advancedAccordion');var isLiveAccOpen=Boolean(liveAcc&&liveAcc.open);if(self.isParentMainPage&&!isLiveAccOpen)return;try{var sep=self.apiLivePath.indexOf('?')!==-1?'&':'?';var sinceParam='';if(!self.isParentMainPage&&Array.isArray(self.loadedDataPoints)&&self.loadedDataPoints.length>0){var lastEp=Number(self.loadedDataPoints[self.loadedDataPoints.length-1].epoch||0);if(lastEp>0)sinceParam='&since='+encodeURIComponent(lastEp);}var resp=await fetch(self.apiLivePath+sep+'t='+Date.now()+sinceParam);
if(!resp.ok||resp.redirected)return;var rawText=await resp.text();if(!rawText||self.isHtmlResponseText(rawText))return;var data=JSON.parse(rawText);if(data&&data.success&&data.liveMetrics){self.liveMetrics=Object.assign(self.liveMetrics||{},data.liveMetrics);if(Array.isArray(data.pendingLines)){self.pendingLines=data.pendingLines;}if(self.renderAdvancedContent)self.renderAdvancedContent(self.liveMetrics);if(!self.isParentMainPage&&self.onLivePointPolled){await self.onLivePointPolled(self.liveMetrics.lastRead||'--',Array.isArray(data.recentLines)?data.recentLines:[]);
}}}catch(e){}},startLivePolling:function(){var self=this;if(self.renderAdvancedContent)self.renderAdvancedContent(self.liveMetrics);if(self.collectionDisabled)return;var liveAcc=document.getElementById('advancedAccordion');if(liveAcc&&liveAcc.open){setTimeout(function(){self.fetchLivePoint();},50);}if(window._rcPollingTimer)clearInterval(window._rcPollingTimer);window._rcPollingTimer=setInterval(function(){if(!document.hidden)self.fetchLivePoint();},60000);},setupVisibilityListener:function(){var self=this;if(window._rcVisibilityHandler)document.removeEventListener('visibilitychange',window._rcVisibilityHandler);
window._rcVisibilityHandler=function(){if(!document.hidden)self.fetchLivePoint();};document.addEventListener('visibilitychange',window._rcVisibilityHandler);},normalizePoint:function(raw){if(!raw)return null;var epoch=raw.epoch!==undefined?Number(raw.epoch):(raw.e!==undefined?Number(raw.e):0);if(!epoch)return null;var out=Object.create(this.getPointProto());out.epoch=epoch;if(raw.time||raw.t)out._t=String(raw.time||raw.t);var allow=this._activeAllowMap||null;for(var k in raw){if(Object.prototype.hasOwnProperty.call(raw,k)&&(!allow||allow[k])&&/^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+\$/.test(k)){var v=raw[k];if(v!==undefined&&v!==null&&v!==''&&!isNaN(v)){out[k]=Number(v);}}}return out;},parseColumnarMetricObj:function(obj){if(!obj||obj.v!==2||!Array.isArray(obj.e))return[];var n=obj.e.length;if(n===0)return[];var defaultScale=Number(obj.s)||100,keyScales=(obj.ks&&typeof obj.ks==='object')?obj.ks:null,result=new Array(n),eArr=obj.e,deviceKeys=[],scalesByKey={},curVals={},allow=this._activeAllowMap||null,proto=this.getPointProto();for(var k in obj){if(Object.prototype.hasOwnProperty.call(obj,k)&&(!allow||allow[k])&&/^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+\$/.test(k)&&Array.isArray(obj[k])){deviceKeys.push(k);scalesByKey[k]=(keyScales&&Number(keyScales[k])>0)?Number(keyScales[k]):defaultScale;curVals[k]=0;}}var curE=0,dLen=deviceKeys.length;for(var i=0;i<n;i++){curE+=(eArr[i]||0);var pt=Object.create(proto);pt.epoch=curE;for(var sIdx=0;sIdx<dLen;sIdx++){var sk=deviceKeys[sIdx],deltaItem=obj[sk][i];if(deltaItem!==null&&deltaItem!==undefined){curVals[sk]+=Number(deltaItem);var kScale=scalesByKey[sk];pt[sk]=(kScale===1)?curVals[sk]:(curVals[sk]/kScale);}}result[i]=pt;}return result;},parseMetricContent:function(text){var self=this;var trimmed=text?text.trim():'';if(!trimmed)return[];var pk=self.getAllowedParseKeys?self.getAllowedParseKeys():{sig:'all',map:null};self._activeAllowMap=pk.map;if(trimmed.startsWith('{"v":2')){try{var colObj=JSON.parse(trimmed);
if(colObj&&colObj.v===2&&Array.isArray(colObj.e)){return self.parseColumnarMetricObj(colObj);}}catch(eCol){}}var jsonList=[];if(trimmed.startsWith('[')){try{var parsedArr=JSON.parse(trimmed);if(Array.isArray(parsedArr)){for(var i=0;i<parsedArr.length;i++){var normArr=self.normalizePoint(parsedArr[i]);if(normArr)jsonList.push(normArr);}return jsonList;}}catch(eArr){}}var lines=trimmed.split(/\\r?\\n/);for(var j=0;j<lines.length;j++){var l=lines[j].trim();if(l.endsWith(','))l=l.slice(0,-1).trim();if(l.length>0&&l.startsWith('{')&&l.endsWith('}')){try{var obj=JSON.parse(l);
if(obj&&obj.v===2&&Array.isArray(obj.e)){var expanded=self.parseColumnarMetricObj(obj);for(var k=0;k<expanded.length;k++)jsonList.push(expanded[k]);}else{var norm=self.normalizePoint(obj);if(norm)jsonList.push(norm);}}catch(err){}}}return jsonList;},loadSelectedDateFiles:async function(){var self=this;var todayStr=self.formatLocalDateStr(new Date());var seedLiveSnapshot=function(arr){if(self.isParentMainPage||!self.liveMetrics||!self.liveMetrics.lastRead||self.liveMetrics.lastRead==='--')return;var snap=Object.create(self.getPointProto());snap.epoch=Date.now();snap._t=self.liveMetrics.lastRead;var hasAny=false;for(var mk in self.liveMetrics){if(Object.prototype.hasOwnProperty.call(self.liveMetrics,mk)&&/^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+\$/.test(mk)){var lv=self.liveMetrics[mk];if(lv!==undefined&&lv!==null&&!isNaN(lv)){snap[mk]=Number(lv);hasAny=true;}}}if(!hasAny)return;var lastIt=arr.length>0?arr[arr.length-1]:null;if(lastIt&&lastIt.time===snap.time){arr[arr.length-1]=Object.assign(Object.create(self.getPointProto()),snap,lastIt);}else if(arr.length===0||snap.epoch>(lastIt.epoch||0)){arr.push(snap);}};if(!self.availableDates||self.availableDates.length===0){var initPts=[];if(Array.isArray(self.pendingLines)&&self.pendingLines.length>0)initPts=self.parseMetricContent(self.pendingLines.join('\\n'));seedLiveSnapshot(initPts);self._isLoadingFiles=false;self.loadedDataPoints=initPts;if(self.updateVisibilityAndRender)self.updateVisibilityAndRender();else if(self.renderAllCharts)self.renderAllCharts();return;}self._isLoadingFiles=true;
var fromVal=self.currentFromDate||self.availableDates[0];var toVal=self.currentToDate||self.availableDates[self.availableDates.length-1];var selectedDates=self.availableDates.filter(function(d){return d>=fromVal&&d<=toVal;});var appNs='dev_'+String(self.parentId||self.appId||'0')+'_r',revPrefix=appNs+String(self.dataRevision||1)+'_' ,pk=self.getAllowedParseKeys(),fCachePrefix=revPrefix+pk.sig+'_';window._rcDateRawCache=window._rcDateRawCache||{};window._rcDateFileCache=window._rcDateFileCache||{};var idbCandidates=[];for(var ic=0;ic<selectedDates.length;ic++){var cd=selectedDates[ic];if(cd<todayStr&&window._rcDateFileCache[fCachePrefix+cd]===undefined){if(window._rcDateRawCache[revPrefix+cd]!==undefined){var ramTxt=window._rcDateRawCache[revPrefix+cd];window._rcDateFileCache[fCachePrefix+cd]=ramTxt?self.parseMetricContent(ramTxt):[];}else{idbCandidates.push(revPrefix+cd);}}}if(idbCandidates.length>0){var idbHits=await self._idbGetMany(idbCandidates);for(var ih=0;ih<idbCandidates.length;ih++){var hk=idbCandidates[ih];if(idbHits[hk]!==undefined){var hd=hk.slice(revPrefix.length),ht=idbHits[hk];window._rcDateRawCache[hk]=ht;window._rcDateFileCache[fCachePrefix+hd]=ht?self.parseMetricContent(ht):[];}}}var newIdbEntries={};async function fetchSingleDate(d){var isToday=(d===todayStr),fKey=fCachePrefix+d;if(!isToday&&window._rcDateFileCache[fKey]!==undefined){return window._rcDateFileCache[fKey];}var text=await self.fetchDateMetricText(d,isToday);if(text){var parsed=self.parseMetricContent(text);if(!isToday){var nextFp=appNs+String(self.dataRevision||1)+'_'+pk.sig+'_'+d,nextRk=appNs+String(self.dataRevision||1)+'_'+d;window._rcDateRawCache[nextRk]=text;window._rcDateFileCache[nextFp]=parsed;if(d<todayStr)newIdbEntries[nextRk]=text;}return parsed;}if(!isToday){window._rcDateRawCache[revPrefix+d]='';window._rcDateFileCache[fKey]=[];if(d<todayStr)newIdbEntries[revPrefix+d]='';}return[];}var uncachedPast=selectedDates.filter(function(d){return d!==todayStr&&window._rcDateFileCache[fCachePrefix+d]===undefined;});if(self.apiFilesBatchPath&&uncachedPast.length>=2){var chunks=[];for(var cStart=0;cStart<uncachedPast.length;cStart+=45){chunks.push(uncachedPast.slice(cStart,cStart+45));}var chunkIdx=0,chunkConc=Math.min(3,chunks.length),chunkWorkers=[];for(var cw=0;cw<chunkConc;cw++){chunkWorkers.push((async function(){while(chunkIdx<chunks.length){var myC=chunks[chunkIdx++];await self.fetchBatchDateMetrics(myC,newIdbEntries);}})());}if(selectedDates.indexOf(todayStr)!==-1){chunkWorkers.push(fetchSingleDate(todayStr));}await Promise.all(chunkWorkers);}fCachePrefix=appNs+String(self.dataRevision||1)+'_'+pk.sig+'_';revPrefix=appNs+String(self.dataRevision||1)+'_';var batchResults=new Array(selectedDates.length);var nextDateIdx=0;var maxConcurrent=Math.min(8,selectedDates.length);var workers=[];for(var w=0;w<maxConcurrent;w++){workers.push((async function(){while(nextDateIdx<selectedDates.length){var idx=nextDateIdx++,dt=selectedDates[idx];batchResults[idx]=(dt!==todayStr&&window._rcDateFileCache[fCachePrefix+dt]!==undefined)?window._rcDateFileCache[fCachePrefix+dt]:(await fetchSingleDate(dt));}})());}await Promise.all(workers);if(Object.keys(newIdbEntries).length>0){self._idbPutMany(newIdbEntries,appNs,revPrefix);}var combined=[];for(var b=0;b<batchResults.length;b++)combined=combined.concat(batchResults[b]);if(selectedDates.indexOf(todayStr)!==-1&&Array.isArray(self.pendingLines)&&self.pendingLines.length>0){var pendingParsed=self.parseMetricContent(self.pendingLines.join('\\n'));
for(var pIdx=0;pIdx<pendingParsed.length;pIdx++){var pPt=pendingParsed[pIdx];var dupIdx=-1;for(var cIdx=Math.max(0,combined.length-25);cIdx<combined.length;cIdx++){if(combined[cIdx].epoch===pPt.epoch||(combined[cIdx]._t&&pPt._t&&combined[cIdx]._t===pPt._t)){dupIdx=cIdx;break;}}if(dupIdx!==-1)combined[dupIdx]=Object.assign(Object.create(self.getPointProto()),combined[dupIdx],pPt);else combined.push(pPt);}}combined=combined.filter(function(item){return item&&Number(item.epoch)>0;}).sort(function(a,b){return(a.epoch||0)-(b.epoch||0);});if(selectedDates.indexOf(todayStr)!==-1||self.currentPreset!=='custom')seedLiveSnapshot(combined);self.loadedDataPoints=combined;if(self.loadedDataPoints.length>0&&self.liveMetrics&&self.liveMetrics.lastRead==='--'){var latestPt=self.loadedDataPoints[self.loadedDataPoints.length-1];
self.liveMetrics.lastRead=latestPt.time||'--';Object.keys(self.metricOptions||{}).forEach(function(k){if(latestPt[k]!==undefined&&latestPt[k]!==null)self.liveMetrics[k]=latestPt[k];});if(self.renderAdvancedContent)self.renderAdvancedContent(self.liveMetrics);}self._isLoadingFiles=false;if(self.updateVisibilityAndRender)self.updateVisibilityAndRender();else if(self.renderAllCharts)self.renderAllCharts();},
"""
  }
}

String getParentManagementJs() {
  return getCachedStaticString("parentManagementJs") {
    """
setupHubitatThemeObserver:function(){var self=this,rt=function(){self.applyThemeAttribute('auto');};if(typeof MutationObserver!=='undefined'){var obs=new MutationObserver(rt),af={attributes:true,attributeFilter:['class','data-bs-theme','data-hubitat-theme']};if(document.documentElement)obs.observe(document.documentElement,af);if(document.body)obs.observe(document.body,af);}if(window.matchMedia)window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change',rt);},setupSyntheticProxy:function(){function findNative(){var all=document.querySelectorAll('a,button,input[type="submit"],input[type="button"]');for(var i=0;i<all.length;i++){var el=all[i];if(el.id==='dataCollectionProxyCard'||el.closest('#dataCollectionProxyCard')||el.id==='topGearConfigBtn')continue;var txt=(el.innerText||el.textContent||el.value||'').trim(),href=el.getAttribute('href')||'',nm=el.getAttribute('name')||'';if(txt==='Device Collection'||href.indexOf('configPage')!==-1||nm==='toConfigPage'||nm.indexOf('configPage')!==-1)return el;}return null;}function hideNative(){var el=findNative();if(!el)return;var cell=el.closest('.mdl-cell')||el.closest('.form-group')||el.parentElement,tgt=(cell&&cell!==document.body&&!cell.contains(byId('dataCollectionProxyCard')))?cell:el;tgt.classList.add('native-config-hidden');tgt.style.setProperty('display','none','important');}hideNative();setTimeout(hideNative,50);setTimeout(hideNative,250);function openCfg(e){if(e){e.preventDefault();e.stopPropagation();}var t=findNative();if(t){if(typeof t.click==='function')t.click();else t.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));}else{var f=document.querySelector('form');if(f){var h=mkEl('input');h.type='hidden';h.name='action_configPage';h.value='Device Collection';f.appendChild(h);f.submit();}else window.location.href=window.location.pathname+'?page=configPage';}}var pc=byId('dataCollectionProxyCard'),gb=byId('topGearConfigBtn');if(pc)pc.addEventListener('click',openCfg);if(gb)gb.addEventListener('click',openCfg);},showConfirmModal:function(options){var modal=byId('rcConfirmModal'),titleEl=byId('rcConfirmModalTitleText'),bodyEl=byId('rcConfirmModalBody'),iconEl=byId('rcConfirmModalIcon'),closeBtn=byId('rcConfirmModalCloseBtn'),cancelBtn=byId('rcConfirmModalCancelBtn'),confirmBtn=byId('rcConfirmModalConfirmBtn'),confirmTextEl=byId('rcConfirmModalConfirmText');if(!modal||!confirmBtn||!cancelBtn)return;var no=Boolean(options&&options.noticeOnly),cText=options.confirmText||(no?'OK':'Yes');if(titleEl)titleEl.textContent=options.title||(no?'Notice':'Confirmation');if(bodyEl)bodyEl.innerHTML=options.htmlMessage||escapeHtml(options.message||'Are you sure?');if(iconEl)iconEl.className='fa-regular '+(options.iconClass||(no?'fa-circle-info':'fa-triangle-exclamation'))+' p-confirm-dialog-icon';if(confirmTextEl)confirmTextEl.textContent=cText;confirmBtn.setAttribute('aria-label',cText);confirmBtn.className='p-button p-component p-confirm-dialog-accept '+(no?'p-button-primary':'p-button-text');cancelBtn.style.display=no?'none':'';function closeModal(){modal.classList.remove('rc-modal-open');document.removeEventListener('keydown',onKey);}function onKey(ev){if(ev.key==='Escape')closeModal();}if(closeBtn)closeBtn.onclick=function(e){if(e){e.preventDefault();e.stopPropagation();}closeModal();};cancelBtn.onclick=function(e){if(e){e.preventDefault();e.stopPropagation();}closeModal();};modal.onclick=function(e){if(e&&e.target===modal)closeModal();};confirmBtn.onclick=function(e){if(e){e.preventDefault();e.stopPropagation();}closeModal();if(typeof options.onConfirm==='function')options.onConfirm();};document.addEventListener('keydown',onKey);modal.classList.add('rc-modal-open');try{(no?confirmBtn:cancelBtn).focus();}catch(err){}},showNoticeModal:function(title,msg,isErr){this.showConfirmModal({title:title||'Notice',message:msg||'',confirmText:'OK',noticeOnly:true,iconClass:isErr?'fa-circle-exclamation':'fa-circle-info'});},renderSubAppList:function(){var self=this,container=byId('subAppListContainer');if(!container)return;var kpiEl=byId('kpiSubAppCount'),totEl=byId('subAppTotalCount');if(self.viewsLoaded===false){if(kpiEl)kpiEl.textContent='--';if(totEl)totEl.textContent='Loading...';container.innerHTML='<div class="surface-ground border-1 surface-border border-round-lg p-3 text-center text-600 text-sm flex align-items-center justify-content-center gap-2"><i class="fa-regular fa-arrows-rotate rc-icon-spin"></i><span>Loading Graph Views...</span></div>';return;}var viewsMap=self.savedViews||{},ids=Object.keys(viewsMap).sort(function(a,b){return natCmp((viewsMap[a]&&viewsMap[a].label)||('Graph View #'+a),(viewsMap[b]&&viewsMap[b].label)||('Graph View #'+b));});if(kpiEl)kpiEl.textContent=String(ids.length);if(totEl)totEl.textContent=ids.length+' total';if(ids.length===0){container.innerHTML='<div class="surface-ground border-1 surface-border border-round-lg p-3 text-center text-600 text-sm">No Graph Views created yet. Enter a name below and click Save to create one.</div>';return;}var presetLabels={day:'Latest Day',week:'Latest Week',month:'Latest Month',year:'Latest Year',custom:'Specific Date Range'},granLabels={'1':'Raw (1m)','5':'5-Minute Average','15':'15-Minute Average','60':'1-Hour Average'},themeLabels={auto:'Auto',light:'Light',dark:'Dark'},smoothLabels={off:'Off',light:'Light',medium:'Medium',high:'High'},tagCls='inline-block border-round text-xs font-semibold px-2 py-1 surface-ground border-1 surface-border text-900',html='';ids.forEach(function(id){var v=viewsMap[id]||{},childId=v.id||id,label=v.label||('Graph View #'+childId),pk=String(v.preset||'month'),dr=pk==='custom'?((v.fromDate||'--')+' to '+(v.toDate||'--')):(presetLabels[pk]||pk),gk=String(v.granularity||'60'),colsNum=Math.min(Math.max(parseInt(String(v.cols||'1'),10)||1,1),10),mArr=Array.isArray(v.metrics)?v.metrics:String(v.metrics!==undefined?v.metrics:'').split(',').filter(Boolean),mNames=mArr.map(function(k){return(v.labels&&v.labels[k])?v.labels[k]:(self.metricOptions&&self.metricOptions[k]?self.metricOptions[k]:k);}).join(', ')||'None',cfgUrl='/installedapp/configure/'+encodeURIComponent(childId),tags=[dr,granLabels[gk]||(gk+'m'),'Smoothing: '+(smoothLabels[String(v.smoothing||'off').toLowerCase()]||'Off'),(colsNum===1)?'1 Column (Stacked)':(colsNum+' Columns'),'Height: '+String(v.height||'320px'),(String(v.yScale||'adjusted')==='full')?'Y-Scale: Full Range':'Y-Scale: Adjusted (±10%)','Theme: '+(themeLabels[String(v.theme||'auto')]||String(v.theme||'auto')),(String(v.showTitles||'true')==='false')?'Titles: Hidden':'Titles: Shown',(String(v.showStats||'true')==='false')?'Stats: Hidden':'Stats: Shown',(String(v.syncScrub||'true')==='false')?'Crosshair: Off':'Crosshair: Synced',(String(v.zoom||'false')==='true')?'Zoom: On':'Zoom: Off'].map(function(t){return '<span class="'+tagCls+'">'+escapeHtml(t)+'</span>';}).join('');html+='<div class="surface-card border-1 surface-border border-round-lg p-3 flex flex-column lg:flex-row align-items-stretch lg:align-items-center justify-content-between gap-3 cursor-pointer subapp-card-row" data-href="'+cfgUrl+'"><div class="flex align-items-start gap-3 flex-1 min-w-0"><div class="flex align-items-center justify-content-center border-circle flex-shrink-0 w-3rem h-3rem p-tag p-tag-info"><i class="fa-regular fa-chart-line text-xl"></i></div><div class="flex-1 min-w-0"><a href="'+cfgUrl+'" class="font-semibold text-900 text-base no-underline hover:underline">'+escapeHtml(label)+'</a><div class="flex flex-wrap gap-1 mt-2">'+tags+'</div><div class="text-sm text-600 line-height-3 mt-1"><strong class="text-900 font-semibold">Visible Graphs:</strong> '+escapeHtml(mNames)+'</div></div></div><div class="flex flex-wrap align-items-center gap-2 flex-shrink-0"><button type="button" class="p-button p-component reliability-action-button p-button-rounded p-button-danger px-3 white-space-nowrap flex-shrink-0 btn-delete-subapp" data-id="'+escapeHtml(childId)+'" data-label="'+escapeHtml(label)+'"><span class="p-button-icon p-button-icon-left fa-regular fa-trash-can"></span><span class="p-button-label">Delete</span></button></div></div>';});container.innerHTML=html;container.querySelectorAll('.subapp-card-row').forEach(function(card){card.addEventListener('click',function(e){if(e.target&&e.target.closest&&e.target.closest('a,button'))return;if(window.getSelection&&String(window.getSelection()).length>0)return;var href=card.getAttribute('data-href');if(href)window.location.href=href;});});container.querySelectorAll('.btn-delete-subapp').forEach(function(btn){btn.addEventListener('click',function(e){if(e){e.preventDefault();e.stopPropagation();}var tid=btn.getAttribute('data-id'),tlbl=btn.getAttribute('data-label')||('Graph View #'+tid),delHtml='<span class="p-button-icon p-button-icon-left fa-regular fa-trash-can"></span><span class="p-button-label">Delete</span>';self.showConfirmModal({title:'Delete Graph View',htmlMessage:'This will permanently remove <strong>'+escapeHtml(tlbl)+'</strong>. Are you sure?',confirmText:'Delete',onConfirm:async function(){btn.disabled=true;btn.innerHTML='<span class="p-button-label">Deleting...</span>';try{var r=await fetch(self.apiDeleteViewPath,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id:tid})}),d=await r.json();if(r.ok&&d&&d.success){self.savedViews=d.savedViews||{};self.renderSubAppList();}else{btn.disabled=false;btn.innerHTML=delHtml;}}catch(err){btn.disabled=false;btn.innerHTML=delHtml;}}});});});},lazyRefreshSubAppList:async function(){var self=this;if(!self.apiListViewsPath||self._isRefreshingViews)return;self._isRefreshingViews=true;try{var sep=self.apiListViewsPath.indexOf('?')!==-1?'&':'?',r=await fetch(self.apiListViewsPath+sep+'t='+Date.now());if(r.ok){var d=await r.json();if(d&&d.success&&d.savedViews){var wasUnloaded=(self.viewsLoaded===false),changed=JSON.stringify(self.savedViews||{})!==JSON.stringify(d.savedViews||{});self.viewsLoaded=true;if(wasUnloaded||changed){self.savedViews=d.savedViews;self.renderSubAppList();if(window.autoCommitHubitatAppInstall){Object.keys(self.savedViews||{}).forEach(function(cid){window.autoCommitHubitatAppInstall(cid,Boolean(self.savedViews[cid]&&self.savedViews[cid].installCommitted));});}}}else if(self.viewsLoaded===false){self.viewsLoaded=true;self.renderSubAppList();}}else if(self.viewsLoaded===false){self.viewsLoaded=true;self.renderSubAppList();}}catch(err){if(self.viewsLoaded===false){self.viewsLoaded=true;self.renderSubAppList();}}finally{self._isRefreshingViews=false;}},setupSubAppManagement:function(){var self=this;self.renderSubAppList();setTimeout(function(){self.lazyRefreshSubAppList();},self.viewsLoaded===false?0:100);window.addEventListener('pageshow',function(){setTimeout(function(){self.lazyRefreshSubAppList();},50);});document.addEventListener('visibilitychange',function(){if(!document.hidden)self.lazyRefreshSubAppList();});var nameInput=byId('newSubAppNameInput'),saveBtn=byId('saveNewSubAppBtn'),saveOpenBtn=byId('saveAndOpenNewSubAppBtn');async function createSubApp(openAfter,trig){if(!trig)return;if(saveBtn)saveBtn.disabled=true;if(saveOpenBtn)saveOpenBtn.disabled=true;var orig=trig.getAttribute('data-orig-html')||trig.innerHTML,lbl=(nameInput&&nameInput.value.trim())||'';trig.setAttribute('data-orig-html',orig);trig.innerHTML='<span class="p-button-label">Saving...</span>';try{var r=await fetch(self.apiSaveViewPath,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({label:lbl})}),d=await r.json();if(r.ok&&d&&d.success){if(d.id&&window.autoCommitHubitatAppInstall)window.autoCommitHubitatAppInstall(d.id);if(openAfter&&d.id){window.location.href='/installedapp/configure/'+encodeURIComponent(d.id);return;}self.savedViews=d.savedViews||{};self.renderSubAppList();if(nameInput)nameInput.value='';trig.innerHTML='<span class="p-button-icon p-button-icon-left fa-regular fa-check"></span><span class="p-button-label">Saved!</span>';setTimeout(function(){trig.innerHTML=orig;if(saveBtn)saveBtn.disabled=false;if(saveOpenBtn)saveOpenBtn.disabled=false;},1500);}else{self.showNoticeModal('Could Not Create Graph View',d&&d.error?d.error:'Failed to create Graph View. Ensure Hub Device Graphing View is installed and OAuth-enabled in Apps Code.',true);trig.innerHTML=orig;if(saveBtn)saveBtn.disabled=false;if(saveOpenBtn)saveOpenBtn.disabled=false;}}catch(err){self.showNoticeModal('Could Not Create Graph View',err&&err.message?err.message:'Unexpected network error.',true);trig.innerHTML=orig;if(saveBtn)saveBtn.disabled=false;if(saveOpenBtn)saveOpenBtn.disabled=false;}}if(saveBtn)saveBtn.addEventListener('click',function(e){if(e){e.preventDefault();e.stopPropagation();}createSubApp(false,saveBtn);});if(saveOpenBtn)saveOpenBtn.addEventListener('click',function(e){if(e){e.preventDefault();e.stopPropagation();}createSubApp(true,saveOpenBtn);});},renderAdvancedContent:function(metrics){var lr=(metrics&&metrics.lastRead)?metrics.lastRead:'--',lrEl=byId('lastReadVal'),hlrEl=byId('headerLastReadVal'),liveAccEl=byId('advancedAccordion'),contentEl=byId('advancedContent');if(lrEl)lrEl.textContent=lr;if(hlrEl)hlrEl.textContent=lr;if((liveAccEl&&!liveAccEl.open)||!contentEl)return;var keys=Object.keys(this.metricOptions||{});if(keys.length===0){contentEl.innerHTML='<div class="surface-ground border-1 surface-border border-round-lg p-3 text-center text-600 text-sm">No devices selected yet. Click <strong>Configure</strong> above to choose numeric sensors or binary devices to monitor.</div>';return;}var html='<table class="w-full table-spacing-normal">';for(var i=0;i<keys.length;i++){var k=keys[i],cleanLbl=(this.metricOptions[k]||k).replace(/\\s*\\([^)]+\\)\\s*\$/,''),unit=(this.metricUnits&&this.metricUnits[k])||'',val=metrics?metrics[k]:undefined,bm=this.getBinaryMeta?this.getBinaryMeta(k):null,dv=(val!==undefined&&val!==null&&!isNaN(val))?(bm?((Number(val)>=0.5)?bm[1]:bm[0]):(this.formatNumber(val)+(unit?(' '+unit):''))):'--';html+='<tr class="py-1"><td class="py-1 px-3 border-round-xl bg-hubitat-neutral-10" style="overflow-wrap:anywhere;"><div class="flex align-items-center justify-content-between gap-3"><span class="font-semibold flex align-items-center gap-2 text-900"><i class="fa-regular '+this.getDefaultIcon(k)+' text-600 fa-fw"></i><span>'+escapeHtml(cleanLbl)+'</span></span><span class="text-right">'+escapeHtml(dv)+'</span></div></td></tr>';}contentEl.innerHTML=html+'</table>';},
"""
  }
}

String getDashboardActionJs() {
  return getCachedStaticString("dashboardActionJs") {
    """
updateVisibilityAndRender:function(){var hasFiles=Boolean(this.availableDates&&this.availableDates.length>0),csvB=byId('exportCsvBtn'),jsnB=byId('exportJsonBtn'),rg=byId('exportDateRangeGroup'),clrB=byId('clearDataBtn');if(clrB)clrB.style.display=hasFiles?'inline-flex':'none';if(csvB)csvB.style.display=hasFiles?'inline-flex':'none';if(jsnB)jsnB.style.display=hasFiles?'inline-flex':'none';if(rg)rg.style.display=hasFiles?'flex':'none';if(hasFiles)this.renderExportDateOptions();},renderExportDateOptions:function(){var fromSel=byId('exportDateFrom'),toSel=byId('exportDateTo'),dates=this.availableDates||[];if(!fromSel||!toSel||dates.length===0)return;if(!this.currentFromDate||dates.indexOf(this.currentFromDate)===-1)this.currentFromDate=dates[0];if(!this.currentToDate||dates.indexOf(this.currentToDate)===-1)this.currentToDate=dates[dates.length-1];if(this.currentFromDate>this.currentToDate)this.currentToDate=this.currentFromDate;fromSel.innerHTML='';for(var i=0;i<dates.length;i++){var df=dates[i];if(df<=this.currentToDate){var oF=mkEl('option');oF.value=oF.textContent=df;if(df===this.currentFromDate)oF.selected=true;fromSel.appendChild(oF);}}toSel.innerHTML='';for(var j=0;j<dates.length;j++){var dt=dates[j];if(dt>=this.currentFromDate){var oT=mkEl('option');oT.value=oT.textContent=dt;if(dt===this.currentToDate)oT.selected=true;toSel.appendChild(oT);}}if(window.initHubitatPrimeDropdowns)window.initHubitatPrimeDropdowns(document);},buildSparsePointObj:function(item){var rec={e:item.epoch};for(var k in item){if(Object.prototype.hasOwnProperty.call(item,k)&&/^s_[a-zA-Z0-9]+_[a-zA-Z0-9]+\$/.test(k)){var v=item[k];if(v!==undefined&&v!==null&&!isNaN(v))rec[k]=Number(v);}}return rec;},processImportedPoints:async function(pts,btnEl,e){var self=this;if(e){e.preventDefault();e.stopPropagation();}if(!pts||pts.length===0){if(btnEl){btnEl.textContent='⚠ No Data Found';setTimeout(function(){btnEl.innerHTML=btnEl.getAttribute('data-original-html')||btnEl.getAttribute('data-original-text');btnEl.disabled=false;},2000);}return;}self.loadedDataPoints=[];var grouped={};pts.forEach(function(it){var dt=new Date(Number(it.epoch));if(isNaN(dt.getTime()))return;var dk=self.formatLocalDateStr(dt);(grouped[dk]||(grouped[dk]=[])).push(it);});var dks=Object.keys(grouped);for(var j=0;j<dks.length;j++){var dk=dks[j],exTxt=await self.fetchDateMetricText(dk,true),exLines=exTxt?self.parseMetricContent(exTxt):[],lm={};exLines.forEach(function(it){if(it&&it.epoch)lm[it.epoch]=it;});grouped[dk].forEach(function(it){if(it&&it.epoch)lm[it.epoch]=Object.assign({},lm[it.epoch]||{},it);});var merged=Object.values(lm).sort(function(a,b){return(Number(a.epoch)||0)-(Number(b.epoch)||0);}),fc=merged.map(function(it){return JSON.stringify(self.buildSparsePointObj(it));}).join('\\n')+'\\n';await fetch(self.apiUploadPath,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({name:'rc_device_metrics_'+dk+'.json',content:fc})});}if(btnEl){btnEl.textContent='✓ Imported ('+pts.length+')';setTimeout(function(){btnEl.innerHTML=btnEl.getAttribute('data-original-html')||btnEl.getAttribute('data-original-text');btnEl.disabled=false;window.location.reload();},1500);}},parseCsvMetricFile:function(csvText){var self=this,lines=csvText.split(/\\r?\\n/).filter(function(l){return l.trim().length>0;});if(lines.length<2)return[];function parseLine(s){var r=[],cur='',iq=false;for(var i=0;i<s.length;i++){var c=s[i];if(c==='"'){if(iq&&s[i+1]==='"'){cur+='"';i++;}else iq=!iq;}else if(c===','&&!iq){r.push(cur.trim());cur='';}else cur+=c;}r.push(cur.trim());return r;}var rawH=parseLine(lines[0]),hdrs=rawH.map(function(h){return h.toLowerCase().replace(/[^a-z0-9_]/g,'');}),hdrsAN=rawH.map(function(h){return h.toLowerCase().replace(/[^a-z0-9]/g,'');});function parseCell(k,rc){if(rc===''||rc===undefined||rc===null)return null;if(!isNaN(rc))return Number(rc);var bm=self.getBinaryMeta?self.getBinaryMeta(k):null;if(!bm)return null;var s=String(rc).trim().toLowerCase();if(s===bm[1].toLowerCase()||s==='true'||s==='on'||s==='open'||s==='active'||s==='present'||s==='wet'||s==='detected'||s==='unlocked')return 1;if(s===bm[0].toLowerCase()||s==='false'||s==='off'||s==='closed'||s==='inactive'||s==='not present'||s==='dry'||s==='clear'||s==='not detected'||s==='locked'||s==='idle')return 0;return null;}var recs=[];for(var i=1;i<lines.length;i++){var cols=parseLine(lines[i]);if(cols.length<2)continue;var row={};for(var c=0;c<hdrs.length;c++){var cn=hdrsAN[c],rh=hdrs[c],cv=cols[c]!==undefined?cols[c]:'';if(cn==='epoch'||cn==='e')row.epoch=Number(cv);else if(cn==='timestamp'||cn==='time'||cn==='t')row.time=cv;else if(/^s_[a-z0-9]+_[a-z0-9]+\$/.test(rh)){var rk=rawH[c].trim(),pv1=parseCell(rk,cv);if(pv1!==null)row[rk]=pv1;}else{var mk=null;Object.keys(self.metricOptions).forEach(function(k){var tc=(self.metricOptions[k]||k).toLowerCase().replace(/[^a-z0-9]/g,''),kc=k.toLowerCase().replace(/[^a-z0-9]/g,'');if(cn===kc||cn===tc)mk=k;});if(mk){var pv2=parseCell(mk,cv);if(pv2!==null)row[mk]=pv2;}}}var nm=self.normalizePoint(row);if(nm)recs.push(nm);}return recs;},setupActionButtons:function(){var self=this,fromSel=byId('exportDateFrom'),toSel=byId('exportDateTo');if(fromSel)fromSel.addEventListener('change',function(){self.currentFromDate=fromSel.value;if(self.currentToDate<self.currentFromDate)self.currentToDate=self.currentFromDate;self.loadedDataPoints=[];self.renderExportDateOptions();});if(toSel)toSel.addEventListener('change',function(){self.currentToDate=toSel.value;if(self.currentFromDate>self.currentToDate)self.currentFromDate=self.currentToDate;self.loadedDataPoints=[];self.renderExportDateOptions();});function dlBlob(content,mime,ext){var blob=new Blob([content],{type:mime}),link=mkEl('a'),url=URL.createObjectURL(blob),rs=(self.currentFromDate&&self.currentToDate)?(self.currentFromDate===self.currentToDate?self.currentFromDate:(self.currentFromDate+'_to_'+self.currentToDate)):self.formatLocalDateStr(new Date());link.setAttribute('href',url);link.setAttribute('download','rc_device_metrics_'+rs+'.'+ext);link.style.visibility='hidden';document.body.appendChild(link);link.click();document.body.removeChild(link);URL.revokeObjectURL(url);}async function ensureLoaded(btn){if(!self.loadedDataPoints||self.loadedDataPoints.length===0){var orig=btn.innerHTML;btn.disabled=true;btn.textContent='Loading Data...';try{await self.loadSelectedDateFiles();}finally{btn.disabled=false;btn.innerHTML=orig;}}if(!self.loadedDataPoints||self.loadedDataPoints.length===0){self.showNoticeModal('No Device Data','No device data available in the selected date range to export.',false);return false;}return true;}var exportJsonBtn=byId('exportJsonBtn'),exportCsvBtn=byId('exportCsvBtn');if(exportJsonBtn)exportJsonBtn.addEventListener('click',async function(e){if(e){e.preventDefault();e.stopPropagation();}if(await ensureLoaded(exportJsonBtn))dlBlob(JSON.stringify(self.loadedDataPoints,null,2),'application/json;charset=utf-8;','json');});if(exportCsvBtn)exportCsvBtn.addEventListener('click',async function(e){if(e){e.preventDefault();e.stopPropagation();}if(!(await ensureLoaded(exportCsvBtn)))return;function qCell(val){var s=String(val!==undefined&&val!==null?val:'');if(/^[=+\\-@\\t\\r]/.test(s)&&!/^-\\d+(\\.\\d+)?\$/.test(s))s="'"+s;return '"'+s.replace(/"/g,'""')+'"';}var mks=Object.keys(self.metricOptions),hdr='Epoch,Timestamp';mks.forEach(function(k){hdr+=','+qCell(self.metricOptions[k]||k);});var csv=hdr+'\\n';for(var i=0;i<self.loadedDataPoints.length;i++){var r=self.loadedDataPoints[i],ln=Number(r.epoch||0)+','+qCell(r.time||'');mks.forEach(function(k){var v=r[k]!==undefined&&r[k]!==null?Number(r[k]):'';ln+=','+(v===''||isNaN(v)?'':v);});csv+=ln+'\\n';}dlBlob(csv,'text/csv;charset=utf-8;','csv');});function bindFileImport(btnId,inpId,lbl,parser){var btn=byId(btnId),inp=byId(inpId);if(!btn||!inp)return;btn.addEventListener('click',function(e){if(e){e.preventDefault();e.stopPropagation();}inp.value='';inp.click();});inp.addEventListener('change',function(e){if(e){e.preventDefault();e.stopPropagation();}var f=e.target.files&&e.target.files[0];if(!f)return;btn.disabled=true;btn.setAttribute('data-original-html',btn.innerHTML);btn.setAttribute('data-original-text',lbl);btn.textContent='Importing...';var rd=new FileReader();rd.onload=function(ev){self.processImportedPoints(parser(ev.target.result),btn,e);};rd.readAsText(f);});}bindFileImport('importJsonBtn','importJsonFileInput','Import from JSON',function(t){return self.parseMetricContent(t);});bindFileImport('importCsvBtn','importCsvFileInput','Import from CSV',function(t){return self.parseCsvMetricFile(t);});var isBtn=byId('importDeviceHistoryBtn'),isIcon=byId('importDeviceHistoryBtnIcon'),isLbl=byId('importDeviceHistoryBtnLabel'),isErr=byId('importDeviceHistoryError');if(isBtn&&self.apiImportDeviceHistoryPath){isBtn.addEventListener('click',async function(e){if(e){e.preventDefault();e.stopPropagation();}isBtn.disabled=true;if(isErr){isErr.style.display='none';isErr.textContent='';}if(isIcon)isIcon.className='p-button-icon p-button-icon-left fa-regular fa-arrows-rotate rc-icon-spin';(isLbl||isBtn).textContent='Starting backfill...';var pollStopped=false,pollBusy=false,pollTimer=null;if(self.apiImportDeviceHistoryStatusPath){pollTimer=setInterval(async function(){if(pollStopped||pollBusy)return;pollBusy=true;try{var sep=self.apiImportDeviceHistoryStatusPath.indexOf('?')!==-1?'&':'?',sr=await fetch(self.apiImportDeviceHistoryStatusPath+sep+'t='+Date.now());if(!pollStopped&&sr.ok){var st=await sr.json();if(!pollStopped&&st&&st.success&&st.running&&st.message){(isLbl||isBtn).textContent=String(st.message);}}}catch(ep){}finally{pollBusy=false;}},300);}try{var r=await fetch(self.apiImportDeviceHistoryPath,{method:'POST'}),rt=await r.text(),d=null;pollStopped=true;if(pollTimer)clearInterval(pollTimer);try{d=rt?JSON.parse(rt):null;}catch(ej){}if(r.ok&&d&&d.success){var pts=Number(d.importedPoints||0),days=Number(d.daysUpdated||0),scanned=Number(d.streamsScanned||0),ptsFmt=self.formatNumber?self.formatNumber(pts):String(pts);if(Array.isArray(d.availableDates)){var hadDates=Boolean(self.availableDates&&self.availableDates.length>0);self.availableDates=d.availableDates;if(self.availableDates.length>0){if(!hadDates||!self.currentFromDate||self.availableDates.indexOf(self.currentFromDate)===-1)self.currentFromDate=self.availableDates[0];self.currentToDate=self.availableDates[self.availableDates.length-1];}}if(Array.isArray(d.fileList))self.fileList=d.fileList;if(d.dataRevision)self.dataRevision=Number(d.dataRevision)||((self.dataRevision||1)+1);else if(days>0)self.dataRevision=(Number(self.dataRevision)||1)+1;self.loadedDataPoints=[];window._rcDateFileCache={};var kd=byId('kpiDaysCount'),kf=byId('kpiFilesSummary'),kw=byId('headerWeeklyStorageVal');if(kd&&Array.isArray(self.availableDates))kd.textContent=String(self.availableDates.length);if(kf&&d.filesCount!==undefined){var fc=Number(d.filesCount||0);kf.textContent=fc+' device log file'+(fc===1?'':'s')+' stored on hub';}if(kw&&d.weeklyStorage)kw.textContent=String(d.weeklyStorage);self.updateVisibilityAndRender();if(scanned===0&&Object.keys(self.metricOptions||{}).length===0){if(isIcon)isIcon.className='p-button-icon p-button-icon-left fa-regular fa-circle-info';(isLbl||isBtn).textContent='No devices selected';}else{if(isIcon)isIcon.className='p-button-icon p-button-icon-left fa-regular fa-check';(isLbl||isBtn).textContent=pts>0?('✓ Backfilled '+ptsFmt+' '+(pts===1?'entry':'entries')+' ('+days+' '+(days===1?'day':'days')+')'):'✓ Up to date (0 entries added)';}}else{if(isIcon)isIcon.className='p-button-icon p-button-icon-left fa-regular fa-triangle-exclamation';(isLbl||isBtn).textContent='Backfill failed';if(isErr){isErr.textContent='Error: '+((d&&d.error)?d.error:('HTTP '+r.status));isErr.style.display='block';}}}catch(err){pollStopped=true;if(pollTimer)clearInterval(pollTimer);if(isIcon)isIcon.className='p-button-icon p-button-icon-left fa-regular fa-triangle-exclamation';(isLbl||isBtn).textContent='Backfill failed';if(isErr){isErr.textContent='Error: '+(err&&err.message?err.message:String(err));isErr.style.display='block';}}finally{pollStopped=true;if(pollTimer)clearInterval(pollTimer);isBtn.disabled=false;}});}var clrB=byId('clearDataBtn');if(clrB)clrB.addEventListener('click',function(e){if(e){e.preventDefault();e.stopPropagation();}self.showConfirmModal({title:'Clear All Data',htmlMessage:'This will permanently remove all historical daily data files. Are you sure?',confirmText:'Clear All Data',onConfirm:async function(){clrB.disabled=true;clrB.textContent='Clearing...';try{await fetch(self.apiClearPath,{method:'POST'});}catch(err){}window.location.reload();}});});}
"""
  }
}