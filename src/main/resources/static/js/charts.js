const UP = "#BC3A2F";
const DOWN = "#126E55";
const INK = "#15181C";
const MUTED = "#5B6470";
const BORDER = "#C6CBC4";
const GRID_LINE = "#EBEEEA";
const GRID_AXIS = "#C6CBC4";
const PRICE = "#1F5FBF";
const AVG = "#B07A1E";

const CHART_TEXT = {
  fontFamily: '"PingFang SC", "Microsoft YaHei", sans-serif',
  fontSize: 10,
  color: MUTED,
};

const TOOLTIP_CSS = "box-shadow: 0 4px 14px rgba(21,24,28,.14); border-radius: 4px;";

function getChart(el) {
  let chart = echarts.getInstanceByDom(el);
  if (!chart) {
    chart = echarts.init(el, null, { renderer: "canvas" });
  }
  return chart;
}

export function disposeCharts(root) {
  if (!root || !window.echarts) {
    return;
  }
  root.querySelectorAll(".chart").forEach((el) => {
    const chart = echarts.getInstanceByDom(el);
    if (chart) {
      chart.dispose();
    }
  });
}

function formatVolume(lots) {
  if (!Number.isFinite(lots)) {
    return "--";
  }
  if (lots >= 100000000) {
    return (lots / 100000000).toFixed(2) + "亿手";
  }
  if (lots >= 10000) {
    return (lots / 10000).toFixed(2) + "万手";
  }
  return Math.round(lots) + "手";
}

function formatAmount(yuan) {
  if (!Number.isFinite(yuan)) {
    return "--";
  }
  if (yuan >= 100000000) {
    return (yuan / 100000000).toFixed(2) + "亿";
  }
  if (yuan >= 10000) {
    return (yuan / 10000).toFixed(2) + "万";
  }
  return Math.round(yuan) + "元";
}

