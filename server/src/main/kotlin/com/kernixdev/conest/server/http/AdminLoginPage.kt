package com.kernixdev.conest.server.http

/**
 * 后台登录页（P16：**账号密码**，与客户端账号隔离）。
 *
 * 服务端渲染的一张小 HTML：不依赖 `app.js`（那时还没登录）、无外链、无字体、无 JS。
 * 表单 `POST /api/v1/admin/session`（`application/x-www-form-urlencoded`）→ 服务端写
 * HttpOnly cookie（内存会话，8 小时）+ 302 回 `/`。
 *
 * 首次部署时超级管理员账号是 `CoNest`，**随机 16 位密码只在启动日志里打印一次**。
 */
object AdminLoginPage {

    fun html(error: String? = null, username: String = ""): String = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>CoNest 控制台 · 登录</title>
<style>
  :root {
    --bg: #f2f5fb; --surface: #ffffff; --text: #15171c; --text-2: #62697b; --text-3: #98a0b3;
    --line: rgba(19, 32, 66, .1); --accent: #4c6fff; --danger: #d92b1c;
    --shadow: 0 1px 2px rgba(19,32,66,.04), 0 18px 40px -28px rgba(19,32,66,.45);
  }
  @media (prefers-color-scheme: dark) {
    :root { --bg: #0f1116; --surface: #191c24; --text: #f2f4f8; --text-2: #a3aabc;
      --text-3: #737b8d; --line: rgba(255,255,255,.1); --accent: #7c93ff; --danger: #ff6b60;
      --shadow: 0 1px 2px rgba(0,0,0,.4), 0 20px 44px -30px rgba(0,0,0,.9); }
  }
  * { box-sizing: border-box; }
  body {
    margin: 0; min-height: 100vh; display: grid; place-items: center; padding: 24px;
    background: radial-gradient(900px 520px at 8% -6%, rgba(120,150,255,.28), transparent 70%),
                radial-gradient(760px 480px at 100% 102%, rgba(255,170,200,.22), transparent 68%), var(--bg);
    color: var(--text);
    font: 14px/1.55 -apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", "Microsoft YaHei", system-ui, sans-serif;
  }
  .card {
    width: 100%; max-width: 392px; padding: 30px 28px 26px; border-radius: 22px;
    background: var(--surface); border: 1px solid var(--line); box-shadow: var(--shadow);
  }
  .brand { display: flex; align-items: center; gap: 12px; margin-bottom: 22px; }
  .mark {
    width: 38px; height: 38px; border-radius: 13px; display: grid; place-items: center;
    background: linear-gradient(150deg, var(--accent), #7d8cff 60%, #9b7dff);
    color: #fff; font-weight: 700; font-size: 18px; box-shadow: 0 8px 20px -10px var(--accent);
  }
  .brand-text { display: flex; flex-direction: column; }
  .brand-name { font-size: 16px; font-weight: 650; letter-spacing: -.01em; }
  .brand-sub { font-size: 12px; color: var(--text-3); }
  h1 { margin: 0 0 4px; font-size: 20px; font-weight: 650; letter-spacing: -.015em; }
  p.hint { margin: 0 0 18px; font-size: 12px; color: var(--text-2); line-height: 1.6; }
  label { display: block; font-size: 12px; color: var(--text-2); margin: 12px 0 6px; }
  input {
    width: 100%; height: 44px; padding: 0 14px; border-radius: 13px;
    border: 1px solid var(--line); background: transparent; color: var(--text);
    font: inherit; transition: border-color .15s, box-shadow .15s;
  }
  input[type=password] { letter-spacing: .14em; }
  input:focus { outline: none; border-color: var(--accent); box-shadow: 0 0 0 3px rgba(76,111,255,.16); }
  button {
    width: 100%; height: 44px; margin-top: 20px; border: 0; border-radius: 13px; cursor: pointer;
    background: linear-gradient(140deg, var(--accent), #6d84ff); color: #fff;
    font: inherit; font-weight: 600; box-shadow: 0 12px 24px -16px var(--accent);
  }
  button:active { transform: translateY(1px); }
  .error {
    margin: 0 0 8px; padding: 9px 12px; border-radius: 11px; font-size: 12px;
    color: var(--danger); background: rgba(217,43,28,.1);
  }
  .foot { margin-top: 18px; font-size: 11px; color: var(--text-3); line-height: 1.7; }
  code { font-family: ui-monospace, Menlo, Consolas, monospace; font-size: 11px; }
</style>
</head>
<body>
  <form class="card" method="post" action="/api/v1/admin/session">
    <div class="brand">
      <div class="mark">C</div>
      <div class="brand-text">
        <span class="brand-name">CoNest</span>
        <span class="brand-sub">宿舍账本 · 服务器控制台</span>
      </div>
    </div>
    <h1>管理员登录</h1>
    <p class="hint">这是服务器控制台的账号，和 App 里的宿舍账号是两套。<br>
      初始超级管理员账号是 <code>CoNest</code>，密码<strong>每次启动服务端都会重新生成</strong>，
      只打印在启动日志里（不存文件、不显示在任何页面）。</p>
    ${if (error != null) """<p class="error">${escape(error)}</p>""" else ""}
    <label for="username">账号</label>
    <input id="username" name="username" type="text" autocomplete="username"
           value="${escape(username)}" placeholder="CoNest" autofocus required>
    <label for="password">密码</label>
    <input id="password" name="password" type="password" autocomplete="current-password"
           placeholder="16 位随机密码（见本次启动日志）" required>
    <button type="submit">登录控制台</button>
    <p class="foot">看不到密码？在服务器上执行
      <code>docker logs conest-server 2>&1 | grep -A5 初始超级管理员</code>
      （容器刚重建过就看最近一次的日志）。密码丢了最简单的是
      <code>docker restart conest-server</code>：重启会生成新密码并再打印一行。</p>
  </form>
</body>
</html>
""".trimIndent()

    private fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
