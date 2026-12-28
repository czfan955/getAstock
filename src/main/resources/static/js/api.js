const JSON_HEADERS = { "Content-Type": "application/json" };

async function request(url, options = {}) {
  const res = await fetch(url, options);
  if (res.status === 204) {
    return null;
  }
  const text = await res.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch (e) {
      data = null;
    }
  }
  if (!res.ok) {
    const message = (data && data.error) || `请求失败（HTTP ${res.status}）`;
    throw new Error(message);
  }
  return data;
}

export const api = {
  templates: () => request("/api/templates"),
  createTemplate: (body) =>
    request("/api/templates", { method: "POST", headers: JSON_HEADERS, body: JSON.stringify(body) }),
  updateTemplate: (id, body) =>
    request(`/api/templates/${encodeURIComponent(id)}`, {
      method: "PUT",
      headers: JSON_HEADERS,
      body: JSON.stringify(body),
    }),
  deleteTemplate: (id) =>
    request(`/api/templates/${encodeURIComponent(id)}`, { method: "DELETE" }),
  saveSort: (id, sort) =>
    request(`/api/templates/${encodeURIComponent(id)}/sort`, {
      method: "PUT",
      headers: JSON_HEADERS,
      body: JSON.stringify(sort),
    }),
  reorderTemplates: (ids) =>
    request("/api/templates/reorder", {
      method: "POST",
      headers: JSON_HEADERS,
      body: JSON.stringify({ ids }),
    }),
  search: (body) =>
    request("/api/search", { method: "POST", headers: JSON_HEADERS, body: JSON.stringify(body) }),
  calendar: () => request("/api/calendar"),
  minute: (secid, date) =>
    request(
      `/api/quote/minute?secid=${encodeURIComponent(secid)}${
        date ? `&date=${encodeURIComponent(date)}` : ""
      }`
    ),
  kline: (secid, lmt = 60) =>
    request(`/api/quote/kline?secid=${encodeURIComponent(secid)}&lmt=${lmt}`),
  health: () => request("/api/health"),
};