export function renderTrendChart(el, series) {
  const chart = getChart(el);
  const points = series.points || [];
  if (!points.length) {
    return;
  }
  const times = points.map((p) => p.time);
  const prices = points.map((p) => p.price);
  const avgs = points.map((p) => p.avg);
  const preClose = series.preClose > 0 ? series.preClose : prices[0];
  const vols = points.map((p, i) => {
    const prev = i > 0 ? points[i - 1].price : preClose;
    return {
      value: p.volume,
      itemStyle: {
        color: p.price >= prev ? "rgba(188,58,47,0.55)" : "rgba(18,110,85,0.55)",
      },
    };
  });

  let maxDev = 0;
  for (let i = 0; i < points.length; i++) {
    maxDev = Math.max(maxDev, Math.abs(prices[i] - preClose), Math.abs(avgs[i] - preClose));
  }
  const pad = Math.max(maxDev * 1.12, preClose * 0.008, 0.02);
  const yMin = preClose - pad;
  const yMax = preClose + pad;
  const maxVol = Math.max(1, ...points.map((p) => p.volume));
  const labelInterval = Math.max(0, Math.ceil(times.length / 4) - 1);
  const decimals = preClose >= 100 ? 1 : 2;

  chart.setOption(
    {
      animation: false,
      textStyle: CHART_TEXT,
      grid: [
        { left: 46, right: 46, top: 8, height: 90 },
        { left: 46, right: 46, top: 112, height: 22 },
      ],
      xAxis: [
        {
          type: "category",
          gridIndex: 0,
          data: times,
          boundaryGap: false,
          axisLine: { lineStyle: { color: GRID_AXIS } },
          axisTick: { show: false },
          axisLabel: { show: false },
          splitLine: { show: false },
        },
        {
          type: "category",
          gridIndex: 1,
          data: times,
          boundaryGap: false,
          axisLine: { lineStyle: { color: GRID_AXIS } },
          axisTick: { show: false },
          axisLabel: {
            interval: labelInterval,
            color: MUTED,
            fontSize: 9.5,
            margin: 4,
          },
          splitLine: { show: false },
        },
      ],
      yAxis: [
        {
          type: "value",
          gridIndex: 0,
          min: yMin,
          max: yMax,
          splitNumber: 3,
          axisLabel: { color: MUTED, fontSize: 9.5, formatter: (v) => Number(v).toFixed(decimals) },
          splitLine: { lineStyle: { color: GRID_LINE } },
          axisLine: { show: false },
          axisTick: { show: false },
        },
        {
          type: "value",
          gridIndex: 0,
          position: "right",
          min: yMin,
          max: yMax,
          splitNumber: 3,
          axisLabel: {
            color: MUTED,
            fontSize: 9.5,
            formatter: (v) =>
              preClose > 0 ? (((Number(v) / preClose) - 1) * 100).toFixed(2) + "%" : "",
          },
          splitLine: { show: false },
          axisLine: { show: false },
          axisTick: { show: false },
        },
        {
          type: "value",
          gridIndex: 1,
          min: 0,
          max: maxVol * 1.3,
          show: false,
        },
      ],
      axisPointer: {
        link: [{ xAxisIndex: "all" }],
        label: { backgroundColor: INK },
      },
      tooltip: {
        trigger: "axis",
        confine: true,
        backgroundColor: "#FFFFFF",
        borderColor: BORDER,
        borderWidth: 1,
        padding: [6, 8],
        textStyle: { color: INK, fontSize: 11.5 },
        extraCssText: TOOLTIP_CSS,
        formatter(params) {
          const idx = params && params[0] ? params[0].dataIndex : 0;
          const p = points[idx];
          if (!p) {
            return "";
          }
          const pct = preClose > 0 ? (p.price / preClose - 1) * 100 : 0;
          const color = pct > 0 ? UP : pct < 0 ? DOWN : INK;
          return `<div style="font-variant-numeric:tabular-nums;min-width:150px">
            <div style="font-weight:600;margin-bottom:3px">${p.time}</div>
            <div>价格 <b style="color:${color}">${p.price.toFixed(decimals)}</b> <span style="color:${color}">${
              pct >= 0 ? "+" : ""
            }${pct.toFixed(2)}%</span></div>
            <div>均价 ${p.avg.toFixed(decimals)}</div>
            <div>成交量 ${formatVolume(p.volume)} · 成交额 ${formatAmount(p.amount)}</div>
          </div>`;
        },
      },
      series: [
        {
          name: "价格",
          type: "line",
          xAxisIndex: 0,
          yAxisIndex: 0,
          data: prices,
          showSymbol: false,
          symbol: "circle",
          symbolSize: 5,
          lineStyle: { width: 1.4, color: PRICE },
          itemStyle: { color: PRICE },
          areaStyle: { color: "rgba(31,95,191,0.07)" },
          emphasis: { disabled: true },
          z: 3,
          markLine: {
            silent: true,
            symbol: "none",
            label: { show: false },
            lineStyle: { color: "#98A0A8", type: "dashed", width: 1 },
            data: [{ yAxis: preClose }],
          },
        },
        {
          name: "均价",
          type: "line",
          xAxisIndex: 0,
          yAxisIndex: 0,
          data: avgs,
          showSymbol: false,
          lineStyle: { width: 1.1, color: AVG },
          itemStyle: { color: AVG },
          emphasis: { disabled: true },
          z: 2,
        },
        {
          name: "成交量",
          type: "bar",
          xAxisIndex: 1,
          yAxisIndex: 2,
          data: vols,
          barWidth: "62%",
          emphasis: { disabled: true },
        },
      ],
    },
    true
  );
}

