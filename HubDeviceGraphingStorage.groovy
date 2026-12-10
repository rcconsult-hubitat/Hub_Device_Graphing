library(
    name: "HubDeviceGraphingStorage",
    namespace: "rcHubDeviceGraph",
    author: "Rasmus Christiansen",
    category: "Utility",
    description: "Hub File I/O, GZIP Rollover, Columnar Delta Encoding, and Retroactive Backfill for Hub Device Graphing."
)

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
    if (isDebugEnabled()) {
      debugLog("Flushed ${newEntryBytes.length}B to ${fileName} (total ${combinedBytes.length}B, ok: ${res})")
    }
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
      warnLog("deleteHubFileDirect failed for ${fileName}: ${e.message}")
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
  } catch (Exception e) {
    debugLog("getActualHubFiles query skipped: ${e.message}")
  }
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

Double getWeeklyStorageConsumptionKb() {
  def raw = state?.avgWeeklyStorageKb
  if (raw == null) return null
  try {
    double d = (raw as Number).doubleValue()
    if (Double.isNaN(d) || Double.isInfinite(d) || d < 0.0d) return null
    return d
  } catch (Exception ignored) {
    return null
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
            } catch (Exception colEx) {
              warnLog("nightlyGzipCleanup columnar conversion fallback for ${fName}: ${colEx.message}")
            }
            byte[] compressed = gzipCompressBytes(payloadBytes)
            if (compressed && compressed.length > 0) {
              Boolean uploaded = writeHubFileDirect(gzJsonName, compressed)
              if (uploaded) {
                deleteHubFileDirect(fName)
                debugLog("Columnar GZIP compressed ${fName} (${rawBytes.length}B -> ${compressed.length}B)")
              } else {
                warnLog("nightlyGzipCleanup failed writing compressed archive ${gzJsonName}; keeping ${fName}.")
              }
            } else {
              warnLog("nightlyGzipCleanup produced empty GZIP output for ${fName}; keeping uncompressed file.")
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
    new ArrayList<String>(MEMORY_CACHE.keySet()).each { String ck ->
      if (ck.startsWith("sparseDayAnchor_") && ck != "sparseDayAnchor_${todayStr}") {
        MEMORY_CACHE.remove(ck)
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
  def reqData = null
  try { reqData = request.JSON } catch (Exception ignored) {}
  String edKey = (params.editor_key ?: (reqData instanceof Map ? reqData.editor_key : null)) as String
  if (!isParentEditorKeyValid(edKey)) {
    warnLog("Rejected forbidden request to /api/clear (invalid or missing editor_key).")
    return render(status: 403, text: "Forbidden")
  }
  clearAllDataFiles()
  return render(contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: true, dataRevision: getDataRevision()]))
}

Map buildSparseMetricRecord(Map obj, Boolean filterDisabled = false) {
  long epochVal = (obj.e ?: 0) as Long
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
  Map<String, Number> carryVals = new LinkedHashMap<String, Number>()
  trimmed.readLines().each { String line ->
    String l = line.trim()
    if (l.startsWith("{") && l.endsWith("}")) {
      try {
        def obj = slurper.parseText(l)
        if (obj instanceof Map) {
          Map m = (Map) obj
          if (m.v == 2 && m.e instanceof List) {
            List<Map> exp = expandColumnarRecordMap(m, filterDisabled)
            records.addAll(exp)
            if (!exp.isEmpty()) {
              carryVals.clear()
              exp[exp.size() - 1].each { ck, cv ->
                if (ck != "e" && cv instanceof Number) carryVals[ck.toString()] = (Number) cv
              }
            }
          } else if (m.e != null) {
            Map parsedRec = buildSparseMetricRecord(m, filterDisabled)
            if ((m._sp as Integer) == 1) {
              parsedRec.each { ck, cv ->
                if (ck != "e" && cv instanceof Number) carryVals[ck.toString()] = (Number) cv
              }
              Map fullRec = new LinkedHashMap()
              fullRec.e = parsedRec.e
              carryVals.each { ck, cv -> fullRec[ck] = cv }
              records.add(fullRec)
            } else {
              carryVals.clear()
              parsedRec.each { ck, cv ->
                if (ck != "e" && cv instanceof Number) carryVals[ck.toString()] = (Number) cv
              }
              records.add(parsedRec)
            }
          }
        }
      } catch (Exception ex) {
        debugLog("Skipped malformed device JSON line: ${ex.message}")
      }
    }
  }
  return records
}

String buildColumnarDeltaJson(List<Map> records) {
  if (!records || records.isEmpty()) return ""
  Map<Long, Map> byEpoch = new TreeMap<Long, Map>()
  records.each { Map r ->
    Long ep = r?.e as Long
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
    String edKey = (params.editor_key ?: (reqData instanceof Map ? reqData.editor_key : null)) as String
    if (!isParentEditorKeyValid(edKey)) {
      warnLog("Rejected forbidden request to /api/uploadMetricFile (invalid or missing editor_key).")
      return render(status: 403, contentType: "application/json", data: '{"success":false,"error":"Forbidden"}')
    }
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
    warnLog("readMetricFileTextForDate error for ${dateStr}: ${e.message}")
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

String extractDeviceTodayLinesSince(String todayText, long sinceEpoch) {
  if (!todayText || sinceEpoch <= 0L) return todayText ?: ""
  List<Map> recs = parseMetricRecordsFromText(todayText, false)
  if (!recs || recs.isEmpty()) return ""
  StringBuilder sb = new StringBuilder(Math.min(todayText.length(), 4096))
  recs.each { Map r ->
    long ep = (r.e ?: 0L) as Long
    if (ep > sinceEpoch) {
      sb.append(groovy.json.JsonOutput.toJson(r)).append("\n")
    }
  }
  return sb.toString()
}

String readDownsampledPastDayText(String dateStr, int granMin) {
  if (!(granMin in [5, 15, 60])) {
    return readMetricFileTextForDate(dateStr)
  }
  String cacheKey = "histDayGran_${granMin}_${dateStr}"
  Map cached = MEMORY_CACHE.get(cacheKey)
  if (cached?.data instanceof String && ((String) cached.data).length() > 0) {
    cached.time = now()
    return (String) cached.data
  }
  String rawTxt = readMetricFileTextForDate(dateStr)
  if (!rawTxt) return ""
  List<Map> recs = parseMetricRecordsFromText(rawTxt, false)
  if (!recs || recs.isEmpty()) return ""
  recs.sort { a, b -> (((a.e ?: 0L) as Long) <=> ((b.e ?: 0L) as Long)) }

  Set<String> allDeviceKeys = new LinkedHashSet<String>()
  recs.each { Map r ->
    r.keySet().each { k ->
      String ks = k?.toString()
      if (isDeviceMetricKey(ks)) allDeviceKeys.add(ks)
    }
  }
  Map<String, Boolean> keyIsBin = [:]
  Map<String, List<Integer>> dayBinStats = new LinkedHashMap<String, List<Integer>>()
  allDeviceKeys.each { String k ->
    String attr = extractAttrFromMetricKey(k)
    Boolean isB = isBinaryAttr(attr)
    keyIsBin[k] = isB
    if (isB) {
      int bCnt = 0, bSum = 0, bTrans = 0, bFirst = -1, bPrev = -1
      for (int i = 0; i < recs.size(); i++) {
        def rv = recs[i][k]
        if (rv instanceof Number) {
          int bit = (((Number) rv).doubleValue() >= 0.5d) ? 1 : 0
          bCnt++
          bSum += bit
          if (bFirst == -1) bFirst = bit
          if (bPrev == 0 && bit == 1) bTrans++
          bPrev = bit
        }
      }
      if (bCnt > 0) {
        dayBinStats[k] = [bCnt, bSum, bTrans, bFirst, bPrev]
      }
    }
  }

  long intervalMs = ((long) granMin) * 60000L
  StringBuilder sb = new StringBuilder(Math.max(512, recs.size() * 4))
  List<Map> bucket = new ArrayList<Map>()
  long bucketEpoch = (recs[0].e ?: 0L) as Long
  boolean attachedBinStats = false
  Closure flushBucket = { List<Map> bList ->
    Map out = new LinkedHashMap()
    out.e = (bList[0].e ?: 0L) as Long
    out._g = granMin
    if (!attachedBinStats && !dayBinStats.isEmpty()) {
      out._bs = dayBinStats
      attachedBinStats = true
    }
    allDeviceKeys.each { String k ->
      double sum = 0.0d
      int cnt = 0
      for (int bi = 0; bi < bList.size(); bi++) {
        def v = bList[bi][k]
        if (v instanceof Number) {
          sum += ((Number) v).doubleValue()
          cnt++
        }
      }
      if (cnt > 0) {
        double avg = sum / cnt
        int dec = (keyIsBin[k] == true) ? 4 : 2
        double scale = (dec == 4) ? 10000.0d : 100.0d
        double rounded = Math.round(avg * scale) / scale
        out[k] = (rounded == Math.rint(rounded)) ? (long) rounded : rounded
      }
    }
    sb.append(groovy.json.JsonOutput.toJson(out)).append("\n")
  }
  for (int i = 0; i < recs.size(); i++) {
    Map p = recs[i]
    long ep = (p.e ?: 0L) as Long
    if (ep - bucketEpoch < intervalMs) {
      bucket.add(p)
    } else {
      if (!bucket.isEmpty()) flushBucket(bucket)
      bucket = new ArrayList<Map>()
      bucket.add(p)
      bucketEpoch = ep
    }
  }
  if (!bucket.isEmpty()) flushBucket(bucket)
  String outTxt = sb.toString()
  if (outTxt) {
    cacheHistoricalDownsampledText(cacheKey, outTxt)
  }
  return outTxt
}

String readMetricFileResponseText(String dateStr, def rawSince = null, def rawGranularity = null) {
  if (!dateStr || !(dateStr ==~ ISO_DATE_PATTERN)) return ""
  TimeZone tz = location.timeZone ?: TimeZone.getDefault()
  String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
  if (dateStr < todayStr && rawGranularity != null) {
    int granMin = 1
    try { granMin = Integer.parseInt(rawGranularity.toString().trim()) } catch (Exception ignored) {}
    if (granMin in [5, 15, 60]) {
      return readDownsampledPastDayText(dateStr, granMin)
    }
  }
  String txt = readMetricFileTextForDate(dateStr)
  if (dateStr == todayStr && rawSince != null) {
    long sinceEp = 0L
    try { sinceEp = Long.parseLong(rawSince.toString().trim()) } catch (Exception ignored) {}
    if (sinceEp > 0L) {
      return extractDeviceTodayLinesSince(txt, sinceEp)
    }
  }
  return txt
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
  String text = readMetricFileResponseText(dateStr, params.since, params.granularity)
  Map<String, String> hdrs = (isImm && text)
    ? ["Cache-Control": "private, max-age=604800, immutable"]
    : ["Cache-Control": "no-store"]
  return render(contentType: "text/plain; charset=utf-8", headers: hdrs, data: text)
}

Map buildMetricFilesBatchPayload(def rawFrom, def rawTo, def rawDates, def rawTodaySince = null, def rawGranularity = null) {
  TimeZone tz = location.timeZone ?: TimeZone.getDefault()
  String todayStr = new Date(now()).format("yyyy-MM-dd", tz)
  long todaySinceEpoch = 0L
  if (rawTodaySince != null) {
    try { todaySinceEpoch = Long.parseLong(rawTodaySince.toString().trim()) } catch (Exception ignored) {}
  }
  int granMin = 1
  if (rawGranularity != null) {
    try { granMin = Integer.parseInt(rawGranularity.toString().trim()) } catch (Exception ignored) {}
    if (!(granMin in [5, 15, 60])) granMin = 1
  }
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
  Boolean todayDeltaApplied = false
  Map<String, String> filesMap = new LinkedHashMap<String, String>()
  targetDates.each { String d ->
    String txt = ""
    if (d < todayStr && granMin > 1) {
      txt = readDownsampledPastDayText(d, granMin)
    } else {
      txt = readMetricFileTextForDate(d)
      if (d == todayStr && todaySinceEpoch > 0L && txt) {
        txt = extractDeviceTodayLinesSince(txt, todaySinceEpoch)
        todayDeltaApplied = true
      }
    }
    if (txt != null && (txt.length() > 0 || (d == todayStr && todayDeltaApplied))) {
      filesMap[d] = txt
    }
  }
  Boolean allImmutable = (!targetDates.isEmpty() && targetDates.every { String d -> d < todayStr })
  return [
    success        : true,
    rev            : getDataRevision(),
    immutable      : allImmutable,
    granularity    : granMin,
    todayDelta     : todayDeltaApplied,
    todaySinceEpoch: (todayDeltaApplied ? todaySinceEpoch : 0L),
    files          : filesMap
  ]
}

def handleApiGetMetricFilesBatch() {
  if (!isConstantTimeTokenValid(params.access_token as String)) {
    warnLog("Rejected unauthorized request to /api/filesBatch.")
    return render(status: 401, text: "Unauthorized")
  }
  Map payload = buildMetricFilesBatchPayload(params.from, params.to, params.dates, params.todaySinceEpoch, params.granularity)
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
        filesCount     : emptyMetricFiles,
        weeklyStorageKb: getWeeklyStorageConsumptionKb()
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
        try {
          evts = dev.eventsSince(startDate)
        } catch (Exception e2) {
          warnLog("importDeviceHistoryRetroactively failed querying eventsSince for '${key}': ${e2.message}")
        }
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
        filesCount     : curMetricFiles,
        weeklyStorageKb: getWeeklyStorageConsumptionKb()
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
        } else {
          warnLog("importDeviceHistoryRetroactively failed saving merged records for ${dateStr}.")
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
      filesCount     : metricFilesCount,
      weeklyStorageKb: getWeeklyStorageConsumptionKb()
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
  def reqData = null
  try { reqData = request.JSON } catch (Exception ignored) {}
  String edKey = (params.editor_key ?: (reqData instanceof Map ? reqData.editor_key : null)) as String
  if (!isParentEditorKeyValid(edKey)) {
    warnLog("Rejected forbidden request to /api/importDeviceHistory (invalid or missing editor_key).")
    return render(status: 403, contentType: "application/json", data: groovy.json.JsonOutput.toJson([success: false, error: "Forbidden"]))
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
      filesCount     : (res.filesCount ?: 0),
      weeklyStorageKb: res.weeklyStorageKb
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