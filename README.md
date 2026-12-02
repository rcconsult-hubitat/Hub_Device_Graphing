# Hub Device Graphing for Hubitat Elevation

**Hub Device Graphing** (`rcHubDeviceGraph`) lets you monitor and track your **Hubitat Elevation** devices and sensors over months or years—directly on your hub with no external servers required. Build customizable interactive or crisp `2x` HiDPI SVG graphs across **25 device and sensor types**, and embed them into any dashboard using a simple shortlink or custom URL parameters.

---

## What User Needs It Solves

1. **Long-Term Device & Sensor State History Without Database Bloat**
   To keep automations fast, Hubitat automatically trims device event history (often retaining only a small number of recent events per attribute). That makes comparing room temperatures across seasons, tracking battery discharge curves over months, auditing whole-home power/energy usage, or reviewing door/motion/switch/thermostat/valve activity over weeks impossible with native device history alone. Hub Device Graphing stores up to **10 years (3,650 days)** of compressed daily logs in **Hubitat File Manager** without increasing your H2 database size.
2. **Capturing Fast Spikes, Binary Transitions, *and* Steady Trends (Hybrid Collection)**
   Pure interval polling misses short sub-minute spikes or brief door/motion openings, while pure event logging generates irregular timelines and excessive disk writes for chatty devices. Hub Device Graphing combines **real-time event subscriptions in RAM** with an **aligned 1-minute recording grid**—preserving live changes while keeping timelines uniform, fast to query, and tiny on disk.
3. **No External NAS, Raspberry Pi, or Cloud Required**
   Eliminates the need to set up and maintain InfluxDB, Grafana, Prometheus, MakerAPI exporters, or cloud logging services just to visualize your home's climate, energy, air quality, security sensors, switches, locks, and battery trends.
4. **Instant Day-One Charts via Hubitat History Backfill**
   Instead of staring at empty charts after installation, the built-in **Backfill Device History from Hubitat** tool scans Hubitat's existing device event database for all selected devices and non-destructively merges that history into daily log files immediately with live progress feedback.
5. **Clean Curves Without Altering Raw Data**
   Wireless temperature, humidity, illuminance, and power sensors often exhibit brief quantization ticks or draft jitter. Child views offer 4 levels of **non-destructive visual smoothing** (`Off`, `Light`, `Medium`, `High`) that clean up numeric curves while leaving stored raw readings and Min/Max/Avg statistics 100% untouched.
6. **Drop-In Dashboard & Wall-Tablet Visualization**
   Build unlimited **Graph Views**, each providing both an interactive **Fullscreen** page and a responsive **SVG** view—configurable either visually in the app (via a permanent **Shortlink**) or dynamically via **URL query parameters** for Hubitat Dashboards, SharpTools, HD+, ActionTiles, or wall tablets.

---

## Supported Device & Sensor Capabilities (25 Categories)

Units are automatically resolved from each device's live state (with automatic `°C` / `°F` fallback based on your hub's temperature scale), and binary state streams are plotted with clear state labels:

> **Smart Binary State & Duty-Cycle Visualization:**
> - At **Raw (1m)** granularity, binary devices render stepped state timelines labeled directly with their states (`Open / Closed`, `Active / Inactive`, `On / Off`, `Wet / Dry`, etc.).
> - At **5-Minute, 15-Minute, and 1-Hour** granularities, binary devices automatically switch to **`0%–100%` duty-cycle curves**, showing what percentage of each interval a door was open, motion was active, or a switch/HVAC ran.
> - Summary badges on binary charts report **Active % (duty cycle)**, **Activation / Transition Count**, and **Latest State**.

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
- **1-Minute Snapshot & 5-Minute Batched Flush (`WRITE_BUFFER`)**: Every minute (`0 * * ? * *`), `takeMeasurement` builds a sparse JSON record (`s_<deviceId>_<attribute>`) for active streams and appends it to an in-memory buffer. The buffer flushes to Hubitat File Manager (`rc_device_metrics_YYYY-MM-DD.json`) every **5 samples** (or immediately on app update, export, or nightly rollover) to minimize flash storage writes.
- **Real-Time Pending Merge**: Unflushed in-memory lines for today are automatically included when rendering Child Sub-App previews, Fullscreen pages, or SVG endpoints, giving live 1-minute responsiveness.

