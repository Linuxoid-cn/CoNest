/* ════════════════════════════════════════════════════════════════════════
   CoNest 管理后台 · 运营扩展页（P12）
   依赖 app.js（同源经典脚本，共享其全局工具：esc / icon / api / toast / PAGES …）
   新增三个页面：
     #/mail     邮箱系统：SMTP 配置、模板编辑（占位符）、验证码与核对日志大框
     #/members  宿舍与用户：按宿舍分组管理用户（建宿舍 / 改名 / 拉人 / 禁用 / 重置密码）
     #/ledger   账单审计：按宿舍分组看账单与 commits，可改账、重写历史、打「改过」标签
   ════════════════════════════════════════════════════════════════════════ */

'use strict';

(function () {
  /* ── 00 基础工具（复用 app.js，补齐写请求 / 弹层 / 表单） ───────────── */

  const $x = (sel, root) => (root || document).querySelector(sel);
  const $$x = (sel, root) => Array.prototype.slice.call((root || document).querySelectorAll(sel));

  /** 写请求：/api/v1/** 统一信封，code !== 0 抛 ApiError（与 app.js 的 api() 一致） */
  async function apiSend(method, path, body) {
    let res;
    try {
      res = await fetch(path, {
        method: method,
        headers: Object.assign(
          { Accept: 'application/json' },
          body === undefined ? {} : { 'Content-Type': 'application/json' },
        ),
        credentials: 'same-origin',
        cache: 'no-store',
        body: body === undefined ? undefined : JSON.stringify(body),
      });
    } catch (err) {
      throw new ApiError('网络请求失败：' + (err && err.message ? err.message : '网络错误'));
    }
    const text = await res.text();
    let env = null;
    try { env = text ? JSON.parse(text) : null; } catch (e) { env = null; }
    if (!res.ok || !env || env.code !== 0) {
      throw new ApiError((env && env.message) || ('HTTP ' + res.status), {
        code: env ? env.code : null,
        requestId: env ? env.requestId : '',
        status: res.status,
      });
    }
    return env.data;
  }

  const moneyInput = (minor) => (Number(minor || 0) / 100).toFixed(2);

  function toLocalInput(iso) {
    const d = toDate(iso);
    if (!d) return '';
    return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate()) +
      'T' + pad2(d.getHours()) + ':' + pad2(d.getMinutes());
  }

  function fromLocalInput(value) {
    if (!value) return '';
    const d = new Date(value);
    return isNaN(d.getTime()) ? '' : d.toISOString();
  }

  const shortHash = (hash) => String(hash || '').replace('sha256:', '').slice(0, 12) || '—';

  /** 弹层：返回 { root, close }；Esc / 点遮罩 / 关闭按钮都能关 */
  function openModal(opts) {
    const o = opts || {};
    const backdrop = document.createElement('div');
    backdrop.className = 'modal-backdrop';
    backdrop.innerHTML =
      '<div class="modal' + (o.wide ? ' is-wide' : '') + (o.narrow ? ' is-narrow' : '') +
      '" role="dialog" aria-modal="true">' +
        '<div class="modal-head"><div class="modal-head-text">' +
          '<div class="modal-title">' + esc(o.title || '') + '</div>' +
          (o.subtitle ? '<div class="modal-sub">' + esc(o.subtitle) + '</div>' : '') +
        '</div><button class="modal-close" type="button" aria-label="关闭">' + icon('x') + '</button></div>' +
        '<div class="modal-body">' + (o.body || '') + '</div>' +
        (o.footer ? '<div class="modal-foot">' + o.footer + '</div>' : '') +
      '</div>';
    document.body.appendChild(backdrop);

    const onKey = (ev) => { if (ev.key === 'Escape') close(); };
    const close = () => {
      document.removeEventListener('keydown', onKey);
      backdrop.remove();
    };
    document.addEventListener('keydown', onKey);
    backdrop.addEventListener('click', (ev) => { if (ev.target === backdrop) close(); });
    $x('.modal-close', backdrop).addEventListener('click', close);
    if (o.onMount) o.onMount(backdrop, close);
    return { root: backdrop, close: close };
  }

  /** 确认框（删除/归档/禁用这类不可逆动作先问一句） */
  function confirmAction(opts) {
    const o = opts || {};
    return new Promise((resolve) => {
      const m = openModal({
        title: o.title || '确认操作',
        narrow: true,
        body: '<p class="modal-msg">' + (o.message || '') + '</p>',
        footer: '<span class="spacer"></span>' +
          '<button class="btn btn-sm" type="button" data-no>取消</button>' +
          '<button class="btn btn-sm ' + (o.danger ? 'btn-danger' : 'btn-primary') + '" type="button" data-yes>' +
          esc(o.confirmText || '确认') + '</button>',
      });
      $x('[data-no]', m.root).addEventListener('click', () => { m.close(); resolve(false); });
      $x('[data-yes]', m.root).addEventListener('click', () => { m.close(); resolve(true); });
    });
  }

  /** 输入控件小工厂（统一 label + hint + 校验态） */
  function field(label, inputHtml, hint) {
    return '<label class="field"><span class="field-label">' + esc(label) + '</span>' +
      inputHtml + (hint ? '<span class="field-hint">' + esc(hint) + '</span>' : '') + '</label>';
  }

  function textInput(name, value, opts) {
    const o = opts || {};
    return '<input class="input' + (o.mono ? ' mono' : '') + '" type="' + (o.type || 'text') +
      '" name="' + esc(name) + '" value="' + esc(value == null ? '' : value) + '"' +
      (o.placeholder ? ' placeholder="' + esc(o.placeholder) + '"' : '') +
      (o.step ? ' step="' + esc(o.step) + '"' : '') +
      (o.min !== undefined ? ' min="' + esc(o.min) + '"' : '') +
      (o.max !== undefined ? ' max="' + esc(o.max) + '"' : '') +
      (o.readonly ? ' readonly' : '') + '>';
  }

  function checkRow(name, title, hint, checked) {
    return '<div class="switch-row"><span class="switch-text">' +
      '<span class="switch-title">' + esc(title) + '</span>' +
      (hint ? '<span class="switch-hint">' + esc(hint) + '</span>' : '') +
      '</span><input class="check" type="checkbox" name="' + esc(name) + '"' + (checked ? ' checked' : '') + '></div>';
  }

  function formValue(root, name) {
    const el = $x('[name="' + name + '"]', root);
    if (!el) return undefined;
    if (el.type === 'checkbox') return el.checked;
    return el.value;
  }

  /**
   * 写操作的统一包装：失败只弹 toast，**不把整页替换成错误卡**。
   *
   * （app.js 的 runPage 是给「页面渲染」用的：它失败时会把 #view 换成重试卡片，
   * 用在保存 / 改账这类动作上会连表单一起冲掉，所以这里单独一个 act。）
   */
  function act(fn) {
    Promise.resolve().then(fn).catch((err) => toast(errorDetail(err), 'error'));
  }

  function busy(btn, on, text) {
    if (!btn) return;
    if (on) {
      btn.dataset.label = btn.innerHTML;
      btn.disabled = true;
      btn.innerHTML = text || '处理中…';
    } else {
      btn.disabled = false;
      if (btn.dataset.label) btn.innerHTML = btn.dataset.label;
    }
  }

  /* ══════════════════════════════════════════════════════════════════════
     01 页面：邮箱系统
     ══════════════════════════════════════════════════════════════════════ */

  const mailState = {
    data: null,
    logs: [],
    logNext: null,
    logTotal: 0,
    codes: [],
    kinds: [],
    kind: '',
    email: '',
    q: '',
    includeInactive: false,
    timer: null,
  };

  const SECURITY_LABELS = { ssl: 'SSL / 隐式 TLS（465）', starttls: 'STARTTLS（587）', plain: '不加密（25）' };
  const KIND_LABELS = {
    'code.issued': '生成验证码',
    'code.verified': '核对通过',
    'code.rejected': '核对失败',
    'code.expired': '已过期',
    'code.locked': '已锁定',
    'code.invalidated': '已作废',
    'mail.sent': '已投递',
    'mail.failed': '投递失败',
    'mail.test': '测试发送',
    'config.updated': '配置更新',
    'template.updated': '模板更新',
  };
  const KIND_TONE = {
    'code.issued': 'tag-accent',
    'code.verified': 'tag-ok',
    'code.rejected': 'tag-warn',
    'code.expired': 'tag-warn',
    'code.locked': 'tag-bad',
    'code.invalidated': 'tag',
    'mail.sent': 'tag-ok',
    'mail.failed': 'tag-bad',
    'mail.test': 'tag',
    'config.updated': 'tag-warn',
    'template.updated': 'tag-warn',
  };

  const CODE_STATUS_LABELS = {
    active: ['tag-ok', '可用'],
    used: ['tag', '已使用'],
    expired: ['tag-warn', '已过期'],
    locked: ['tag-bad', '已锁定'],
    invalidated: ['tag-warn', '已作废'],
  };

  function mailConfigHtml(cfg) {
    const warnings = (cfg.warnings || []).length
      ? '<div class="inline-note">' + icon('alert') + '<div><b>配置提醒</b><ul>' +
        cfg.warnings.map((w) => '<li>' + esc(w) + '</li>').join('') + '</ul></div></div>'
      : '';

    const securityOptions = Object.keys(SECURITY_LABELS).map((key) =>
      '<option value="' + key + '"' + (cfg.security === key ? ' selected' : '') + '>' +
      esc(SECURITY_LABELS[key]) + '</option>').join('');

    return warnings +
      '<div class="form-grid is-3">' +
        field('SMTP 主机', textInput('host', cfg.host, { placeholder: 'smtp.example.com' })) +
        field('端口', textInput('port', cfg.port, { type: 'number', min: 1, max: 65535 })) +
        field('加密方式', '<div class="select"><select name="security">' + securityOptions +
          '</select>' + icon('chevron-down', 'select-caret') + '</div>') +
        field('发件邮箱', textInput('fromAddress', cfg.fromAddress, { placeholder: 'no-reply@example.com' })) +
        field('发件人名称', textInput('fromName', cfg.fromName, { placeholder: 'CoNest' })) +
        field('Reply-To（可选）', textInput('replyTo', cfg.replyTo)) +
        field('SMTP 用户名', textInput('username', cfg.username)) +
        field('SMTP 密码', textInput('password', '', {
          type: 'password',
          placeholder: cfg.passwordSet ? '已设置 · 留空表示不修改' : '未设置',
        }), '只存在本机 server/data/mail.json') +
        field('验证码位数', textInput('codeLength', cfg.codeLength, { type: 'number', min: 4, max: 8 })) +
        field('有效期（秒）', textInput('codeTtlSeconds', cfg.codeTtlSeconds, { type: 'number', min: 60, max: 3600 })) +
        field('冷却（秒）', textInput('cooldownSeconds', cfg.cooldownSeconds, { type: 'number', min: 0, max: 3600 })) +
        field('单邮箱 24h 上限', textInput('dailyLimitPerEmail', cfg.dailyLimitPerEmail, { type: 'number', min: 1 })) +
        field('最大尝试次数', textInput('maxAttempts', cfg.maxAttempts, { type: 'number', min: 1, max: 20 })) +
      '</div>' +
      '<div class="mt3">' +
        checkRow('enabled', '真实发送（SMTP）', '关 = 捕获模式：验证码只写日志，不发信', cfg.enabled) +
        checkRow('testMode', '测试模式：统一改投测试邮箱', '所有验证码邮件实际投递到下面的地址', cfg.testMode) +
        checkRow('acceptUniversalCode', '接受万能码 123456', '仅本地联调，打开后任何人都能通过邮箱校验', cfg.acceptUniversalCode) +
        checkRow('exposeCodeInResponse', '接口回带验证码（devCode）', '上公网前请关闭', cfg.exposeCodeInResponse) +
      '</div>' +
      '<div class="form-grid mt3">' +
        field('测试收件人', textInput('testTarget', cfg.testTarget, { placeholder: 'me@example.com' }),
          '测试模式打开时，所有验证码邮件都发到这里') +
        field('当前模式', '<div class="tag-row" style="padding-top:6px">' +
          '<span class="tag ' + (cfg.mode === 'smtp' ? 'tag-ok' : 'tag-warn') + '">' +
          (cfg.mode === 'smtp' ? 'SMTP 真实发送' : '捕获模式') + '</span>' +
          (cfg.smtpReady ? '<span class="tag tag-ok">SMTP 就绪</span>' : '<span class="tag">SMTP 未就绪</span>') +
          (cfg.passwordSet ? '<span class="tag">密码已存</span>' : '') +
          '</div>') +
      '</div>' +
      '<div class="form-actions"><span class="card-hint">最后更新：' + esc(fmtDateTime(cfg.updatedAt)) + '</span>' +
        '<span class="spacer"></span>' +
        '<button class="btn btn-sm" type="button" data-mail-test>' + icon('send') + '测试发送</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-mail-save>' + icon('save') + '保存配置</button>' +
      '</div>';
  }

  function mailTemplateHtml(tpl) {
    const chips = (tpl.placeholders || []).map((p) =>
      '<button class="chip" type="button" data-chip="' + esc(p.key) + '" title="' + esc(p.desc) + '">' +
      '{{' + esc(p.key) + '}}</button>').join('');
    const unknown = (tpl.unknownPlaceholders || []).length
      ? '<div class="inline-note">' + icon('alert') + '<div>模板里有未识别的占位符：' +
        esc(tpl.unknownPlaceholders.join('、')) + '（发送时会原样保留）</div></div>'
      : '';
    return unknown +
      '<div class="grid-2-1">' +
        '<div class="stack">' +
          field('邮件标题', textInput('tplSubject', tpl.subject, { placeholder: '【CoNest】验证码 {{code}}' })) +
          field('纯文本正文', '<textarea class="textarea" name="tplText" rows="5">' + esc(tpl.text) + '</textarea>',
            '点下面的占位符插入到光标处；{{code}} 是 6 位验证码的位置') +
          '<div class="chips">' + chips + '</div>' +
          field('HTML 正文（可选）',
            '<textarea class="textarea is-tall mono" name="tplHtml" rows="9">' + esc(tpl.html) + '</textarea>') +
          '<div class="form-actions"><span class="card-hint">最后更新：' + esc(fmtDateTime(tpl.updatedAt)) + '</span>' +
            '<span class="spacer"></span>' +
            '<button class="btn btn-sm" type="button" data-tpl-preview>' + icon('doc') + '预览</button>' +
            '<button class="btn btn-sm btn-primary" type="button" data-tpl-save>' + icon('save') + '保存模板</button>' +
          '</div>' +
        '</div>' +
        '<div>' +
          '<div class="field-label" style="margin-bottom:6px">预览（示例数据）</div>' +
          '<div class="preview-frame" data-preview>' +
            '<div class="preview-subject" data-preview-subject>点「预览」查看渲染结果</div>' +
            '<div data-preview-text class="dim">—</div>' +
          '</div>' +
        '</div>' +
      '</div>';
  }

  function mailCodesHtml() {
    if (!mailState.codes.length) {
      return emptyHtml('暂无验证码', '用户获取验证码或你手动签发后会出现在这里', 'key');
    }
    const head = '<tr><th>验证码</th><th>邮箱</th><th>用途</th><th>状态</th><th>有效期至</th>' +
      '<th class="col-right">尝试</th><th>渠道</th><th></th></tr>';
    const rows = mailState.codes.map((c) => {
      const meta = CODE_STATUS_LABELS[c.status] || ['tag', c.status];
      return '<tr>' +
        '<td><span class="copy-cell"><code class="mono" style="font-size:15px;letter-spacing:2px">' + esc(c.code) + '</code>' +
          '<button class="copy-btn" type="button" data-copy="' + esc(c.code) + '" title="复制">' + icon('copy') + '</button></span></td>' +
        '<td class="cell-trunc mono" title="' + esc(c.deliveredTo || c.email) + '">' + esc(c.email) + '</td>' +
        '<td><span class="tag">' + esc(c.purpose) + '</span></td>' +
        '<td><span class="tag ' + meta[0] + '">' + esc(meta[1]) + '</span></td>' +
        '<td class="nowrap dim">' + esc(fmtDateTime(c.expiresAt)) + '</td>' +
        '<td class="col-num">' + esc(c.attempts) + ' / ' + esc(c.maxAttempts) + '</td>' +
        '<td><span class="tag tag-mono">' + esc(c.channel || '—') + '</span></td>' +
        '<td class="col-right">' +
          (c.status === 'active'
            ? '<button class="btn btn-sm btn-icon btn-danger" type="button" data-kill="' + esc(c.id) + '" title="作废">' +
              icon('ban') + '</button>'
            : '') +
        '</td></tr>';
    }).join('');
    return '<div class="table-wrap"><table class="data"><thead>' + head + '</thead><tbody>' + rows + '</tbody></table></div>';
  }

  function consoleLine(log) {
    const kind = KIND_LABELS[log.kind] || log.kind;
    const tone = KIND_TONE[log.kind] || 'tag';
    const mail = log.email
      ? '<span class="console-mail">' + esc(log.email) +
        (log.deliveredTo && log.deliveredTo !== log.email ? ' → ' + esc(log.deliveredTo) : '') + '</span>'
      : '';
    const code = log.code
      ? '<span class="console-code" data-copy="' + esc(log.code) + '" title="点击复制验证码">' + esc(log.code) + '</span>'
      : '<span class="dim">—</span>';
    return '<div class="console-line' + (log.level === 'error' ? ' is-error' : '') + '">' +
      '<span class="console-time" title="' + esc(log.at) + '">' + esc(fmtDateTime(log.at)) + '</span>' +
      '<span class="console-kind"><span class="tag ' + tone + '">' + esc(kind) + '</span></span>' +
      code +
      '<span class="console-body">' + mail +
        '<span class="console-msg">' + esc(log.message || '') + '</span>' +
        (log.attempt ? '<span class="tag tag-mono">第 ' + esc(log.attempt) + ' 次</span>' : '') +
        (log.durationMs ? '<span class="tag tag-mono">' + esc(log.durationMs) + 'ms</span>' : '') +
        (log.requestId ? '<span class="tag tag-mono" title="requestId">' + esc(log.requestId) + '</span>' : '') +
      '</span></div>';
  }

  function consoleHtml() {
    if (!mailState.logs.length) {
      return '<div class="console"><div class="empty" style="margin:auto">' + icon('inbox') +
        '<p class="empty-title">还没有邮件日志</p>' +
        '<p class="empty-hint">在客户端点「获取验证码」，或点上面的「测试发送」</p></div></div>';
    }
    return '<div class="console" data-console>' + mailState.logs.map(consoleLine).join('') + '</div>';
  }

  function kindOptions() {
    const items = [['', '全部事件']].concat(
      (mailState.kinds.length ? mailState.kinds : Object.keys(KIND_LABELS)).map((k) => [k, (KIND_LABELS[k] || k) + ' · ' + k]),
    );
    return items.map((p) => '<option value="' + esc(p[0]) + '"' + (mailState.kind === p[0] ? ' selected' : '') + '>' +
      esc(p[1]) + '</option>').join('');
  }

  function paintMail(view) {
    const d = mailState.data;
    const cfg = d.config || {};
    const stats = d.stats || {};
    const tpl = d.template || {};

    view.innerHTML =
      '<div class="kpi-grid">' +
        statCard('key', '在途验证码', fmtInt(stats.activeCodes), '过期 / 已用 / 锁定都不算') +
        statCard('mail', '今日签发 / 投递', fmtInt(stats.issuedToday) + ' / ' + fmtInt(stats.sentToday),
          '失败 ' + fmtInt(stats.failedToday) + ' 次 · 渠道 ' + (cfg.mode === 'smtp' ? 'SMTP' : '捕获')) +
        statCard('check', '今日核对通过', fmtInt(stats.verifiedToday), '失败 ' + fmtInt(stats.rejectedToday) + ' 次') +
        statCard('doc', '日志总量', fmtInt(stats.logCount), '只保留最近 ' + fmtInt(3000) + ' 条', true) +
      '</div>' +

      '<section class="card"><div class="card-head"><span class="card-title">SMTP 与验证码策略</span>' +
        '<span class="card-hint">修改发送邮箱 / 目标邮箱 / 限流规则</span></div>' +
        '<div class="card-pad" data-mail-config>' + mailConfigHtml(cfg) + '</div></section>' +

      '<section class="card"><div class="card-head"><span class="card-title">邮件模板</span>' +
        '<span class="card-hint">用占位符表示验证码位置，保存后立即生效</span></div>' +
        '<div class="card-pad" data-mail-template>' + mailTemplateHtml(tpl) + '</div></section>' +

      '<section class="card"><div class="card-head"><span class="card-title">在途验证码</span>' +
        '<span class="card-hint">' + fmtInt(mailState.codes.length) + ' 条 · 管理员可手动作废</span></div>' +
        '<div data-mail-codes>' + mailCodesHtml() + '</div></section>' +

      '<section class="card"><div class="card-head"><span class="card-title">验证码生成与核对日志</span>' +
        '<span class="card-hint">最近 ' + fmtInt(mailState.logTotal) + ' 条 · 每 5 秒自动刷新</span>' +
        '<label class="card-hint" style="display:flex;gap:6px;align-items:center;margin-left:auto">' +
          '<input class="check" type="checkbox" data-auto' + (mailState.auto ? ' checked' : '') + '>自动刷新</label>' +
        '</div>' +
        '<div class="tool-row" style="padding:var(--s3) var(--s4)">' +
          '<div class="select"><select data-log-kind aria-label="事件类型">' + kindOptions() + '</select>' +
            icon('chevron-down', 'select-caret') + '</div>' +
          '<input class="input is-short" style="width:200px" data-log-email placeholder="按邮箱过滤" value="' + esc(mailState.email) + '">' +
          '<input class="input is-short" style="width:200px" data-log-q placeholder="关键词 / 验证码 / requestId" value="' + esc(mailState.q) + '">' +
          '<button class="btn btn-sm" type="button" data-log-apply>筛选</button>' +
          '<span class="spacer"></span>' +
          '<button class="btn btn-sm" type="button" data-mail-issue>' + icon('key') + '手动签发</button>' +
          '<button class="btn btn-sm btn-danger" type="button" data-log-clear>' + icon('ban') + '清空日志</button>' +
        '</div>' +
        '<div data-log-box>' + consoleHtml() + '</div>' +
      '</section>';

    wireMail(view);
  }

  /**
   * 事件委托：邮箱页会局部替换配置 / 模板 / 验证码 / 日志四块 DOM，
   * 直接给按钮绑监听会在每次替换后重复绑定（保存一次触发两次），
   * 所以整个页面只装一次委托，处理时再按 data-* 找当前节点。
   */
  function wireMail(view) {
    if (view.dataset.mailWired === '1') return;
    view.dataset.mailWired = '1';

    view.addEventListener('change', (ev) => {
      if (ev.target.matches('[data-auto]')) mailState.auto = ev.target.checked;
    });

    view.addEventListener('click', (ev) => {
      const target = ev.target;

      // ---- 模板占位符：插入到光标处
      const chip = target.closest('[data-chip]');
      if (chip) {
        const root = $x('[data-mail-template]', view);
        const area = root && $x('[name="tplText"]', root);
        if (!area) return;
        const token = '{{' + chip.getAttribute('data-chip') + '}}';
        const start = area.selectionStart || 0;
        const end = area.selectionEnd || 0;
        area.value = area.value.slice(0, start) + token + area.value.slice(end);
        area.focus();
        area.selectionStart = area.selectionEnd = start + token.length;
        return;
      }

      // ---- 保存配置
      const save = target.closest('[data-mail-save]');
      if (save) {
        const root = $x('[data-mail-config]', view);
        const body = {
          enabled: formValue(root, 'enabled'),
          host: formValue(root, 'host'),
          port: Number(formValue(root, 'port')) || 465,
          security: formValue(root, 'security'),
          username: formValue(root, 'username'),
          fromAddress: formValue(root, 'fromAddress'),
          fromName: formValue(root, 'fromName'),
          replyTo: formValue(root, 'replyTo'),
          testMode: formValue(root, 'testMode'),
          testTarget: formValue(root, 'testTarget'),
          codeLength: Number(formValue(root, 'codeLength')) || 6,
          codeTtlSeconds: Number(formValue(root, 'codeTtlSeconds')) || 600,
          cooldownSeconds: Number(formValue(root, 'cooldownSeconds')) || 60,
          dailyLimitPerEmail: Number(formValue(root, 'dailyLimitPerEmail')) || 10,
          maxAttempts: Number(formValue(root, 'maxAttempts')) || 5,
          acceptUniversalCode: formValue(root, 'acceptUniversalCode'),
          exposeCodeInResponse: formValue(root, 'exposeCodeInResponse'),
        };
        const password = formValue(root, 'password');
        if (password) body.password = password;
        busy(save, true, '保存中…');
        act(async () => {
          try {
            const cfg = await apiSend('PUT', API + '/admin/mail/config', body);
            mailState.data.config = cfg;
            const box = $x('[data-mail-config]', view);
            if (box) box.innerHTML = mailConfigHtml(cfg);
            toast('邮件配置已保存', 'success');
          } catch (err) {
            toast(errorDetail(err), 'error');
          }
          busy(save, false);
        });
        return;
      }

      // ---- 保存模板
      const tplSave = target.closest('[data-tpl-save]');
      if (tplSave) {
        const root = $x('[data-mail-template]', view);
        busy(tplSave, true, '保存中…');
        act(async () => {
          try {
            const tpl = await apiSend('PUT', API + '/admin/mail/template', {
              subject: formValue(root, 'tplSubject'),
              text: formValue(root, 'tplText'),
              html: formValue(root, 'tplHtml'),
            });
            mailState.data.template = tpl;
            const box = $x('[data-mail-template]', view);
            if (box) box.innerHTML = mailTemplateHtml(tpl);
            toast('模板已保存（下一封邮件生效）', 'success');
          } catch (err) {
            toast(errorDetail(err), 'error');
          }
          busy(tplSave, false);
        });
        return;
      }

      // ---- 预览模板
      const preview = target.closest('[data-tpl-preview]');
      if (preview) {
        const root = $x('[data-mail-template]', view);
        busy(preview, true, '渲染中…');
        act(async () => {
          try {
            const p = await apiSend('POST', API + '/admin/mail/preview', {
              subject: formValue(root, 'tplSubject'),
              text: formValue(root, 'tplText'),
              html: formValue(root, 'tplHtml'),
            });
            const frame = $x('[data-preview]', view);
            if (frame) {
              frame.innerHTML = '<div class="preview-subject">' + esc(p.subject) + '</div>' +
                (p.html ? p.html : '<pre class="pre" style="border:0;background:transparent;color:inherit">' + esc(p.text) + '</pre>');
            }
            toast('已按示例数据渲染', 'info');
          } catch (err) {
            toast(errorDetail(err), 'error');
          }
          busy(preview, false);
        });
        return;
      }

      // ---- 测试发送 / 手动签发
      if (target.closest('[data-mail-test]')) { openTestMailModal(view); return; }
      if (target.closest('[data-mail-issue]')) { openIssueModal(view); return; }

      // ---- 作废验证码
      const kill = target.closest('[data-kill]');
      if (kill) {
        const id = kill.getAttribute('data-kill');
        act(async () => {
          await apiSend('DELETE', API + '/admin/mail/codes/' + encodeURIComponent(id));
          toast('验证码已作废', 'success');
          await refreshMail(view);
        });
        return;
      }

      // ---- 日志筛选 / 清空
      if (target.closest('[data-log-apply]')) {
        mailState.kind = $x('[data-log-kind]', view).value;
        mailState.email = $x('[data-log-email]', view).value.trim();
        mailState.q = $x('[data-log-q]', view).value.trim();
        act(() => refreshMailLogs(view, true));
        return;
      }
      if (target.closest('[data-log-clear]')) {
        act(async () => {
          const ok = await confirmAction({
            title: '清空邮件日志',
            message: '会删除全部验证码生成 / 投递 / 核对记录（操作本身会写进运营审计）。',
            confirmText: '清空',
            danger: true,
          });
          if (!ok) return;
          await apiSend('DELETE', API + '/admin/mail/logs');
          toast('日志已清空', 'success');
          await refreshMail(view);
        });
      }
    });

    // 日志「加载更多」由 refreshMailLogs 里的 wireList 绑定（节点整体替换后重新绑）
  }

  function openTestMailModal(view) {
    const cfg = mailState.data.config || {};
    const m = openModal({
      title: '测试发送',
      subtitle: '走当前模板（或自定义正文），失败信息会原样显示',
      body: '<div class="form-grid">' +
        field('收件人', textInput('target', cfg.testTarget || '', { placeholder: 'me@example.com' })) +
        field('用途标签', textInput('purpose', 'manual')) +
        '</div>' +
        '<div class="mt3">' + checkRow('useTemplate', '使用当前模板渲染', '关掉后可用下面的自定义正文', true) + '</div>' +
        '<div class="mt3">' +
          field('自定义标题（可选）', textInput('subject', '', { placeholder: '留空 = 【CoNest】测试邮件' })) +
          field('自定义正文（可选）', '<textarea class="textarea" name="text" rows="4" placeholder="留空 = 这是一封测试邮件：{{code}}"></textarea>') +
        '</div>',
      footer: '<span class="spacer"></span><button class="btn btn-sm" type="button" data-cancel>取消</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-go>' + icon('send') + '发送</button>',
      wide: true,
    });
    $x('[data-cancel]', m.root).addEventListener('click', m.close);
    $x('[data-go]', m.root).addEventListener('click', () => {
      const btn = $x('[data-go]', m.root);
      busy(btn, true, '发送中…');
      act(async () => {
        try {
          const r = await apiSend('POST', API + '/admin/mail/test', {
            target: formValue(m.root, 'target'),
            purpose: formValue(m.root, 'purpose'),
            useTemplate: formValue(m.root, 'useTemplate'),
            subject: formValue(m.root, 'subject') || null,
            text: formValue(m.root, 'text') || null,
          });
          toast((r.ok ? '发送成功' : '发送失败') + '：' + r.message, r.ok ? 'success' : 'error');
          if (r.code) toast('测试验证码 ' + r.code, 'info');
          m.close();
          await refreshMail(view);
        } catch (err) {
          busy(btn, false);
          toast(errorDetail(err), 'error');
        }
      });
    });
  }

  function openIssueModal(view) {
    const m = openModal({
      title: '手动签发验证码',
      subtitle: '跳过冷却与日限流，直接为某个邮箱生成一条验证码',
      narrow: true,
      body: field('邮箱', textInput('email', '', { placeholder: 'user@example.com' })) +
        '<div class="mt2">' + field('用途', '<div class="select"><select name="purpose">' +
          '<option value="register">注册</option><option value="login">登录</option>' +
          '<option value="reset">重置密码</option><option value="manual" selected>管理员手动</option>' +
          '</select>' + icon('chevron-down', 'select-caret') + '</div>') + '</div>',
      footer: '<span class="spacer"></span><button class="btn btn-sm" type="button" data-cancel>取消</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-go>签发</button>',
    });
    $x('[data-cancel]', m.root).addEventListener('click', m.close);
    $x('[data-go]', m.root).addEventListener('click', () => {
      const btn = $x('[data-go]', m.root);
      busy(btn, true, '签发中…');
      act(async () => {
        try {
          const r = await apiSend('POST', API + '/admin/mail/code', {
            email: formValue(m.root, 'email'),
            purpose: formValue(m.root, 'purpose'),
            send: true,
          });
          toast('已签发' + (r.code ? '：' + r.code : ''), 'success');
          m.close();
          await refreshMail(view);
        } catch (err) {
          busy(btn, false);
          toast(errorDetail(err), 'error');
        }
      });
    });
  }

  async function refreshMailLogs(view, reset) {
    if (reset) { mailState.logs = []; mailState.logNext = null; }
    const qs = ['limit=200'];
    if (mailState.kind) qs.push('kind=' + encodeURIComponent(mailState.kind));
    if (mailState.email) qs.push('email=' + encodeURIComponent(mailState.email));
    if (mailState.q) qs.push('q=' + encodeURIComponent(mailState.q));
    if (!reset && mailState.logNext) qs.push('cursor=' + encodeURIComponent(mailState.logNext));
    const data = await api(API + '/admin/mail/logs?' + qs.join('&'));
    mailState.logs = reset ? (data.items || []) : mailState.logs.concat(data.items || []);
    mailState.logNext = data.nextCursor || null;
    mailState.logTotal = typeof data.total === 'number' ? data.total : mailState.logs.length;
    const box = $x('[data-log-box]', view);
    if (box) box.innerHTML = consoleHtml();
    wireList(view, () => act(() => refreshMailLogs(view, false)));
    wireAvatars(view);
  }

  async function refreshMail(view) {
    const [overview, codes] = await Promise.all([
      api(API + '/admin/mail'),
      api(API + '/admin/mail/codes?limit=50' + (mailState.includeInactive ? '&all=1' : '')),
    ]);
    mailState.data = overview;
    mailState.kinds = overview.kinds || [];
    mailState.codes = codes.items || [];
    const codeBox = $x('[data-mail-codes]', view);
    if (codeBox) codeBox.innerHTML = mailCodesHtml();
    const cfgBox = $x('[data-mail-config]', view);
    if (cfgBox) cfgBox.innerHTML = mailConfigHtml(overview.config || {});
    const tplBox = $x('[data-mail-template]', view);
    if (tplBox) tplBox.innerHTML = mailTemplateHtml(overview.template || {});
    await refreshMailLogs(view, true);
    paintMailStats(view);
    wireMail(view);
  }

  function paintMailStats(view) {
    const stats = (mailState.data && mailState.data.stats) || {};
    const cards = $$x('.kpi-value', view);
    if (cards.length >= 4) {
      cards[0].textContent = fmtInt(stats.activeCodes);
      cards[1].textContent = fmtInt(stats.issuedToday) + ' / ' + fmtInt(stats.sentToday);
      cards[2].textContent = fmtInt(stats.verifiedToday);
      cards[3].textContent = fmtInt(stats.logCount);
    }
  }

  async function renderMail(view, token) {
    view.innerHTML = skeletonCards(4) + skeletonTable(4, 5);
    stopMailTimer();
    const [overview, logs, codes] = await Promise.all([
      api(API + '/admin/mail'),
      api(API + '/admin/mail/logs?limit=200'),
      api(API + '/admin/mail/codes?limit=50'),
    ]);
    if (token !== viewToken) return;
    mailState.data = overview;
    mailState.kinds = overview.kinds || [];
    mailState.logs = logs.items || [];
    mailState.logNext = logs.nextCursor || null;
    mailState.logTotal = logs.total || mailState.logs.length;
    mailState.codes = codes.items || [];
    paintMail(view);
    startMailTimer(view, token);
  }

  function startMailTimer(view, token) {
    mailState.timer = window.setInterval(() => {
      if (token !== viewToken || routeId() !== 'mail') {
        stopMailTimer();
        return;
      }
      if (!mailState.auto) return;
      refreshMailLogs(view, true).catch(() => { /* 自动刷新失败静默，手动刷新会报错 */ });
    }, 5000);
  }

  function stopMailTimer() {
    if (mailState.timer) {
      window.clearInterval(mailState.timer);
      mailState.timer = null;
    }
  }

  /* ══════════════════════════════════════════════════════════════════════
     02 页面：宿舍与用户（按宿舍分组管理）
     ══════════════════════════════════════════════════════════════════════ */

  const membersState = { dorms: [], users: [], open: {}, q: '', dormDetail: {} };

  function dormTotals(dorm) {
    return dorm.billCount ? fmtInt(dorm.billCount) + ' 笔' : '无账';
  }

  function membersDormAcc(dorm) {
    const open = !!membersState.open[dorm.id];
    const archived = dorm.archived ? '<span class="tag tag-warn">已归档</span>' : '';
    const copy = dorm.inviteCode
      ? '<span class="copy-cell"><code class="mono">' + esc(dorm.inviteCode) + '</code>' +
        '<button class="copy-btn" type="button" data-copy="' + esc(dorm.inviteCode) + '" title="复制邀请码">' +
        icon('copy') + '</button></span>'
      : '<span class="dim">—</span>';
    return '<div class="acc-item' + (open ? ' is-open' : '') + '" data-dorm="' + esc(dorm.id) + '">' +
      // 外层用 div + role=button：里面还要放「复制邀请码」按钮，嵌套 <button> 是非法 HTML
      '<div class="acc-head" role="button" tabindex="0" data-acc="' + esc(dorm.id) + '">' +
        '<svg class="icon acc-caret" aria-hidden="true"><use href="#i-chevron-right"></use></svg>' +
        '<span class="acc-main"><span class="acc-title">' + esc(dorm.name || '（未命名）') +
          '<span class="tag tag-mono">' + esc(dorm.uid || '—') + '</span>' + archived + '</span>' +
          '<span class="acc-meta">邀请码 ' + esc(dorm.inviteCode || '—') + ' · 宿舍长 ' +
            esc(dorm.leaderName || '—') + ' · ' + fmtInt(dorm.memberCount) + ' 人 · ' + dormTotals(dorm) +
          '</span>' +
        '</span>' +
        '<span class="acc-side">' + copy + '</span>' +
      '</div>' +
      '<div class="acc-body">' + (open ? membersDormBody(dorm) : '') + '</div>' +
    '</div>';
  }

  function membersDormBody(dorm) {
    const detail = membersState.dormDetail[dorm.id];
    if (!detail) {
      return '<div class="acc-inner"><div class="sk sk-line" style="height:28px;margin:8px 0"></div>' +
        '<div class="sk sk-line" style="height:28px"></div></div>';
    }
    const members = (detail.members || []).map((mm) => {
      const badges = (mm.isLeader ? '<span class="tag tag-accent">宿舍长</span>' : '') +
        (mm.disabled ? '<span class="tag tag-bad">已禁用</span>' : '');
      return '<div class="member-row">' +
        '<span class="avatar-cell">' + avatarHtml(mm.avatarUrl, mm.nickname || mm.email) + '</span>' +
        '<span class="member-main"><span style="display:flex;gap:6px;align-items:center">' +
          '<b>' + esc(mm.nickname || mm.email) + '</b>' + badges + '</span>' +
          '<span class="member-mail">' + esc(mm.email) + ' · 加入于 ' + esc(fmtDate(mm.joinedAt)) + '</span></span>' +
        '<span class="member-actions">' +
          (mm.isLeader ? '' : '<button class="btn btn-sm" type="button" data-leader="' + esc(mm.userId) + '">设为宿舍长</button>') +
          '<button class="btn btn-sm" type="button" data-user="' + esc(mm.userId) + '">管理</button>' +
          (mm.isLeader ? '' : '<button class="btn btn-sm btn-danger" type="button" data-remove="' + esc(mm.userId) + '">移出</button>') +
        '</span></div>';
    }).join('');

    const terms = (detail.terms || []).length
      ? detail.terms.map((t) => esc(t.name || '学期') + ' ' + esc(t.startDate) + ' ~ ' + esc(t.endDate)).join(' · ')
      : '未配置学期';

    return '<div class="acc-inner">' +
      '<div class="tool-row" style="padding:8px 0">' +
        '<span class="card-hint">' + fmtInt(detail.billCount) + ' 笔账 · ' + fmtInt(detail.commitCount) + ' 个 commit · ' +
          '链 ' + (detail.chainOk ? '<span class="tag tag-ok">正常</span>' : '<span class="tag tag-bad">第 ' + esc(detail.chainBrokenAt) + ' 版断裂</span>') +
          ' · 后台改动 ' + fmtInt(detail.adminPatchCount) + ' 次</span>' +
        '<span class="spacer"></span>' +
        '<button class="btn btn-sm" type="button" data-rename="1">' + icon('edit') + '改名</button>' +
        '<button class="btn btn-sm" type="button" data-add-member="1">' + icon('plus') + '拉人</button>' +
        '<button class="btn btn-sm" type="button" data-invite="1">' + icon('refresh') + '邀请码</button>' +
        '<button class="btn btn-sm ' + (detail.archived ? '' : 'btn-danger') + '" type="button" data-archive="' +
          (detail.archived ? '0' : '1') + '">' + icon(detail.archived ? 'refresh' : 'ban') +
          (detail.archived ? '恢复' : '归档') + '</button>' +
        '<button class="btn btn-sm" type="button" data-dorm-bills="1">' + icon('ledger') + '看账单</button>' +
      '</div>' +
      '<div class="card-hint" style="padding-bottom:8px">' + esc(terms) + '</div>' +
      '<div class="member-list" data-members>' + (members || emptyHtml('宿舍里还没有人', '点「拉人」加一个', 'users')) + '</div>' +
      '</div>';
  }

  function orphanUsers() {
    return membersState.users.filter((u) => !u.dormId);
  }

  function paintMembers(view) {
    const q = String(membersState.q || '').trim().toLowerCase();
    const dormMatch = (d) => !q || matchQuery(q, [d.name, d.uid, d.inviteCode, d.leaderName]);
    const dorms = membersState.dorms.filter(dormMatch);
    const orphans = orphanUsers().filter((u) => !q || matchQuery(q, [u.nickname, u.email, u.school]));

    const archivedCount = membersState.dorms.filter((d) => d.archived).length;
    view.innerHTML =
      '<div class="tool-row">' +
        '<button class="btn btn-sm btn-primary" type="button" data-new-dorm>' + icon('plus') + '新建宿舍</button>' +
        '<button class="btn btn-sm" type="button" data-new-user>' + icon('user') + '新建账号</button>' +
        '<span class="tool-count">' + fmtInt(membersState.dorms.length) + ' 个宿舍 · ' +
          fmtInt(membersState.users.length) + ' 个用户' + (archivedCount ? ' · ' + archivedCount + ' 个已归档' : '') + '</span>' +
        '<span class="spacer"></span>' +
        '<span class="card-hint">展开某个宿舍即可管理该宿舍的全部用户</span>' +
      '</div>' +
      '<section class="card"><div class="card-head"><span class="card-title">按宿舍分组</span>' +
        '<span class="card-hint">' + fmtInt(dorms.length) + ' 组</span></div>' +
        '<div class="acc">' + (dorms.length
          ? dorms.map(membersDormAcc).join('')
          : emptyHtml(q ? '没有匹配的宿舍' : '还没有宿舍', q ? '换个关键词' : '点「新建宿舍」开始', 'dorm')) +
        '</div></section>' +
      '<section class="card"><div class="card-head"><span class="card-title">未加入宿舍的用户</span>' +
        '<span class="card-hint">' + fmtInt(orphans.length) + ' 人 · 可以分配宿舍</span></div>' +
        (orphans.length
          ? '<div class="table-wrap"><table class="data"><thead><tr><th>用户</th><th>邮箱</th><th>学校</th>' +
            '<th>状态</th><th></th></tr></thead><tbody>' +
            orphans.map((u) => '<tr><td><b>' + esc(u.nickname || u.email) + '</b></td>' +
              '<td class="mono">' + esc(u.email) + '</td>' +
              '<td>' + (u.school ? esc(u.school) : '<span class="dim">—</span>') + '</td>' +
              '<td>' + (u.disabled ? '<span class="tag tag-bad">已禁用</span>' : '<span class="tag tag-ok">正常</span>') + '</td>' +
              '<td class="col-right"><button class="btn btn-sm" type="button" data-user="' + esc(u.id) + '">管理</button></td></tr>').join('') +
            '</tbody></table></div>'
          : emptyHtml('所有用户都已归入宿舍', '没有游离账号', 'check')) +
      '</section>';

    wireMembers(view);
  }

  function wireMembers(view) {
    $$x('[data-acc]', view).forEach((btn) => {
      btn.addEventListener('keydown', (ev) => {
        if (ev.key === 'Enter' || ev.key === ' ') {
          ev.preventDefault();
          btn.click();
        }
      });
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-acc');
        membersState.open[id] = !membersState.open[id];
        act(async () => {
          if (membersState.open[id] && !membersState.dormDetail[id]) {
            membersState.dormDetail[id] = await api(API + '/admin/dorms/' + encodeURIComponent(id));
          }
          paintMembers(view);
        });
      });
    });

    const newDorm = $x('[data-new-dorm]', view);
    if (newDorm) newDorm.addEventListener('click', () => openNewDormModal(view));
    const newUser = $x('[data-new-user]', view);
    if (newUser) newUser.addEventListener('click', () => openNewUserModal(view));

    $$x('[data-user]', view).forEach((btn) => {
      btn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        openUserModal(view, btn.getAttribute('data-user'));
      });
    });

    $$x('.acc-item', view).forEach((item) => {
      const dormId = item.getAttribute('data-dorm');
      const detail = membersState.dormDetail[dormId];
      if (!detail) return;

      const rename = $x('[data-rename]', item);
      if (rename) rename.addEventListener('click', (ev) => { ev.stopPropagation(); openRenameDormModal(view, detail); });
      const add = $x('[data-add-member]', item);
      if (add) add.addEventListener('click', (ev) => { ev.stopPropagation(); openAddMemberModal(view, detail); });
      const invite = $x('[data-invite]', item);
      if (invite) invite.addEventListener('click', (ev) => { ev.stopPropagation(); openInviteModal(view, detail); });
      const archive = $x('[data-archive]', item);
      if (archive) {
        archive.addEventListener('click', (ev) => {
          ev.stopPropagation();
          const toArchived = archive.getAttribute('data-archive') === '1';
          act(async () => {
            if (toArchived) {
              const ok = await confirmAction({
                title: '归档宿舍',
                message: '归档后该宿舍不再出现在客户端，但账单、commit 与审计全部保留，可随时恢复。',
                confirmText: '归档',
                danger: true,
              });
              if (!ok) return;
            }
            await apiSend('PATCH', API + '/admin/dorms/' + encodeURIComponent(dormId), { archived: toArchived });
            toast(toArchived ? '宿舍已归档' : '宿舍已恢复', 'success');
            await reloadMembers(view, dormId);
          });
        });
      }
      const bills = $x('[data-dorm-bills]', item);
      if (bills) {
        bills.addEventListener('click', (ev) => {
          ev.stopPropagation();
          location.hash = '#/ledger?dorm=' + encodeURIComponent(dormId);
        });
      }

      $$x('[data-leader]', item).forEach((btn) => {
        btn.addEventListener('click', (ev) => {
          ev.stopPropagation();
          act(async () => {
            const ok = await confirmAction({
              title: '转让宿舍长',
              message: '转让后只有新宿舍长能在 App 里改账 / 作废；后台不受影响。',
              confirmText: '转让',
            });
            if (!ok) return;
            await apiSend('POST', API + '/admin/dorms/' + encodeURIComponent(dormId) + '/leader', {
              memberId: btn.getAttribute('data-leader'),
            });
            toast('已转让宿舍长', 'success');
            await reloadMembers(view, dormId);
          });
        });
      });

      $$x('[data-remove]', item).forEach((btn) => {
        btn.addEventListener('click', (ev) => {
          ev.stopPropagation();
          act(async () => {
            const ok = await confirmAction({
              title: '移出成员',
              message: '该用户会失去这个宿舍（历史账单与 commit 保留）。',
              confirmText: '移出',
              danger: true,
            });
            if (!ok) return;
            await apiSend('DELETE', API + '/admin/dorms/' + encodeURIComponent(dormId) +
              '/members/' + encodeURIComponent(btn.getAttribute('data-remove')));
            toast('已移出成员', 'success');
            await reloadMembers(view, dormId);
          });
        });
      });
    });

    wireList(view, null);
    wireAvatars(view);
  }

  async function reloadMembers(view, dormId) {
    const [dorms, users] = await Promise.all([
      api(API + '/admin/dorms?limit=100'),
      api(API + '/admin/users?limit=100'),
    ]);
    membersState.dorms = dorms.items || [];
    membersState.users = users.items || [];
    if (dormId) {
      membersState.dormDetail[dormId] = await api(API + '/admin/dorms/' + encodeURIComponent(dormId));
    }
    paintMembers(view);
  }

  function openNewDormModal(view) {
    const m = openModal({
      title: '新建宿舍',
      subtitle: '会自动生成运营短编号（D 开头）与 6 位邀请码',
      body: '<div class="form-grid">' +
        field('宿舍名', textInput('name', '', { placeholder: '例如 3 号楼 512' })) +
        field('宿舍长邮箱（可选）', textInput('leaderEmail', '', { placeholder: '已有账号的邮箱' })) +
        '</div><div class="mt3">' +
        field('备注（可选）', textInput('note', '', { placeholder: '运营备注，只在后台可见' })) + '</div>',
      footer: '<span class="spacer"></span><button class="btn btn-sm" type="button" data-cancel>取消</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-go>创建</button>',
    });
    $x('[data-cancel]', m.root).addEventListener('click', m.close);
    $x('[data-go]', m.root).addEventListener('click', () => {
      const btn = $x('[data-go]', m.root);
      busy(btn, true, '创建中…');
      act(async () => {
        try {
          const d = await apiSend('POST', API + '/admin/dorms', {
            name: formValue(m.root, 'name'),
            leaderEmail: formValue(m.root, 'leaderEmail'),
            note: formValue(m.root, 'note'),
          });
          toast('宿舍已创建：' + d.uid + ' · 邀请码 ' + d.inviteCode, 'success');
          m.close();
          membersState.open[d.id] = true;
          await reloadMembers(view, d.id);
        } catch (err) {
          busy(btn, false);
          toast(errorDetail(err), 'error');
        }
      });
    });
  }

  function openNewUserModal(view) {
    const dormOptions = ['<option value="">不加入宿舍</option>'].concat(
      membersState.dorms.filter((d) => !d.archived).map((d) =>
        '<option value="' + esc(d.id) + '">' + esc(d.name) + ' · ' + esc(d.uid) + '</option>'),
    ).join('');
    const m = openModal({
      title: '新建账号',
      subtitle: '客户端没有这个入口，给运营补号 / 测数据用',
      body: '<div class="form-grid">' +
        field('邮箱', textInput('email', '', { placeholder: 'user@example.com' })) +
        field('昵称（可选）', textInput('nickname', '', { placeholder: '默认用邮箱前缀' })) +
        field('密码', textInput('password', '', { placeholder: '8–64 位，含字母和数字' })) +
        field('学校（可选）', textInput('school', '')) +
        '</div><div class="mt3">' + field('初始宿舍',
          '<div class="select"><select name="dormId">' + dormOptions + '</select>' +
          icon('chevron-down', 'select-caret') + '</div>') + '</div>',
      footer: '<span class="spacer"></span><button class="btn btn-sm" type="button" data-cancel>取消</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-go>创建</button>',
    });
    $x('[data-cancel]', m.root).addEventListener('click', m.close);
    $x('[data-go]', m.root).addEventListener('click', () => {
      const btn = $x('[data-go]', m.root);
      busy(btn, true, '创建中…');
      act(async () => {
        try {
          const u = await apiSend('POST', API + '/admin/users', {
            email: formValue(m.root, 'email'),
            nickname: formValue(m.root, 'nickname'),
            password: formValue(m.root, 'password'),
            school: formValue(m.root, 'school') || null,
            dormId: formValue(m.root, 'dormId') || null,
          });
          toast('账号已创建：' + u.email, 'success');
          m.close();
          await reloadMembers(view, u.dormId || null);
        } catch (err) {
          busy(btn, false);
          toast(errorDetail(err), 'error');
        }
      });
    });
  }

  function openRenameDormModal(view, detail) {
    const m = openModal({
      title: '宿舍信息',
      narrow: true,
      body: field('宿舍名', textInput('name', detail.name)) +
        '<div class="mt2">' + field('运营备注', textInput('note', detail.note || '')) + '</div>' +
        '<p class="field-hint mt2">编号 ' + esc(detail.uid) + ' · 邀请码 ' + esc(detail.inviteCode) + '</p>',
      footer: '<span class="spacer"></span><button class="btn btn-sm" type="button" data-cancel>取消</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-go>保存</button>',
    });
    $x('[data-cancel]', m.root).addEventListener('click', m.close);
    $x('[data-go]', m.root).addEventListener('click', () => {
      const btn = $x('[data-go]', m.root);
      busy(btn, true, '保存中…');
      act(async () => {
        try {
          await apiSend('PATCH', API + '/admin/dorms/' + encodeURIComponent(detail.id), {
            name: formValue(m.root, 'name'),
            note: formValue(m.root, 'note'),
          });
          toast('宿舍信息已更新', 'success');
          m.close();
          await reloadMembers(view, detail.id);
        } catch (err) {
          busy(btn, false);
          toast(errorDetail(err), 'error');
        }
      });
    });
  }

  function openAddMemberModal(view, detail) {
    const m = openModal({
      title: '拉人进宿舍',
      subtitle: detail.name + ' · ' + detail.uid,
      narrow: true,
      body: field('邮箱', textInput('email', '', { placeholder: '已注册账号的邮箱' })) +
        '<div class="mt3">' + checkRow('move', '同时移出原宿舍', '一个用户只能属于一个宿舍', true) + '</div>',
      footer: '<span class="spacer"></span><button class="btn btn-sm" type="button" data-cancel>取消</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-go>加入</button>',
    });
    $x('[data-cancel]', m.root).addEventListener('click', m.close);
    $x('[data-go]', m.root).addEventListener('click', () => {
      const btn = $x('[data-go]', m.root);
      busy(btn, true, '加入中…');
      act(async () => {
        try {
          await apiSend('POST', API + '/admin/dorms/' + encodeURIComponent(detail.id) + '/members', {
            email: formValue(m.root, 'email'),
            move: formValue(m.root, 'move'),
          });
          toast('已加入宿舍', 'success');
          m.close();
          await reloadMembers(view, detail.id);
        } catch (err) {
          busy(btn, false);
          toast(errorDetail(err), 'error');
        }
      });
    });
  }

  function openInviteModal(view, detail) {
    const options = [['', '永久有效'], ['3600', '1 小时'], ['86400', '1 天'], ['604800', '7 天']]
      .map((p) => '<option value="' + p[0] + '">' + p[1] + '</option>').join('');
    const m = openModal({
      title: '邀请码',
      narrow: true,
      body: '<div class="inline-note is-info">' + icon('info') +
        '<div>当前邀请码 <code>' + esc(detail.inviteCode) + '</code>' +
        (detail.inviteExpiresAt ? '，' + esc(fmtDateTime(detail.inviteExpiresAt)) + ' 过期' : '，永久有效') + '</div></div>' +
        field('有效期', '<div class="select"><select name="ttl">' + options + '</select>' +
          icon('chevron-down', 'select-caret') + '</div>') +
        '<div class="mt3">' + checkRow('rotate', '换一个新邀请码', '旧码立即失效', false) + '</div>',
      footer: '<span class="spacer"></span><button class="btn btn-sm" type="button" data-cancel>取消</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-go>保存</button>',
    });
    $x('[data-cancel]', m.root).addEventListener('click', m.close);
    $x('[data-go]', m.root).addEventListener('click', () => {
      const btn = $x('[data-go]', m.root);
      busy(btn, true, '保存中…');
      act(async () => {
        try {
          const ttlRaw = formValue(m.root, 'ttl');
          await apiSend('POST', API + '/admin/dorms/' + encodeURIComponent(detail.id) + '/invite', {
            ttlSeconds: ttlRaw === '' ? null : Number(ttlRaw),
            rotate: formValue(m.root, 'rotate'),
          });
          toast('邀请码已更新', 'success');
          m.close();
          await reloadMembers(view, detail.id);
        } catch (err) {
          busy(btn, false);
          toast(errorDetail(err), 'error');
        }
      });
    });
  }

  async function openUserModal(view, userId) {
    const u = await api(API + '/admin/users/' + encodeURIComponent(userId));
    const dormOptions = ['<option value="">（移出宿舍）</option>'].concat(
      membersState.dorms.filter((d) => !d.archived).map((d) =>
        '<option value="' + esc(d.id) + '"' + (u.dormId === d.id ? ' selected' : '') + '>' +
        esc(d.name) + ' · ' + esc(d.uid) + '</option>'),
    ).join('');
    const m = openModal({
      title: u.nickname || u.email,
      subtitle: u.email + (u.dormName ? ' · ' + u.dormName : ' · 未加入宿舍'),
      wide: true,
      body: '<div class="form-grid">' +
        field('昵称', textInput('nickname', u.nickname)) +
        field('学校', textInput('school', u.school || '')) +
        '</div>' +
        '<div class="mt3">' + field('所属宿舍',
          '<div class="select"><select name="dormId">' + dormOptions + '</select>' +
          icon('chevron-down', 'select-caret') + '</div>') + '</div>' +
        '<div class="mt3">' +
          checkRow('disabled', '禁用账号', '禁用后登录返回 1004；已有令牌不追溯吊销', u.disabled) +
        '</div>' +
        '<div class="section-title">账号信息</div>' +
        '<div class="info-list">' +
          infoRow('用户 ID', u.id, true) +
          infoRow('创建时间', fmtDateTime(u.createdAt)) +
          infoRow('最近登录', u.lastLoginAt ? fmtDateTime(u.lastLoginAt) : '—') +
          infoRow('账单 / commit', fmtInt(u.billCount) + ' / ' + fmtInt(u.commitCount)) +
          infoRow('宿舍编号', u.dormUid || '—', true) +
        '</div>' +
        '<div class="section-title">重置密码</div>' +
        '<div class="form-grid">' + field('新密码', textInput('password', '', { placeholder: '8–64 位，含字母和数字' })) +
          '<div class="field"><span class="field-label">操作</span>' +
            '<button class="btn btn-sm" type="button" data-reset>' + icon('key') + '重置密码</button></div>' +
        '</div>',
      footer: '<span class="spacer"></span><button class="btn btn-sm" type="button" data-cancel>关闭</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-save>' + icon('save') + '保存</button>',
    });
    $x('[data-cancel]', m.root).addEventListener('click', m.close);
    $x('[data-reset]', m.root).addEventListener('click', () => {
      const btn = $x('[data-reset]', m.root);
      busy(btn, true, '重置中…');
      act(async () => {
        try {
          await apiSend('POST', API + '/admin/users/' + encodeURIComponent(u.id) + '/password', {
            password: formValue(m.root, 'password'),
          });
          toast('密码已重置', 'success');
          busy(btn, false);
        } catch (err) {
          busy(btn, false);
          toast(errorDetail(err), 'error');
        }
      });
    });
    $x('[data-save]', m.root).addEventListener('click', () => {
      const btn = $x('[data-save]', m.root);
      busy(btn, true, '保存中…');
      act(async () => {
        try {
          const targetDorm = formValue(m.root, 'dormId');
          await apiSend('PATCH', API + '/admin/users/' + encodeURIComponent(u.id), {
            nickname: formValue(m.root, 'nickname'),
            school: formValue(m.root, 'school'),
            disabled: formValue(m.root, 'disabled'),
          });
          if ((targetDorm || '') !== (u.dormId || '')) {
            await apiSend('POST', API + '/admin/users/' + encodeURIComponent(u.id) + '/dorm', {
              dormId: targetDorm || null,
            });
          }
          toast('账号已更新', 'success');
          m.close();
          await reloadMembers(view, u.dormId || null);
        } catch (err) {
          busy(btn, false);
          toast(errorDetail(err), 'error');
        }
      });
    });
  }

  async function renderMembers(view, token) {
    view.innerHTML = skeletonTable(4, 6);
    const [dorms, users] = await Promise.all([
      api(API + '/admin/dorms?limit=100'),
      api(API + '/admin/users?limit=100'),
    ]);
    if (token !== viewToken) return;
    membersState.dorms = dorms.items || [];
    membersState.users = users.items || [];
    // 首屏自动展开第一个宿舍，省一次点击
    const first = membersState.dorms.find((d) => !d.archived);
    if (first && !Object.keys(membersState.open).length) {
      membersState.open[first.id] = true;
      membersState.dormDetail[first.id] = await api(API + '/admin/dorms/' + encodeURIComponent(first.id));
    }
    if (token !== viewToken) return;
    paintMembers(view);
  }

  /* ══════════════════════════════════════════════════════════════════════
     03 页面：账单审计（按宿舍分组的账单 + commits）
     ══════════════════════════════════════════════════════════════════════ */

  const ledgerState = { data: null, bills: {}, open: {}, q: '', ops: [], dormDetail: {} };

  const ADMIN_ACTION_LABELS = {
    'dorm.create': '建宿舍', 'dorm.rename': '宿舍改名', 'dorm.note': '宿舍备注',
    'dorm.archive': '归档宿舍', 'dorm.restore': '恢复宿舍',
    'dorm.member.add': '拉人进宿舍', 'dorm.member.remove': '移出成员',
    'dorm.leader.transfer': '转让宿舍长', 'dorm.invite': '更新邀请码',
    'user.create': '建账号', 'user.update': '改账号', 'user.disable': '禁用账号',
    'user.enable': '启用账号', 'user.password': '重置密码', 'user.move': '调整宿舍',
    'bill.patch': '后台改账', 'bill.revoke': '后台作废', 'bill.restore': '撤销作废',
    'bill.rewrite': '重写历史', 'bill.tags': '改标签',
    'mail.config': '改邮件配置', 'mail.template': '改邮件模板', 'mail.test': '测试发信',
    'mail.code': '手动签发', 'mail.invalidate': '作废验证码', 'mail.logs.clear': '清空邮件日志',
  };

  function opsSection() {
    const ops = ledgerState.ops || [];
    const body = ops.length
      ? '<div class="timeline">' + ops.map((op) => {
        const label = ADMIN_ACTION_LABELS[op.action] || op.action;
        const payload = (op.before || op.after)
          ? '<details class="mt2"><summary class="commit-fields" style="cursor:pointer">改动前后（JSON）</summary>' +
            '<pre class="pre" style="max-height:220px">' +
            esc((op.before ? 'before: ' + op.before + '\n' : '') + (op.after ? 'after:  ' + op.after : '')) +
            '</pre></details>'
          : '';
        return '<div class="tl-item"><span class="tl-dot t-term"></span>' +
          '<div class="tl-body"><div class="tl-line">' +
            '<span class="tl-action">' + esc(label) + '</span>' +
            '<span class="tl-who">' + esc(op.actor || '管理员') + '</span>' +
            '<span class="tl-target">' + esc(op.targetName || op.targetId || '') + '</span></div>' +
            '<div class="tl-detail">' + esc(op.summary || '') + '</div>' + payload +
            '<div class="tl-meta"><span title="' + esc(op.at) + '">' + esc(relTime(op.at)) + '</span>' +
            '<span class="mono">' + esc(op.action) + '</span>' +
            (op.ip ? '<span class="mono">' + esc(op.ip) + '</span>' : '') + '</div></div></div>';
      }).join('') + '</div>'
      : emptyHtml('还没有后台操作', '改账、拉人、改配置都会记在这里', 'audit');

    return '<section class="card"><div class="card-head"><span class="card-title">后台操作记录</span>' +
      '<span class="card-hint">append-only · 最近 ' + fmtInt(ops.length) + ' 条 · admin_audit.json</span></div>' +
      body + '</section>';
  }

  function ledgerBillRow(bill) {
    const tags = [bill.modified ? '<span class="tag tag-warn">改过</span>' : '<span class="tag">原始</span>'];
    if (bill.adminPatchCount) tags.push('<span class="tag tag-bad">后台 ' + esc(bill.adminPatchCount) + ' 次</span>');
    if ((bill.tags || []).indexOf('chain-rewritten') >= 0) tags.push('<span class="tag tag-bad">链已重写</span>');
    if (bill.status === 'revoked') tags.push('<span class="tag tag-bad">已作废</span>');
    if (!bill.verifyValid) tags.push('<span class="tag tag-bad">链异常 v' + esc(bill.verifyBrokenAt) + '</span>');
    return '<tr>' +
      '<td class="nowrap mono">' + esc(fmtDateTime(bill.occurredAt)) + '</td>' +
      '<td class="cell-trunc" title="' + esc(bill.note) + '">' + (bill.note ? esc(bill.note) : '<span class="dim">未填写</span>') + '</td>' +
      '<td>' + categoryPill(bill.category) + '</td>' +
      '<td class="col-num"><span class="amount">' + esc(money(bill.amountMinor, bill.currency)) + '</span></td>' +
      '<td class="cell-trunc">' + esc(bill.payerName) + '</td>' +
      '<td><span class="tag tag-mono">v' + esc(bill.version) + '</span></td>' +
      '<td><div class="tag-row">' + tags.join('') + '</div></td>' +
      '<td class="col-right"><button class="btn btn-sm" type="button" data-bill="' + esc(bill.id) + '">详情 / 修改</button></td>' +
    '</tr>';
  }

  function ledgerDormAcc(dorm) {
    const open = !!ledgerState.open[dorm.dormId];
    const totals = (dorm.totalByCurrency || []).map((t) => money(t.totalMinor, t.currency)).join(' · ') || '—';
    const chain = dorm.chainOk
      ? '<span class="tag tag-ok">链正常</span>'
      : '<span class="tag tag-bad">链断在 v' + esc(dorm.chainBrokenAt) + '</span>';
    return '<div class="acc-item' + (open ? ' is-open' : '') + '" data-ledger-dorm="' + esc(dorm.dormId) + '">' +
      '<button class="acc-head" type="button" data-ledger-acc="' + esc(dorm.dormId) + '">' +
        '<svg class="icon acc-caret" aria-hidden="true"><use href="#i-chevron-right"></use></svg>' +
        '<span class="acc-main"><span class="acc-title">' + esc(dorm.dormName || '（未命名）') +
          '<span class="tag tag-mono">' + esc(dorm.dormUid || '—') + '</span>' +
          (dorm.archived ? '<span class="tag tag-warn">已归档</span>' : '') + chain + '</span>' +
          '<span class="acc-meta">' + fmtInt(dorm.memberCount) + ' 人 · ' + fmtInt(dorm.billCount) + ' 笔账（' +
            fmtInt(dorm.revokedBillCount) + ' 作废）· ' + fmtInt(dorm.commitCount) + ' commits · ' +
            fmtInt(dorm.modifiedBillCount) + ' 笔改过' + (dorm.adminPatchCount ? ' · 后台动过 ' + fmtInt(dorm.adminPatchCount) + ' 次' : '') +
          '</span>' +
        '</span>' +
        '<span class="acc-side"><span class="acc-num">' + esc(totals) + '</span></span>' +
      '</button>' +
      '<div class="acc-body">' + (open ? ledgerDormBody(dorm) : '') + '</div>' +
    '</div>';
  }

  function ledgerDormBody(dorm) {
    const state = ledgerState.bills[dorm.dormId];
    if (!state) return '<div class="acc-inner"><div class="sk sk-line" style="height:30px"></div></div>';
    if (state.error) return '<div class="acc-inner"><p class="error-hint">' + esc(state.error) + '</p></div>';
    const q = String(ledgerState.q || '').trim().toLowerCase();
    const bills = (state.items || []).filter((b) => !q || matchQuery(q, [b.note, b.payerName, b.id, b.category]));
    if (!state.items.length) {
      return '<div class="acc-inner">' + emptyHtml('这个宿舍还没有账单', '客户端记一笔就会出现', 'expense') + '</div>';
    }
    return '<div class="acc-inner">' +
      '<div class="table-wrap"><table class="data"><thead><tr>' +
        '<th>发生时间</th><th>说明</th><th>类别</th><th class="col-right">金额</th><th>付款人</th>' +
        '<th>版本</th><th>标签</th><th></th></tr></thead><tbody>' +
        bills.map(ledgerBillRow).join('') + '</tbody></table></div>' +
      (bills.length < state.items.length ? '<p class="field-hint mt2">已按关键词过滤：显示 ' + bills.length + ' / ' + state.items.length + ' 笔</p>' : '') +
      '</div>';
  }

  function paintLedger(view) {
    const d = ledgerState.data || {};
    const dorms = d.dorms || [];
    const q = String(ledgerState.q || '').trim().toLowerCase();
    const filtered = dorms.filter((x) => !q || matchQuery(q, [x.dormName, x.dormUid]));
    const broken = dorms.filter((x) => !x.chainOk).length;
    view.innerHTML =
      '<div class="kpi-grid">' +
        statCard('dorm', '宿舍组', fmtInt(dorms.length), '按宿舍分组的账单') +
        statCard('expense', '账单', fmtInt(d.billCount), fmtInt(d.commitCount) + ' 个 commit') +
        statCard('edit', '后台改动', fmtInt(d.adminPatchCount), '每次改账都追加 admin_edit commit') +
        statCard(broken ? 'alert' : 'check', '链校验', broken ? broken + ' 组异常' : '全部自洽', broken ? '点开看断在第几版' : 'verify 通过') +
      '</div>' +
      '<div class="tool-row"><span class="tool-count">按宿舍分组 · 点开看账单与 commits</span>' +
        '<span class="spacer"></span><span class="card-hint">生成于 ' + esc(fmtDateTime(d.generatedAt)) + '</span></div>' +
      '<section class="card"><div class="acc">' + (filtered.length
        ? filtered.map(ledgerDormAcc).join('')
        : emptyHtml(q ? '没有匹配的宿舍' : '还没有宿舍', q ? '换个关键词' : '先建宿舍再记账', 'ledger')) +
      '</div></section>' +
      opsSection();

    wireLedger(view);
  }

  function wireLedger(view) {
    $$x('[data-ledger-acc]', view).forEach((btn) => {
      btn.addEventListener('click', () => {
        const dormId = btn.getAttribute('data-ledger-acc');
        ledgerState.open[dormId] = !ledgerState.open[dormId];
        act(async () => {
          if (ledgerState.open[dormId] && !ledgerState.bills[dormId]) {
            await loadDormBills(dormId);
          }
          paintLedger(view);
        });
      });
    });
    $$x('[data-bill]', view).forEach((btn) => {
      btn.addEventListener('click', () => openBillModalView(view, btn.getAttribute('data-bill')));
    });
  }

  async function loadDormBills(dormId) {
    try {
      const data = await api(API + '/admin/ledger/' + encodeURIComponent(dormId) + '?limit=200');
      ledgerState.bills[dormId] = { items: data.items || [], total: data.total || 0 };
    } catch (err) {
      ledgerState.bills[dormId] = { items: [], error: errorDetail(err) };
    }
  }

  /** 打开账单详情（内部再拉一次最新，避免看到旧版本号导致 3002） */
  async function openBillModalView(view, billId) {
    const m = openModal({
      title: '账单详情',
      subtitle: '加载中…',
      wide: true,
      body: '<div class="sk sk-line" style="height:200px"></div>',
    });
    try {
      const bill = await api(API + '/admin/expenses/' + encodeURIComponent(billId));
      paintBillModal(view, m, bill);
    } catch (err) {
      m.close();
      toast(errorDetail(err), 'error');
    }
  }

  async function paintBillModal(view, m, bill) {
    let members = [];
    try {
      if (!ledgerState.dormDetail[bill.dormId]) {
        ledgerState.dormDetail[bill.dormId] = await api(API + '/admin/dorms/' + encodeURIComponent(bill.dormId));
      }
      members = ledgerState.dormDetail[bill.dormId].members || [];
    } catch (err) { members = []; }

    const payerOptions = members.map((mm) =>
      '<option value="' + esc(mm.userId) + '"' + (bill.payerId === mm.userId ? ' selected' : '') + '>' +
      esc(mm.nickname || mm.email) + (mm.isLeader ? '（宿舍长）' : '') + '</option>').join('');
    const categoryOptions = ['', 'water_electricity', 'rent', 'daily', 'meal', 'other'].map((key) =>
      '<option value="' + esc(key) + '"' + (bill.category === key ? ' selected' : '') + '>' +
      esc(key ? (CATEGORY_LABELS[key] || key) : '未分类') + '</option>').join('');

    const head = '<div class="detail-head">' +
      '<span class="detail-amount">' + esc(money(bill.amountMinor, bill.currency)) + '</span>' +
      (bill.status === 'revoked' ? '<span class="tag tag-bad">已作废</span>' : '<span class="tag tag-ok">正常</span>') +
      (bill.modified ? '<span class="tag tag-warn">改过</span>' : '<span class="tag">原始</span>') +
      '<span class="tag tag-mono">v' + esc(bill.version) + '</span>' +
      (bill.verifyValid ? '<span class="tag tag-ok">链自洽</span>' : '<span class="tag tag-bad">链断在 v' + esc(bill.verifyBrokenAt) + '</span>') +
      '<span class="spacer" style="flex:1"></span>' +
      '<span class="card-hint mono">' + esc(bill.dormUid) + ' ' + esc(bill.dormName) + '</span>' +
      '</div>';

    const info = '<div class="info-list">' +
      infoRow('账单 ID', bill.id, true) +
      infoRow('说明', bill.note || '—') +
      infoRow('付款人', bill.payerName) +
      infoRow('发生时间', fmtDateTime(bill.occurredAt)) +
      infoRow('创建 / 更新', fmtDateTime(bill.createdAt) + ' / ' + fmtDateTime(bill.updatedAt)) +
      infoRow('链头哈希', bill.headHash || '—', true) +
      infoRow('后台改动', (bill.adminPatchCount || 0) + ' 次' +
        (bill.adminEditedAt ? '（最近 ' + fmtDateTime(bill.adminEditedAt) + '）' : '')) +
      '</div>';

    const editForm = '<div class="section-title">后台改账 <span class="spacer"></span>' +
      '<span class="card-hint">追加 admin_edit commit，链仍然自洽</span></div>' +
      '<div class="form-grid is-3">' +
        field('金额（元）', textInput('amount', moneyInput(bill.amountMinor), { type: 'number', step: '0.01', min: 0.01 })) +
        field('币种', '<div class="select"><select name="currency">' +
          ['CNY', 'USD', 'HKD'].map((c) => '<option value="' + c + '"' + (bill.currency === c ? ' selected' : '') + '>' +
            c + '</option>').join('') + '</select>' + icon('chevron-down', 'select-caret') + '</div>') +
        field('类别', '<div class="select"><select name="category">' + categoryOptions + '</select>' +
          icon('chevron-down', 'select-caret') + '</div>') +
        field('说明', textInput('note', bill.note)) +
        field('发生时间', textInput('occurredAt', toLocalInput(bill.occurredAt), { type: 'datetime-local' })) +
        field('付款人', '<div class="select"><select name="payerId">' + payerOptions + '</select>' +
          icon('chevron-down', 'select-caret') + '</div>') +
        field('状态', '<div class="select"><select name="status">' +
          '<option value="active"' + (bill.status === 'active' ? ' selected' : '') + '>正常</option>' +
          '<option value="revoked"' + (bill.status === 'revoked' ? ' selected' : '') + '>已作废</option>' +
          '</select>' + icon('chevron-down', 'select-caret') + '</div>') +
        field('标签（逗号分隔）', textInput('tags', (bill.tags || []).join(', '),
          { placeholder: '例如 待复核, 已对账' })) +
        field('修改理由', textInput('reason', '', { placeholder: '会写进 commit 与运营审计' })) +
      '</div>' +
      '<div class="form-actions"><span class="card-hint">当前版本 v' + esc(bill.version) + ' · 保存时以此做乐观锁</span>' +
        '<span class="spacer"></span>' +
        '<button class="btn btn-sm" type="button" data-bill-tags">只改标签</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-bill-save>' + icon('save') + '保存改动</button>' +
        (bill.status === 'revoked'
          ? '<button class="btn btn-sm" type="button" data-bill-restore>撤销作废</button>'
          : '<button class="btn btn-sm btn-danger" type="button" data-bill-revoke>作废</button>') +
      '</div>';

    const commits = (bill.commits || []).map((c) => commitCard(bill, c)).join('');

    m.root.querySelector('.modal-title').textContent = (bill.note || '账单详情') + ' · ' + bill.id;
    m.root.querySelector('.modal-sub').textContent =
      'v' + bill.version + ' · ' + (bill.status === 'revoked' ? '已作废' : '正常') +
      (bill.modified ? ' · 修改过' : '') + ' · ' + bill.commits.length + ' 个 commit';
    m.root.querySelector('.modal-body').innerHTML =
      head + info +
      '<div class="section-title">版本链（commits） <span class="spacer"></span>' +
        '<span class="card-hint">后台改账 = 追加 commit；「重写」才会改历史快照</span></div>' +
      '<div class="commit-list">' + (commits || emptyHtml('没有 commit', '数据异常', 'alert')) + '</div>' +
      editForm;

    wireBillModal(view, m, bill);
  }

  function commitCard(bill, c) {
    const origin = c.origin === 'admin'
      ? '<span class="tag tag-bad">后台</span>'
      : '<span class="tag">客户端</span>';
    const rewritten = c.rewritten ? '<span class="tag tag-warn">已重写</span>' : '';
    const snap = c.snapshot || {};
    return '<div class="commit' + (c.rewritten ? ' is-rewritten' : '') + '">' +
      '<div class="commit-head">' +
        '<span class="tag tag-mono">v' + esc(c.version) + '</span>' +
        '<span class="tag tag-accent">' + esc(c.op) + '</span>' + origin + rewritten +
        '<span class="cell-strong">' + esc(c.authorName) + '</span>' +
        '<span class="dim">' + esc(fmtDateTime(c.createdAt)) + '</span>' +
        '<span class="commit-hash mono" title="' + esc(c.hash) + '">' + esc(shortHash(c.hash)) + '</span>' +
        '<span class="commit-actions">' +
          '<button class="btn btn-sm" type="button" data-rewrite="' + esc(c.version) + '">重写此版</button>' +
        '</span>' +
      '</div>' +
      (c.reason ? '<div class="commit-fields">理由：' + esc(c.reason) + '</div>' : '') +
      (c.fields && c.fields.length ? '<div class="commit-fields">变更字段：' + esc(c.fields.join(', ')) + '</div>' : '') +
      '<div class="commit-snap">' +
        '<span>金额 <b>' + esc(money(snap.amountMinor, snap.currency)) + '</b></span>' +
        '<span>说明 <b>' + esc(snap.note || '—') + '</b></span>' +
        '<span>时间 <b>' + esc(fmtDateTime(snap.occurredAt)) + '</b></span>' +
      '</div>' +
      '<div class="mt2" data-rewrite-form="' + esc(c.version) + '" hidden></div>' +
    '</div>';
  }

  function wireBillModal(view, m, bill) {
    const root = m.root;
    const body = $x('.modal-body', root);

    const readEdit = () => ({
      expectedVersion: bill.version,
      amountMinor: Math.round((parseFloat(formValue(body, 'amount')) || 0) * 100),
      currency: formValue(body, 'currency'),
      note: formValue(body, 'note'),
      occurredAt: fromLocalInput(formValue(body, 'occurredAt')) || null,
      payerId: formValue(body, 'payerId'),
      category: formValue(body, 'category'),
      status: formValue(body, 'status'),
      tags: String(formValue(body, 'tags') || '').split(',').map((s) => s.trim()).filter(Boolean),
      reason: formValue(body, 'reason') || '',
    });

    const save = $x('[data-bill-save]', root);
    if (save) {
      save.addEventListener('click', () => {
        busy(save, true, '保存中…');
        act(async () => {
          try {
            const updated = await apiSend('PATCH', API + '/admin/expenses/' + encodeURIComponent(bill.id), readEdit());
            toast('已追加 admin_edit（v' + updated.version + '）', 'success');
            await refreshLedger(view, bill.dormId);
            await paintBillModal(view, m, updated);
            busy(save, false);
          } catch (err) {
            busy(save, false);
            toast(errorDetail(err), 'error');
          }
        });
      });
    }

    const tagsBtn = $x('[data-bill-tags]', root);
    if (tagsBtn) {
      tagsBtn.addEventListener('click', () => {
        busy(tagsBtn, true, '保存中…');
        act(async () => {
          try {
            const updated = await apiSend('POST', API + '/admin/expenses/' + encodeURIComponent(bill.id) + '/tags', {
              tags: String(formValue(body, 'tags') || '').split(',').map((s) => s.trim()).filter(Boolean),
              reason: formValue(body, 'reason') || '后台更新标签',
            });
            toast('标签已更新（不动版本链）', 'success');
            await refreshLedger(view, bill.dormId);
            await paintBillModal(view, m, updated);
            busy(tagsBtn, false);
          } catch (err) {
            busy(tagsBtn, false);
            toast(errorDetail(err), 'error');
          }
        });
      });
    }

    const revoke = $x('[data-bill-revoke]', root);
    if (revoke) {
      revoke.addEventListener('click', () => {
        act(async () => {
          const ok = await confirmAction({
            title: '作废账单',
            message: '追加一版 admin_revoke commit，账单不再计入统计，历史全部保留。',
            confirmText: '作废',
            danger: true,
          });
          if (!ok) return;
          const updated = await apiSend('POST', API + '/admin/expenses/' + encodeURIComponent(bill.id) + '/revoke', {
            reason: formValue(body, 'reason') || '后台作废',
          });
          toast('已作废（v' + updated.version + '）', 'success');
          await refreshLedger(view, bill.dormId);
          await paintBillModal(view, m, updated);
        });
      });
    }
    const restore = $x('[data-bill-restore]', root);
    if (restore) {
      restore.addEventListener('click', () => {
        act(async () => {
          const updated = await apiSend('POST', API + '/admin/expenses/' + encodeURIComponent(bill.id) + '/restore', {
            reason: formValue(body, 'reason') || '后台撤销作废',
          });
          toast('已撤销作废（v' + updated.version + '）', 'success');
          await refreshLedger(view, bill.dormId);
          await paintBillModal(view, m, updated);
        });
      });
    }

    $$x('[data-rewrite]', root).forEach((btn) => {
      btn.addEventListener('click', () => {
        const version = btn.getAttribute('data-rewrite');
        const holder = $x('[data-rewrite-form="' + version + '"]', root);
        if (!holder) return;
        if (!holder.hidden) { holder.hidden = true; return; }
        holder.hidden = false;
        const commit = (bill.commits || []).find((c) => String(c.version) === String(version));
        const snap = (commit && commit.snapshot) || {};
        holder.innerHTML = '<div class="inline-note">' + icon('alert') +
          '<div>重写会改掉这一版的历史快照，并从这一版开始重算整条链（<code>verify</code> 仍通过，但原始值不再可恢复）。必须写理由。</div></div>' +
          '<div class="form-grid is-3">' +
            field('金额（元）', textInput('rw_amount_' + version, moneyInput(snap.amountMinor), { type: 'number', step: '0.01' })) +
            field('币种', '<div class="select"><select name="rw_currency_' + version + '">' +
              ['CNY', 'USD', 'HKD'].map((c) => '<option value="' + c + '"' + (snap.currency === c ? ' selected' : '') + '>' +
                c + '</option>').join('') + '</select>' + icon('chevron-down', 'select-caret') + '</div>') +
            field('说明', textInput('rw_note_' + version, snap.note)) +
            field('发生时间', textInput('rw_occurredAt_' + version, toLocalInput(snap.occurredAt), { type: 'datetime-local' })) +
            field('理由（必填）', textInput('rw_reason_' + version, '', { placeholder: '为什么要改历史' })) +
          '</div>' +
          '<div class="form-actions"><span class="spacer"></span>' +
            '<button class="btn btn-sm btn-danger" type="button" data-do-rewrite="' + esc(version) + '">确认重写 v' + esc(version) + '</button>' +
          '</div>';
        $x('[data-do-rewrite="' + version + '"]', holder).addEventListener('click', () => {
          act(async () => {
            const ok = await confirmAction({
              title: '重写 v' + version + ' 并重算整链',
              message: '该操作会改变历史快照，链会重算并打上「链已重写」标签。审计会记录改动前后。',
              confirmText: '确认重写',
              danger: true,
            });
            if (!ok) return;
            try {
              const updated = await apiSend('POST', API + '/admin/expenses/' + encodeURIComponent(bill.id) + '/rewrite', {
                version: Number(version),
                amountMinor: Math.round((parseFloat(formValue(holder, 'rw_amount_' + version)) || 0) * 100),
                currency: formValue(holder, 'rw_currency_' + version),
                note: formValue(holder, 'rw_note_' + version),
                occurredAt: fromLocalInput(formValue(holder, 'rw_occurredAt_' + version)) || null,
                reason: formValue(holder, 'rw_reason_' + version),
              });
              toast('已重写 v' + version + ' 并重算整链', 'success');
              await refreshLedger(view, bill.dormId);
              await paintBillModal(view, m, updated);
            } catch (err) {
              toast(errorDetail(err), 'error');
            }
          });
        });
      });
    });
  }

  async function refreshLedger(view, dormId) {
    const [data, ops] = await Promise.all([
      api(API + '/admin/ledger'),
      api(API + '/admin/audit-ops?limit=20'),
      dormId ? loadDormBills(dormId) : Promise.resolve(null),
    ]);
    ledgerState.data = data;
    ledgerState.ops = ops.items || [];
    if (dormId) ledgerState.open[dormId] = true;
    if (routeId() === 'ledger') paintLedger(view);
  }

  async function renderLedger(view, token) {
    view.innerHTML = skeletonCards(4) + skeletonTable(6, 6);
    const [data, ops] = await Promise.all([
      api(API + '/admin/ledger'),
      api(API + '/admin/audit-ops?limit=20'),
    ]);
    if (token !== viewToken) return;
    ledgerState.data = data;
    ledgerState.ops = ops.items || [];
    // 深链接：#/ledger?dorm=<id> 直接展开某个宿舍
    const hash = String(location.hash || '');
    const match = hash.match(/[?&]dorm=([^&]+)/);
    const target = match ? decodeURIComponent(match[1]) : '';
    if (target && (data.dorms || []).some((x) => x.dormId === target)) {
      ledgerState.open[target] = true;
      await loadDormBills(target);
      if (token !== viewToken) return;
    }
    paintLedger(view);
  }

  /* ══════════════════════════════════════════════════════════════════════
     03.5 页面：终端（服务端容器内的 shell）
     ══════════════════════════════════════════════════════════════════════ */

  const termState = {
    info: null,
    cwd: '',
    blocks: [],
    history: [],
    cursor: -1,
    busy: false,
  };

  const TERM_MAX_BLOCKS = 80;

  function shellQuote(path) {
    return '"' + String(path || '').replace(/"/g, '\\"') + '"';
  }

  function termPrompt() {
    const info = termState.info || {};
    return (info.user || 'user') + '@' + (info.hostname || 'host') + ':' + termState.cwd + '$';
  }

  function termBlockHtml(b) {
    const cls = b.err ? ' has-err' : '';
    const out = (b.out || '') + (b.err ? (b.out ? '\n' : '') + b.err : '');
    return '<div class="term-block' + cls + '">' +
      '<div class="term-cmd"><span class="term-prompt">' + esc(termPromptFor(b.cwd)) + '</span>' +
      '<span class="term-cmd-text">' + esc(b.cmd) + '</span>' +
      '<span class="term-meta">' + (b.pending ? '运行中…' : 'exit ' + b.code + ' · ' + b.ms + 'ms') + '</span></div>' +
      (out ? '<pre class="term-out">' + esc(b.truncated ? out + '\n[输出已截断]' : out) + '</pre>' : '') +
      '</div>';
  }

  function termPromptFor(cwd) {
    const info = termState.info || {};
    return (info.user || 'user') + '@' + (info.hostname || 'host') + ':' + (cwd || termState.cwd) + '$';
  }

  function paintTerminal(view) {
    const info = termState.info || {};
    const examples = (info.examples || []).map((e) =>
      '<button class="chip" type="button" data-term-example="' + esc(e.command) + '" title="' + esc(e.desc) + '">' +
      esc(e.command) + '</button>').join('');
    const blocks = termState.blocks.slice(-TERM_MAX_BLOCKS).map(termBlockHtml).join('');

    view.innerHTML =
      '<div class="kpi-grid">' +
        statCard('terminal', '终端', (info.shell || '—'), (info.shellPath || '') + ' · ' + (info.containerized ? '容器内' : '宿主机'), true) +
        statCard('user', '用户', info.user || '—', info.hostname || '—', true) +
        statCard('doc', '当前目录', info.cwd || termState.cwd || '—', 'cd 会跨命令保留', true) +
      '</div>' +
      '<section class="card">' +
        '<div class="card-head"><span class="card-title">命令快捷方式</span>' +
          '<span class="card-hint">' + esc(info.osPretty || '') + '</span></div>' +
        '<div class="card-pad"><div class="chips">' + (examples || '<span class="dim">没有示例</span>') + '</div>' +
          '<p class="field-hint mt2">终端连的是<b>服务端容器里的 shell</b>（不是宿主机的 Docker CLI）。' +
          '每条命令独立进程，<code>cwd</code> 保留、环境变量不保留；输出上限 200 000 字符，超时 10 秒。</p>' +
        '</div>' +
      '</section>' +
      '<section class="card term-card">' +
        '<div class="card-head"><span class="card-title">终端</span>' +
          '<span class="card-hint">' + esc((info.user || '') + '@' + (info.hostname || '') + ' · ' + (info.shell || '')) + '</span>' +
          '<button class="btn btn-sm" type="button" data-term-clear style="margin-left:auto">' + icon('ban') + '清屏</button>' +
        '</div>' +
        '<div class="term" data-term>' +
          '<div class="term-body" data-term-body>' +
            (blocks || '<div class="term-hint">输入命令后回车执行。<br>刷新页面会清空输出；历史命令可在后台操作记录（admin_audit.json）里查。</div>') +
          '</div>' +
          '<div class="term-inputrow">' +
            '<span class="term-prompt" data-term-prompt>' + esc(termPrompt()) + '</span>' +
            '<input class="term-input" data-term-input type="text" autocomplete="off" spellcheck="false" ' +
              'aria-label="终端命令" placeholder="ls -la">' +
          '</div>' +
        '</div>' +
      '</section>';

    const input = $x('[data-term-input]', view);
    if (input) {
      input.addEventListener('keydown', (ev) => {
        if (ev.key === 'Enter') {
          ev.preventDefault();
          runTerm(view, input.value);
        } else if (ev.key === 'ArrowUp') {
          ev.preventDefault();
          if (!termState.history.length) return;
          termState.cursor = termState.cursor < 0 ? termState.history.length - 1 : Math.max(0, termState.cursor - 1);
          input.value = termState.history[termState.cursor] || '';
        } else if (ev.key === 'ArrowDown') {
          ev.preventDefault();
          if (termState.cursor < 0) return;
          termState.cursor = Math.min(termState.history.length - 1, termState.cursor + 1);
          input.value = termState.history[termState.cursor] || '';
        } else if (ev.key === 'l' && (ev.ctrlKey || ev.metaKey)) {
          ev.preventDefault();
          termState.blocks = [];
          paintTerminal(view);
        }
      });
      input.focus();
    }
    $x('[data-term-clear]', view).addEventListener('click', () => {
      termState.blocks = [];
      paintTerminal(view);
    });
    $$x('[data-term-example]', view).forEach((chip) => {
      chip.addEventListener('click', () => runTerm(view, chip.getAttribute('data-term-example')));
    });
    wireAvatars(view);
  }

  function runTerm(view, raw) {
    const cmd = String(raw || '').trim();
    if (!cmd || termState.busy) return;
    termState.busy = true;
    termState.history.push(cmd);
    termState.cursor = -1;
    const block = { cmd: cmd, out: '', err: '', code: 0, ms: 0, cwd: termState.cwd, pending: true, truncated: false };
    termState.blocks.push(block);
    paintTerminal(view);
    const input = $x('[data-term-input]', view);
    if (input) input.value = '';

    Promise.resolve().then(async () => {
      try {
        const r = await apiSend('POST', API + '/admin/terminal/exec', {
          cmd: cmd,
          cwd: termState.cwd,
          timeoutMs: 15000,
        });
        block.out = r.stdout || '';
        block.err = r.stderr || '';
        block.code = r.exitCode;
        block.ms = r.durationMs;
        block.truncated = r.truncated;
        block.cwd = r.cwd || termState.cwd;
        block.pending = false;
        termState.cwd = block.cwd;
        if (termState.info) termState.info.cwd = termState.cwd;
      } catch (err) {
        block.pending = false;
        block.err = errorDetail(err);
        block.code = 1;
      }
      termState.busy = false;
      if (routeId() !== 'terminal') return;
      paintTerminal(view);
      const body = $x('[data-term-body]', view);
      if (body) body.scrollTop = body.scrollHeight;
      const nextInput = $x('[data-term-input]', view);
      if (nextInput) nextInput.focus();
    });
  }

  async function renderTerminal(view, token) {
    view.innerHTML = skeletonCards(2) + skeletonTable(2, 3);
    termState.blocks = [];
    termState.busy = false;
    const info = await api(API + '/admin/terminal');
    if (token !== viewToken) return;
    termState.info = info;
    termState.cwd = info.cwd;
    // 深链接：#/terminal?cwd=<dir> —— 从概览/系统页点目录过来时切到那个目录
    const match = String(location.hash || '').match(/[?&]cwd=([^&]+)/);
    if (match) {
      const target = decodeURIComponent(match[1]);
      if (target && target !== termState.cwd) {
        try {
          const r = await apiSend('POST', API + '/admin/terminal/exec', {
            cmd: 'cd ' + shellQuote(target),
            cwd: termState.cwd,
          });
          if (token !== viewToken) return;
          termState.cwd = r.cwd || termState.cwd;
          termState.info.cwd = termState.cwd;
        } catch (err) {
          toast(errorDetail(err), 'error');
        }
      }
    }
    paintTerminal(view);
    const input = $x('[data-term-input]', view);
    if (input) input.focus();
  }

  /* ══════════════════════════════════════════════════════════════════════
     03.4 系统：清空所有数据（P18.1，侧栏最下面那个按钮）

     两步确认：先看「将要清掉多少」，再手打 RESET。
     清完不重启服务端（每个 store 都有 reset()，内存与文件一起清）。
     ══════════════════════════════════════════════════════════════════════ */

  function openResetModal() {
    act(async () => {
      const preview = await api(API + '/admin/reset/preview');
      const p = preview || {};
      const stat = (k, v) => '<div class="reset-stat"><div class="k">' + esc(k) + '</div>' +
        '<div class="v">' + esc(fmtInt(v || 0)) + '</div></div>';

      const m = openModal({
        title: '清空所有数据',
        subtitle: '把服务端恢复成刚部署的样子（不会重启，也不需要重启）',
        wide: true,
        body:
          '<div class="reset-warn">' +
            '<b>这是不可逆操作。</b>账号 / 宿舍 / 账单与版本链 / 宿舍审计 / 上传的文件与头像 / 邮箱验证码与日志，' +
            '都会被清空 —— 清完之后客户端全部要重新注册、重新建宿舍。' +
            '<br>保留：' + esc(p.keptHint || '后台管理员账号、SMTP 配置与邮件模板、secret.key') + '。' +
          '</div>' +
          '<div class="reset-stats">' +
            stat('账号', p.users) + stat('宿舍', p.dorms) + stat('账单', p.expenses) +
            stat('宿舍审计', p.dormEvents) + stat('文件', p.files) + stat('邮箱记录', p.mailEntries) +
          '</div>' +
          checkRow('resetReleases', '连客户端更新一起清', '勾上会删掉已发布的版本与 APK（之后客户端查不到更新）', false) +
          checkRow('resetAudit', '连运营审计一起清', '默认勾选：它记录的就是马上要被清掉的那些操作', true) +
          '<div class="field mt2"><span class="field-label">确认词 <span class="req">*</span></span>' +
            '<input class="input mono" type="text" name="resetConfirm" placeholder="在这里手打 RESET" autocomplete="off" spellcheck="false">' +
            '<span class="field-hint">必须手打 <code class="mono">RESET</code>（大小写都行），防止误点。</span>' +
          '</div>',
        footer: '<span class="spacer"></span>' +
          '<button class="btn btn-sm" type="button" data-cancel>取消</button>' +
          '<button class="btn btn-sm btn-danger" type="button" data-reset-go>清空所有数据</button>',
      });

      $x('[data-cancel]', m.root).addEventListener('click', m.close);
      const go = $x('[data-reset-go]', m.root);
      go.addEventListener('click', () => act(async () => {
        const confirm = String(formValue(m.root, 'resetConfirm') || '').trim();
        if (confirm.toUpperCase() !== 'RESET') {
          toast('请先手打 RESET 再点确认', 'info');
          return;
        }
        busy(go, true, '清空中…');
        try {
          const res = await apiSend('POST', API + '/admin/reset', {
            confirm: confirm,
            includeAppReleases: !!formValue(m.root, 'resetReleases'),
            includeAdminAudit: !!formValue(m.root, 'resetAudit'),
          });
          m.close();
          toast(res.message || '已清空', 'success');
          /* 数据全没了：直接回概览重新拉一遍计数 */
          location.hash = '#/overview';
          renderCurrent();
        } finally {
          busy(go, false);
        }
      }));
    });
  }

  const resetBtn = $x('#btnReset');
  if (resetBtn) resetBtn.addEventListener('click', openResetModal);

  /* ══════════════════════════════════════════════════════════════════════
     03.5 页面：客户端更新（P18）

     三件事都在这一页：版本管理（登记 / 上传 APK / 强制更新 / 下线）、
     更新策略（开关 / 下载入口 / 最低支持版本）、GitHub Actions 一键构建。
     ══════════════════════════════════════════════════════════════════════ */

  const appState = { data: null, builds: null };

  const channelLabel = (ch) => (ch === 'beta' ? '测试版' : '稳定版');

  /** 上传 APK 的 PUT：原始字节（不是 multipart，也不走 JSON base64） */
  async function putApkBytes(url, file) {
    let res;
    try {
      res = await fetch(url, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/octet-stream', Accept: 'application/json' },
        credentials: 'same-origin',
        body: file,
      });
    } catch (err) {
      throw new ApiError('上传失败：' + (err && err.message ? err.message : '网络错误'));
    }
    const text = await res.text();
    let env = null;
    try { env = text ? JSON.parse(text) : null; } catch (e) { env = null; }
    if (!res.ok || !env || env.code !== 0) {
      throw new ApiError((env && env.message) || ('HTTP ' + res.status));
    }
    return env.data;
  }

  async function renderAppUpdate(view, token) {
    view.innerHTML = skeletonCards(3) + skeletonTable(6, 4);
    const data = await api(API + '/admin/app');
    if (token !== viewToken) return;
    appState.data = data;
    appState.builds = null;
    paintAppUpdate(view);
    /* 构建记录单独拉：GitHub 慢或没配置都不该拖住整页 */
    api(API + '/admin/app/builds')
      .then((res) => {
        if (appState.data !== data) return;
        appState.builds = res;
        const host = $x('#buildRuns', view);
        if (host) paintBuildRuns(host);
      })
      .catch((err) => {
        if (appState.data !== data) return;
        appState.builds = { configured: !!data.githubReady, message: errorDetail(err), runs: [] };
        const host = $x('#buildRuns', view);
        if (host) paintBuildRuns(host);
      });
  }

  function paintBuildRuns(host) {
    const b = appState.builds || { configured: false, message: '加载中…', runs: [] };
    if (!b.configured && !(b.runs || []).length) {
      host.innerHTML = '<p class="field-hint">' + esc(b.message || '还没有构建记录') + '</p>';
      return;
    }
    const runs = b.runs || [];
    if (!runs.length) {
      host.innerHTML = '<p class="field-hint">' + esc(b.message || '还没有构建记录（点右上角「立即构建」触发一次）') + '</p>';
      return;
    }
    host.innerHTML = runs.map((run) => {
      const tone = run.conclusion === 'success' ? 'tag-ok'
        : run.conclusion === 'failure' ? 'tag-bad'
          : run.status === 'in_progress' || run.status === 'queued' ? 'tag-warn' : '';
      const label = run.conclusion
        ? ({ success: '成功', failure: '失败', cancelled: '已取消', skipped: '跳过' }[run.conclusion] || run.conclusion)
        : (run.status === 'in_progress' ? '构建中' : run.status === 'queued' ? '排队中' : run.status || '—');
      return '<div class="kv-row">' +
        '<span><span class="tag ' + tone + '">' + esc(label) + '</span> ' +
        '<span class="mono">' + esc(run.branch || '—') + '</span></span>' +
        '<span class="muted">' + esc(fmtDateTime(run.createdAt)) + '</span>' +
        (run.url ? '<a class="link" href="' + esc(run.url) + '" target="_blank" rel="noopener">打开</a>' : '') +
        '</div>';
    }).join('');
  }

  function appReleaseRow(rel) {
    const tags = [];
    tags.push('<span class="tag' + (rel.published ? ' tag-ok' : '') + '">' + (rel.published ? '已发布' : '草稿') + '</span>');
    tags.push('<span class="tag tag-mono">' + esc(channelLabel(rel.channel)) + '</span>');
    if (rel.forceUpdate) tags.push('<span class="tag tag-bad">强制更新</span>');
    if (rel.hasApk) tags.push('<span class="tag tag-accent">APK ' + esc(fmtBytes(rel.apkBytes)) + '</span>');
    if (rel.externalUrl) tags.push('<span class="tag tag-warn">外部链接</span>');
    if (!rel.hasApk && !rel.externalUrl) tags.push('<span class="tag">无安装包</span>');

    return '<tr>' +
      '<td><span class="apk-ver-sm">' + esc(rel.versionName) + '</span></td>' +
      '<td class="col-num mono">' + esc(rel.versionCode) + '</td>' +
      '<td><div class="tag-row">' + tags.join('') + '</div></td>' +
      '<td class="cell-trunc"><span class="rel-url" title="' + esc(rel.downloadUrl || '') + '">' +
        (rel.downloadUrl ? esc(rel.downloadUrl) : '<span class="dim">—</span>') + '</span></td>' +
      '<td class="nowrap mono cell-sub">' + esc(rel.publishedAt ? fmtDateTime(rel.publishedAt) : fmtDateTime(rel.createdAt)) + '</td>' +
      '<td class="col-right nowrap">' +
        '<button class="btn btn-sm" type="button" data-upload="' + esc(rel.id) + '">上传 APK</button> ' +
        '<button class="btn btn-sm" type="button" data-edit="' + esc(rel.id) + '">改</button> ' +
        '<button class="btn btn-sm" type="button" data-publish="' + esc(rel.id) + '" data-on="' + (rel.published ? '1' : '0') + '">' +
          (rel.published ? '下线' : '发布') + '</button> ' +
        '<button class="btn btn-sm" type="button" data-force="' + esc(rel.id) + '" data-on="' + (rel.forceUpdate ? '1' : '0') + '">' +
          (rel.forceUpdate ? '取消强制' : '强制') + '</button> ' +
        '<button class="btn btn-sm" type="button" data-copy="' + esc(rel.downloadUrl || '') + '">复制链接</button> ' +
        '<button class="btn btn-sm btn-danger" type="button" data-del="' + esc(rel.id) + '">删除</button>' +
      '</td>' +
    '</tr>';
  }

  function paintAppUpdate(view) {
    const d = appState.data || {};
    const releases = d.releases || [];
    const latest = releases.find((r) => r.published) || null;
    const publishedCount = releases.filter((r) => r.published).length;
    const forceCount = releases.filter((r) => r.forceUpdate && r.published).length;

    const heroNotes = latest
      ? '<div class="apk-split">' +
          '<div><div class="apk-label">中文说明</div><div class="rel-notes">' +
            (latest.notesZh ? esc(latest.notesZh) : '<span class="dim">没写</span>') + '</div></div>' +
          '<div><div class="apk-label">English notes</div><div class="rel-notes">' +
            (latest.notesEn ? esc(latest.notesEn) : '<span class="dim">empty</span>') + '</div></div>' +
        '</div>'
      : '<p class="muted">还没有发布任何版本。先在下面「登记版本」，再给它传一个 APK（或填外部下载链接）。</p>';

    view.innerHTML = `
      <div class="grid-3">
        ${statCard('download', '当前发布', latest ? latest.versionName : '—',
          latest ? 'versionCode ' + latest.versionCode + ' · ' + channelLabel(latest.channel) : '还没有发布版本')}
        ${statCard('alert', '更新提示', d.enabled ? '已开启' : '已关闭',
          d.enabled ? '客户端启动时会查一次' : 'enabled=false，客户端不会提示更新')}
        ${statCard('check', '版本规模', fmtInt(releases.length) + ' 个',
          fmtInt(publishedCount) + ' 个已发布 · ' + fmtInt(forceCount) + ' 个强制')}
      </div>

      <section class="card apk-hero">
        <div class="card-head">
          <span class="card-title">${latest ? '当前发布 · ' + esc(latest.versionName) : '当前没有发布中的版本'}</span>
          <span class="card-hint">客户端 GET /api/v1/app/update 拿到的就是这一条</span>
        </div>
        <div class="card-pad">
          ${latest
            ? '<div class="apk-hero-top">' +
                '<div><div class="apk-ver">' + esc(latest.versionName) + '</div>' +
                '<div class="apk-meta">versionCode ' + esc(latest.versionCode) + ' · ' +
                  esc(channelLabel(latest.channel)) + ' · ' +
                  (latest.apkBytes ? fmtBytes(latest.apkBytes) : '外部链接') + '</div></div>' +
                '<div class="tag-row">' +
                  (latest.forceUpdate ? '<span class="tag tag-bad">强制更新</span>' : '<span class="tag tag-ok">可选更新</span>') +
                  (d.minSupportedVersionCode ? '<span class="tag tag-warn">最低 code ' + esc(d.minSupportedVersionCode) + '</span>' : '') +
                '</div>' +
              '</div>' +
              '<div class="apk-url"><code class="mono">' + esc(latest.downloadUrl || '（没有下载地址）') + '</code>' +
                '<button class="btn btn-sm" type="button" data-copy="' + esc(latest.downloadUrl || '') + '">复制</button>' +
                '<button class="btn btn-sm" type="button" id="appPreview">预览客户端返回</button>' +
              '</div>'
            : '<p class="muted">先登记一个版本，客户端才会看到更新。</p>'}
          ${heroNotes}
          <div id="appPreviewBox" class="mt2" hidden></div>
        </div>
      </section>

      <div class="grid-2">
        <section class="card">
          <div class="card-head"><span class="card-title">更新设置</span>
            <span class="card-hint">关掉开关 = 客户端彻底不提示更新</span></div>
          <div class="card-pad">
            ${checkRow('appEnabled', '开启更新检查', '关闭后 GET /app/update 返回 enabled=false', !!d.enabled)}
            ${field('下载入口前缀（留空 = 用本服务端）', textInput('appEndpoint', d.endpointUrl || '', {
              mono: true,
              placeholder: d.serverOrigin || 'http://192.168.1.20:8080',
            }), '填 CDN 或 https 域名时会替换下载地址前缀；不填就是本机 /api/v1/app/download/...')}
            <div class="field mt2">
              <span class="field-label">最低支持的 versionCode</span>
              <input class="input mono" type="number" min="0" name="appMinCode" value="${esc(d.minSupportedVersionCode || 0)}">
              <span class="field-hint">低于这个值的客户端一律强制更新（0 = 不限制）。比「强制更新」更硬。</span>
            </div>
            <div class="form-actions">
              <span class="muted mono">${esc(d.effectiveEndpoint || '')}</span>
              <span class="spacer"></span>
              <button class="btn btn-sm btn-primary" type="button" id="appSave">保存设置</button>
            </div>
          </div>
        </section>

        <section class="card">
          <div class="card-head"><span class="card-title">GitHub 构建</span>
            <span class="card-hint">${d.githubReady ? '已配置 · 可一键出包' : '未配置'}</span></div>
          <div class="card-pad">
            <div class="kv-row"><span class="muted">仓库</span><span class="mono">${esc(d.githubRepo || '—')}</span></div>
            <div class="kv-row"><span class="muted">工作流</span><span class="mono">${esc(d.githubWorkflow || '—')}</span></div>
            <div class="kv-row"><span class="muted">分支</span><span class="mono">${esc(d.githubRef || '—')}</span></div>
            <div class="kv-row"><span class="muted">上次触发</span><span>${esc(d.lastBuildAt ? fmtDateTime(d.lastBuildAt) + ' · ' + (d.lastBuildRef || '') : '—')}</span></div>
            ${d.githubReady
              ? '<p class="field-hint">点「立即构建」就在 GitHub 上跑 <code class="mono">.github/workflows/' +
                  esc(d.githubWorkflow) + '</code>。下面这些格子留空 = 用仓库里的值；填了就覆盖这一次构建' +
                  '（版本号 / 包名 / 应用名 / 图标都能临时改，不用改代码）。</p>' +
                '<div class="grid-2 mt2">' +
                  field('版本名', textInput('buildName', '', { placeholder: '留空 = 仓库 versionName' })) +
                  field('versionCode', textInput('buildCode', '', { type: 'number', mono: true, min: 1 })) +
                '</div>' +
                '<div class="grid-2 mt2">' +
                  field('包名 applicationId', textInput('buildAppId', '', {
                    mono: true, placeholder: '留空 = 仓库 applicationId（例 com.kernixdev.conest.beta）',
                  })) +
                  field('应用名', textInput('buildAppName', '', { placeholder: '留空 = CoNest' })) +
                '</div>' +
                '<div class="field mt2"><span class="field-label">应用图标 URL</span>' +
                  '<input class="input mono" type="text" name="buildIcon" placeholder="https://…/icon.png 或 data:image/png;base64,…">' +
                  '<span class="field-hint">构建时替换桌面图标：自动缩放并居中裁成 432×432 的 PNG（四周留安全区）。</span></div>' +
                checkRow('buildPublish', '构建后发 GitHub Release', '勾上会顺手建/更新 Release 并挂上 APK', false) +
                '<div class="form-actions"><span class="spacer"></span>' +
                  '<button class="btn btn-sm btn-primary" type="button" id="appBuild">立即构建</button></div>'
              : '<p class="field-hint mt2">没配置也能用：直接在本页登记版本 + 上传 APK。' +
                  '要一键构建，给服务端加 <code class="mono">CONEST_GITHUB_REPO=owner/repo</code> 与 ' +
                  '<code class="mono">CONEST_GITHUB_TOKEN=ghp_…</code>（token 需要 workflow 权限）后重启。</p>'}
            <div id="buildRuns" class="mt2"><div class="sk sk-line" style="height:40px"></div></div>
          </div>
        </section>
      </div>

      <section class="card">
        <div class="card-head"><span class="card-title">登记新版本</span>
          <span class="card-hint">先登记，再给它上传 APK（也可以只填外部下载链接）</span></div>
        <div class="card-pad">
          <div class="grid-3">
            ${field('版本名 *', textInput('relName', '', { placeholder: '例如 1.1.0' }))}
            <div class="field">
              <span class="field-label">versionCode <span class="req">*</span></span>
              <input class="input mono" type="number" min="1" name="relCode" placeholder="例如 2">
              <span class="field-hint">必须大于客户端当前版本，且不能重复。</span>
            </div>
            <div class="field">
              <span class="field-label">通道</span>
              <div class="select"><select name="relChannel">
                <option value="stable">稳定版 stable</option>
                <option value="beta">测试版 beta</option>
              </select>${icon('chevron-down', 'select-caret')}</div>
            </div>
          </div>
          <div class="grid-2 mt2">
            <label class="field"><span class="field-label">更新说明（中文）</span>
              <textarea class="textarea" name="relNotesZh" placeholder="一条一行，例如：&#10;· 新增多语言与设置页&#10;· 支持后台上传 APK 一键更新"></textarea></label>
            <label class="field"><span class="field-label">Release notes（English）</span>
              <textarea class="textarea" name="relNotesEn" placeholder="One bullet per line"></textarea></label>
          </div>
          <div class="field mt2">
            <span class="field-label">外部下载链接（可选）</span>
            <input class="input mono" type="text" name="relUrl" placeholder="https://github.com/owner/repo/releases/download/v1.1.0/app.apk">
            <span class="field-hint">填了就用它（GitHub Release / CDN）；留空则用上传到本服务端的 APK。</span>
          </div>
          ${checkRow('relForce', '强制更新', '客户端不给「稍后」，必须装新版本才能继续用', false)}
          ${checkRow('relPublished', '立即发布', '不勾就是草稿，客户端查不到', true)}
          <div class="form-actions"><span class="spacer"></span>
            <button class="btn btn-sm btn-primary" type="button" id="appCreate">登记版本</button></div>
        </div>
      </section>

      <section class="card">
        <div class="card-head"><span class="card-title">版本列表</span>
          <span class="card-hint">${fmtInt(releases.length)} 个 · 按 versionCode 倒序</span></div>
        ${releases.length
          ? '<div class="table-wrap"><table class="data"><thead><tr>' +
              '<th>版本</th><th class="col-num">code</th><th>状态</th><th>下载地址</th>' +
              '<th>时间</th><th class="col-right">操作</th>' +
            '</tr></thead><tbody>' + releases.map(appReleaseRow).join('') + '</tbody></table></div>'
          : emptyHtml('还没有版本', '上面「登记新版本」开始', 'doc')}
      </section>`;

    wireAppUpdate(view);
  }

  function wireAppUpdate(view) {
    const save = $x('#appSave', view);
    if (save) {
      save.addEventListener('click', () => act(async () => {
        busy(save, true, '保存中…');
        try {
          appState.data = await apiSend('PATCH', API + '/admin/app/settings', {
            enabled: formValue(view, 'appEnabled'),
            endpointUrl: formValue(view, 'appEndpoint') || '',
            minSupportedVersionCode: Number(formValue(view, 'appMinCode') || 0),
          });
          toast('设置已保存', 'success');
          paintAppUpdate(view);
        } finally {
          busy(save, false);
        }
      }));
    }

    const create = $x('#appCreate', view);
    if (create) {
      create.addEventListener('click', () => act(async () => {
        const name = String(formValue(view, 'relName') || '').trim();
        const code = Number(formValue(view, 'relCode') || 0);
        if (!name) { toast('版本名不能为空', 'info'); return; }
        if (!code || code <= 0) { toast('versionCode 必须是正整数', 'info'); return; }
        busy(create, true, '登记中…');
        try {
          await apiSend('POST', API + '/admin/app/releases', {
            versionName: name,
            versionCode: code,
            channel: formValue(view, 'relChannel') || 'stable',
            notesZh: formValue(view, 'relNotesZh') || '',
            notesEn: formValue(view, 'relNotesEn') || '',
            downloadUrl: formValue(view, 'relUrl') || '',
            forceUpdate: !!formValue(view, 'relForce'),
            published: !!formValue(view, 'relPublished'),
          });
          toast('已登记，接着给它上传 APK 吧', 'success');
          await renderAppUpdate(view, viewToken);
        } finally {
          busy(create, false);
        }
      }));
    }

    const build = $x('#appBuild', view);
    if (build) {
      build.addEventListener('click', () => act(async () => {
        busy(build, true, '触发中…');
        try {
          /* 只把填了的字段送出去：服务端会过滤空值，workflow 里没声明的 input 会 422 */
          const code = Number(formValue(view, 'buildCode') || 0);
          const res = await apiSend('POST', API + '/admin/app/build', {
            versionName: String(formValue(view, 'buildName') || '').trim(),
            versionCode: code > 0 ? code : null,
            applicationId: String(formValue(view, 'buildAppId') || '').trim(),
            appName: String(formValue(view, 'buildAppName') || '').trim(),
            iconUrl: String(formValue(view, 'buildIcon') || '').trim(),
            channel: (appState.data && appState.data.releases.length
              ? appState.data.releases[0].channel : 'stable'),
            publishRelease: !!formValue(view, 'buildPublish'),
          });
          toast(res.message, res.ok ? 'success' : 'error');
          await renderAppUpdate(view, viewToken);
        } finally {
          busy(build, false);
        }
      }));
    }

    const preview = $x('#appPreview', view);
    if (preview) {
      preview.addEventListener('click', () => act(async () => {
        const box = $x('#appPreviewBox', view);
        if (!box) return;
        const channel = appState.data && appState.data.releases.length
          ? appState.data.releases[0].channel : 'stable';
        const data = await api(API + '/app/update?channel=' + encodeURIComponent(channel) + '&versionCode=0');
        box.hidden = false;
        box.innerHTML = '<div class="apk-label">GET /api/v1/app/update?channel=' + esc(channel) + '&versionCode=0</div>' +
          '<pre class="pre" style="max-height:260px">' + esc(JSON.stringify(data, null, 2)) + '</pre>';
      }));
    }

    // 表格行上的动作（发布 / 强制 / 复制 / 删除 / 上传 / 改）
    wireAppRows(view);
  }
  function wireAppRows(view) {
    $$x('[data-publish]', view).forEach((btn) => {
      btn.addEventListener('click', () => act(async () => {
        const id = btn.getAttribute('data-publish');
        await apiSend('PATCH', API + '/admin/app/releases/' + encodeURIComponent(id), {
          published: btn.getAttribute('data-on') !== '1',
        });
        await renderAppUpdate(view, viewToken);
      }));
    });

    $$x('[data-force]', view).forEach((btn) => {
      btn.addEventListener('click', () => act(async () => {
        const id = btn.getAttribute('data-force');
        await apiSend('PATCH', API + '/admin/app/releases/' + encodeURIComponent(id), {
          forceUpdate: btn.getAttribute('data-on') !== '1',
        });
        await renderAppUpdate(view, viewToken);
      }));
    });

    $$x('[data-copy]', view).forEach((btn) => {
      btn.addEventListener('click', () => {
        const value = btn.getAttribute('data-copy') || '';
        if (!value) { toast('这个版本还没有下载地址', 'info'); return; }
        copyText(value).then((ok) => toast(ok ? '已复制下载链接' : '复制失败，手动选中吧', ok ? 'success' : 'error'));
      });
    });

    $$x('[data-del]', view).forEach((btn) => {
      btn.addEventListener('click', () => act(async () => {
        const id = btn.getAttribute('data-del');
        if (!(await confirmAction({
          title: '删掉这个版本？',
          message: '会同时删掉上传的 APK 本体。<br>客户端如果已经装了它，不受影响。',
          confirmText: '删除',
          danger: true,
        }))) return;
        await apiSend('DELETE', API + '/admin/app/releases/' + encodeURIComponent(id));
        toast('已删除', 'success');
        await renderAppUpdate(view, viewToken);
      }));
    });

    $$x('[data-upload]', view).forEach((btn) => {
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-upload');
        const rel = (appState.data.releases || []).find((r) => r.id === id);
        if (rel) openApkModal(view, rel);
      });
    });

    $$x('[data-edit]', view).forEach((btn) => {
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-edit');
        const rel = (appState.data.releases || []).find((r) => r.id === id);
        if (rel) openReleaseEditModal(view, rel);
      });
    });
  }

  /** 上传 APK：拖拽 / 点选 → 预览 → PUT 原始字节 */
  function openApkModal(view, rel) {
    const m = openModal({
      title: '上传 APK · ' + rel.versionName,
      subtitle: '原始字节直传，单包 ≤200 MB，服务端自动算 sha256',
      body:
        '<label class="upload-drop" for="apkFile" id="apkDrop">' +
          '<span class="upload-preview" id="apkPreview">' +
            '<svg viewBox="0 0 24 24" width="26" height="26" fill="none" stroke="currentColor" ' +
            'stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' +
            '<path d="M12 16V4m0 0L7.5 8.5M12 4l4.5 4.5"/>' +
            '<path d="M4 15v3a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-3"/></svg>' +
          '</span>' +
          '<span class="upload-text">' +
            '<span class="upload-title" id="apkName">点击选择，或把 APK 拖进来</span>' +
            '<span class="upload-sub" id="apkSub">' +
              (rel.hasApk ? '已有一个 ' + esc(fmtBytes(rel.apkBytes)) + ' 的包，重新上传会覆盖' : '这个版本还没有安装包') +
            '</span>' +
          '</span>' +
          '<span class="upload-cta">浏览…</span>' +
        '</label>' +
        '<input class="upload-input" type="file" id="apkFile" accept=".apk,application/vnd.android.package-archive">' +
        '<p class="field-hint mt2">上传成功后，客户端「立即更新」就会指向本机这个包（除非该版本填了外部下载链接）。</p>',
      footer: '<span class="spacer"></span>' +
        '<button class="btn btn-sm" type="button" data-cancel>取消</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-go>上传</button>',
    });

    const input = $x('#apkFile', m.root);
    const drop = $x('#apkDrop', m.root);
    const nameEl = $x('#apkName', m.root);
    const subEl = $x('#apkSub', m.root);
    let picked = null;

    const setPicked = (file) => {
      if (!file) return;
      if (!/\.apk$/i.test(file.name)) { toast('只能选 .apk 文件', 'error'); return; }
      if (file.size > 200 * 1024 * 1024) { toast('APK 不能超过 200 MB', 'error'); return; }
      picked = file;
      if (nameEl) nameEl.textContent = file.name + ' · ' + fmtBytes(file.size);
      if (subEl) subEl.textContent = '选好了，点右下角「上传」';
      if (drop) drop.classList.add('is-picked');
    };

    if (input) input.addEventListener('change', () => setPicked(input.files && input.files[0]));
    if (drop) {
      ['dragenter', 'dragover'].forEach((type) => drop.addEventListener(type, (e) => {
        e.preventDefault();
        drop.classList.add('is-drag');
      }));
      ['dragleave', 'dragend'].forEach((type) => drop.addEventListener(type, () => drop.classList.remove('is-drag')));
      drop.addEventListener('drop', (e) => {
        e.preventDefault();
        drop.classList.remove('is-drag');
        setPicked(e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files[0]);
      });
    }

    $x('[data-cancel]', m.root).addEventListener('click', m.close);
    const go = $x('[data-go]', m.root);
    go.addEventListener('click', () => act(async () => {
      const file = picked || (input && input.files && input.files[0]);
      if (!file) { toast('先选一个 .apk', 'info'); return; }
      busy(go, true, '上传中…');
      try {
        const updated = await putApkBytes(
          API + '/admin/app/releases/' + encodeURIComponent(rel.id) + '/apk',
          file,
        );
        toast('已上传 ' + fmtBytes(updated.apkBytes), 'success');
        m.close();
        await renderAppUpdate(view, viewToken);
      } catch (err) {
        toast('上传失败：' + errorDetail(err), 'error');
        busy(go, false);
      }
    }));
  }

  /** 改一个版本：版本名 / 说明 / 外部链接 / 强制 / 发布 */
  function openReleaseEditModal(view, rel) {
    const m = openModal({
      title: '修改 ' + rel.versionName,
      subtitle: 'versionCode ' + rel.versionCode + ' · ' + channelLabel(rel.channel),
      wide: true,
      body:
        '<div class="grid-2">' +
          field('版本名', textInput('edName', rel.versionName)) +
          field('versionCode', textInput('edCode', rel.versionCode, { type: 'number', mono: true, min: 1 })) +
        '</div>' +
        '<div class="grid-2 mt2">' +
          '<label class="field"><span class="field-label">更新说明（中文）</span>' +
            '<textarea class="textarea" name="edNotesZh">' + esc(rel.notesZh || '') + '</textarea></label>' +
          '<label class="field"><span class="field-label">Release notes（English）</span>' +
            '<textarea class="textarea" name="edNotesEn">' + esc(rel.notesEn || '') + '</textarea></label>' +
        '</div>' +
        '<div class="field mt2"><span class="field-label">外部下载链接</span>' +
          '<input class="input mono" type="text" name="edUrl" value="' + esc(rel.externalUrl || '') + '" ' +
          'placeholder="留空 = 用上传到本服务端的 APK"></div>' +
        checkRow('edForce', '强制更新', '客户端不给「稍后」', !!rel.forceUpdate) +
        checkRow('edPublished', '已发布', '不勾就是草稿，客户端查不到', !!rel.published),
      footer: '<span class="spacer"></span>' +
        '<button class="btn btn-sm" type="button" data-cancel>取消</button>' +
        '<button class="btn btn-sm btn-primary" type="button" data-save>保存</button>',
    });

    $x('[data-cancel]', m.root).addEventListener('click', m.close);
    const save = $x('[data-save]', m.root);
    save.addEventListener('click', () => act(async () => {
      busy(save, true, '保存中…');
      try {
        await apiSend('PATCH', API + '/admin/app/releases/' + encodeURIComponent(rel.id), {
          versionName: formValue(m.root, 'edName'),
          versionCode: Number(formValue(m.root, 'edCode') || rel.versionCode),
          notesZh: formValue(m.root, 'edNotesZh') || '',
          notesEn: formValue(m.root, 'edNotesEn') || '',
          downloadUrl: formValue(m.root, 'edUrl') || '',
          forceUpdate: !!formValue(m.root, 'edForce'),
          published: !!formValue(m.root, 'edPublished'),
        });
        toast('已保存', 'success');
        m.close();
        await renderAppUpdate(view, viewToken);
      } finally {
        busy(save, false);
      }
    }));
  }

  /* ══════════════════════════════════════════════════════════════════════
     04 注册页面（app.js 的 PAGES 是 const 对象，可以追加属性）
     ══════════════════════════════════════════════════════════════════════ */

  if (typeof PAGES !== 'undefined') {
    PAGES.mail = {
      title: '邮箱系统',
      subtitle: 'SMTP 配置、验证码模板与生成 / 核对日志',
      search: false,
      skeleton: () => skeletonCards(4) + skeletonTable(4, 5),
      render: renderMail,
    };
    PAGES.members = {
      title: '宿舍与用户',
      subtitle: '按宿舍分组管理全部用户（建宿舍 / 拉人 / 禁用 / 重置密码）',
      search: true,
      skeleton: () => skeletonTable(4, 6),
      render: renderMembers,
      filter: (q) => {
        membersState.q = q;
        if (routeId() === 'members' && membersState.dorms.length) paintMembers($('#view'));
      },
    };
    PAGES.ledger = {
      title: '账单审计',
      subtitle: '按宿舍分组的账单与 commits，可改账并标记「改过」',
      search: true,
      skeleton: () => skeletonCards(4) + skeletonTable(6, 6),
      render: renderLedger,
      filter: (q) => {
        ledgerState.q = q;
        if (routeId() === 'ledger' && ledgerState.data) paintLedger($('#view'));
      },
    };
    PAGES.terminal = {
      title: '终端',
      subtitle: '服务端容器内的 shell：命令、cwd 与输出历史',
      search: false,
      skeleton: () => skeletonCards(3) + skeletonTable(2, 3),
      render: renderTerminal,
    };
    PAGES.appupdate = {
      title: '客户端更新',
      subtitle: '发布新版本、上传 APK、强制更新策略与 GitHub 一键构建',
      search: false,
      skeleton: () => skeletonCards(3) + skeletonTable(6, 4),
      render: renderAppUpdate,
    };
  }
})();
