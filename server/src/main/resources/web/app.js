/* ════════════════════════════════════════════════════════════════════════
   CoNest 管理后台 · 前端逻辑（纯静态，无框架、无构建）
   hash 路由 + fetch + 原生 DOM，所有用户内容经 esc() 转义。
   01 常量  02 工具  03 API  04 Toast  05 主题  06 骨架/空态/错误
   07 通用片段  08 概览  09 宿舍  10 账单  11 用户  12 审计
   13 接口实验室  14 学校名单  15 系统状态  16 路由与启动
   ════════════════════════════════════════════════════════════════════════ */

'use strict';

/* ── 01 常量与字典 ─────────────────────────────────────────────────── */

const API = '/api/v1';
const THEME_KEY = 'conest.theme';

/** 账单类别（服务端五个枚举值，空串 = 未分类） */
const CATEGORY_LABELS = {
  water_electricity: '水电', rent: '房租', daily: '日用', meal: '餐饮', other: '其他',
};

/** 审计事件类型 → 中文动作名 */
const AUDIT_LABELS = {
  'dorm.created': '创建宿舍',
  'dorm.renamed': '宿舍改名',
  'dorm.leader_transferred': '转让宿舍长',
  'dorm.member_removed': '移除成员',
  'dorm.invite_ttl_changed': '调整邀请码有效期',
  'term.created': '新增学期',
  'term.updated': '更新学期',
  'term.deleted': '删除学期',
};

/** 接口 scope → 中文分组名（数组顺序即渲染顺序） */
const SCOPES = [
  ['auth', '认证'], ['me', '个人资料'], ['dorm', '宿舍'], ['term', '学期'], ['invite', '邀请码'],
  ['audit', '审计'], ['expense', '账单'], ['school', '学校名单'], ['admin', '管理'],
  ['realtime', '实时通道'],
];
const SCOPE_LABEL = SCOPES.reduce((acc, p) => { acc[p[0]] = p[1]; return acc; }, {});

/** 接口实现状态 → [圆点类名, 文案] */
const EP_STATUS = {
  real: ['dot-ok', '可用'], stub: ['', 'stub'], not_implemented: ['dot-bad', '未实现'],
};
const CURRENCY_SYMBOL = { CNY: '¥', USD: '$', HKD: 'HK$', EUR: '€', JPY: '¥' };

/* ── 02 工具 ───────────────────────────────────────────────────────── */

const $ = (sel, root) => (root || document).querySelector(sel);
const $$ = (sel, root) => Array.prototype.slice.call((root || document).querySelectorAll(sel));

/** HTML 转义：宿舍名 / 昵称 / 说明 / detail 等用户内容必须过一遍 */
function esc(value) {
  if (value === null || value === undefined) return '';
  return String(value).replace(/[&<>"']/g, (ch) => (
    { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch]
  ));
}

/** 内联 SVG 图标引用（精灵定义在 index.html） */
function icon(name, cls) {
  return `<svg class="icon${cls ? ' ' + cls : ''}" aria-hidden="true"><use href="#i-${name}"></use></svg>`;
}

const pad2 = (n) => (n < 10 ? '0' + n : String(n));

function fmtInt(n) {
  const v = Number(n);
  return isFinite(v) ? v.toLocaleString('zh-CN') : '—';
}

