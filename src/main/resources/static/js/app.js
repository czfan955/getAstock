import { api } from "./api.js?v=20261228c";
import { renderTrendChart, renderKlineChart, disposeCharts } from "./charts.js?v=20261228c";

const $ = (id) => document.getElementById(id);

const el = {
  templateList: $("templateList"),
  templateEmpty: $("templateEmpty"),
  newTemplateBtn: $("newTemplateBtn"),
  tplEditor: $("tplEditor"),
  tplEditorTitle: $("tplEditorTitle"),
  tplEditorClose: $("tplEditorClose"),
  tplNameInput: $("tplNameInput"),
  tplKeywordInput: $("tplKeywordInput"),
  tplSaveBtn: $("tplSaveBtn"),
  tplCancelBtn: $("tplCancelBtn"),

  keywordInput: $("keywordInput"),
  charCount: $("charCount"),
  clearBtn: $("clearBtn"),
  searchBtn: $("searchBtn"),
  searchBtnText: $("searchBtnText"),
  activeChip: $("activeChip"),
  activeChipText: $("activeChipText"),

  resultCount: $("resultCount"),
  resultNote: $("resultNote"),
  pageSizeSelect: $("pageSizeSelect"),
  saveSortBtn: $("saveSortBtn"),
  datePicker: $("datePicker"),
  dateTrigger: $("dateTrigger"),
  dateTriggerLabel: $("dateTriggerLabel"),
  datePopover: $("datePopover"),
  calPrev: $("calPrev"),
  calNext: $("calNext"),
  calTitle: $("calTitle"),
  calGrid: $("calGrid"),
  calClear: $("calClear"),

  tableWrap: $("tableWrap"),
  stockTable: $("stockTable"),
  tableHead: $("tableHead"),
  tableBody: $("tableBody"),
  statePanel: $("statePanel"),
  pagination: $("pagination"),

  hoverCard: $("hoverCard"),
  toast: $("toast"),
  clock: $("clock"),
  connStatus: $("connStatus"),
  connStatusText: $("connStatusText"),
};

const SORT_FIELD_LABELS = {
  CHG: "涨跌幅",
  NEWEST_PRICE: "最新价",
  TURNOVER_RATE: "换手率",
  TRADING_VOLUMES: "成交额",
  VOLUME: "成交量",
  QRR: "量比",
  INFLOW_DAY: "主力净额",
  CIRCULATION_MARKET_VALUE: "流通市值",
  TOAL_MARKET_VALUE: "总市值",
  PE_DYNAMIC: "市盈率",
  PB: "市净率",
  PCHG: "涨跌额",
  ZS: "涨速",
  PEAK_PRICE: "最高价",
  BOTTOM_PRICE: "最低价",
  PRANGE: "振幅",
  OPEN_LIMITUP_NUM_ZB: "炸板次数",
  HAD_LIMIT_UP: "曾涨停",
  SECURITY_CODE: "代码",
  SECURITY_SHORT_NAME: "名称",
  SERIAL: "序号",
};

const NUMERIC_BASE_KEYS = new Set([
  "SERIAL",
  "NEWEST_PRICE",
  "CHG",
  "PCHG",
  "TURNOVER_RATE",
  "VOLUME",
  "TRADING_VOLUMES",
  "QRR",
  "PE_DYNAMIC",
  "PB",
  "PEAK_PRICE",
  "BOTTOM_PRICE",
  "CIRCULATION_MARKET_VALUE",
  "TOAL_MARKET_VALUE",
  "ZS",
  "PRANGE",
  "INFLOW_DAY",
  "OPEN_LIMITUP_NUM_ZB",
  "HAD_LIMIT_UP",
]);

const state = {
  templates: [],
  activeTemplateId: null,
  result: null,
  visibleColumns: [],
  page: 1,
  pageSize: 15,
  sortOverride: null,
  calendar: null,
  selectedDate: null,
  calMonth: null,
  editingTemplateId: null,
  loading: false,
  dragId: null,
  hover: {
    token: 0,
    openTimer: null,
    hideTimer: null,
    secid: null,
    anchorEl: null,
  },
};

const minuteCache = new Map();
const klineCache = new Map();
let toastTimer = null;

/* ------------------------------------------------------------------ utils */

function esc(value) {
  return String(value ?? "").replace(/[&<>"']/g, (c) => ({
    "&": "&amp;",
    "<": "&lt;",
    ">": "&gt;",
    '"': "&quot;",
    "'": "&#39;",
  }[c]));
}

function parseNum(value) {
  if (value === null || value === undefined) {
    return null;
  }
  if (typeof value === "number") {
    return Number.isFinite(value) ? value : null;
  }
  if (typeof value === "boolean") {
    return null;
  }
  let s = String(value).trim();
  if (!s || s === "--" || s === "-" || s.toLowerCase() === "null") {
    return null;
  }
  s = s.replace(/,/g, "").replace(/%/g, "").replace(/\s+/g, "");
  let mult = 1;
  if (s.endsWith("万亿")) {
    mult = 1e12;
    s = s.slice(0, -2);
  } else if (s.endsWith("亿")) {
    mult = 1e8;
    s = s.slice(0, -1);
  } else if (s.endsWith("万")) {
    mult = 1e4;
    s = s.slice(0, -1);
  } else if (/[元倍手股次只]$/.test(s)) {
    s = s.slice(0, -1);
  }
  const n = Number(s);
  return Number.isFinite(n) ? n * mult : null;
}

function baseKey(key) {
  const i = String(key || "").indexOf("{");
  return i >= 0 ? key.slice(0, i) : key;
}

function isNumericColumn(col) {
  if (col.dataType === "Double" || col.dataType === "Long") {
    return true;
  }
  return NUMERIC_BASE_KEYS.has(baseKey(col.key));
}

function sortFieldLabel(sort) {
  if (!sort) {
    return "";
  }
  const idx = sort.indexName || sort.key || "";
  return SORT_FIELD_LABELS[idx] || idx;
}

function sortLabel(sort) {
  if (!sort) {
    return "";
  }
  return `${sortFieldLabel(sort)} ${sort.order === "asc" ? "升序" : "降序"}`;
}

function sortSame(a, b) {
  if (!a && !b) {
    return true;
  }
  if (!a || !b) {
    return false;
  }
  const ai = a.indexName || a.key || "";
  const bi = b.indexName || b.key || "";
  return ai === bi && (a.order || "desc") === (b.order || "desc");
}

