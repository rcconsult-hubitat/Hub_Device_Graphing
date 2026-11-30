# Hub Sensor Graphing for Hubitat Elevation

**Hub Sensor Graphing** (`rcHubSensorGraph`) is a self-contained, long-term numeric & binary device/sensor historian and visualization suite for **Hubitat Elevation**. It captures live state transitions and aligned 1-minute time-series snapshots across **25 standard Hubitat capabilities** (12 numeric + 13 binary state capabilities), compresses multi-year archives into Hubitat File Manager using **Columnar Delta v2 + GZIP**, and serves customizable interactive **Chart.js** views and lightweight **SVG** dashboard images via reusable Child Graph View Sub-Apps.

---

## What User Needs It Solves

1. **Long-Term Sensor & Binary State History Without Database Bloat**
   To keep automations fast, Hubitat automatically trims device event history (often retaining only a small number of recent events per attribute). That makes comparing room temperatures across seasons, tracking battery discharge curves over months, auditing whole-home power/energy usage, or reviewing door/motion/thermostat/valve activity over weeks impossible with native device history alone. Hub Sensor Graphing stores up to **10 years (3,650 days)** of compressed daily logs in **Hubitat File Manager** without increasing your H2 database size.
2. **Capturing Fast Spikes, Binary Transitions, *and* Steady Trends (Hybrid Collection)**
   Pure interval polling misses short sub-minute spikes or brief door/motion openings, while pure event logging generates irregular timelines and excessive disk writes for chatty sensors. Hub Sensor Graphing combines **real-time event subscriptions in RAM** with an **aligned 1-minute recording grid**—preserving live changes while keeping timelines uniform, fast to query, and tiny on disk.
3. **No External NAS, Raspberry Pi, or Cloud Required**
   Eliminates the need to set up and maintain InfluxDB, Grafana, Prometheus, MakerAPI exporters, or cloud logging services just to visualize your home's climate, energy, air quality, security sensors, switches, and battery trends.
4. **Instant Day-One Charts via Hubitat History Backfill**
   Instead of staring at empty charts after installation, the built-in **Backfill Sensor History from Hubitat** tool scans Hubitat's existing device event database for all selected devices and non-destructively merges that history into daily log files immediately.
5. **Clean Curves Without Altering Raw Data**
   Wireless temperature, humidity, illuminance, and power sensors often exhibit brief quantization ticks or draft jitter. Child views offer 4 levels of **non-destructive visual smoothing** (`Off`, `Light`, `Medium`, `High`) that clean up numeric curves while leaving stored raw readings and Min/Max/Avg statistics 100% untouched.

---

## Supported Device & Sensor Capabilities (25 Categories)

Units are automatically resolved from each device's live state (with automatic `°C` / `°F` fallback based on your hub's temperature scale), and binary state streams are plotted with clear state labels:

| Category (A–Z) | Hubitat Capability | Tracked Attribute | Type | Unit / States |
| :--- | :--- | :--- | :--- | :--- |
| **Acceleration / Vibration Sensors** | `capability.accelerationSensor` | `acceleration` | Binary | `Active` / `Inactive` |
| **Air Quality Sensors** | `capability.airQuality` | `airQualityIndex` | Numeric | `AQI` (`0` dec) |
| **Battery Level Devices** | `capability.battery` | `battery` | Numeric | `%` (`1` dec) |
| **Carbon Dioxide (CO₂) Sensors** | `capability.carbonDioxideMeasurement` | `carbonDioxide` | Numeric | `ppm` (`0` dec) |
| **Carbon Monoxide Detectors** | `capability.carbonMonoxideDetector` | `carbonMonoxide` | Binary | `Detected` / `Clear` |
| **Contact Sensors** | `capability.contactSensor` | `contact` | Binary | `Open` / `Closed` |
| **Current / Amperage Meters** | `capability.currentMeter` | `amperage` | Numeric | `A` (`2` dec) |
| **Energy Meters** | `capability.energyMeter` | `energy` | Numeric | `kWh` (`2` dec) |
| **Humidity Sensors** | `capability.relativeHumidityMeasurement` | `humidity` | Numeric | `%` (`2` dec) |
| **Illuminance (Light) Sensors** | `capability.illuminanceMeasurement` | `illuminance` | Numeric | `lx` (`1` dec) |
| **Locks** | `capability.lock` | `lock` | Binary | `Unlocked` / `Locked` |
| **Motion Sensors** | `capability.motionSensor` | `motion` | Binary | `Active` / `Inactive` |
| **Power Meters** | `capability.powerMeter` | `power` | Numeric | `W` (`2` dec) |
| **Presence Sensors** | `capability.presenceSensor` | `presence` | Binary | `Present` / `Not Present` |
| **Pressure Sensors** | `capability.pressureMeasurement` | `pressure` | Numeric | `hPa` (`2` dec) |
| **Shock / Glass Break Sensors** | `capability.shockSensor` | `shock` | Binary | `Detected` / `Clear` |
| **Smoke Detectors** | `capability.smokeDetector` | `smoke` | Binary | `Detected` / `Clear` |
| **Sound Sensors** | `capability.soundSensor` | `sound` | Binary | `Detected` / `Not Detected` |
| **Switches & Outlets** | `capability.switch` | `switch` | Binary | `On` / `Off` |
| **Temperature Sensors** | `capability.temperatureMeasurement` | `temperature` | Numeric | `°C` / `°F` (`2` dec) |
| **Thermostat Operating State** | `capability.thermostatOperatingState` | `thermostatOperatingState` | Binary | `Active` / `Idle` |
| **UV Index Sensors** | `capability.ultravioletIndex` | `ultravioletIndex` | Numeric | `UV` (`1` dec) |
| **Valves** | `capability.valve` | `valve` | Binary | `Open` / `Closed` |
| **Voltage Sensors** | `capability.voltageMeasurement` | `voltage` | Numeric | `V` (`2` dec) |
| **Water / Leak Sensors** | `capability.waterSensor` | `water` | Binary | `Wet` / `Dry` |

---

## How It Works

### 1. Hybrid Event + 1-Minute Grid Engine
- **In-Memory Event Window (`HYBRID_EVENT_WINDOW`)**: Subscribes directly to the attributes of your selected numeric and binary devices. Incoming events are parsed and tracked immediately in memory (updating live values and preserving brief sub-minute state transitions or peaks).
- **1-Minute Snapshot & 5-Minute Batched Flush (`WRITE_BUFFER`)**: Every minute (`0 * * ? * *`), `takeMeasurement` builds a sparse JSON record (`s_<deviceId>_<attribute>`) for active streams and appends it to an in-memory buffer. The buffer flushes to Hubitat File Manager (`rc_sensor_metrics_YYYY-MM-DD.json`) every **5 samples** (or immediately on app update, export, or nightly rollover) to minimize flash storage writes.
- **Real-Time Pending Merge**: Unflushed in-memory lines for today are automatically included when rendering Child Sub-App previews, Fullscreen pages, or SVG endpoints, giving live 1-minute responsiveness.

### 2. Nightly Columnar Delta v2 + GZIP Rollover
- At **00:02 local hub time** (`nightlyGzipCleanup`), completed prior-day `.json` files are converted into **Columnar Delta v2** format (delta-encoded timestamps and per-attribute scaled integer delta arrays) and compressed with GZIP into `rc_sensor_metrics_YYYY-MM-DD.json.gz`.
- Daily files older than your configured **Data Retention** window (`1`–`3650` days) are automatically deleted.

### 3. Parent / Child Sub-App Architecture & Security
- **Parent App (`Hub Sensor Graphing`)**: Features `installOnOpen` one-step setup, native Hubitat UI2 styling, an enhanced searchable device/sensor picker (with **All / Numeric / Binary** filter tabs), hybrid event/cron collection, live values, history backfill, JSON/CSV import & export, and child view management.
- **Child App (`Hub Sensor Graphing View`)**: Each saved view is a standalone child app with its own independent OAuth `access_token`, interactive Chart.js editor/fullscreen endpoint, and server-rendered SVG endpoint for dashboards.
- **Hardened Security & Log Hygiene**: Uses constant-time token verification (`MessageDigest.isEqual`), Subresource Integrity (`SRI` SHA-384 hashes) on external Chart.js/Hammer.js/Zoom CDN scripts, `same-origin` referrer policy, strict regex validation on filenames and sensor keys, a 20 MB GZIP decompression guard, and automatic credential/token redaction in logs.

