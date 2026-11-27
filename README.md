# Hub Sensor Graphing for Hubitat Elevation

**Hub Sensor Graphing** (`rcHubSensorGraph`) is a self-contained, long-term numeric sensor historian and visualization suite for **Hubitat Elevation**. It captures live events and aligned 1-minute time-series snapshots across 12 standard Hubitat sensor capabilities, compresses multi-year archives into Hubitat File Manager using **Columnar Delta v2 + GZIP**, and serves customizable interactive **Chart.js** views and lightweight **SVG** dashboard images via reusable Child Graph View Sub-Apps.

---

## What User Needs It Solves

1. **Long-Term Sensor History Without Database Bloat**
   To keep automations fast, Hubitat automatically trims device event history (often retaining only a small number of recent events per attribute). That makes comparing room temperatures across seasons, tracking battery discharge curves over months, or auditing whole-home power/energy usage impossible with native device history alone. Hub Sensor Graphing stores up to **10 years (3,650 days)** of compressed daily logs in **Hubitat File Manager** without increasing your H2 database size.
2. **Capturing Fast Spikes *and* Steady Trends (Hybrid Collection)**
   Pure interval polling misses short sub-minute spikes (such as an appliance startup surge on a power meter), while pure event logging generates irregular timelines and excessive disk writes for chatty sensors. Hub Sensor Graphing combines **real-time event subscriptions in RAM** with an **aligned 1-minute recording grid**—preserving live readings while keeping timelines uniform, fast to query, and tiny on disk.
3. **No External NAS, Raspberry Pi, or Cloud Required**
   Eliminates the need to set up and maintain InfluxDB, Grafana, Prometheus, MakerAPI exporters, or cloud logging services just to visualize your home's climate, energy, air quality, and battery trends.
4. **Instant Day-One Charts via Hubitat History Backfill**
   Instead of staring at empty charts after installation, the built-in **Backfill Sensor History from Hubitat** tool scans Hubitat's existing device event database for all selected sensors and non-destructively merges that history into daily log files immediately.
5. **Clean Curves Without Altering Raw Data**
   Wireless temperature, humidity, illuminance, and power sensors often exhibit brief quantization ticks or draft jitter. Child views offer 4 levels of **non-destructive visual smoothing** (`Off`, `Light`, `Medium`, `High`) that clean up plotted curves while leaving stored raw readings and Min/Max/Avg statistics 100% untouched.

---

## Supported Sensor Capabilities (12 Categories)

Units are automatically resolved from each device's live state (with automatic `°C` / `°F` fallback based on your hub's temperature scale):

| Sensor Category | Hubitat Capability | Tracked Attribute | Default Unit | Precision |
| :--- | :--- | :--- | :--- | :--- |
| **Air Quality Sensors** | `capability.airQuality` | `airQualityIndex` | `AQI` | `0` dec |
| **Battery Level Devices** | `capability.battery` | `battery` | `%` | `1` dec |
| **Carbon Dioxide (CO₂) Sensors** | `capability.carbonDioxideMeasurement` | `carbonDioxide` | `ppm` | `0` dec |
| **Current / Amperage Meters** | `capability.currentMeter` | `amperage` | `A` | `2` dec |
| **Energy Meters** | `capability.energyMeter` | `energy` | `kWh` | `2` dec |
| **Humidity Sensors** | `capability.relativeHumidityMeasurement` | `humidity` | `%` | `2` dec |
| **Illuminance (Light) Sensors** | `capability.illuminanceMeasurement` | `illuminance` | `lx` | `1` dec |
| **Power Meters** | `capability.powerMeter` | `power` | `W` | `2` dec |
| **Pressure Sensors** | `capability.pressureMeasurement` | `pressure` | `hPa` | `2` dec |
| **Temperature Sensors** | `capability.temperatureMeasurement` | `temperature` | `°C` / `°F` | `2` dec |
| **UV Index Sensors** | `capability.ultravioletIndex` | `ultravioletIndex` | `UV` | `1` dec |
| **Voltage Sensors** | `capability.voltageMeasurement` | `voltage` | `voltage` (`V`) | `2` dec |

---

## How It Works

### 1. Hybrid Event + 1-Minute Grid Engine
- **In-Memory Event Window (`HYBRID_EVENT_WINDOW`)**: Subscribes directly to the attributes of your selected devices. Incoming numeric events are parsed and tracked immediately in memory (updating live values and tracking sub-minute activity).
- **1-Minute Snapshot & 5-Minute Batched Flush (`WRITE_BUFFER`)**: Every minute (`0 * * ? * *`), `takeMeasurement` builds a sparse JSON record (`s_<deviceId>_<attribute>`) for active streams and appends it to an in-memory buffer. The buffer flushes to Hubitat File Manager (`rc_sensor_metrics_YYYY-MM-DD.json`) every **5 samples** (or immediately on app update, export, or nightly rollover) to minimize flash storage writes.
- **Real-Time Pending Merge**: Unflushed in-memory lines for today are automatically included when rendering Child Sub-App previews, Fullscreen pages, or SVG endpoints, giving live 1-minute responsiveness.