### 2. Nightly Columnar Delta v2 + GZIP Rollover
- At **00:02 local hub time** (`nightlyGzipCleanup`), completed prior-day `.json` files are converted into **Columnar Delta v2** format (delta-encoded timestamps and per-attribute scaled integer delta arrays) and compressed with GZIP into `rc_device_metrics_YYYY-MM-DD.json.gz`.
- Daily files older than your configured **Data Retention** window (default **365 days**, configurable from `1` to `3,650` days / 10 years) are automatically deleted.

### 3. Parent / Child Sub-App Architecture, Speed & Security
- **Parent App (`Hub Device Graphing`)**: Features `installOnOpen` one-step setup, native Hubitat UI2 styling, smart device attribute verification (`/api/probeDevices`—automatically excluding capability attributes a device never actually reports), searchable multi-filter picker (**All / Numeric / Binary**, **Rooms**, **Type / Name / Room** sort, and instant text search), live values, background history backfill with live progress reporting, JSON/CSV import & export, and Graph View management.
- **Child App (`Hub Device Graphing View`)**: Each saved view is a standalone child app with its own independent OAuth `access_token` and `editor_key`, interactive Chart.js editor/fullscreen endpoint, and `2x` HiDPI SVG export endpoint.
- **Fast Multi-Month Loading & Multi-Tier Caching**: Combines a batched multi-day API (`/api/filesBatch`), a 45-day server RAM historical cache, immutable HTTP caching on versioned CSS/JS bundles and completed daily archives, and a **browser IndexedDB day cache** (automatically invalidated via `dataRevision` whenever data is imported, backfilled, or cleared) with progressive rendering and flash-free theme startup.
- **Hardened Security & Log Hygiene**: Uses constant-time token verification (`MessageDigest.isEqual`), Subresource Integrity (`SRI` SHA-384 hashes) on external Chart.js/Hammer.js/Zoom CDN scripts, `same-origin` referrer policy, strict regex validation on filenames and stream keys, a 20 MB GZIP decompression guard, and automatic credential/token redaction in logs (with automatic 30-minute debug log shutoff).

---

## Installation

### Via Hubitat Package Manager (Recommended)
1. Open **Hubitat Package Manager (HPM)** on your hub.
2. Search for **Hub Device Graphing** (via **Search by Keywords** or **Browse by Tags**), or select **Install** -> **From a URL** and paste:
   ```text
   https://raw.githubusercontent.com/rcconsult-hubitat/Hub_Device_Graphing/main/packageManifest.json
   ```
3. Follow the prompts. HPM will install both **Hub Device Graphing** and **Hub Device Graphing View** and enable **OAuth** on both automatically.
4. Go to **Apps** -> **Add User App** -> **Hub Device Graphing** (installs immediately on open).

### Manual Installation
1. In Hubitat **Developer Tools -> Apps Code**, click **New App**, import or paste `Hub_Device_Graphing.groovy`, click **Save**, then click **OAuth** -> **Enable OAuth in App** -> **Update**.
2. Click **New App** again, import or paste `Hub_Device_Graphing_View.groovy`, click **Save**, then click **OAuth** -> **Enable OAuth in App** -> **Update**.
3. Go to **Apps** -> **Add User App** -> **Hub Device Graphing**.

---

## Configuration Reference

### Parent App — Device & Sensor Collection Settings (`Configure` / Gear Icon)

| Section | Setting | Default | Description |
| :--- | :--- | :--- | :--- |
| **Collection and Retention** | **Enable Data Collection** | `Enabled` | Starts or pauses device event subscriptions and 1-minute snapshot logging while keeping stored history accessible. |
| | **Collection Mode** | `Hybrid (Live Events + 1-Minute Grid)` | Read-only indicator of the hybrid RAM event capture + 1-minute snapshot pipeline. |
| | **Data Retention (Days)** | `365` | Number of days (`1` to `3650`) to retain daily `.json.gz` device archives in File Manager before automatic nightly purge. |
| **Devices & Sensors to Collect** | **Modern Device & Sensor Selector** *(25 Capability Pickers)* | *None* | Select any combination of the 25 supported numeric and binary capabilities. Includes **All / Numeric / Binary** dropdown, **All Rooms** multi-select dropdown, **Sort by Type / Name / Room** dropdown, instant text filter across type/name/room, right-aligned room badges, and bulk Select All / Clear controls. |
| **Graph Views** | **Remember Expanded/Collapsed Accordions** | `Enabled` | Remembers expanded/collapsed accordions when opening a Graph View (when disabled, accordions start minimized except Preview). |
| **Security & OAuth Token** | **Regenerate OAuth Token** | *Action button* | Revokes OAuth `access_token`s and generates fresh tokens for parent and child sub-apps. |
| **Logging** | **Enable Debug Logging** | `Disabled` | Enables detailed diagnostic logging in Hubitat **Logs** and automatically turns off after 30 minutes (tokens and keys are automatically redacted). |