/** 整数分 → ¥1,234.56（按 currency 选符号） */
function money(minor, currency) {
  const code = String(currency || 'CNY').toUpperCase();
  const symbol = CURRENCY_SYMBOL[code] || code + ' ';
  const value = (Number(minor) || 0) / 100;
  return symbol + value.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

/** 字节 → 1.2 MB */
function fmtBytes(bytes) {
  const n = Number(bytes) || 0;
  if (n < 1024) return n + ' B';
  const units = ['KB', 'MB', 'GB', 'TB'];
  let value = n / 1024;
  let i = 0;
  while (value >= 1024 && i < units.length - 1) { value /= 1024; i += 1; }
  return value.toFixed(1) + ' ' + units[i];
}

/** 秒 → 1 天 2 小时 3 分 4 秒（服务端给了 uptime 字符串时优先用它） */
function fmtUptime(seconds) {
  const total = Math.max(0, Math.floor(Number(seconds) || 0));
  const d = Math.floor(total / 86400);
  const h = Math.floor((total % 86400) / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  let out = '';
  if (d > 0) out += d + ' 天 ';
  if (d > 0 || h > 0) out += h + ' 小时 ';
  if (d > 0 || h > 0 || m > 0) out += m + ' 分 ';
  return out + s + ' 秒';
}

function toDate(value) {
  if (!value) return null;
  const t = Date.parse(value);
  return isNaN(t) ? null : new Date(t);
}

const fmtDate = (v) => {
  const d = toDate(v);
  return d ? `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}` : String(v || '—');
};

const fmtDateTime = (v) => {
  const d = toDate(v);
  return d ? `${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}`
    : String(v || '—');
};

/** 2026-11-28 → 11-28（图表轴与 tooltip 用） */
function shortDate(value) {
  const m = String(value || '').match(/^(\d{4})-(\d{2})-(\d{2})$/);
  return m ? `${m[2]}-${m[3]}` : String(value || '');
}

/** 相对时间：刚刚 / N 分钟前 / N 小时前 / N 天前 / 具体日期 */
function relTime(value) {
  const d = toDate(value);
  if (!d) return String(value || '—');
  const diff = Date.now() - d.getTime();
  if (diff < 0) return '即将';
  const minutes = Math.floor(diff / 60000);
  if (minutes < 1) return '刚刚';
  if (minutes < 60) return minutes + ' 分钟前';
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return hours + ' 小时前';
  const days = Math.floor(hours / 24);
  return days < 30 ? days + ' 天前' : fmtDate(value);
}

/** 纯前端关键词过滤（大小写不敏感） */
function matchQuery(q, fields) {
  const needle = String(q || '').trim().toLowerCase();
  if (!needle) return true;
  return fields.some((v) => v !== null && v !== undefined && String(v).toLowerCase().includes(needle));
}

function firstChar(text) {
  const chars = Array.from(String(text || '').trim());
  return chars.length ? chars[0].toUpperCase() : '?';
}

/* ── 03 API 封装 ───────────────────────────────────────────────────── */

/** 统一错误：带 code / requestId / HTTP 状态，便于页面原样展示 */
class ApiError extends Error {
  constructor(message, opts) {
    super(message || '请求失败');
    this.name = 'ApiError';
    const o = opts || {};
    this.code = o.code === undefined ? null : o.code;
    this.requestId = o.requestId || '';
    this.status = o.status || 0;
  }
}

async function requestJson(path) {
  let res;
  try {
    res = await fetch(path, {
      headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store',
    });
  } catch (err) {
    throw new ApiError(`网络请求失败，无法连接服务端（${err && err.message ? err.message : '网络错误'}）`);
  }
  const text = await res.text();
  let body = null;
  if (text) { try { body = JSON.parse(text); } catch (e) { body = null; } }
  if (!body || typeof body !== 'object') {
    throw new ApiError(`响应不是合法的 JSON 信封（HTTP ${res.status}）`, { status: res.status });
  }
  return { res, body };
}

/** 主封装：/api/v1/** 返回 { code, message, data, requestId }，code==0 才算成功 */
async function api(path) {
  const { res, body } = await requestJson(path);
  const code = typeof body.code === 'number' ? body.code : -1;
  if (!res.ok || code !== 0) {
    throw new ApiError(body.message || `HTTP ${res.status}`, {
      code, requestId: body.requestId, status: res.status,
    });
  }
  return body.data;
}

/** 不抛错的原始调用：接口实验室要展示 401 错误信封（预期行为，不弹错误） */
async function apiRaw(path) {
  const started = performance.now();
  let res;
  try {
    res = await fetch(path, {
      headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store',
    });
  } catch (err) {
    return { status: 0, ok: false, elapsedMs: Math.round(performance.now() - started), text: '',
      networkError: err && err.message ? err.message : '网络错误' };
  }
  let text = '';
  try { text = await res.text(); } catch (e) { text = ''; }
  return { status: res.status, ok: res.ok, elapsedMs: Math.round(performance.now() - started), text, networkError: '' };
}

/** JSON 美化（解析失败就原样返回文本） */
const prettyJson = (text) => {
  if (!text) return '（空响应体）';
  try { return JSON.stringify(JSON.parse(text), null, 2); } catch (e) { return text; }
};

/* ── 04 Toast（右上角，3 秒自动消失） ─────────────────────────────── */

function toast(message, kind) {
  const stack = $('#toastStack');
  if (!stack) return;
  const type = kind || 'info';
  const glyph = type === 'error' ? 'alert' : type === 'success' ? 'check' : 'info';
  const el = document.createElement('div');
  el.className = 'toast toast-' + type;
  el.innerHTML = icon(glyph) + '<span class="toast-text">' + esc(message) + '</span>';
  stack.appendChild(el);
  while (stack.children.length > 3) stack.removeChild(stack.firstElementChild);
  window.setTimeout(() => {
    el.classList.add('is-out');
    window.setTimeout(() => el.remove(), 160);
  }, 3000);
}

/* ── 05 主题（浅色 / 深色 + localStorage） ────────────────────────── */

const currentTheme = () => (document.documentElement.getAttribute('data-theme') === 'dark' ? 'dark' : 'light');

/** 图标显示「点一下会切到的主题」：浅色显示月亮，深色显示太阳 */
function syncThemeIcon() {
  const use = $('#themeIcon use');
  if (!use) return;
  const target = currentTheme() === 'dark' ? 'sun' : 'moon';
  use.setAttribute('href', '#i-' + target);
  use.setAttributeNS('http://www.w3.org/1999/xlink', 'xlink:href', '#i-' + target);
  const btn = $('#btnTheme');
  if (btn) btn.setAttribute('title', target === 'sun' ? '切换到浅色' : '切换到深色');
}

function applyTheme(theme) {
  const next = theme === 'dark' ? 'dark' : 'light';
  document.documentElement.setAttribute('data-theme', next);
  try { localStorage.setItem(THEME_KEY, next); } catch (e) { /* 隐私模式下忽略 */ }
  syncThemeIcon();
}

/* ── 06 骨架屏 / 空态 / 错误态 ─────────────────────────────────────── */

function skeletonCards(count) {
  return `<div class="kpi-grid">${new Array(count).join('<div class="sk sk-card"></div>') +
    '<div class="sk sk-card"></div>'}</div>`;
}

function skeletonTable(cols, rows) {
  const cells = '<div class="sk sk-line"></div>'.repeat(cols + 1);
  const line = `<div class="sk-row">${cells}</div>`;
  return `<div class="card"><div class="sk-table">${line.repeat(rows || 8)}</div></div>`;
}

function emptyHtml(title, hint, iconName) {
  return `<div class="empty">${icon(iconName || 'inbox')}<p class="empty-title">${esc(title)}</p>` +
    (hint ? `<p class="empty-hint">${esc(hint)}</p>` : '') + '</div>';
}

function errorDetail(err) {
  if (err instanceof ApiError) {
    let out = err.message;
    if (err.code !== null) out += ' · code ' + err.code;
    if (err.requestId) out += ' · requestId ' + err.requestId;
    return out;
  }
  return err && err.message ? err.message : '未知错误';
}

/** 页面级错误态：标题 + 详情 + 重试（绝不白屏） */
function showError(view, err, retry) {
  view.innerHTML = `<section class="card"><div class="error-box">${icon('alert')}` +
    `<p class="error-title">加载失败</p>` +
    `<p class="error-hint">${esc(errorDetail(err))}</p>` +
    `<button class="btn btn-sm" type="button" data-retry>重试</button></div></section>`;
  const btn = view.querySelector('[data-retry]');
  if (btn) btn.addEventListener('click', retry);
  toast('加载失败：' + (err && err.message ? err.message : '未知错误'), 'error');
}

/** 页面内二次渲染（切筛选、展开接口等）的安全包装 */
function runPage(view, fn) {
  Promise.resolve().then(fn).catch((err) => showError(view, err, () => renderCurrent()));
}

/* ── 07 通用片段 ───────────────────────────────────────────────────── */

/** KPI / 统计卡：大数字 + 12px 说明；textValue=true 时数字降一档（文本型指标） */
function statCard(iconName, label, value, note, textValue) {
  return `<section class="card kpi"><div class="kpi-label">${icon(iconName)}<span>${esc(label)}</span></div>` +
    `<div class="kpi-value${textValue ? ' is-text' : ''}">${esc(value)}</div>` +
    `<div class="kpi-note">${note || ''}</div></section>`;
}

function infoRow(key, value, mono) {
  return `<div class="info-row"><span class="info-key">${esc(key)}</span>` +
    `<span class="info-val${mono ? ' mono' : ''}">${esc(value)}</span></div>`;
}

/** 数据表格：columns = [{ label, cls }] */
function tableHtml(columns, rows, rowHtml) {
  const head = columns.map((c) => `<th class="${c.cls || ''}">${esc(c.label)}</th>`).join('');
  return `<div class="table-wrap"><table class="data"><thead><tr>${head}</tr></thead>` +
    `<tbody>${rows.map(rowHtml).join('')}</tbody></table></div>`;
}

/** 列表页脚：已加载数量 + 游标「加载更多」 */
function listFoot(state, shown) {
  const total = typeof state.total === 'number' ? state.total : state.items.length;
  const more = state.next
    ? '<button class="btn btn-sm" type="button" data-more>加载更多</button>'
    : '<span>已全部加载</span>';
  return `<div class="table-foot"><span>显示 ${shown} / ${fmtInt(total)} 条</span>${more}</div>`;
}

/** 列表分页：首屏与「加载更多」共用一条路径（cursor 为空 = 首屏） */
async function loadList(cfg, view, token, append) {
  const state = cfg.state;
  if (append && !state.next) return;
  const data = await api(cfg.path(state, append ? state.next : null));
  if (token !== viewToken) return;
  const items = data.items || [];
  state.items = append ? state.items.concat(items) : items;
  state.next = data.nextCursor || null;
  state.total = typeof data.total === 'number' ? data.total : state.items.length;
  cfg.paint(view);
}

/** 绑定「加载更多」与邀请码「复制」 */
function wireList(view, onMore) {
  const more = view.querySelector('[data-more]');
  if (more && onMore) {
    more.addEventListener('click', () => { more.disabled = true; more.textContent = '加载中…'; onMore(); });
  }
  $$('[data-copy]', view).forEach((btn) => {
    btn.addEventListener('click', (ev) => {
      ev.preventDefault();
      ev.stopPropagation();
      copyText(btn.getAttribute('data-copy'));
    });
  });
}

/** 剪切板：优先 async API，失败退回 execCommand */
function copyText(text) {
  const value = String(text || '');
  if (!value) return;
  const done = () => toast('已复制：' + value, 'success');
  const fallback = () => {
    const area = document.createElement('textarea');
    area.value = value;
    area.setAttribute('readonly', 'readonly');
    area.style.position = 'fixed';
    area.style.top = '-1000px';
    area.style.opacity = '0';
    document.body.appendChild(area);
    area.select();
    let ok = false;
    try { ok = document.execCommand('copy'); } catch (e) { ok = false; }
    document.body.removeChild(area);
    if (ok) done(); else toast('复制失败，请手动选择文本', 'error');
  };
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(value).then(done).catch(fallback);
  } else {
    fallback();
  }
}

/** 头像：有 avatarUrl 用图片，加载失败回落首字母圆标 */
function avatarHtml(url, name) {
  const initial = esc(firstChar(name));
  return `<span class="avatar" data-initial="${initial}">` +
    (url ? `<img src="${esc(url)}" alt="" loading="lazy" data-avatar>` : initial) + '</span>';
}

function wireAvatars(view) {
  $$('img[data-avatar]', view).forEach((img) => {
    img.addEventListener('error', () => {
      const holder = img.parentElement;
      if (holder) holder.textContent = holder.getAttribute('data-initial') || '?';
    });
  });
}

function categoryPill(category) {
  const key = CATEGORY_LABELS[category] ? category : 'other';
  return `<span class="pill pill-cat-${key}">${esc(CATEGORY_LABELS[category] || '未分类')}</span>`;
}

/** 审计类型 → 时间线圆点色组 */
function auditTone(type) {
  const t = String(type || '');
  if (t.indexOf('term.') === 0) return 't-term';
  if (t === 'dorm.member_removed') return 't-member';
  if (t === 'dorm.invite_ttl_changed') return 't-invite';
  return 't-dorm';
}

const auditLabel = (type) => AUDIT_LABELS[type] || type || '未知操作';

/* ── 08 页面：概览 ─────────────────────────────────────────────────── */

let lastOverview = null;

/** 柱状图：纯 CSS，8px 圆角柱，hover 出 tooltip「11-28 · 3 笔 · ¥123.45」 */
function chartHtml(series, maxCount) {
  if (!series.length) return emptyHtml('暂无记账数据', '服务端还没有任何账单记录', 'expense');
  const bars = series.map((s) => {
    const count = Number(s.count) || 0;
    const pct = count === 0 ? 0 : Math.max(8, Math.round((count / maxCount) * 100));
    return `<div class="bar-col"><div class="chart-tip"><b>${esc(shortDate(s.date))}</b> · ${count} 笔 · ` +
      `<b>${esc(money(s.amountMinor, 'CNY'))}</b></div>` +
      `<div class="bar${count === 0 ? ' is-zero' : ''}" style="height:${pct}%"></div></div>`;
  }).join('');
  const mid = Math.floor((series.length - 1) / 2);
  const axis = series.map((s, i) => {
    const show = i === 0 || i === series.length - 1 || i === mid;
    return `<span>${show ? esc(shortDate(s.date)) : ''}</span>`;
  }).join('');
  return `<div class="chart">${bars}</div><div class="chart-axis">${axis}</div>`;
}

function overviewEventRow(e) {
  const target = e.targetName ? `${e.dormName || '—'} · ${e.targetName}` : (e.dormName || '—');
  return `<div class="plain-item"><span class="dot ${auditTone(e.type)}"></span>` +
    `<span class="plain-text" title="${esc(e.detail || '')}">` +
    `<span class="cell-strong">${esc(e.actorName || '未知用户')}</span> ${esc(auditLabel(e.type))} ` +
    `<span class="muted">${esc(target)}</span></span>` +
    `<span class="plain-time">${esc(relTime(e.createdAt))}</span></div>`;
}

async function renderOverview(view, token) {
  view.innerHTML = skeletonCards(4) + skeletonTable(4, 4);
  const d = await api(API + '/admin/overview');
  if (token !== viewToken) return;
  lastOverview = d;

  const counts = d.counts || {};
  const series = Array.isArray(d.series) ? d.series : [];
  const events = Array.isArray(d.recentEvents) ? d.recentEvents : [];
  const stores = Array.isArray(d.stores) ? d.stores : [];
  const sumMinor = series.reduce((a, s) => a + (Number(s.amountMinor) || 0), 0);
  const sumCount = series.reduce((a, s) => a + (Number(s.count) || 0), 0);
  const maxCount = Math.max(1, series.reduce((a, s) => Math.max(a, Number(s.count) || 0), 0));

  const storeCells = stores.map((s) => `<div class="store${s.exists ? '' : ' is-missing'}">` +
    `<span class="store-name" title="${esc(s.path)}">${esc(s.name)}</span>` +
    `<span class="store-size">${s.exists ? esc(fmtBytes(s.sizeBytes)) : '缺失'}</span></div>`).join('');

  view.innerHTML = `
    <section class="kpi-grid">
      ${statCard('user', '用户', fmtInt(counts.users), 'profiles.json · 已注册账号')}
      ${statCard('dorm', '宿舍', fmtInt(counts.dorms), 'dorms.json · 含历史宿舍')}
      ${statCard('expense', '账单', fmtInt(counts.expenses),
        `近 14 天 <span class="num">${esc(money(sumMinor, 'CNY'))}</span> · ${fmtInt(counts.commits)} 个版本`)}
      ${statCard('audit', '审计事件', fmtInt(counts.auditEvents), 'dorm_events.json · 只读留痕')}
    </section>

    <div class="grid-2">
      <section class="card">
        <div class="card-head"><span class="card-title">近 14 天记账</span>
          <span class="card-hint">${fmtInt(sumCount)} 笔 · ${esc(money(sumMinor, 'CNY'))}</span></div>
        <div class="chart-body">${chartHtml(series, maxCount)}</div>
      </section>

      <section class="card">
        <div class="card-head"><span class="card-title">最近审计</span>
          <a class="card-hint" href="#/audit">查看全部</a></div>
        ${events.length
          ? `<div class="list-plain">${events.slice(0, 8).map(overviewEventRow).join('')}</div>`
          : emptyHtml('还没有审计事件', '创建宿舍、改名、移除成员等操作都会记一条', 'inbox')}
      </section>
    </div>

    <section class="card">
      <div class="card-head"><span class="card-title">系统</span>
        <span class="card-hint">v${esc(d.version || '—')} · 启动于 ${esc(fmtDateTime(d.startedAt))}</span></div>
      <div class="info-list">
        ${infoRow('版本', 'v' + (d.version || '—'))}
        ${infoRow('运行时长', d.uptime || fmtUptime(d.uptimeSeconds))}
        ${infoRow('监听端口', `${d.host || '—'}:${d.port === undefined ? '—' : d.port}`)}
        ${infoRow('数据目录', d.dataDir || '—', true)}
      </div>
      <div class="store-grid">${storeCells}</div>
    </section>`;
}

/* ── 09 页面：宿舍 ─────────────────────────────────────────────────── */

const dormsState = { items: [], next: null, total: 0 };
const DORM_COLUMNS = [
  { label: '名称' }, { label: '邀请码' }, { label: '宿舍长' },
  { label: '成员数', cls: 'col-right' }, { label: '学期数', cls: 'col-right' }, { label: '创建时间' },
];

function dormRow(d) {
  const copy = d.inviteCode
    ? `<button class="copy-btn" type="button" data-copy="${esc(d.inviteCode)}" ` +
      `aria-label="复制邀请码" title="复制邀请码">${icon('copy')}</button>`
    : '';
  return `<tr>
      <td class="cell-strong">${esc(d.name || '—')}</td>
      <td><span class="copy-cell"><code class="mono">${esc(d.inviteCode || '—')}</code>${copy}</span></td>
      <td>${esc(d.leaderName || '—')}</td>
      <td class="col-num">${esc(d.memberCount === undefined ? '—' : d.memberCount)}</td>
      <td class="col-num">${esc(d.termsCount === undefined ? '—' : d.termsCount)}</td>
      <td class="nowrap dim">${esc(fmtDateTime(d.createdAt))}</td>
    </tr>`;
}

function paintDorms(view) {
  const rows = dormsState.items.filter((d) => matchQuery(searchQuery, [d.name, d.inviteCode, d.leaderName]));
  view.innerHTML = `<section class="card">
      <div class="card-head"><span class="card-title">宿舍列表</span>
        <span class="card-hint">${fmtInt(dormsState.total)} 个宿舍</span></div>
      ${rows.length
        ? tableHtml(DORM_COLUMNS, rows, dormRow)
        : emptyHtml(searchQuery ? '没有匹配的宿舍' : '还没有宿舍',
          searchQuery ? '换个关键词试试（名称 / 邀请码 / 宿舍长）' : '宿舍创建后会出现在这里', 'dorm')}
      ${listFoot(dormsState, rows.length)}
    </section>`;
  wireList(view, () => runPage(view, () => loadList(dormsList, view, viewToken, true)));
}

const dormsList = {
  state: dormsState,
  paint: (v) => paintDorms(v),
  path: (s, cursor) => `${API}/admin/dorms?limit=50${cursor ? '&cursor=' + encodeURIComponent(cursor) : ''}`,
};

async function renderDorms(view, token) {
  view.innerHTML = skeletonTable(6);
  await loadList(dormsList, view, token, false);
}

/* ── 10 页面：账单 ─────────────────────────────────────────────────── */

const expensesState = { items: [], next: null, total: 0, status: '' };
const EXPENSE_COLUMNS = [
  { label: '时间' }, { label: '宿舍' }, { label: '说明' }, { label: '类别' },
  { label: '金额', cls: 'col-right' }, { label: '状态' }, { label: '版本' },
];

function expenseRow(it) {
  const revoked = it.status === 'revoked';
  return `<tr${revoked ? ' class="is-revoked"' : ''}>
      <td class="nowrap mono">${esc(fmtDateTime(it.occurredAt || it.createdAt))}</td>
      <td class="cell-trunc" title="${esc(it.dormName || '')}">${esc(it.dormName || '—')}</td>
      <td class="cell-trunc" title="${esc(it.note || '')}">${it.note ? esc(it.note) : '<span class="dim">未填写</span>'}</td>
      <td>${categoryPill(it.category)}</td>
      <td class="col-num"><span class="amount">${esc(money(it.amountMinor, it.currency))}</span></td>
      <td><span class="status"><span class="dot ${revoked ? 'dot-bad' : 'dot-ok'}"></span>${revoked ? '已作废' : '正常'}</span></td>
      <td><span class="pill pill-ver">v${esc(it.version === undefined ? '—' : it.version)}</span></td>
    </tr>`;
}

function paintExpenses(view) {
  const rows = expensesState.items.filter((it) => matchQuery(searchQuery, [it.note, it.dormName, it.payerName]));
  const seg = [['', '全部'], ['active', '正常'], ['revoked', '已作废']].map((p) =>
    `<button type="button" data-status="${p[0]}" aria-pressed="${expensesState.status === p[0]}">${p[1]}</button>`
  ).join('');
  view.innerHTML = `<div class="tool-row">
      <div class="segmented" role="group" aria-label="账单状态筛选">${seg}</div>
      <span class="tool-count">共 ${fmtInt(expensesState.total)} 笔</span>
      <span class="spacer"></span>
      <span class="tool-count">已加载 ${expensesState.items.length} 条</span>
    </div>
    <section class="card">
      ${rows.length
        ? tableHtml(EXPENSE_COLUMNS, rows, expenseRow)
        : emptyHtml(searchQuery ? '没有匹配的账单' : '还没有账单',
          searchQuery ? '换个关键词试试（说明 / 宿舍 / 付款人）' : '客户端记一笔账后，这里会出现记录', 'expense')}
      ${listFoot(expensesState, rows.length)}
    </section>`;

  $$('[data-status]', view).forEach((btn) => btn.addEventListener('click', () => {
    const next = btn.getAttribute('data-status');
    if (next === expensesState.status) return;
    expensesState.status = next;
    expensesState.items = [];
    expensesState.next = null;
    expensesState.total = 0;
    runPage(view, () => renderExpenses(view, viewToken));
  }));
  wireList(view, () => runPage(view, () => loadList(expensesList, view, viewToken, true)));
}

const expensesList = {
  state: expensesState,
  paint: (v) => paintExpenses(v),
  path: (s, cursor) => `${API}/admin/expenses?limit=50` +
    (cursor ? '&cursor=' + encodeURIComponent(cursor) : '') +
    (s.status ? '&status=' + encodeURIComponent(s.status) : ''),
};

async function renderExpenses(view, token) {
  view.innerHTML = skeletonTable(7);
  await loadList(expensesList, view, token, false);
}

/* ── 11 页面：用户 ─────────────────────────────────────────────────── */

const usersState = { items: [], next: null, total: 0 };
const USER_COLUMNS = [{ label: '用户' }, { label: '邮箱' }, { label: '学校' }, { label: '所属宿舍' }];

function userRow(u) {
  const name = u.nickname || u.email || '未命名';
  return `<tr>
      <td><span class="avatar-cell">${avatarHtml(u.avatarUrl, name)}
        <span class="cell-strong cell-trunc">${esc(name)}</span></span></td>
      <td class="mono">${esc(u.email || '—')}</td>
      <td class="cell-trunc">${u.school ? esc(u.school) : '<span class="dim">—</span>'}</td>
      <td class="cell-trunc">${u.dormName ? esc(u.dormName) : '<span class="dim">未加入</span>'}</td>
    </tr>`;
}

function paintUsers(view) {
  const rows = usersState.items.filter((u) => matchQuery(searchQuery, [u.nickname, u.email, u.school, u.dormName]));
  view.innerHTML = `<section class="card">
      <div class="card-head"><span class="card-title">用户列表</span>
        <span class="card-hint">${fmtInt(usersState.total)} 个账号</span></div>
      ${rows.length
        ? tableHtml(USER_COLUMNS, rows, userRow)
        : emptyHtml(searchQuery ? '没有匹配的用户' : '还没有用户',
          searchQuery ? '换个关键词试试（昵称 / 邮箱 / 学校）' : '客户端注册后会出现在这里', 'user')}
      ${listFoot(usersState, rows.length)}
    </section>`;
  wireAvatars(view);
  wireList(view, () => runPage(view, () => loadList(usersList, view, viewToken, true)));
}

const usersList = {
  state: usersState,
  paint: (v) => paintUsers(v),
  path: (s, cursor) => `${API}/admin/users?limit=50${cursor ? '&cursor=' + encodeURIComponent(cursor) : ''}`,
};

async function renderUsers(view, token) {
  view.innerHTML = skeletonTable(4);
  await loadList(usersList, view, token, false);
}

/* ── 12 页面：审计日志 ─────────────────────────────────────────────── */

const auditState = { items: [], next: null, total: 0, type: '' };
const AUDIT_TYPES = Object.keys(AUDIT_LABELS);

function auditItem(e) {
  const target = e.targetName ? `${e.dormName || '—'} · ${e.targetName}` : (e.dormName || '—');
  return `<div class="tl-item">
      <span class="tl-dot ${auditTone(e.type)}"></span>
      <div class="tl-body">
        <div class="tl-line">
          <span class="tl-action">${esc(auditLabel(e.type))}</span>
          <span class="tl-who">${esc(e.actorName || '未知用户')}</span>
          <span class="tl-target">${esc(target)}</span>
        </div>
        ${e.detail ? `<div class="tl-detail">${esc(e.detail)}</div>` : ''}
        <div class="tl-meta"><span title="${esc(e.createdAt)}">${esc(relTime(e.createdAt))}</span>
          <span class="mono">${esc(e.type)}</span></div>
      </div>
    </div>`;
}

function paintAudit(view) {
  const options = ['<option value="">全部类型</option>'].concat(AUDIT_TYPES.map((t) =>
    `<option value="${esc(t)}"${auditState.type === t ? ' selected' : ''}>${esc(AUDIT_LABELS[t])} · ${esc(t)}</option>`
  )).join('');
  view.innerHTML = `<div class="tool-row">
      <div class="select"><select id="auditType" aria-label="按类型筛选">${options}</select>
        ${icon('chevron-down', 'select-caret')}</div>
      <span class="tool-count">共 ${fmtInt(auditState.total)} 条</span>
    </div>
    <section class="card">
      <div class="card-head"><span class="card-title">审计时间线</span>
        <span class="card-hint">倒序 · 已加载 ${auditState.items.length} 条</span></div>
      ${auditState.items.length
        ? `<div class="timeline">${auditState.items.map(auditItem).join('')}</div>`
        : emptyHtml('暂无审计事件', '创建宿舍 / 改名 / 移除成员 / 学期变更都会留下记录', 'audit')}
      ${listFoot(auditState, auditState.items.length)}
    </section>`;

  const select = $('#auditType', view);
  if (select) {
    select.addEventListener('change', () => {
      auditState.type = select.value;
      auditState.items = [];
      auditState.next = null;
      auditState.total = 0;
      runPage(view, () => renderAudit(view, viewToken));
    });
  }
  wireList(view, () => runPage(view, () => loadList(auditList, view, viewToken, true)));
}

const auditList = {
  state: auditState,
  paint: (v) => paintAudit(v),
  path: (s, cursor) => `${API}/admin/audit?limit=50` +
    (cursor ? '&cursor=' + encodeURIComponent(cursor) : '') +
    (s.type ? '&type=' + encodeURIComponent(s.type) : ''),
};

async function renderAudit(view, token) {
  view.innerHTML = skeletonTable(3, 6);
  await loadList(auditList, view, token, false);
}

/* ── 13 页面：接口实验室 ───────────────────────────────────────────── */

let endpointsCache = null;

const epStatusMeta = (status) => EP_STATUS[status] || EP_STATUS.not_implemented;

/** 列表类接口预览时补 limit=3，避免一次拉回整表 */
function previewPath(path) {
  if (path.indexOf('?') >= 0) return path;
  return /(dorms|users|expenses|audit)$/.test(path) ? path + '?limit=3' : path;
}

function epRowHtml(it) {
  const meta = epStatusMeta(it.status);
  const method = String(it.method || 'GET').toUpperCase();
  const hasParam = it.path.indexOf('{') >= 0;
  const clickable = method === 'GET' && !hasParam;
  const tag = clickable ? 'button' : 'div';
  const attrs = clickable
    ? ` type="button" data-ep-path="${esc(it.path)}"`
    : ` title="${hasParam ? '含路径参数，需手工构造请求' : method + ' 请求需要请求体，不在预览范围'}"`;
  return `<${tag} class="ep-row${clickable ? ' is-clickable' : ''}"${attrs}>` +
    `<span class="method method-${method.toLowerCase()}">${esc(method)}</span>` +
    `<span class="ep-path" title="${esc(it.path)}">${esc(it.path)}</span>` +
    `<span class="ep-state"><span class="dot ${meta[0]}"></span>${esc(meta[1])}</span></${tag}>`;
}

function scopeBlock(scope, items) {
  return `<section class="card scope-block">
      <div class="card-head"><span class="scope-name">${icon('endpoint')}<span>${esc(SCOPE_LABEL[scope] || scope)}</span></span>
        <span class="scope-count">${items.length} 条 · ${esc(scope)}</span></div>
      <div class="ep-list">${items.map(epRowHtml).join('')}</div>
    </section>`;
}

function paintEndpoints(view) {
  const items = endpointsCache || [];
  const groups = {};
  items.forEach((it) => {
    const scope = it.scope || 'other';
    (groups[scope] = groups[scope] || []).push(it);
  });
  const order = SCOPES.map((p) => p[0]);
  const keys = Object.keys(groups).sort((a, b) => {
    const ia = order.indexOf(a); const ib = order.indexOf(b);
    return (ia < 0 ? 99 : ia) - (ib < 0 ? 99 : ib);
  });

  view.innerHTML = `<div class="tool-row">
      <span class="tool-count">共 ${items.length} 条接口 · 点击 GET 行预览响应</span>
      <span class="spacer"></span>
      <div class="legend">
        <span class="status"><span class="dot dot-ok"></span>可用</span>
        <span class="status"><span class="dot"></span>stub</span>
        <span class="status"><span class="dot dot-bad"></span>未实现</span>
      </div>
    </div>
    ${keys.map((k) => scopeBlock(k, groups[k])).join('\n')}`;

  $$('.ep-row.is-clickable', view).forEach((row) => {
    row.addEventListener('click', () => runPage(view, () => toggleEndpoint(view, row)));
  });
}

/** 展开 / 收起某个 GET 接口的只读 JSON 预览（401 是预期结果，不弹错误） */
async function toggleEndpoint(view, row) {
  if (row.classList.contains('is-open')) {
    const open = row.nextElementSibling;
    if (open && open.classList.contains('ep-panel')) open.remove();
    row.classList.remove('is-open');
    return;
  }
  $$('.ep-panel', view).forEach((p) => p.remove());
  $$('.ep-row.is-open', view).forEach((r) => r.classList.remove('is-open'));

  row.classList.add('is-open');
  const requestPath = previewPath(row.getAttribute('data-ep-path') || '');
  const panel = document.createElement('div');
  panel.className = 'ep-panel';
  panel.innerHTML = `<div class="ep-panel-head"><span class="mono">GET ${esc(requestPath)}</span>` +
    `<span class="num" data-timing>请求中…</span></div><pre class="pre" data-json>（等待响应）</pre>`;
  row.insertAdjacentElement('afterend', panel);

  const res = await apiRaw(requestPath);
  const json = panel.querySelector('[data-json]');
  const timing = panel.querySelector('[data-timing]');
  if (!json || !timing) return;

  if (res.networkError) {
    json.textContent = '网络错误：' + res.networkError;
    timing.textContent = '失败';
    return;
  }
  let body = null;
  try { body = res.text ? JSON.parse(res.text) : null; } catch (e) { body = null; }
  const code = body && typeof body.code === 'number' ? body.code : null;
  json.textContent = prettyJson(res.text);
  timing.textContent = `HTTP ${res.status} · ${res.elapsedMs} ms`;

  let note = '';
  if (res.status === 401 || code === 1002) {
    note = '401 属于预期：该接口需要登录态，未登录时返回未授权错误信封。';
  } else if (code !== null && code !== 0) {
    note = `错误信封：code=${code}${body.message ? ' · ' + body.message : ''}` +
      `${body.requestId ? ' · requestId=' + body.requestId : ''}`;
  } else if (res.ok && code === 0) {
    note = '成功信封：code=0 · requestId=' + ((body && body.requestId) || '—');
  }
  if (note) {
    const p = document.createElement('p');
    p.className = 'pre-note';
    p.textContent = note;
    panel.appendChild(p);
  }
}

async function renderEndpoints(view, token) {
  view.innerHTML = skeletonTable(3);
  const data = await api(API + '/admin/endpoints');
  if (token !== viewToken) return;
  endpointsCache = data.items || [];
  paintEndpoints(view);
}

/* ── 14 页面：学校名单 ─────────────────────────────────────────────── */

async function renderSchools(view, token) {
  view.innerHTML = skeletonCards(3);
  const d = await api(API + '/schools/catalog');
  if (token !== viewToken) return;
  view.innerHTML = `
    <div class="grid-3">
      ${statCard('school', '中学', fmtInt(d.middleCount), 'schools_middle.json')}
      ${statCard('school', '高校', fmtInt(d.universityCount), 'universities.json')}
      ${statCard('doc', '名单版本', 'v' + esc(d.version), '客户端内置版本 1，仅做版本比对')}
    </div>
    <section class="card">
      <div class="card-head"><span class="card-title">说明</span>
        <span class="card-hint">快照 ${esc(fmtDateTime(d.updatedAt))}</span></div>
      <div class="card-pad">
        <p class="muted">名单随客户端打包，服务端只做版本比对。</p>
        <p class="card-hint mt2">数据来自 <code class="mono">app/src/main/assets</code>，服务端通过 classpath
          读取、不复制副本；客户端本地版本低于服务端时会重新下载名单并落盘。</p>
      </div>
    </section>`;
}

/* ── 15 页面：系统状态 ─────────────────────────────────────────────── */

async function probeHealth() {
  const started = performance.now();
  try {
    const data = await api(API + '/admin/overview');
    return { ok: true, ms: Math.round(performance.now() - started), data, message: '' };
  } catch (err) {
    return { ok: false, ms: Math.round(performance.now() - started), data: null, message: errorDetail(err) };
  }
}

function healthBoxHtml(probe) {
  const now = new Date();
  const time = `${pad2(now.getHours())}:${pad2(now.getMinutes())}:${pad2(now.getSeconds())}`;
  return `<div class="info-list is-flush">
      ${infoRow('状态', probe.ok ? '健康' : '不可用')}
      ${infoRow('响应耗时', probe.ms + ' ms')}
      ${infoRow('最近探测', time)}
      ${infoRow('探测接口', 'GET /api/v1/admin/overview', true)}
    </div>
    ${probe.ok ? '' : `<p class="error-hint ta-left">${esc(probe.message)}</p>`}`;
}

async function renderSystem(view, token) {
  view.innerHTML = skeletonCards(3) + skeletonTable(4, 4);
  const d = await api(API + '/admin/overview');
  if (token !== viewToken) return;
  const probe = await probeHealth();
  if (token !== viewToken) return;

  const stores = Array.isArray(d.stores) ? d.stores : [];
  const routes = Array.isArray(d.routes) ? d.routes : [];
  const methodCount = routes.reduce((acc, r) => {
    const m = String(r.method || '').toUpperCase();
    acc[m] = (acc[m] || 0) + 1;
    return acc;
  }, {});
  const methodLine = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE']
    .filter((m) => methodCount[m]).map((m) => `${m} ${methodCount[m]}`).join(' · ');

  const storeRows = stores.map((s) => `<tr${s.exists ? '' : ' class="is-revoked"'}>
      <td class="mono cell-strong">${esc(s.name)}</td>
      <td class="mono cell-trunc" title="${esc(s.path)}">${esc(s.path)}</td>
      <td class="col-num">${s.exists ? esc(fmtBytes(s.sizeBytes)) : '—'}</td>
      <td><span class="status"><span class="dot ${s.exists ? 'dot-ok' : 'dot-bad'}"></span>${s.exists ? '存在' : '缺失'}</span></td>
    </tr>`).join('');

  view.innerHTML = `
    <div class="grid-3">
      ${statCard('system', '运行时长', esc(d.uptime || fmtUptime(d.uptimeSeconds)), '启动于 ' + esc(fmtDateTime(d.startedAt)), true)}
      ${statCard('endpoint', '监听地址', `${d.host || '—'}:${d.port === undefined ? '—' : d.port}`, '默认仅监听 127.0.0.1', true)}
      ${statCard('audit', '路由总数', fmtInt(routes.length), esc(methodLine || '—'))}
    </div>

    <section class="card">
      <div class="card-head"><span class="card-title">存储文件</span>
        <span class="card-hint mono">${esc(d.dataDir || '—')}</span></div>
      ${stores.length
        ? `<div class="table-wrap"><table class="data"><thead><tr><th>文件</th><th>路径</th>
             <th class="col-right">大小</th><th>状态</th></tr></thead><tbody>${storeRows}</tbody></table></div>`
        : emptyHtml('没有存储文件信息', '服务端未返回 stores 字段', 'inbox')}
    </section>

    <section class="card">
      <div class="card-head"><span class="card-title">健康检查</span>
        <button class="btn btn-sm" type="button" data-probe>${icon('refresh')}重新探测</button></div>
      <div class="health-box" data-health>${healthBoxHtml(probe)}</div>
    </section>`;

  const btn = view.querySelector('[data-probe]');
  if (btn) {
    btn.addEventListener('click', () => {
      btn.disabled = true;
      btn.textContent = '探测中…';
      runPage(view, async () => {
        const next = await probeHealth();
        const box = view.querySelector('[data-health]');
        if (box) box.innerHTML = healthBoxHtml(next);
        btn.disabled = false;
        btn.innerHTML = icon('refresh') + '重新探测';
        toast(next.ok ? `服务健康 · ${next.ms} ms` : '服务不可用', next.ok ? 'success' : 'error');
      });
    });
  }
}

/* ── 16 路由与启动 ─────────────────────────────────────────────────── */

let viewToken = 0;
let searchQuery = '';

const PAGES = {
  overview: {
    title: '概览', subtitle: '服务端数据总线概况', search: false,
    skeleton: () => skeletonCards(4) + skeletonTable(4, 4), render: renderOverview,
  },
  dorms: {
    title: '宿舍', subtitle: '全部宿舍、邀请码与成员规模', search: true,
    skeleton: () => skeletonTable(6), render: renderDorms,
    filter: (q) => { searchQuery = q; paintDorms($('#view')); },
  },
  expenses: {
    title: '账单', subtitle: '最近账单记录、类别与作废状态', search: true,
    skeleton: () => skeletonTable(7), render: renderExpenses,
    filter: (q) => { searchQuery = q; paintExpenses($('#view')); },
  },
  users: {
    title: '用户', subtitle: '账号、邮箱、学校与所属宿舍', search: true,
    skeleton: () => skeletonTable(4), render: renderUsers,
    filter: (q) => { searchQuery = q; paintUsers($('#view')); },
  },
  audit: {
    title: '审计日志', subtitle: '宿舍管理操作的只读留痕，按时间倒序', search: false,
    skeleton: () => skeletonTable(3, 6), render: renderAudit,
  },
  endpoints: {
    title: '接口实验室', subtitle: '按模块分组的接口清单，GET 可直接预览', search: false,
    skeleton: () => skeletonTable(3), render: renderEndpoints,
  },
  schools: {
    title: '学校名单', subtitle: '中学与高校名单的版本信息', search: false,
    skeleton: () => skeletonCards(3), render: renderSchools,
  },
  system: {
    title: '系统状态', subtitle: '运行时长、监听地址、存储文件与健康检查', search: false,
    skeleton: () => skeletonCards(3) + skeletonTable(4, 4), render: renderSystem,
  },
};

function routeId() {
  const id = String(location.hash || '').replace(/^#\/?/, '').split('?')[0];
  return PAGES[id] ? id : 'overview';
}

/** 侧边栏健康点 + 品牌版本号（顺带作为一次存活探测） */
async function checkHealth(silent) {
  const el = $('#health');
  if (!el) return null;
  const text = el.querySelector('.health-text');
  try {
    const probe = await api(API + '/admin/overview');
    lastOverview = probe;
    el.classList.remove('is-bad');
    el.classList.add('is-ok');
    if (text) text.textContent = '服务正常';
    el.setAttribute('title', '服务正常 · 运行 ' + (probe.uptime || fmtUptime(probe.uptimeSeconds)));
    const ver = $('#brandVersion');
    if (ver && probe.version) ver.textContent = 'v' + probe.version;
    return probe;
  } catch (err) {
    el.classList.remove('is-ok');
    el.classList.add('is-bad');
    if (text) text.textContent = '无法连接';
    el.setAttribute('title', '服务不可用：' + errorDetail(err));
    if (!silent) toast('服务健康检查失败：' + errorDetail(err), 'error');
    return null;
  }
}

/** 渲染当前路由：标题、副标题、搜索框可见性、内容、错误态 */
async function renderCurrent() {
  const id = routeId();
  const page = PAGES[id];
  viewToken += 1;
  const token = viewToken;

  document.title = 'CoNest · ' + page.title;
  const titleEl = $('#pageTitle');
  const subEl = $('#pageSubtitle');
  if (titleEl) titleEl.textContent = page.title;
  if (subEl) subEl.textContent = page.subtitle;
  $$('.nav-item').forEach((a) => {
    if (a.getAttribute('data-route') === id) a.setAttribute('aria-current', 'page');
    else a.removeAttribute('aria-current');
  });

  searchQuery = '';
  const searchWrap = $('#searchWrap');
  const searchInput = $('#searchInput');
  const searchClear = $('#searchClear');
  if (searchWrap) searchWrap.hidden = !page.search;
  if (searchInput) searchInput.value = '';
  if (searchClear) searchClear.hidden = true;

  const view = $('#view');
  view.innerHTML = page.skeleton ? page.skeleton() : '';
  /* 每次切页重放 150ms 淡入 + 2px 上移 */
  view.classList.remove('page-enter');
  void view.offsetWidth;
  view.classList.add('page-enter');
  window.scrollTo({ top: 0 });

  try {
    await page.render(view, token);
  } catch (err) {
    if (token !== viewToken) return;
    showError(view, err, () => renderCurrent());
  }
  /* 概览/系统自己已经取过 overview，就不再重复探测 */
  if (token === viewToken && id !== 'overview' && id !== 'system') checkHealth(true);
}

function bindSearch() {
  const input = $('#searchInput');
  const clear = $('#searchClear');
  if (!input) return;
  const apply = (value) => {
    input.value = value;
    if (clear) clear.hidden = !value;
    const page = PAGES[routeId()];
    if (page && typeof page.filter === 'function') page.filter(value);
  };
  input.addEventListener('input', () => {
    if (clear) clear.hidden = !input.value;
    const page = PAGES[routeId()];
    if (page && typeof page.filter === 'function') page.filter(input.value);
  });
  input.addEventListener('keydown', (ev) => { if (ev.key === 'Escape') apply(''); });
  if (clear) {
    clear.addEventListener('click', () => {
      apply('');
      input.focus();
    });
  }
}

function bindChrome() {
  const refresh = $('#btnRefresh');
  if (refresh) {
    refresh.addEventListener('click', () => {
      refresh.classList.remove('spinning');
      void refresh.offsetWidth; /* 强制重排，让 600ms 旋转能重复播放 */
      refresh.classList.add('spinning');
      refresh.disabled = true;
      renderCurrent().then(() => window.setTimeout(() => { refresh.disabled = false; }, 600));
    });
    refresh.addEventListener('animationend', () => refresh.classList.remove('spinning'));
  }

  const themeBtn = $('#btnTheme');
  if (themeBtn) {
    themeBtn.addEventListener('click', () => {
      applyTheme(currentTheme() === 'dark' ? 'light' : 'dark');
      toast(currentTheme() === 'dark' ? '已切换到深色' : '已切换到浅色', 'info');
    });
  }

  window.addEventListener('hashchange', () => renderCurrent());

  /* 系统主题变化时，若用户没手动选过就跟随系统 */
  if (window.matchMedia) {
    const mq = window.matchMedia('(prefers-color-scheme: dark)');
    const onChange = (ev) => {
      let saved = null;
      try { saved = localStorage.getItem(THEME_KEY); } catch (e) { saved = null; }
      if (saved === 'light' || saved === 'dark') return;
      applyTheme(ev.matches ? 'dark' : 'light');
    };
    if (mq.addEventListener) mq.addEventListener('change', onChange);
    else if (mq.addListener) mq.addListener(onChange);
  }
}

function init() {
  syncThemeIcon();
  bindChrome();
  bindSearch();
  if (!location.hash) location.hash = '#/overview';
  else renderCurrent();
  checkHealth(true);
}

if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
else init();
