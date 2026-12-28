# Design System — 选股台

<!-- impeccable:design-system 1 -->

Operate surface: local A-share condition-screening desk (`/`). Direction is code-led; the working grid is the hero, chrome stays quiet, and red/green are reserved for market semantics.

## Tokens

### Color

| Token | Value | Role |
| --- | --- | --- |
| `--bg` | `#ECEEEA` | Stone-paper app ground |
| `--surface` | `#FFFFFF` | Panels, table rows, hover card |
| `--surface-2` | `#F6F7F4` | Sidebar, pagination strip |
| `--surface-3` | `#F1F3EF` | Table header, pressed/hover fills |
| `--ink` | `#15181C` | Primary text, ink masthead, primary pager chip |
| `--ink-2` | `#39414A` | Data text, table cells |
| `--muted` | `#5B6470` | Secondary labels, placeholders (≥ 4.5:1) |
| `--faint` | `#6E7782` | Disabled states, low-emphasis marks |
| `--line` | `#DCE0DA` | Hairline borders |
| `--line-strong` | `#C6CBC4` | Control borders, focused dividers |
| `--accent` | `#BC3A2F` | Vermilion: primary action, active template, rise |
| `--accent-deep` | `#982A21` | Accent hover/text on soft tint |
| `--accent-soft` | `#FBEDEA` | Active template tint, saved-sort chip |
| `--up` | `#BC3A2F` | Rising price / 涨跌幅 (Chinese convention) |
| `--down` | `#126E55` | Falling price / 涨跌幅 |
| `--focus` | `#1B5EB8` | Keyboard focus ring (2px, 2px offset) |

Chart palette: price `#1F5FBF`, average `#B07A1E`, pre-close dashed `#98A0A8`, up bars/candles `#BC3A2F` (fill 55% for volume), down `#126E55`, grid `#EBEEEA`.

### Typography

- UI: `"PingFang SC", "Microsoft YaHei", "Noto Sans SC", "Hiragino Sans GB", system-ui, sans-serif`
- Numerals / time / code: `"SFMono-Regular", "Cascadia Code", "Consolas", ui-monospace, monospace` with `font-variant-numeric: tabular-nums`
- Scale: masthead title 18px / 650, hover-card name 15px / 700, table body 12.5px, labels 12px, table header 11.5px, micro meta 11px minimum.
- Table headers are sticky; date stamps (`dateMsg`) sit inline with the column title at 11px muted.

### Shape, depth, spacing

- Radius: 4px controls, 6px panels and hover card, 999px chips.
- Shadows: `0 1px 2px rgba(21,24,28,.06)` for panels; hover card `0 14px 34px rgba(21,24,28,.2), 0 3px 8px rgba(21,24,28,.08)`; both carry offset + blur.
- Density: table row 32px, controls 28–32px, panel gap 12px, main padding 14–18px.
- Motion: 140–180ms ease for hover/border/opacity; skeleton shimmer 1.3s; spin for busy button; toast slides up 10px from bottom-left. `prefers-reduced-motion` collapses all.

## Components

- **Topbar**: 54px ink bar; vermilion seal mark; brand title + subtitle; status pill (green dot = online / amber = connection error); tabular Shanghai clock.
- **Template rail**: stone-paper column; numbered cards with drag grip (`draggable`), 2-line keyword preview, sort rule line with ▲/▼; active card uses accent border + soft tint + `当前` badge; up/down/edit/delete icon buttons appear on hover/focus/active; inline editor panel (no modal).
- **Condition box**: bordered textarea (`rows=3`, max 1024) with template chip in the head (`排序跟随模板「…」· 字段 方向`), char counter, 清空 and vermilion 搜索 buttons.
- **Results bar**: count + sort provenance note (`来自模板` / `临时调整，尚未保存` / `未关联模板`), date trigger, page-size select (15/20/30/50), `保存排序到模板` accent-outline button.
- **Date picker**: trigger button + popover calendar (276px); Mondays-first grid; only trading days enabled; non-trading days are disabled with strike-through; latest trading day carries a dot; footer explains `可选：近 30 个交易日` and `不选（默认当天）`.
- **Table**: sticky header with clickable sort buttons (▲/▼ indicator appears on active/hover), right-aligned tabular numerics, red/green semantic cells, stock name rendered as a button with a chart glyph on hover; horizontal scroll inside the table wrap only.
- **States**: idle illustration (candlestick line art) + guidance; loading skeleton; empty result; error panel with retry; table dims to 45% while re-fetching.
- **Hover card**: 820px fixed card anchored beside the hovered name, repositioned to stay in viewport, internally scrollable. Header = name, code, latest price, change. Charts sit in a 2-column grid — top-left 分时 (latest trading day), top-right 日K (60 bars, MA5/MA10), bottom-left 分时 (selected trading day), bottom-right 分时 (next trading day or placeholder); without a selected date only the top row (2 charts) renders. Below 720px the grid collapses to one column. Each trend chart has price/avg lines, dashed pre-close baseline, % right axis, volume bars, legend, and tooltip.
- **Pagination**: info `共 N 只 · 第 x / y 页`; compact page buttons with ellipsis; current page ink-filled.
- **Toast**: ink pill at bottom-left, 2.8s, warn variant deep amber.

## Charts

- Trend: two grids (price 90px, volume 22px) inside 152px canvas; symmetric y-scale around pre-close (`preClose ± max deviation × 1.12`); right axis shows percent vs pre-close; x labels every ~quarter of samples.
- Candlestick: two grids (K 104px, volume 26px) inside 176px canvas; scale-true y axis; 60 bars; MA5 `#1F5FBF`, MA10 `#B07A1E`; tooltip shows OHLC, pct, volume, turnover.
- Chart text 9.5–11.5px muted; tooltips white with 1px border and offset blur shadow.

## Accessibility

- Visible 2px focus rings on all controls; template items are focusable `role=button` with Enter/Space; stock name buttons open the hover card on keyboard focus.
- Color is never the only carrier: sort direction has glyphs, rise/fall also carries `+`/`-` signs, disabled days are struck through and disabled.
- Text contrast ≥ 4.5:1 for body, placeholder and secondary text (verified by `impeccable detect` returning no findings on the three UI files).

## Notes

- The brief referenced an “oil-ui skill”; no such skill exists in this workspace, so the installed `impeccable` skill (v4.13.2) was used. A newer Impeccable (v4.13.21) is available.
- Assumptions where the user declined the interview: light professional terminal direction; default 5 preset templates; 30-trading-day historical intraday window.
