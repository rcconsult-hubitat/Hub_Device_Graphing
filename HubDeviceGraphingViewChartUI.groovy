library(
    name: "HubDeviceGraphingViewChartUI",
    namespace: "rcHubDeviceGraph",
    author: "Rasmus Christiansen",
    category: "Utility",
    description: "Chart.js Dashboard Renderer, Fullscreen Standalone View, and Multi-Graph SVG Renderer for Hub Device Graphing Graph."
)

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
        stripLibraryMarkers("""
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
onLivePointPolled: async function(recentLines) {
var self = this;
var latestAvailableDate = (self.availableDates && self.availableDates.length > 0) ? self.availableDates[self.availableDates.length - 1] : '';
var includesLatestDate = (self.currentPreset !== 'custom') || (!latestAvailableDate) || (self.currentToDate >= latestAvailableDate);
if (includesLatestDate) {
var mergeIncomingPoints = function(incomingList) {
if (!Array.isArray(incomingList) || incomingList.length === 0) return;
incomingList.forEach(function(pt) {
var existingIdx = -1;
for (var idx = self.loadedDataPoints.length - 1; idx >= Math.max(0, self.loadedDataPoints.length - 30); idx--) {
if (self.loadedDataPoints[idx].epoch === pt.epoch || Math.floor(Number(self.loadedDataPoints[idx].epoch || 0) / 60000) === Math.floor(Number(pt.epoch || 0) / 60000)) {
existingIdx = idx;
break;
}
}
if (existingIdx !== -1) {
self.loadedDataPoints[existingIdx] = Object.assign(Object.create(self.getPointProto()), self.loadedDataPoints[existingIdx], pt);
} else {
self.loadedDataPoints.push(pt);
}
});
};
if (Array.isArray(recentLines) && recentLines.length > 0) {
var seedRec = self.loadedDataPoints.length > 0 ? self.loadedDataPoints[self.loadedDataPoints.length - 1] : null;
mergeIncomingPoints(self.parseMetricContent(recentLines.join('\\n'), seedRec));
}
if (Array.isArray(self.pendingLines) && self.pendingLines.length > 0) {
var seedPend = self.loadedDataPoints.length > 0 ? self.loadedDataPoints[self.loadedDataPoints.length - 1] : null;
mergeIncomingPoints(self.parseMetricContent(self.pendingLines.join('\\n'), seedPend));
}
var liveEp = (self.liveMetrics && Number(self.liveMetrics.epoch) > 0) ? Number(self.liveMetrics.epoch) : 0;
if (liveEp > 0 && self.liveMetrics) {
var newPoint = Object.create(self.getPointProto());
newPoint.epoch = liveEp;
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
if (lastLoaded && Math.floor(Number(lastLoaded.epoch || 0) / 60000) === Math.floor(liveEp / 60000)) {
self.loadedDataPoints[self.loadedDataPoints.length - 1] = Object.assign(Object.create(self.getPointProto()), lastLoaded, newPoint);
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
var self = this;
var yAxisConfig = {
grid: { color: gridColor },
ticks: { color: tickColor }
};
var hasValues = Boolean(allRawValues && allRawValues.length > 0);
var minVal = 0, maxVal = 0;
if (hasValues) {
minVal = allRawValues[0];
maxVal = allRawValues[0];
for (var vIdx = 1; vIdx < allRawValues.length; vIdx++) {
var curVal = allRawValues[vIdx];
if (curVal < minVal) minVal = curVal;
if (curVal > maxVal) maxVal = curVal;
}
}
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
if (!hasValues) {
return {
min: 0,
max: 1,
beginAtZero: true,
grid: { color: gridColor },
ticks: {
stepSize: 0.25,
color: tickColor,
callback: function(v) { return self.formatNumber(Math.round(Number(v) * 100), 0) + '%'; }
}
};
}
var bMin = minVal;
var bMax = maxVal;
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
callback: function(v) { return self.formatNumber(Math.round(Number(v) * 1000) / 10, 1) + '%'; }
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
callback: function(v) { return self.formatNumber(Math.round(Number(v) * 100), 0) + '%'; }
}
};
}
if (!hasValues) {
yAxisConfig.min = 0;
yAxisConfig.max = 10;
yAxisConfig.beginAtZero = true;
return yAxisConfig;
}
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
if (!params.has(paramKey)) return {};
var rawVal = params.get(paramKey);
if (!rawVal) return {};
try {
var parsed = JSON.parse(rawVal);
if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) return parsed;
} catch (e1) {
try {
var parsed2 = JSON.parse(decodeURIComponent(rawVal));
if (parsed2 && typeof parsed2 === 'object' && !Array.isArray(parsed2)) return parsed2;
} catch (e2) {}
}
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
        """)
    }
}