function showToast(message, kind = "info") {
  el.toast.textContent = message;
  el.toast.classList.toggle("is-warn", kind === "warn");
  el.toast.classList.add("is-show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.toast.classList.remove("is-show"), 2800);
}

function setConnStatus(up) {
  el.connStatus.classList.toggle("is-down", !up);
  el.connStatusText.textContent = up ? "数据源在线" : "连接异常";
}

function startClock() {
  const fmt = new Intl.DateTimeFormat("zh-CN", {
    timeZone: "Asia/Shanghai",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hour12: false,
  });
  const tick = () => {
    el.clock.textContent = fmt.format(new Date());
  };
  tick();
  setInterval(tick, 1000);
}

/* -------------------------------------------------------------- templates */

function getActiveTemplate() {
  return state.templates.find((t) => t.id === state.activeTemplateId) || null;
}

function renderTemplates() {
  el.templateList.innerHTML = "";
  state.templates.forEach((t, idx) => {
    const li = document.createElement("li");
    const active = t.id === state.activeTemplateId;
    li.className = "tpl-item" + (active ? " is-active" : "");
    li.dataset.id = t.id;
    li.tabIndex = 0;
    li.setAttribute("role", "button");
    li.setAttribute("aria-pressed", active ? "true" : "false");
    li.setAttribute("aria-label", `模板 ${t.name}`);
    const sortHtml = t.sort
      ? `<svg class="icon icon-xs" aria-hidden="true"><use href="#i-sort-${
          t.sort.order === "asc" ? "asc" : "desc"
        }"/></svg>排序：${esc(sortLabel(t.sort))}`
      : "未保存排序";
    li.innerHTML = `
      <span class="tpl-grip" draggable="true" title="拖动调整模板顺序"><svg class="icon" aria-hidden="true"><use href="#i-grip"/></svg></span>
      <span class="tpl-order">${String(idx + 1).padStart(2, "0")}</span>
      <div class="tpl-body">
        <div class="tpl-name">${esc(t.name)}${active ? '<span class="tpl-badge">当前</span>' : ""}</div>
        <div class="tpl-keyword">${esc(t.keyword)}</div>
        <div class="tpl-sort">${sortHtml}</div>
      </div>
      <div class="tpl-actions">
        <button class="icon-btn" type="button" data-act="up" title="上移" aria-label="上移模板" ${
          idx === 0 ? "disabled" : ""
        }><svg class="icon icon-sm" aria-hidden="true"><use href="#i-up"/></svg></button>
        <button class="icon-btn" type="button" data-act="down" title="下移" aria-label="下移模板" ${
          idx === state.templates.length - 1 ? "disabled" : ""
        }><svg class="icon icon-sm" aria-hidden="true"><use href="#i-down"/></svg></button>
        <button class="icon-btn" type="button" data-act="edit" title="编辑模板" aria-label="编辑模板"><svg class="icon icon-sm" aria-hidden="true"><use href="#i-edit"/></svg></button>
        <button class="icon-btn" type="button" data-act="delete" title="删除模板" aria-label="删除模板"><svg class="icon icon-sm" aria-hidden="true"><use href="#i-trash"/></svg></button>
      </div>`;
    el.templateList.appendChild(li);
  });
  el.templateEmpty.hidden = state.templates.length > 0;
}

function selectTemplate(id, { fill = true } = {}) {
  const tpl = state.templates.find((t) => t.id === id);
  if (!tpl) {
    return;
  }
  state.activeTemplateId = id;
  state.sortOverride = null;
  if (fill) {
    el.keywordInput.value = tpl.keyword;
    updateCharCount();
  }
  renderTemplates();
  updateActiveChip();
  updateSaveSortButton();
}

function updateActiveChip() {
  const tpl = getActiveTemplate();
  if (!tpl) {
    el.activeChip.hidden = true;
    return;
  }
  el.activeChip.hidden = false;
  const sortText = sortLabel(tpl.sort);
  el.activeChipText.textContent = sortText
    ? `排序跟随模板「${tpl.name}」 · ${sortText}`
    : `已选模板「${tpl.name}」 · 尚未保存排序`;
}

function applyOrder(ids) {
  const byId = new Map(state.templates.map((t) => [t.id, t]));
  state.templates = ids.map((id) => byId.get(id)).filter(Boolean);
  renderTemplates();
  api
    .reorderTemplates(ids)
    .then((updated) => {
      state.templates = updated;
      renderTemplates();
      updateActiveChip();
    })
    .catch(async (e) => {
      showToast(e.message, "warn");
      try {
        state.templates = await api.templates();
        renderTemplates();
      } catch (err) {
        /* keep optimistic order */
      }
    });
}

function moveTemplate(id, dir) {
  const idx = state.templates.findIndex((t) => t.id === id);
  const target = idx + dir;
  if (idx < 0 || target < 0 || target >= state.templates.length) {
    return;
  }
  const ids = state.templates.map((t) => t.id);
  [ids[idx], ids[target]] = [ids[target], ids[idx]];
  applyOrder(ids);
}

function openEditor(tpl) {
  state.editingTemplateId = tpl ? tpl.id : null;
  el.tplEditorTitle.textContent = tpl ? "编辑模板" : "新建模板";
  el.tplSaveBtn.textContent = tpl ? "保存修改" : "保存模板";
  el.tplNameInput.value = tpl ? tpl.name : "";
  el.tplKeywordInput.value = tpl ? tpl.keyword : el.keywordInput.value.trim();
  el.tplEditor.hidden = false;
  el.tplEditor.scrollIntoView({ behavior: "smooth", block: "nearest" });
  el.tplNameInput.focus();
}

function closeEditor() {
  state.editingTemplateId = null;
  el.tplEditor.hidden = true;
}

async function saveEditor() {
  const name = el.tplNameInput.value.trim();
  const keyword = el.tplKeywordInput.value.trim();
  if (!name) {
    showToast("请填写模板名称", "warn");
    el.tplNameInput.focus();
    return;
  }
  if (!keyword) {
    showToast("请填写选股条件", "warn");
    el.tplKeywordInput.focus();
    return;
  }
  el.tplSaveBtn.disabled = true;
  try {
    if (state.editingTemplateId) {
      const updated = await api.updateTemplate(state.editingTemplateId, { name, keyword });
      state.templates = state.templates.map((t) => (t.id === updated.id ? updated : t));
      if (state.activeTemplateId === updated.id) {
        el.keywordInput.value = updated.keyword;
        updateCharCount();
      }
      renderTemplates();
      updateActiveChip();
      closeEditor();
      showToast(`模板「${updated.name}」已保存`);
    } else {
      const created = await api.createTemplate({ name, keyword });
      state.templates = [...state.templates, created];
      renderTemplates();
      selectTemplate(created.id);
      closeEditor();
      showToast(`模板「${created.name}」已创建`);
    }
  } catch (e) {
    showToast(e.message, "warn");
  } finally {
    el.tplSaveBtn.disabled = false;
  }
}

async function deleteTemplate(id) {
  const tpl = state.templates.find((t) => t.id === id);
  if (!tpl) {
    return;
  }
  if (!window.confirm(`删除模板「${tpl.name}」？删除后无法恢复。`)) {
    return;
  }
  try {
    await api.deleteTemplate(id);
    state.templates = state.templates.filter((t) => t.id !== id);
    if (state.activeTemplateId === id) {
      state.activeTemplateId = null;
      state.sortOverride = null;
      updateActiveChip();
      updateSaveSortButton();
    }
    if (state.editingTemplateId === id) {
      closeEditor();
    }
    renderTemplates();
    showToast(`已删除模板「${tpl.name}」`);
  } catch (e) {
    showToast(e.message, "warn");
  }
}

/* ------------------------------------------------------------------ search */

function updateCharCount() {
  el.charCount.textContent = String(el.keywordInput.value.length);
}

function setSearchBusy(busy) {
  el.searchBtn.disabled = busy;
  el.searchBtn.classList.toggle("is-busy", busy);
  el.searchBtnText.textContent = busy ? "搜索中" : "搜索";
  el.clearBtn.disabled = busy;
  el.pageSizeSelect.disabled = busy;
}

async function doSearch(page = 1) {
  const keyword = el.keywordInput.value.trim();
  if (!keyword) {
    showToast("请先输入选股条件，或点击左侧模板填入条件", "warn");
    el.keywordInput.focus();
    return;
  }
  if (state.loading) {
    return;
  }
  state.loading = true;
  setSearchBusy(true);
  const body = {
    keyword,
    templateId: state.activeTemplateId,
    page,
    pageSize: state.pageSize,
  };
  if (state.sortOverride) {
    body.sort = state.sortOverride;
  }
  if (state.result) {
    el.tableWrap.classList.add("is-loading");
  } else {
    showStatePanel("loading");
  }
  try {
    const res = await api.search(body);
    hideHover();
    state.result = res;
    state.page = res.page;
    state.pageSize = res.pageSize;
    el.pageSizeSelect.value = String(res.pageSize);
    hideStatePanel();
    renderTable();
    renderResultMeta();
    updateSaveSortButton();
    el.tableWrap.scrollTop = 0;
    setConnStatus(true);
  } catch (e) {
    el.tableWrap.classList.remove("is-loading");
    if (state.result) {
      showToast(e.message, "warn");
    } else {
      showStatePanel("error", e.message, "search");
    }
  } finally {
    state.loading = false;
    setSearchBusy(false);
    el.tableWrap.classList.remove("is-loading");
  }
}

function renderResultMeta() {
  const res = state.result;
  if (!res) {
    return;
  }
  el.resultCount.textContent = `${res.total} 只股票`;
  const tpl = state.templates.find((t) => t.id === res.templateId) || null;
  const sort = res.sort;
  if (!sort) {
    const extra = tpl ? ` · 模板「${esc(tpl.name)}」的排序字段在当前结果中不可用` : "";
    el.resultNote.innerHTML = `默认顺序${extra} · 耗时 ${res.elapsedMs} ms`;
    return;
  }
  const savedMatches = tpl && sortSame(sort, tpl.sort);
  let note = `排序：<span class="note-strong">${esc(sortLabel(sort))}</span>`;
  if (savedMatches) {
    note += ` · 来自模板「${esc(tpl.name)}」`;
  } else if (tpl) {
    note += ` · <span class="note-unsaved">临时调整，尚未保存</span>`;
  } else {
    note += ` · <span class="note-unsaved">未关联模板</span>`;
  }
  note += ` · 耗时 ${res.elapsedMs} ms`;
  el.resultNote.innerHTML = note;
}

function updateSaveSortButton() {
  const res = state.result;
  const tpl = getActiveTemplate();
  const needSave = !!(
    res &&
    tpl &&
    res.templateId === tpl.id &&
    res.sort &&
    !sortSame(res.sort, tpl.sort)
  );
  el.saveSortBtn.hidden = !needSave;
  el.saveSortBtn.disabled = !needSave;
  el.saveSortBtn.title = needSave ? `将排序「${sortLabel(res.sort)}」保存到模板「${tpl.name}」` : "";
}

async function saveSortToTemplate() {
  const res = state.result;
  const tpl = getActiveTemplate();
  if (!res || !res.sort || !tpl) {
    return;
  }
  el.saveSortBtn.disabled = true;
  try {
    const updated = await api.saveSort(tpl.id, res.sort);
    state.templates = state.templates.map((t) => (t.id === updated.id ? updated : t));
    state.sortOverride = null;
    renderTemplates();
    updateActiveChip();
    updateSaveSortButton();
    renderResultMeta();
    showToast(`排序「${sortLabel(updated.sort)}」已保存到模板「${updated.name}」`);
  } catch (e) {
    el.saveSortBtn.disabled = false;
    showToast(e.message, "warn");
  }
}

function onHeaderSort(key) {
  const res = state.result;
  if (!res || state.loading) {
    return;
  }
  const col = state.visibleColumns.find((c) => c.key === key);
  if (!col || !col.sortable) {
    return;
  }
  const cur = res.sort;
  let order;
  if (cur && cur.key === key) {
    order = cur.order === "desc" ? "asc" : "desc";
  } else {
    order = col.dataType === "String" ? "asc" : "desc";
  }
  state.sortOverride = { key: col.key, indexName: col.indexName || col.key, order };
  doSearch(1);
}

/* ------------------------------------------------------------------- table */

function headerCell(col, activeSort) {
  const isSorted = activeSort && activeSort.key === col.key;
  const num = isNumericColumn(col);
  const dateHtml = col.dateMsg ? `<span class="th-date">${esc(col.dateMsg)}</span>` : "";
  const thClass = num ? "num" : "";
  if (col.sortable) {
    const ind = isSorted
      ? `<svg class="sort-ind" aria-hidden="true"><use href="#i-sort-${
          activeSort.order === "asc" ? "asc" : "desc"
        }"/></svg>`
      : `<svg class="sort-ind" aria-hidden="true"><use href="#i-sort-desc"/></svg>`;
    return `<th class="${thClass}" scope="col"><button class="th-sort${
      isSorted ? " is-sorted" : ""
    }" type="button" data-sort-key="${esc(col.key)}" title="点击按「${esc(col.title)}」排序">${esc(
      col.title
    )}${dateHtml}${ind}</button></th>`;
  }
  return `<th class="${thClass}" scope="col"><span class="th-plain">${esc(col.title)}${dateHtml}</span></th>`;
}

function cellHtml(row, col) {
  const key = col.key;
  const raw = row[key];
  const base = baseKey(key);
  if (key === "SECURITY_SHORT_NAME") {
    const secid = `${row.MARKET_NUM}.${row.SECURITY_CODE}`;
    return `<td><button class="stock-link" type="button" data-sec="${esc(secid)}" data-code="${esc(
      row.SECURITY_CODE
    )}" aria-label="查看 ${esc(raw)} 的分时与日K"><span>${esc(raw ?? "--")}</span><svg class="icon" aria-hidden="true"><use href="#i-chart"/></svg></button></td>`;
  }
  if (key === "SECURITY_CODE") {
    return `<td><span class="code">${esc(raw ?? "--")}</span></td>`;
  }
  if (key === "SERIAL") {
    return `<td class="num"><span class="seq">${esc(raw ?? "")}</span></td>`;
  }
  let text;
  if (raw === null || raw === undefined || raw === "") {
    text = "--";
  } else if (typeof raw === "boolean") {
    text = raw ? "是" : "否";
  } else {
    text = String(raw);
  }
  if (col.unit === "%" && text !== "--" && !text.endsWith("%")) {
    text += "%";
  }
  let cls = isNumericColumn(col) ? "num" : "";
  const signKeys = ["CHG", "PCHG", "ZS", "INFLOW_DAY", "NEWEST_PRICE", "HAD_LIMIT_UP"];
  const signAware = col.redGreenAble || signKeys.includes(base);
  if (signAware) {
    const n = base === "NEWEST_PRICE" ? parseNum(row.CHG) : parseNum(raw);
    if (n !== null && n !== 0) {
      cls += n > 0 ? " up" : " down";
    } else if (n === 0) {
      cls += " flat";
    }
  }
  return `<td class="${cls}">${esc(text)}</td>`;
}

function renderTable() {
  const res = state.result;
  if (!res) {
    return;
  }
  if (!res.rows || res.rows.length === 0) {
    showStatePanel("empty");
    return;
  }
  hideStatePanel();
  el.stockTable.hidden = false;
  const sample = res.rows[0];
  const cols = res.columns.filter(
    (c) => c.key === "SERIAL" || Object.prototype.hasOwnProperty.call(sample, c.key)
  );
  state.visibleColumns = cols;
  el.tableHead.innerHTML = `<tr>${cols.map((c) => headerCell(c, res.sort)).join("")}</tr>`;
  el.tableBody.innerHTML = res.rows.map((row) => `<tr>${cols.map((c) => cellHtml(row, c)).join("")}</tr>`).join("");
  el.pagination.hidden = false;
  renderPagination();
}

function pageList(current, totalPages) {
  if (totalPages <= 7) {
    return Array.from({ length: totalPages }, (_, i) => i + 1);
  }
  const pages = [1];
  const start = Math.max(2, current - 1);
  const end = Math.min(totalPages - 1, current + 1);
  if (start > 2) {
    pages.push("...");
  }
  for (let p = start; p <= end; p++) {
    pages.push(p);
  }
  if (end < totalPages - 1) {
    pages.push("...");
  }
  pages.push(totalPages);
  return pages;
}

function renderPagination() {
  const res = state.result;
  if (!res) {
    el.pagination.hidden = true;
    return;
  }
  el.pagination.hidden = false;
  const { page, totalPages, total } = res;
  const buttons = [];
  buttons.push(
    `<button class="page-btn" type="button" data-page="${page - 1}" aria-label="上一页" ${
      page <= 1 ? "disabled" : ""
    }><svg class="icon icon-sm" aria-hidden="true"><use href="#i-left"/></svg></button>`
  );
  pageList(page, totalPages).forEach((p) => {
    if (p === "...") {
      buttons.push('<span class="page-gap" aria-hidden="true">…</span>');
    } else {
      buttons.push(
        `<button class="page-btn${p === page ? " is-current" : ""}" type="button" data-page="${p}" ${
          p === page ? 'aria-current="page"' : ""
        }>${p}</button>`
      );
    }
  });
  buttons.push(
    `<button class="page-btn" type="button" data-page="${page + 1}" aria-label="下一页" ${
      page >= totalPages ? "disabled" : ""
    }><svg class="icon icon-sm" aria-hidden="true"><use href="#i-right"/></svg></button>`
  );
  el.pagination.innerHTML = `<span class="pager-info">共 <strong>${total}</strong> 只 · 第 <strong>${page}</strong> / ${totalPages} 页</span><div class="pager-btns">${buttons.join(
    ""
  )}</div>`;
}

const ART_CHART = `<svg class="state-art" viewBox="0 0 132 76" fill="none" aria-hidden="true">
  <path d="M8 62h116" stroke="currentColor" stroke-width="1.2" opacity=".35"/>
  <g stroke="currentColor" stroke-width="1.4" stroke-linecap="round">
    <path d="M22 44v15M22 40v-8" opacity=".55"/>
    <rect x="17" y="42" width="10" height="12" rx="1" stroke="var(--accent)"/>
    <path d="M46 34v22M46 26v-6" opacity=".55"/>
    <rect x="41" y="30" width="10" height="14" rx="1"/>
    <path d="M70 42v16M70 32v-6" opacity=".55"/>
    <rect x="65" y="38" width="10" height="12" rx="1" stroke="var(--accent)"/>
    <path d="M94 28v18M94 18v-4" opacity=".55"/>
    <rect x="89" y="24" width="10" height="14" rx="1"/>
  </g>
  <path d="M14 60l24-8 20 4 18-12 26-10" stroke="currentColor" stroke-width="1.1" stroke-dasharray="3 3" opacity=".5"/>
  <circle cx="112" cy="30" r="3" fill="var(--accent)"/>
</svg>`;

const ART_ALERT = `<svg class="state-art" viewBox="0 0 132 76" fill="none" aria-hidden="true">
  <circle cx="66" cy="38" r="22" stroke="currentColor" stroke-width="1.5"/>
  <path d="M66 26v15M66 47v1.5" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
  <path d="M20 38h-8M120 38h-8M66 8V2M66 74v-6" stroke="currentColor" stroke-width="1" opacity=".35" stroke-linecap="round"/>
</svg>`;

function loadingHTML() {
  const rows = Array.from({ length: 5 })
    .map(
      () =>
        `<div class="sk-row"><div class="sk" style="width:34px"></div><div class="sk mid"></div><div class="sk short"></div><div class="sk" style="width:58px"></div></div>`
    )
    .join("");
  return `<div class="state-loading" aria-busy="true">
    <div class="sk lede"></div>
    ${rows}
    <p>正在调用选股接口并整理结果…</p>
  </div>`;
}

function showStatePanel(kind, message = "", retry = "search") {
  el.stockTable.hidden = true;
  el.pagination.hidden = true;
  el.statePanel.hidden = false;
  el.statePanel.className = "state-panel";
  if (kind === "loading") {
    el.statePanel.innerHTML = loadingHTML();
  } else if (kind === "empty") {
    el.statePanel.innerHTML = `<div class="state-inner">${ART_CHART}<h2 class="state-title">没有符合条件的股票</h2><p class="state-text">接口已正常返回，但当前条件下没有命中。可以放宽某个数值条件，或换一个模板再试。</p></div>`;
  } else if (kind === "error") {
    el.statePanel.classList.add("state-error");
    el.statePanel.innerHTML = `<div class="state-inner">${ART_ALERT}<h2 class="state-title">出了点问题</h2><p class="state-text">${esc(
      message || "请求失败，请稍后重试"
    )}</p><div class="state-actions"><button class="btn btn-outline btn-sm" type="button" data-retry="${esc(
      retry
    )}">重试</button></div></div>`;
  } else {
    el.statePanel.innerHTML = `<div class="state-inner">${ART_CHART}<h2 class="state-title">先写下一个选股条件</h2><p class="state-text">从左侧点选模板自动填入，或直接写下中文条件，例如「涨跌幅大于 3，成交额大于 3 亿，主板非 ST」。点击搜索开始选股；悬停股票名称可查看分时与日 K。</p></div>`;
  }
}

function hideStatePanel() {
  el.statePanel.hidden = true;
}

/* ------------------------------------------------------------------ calendar */

function tradingDays() {
  return (state.calendar && state.calendar.tradingDays) || [];
}

function monthBounds() {
  const days = tradingDays();
  const cal = state.calendar || {};
  const min = days[0] ? days[0].slice(0, 7) : (cal.today || "").slice(0, 7);
  const latestMonth = (cal.latest || cal.today || "").slice(0, 7);
  const todayMonth = (cal.today || cal.latest || "").slice(0, 7);
  const max = latestMonth > todayMonth ? latestMonth : todayMonth;
  return { min, max };
}

function shiftMonth(month, delta) {
  const [y, m] = month.split("-").map(Number);
  const d = new Date(Date.UTC(y, m - 1 + delta, 1));
  return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, "0")}`;
}

function updateDateTrigger() {
  const d = state.selectedDate;
  el.dateTriggerLabel.textContent = d ? `日期：${d}` : "日期：未选择（默认当天）";
  el.dateTrigger.classList.toggle("is-set", !!d);
}

function openDatePopover() {
  if (!state.calendar) {
    showToast("交易日历尚未加载", "warn");
    return;
  }
  const base = state.selectedDate || state.calendar.today || state.calendar.latest;
  const { min, max } = monthBounds();
  let month = base.slice(0, 7);
  if (month < min) {
    month = min;
  }
  if (month > max) {
    month = max;
  }
  state.calMonth = month;
  renderCalendar();
  el.datePopover.hidden = false;
  el.dateTrigger.setAttribute("aria-expanded", "true");
}

function closeDatePopover() {
  el.datePopover.hidden = true;
  el.dateTrigger.setAttribute("aria-expanded", "false");
}

function renderCalendar() {
  const cal = state.calendar;
  if (!cal || !state.calMonth) {
    return;
  }
  const days = tradingDays();
  const set = new Set(days);
  const { min, max } = monthBounds();
  const month = state.calMonth;
  const [y, m] = month.split("-").map(Number);
  el.calTitle.textContent = `${y}年${m}月`;
  el.calPrev.disabled = month <= min;
  el.calNext.disabled = month >= max;
  const first = new Date(Date.UTC(y, m - 1, 1));
  const weekday = (first.getUTCDay() + 6) % 7;
  const daysInMonth = new Date(Date.UTC(y, m, 0)).getUTCDate();
  let cells = "";
  for (let i = 0; i < weekday; i++) {
    cells += '<span class="cal-day is-empty" aria-hidden="true"></span>';
  }
  for (let d = 1; d <= daysInMonth; d++) {
    const dateStr = `${y}-${String(m).padStart(2, "0")}-${String(d).padStart(2, "0")}`;
    const enabled = set.has(dateStr);
    const cls = ["cal-day"];
    if (dateStr === cal.latest) {
      cls.push("is-latest");
    }
    if (dateStr === state.selectedDate) {
      cls.push("is-selected");
    }
    const label = enabled ? `${dateStr} 交易日` : `${dateStr} 不可选`;
    cells += `<button class="${cls.join(" ")}" type="button" data-date="${dateStr}" ${
      enabled ? "" : "disabled"
    } title="${label}" aria-label="${label}" ${
      dateStr === state.selectedDate ? 'aria-pressed="true"' : ""
    }>${d}</button>`;
  }
  el.calGrid.innerHTML = cells;
}

function selectDate(date) {
  state.selectedDate = date || null;
  updateDateTrigger();
  closeDatePopover();
  hideHover();
  if (state.selectedDate) {
    showToast(`已选择交易日 ${state.selectedDate} · 悬停股票可对比当日与次日分时`);
  } else {
    showToast("已恢复默认：只显示最新交易日分时与日K");
  }
}

/* ------------------------------------------------------------------- hover */

function safe(promise) {
  return promise.then(
    (data) => data,
    (err) => ({ __error: (err && err.message) || "请求失败" })
  );
}

async function getMinute(secid, date) {
  const key = `${secid}|${date || "latest"}`;
  if (date) {
    const hit = minuteCache.get(key);
    if (hit) {
      return hit;
    }
  }
  const data = await api.minute(secid, date);
  if (date && data && data.available) {
    minuteCache.set(key, data);
  }
  return data;
}

async function getKline(secid, lmt) {
  const key = `${secid}|${lmt}`;
  const hit = klineCache.get(key);
  if (hit && Date.now() - hit.at < 30000) {
    return hit.data;
  }
  const data = await api.kline(secid, lmt);
  klineCache.set(key, { at: Date.now(), data });
  return data;
}

function positionHoverCard() {
  const anchor = state.hover.anchorEl;
  if (!anchor || !anchor.isConnected || el.hoverCard.hidden) {
    return;
  }
  const r = anchor.getBoundingClientRect();
  const card = el.hoverCard;
  const vw = window.innerWidth;
  const vh = window.innerHeight;
  const width = Math.min(820, vw - 16);
  card.style.width = width + "px";
  const ch = card.offsetHeight;
  let left = r.right + 14;
  if (left + width > vw - 8) {
    left = r.left - width - 14;
  }
  if (left < 8) {
    left = Math.max(8, Math.min(vw - width - 8, r.left));
  }
  let top = r.top - 8;
  if (top + ch > vh - 8) {
    top = vh - ch - 8;
  }
  if (top < 8) {
    top = 8;
  }
  card.style.left = Math.round(left) + "px";
  card.style.top = Math.round(top) + "px";
}

function hoverShellHtml(row) {
  const chg = parseNum(row.CHG);
  const cls = chg === null ? "" : chg > 0 ? "up" : chg < 0 ? "down" : "flat";
  const chgText =
    chg === null ? "--" : `${chg > 0 ? "+" : ""}${chg.toFixed(2)}%`;
  return `<div class="hc-head">
      <div class="hc-title"><span class="hc-name">${esc(row.SECURITY_SHORT_NAME)}</span><span class="hc-code">${esc(
        row.SECURITY_CODE
      )}</span></div>
      <div class="hc-quote"><span class="hc-price ${cls}">${esc(row.NEWEST_PRICE ?? "--")}</span><span class="hc-chg ${cls}">${esc(
        chgText
      )}</span></div>
    </div>
    <div class="hc-loading"><div class="sk mid"></div><div class="sk wide" style="height:120px"></div><div class="sk wide" style="height:120px"></div><p>正在获取分时与日K数据…</p></div>`;
}

async function openHover(link) {
  const secid = link.dataset.sec;
  const code = link.dataset.code;
  const rows = (state.result && state.result.rows) || [];
  const row = rows.find((r) => String(r.SECURITY_CODE) === String(code));
  if (!row || !secid || secid.startsWith("undefined")) {
    return;
  }
  state.hover.token += 1;
  const token = state.hover.token;
  state.hover.secid = secid;
  state.hover.anchorEl = link;
  document.querySelectorAll(".stock-link.is-open").forEach((n) => n.classList.remove("is-open"));
  link.classList.add("is-open");
  el.hoverCard.hidden = false;
  el.hoverCard.innerHTML = hoverShellHtml(row);
  positionHoverCard();

  const sel = state.selectedDate;
  const days = tradingDays();
  let nextDate = null;
  if (sel) {
    const idx = days.indexOf(sel);
    if (idx >= 0 && idx + 1 < days.length) {
      nextDate = days[idx + 1];
    }
  }
  const tasks = [safe(getMinute(secid, null)), safe(getKline(secid, 60))];
  if (sel) {
    tasks.push(safe(getMinute(secid, sel)));
  }
  if (sel && nextDate) {
    tasks.push(safe(getMinute(secid, nextDate)));
  }
  const results = await Promise.all(tasks);
  if (token !== state.hover.token) {
    return;
  }
  renderHoverContent(row, {
    latest: results[0],
    kline: results[1],
    selSeries: sel ? results[2] : undefined,
    nextSeries: sel && nextDate ? results[3] : undefined,
    selected: sel,
    nextDate,
  });
}

function renderHoverContent(row, data) {
  const { latest, kline, selSeries, nextSeries, selected, nextDate } = data;
  const parts = [];
  const charts = [];

  const addTrend = (tag, tagClass, series, emptyOverride) => {
    parts.push(
      `<section class="hc-section"><header class="hc-section-head"><span class="hc-kicker">分时</span><span class="hc-tag ${tagClass}">${esc(
        tag
      )}</span></header>`
    );
    if (emptyOverride) {
      parts.push(`<div class="hc-empty">${esc(emptyOverride)}</div>`);
    } else if (!series || series.__error) {
      parts.push(
        `<div class="hc-empty is-error">${esc((series && series.__error) || "分时数据加载失败")}</div>`
      );
    } else if (!series.available || !series.points || !series.points.length) {
      parts.push(`<div class="hc-empty">${esc(series.message || "暂无分时数据")}</div>`);
    } else {
      const gran = series.granularity === "5m" ? "5 分钟" : "1 分钟";
      const pre = series.preClose > 0 ? series.preClose.toFixed(2) : "--";
      parts.push(`<div class="chart" data-chart="trend" data-chart-id="${charts.length}"></div>`);
      parts.push(
        `<div class="hc-legend"><span><i class="lg-price"></i>价格</span><span><i class="lg-avg"></i>均价</span><span>虚线 昨收 ${pre}</span><span>${gran}</span></div>`
      );
      charts.push({ type: "trend", payload: series });
    }
    parts.push("</section>");
  };

  const addKline = () => {
    parts.push(
      `<section class="hc-section"><header class="hc-section-head"><span class="hc-kicker">日K</span><span class="hc-tag">${
        kline && kline.bars && kline.bars.length ? `近 ${kline.bars.length} 根 · 前复权` : "日线 · 前复权"
      }</span></header>`
    );
    if (!kline || kline.__error) {
      parts.push(`<div class="hc-empty is-error">${esc((kline && kline.__error) || "日K数据加载失败")}</div>`);
    } else if (!kline.bars || !kline.bars.length) {
      parts.push('<div class="hc-empty">暂无日K数据</div>');
    } else {
      parts.push(`<div class="chart is-kline" data-chart="kline" data-chart-id="${charts.length}"></div>`);
      parts.push(
        `<div class="hc-legend"><span><i style="background:#BC3A2F"></i>涨</span><span><i style="background:#126E55"></i>跌</span><span><i style="background:#1F5FBF"></i>MA5</span><span><i style="background:#B07A1E"></i>MA10</span></div>`
      );
      charts.push({ type: "kline", payload: kline });
    }
    parts.push("</section>");
  };

  // 2×2 grid order: top-left latest intraday, top-right daily K,
  // bottom-left chosen-day intraday, bottom-right next-day intraday.
  const latestTag = `最新交易日 ${latest && !latest.__error && latest.date ? latest.date : "—"}`;
  addTrend(latestTag, "", latest);

  addKline();

  if (selected) {
    addTrend(`所选日期 ${selected}`, "is-selected", selSeries);

    if (nextDate) {
      addTrend(`次一交易日 ${nextDate}`, "is-next", nextSeries);
    } else {
      addTrend("次一交易日", "is-next", null, "所选日期为最新交易日，次一交易日尚未到来，暂无分时数据。");
    }
  }

  el.hoverCard.innerHTML =
    hoverShellHtml(row) + `<div class="hc-body${selected ? " is-quad" : ""}">${parts.join("")}</div>`;
  // remove the loading block that came with the shell
  const loading = el.hoverCard.querySelector(".hc-loading");
  if (loading) {
    loading.remove();
  }
  positionHoverCard();
  requestAnimationFrame(() => {
    requestAnimationFrame(() => {
      el.hoverCard.querySelectorAll("[data-chart-id]").forEach((node) => {
        const item = charts[Number(node.dataset.chartId)];
        if (!item) {
          return;
        }
        if (item.type === "trend") {
          renderTrendChart(node, item.payload);
        } else {
          renderKlineChart(node, item.payload);
        }
      });
      positionHoverCard();
    });
  });
}

function hideHover() {
  state.hover.token += 1;
  if (state.hover.openTimer) {
    clearTimeout(state.hover.openTimer);
    state.hover.openTimer = null;
  }
  if (state.hover.hideTimer) {
    clearTimeout(state.hover.hideTimer);
    state.hover.hideTimer = null;
  }
  disposeCharts(el.hoverCard);
  el.hoverCard.hidden = true;
  el.hoverCard.innerHTML = "";
  document.querySelectorAll(".stock-link.is-open").forEach((n) => n.classList.remove("is-open"));
  state.hover.secid = null;
  state.hover.anchorEl = null;
}

function scheduleHoverOpen(link) {
  if (state.hover.hideTimer) {
    clearTimeout(state.hover.hideTimer);
    state.hover.hideTimer = null;
  }
  const secid = link.dataset.sec;
  if (!el.hoverCard.hidden && state.hover.secid === secid) {
    return;
  }
  if (state.hover.openTimer) {
    clearTimeout(state.hover.openTimer);
  }
  state.hover.openTimer = setTimeout(() => {
    state.hover.openTimer = null;
    openHover(link);
  }, 130);
}

function scheduleHoverClose() {
  if (state.hover.openTimer) {
    clearTimeout(state.hover.openTimer);
    state.hover.openTimer = null;
  }
  if (state.hover.hideTimer) {
    clearTimeout(state.hover.hideTimer);
  }
  state.hover.hideTimer = setTimeout(() => {
    state.hover.hideTimer = null;
    if (el.hoverCard.matches(":hover")) {
      return;
    }
    hideHover();
  }, 220);
}

/* ------------------------------------------------------------------- events */

function bindEvents() {
  /* templates */
  el.templateList.addEventListener("click", (e) => {
    const li = e.target.closest(".tpl-item");
    if (!li) {
      return;
    }
    const act = e.target.closest("[data-act]");
    if (act) {
      const id = li.dataset.id;
      const action = act.dataset.act;
      if (action === "up") {
        moveTemplate(id, -1);
      } else if (action === "down") {
        moveTemplate(id, 1);
      } else if (action === "edit") {
        const tpl = state.templates.find((t) => t.id === id);
        if (tpl) {
          openEditor(tpl);
        }
      } else if (action === "delete") {
        deleteTemplate(id);
      }
      return;
    }
    if (e.target.closest(".tpl-grip")) {
      return;
    }
    selectTemplate(li.dataset.id);
  });

  el.templateList.addEventListener("keydown", (e) => {
    if (e.key !== "Enter" && e.key !== " ") {
      return;
    }
    const li = e.target.closest(".tpl-item");
    if (li && e.target === li) {
      e.preventDefault();
      selectTemplate(li.dataset.id);
    }
  });

  el.templateList.addEventListener("dragstart", (e) => {
    const grip = e.target.closest(".tpl-grip");
    if (!grip) {
      e.preventDefault();
      return;
    }
    const li = grip.closest(".tpl-item");
    if (!li) {
      return;
    }
    state.dragId = li.dataset.id;
    li.classList.add("is-dragging");
    e.dataTransfer.effectAllowed = "move";
    try {
      e.dataTransfer.setData("text/plain", state.dragId);
    } catch (err) {
      /* ignore */
    }
  });

  el.templateList.addEventListener("dragover", (e) => {
    if (!state.dragId) {
      return;
    }
    const li = e.target.closest(".tpl-item");
    if (!li) {
      return;
    }
    e.preventDefault();
    e.dataTransfer.dropEffect = "move";
    const rect = li.getBoundingClientRect();
    const before = e.clientY < rect.top + rect.height / 2;
    el.templateList.querySelectorAll(".tpl-item").forEach((n) => {
      const other = n.dataset.id !== state.dragId;
      n.classList.toggle("drag-over-top", n === li && before && other);
      n.classList.toggle("drag-over-bottom", n === li && !before && other);
    });
  });

  el.templateList.addEventListener("drop", (e) => {
    if (!state.dragId) {
      return;
    }
    const li = e.target.closest(".tpl-item");
    if (!li) {
      return;
    }
    e.preventDefault();
    const targetId = li.dataset.id;
    const rect = li.getBoundingClientRect();
    const before = e.clientY < rect.top + rect.height / 2;
    const dragId = state.dragId;
    const ids = state.templates.map((t) => t.id).filter((id) => id !== dragId);
    let index = ids.indexOf(targetId);
    if (index < 0) {
      index = ids.length;
    }
    if (!before) {
      index += 1;
    }
    ids.splice(index, 0, dragId);
    cleanupDrag();
    if (ids.join(",") !== state.templates.map((t) => t.id).join(",")) {
      applyOrder(ids);
    }
  });

  el.templateList.addEventListener("dragend", cleanupDrag);

  el.newTemplateBtn.addEventListener("click", () => openEditor(null));
  el.tplEditorClose.addEventListener("click", closeEditor);
  el.tplCancelBtn.addEventListener("click", closeEditor);
  el.tplSaveBtn.addEventListener("click", saveEditor);

  /* search */
  el.keywordInput.addEventListener("input", updateCharCount);
  el.searchBtn.addEventListener("click", () => {
    state.sortOverride = null;
    doSearch(1);
  });
  el.clearBtn.addEventListener("click", () => {
    el.keywordInput.value = "";
    updateCharCount();
    state.activeTemplateId = null;
    state.sortOverride = null;
    updateActiveChip();
    updateSaveSortButton();
    renderTemplates();
    el.keywordInput.focus();
  });
  el.pageSizeSelect.addEventListener("change", () => {
    state.pageSize = Number(el.pageSizeSelect.value) || 15;
    if (state.result) {
      doSearch(1);
    }
  });
  el.saveSortBtn.addEventListener("click", saveSortToTemplate);

  /* table */
  el.tableHead.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-sort-key]");
    if (!btn) {
      return;
    }
    onHeaderSort(btn.dataset.sortKey);
  });

  el.tableBody.addEventListener("mouseover", (e) => {
    const link = e.target.closest(".stock-link");
    if (!link) {
      return;
    }
    if (e.relatedTarget && link.contains(e.relatedTarget)) {
      return;
    }
    scheduleHoverOpen(link);
  });
  el.tableBody.addEventListener("mouseout", (e) => {
    const link = e.target.closest(".stock-link");
    if (!link) {
      return;
    }
    if (e.relatedTarget && link.contains(e.relatedTarget)) {
      return;
    }
    scheduleHoverClose();
  });
  el.tableBody.addEventListener("focusin", (e) => {
    const link = e.target.closest(".stock-link");
    if (link) {
      scheduleHoverOpen(link);
    }
  });
  el.tableBody.addEventListener("focusout", (e) => {
    const link = e.target.closest(".stock-link");
    if (link) {
      scheduleHoverClose();
    }
  });
  el.tableBody.addEventListener("click", (e) => {
    const link = e.target.closest(".stock-link");
    if (!link) {
      return;
    }
    if (!el.hoverCard.hidden && state.hover.secid === link.dataset.sec) {
      hideHover();
    } else {
      openHover(link);
    }
  });

  el.hoverCard.addEventListener("mouseenter", () => {
    if (state.hover.hideTimer) {
      clearTimeout(state.hover.hideTimer);
      state.hover.hideTimer = null;
    }
  });
  el.hoverCard.addEventListener("mouseleave", scheduleHoverClose);
  el.tableWrap.addEventListener("scroll", hideHover, { passive: true });
  window.addEventListener("resize", hideHover);

  /* pagination */
  el.pagination.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-page]");
    if (!btn || btn.disabled) {
      return;
    }
    const page = Number(btn.dataset.page);
    if (!Number.isFinite(page) || page < 1) {
      return;
    }
    doSearch(page);
  });

  /* state panel retry */
  el.statePanel.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-retry]");
    if (!btn) {
      return;
    }
    if (btn.dataset.retry === "init") {
      loadInitialData();
    } else {
      doSearch(1);
    }
  });

  /* calendar */
  el.dateTrigger.addEventListener("click", () => {
    if (el.datePopover.hidden) {
      openDatePopover();
    } else {
      closeDatePopover();
    }
  });
  el.calPrev.addEventListener("click", () => {
    const { min } = monthBounds();
    const next = shiftMonth(state.calMonth, -1);
    state.calMonth = next < min ? min : next;
    renderCalendar();
  });
  el.calNext.addEventListener("click", () => {
    const { max } = monthBounds();
    const next = shiftMonth(state.calMonth, 1);
    state.calMonth = next > max ? max : next;
    renderCalendar();
  });
  el.calGrid.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-date]");
    if (!btn || btn.disabled) {
      return;
    }
    selectDate(btn.dataset.date);
  });
  el.calClear.addEventListener("click", () => selectDate(null));
  document.addEventListener("click", (e) => {
    if (!el.datePopover.hidden && !el.datePicker.contains(e.target)) {
      closeDatePopover();
    }
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape") {
      if (!el.datePopover.hidden) {
        closeDatePopover();
      }
      if (!el.hoverCard.hidden) {
        hideHover();
      }
    }
  });
}

function cleanupDrag() {
  state.dragId = null;
  el.templateList
    .querySelectorAll(".tpl-item")
    .forEach((n) => n.classList.remove("is-dragging", "drag-over-top", "drag-over-bottom"));
}

async function loadInitialData() {
  const [tplRes, calRes] = await Promise.allSettled([api.templates(), api.calendar()]);
  if (tplRes.status === "rejected") {
    setConnStatus(false);
    showStatePanel("error", (tplRes.reason && tplRes.reason.message) || "模板加载失败", "init");
    el.resultCount.textContent = "初始化失败";
    el.resultNote.textContent = "请确认后端与 Redis 服务已启动";
    return;
  }
  const templates = tplRes.value;
  state.templates = templates;
  state.calendar = calRes.status === "fulfilled" ? calRes.value : null;
  renderTemplates();
  if (templates.length && !state.activeTemplateId) {
    selectTemplate(templates[0].id);
  } else {
    updateActiveChip();
  }
  updateDateTrigger();
  setConnStatus(calRes.status === "fulfilled");
  if (calRes.status === "rejected") {
    console.warn("交易日历加载失败:", calRes.reason);
  }
  if (!state.result) {
    showStatePanel("idle");
    el.resultCount.textContent = "等待搜索";
    el.resultNote.textContent = "选择模板或输入条件后点击搜索";
  }
}

function init() {
  bindEvents();
  startClock();
  updateCharCount();
  updateDateTrigger();
  loadInitialData();
}

init();
