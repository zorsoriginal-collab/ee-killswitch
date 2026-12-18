// NL Kill Switch: закрывает вкладки Claude, если страна IP не NL, ES или EE (или не определена).
const ALLOWED = ["NL", "ES", "EE"];
const DOMAINS = ["claude.ai", "claude.com", "anthropic.com"];
const OK_TTL_MS = 15000;   // сколько доверяем подтверждённой разрешённой стране

const SOURCES = [
  { url: "https://www.cloudflare.com/cdn-cgi/trace", parse: t => (t.match(/loc=([A-Z]{2})/) || [])[1] },
  { url: "https://ipinfo.io/country", parse: t => (/^[A-Za-z]{2}$/.test(t.trim()) ? t.trim().toUpperCase() : undefined) },
  { url: "https://ipwho.is/", parse: t => ((t.match(/"country_code"\s*:\s*"([A-Za-z]{2})"/) || [])[1] || "").toUpperCase() || undefined },
];

let country = null;
let checkedAt = 0;
let inflight = null;

async function fetchText(url) {
  const ctl = new AbortController();
  const timer = setTimeout(() => ctl.abort(), 4000);
  try {
    const r = await fetch(url, { signal: ctl.signal, cache: "no-store" });
    if (!r.ok) throw new Error("HTTP " + r.status);
    return await r.text();
  } finally {
    clearTimeout(timer);
  }
}

async function detectCountry() {
  const results = await Promise.allSettled(
    SOURCES.map(async s => s.parse(await fetchText(s.url)))
  );
  const counts = {};
  for (const r of results) {
    if (r.status === "fulfilled" && r.value) counts[r.value] = (counts[r.value] || 0) + 1;
  }
  const keys = Object.keys(counts);
  const agreed = keys.find(k => counts[k] >= 2);
  if (agreed) return agreed;
  return keys.length === 1 ? keys[0] : null;   // расхождение или тишина: страна не разрешена
}

async function isAllowed(force = false) {
  const fresh = Date.now() - checkedAt < OK_TTL_MS;
  if (!force && fresh && ALLOWED.includes(country)) return true;
  if (!inflight) {
    inflight = detectCountry()
      .then(c => { country = c; checkedAt = Date.now(); return c; })
      .finally(() => { inflight = null; });
  }
  return ALLOWED.includes(await inflight);
}

function isClaudeUrl(url) {
  try {
    const h = new URL(url).hostname;
    return DOMAINS.some(d => h === d || h.endsWith("." + d));
  } catch { return false; }
}

async function closeClaudeTabs() {
  const tabs = await chrome.tabs.query({});
  const ids = tabs
    .filter(t => isClaudeUrl(t.url || t.pendingUrl || ""))
    .map(t => t.id);
  if (ids.length) await chrome.tabs.remove(ids).catch(() => {});
}

async function sweep(force = false) {
  if (!(await isAllowed(force))) await closeClaudeTabs();
}

async function guard(tab) {
  const url = tab.url || tab.pendingUrl || "";
  if (!isClaudeUrl(url)) return;
  if (!(await isAllowed())) chrome.tabs.remove(tab.id).catch(() => {});
}

chrome.tabs.onCreated.addListener(guard);
chrome.tabs.onUpdated.addListener((id, info, tab) => {
  if (info.url || info.status === "loading") guard(tab);
});

chrome.alarms.onAlarm.addListener(a => { if (a.name === "sweep") sweep(true); });
function setup() {
  chrome.alarms.create("sweep", { periodInMinutes: 0.5 });
  sweep(true);
}
chrome.runtime.onInstalled.addListener(setup);
chrome.runtime.onStartup.addListener(setup);
setup();