String getDashboardChartJs(Boolean isStandalone = false) {
    String cacheKey = isStandalone ? "dashboardChartJs_true" : "dashboardChartJs_false"
    return getCachedChildStaticString(cacheKey) {
        String renderTargetContainer = isStandalone ? "chartsContainer" : "mainChartsContainer"
        String canvasPrefix = isStandalone ? "chartCanvas_" : "mainCanvas_"
        String containerClass = isStandalone ? "chart-card" : "chart-card-main"

        stripLibraryMarkers("""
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
if (p._g === intervalMin) {
if (bucket.length > 0) { flushBucket(bucket); bucket = []; }
aggregated.push(p);
bucketEpoch = p.epoch + intervalMs;
} else if (bucket.length === 0) {
bucket = [p];
bucketEpoch = p.epoch;
} else if (p.epoch - bucketEpoch < intervalMs) {
bucket.push(p);
} else {
flushBucket(bucket);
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
var tfTag = String(self.hubTimeFormat || window._rcHubTimeFormat || '24');
var cacheSig = gran + '|' + smoothingMode + '|' + tfTag + '|' + rawLen + '|' + firstEp + '|' + lastEp + '|' + lastVal;
if (!self._seriesCache) self._seriesCache = {};
var hit = self._seriesCache[k];
if (hit && hit.sig === cacheSig) {
return hit;
}
var binRawCount = 0, binActiveSum = 0, binTransitions = 0, binPrevVal = null, binLastVal = null;
if (binMeta && rawLen > 0) {
for (var bi = 0; bi < rawLen; bi++) {
var ptB = rawPts[bi];
if (ptB._bs && Array.isArray(ptB._bs[k])) {
var bs = ptB._bs[k];
binRawCount += Number(bs[0] || 0);
binActiveSum += Number(bs[1] || 0);
binTransitions += Number(bs[2] || 0);
if (binPrevVal === 0 && Number(bs[3]) === 1) binTransitions++;
binPrevVal = Number(bs[4]);
binLastVal = Number(bs[4]);
} else if (!ptB._g) {
var bvRaw = ptB[k];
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
if (e) { e.preventDefault(); e.stopPropagation(); }""" + "\n" + """card.classList.remove('drag-over');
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
if (minEl) minEl.textContent = self.formatNumber(prepZero.binTransitions, 0);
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
}""" + "\n" + """}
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
if (minEl) minEl.textContent = self.formatNumber(prep.binTransitions, 0);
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
lbl += self.formatNumber(Math.round(yv * 1000) / 10, 1) + '% ' + bm[1];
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
        """)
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
        b.append("if (boot && boot.hubTimeFormat) window._rcHubTimeFormat = boot.hubTimeFormat;\n")
        b.append(stripLibraryMarkers("""
var StandaloneApp = Object.assign({
isStandaloneEndpoint: true,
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
if (window._rcStandaloneResizeCleanup) window._rcStandaloneResizeCleanup();
var onFsResize = function() {
if (fsResizeTimer) clearTimeout(fsResizeTimer);
fsResizeTimer = setTimeout(function() {
fsResizeTimer = null;
self.renderAllCharts();
}, 100);
};
window.addEventListener('resize', onFsResize);
window._rcStandaloneResizeCleanup = function() {
if (fsResizeTimer) clearTimeout(fsResizeTimer);
window.removeEventListener('resize', onFsResize);
};
},
        """))
        b.append(pBoot.dataAndLiveJs ?: "")
        b.append("\n")
        b.append(getSharedChartEndpointConfigJs())
        b.append("\n")
        b.append(getDashboardChartJs(true))
        b.append(stripLibraryMarkers("""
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
};"""))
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
    String hubTimeFormat = (boot.hubTimeFormat ?: "24").toString()

    String bootJson = safeInlineJson([
        parentId          : (boot.parentId ?: "").toString(),
        hubTimeZone       : hubTz,
        hubTimeFormat     : hubTimeFormat,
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

    String parentStaticVer = (boot.staticVersion ?: "s54").toString()
    String mountFn = "_rcMountDeviceStandalone_${CHILD_STATIC_VERSION}"
    String relCssUrl = "api/asset?k=child_css&v=${CHILD_STATIC_VERSION}_${parentStaticVer}&access_token=${tokenEnc}"
    String relJsUrl = "api/asset?k=standalone_js&v=${CHILD_STATIC_VERSION}_${parentStaticVer}&access_token=${tokenEnc}"

    StringBuilder sb = new StringBuilder(8192)
    sb.append(stripLibraryMarkers("""<!DOCTYPE html>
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
${getSharedChartPreloadLinks(includeZoom)}"""))
    if (childToken) {
        sb.append("""<link rel="stylesheet" href="${relCssUrl}">""")
    } else {
        sb.append("<style class=\"rc-theme-style\">")
        sb.append(boot.cssBlock ?: "")
        sb.append("\n")
        sb.append(getSubAppCssBlock())
        sb.append("</style>")
    }
    sb.append(stripLibraryMarkers("""<style>body{background-color:var(--surface-ground,#f4f6f9);color:var(--text-color,#212529);padding:15px;margin:0;font-family:var(--font-family,Roboto,system-ui,-apple-system,sans-serif);transition:background-color 0.2s ease,color 0.2s ease}.chart-card{background:var(--surface-card,#ffffff);border-radius:var(--border-radius,0.5rem);padding:15px;border:1px solid var(--surface-border,#dee2e6);min-width:0;box-sizing:border-box}</style>
</head>
<body>
<div class="w-full p-0" id="chartsContainer"></div>"""))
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
        b.append("if (boot && boot.hubTimeFormat) window._rcHubTimeFormat = boot.hubTimeFormat;\n")
        b.append(stripLibraryMarkers("""
var SvgExportApp = Object.assign({
isStandaloneEndpoint: true,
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
if (window._rcSvgResizeCleanup) window._rcSvgResizeCleanup();
var onSvgResize = function() {
if (fsResizeTimer) clearTimeout(fsResizeTimer);
fsResizeTimer = setTimeout(function() {
fsResizeTimer = null;
self.renderAllCharts();
}, 100);
};
window.addEventListener('resize', onSvgResize);
window._rcSvgResizeCleanup = function() {
if (fsResizeTimer) clearTimeout(fsResizeTimer);
window.removeEventListener('resize', onSvgResize);
};
},
        """))
        b.append(pBoot.dataAndLiveJs ?: "")
        b.append("\n")
        b.append(getSharedChartEndpointConfigJs())
        b.append("\n")
        b.append(getDashboardChartJs(true))
        b.append(stripLibraryMarkers("""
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
var hRaw = String(self.customHeight || '').trim().toLowerCase();
if (hRaw.slice(-1) === '%' || hRaw.slice(-2) === 'vh') {
var pctVal = Math.max(0, Math.min(100, parseFloat(hRaw) || 0));
if (pctVal <= 0) {
container.innerHTML = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 1" width="100%" height="0"></svg>';
return;
}
cardH = Math.max(100, Math.round(760 * (pctVal / 100)));
} else if (hRaw.slice(-3) === 'rem' || hRaw.slice(-2) === 'em') {
var emVal = Math.max(1, parseFloat(hRaw) || 20);
cardH = Math.max(100, Math.min(10000, Math.round(emVal * 16)));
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
statsSubtitle = prep.binMeta[1] + ': ' + self.formatNumber(prep.binActivePct) + '%   |   Events: ' + self.formatNumber(prep.binTransitions, 0) + '   |   Last: ' + prep.binLastState;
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
};"""))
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
    String hubTimeFormat = (boot.hubTimeFormat ?: "24").toString()

    String bootJson = safeInlineJson([
        parentId          : (boot.parentId ?: "").toString(),
        hubTimeZone       : hubTz,
        hubTimeFormat     : hubTimeFormat,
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

    String parentStaticVer = (boot.staticVersion ?: "s54").toString()
    String mountFn = "_rcMountDeviceSvg_${CHILD_STATIC_VERSION}"
    String relJsUrl = "api/asset?k=svg_js&v=${CHILD_STATIC_VERSION}_${parentStaticVer}&access_token=${tokenEnc}"

    StringBuilder sb = new StringBuilder(8192)
    sb.append(stripLibraryMarkers("""<!DOCTYPE html>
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
<div id="exportCanvasHost"></div>"""))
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