### 2. Nightly Columnar Delta v2 + GZIP Rollover
- At **00:02 local hub time** (`nightlyGzipCleanup`), completed prior-day `.json` files are converted into **Columnar Delta v2** format (delta-encoded timestamps and fixed-point integer delta arrays per sensor stream) and compressed with GZIP into `rc_sensor_metrics_YYYY-MM-DD.json.gz`.
- Daily files older than your configured **Data Retention** window (`1`–`3650` days) are automatically deleted.

### 3. Parent / Child Sub-App Architecture & Security
- **Parent App (`Hub Sensor Graphing`)**: Handles sensor selection (with an enhanced PrimeVue searchable multi-category picker), hybrid event/cron collection, live sensor values, history backfill, JSON/CSV import & export, and child view management.
- **Child App (`Hub Sensor Graphing View`)**: Each saved view is a standalone child app with its own independent OAuth `access_token`, interactive Chart.js editor/fullscreen endpoint, and server-rendered SVG endpoint for dashboards.
- **Hardened Security**: Uses constant-time token verification (`MessageDigest.isEqual`), Subresource Integrity (`SRI` SHA-384 hashes) on external Chart.js/Hammer.js/Zoom CDN scripts, `same-origin` referrer policy, strict regex validation on filenames and sensor keys, and a 20 MB GZIP decompression guard.

---

## Installation

### Via Hubitat Package Manager (Recommended)
1. Open **Hubitat Package Manager (HPM)** on your hub.
2. Select **Install** -> **From a URL**.
3. Paste the package manifest URL:
   ```text
   https://raw.githubusercontent.com/rcconsult-hubitat/Hub_Sensor_Graphing/main/packageManifest.json
   ```
4. Follow the prompts. HPM will install both **Hub Sensor Graphing** and **Hub Sensor Graphing View** and enable **OAuth** on both automatically.
5. Go to **Apps** -> **Add User App** -> **Hub Sensor Graphing**.

### Manual Installation
1. In Hubitat **Developer Tools -> Apps Code**, click **New App**, import or paste `Hub_Sensor_Graphing.groovy`, click **Save**, then click **OAuth** -> **Enable OAuth in App** -> **Update**.
2. Click **New App** again, import or paste `Hub_Sensor_Graphing_View.groovy`, click **Save**, then click **OAuth** -> **Enable OAuth in App** -> **Update**.
3. Go to **Apps** -> **Add User App** -> **Hub Sensor Graphing**.

---

## Configuration Reference

### Parent App — Sensor Collection Settings (`Configure` / Gear Icon)

| Section | Setting | Default | Description |
| :--- | :--- | :--- | :--- |
| **Collection and Retention** | **Enable Data Collection** | `Enabled` | Starts or pauses sensor event subscriptions and 1-minute snapshot logging while keeping stored history accessible. |
| | **Collection Mode** | `Hybrid (Live Events + 1-Minute Grid)` | Read-only indicator of the hybrid RAM event capture + 1-minute snapshot pipeline. |
| | **Data Retention (Days)** | `365` | Number of days (`1` to `3650`) to retain daily `.json.gz` sensor archives in File Manager before automatic nightly purge. |
| **Sensors to Collect** | **Modern Sensor Selector** *(12 Capability Pickers)* | *None* | Select any combination of Air Quality, Battery, CO₂, Current, Energy, Humidity, Illuminance, Power, Pressure, Temperature, UV Index, and Voltage devices. Includes global search, per-category search filters, and bulk select/clear controls. Categories with no matching devices on your hub are automatically hidden. |
| **Security & OAuth Token** | **Regenerate OAuth Token** | *Action button* | Revokes the parent app's current OAuth `access_token` and generates a new one. |
| **Logging** | **Enable Debug Logging** | `Disabled` | Enables detailed diagnostic logging in Hubitat **Logs**. |

### Parent App — Main Dashboard Panels
- **Overview KPI Cards**: Shows total tracked sensor streams, unique device count, configured Graph Sub-Apps, and total recorded days/files on the hub.
- **Sub App Management**:
  - View, **Open**, or **Delete** existing **Hub Sensor Graphing View** child sub-apps.
  - Create a new view by entering an optional name and clicking **Save** or **Save and Open new Sub App**.
