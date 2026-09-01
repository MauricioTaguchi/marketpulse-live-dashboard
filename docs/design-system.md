# MarketPulse design system

This file documents the visual rules implemented by the application.

## Product surface

MarketPulse is a near-real-time market and data-pipeline monitor. It has two
primary views:

- `Overview`: live market context, candlesticks, watchlist, recent trades,
  and an operational pipeline summary.
- `Pipeline`: throughput, latency, stream freshness, data quality, and the
  persistence signals currently exposed; unavailable signals stay explicit.

The interface is an application surface, not a marketing page. Labels are
neutral and values remain data-backed or explicitly marked as demo data.

## Color lock

| Token | Value | Use |
| --- | --- | --- |
| `--color-bg` | `#0b0f14` | True-dark page background |
| `--color-surface` | `#111821` | Primary panels |
| `--color-surface-raised` | `#151e28` | Selected rows and raised controls |
| `--color-border` | `#24303b` | Thin panel and control borders |
| `--color-grid` | `#1b2731` | Chart grid lines |
| `--color-text` | `#f3f7fa` | Primary text |
| `--color-muted` | `#8a98a6` | Labels, axes, and metadata |
| `--color-accent` | `#2faef7` | Selected controls and navigation |
| `--color-accent-strong` | `#006ea8` | White-on-accent control backgrounds |
| `--color-positive` | `#2dd4a3` | Positive movement and healthy state |
| `--color-negative` | `#ff5c70` | Negative movement and failure state |
| `--color-warning` | `#f5b942` | Reconnecting or stale state |

No purple gradient, neon grid, colored page wash, or decorative glow is
permitted. Positive and negative states always include a sign, arrow, or text
label so meaning does not rely on color alone.

## Typography

- UI family: `Inter`, with `system-ui`, `Segoe UI`, and sans-serif fallbacks.
- Numeric family: `JetBrains Mono`, with `SFMono-Regular` and monospace
  fallbacks; use `font-variant-numeric: tabular-nums`.
- Product name: 22 px / 700.
- Navigation: 14 px / 600.
- Panel title: 15–16 px / 650.
- Control and table text: 12–14 px / 500.
- KPI value: 24–28 px / 650 on desktop, 21–24 px on mobile.
- Axis and metadata: never below 12 px.

## Geometry and rhythm

- Desktop content width: fluid with 24 px outer gutters; cap at 1600 px.
- Mobile gutters: 12 px.
- Spacing scale: 4, 8, 12, 16, 20, 24, 32, 40 px.
- Panel radius: 10 px; controls: 6–8 px; status dots are circular.
- Panel border: 1 px; shadows are restrained and never replace borders.
- Primary desktop grid: market chart `minmax(0, 3fr)` and right rail
  `minmax(290px, 1fr)`.
- Avoid nested cards. A panel may contain rows, tables, or charts without
  giving every child another floating container.

## Component families

- `AppHeader`: brand, two view tabs, symbol selector, connection status, theme.
- `MetricStrip` / `MetricCard`: compact value, unit, optional direction.
- `Panel`: shared title row, action area, border, and surface treatment.
- `MarketChart`: ApexCharts candlestick plus aligned volume chart.
- `WatchlistTable`: symbol, price, and rolling 24-hour change.
- `RecentTradesTable`: price, quantity, time, and aggressor side.
- `PipelineFlow`: six stages with explicit state and stage metrics.
- `StreamHealthTable`: stream freshness, count, and last event.
- `QualityTable`: duplicates, gaps, missing candles, reconciliation errors.
- `ConnectionStatus`: `LIVE`, `CONNECTING`, `RECONNECTING`, `STALE`, `OFFLINE`.

All frequently updating regions are isolated components. Transient WebSocket
message queues use refs; bounded render state uses functional updates and ring
buffers.

## Icon inventory

- Brand: a custom code-native pulse/wave SVG using the accent color.
- Theme: sun/moon outline icon, 18 px, 1.8 px stroke.
- Selector: downward chevron, 16 px.
- Connection: 8 px semantic dot plus explicit text.
- Status: circle-check, triangle-alert, or circle-x, 14–16 px.
- Pipeline: database/server/cache/send/monitor metaphors with consistent
  outline weight; provider/framework logos are not required.

## Visible-copy lock

Above the fold, the allowed authored copy is:

- `MarketPulse`
- `Overview`
- `Pipeline`
- `Live`, `Reconnecting`, `Stale data`, `Offline`
- `Price`, `24h change`, `24h volume`, `Spread`, `Latency`
- `BTC/USDT · 1 min candles`
- `Market now`
- `Recent trades`
- `Pipeline health`

Pipeline view copy is limited to the labels visible in
`marketpulse-pipeline-desktop.png`. Runtime error text and accessible labels may
be added when functionally required.

## Responsive continuation

- At 1024 px, the right rail moves below the chart.
- At 720 px, header controls wrap into two rows, the KPI strip becomes two
  columns, and the pipeline becomes a horizontally scrollable sequence.
- At 480 px, the chart keeps a minimum usable height, table regions scroll
  inside their own panels, and tap targets remain at least 44 px.
- The page itself must never overflow horizontally.

## Motion

- Values use a brief 160 ms color/opacity transition on change.
- Chart updates animate only when doing so does not create a backlog.
- Selected tabs and controls transition in 140–180 ms.
- `prefers-reduced-motion` disables value pulses and chart animation.

## Reference screenshots

- `docs/design/marketpulse-overview-desktop.png`
- `docs/design/marketpulse-overview-mobile.png`
- `docs/design/marketpulse-pipeline-desktop.png`
