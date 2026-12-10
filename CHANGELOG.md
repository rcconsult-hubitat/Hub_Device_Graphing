# Changelog — Hub Device Graphing

All notable user-facing changes to **Hub Device Graphing** (`rcHubDeviceGraph`) are documented in this file.

## [1.3.0] - 2026-12-10

- **Faster Multi-Month Graph Loading & Instant Repeat Opens**: Multi-week and multi-month graphs now load and redraw dramatically faster with progressive chart rendering, local browser day caching, and live incremental updates without re-downloading full daily history.
- **Sortable Hubitat UI2 Live Values Table & Smoother Navigation**: Upgraded **Live Values** to a sortable Hubitat UI2 table (sorted alphabetically by default across Device/Stream, Type, Room, and Live Value), refined nested Graph Settings sub-accordions, and improved one-click and keyboard navigation between the main dashboard, settings, and child Graphs.
- **Reverse-Proxy, Hub Login Security & SPA Reliability**: Improved standalone **Fullscreen** and **SVG** dashboard embeds behind reverse proxies, hardened Hub Login Security handling and `403` endpoint privilege separation, eliminated browser listener accumulation across Hubitat SPA transitions, retired legacy pre-v1.2 shims and legacy JSON array parsers, and protected CSV exports against spreadsheet formula injection.

## [1.2.2] - 2026-12-07

- **Cleaner Help Popovers & Dialogs**: Upgraded inline **(?)** tooltips, the **Overview & Quick Guide** popover, and confirmation modals to native Hubitat UI2 overlay and dialog styling with keyboard dismissal and improved light/dark contrast.
- **Refined Responsive Toolbars, Dropdowns & Toggle Spacing**: Wrapped device-picker toolbars cleanly on smaller screens without clipping labels, standardized compact filter/sort dropdowns and search inputs, and improved spacing between toggle switches and device icons.

## [1.2.1] - 2026-12-06

- **Hubitat 12h/24h Clock & Regional Date Alignment**: Graph timelines, hover tooltips, SVG exports, and dashboard `Last Read` times now automatically follow your Hubitat **12-hour / 24-hour** time format and your browser's **DD/MM** or **MM/DD** date order.
- **Consistent Regional Thousand & Decimal Separators**: Aligned weekly storage estimates (`KB`) and aggregated binary duty-cycle (`%`) axis labels and tooltips with your browser's thousand and decimal formatting.
- **Large Raw Time-Range Reliability**: Hardened Y-axis range calculations for smooth, reliable rendering across multi-month `Raw (1m)` views.

## [1.2.0] - 2026-12-04

- **Dashboard Pause / Resume Toggle**: Added one-click collection and Graph pause/resume controls directly on the main dashboard.
- **Interactive Overview & Quick Guide**: Added a top-bar **Overview & Quick Guide** and inline **(?)** help popups across settings and Graph controls.
- **Faster Navigation & Modular Packaging**: Added one-click back navigation from child Graphs, nested Graph Settings sections, weekly storage usage estimates, and modular `#include` library bundle packaging for faster page loads and compilation.
- **Child Sub-App Rename**: Renamed child sub-app display title from *View* to *Graph* while preserving existing HPM UUIDs and OAuth tokens for seamless in-place upgrades.

## [1.0.0] - 2026-11-30

- **Initial Public HPM Release**: Long-term local graphing across 25 Hubitat numeric and binary device/sensor capabilities with Hybrid Event + 1-minute collection, Hubitat history backfill, non-destructive smoothing, interactive Fullscreen and `2x` HiDPI SVG dashboard views, shortlink and URL-parameter overrides, and Hubitat UI2 light/dark theme styling.