- **Live Values**: Real-time table displaying the latest reading and unit for every selected sensor stream.
- **File Management**:
  - **Export Sensor Data**: Choose a `From` / `To` date range and export sensor time-series data to **JSON** or **CSV**.
  - **Import Sensor Data**: Upload external `.json` or `.csv` files into Hubitat File Manager (merges records by timestamp, overwriting duplicate timestamps with imported entries).
  - **Backfill Sensor History from Hubitat**: Non-destructively imports historical events currently stored in Hubitat's internal device database for all selected sensors into daily log files.
  - **Hubitat File Manager**: Direct link to `/hub/fileManager`.
  - **Reset Storage (`Clear All Data`)**: Confirmation-protected deletion of all `rc_sensor_metrics_*` files and caches.

---

### Child App — Graph View Settings (`Hub Sensor Graphing View`)

Each child view contains three collapsible sections: **Graph Settings**, **Preview**, and **Urls for fullscreen and SVG image**.

#### 1. General Settings
| Setting | Options / Format | Default | Description |
| :--- | :--- | :--- | :--- |
| **Sub-App Name** | Free text (up to 100 chars) | Auto-named | Sets the child app's display name in Hubitat's **Apps** list and view headers. |
| **Date Range** | `Latest Day`, `Latest Week`, `Latest Month`, `Latest Year`, `Specific Date Range...` | `Latest Day` | Time range of daily `.json` / `.json.gz` sensor files to load and render. |
| **View Granularity** | `Raw (1m)`, `5-Minute Average`, `15-Minute Average`, `1-Hour Average` | `Raw (1m)` | Aggregates readings into 5, 15, or 60-minute averages for faster multi-week/month rendering. |
| **Graph Smoothing** | `Off (Raw Data)`, `Light`, `Medium`, `High` | `Off` | Visual-only curve filter (raw data and Min/Max/Avg stats are never modified):<br>• **Off**: Exact readings.<br>• **Light**: Removes 1–3m sensor ticks (~7m median + moving average).<br>• **Medium**: Filters brief drafts/step noise (~15m median + weighted average).<br>• **High**: Broad ~30–45m median + weighted trend curve for multi-day views. |
| **Y-Axis Scaling** | `Full Range`, `Adjusted Range (±10%)` | `Full Range` | `Full Range` starts at `0`; `Adjusted Range` frames `±10%` around visible min/max readings (ideal for room temperature & atmospheric pressure). |
| **Graph Titles** | `Show Titles`, `Hide Titles` | `Show Titles` | Shows or hides the title header above each sensor chart card. |
| **Min / Max / Avg Stats** | `Show Stats`, `Hide Stats` | `Show Stats` | Shows or hides the **Min**, **Avg**, **Max**, and **Latest** summary badges on each chart card. |
| **Crosshair / Synchronized Scrubbing** | `Enabled`, `Disabled` | `Enabled` | Draws a synchronized vertical time crosshair and simultaneous tooltips across all visible sensor charts when hovering any graph. |
| **Theme** | `Auto (System Default)`, `Light`, `Dark` | `Auto` | Switches between Light mode, Dark mode, or automatic OS/browser theme detection. |
| **Graph Zoom & Pan** | `Disabled`, `Enabled` | `Disabled` | Enables mouse-wheel / pinch zooming and click-drag panning along the time axis. |
| **Columns** | `1` to `10` | `1` | Number of side-by-side grid columns for multi-sensor dashboards. |
| **Graph Height** | CSS length (`px`, `%`, `vh`, `rem`, `em`) | `320px` | Height of each chart canvas in Fullscreen and SVG outputs. |

#### 2. Sensors Selection, Ordering, Custom Labels & Colors
- **Drag-and-Drop Ordering**: Reorder sensor charts in the grid via drag handles.
- **Per-View Visibility Toggle**: Choose exactly which tracked sensors appear in this specific view (e.g., one Sub-App for *Climate*, another for *Power & Energy*, another for *Battery Health*).
- **Custom Title & Color Picker**: Assign custom display names and `#RRGGBB` hex colors per sensor stream.

#### 3. Dashboard & External Embed URLs
Every child view provides four ready-to-copy local hub URLs (authenticated with that child view's dedicated OAuth token):
- **Compact SVG URL** *(Recommended for Dashboards)*: `/apps/api/<childId>/svg?id=<childId>&access_token=<token>` — Short image URL that automatically reflects future setting changes saved in the child app.
- **SVG URL (Full Parameters)**: Stateless SVG URL with all styling, sensor, smoothing, and range parameters encoded in the query string.
- **Fullscreen Compact URL** *(Recommended for Kiosks / Iframes / Bookmarks)*: `/apps/api/<childId>/fullscreen?id=<childId>&access_token=<token>` — Interactive Chart.js page linked to the child app's saved settings.
- **Fullscreen URL (Full Parameters)**: Full query-string interactive Chart.js URL.

---

## License

Released under the [MIT License](LICENSE).