---

## Installation

### Via Hubitat Package Manager (Recommended)
1. Open **Hubitat Package Manager (HPM)** on your hub.
2. Search for **Hub Sensor Graphing** (via **Search by Keywords** or **Browse by Tags**), or select **Install** -> **From a URL** and paste:
   ```text
   https://raw.githubusercontent.com/rcconsult-hubitat/Hub_Sensor_Graphing/main/packageManifest.json
   ```
3. Follow the prompts. HPM will install both **Hub Sensor Graphing** and **Hub Sensor Graphing View** and enable **OAuth** on both automatically.
4. Go to **Apps** -> **Add User App** -> **Hub Sensor Graphing** (installs immediately on open).

### Manual Installation
1. In Hubitat **Developer Tools -> Apps Code**, click **New App**, import or paste `Hub_Sensor_Graphing.groovy`, click **Save**, then click **OAuth** -> **Enable OAuth in App** -> **Update**.
2. Click **New App** again, import or paste `Hub_Sensor_Graphing_View.groovy`, click **Save**, then click **OAuth** -> **Enable OAuth in App** -> **Update**.
3. Go to **Apps** -> **Add User App** -> **Hub Sensor Graphing**.

---

## Configuration Reference

### Parent App — Device & Sensor Collection Settings (`Configure` / Gear Icon)

| Section | Setting | Default | Description |
| :--- | :--- | :--- | :--- |
| **Collection and Retention** | **Enable Data Collection** | `Enabled` | Starts or pauses device event subscriptions and 1-minute snapshot logging while keeping stored history accessible. |
| | **Collection Mode** | `Hybrid (Live Events + 1-Minute Grid)` | Read-only indicator of the hybrid RAM event capture + 1-minute snapshot pipeline. |
| | **Data Retention (Days)** | `365` | Number of days (`1` to `3650`) to retain daily `.json.gz` sensor archives in File Manager before automatic nightly purge. |
| **Devices & Sensors to Collect** | **Modern Device & Sensor Selector** *(25 Capability Pickers)* | *None* | Select any combination of the 25 supported numeric and binary capabilities. Includes **All / Numeric / Binary** type filter tabs, global device search, per-category search filters, and bulk Select All / Clear controls. Categories with no matching devices on your hub are automatically hidden. |
| **Security & OAuth Token** | **Regenerate OAuth Token** | *Action button* | Revokes the parent app's current OAuth `access_token` and generates a new one. |
| **Logging** | **Enable Debug Logging** | `Disabled` | Enables detailed diagnostic logging in Hubitat **Logs** (tokens and keys are automatically redacted). |

### Parent App — Main Dashboard Panels
- **Overview KPI Cards**: Shows total tracked streams, unique device count, configured Graph Sub-Apps, and total recorded days/files on the hub.
- **Sub App Management**:
  - View, **Open**, or **Delete** existing **Hub Sensor Graphing View** child sub-apps.
  - Create a new view by entering an optional name and clicking **Save** or **Save and Open new Sub App**.
- **Live Values**: Real-time table displaying the latest reading/state and unit for every selected stream.
- **File Management**:
  - **Export Sensor Data**: Choose a `From` / `To` date range and export sensor time-series data to **JSON** or **CSV**.
  - **Import Sensor Data**: Upload external `.json` or `.csv` files into Hubitat File Manager (merges records by timestamp, overwriting duplicate timestamps with imported entries).
  - **Backfill Sensor History from Hubitat**: Non-destructively imports historical events currently stored in Hubitat's internal device database for all selected devices into daily log files.
  - **Hubitat File Manager**: Direct link to `/hub/fileManager`.
  - **Reset Storage (`Clear All Data`)**: Confirmation-protected deletion of all `rc_sensor_metrics_*` files and caches.

---

### Child App — Graph View Settings (`Hub Sensor Graphing View`)

Each child view contains three collapsible sections: **Graph Settings**, **Preview**, and **Urls for fullscreen and SVG image**.

