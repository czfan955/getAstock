---
version: 1
slug: "src-main-resources-static-index-html"
primary_target: "src/main/resources/static/index.html"
related_targets: []
---

# 条件选股工作台（/）

- Surface: single-page Operate workspace at `/` (desktop-first, responsive down to 390px)
- Audience & job: A-share trader screening stocks during/after the session; pick or edit a Chinese condition template, run the screen, sort and persist the sort rule per template, and inspect intraday / daily K charts on hover.
- Constraints: JDK 21 + static frontend + Redis (30-day TTL); data from Eastmoney web endpoints; historical intraday limited to last 30 trading days (1m for last 5, 5m for earlier); trading-day-only date picker; page sizes 15/20/30/50.

## Direction contract

THESIS: A ledger-like screening desk where the data grid is the hero; refuses the soft dashboard-card habit and decorative fintech gradients, so scanning numbers is the first and last thing the screen affords.

OWN-WORLD: Stone-paper ground (#ECEEEA) with white panels and 1px hairlines; ink black masthead; vermilion (#BC3A2F) for rise, primary action, and active template; pine green (#126E55) for fall; tabular monospace numerals for every quote; dense sticky-header table with a flat quote card that stacks intraday and candlestick plates.

STORY: The user understands they can choose a rule, edit it freely, and that the result ordering stays tied to the template they picked; hovering a name proves the stock's intraday and daily behavior, and with a trading day chosen the card adds that day and the next day's intraday for comparison.

FIRST VIEWPORT: 54px ink masthead with seal mark and clock; 304px template rail (numbered, draggable, active card marked 当前); main column holds a bordered condition box with template chip and vermilion 搜索 button, then the results panel with count/sort provenance bar, date trigger, page size and sticky-header grid; an illustrated empty state occupies the grid until first search.

FORM: Code-led Operate workbench (ordered candidate: financial newspaper ledger crossed with a trading blotter); signature interaction: hover/tap a stock name to reveal the stacked intraday + daily K card whose section count grows from two to four when a trading day is selected.

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
