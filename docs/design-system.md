# MarketPulse design system

## Dashboard views

**Overview** groups the selected pair’s price, one-minute candles, recent
trades and experimental forecasts with the watchlist and a pipeline summary.

**Pipeline** shows how frequently events arrive, how far each stream lags
and which storage services are available. A missing measurement stays
unavailable. The source strip identifies simulated data in both views.

## Dark theme

The [stylesheet](../frontend/src/styles.css) defines both palettes. The light
theme overrides the same tokens, so the chart axes and panels can use the
same color names in either theme.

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

## Reading the numbers

Prices and volumes use tabular digits so decimal places stay aligned as
values change. Positive and negative movements pair color with a sign or
arrow. The source label stays above the metrics in either view, even when
the compact header shows only the connection dot.

The [pipeline view](../frontend/src/views/PipelineView.tsx) distinguishes
the time range on the horizontal axis from each metric’s sampling period.
Changing the chart window updates its footer. Redis availability describes
service status. A cache hit rate would require separate hit and miss counts.

## Layout

- At 1024 px and below, the watchlist and recent trades move below the chart.
- At 720 px and below, navigation moves to a second row. Wide tables scroll
  inside their panels, keeping the rest of the page in place.
- At 520 px and below, forecast controls move below the panel title.
- At 375 px and below, the wordmark drops its icon to leave room for the
  pair selector and menu on a 320 px screen.

The [header styles](../frontend/src/styles.css) also account for the user's
reduced-motion preference.

## Reference screenshots

These earlier captures use simulated data. The current build also labels
the data source and includes an experimental forecast panel.

- [Overview on desktop](design/marketpulse-overview-desktop.png)
- [Overview on mobile](design/marketpulse-overview-mobile.png)
- [Pipeline on desktop](design/marketpulse-pipeline-desktop.png)