#### 1. General Settings
| Setting | Options / Format | Default | Description |
| :--- | :--- | :--- | :--- |
| **Sub-App Name** | Free text (up to 100 chars) | Auto-named | Sets the child app's display name in Hubitat's **Apps** list and view headers. |
| **Date Range** | `Latest Day`, `Latest Week`, `Latest Month`, `Latest Year`, `Specific Date Range...` | `Latest Month` | Time range of daily `.json` / `.json.gz` sensor files to load and render. |
| **View Granularity** | `Raw (1m)`, `5-Minute Average`, `15-Minute Average`, `1-Hour Average` | `1-Hour Average` | Aggregates readings into 5, 15, or 60-minute averages for faster multi-week/month rendering. |
| **Graph Smoothing** | `Off (Raw Data)`, `Light`, `Medium`, `High` | `Off` | Visual-only curve filter for numeric streams (raw data and Min/Max/Avg stats are never modified):<br>• **Off**: Exact readings.<br>• **Light**: Removes 1–3m sensor ticks (~7m median + moving average).<br>• **Medium**: Filters brief drafts/step noise (~15m median + weighted average).<br>• **High**: Broad ~30–45m median + weighted trend curve for multi-day views. |
| **Y-Axis Scaling** | `Full Range`, `Adjusted Range (±10%)` | `Adjusted Range (±10%)` | `Full Range` starts at `0`; `Adjusted Range` frames `±10%` around visible min/max readings (ideal for room temperature & atmospheric pressure). |
| **Graph Titles** | `Show Titles`, `Hide Titles` | `Show Titles` | Shows or hides the title header above each sensor chart card. |
| **Min / Max / Avg Stats** | `Show Stats`, `Hide Stats` | `Show Stats` | Shows or hides the **Min**, **Avg**, **Max**, and **Latest** summary badges on each chart card. |
| **Crosshair / Synchronized Scrubbing** | `Enabled`, `Disabled` | `Enabled` | Draws a synchronized vertical time crosshair and simultaneous tooltips across all visible sensor charts when hovering any graph. |
| **Theme** | `Auto (System Default)`, `Light`, `Dark` | `Auto` | Switches between Light mode, Dark mode, or automatic OS/browser theme detection. |
| **Graph Zoom & Pan** | `Disabled`, `Enabled` | `Disabled` | Enables mouse-wheel / pinch zooming and click-drag panning along the time axis. |
| **Columns** | `1` to `10` | `1` | Number of side-by-side grid columns for multi-sensor dashboards. |
| **Graph Height** | CSS length (`px`, `%`, `vh`, `rem`, `em`) | `320px` | Height of each chart canvas in Fullscreen and SVG outputs. |

#### 2. Sensors Selection, Ordering, Custom Labels & Colors
- **Drag-and-Drop Ordering**: Reorder sensor charts in the grid via drag handles.
- **Per-View Visibility Toggle**: Choose exactly which tracked devices/sensors appear in this specific view (e.g., one Sub-App for *Climate*, another for *Power & Energy*, another for *Doors & Motion*, another for *Battery Health*).
- **Custom Title & Color Picker**: Assign custom display names and `#RRGGBB` hex colors per stream.

#### 3. Dashboard & External Embed URLs
Every child view provides four ready-to-copy local hub URLs (authenticated with that child view's dedicated OAuth token):
- **Compact SVG URL** *(Recommended for Dashboards)*: `/apps/api/<childId>/svg?id=<childId>&access_token=<token>` — Short image URL that automatically reflects future setting changes saved in the child app.
- **SVG URL (Full Parameters)**: Stateless SVG URL with all styling, sensor, smoothing, and range parameters encoded in the query string.
- **Fullscreen Compact URL** *(Recommended for Kiosks / Iframes / Bookmarks)*: `/apps/api/<childId>/fullscreen?id=<childId>&access_token=<token>` — Interactive Chart.js page linked to the child app's saved settings.
- **Fullscreen URL (Full Parameters)**: Full query-string interactive Chart.js URL.

---

## Repository Policy

This repository serves as an automated release mirror for **Hubitat Package Manager (HPM)** and is maintained directly from the author's local workspace. External Pull Requests and GitHub Issues are disabled.

## License

Released under the [MIT License](LICENSE).