### Parent App — Main Dashboard Panels
- **Overview KPI Cards**: Shows total tracked streams, unique device count, configured Graph Views, and total recorded days/files on the hub.
- **Graph View Management**:
  - View (including a summary of **Visible Graphs** per view), click to open, or **Delete** existing **Hub Device Graphing View** child sub-apps.
  - Create a new view by entering an optional name and clicking **Save** or **Save and Open View**.
- **Live Values**: Real-time table displaying the latest reading/state and unit for every selected stream.
- **File Management**:
  - **Export Device Data**: Choose a `From` / `To` date range and export device time-series data to **JSON** or **CSV**.
  - **Import Device Data**: Upload external `.json` or `.csv` files into Hubitat File Manager (merges records by timestamp, overwriting duplicate timestamps with imported entries).
  - **Backfill Device History from Hubitat**: Non-destructively imports historical events from Hubitat's device database into daily log files with live progress status (`✓ Backfilled X events (Y days)`).
  - **Hubitat File Manager**: Direct link to `/hub/fileManager`.
  - **Reset Storage (`Clear All Data`)**: Confirmation-protected deletion of all `rc_device_metrics_*` files and caches.

---

### Child App — Graph View Settings (`Hub Device Graphing View`)

Each child view contains three collapsible sections: **Graph Settings**, **Preview**, and **Fullscreen and SVG Image URLs**.

#### 1. General Settings
| Setting | Options / Format | Default | Description |
| :--- | :--- | :--- | :--- |
| **Graph View Name** | Free text (up to 100 chars) | Auto-named | Sets the child app's display name in Hubitat's **Apps** list and view headers. |
| **Date Range** | `Latest Day`, `Latest Week`, `Latest Month`, `Latest Year`, `Specific Date Range...` | `Latest Month` | Time range of daily `.json` / `.json.gz` device files to load and render. |
| **View Granularity** | `Raw (1m)`, `5-Minute Average`, `15-Minute Average`, `1-Hour Average` | `1-Hour Average` | Aggregates readings into 5, 15, or 60-minute averages for faster multi-week/month rendering. |
| **Graph Smoothing** | `Off (Raw Data)`, `Light`, `Medium`, `High` | `Off` | Visual-only curve filter for numeric streams (raw data and Min/Max/Avg stats are never modified). |
| **Y-Axis Scaling** | `Full Range`, `Adjusted Range (±10%)` | `Adjusted Range (±10%)` | `Full Range` starts at `0`; `Adjusted Range` frames `±10%` around visible min/max readings. |
| **Graph Titles** | `Show Titles`, `Hide Titles` | `Show Titles` | Shows or hides the title header above each chart card. |
| **Min / Max / Avg Stats** | `Show Stats`, `Hide Stats` | `Show Stats` | Shows or hides the summary badges on each chart card. |
| **Crosshair / Synchronized Scrubbing** | `Enabled`, `Disabled` | `Enabled` | Draws a synchronized vertical time crosshair and simultaneous tooltips across all visible charts when hovering any graph. |
| **Theme** | `Auto (System Default)`, `Light`, `Dark` | `Auto` | Switches between Light mode, Dark mode, or automatic OS/browser theme detection. |
| **Graph Zoom & Pan** | `Disabled`, `Enabled` | `Disabled` | Enables mouse-wheel / pinch zooming and click-drag panning along the time axis. |
| **Columns** | `1` to `10` | `1` | Number of side-by-side grid columns for multi-device dashboards. |
| **Graph Height** | CSS length (`px`, `%`, `vh`, `rem`, `em`) | `320px` | Height of each chart canvas in Fullscreen and SVG outputs. |