export function renderKlineChart(el, kline) {
  const chart = getChart(el);
  const bars = (kline.bars || []).slice(-60);
  if (!bars.length) {
    return;
  }
  const dates = bars.map((b) => b.date);
  const candles = bars.map((b) => [b.open, b.close, b.low, b.high]);
  const vol = bars.map((b) => ({
    value: b.volume,
    itemStyle: {
      color: b.close >= b.open ? "rgba(188,58,47,0.55)" : "rgba(18,110,85,0.55)",
    },
  }));
  const movingAverage = (n) =>
    bars.map((_, i) => {
      if (i < n - 1) {
        return "-";
      }
      let sum = 0;
      for (let j = i - n + 1; j <= i; j++) {
        sum += bars[j].close;
      }
      return +(sum / n).toFixed(2);
    });
  const maxVol = Math.max(1, ...bars.map((b) => b.volume));
  const labelInterval = Math.max(0, Math.ceil(dates.length / 4) - 1);

  chart.setOption(
    {
      animation: false,
      textStyle: CHART_TEXT,
      grid: [
        { left: 46, right: 10, top: 8, height: 104 },
        { left: 46, right: 10, top: 124, height: 26 },
      ],
      xAxis: [
        {
          type: "category",
          gridIndex: 0,
          data: dates,
          boundaryGap: true,
          axisLine: { lineStyle: { color: GRID_AXIS } },
          axisTick: { show: false },
          axisLabel: { show: false },
          splitLine: { show: false },
        },
        {
          type: "category",
          gridIndex: 1,
          data: dates,
          boundaryGap: true,
          axisLine: { lineStyle: { color: GRID_AXIS } },
          axisTick: { show: false },
          axisLabel: {
            interval: labelInterval,
            color: MUTED,
            fontSize: 9.5,
            margin: 4,
            formatter: (v) => String(v).slice(5),
          },
          splitLine: { show: false },
        },
      ],
      yAxis: [
        {
          type: "value",
          gridIndex: 0,
          scale: true,
          splitNumber: 3,
          axisLabel: { color: MUTED, fontSize: 9.5, formatter: (v) => Number(v).toFixed(2) },
          splitLine: { lineStyle: { color: GRID_LINE } },
          axisLine: { show: false },
          axisTick: { show: false },
        },
        {
          type: "value",
          gridIndex: 1,
          min: 0,
          max: maxVol * 1.3,
          show: false,
        },
      ],
      axisPointer: {
        link: [{ xAxisIndex: "all" }],
        label: { backgroundColor: INK },
      },
      tooltip: {
        trigger: "axis",
        confine: true,
        backgroundColor: "#FFFFFF",
        borderColor: BORDER,
        borderWidth: 1,
        padding: [6, 8],
        textStyle: { color: INK, fontSize: 11.5 },
        extraCssText: TOOLTIP_CSS,
        formatter(params) {
          const idx = params && params[0] ? params[0].dataIndex : 0;
          const b = bars[idx];
          if (!b) {
            return "";
          }
          const color = b.pct > 0 ? UP : b.pct < 0 ? DOWN : INK;
          return `<div style="font-variant-numeric:tabular-nums;min-width:160px">
            <div style="font-weight:600;margin-bottom:3px">${b.date}</div>
            <div>开 ${b.open.toFixed(2)} · 高 ${b.high.toFixed(2)}</div>
            <div>低 ${b.low.toFixed(2)} · 收 <b style="color:${color}">${b.close.toFixed(2)}</b></div>
            <div>涨跌幅 <span style="color:${color}">${b.pct >= 0 ? "+" : ""}${b.pct.toFixed(2)}%</span></div>
            <div>成交量 ${formatVolume(b.volume)}${b.amount > 0 ? ` · 成交额 ${formatAmount(b.amount)}` : ""}</div>
          </div>`;
        },
      },
      series: [
        {
          name: "日K",
          type: "candlestick",
          xAxisIndex: 0,
          yAxisIndex: 0,
          data: candles,
          itemStyle: {
            color: UP,
            color0: DOWN,
            borderColor: UP,
            borderColor0: DOWN,
          },
          barMaxWidth: 8,
          emphasis: { disabled: true },
        },
        {
          name: "MA5",
          type: "line",
          xAxisIndex: 0,
          yAxisIndex: 0,
          data: movingAverage(5),
          showSymbol: false,
          lineStyle: { width: 1, color: PRICE },
          itemStyle: { color: PRICE },
          emphasis: { disabled: true },
        },
        {
          name: "MA10",
          type: "line",
          xAxisIndex: 0,
          yAxisIndex: 0,
          data: movingAverage(10),
          showSymbol: false,
          lineStyle: { width: 1, color: AVG },
          itemStyle: { color: AVG },
          emphasis: { disabled: true },
        },
        {
          name: "成交量",
          type: "bar",
          xAxisIndex: 1,
          yAxisIndex: 1,
          data: vol,
          barWidth: "62%",
          emphasis: { disabled: true },
        },
      ],
    },
    true
  );
}