#### 2. Visible Graphs, Filtering, Sorting & Drag-and-Drop Ordering
- **Instant Filtering**: Filter streams by **Types** (multi-select dropdown), **Rooms** (multi-select dropdown), and **Free Text** (matching type, device name, or room).
- **Sorting & Direct Preview Drag-and-Drop**: Sort by **Custom**, **Type**, **Name**, or **Room**, drag rows in the list, or drag the `⠿` handle in the upper-left corner of any rendered chart card directly inside **Preview** to reorder graphs visually.
- **Custom Labels, Colors & Reset**: Customize each graph's title and `#RRGGBB` hex color (with right-aligned **Type** and **Room** badges), or click **Reset to Default** to restore defaults.
- **Instant Auto-Save, Live Auto-Refresh & Smart Rendering**: All changes save automatically in the background; open Preview, Fullscreen, and SVG views poll live 1-minute readings (pausing when the tab is hidden); ranges >1,000 points use peak-preserving **LTTB downsampling**; percentage metrics (`%`) clamp cleanly to `0–100%`; and `Graph Height` supports **Up / Down** arrow key accelerating steps.

#### 3. Dashboard Embedding: Shortlinks vs. URL Parameters
Every Graph View provides ready-to-copy **Fullscreen** (interactive Chart.js) and **SVG** (`2x` HiDPI responsive `<svg>`) URLs in two modes:

1. **Compact Shortlink URLs (`?id=<childId>&access_token=<token>`) — *Recommended***
   - `/apps/api/<childId>/svg?id=<childId>&access_token=<token>`
   - `/apps/api/<childId>/fullscreen?id=<childId>&access_token=<token>`
   - Dynamically loads the Graph View's saved settings. Updating settings inside the Graph View updates all linked dashboards automatically without changing the URL.
2. **Parameterized URLs (`/svg?metrics=...` or `/fullscreen?metrics=...` without `id=`)**
   - Overrides settings directly in the query string so one Graph View can power multiple differently styled dashboard tiles:

| URL Parameter | Accepted Values | Default | Description |
| :--- | :--- | :--- | :--- |
| `access_token` | OAuth token *(required)* | — | Child Graph View OAuth token. |
| `id` | Child App ID *(optional)* | — | Uses saved Graph View settings (Shortlink mode). Omit `id` to apply query overrides below. |
| `metrics` | Comma-separated keys | Saved streams | Stream keys in display order (e.g., `s_42_temperature,s_42_humidity`). |
| `preset` | `day`, `week`, `month`, `year`, `custom` | `month` | Time window preset to load. |
| `fromDate` / `toDate` | `YYYY-MM-DD` | — | Start and end dates when `preset=custom`. |
| `granularity` | `1`, `5`, `15`, `60` | `60` | Aggregation interval in minutes (`1` = Raw 1m, `60` = 1-Hour Average). |
| `smoothing` | `off`, `light`, `medium`, `high` | `off` | Non-destructive visual curve smoothing for numeric streams. |
| `yScale` | `adjusted`, `full` | `adjusted` | `adjusted` zooms `±10%` around min/max; `full` anchors at `0`. |
| `showTitles` / `showStats` | `true`, `false` | `true` | Show or hide chart titles and summary badges. |
| `theme` | `auto`, `light`, `dark` | `auto` | Color theme (`auto` follows browser/OS dark mode). |
| `cols` | `1` to `10` | `1` | Number of side-by-side graph columns per row. |
| `height` | URL-encoded CSS height | `320px` | Per-graph height (e.g., `320px`, `50%25`, `45vh`). |
| `zoom` / `syncScrub` | `true`, `false` | `false` / `true` | Mouse-wheel/pinch zoom & pan, and synchronized crosshairs/tooltips (Fullscreen). |
| `colors` / `labels` | URL-encoded JSON object | `{}` | Per-stream `#RRGGBB` colors and custom titles. |

---

## Repository Policy

This repository serves as an automated release mirror for **Hubitat Package Manager (HPM)** and is maintained directly from the author's local workspace. External Pull Requests and GitHub Issues are disabled.

## License

Released under the [MIT License](LICENSE).
