# 换服务器只改一行：后端地址怎么改（小白版）

> 结论先说：**改 `local.properties` 里的 `conest.apiBaseUrl` 这一行，然后重新打包。**
> 代码里没有任何一处写死地址，不需要动 Kotlin 文件。

---

## 1. 你要改的那一串链接在哪

文件：**`D:\Project\APP\local.properties`**（仓库根目录，和 `settings.gradle.kts` 同一层）

打开后找到这一行：

```properties
conest.apiBaseUrl=http://10.96.229.191:8080/api/v1/
```

把它改成新服务器地址，例如：

```properties
conest.apiBaseUrl=http://192.168.1.20:8080/api/v1/
```

规则只有三条：

1. **协议要写全**：`http://` 或 `https://`；
2. **端口别丢**：默认服务端是 `8080`，改过端口就跟着改；
3. **末尾一定要有 `/`**：忘了写也没关系，构建脚本会自动补上。

改完执行一次重新打包：

```powershell
cd D:\Project\APP
.\gradlew.bat :app:assembleDebug
```

> `local.properties` 已经被 `.gitignore` 忽略，**不会进 GitHub**，所以你的内网 IP 不会泄露；
> 而 `gradle.properties` 里那份 `http://127.0.0.1:8080/api/v1/` 是入库的「出厂默认值」，
> 给别人看、给别人跑用的，你日常不用改它。

---

## 2. 这一行是怎么变成 App 里的地址的（结构链路）

```
local.properties                 ← 你改这里（本机私有）
        │  优先级最高
        ▼
gradle.properties                ← 出厂默认值（入库）
        │  读不到上面才用它
        ▼
app/build.gradle.kts             ← 第 19–37 行：读两个 .properties，末尾补 "/"
        │  buildConfigField
        ▼
BuildConfig.API_BASE_URL         ← 编译期生成的常量
        │
        ▼
core/config/AppConfig.kt         ← AppConfig.apiBaseUrl（全 App 唯一入口）
        │
        ├── core/net/NetworkModule.kt        → Retrofit 的 baseUrl
        └── data/realtime/OkHttpRealtimeClient.kt → ws:// 实时通道（自动换算）
```

对应到目录结构：

| 层 | 位置 | 职责 |
| --- | --- | --- |
| 配置（你改的） | `local.properties` / `gradle.properties` | 只有字符串，没有代码 |
| 构建脚本 | `app/build.gradle.kts` | 读配置、补 `/`、注入 `BuildConfig` |
| 运行期常量 | `app/src/main/java/.../core/config/AppConfig.kt` | 把常量包装成 `apiBaseUrl` |
| 使用方 | `core/net/NetworkModule.kt`、`data/realtime/OkHttpRealtimeClient.kt` | Retrofit / WebSocket |

所以「全局参数」这件事已经做完了：**一个变量，两处读取（Retrofit + WebSocket）**，
你只需要记住一条：**换服务器 = 改 `local.properties` 那一行 + 重新打包**。

---

## 3. 顺手确认三件事

1. **App 里能看到当前地址**：首页「环境」卡片会直接把 `apiBaseUrl` 显示出来
   （`ui/home/HomeScreen.kt`），装好后第一眼就能确认新地址生效了。
2. **服务端也要监听对外的网卡**：`server/config/application.properties` 里
   `host=127.0.0.1` 只允许本机访问；手机要走局域网，请改成 `host=0.0.0.0`
   （Docker 部署时由 `docker-compose.yml` 的 `JAVA_OPTS` 覆盖，一般不用改）。
3. **端口对得上**：服务端 `port=8080`，`docker-compose.yml` 映射 `8080:8080`，
   客户端 `conest.apiBaseUrl` 里的端口要和它们一致。

---

## 4. 连不上时的排查顺序（照着做就行）

| 现象 | 先看这里 |
| --- | --- |
| App 提示「网络不可用」 | 手机浏览器打开 `http://<服务器IP>:8080/`，能看到管理后台就说明网络通 |
| 浏览器也打不开 | 服务端没起 / 不在同一 Wi-Fi / Windows 防火墙拦了 8080 |
| 浏览器能开、App 不行 | `local.properties` 少写 `http://`、端口写错、末尾少 `/`（少 `/` 会自动补，但 `http:/` 这种拼错不会） |
| 用模拟器 | `127.0.0.1` 是模拟器自己，`10.0.2.2` 是宿主机别名；本机 API 37 上 `10.0.2.2` 会超时，直接用局域网 IP 最稳 |
| 换网络后突然不行 | 电脑 IP 变了 —— 回到 `local.properties` 改那一行，重新 `assembleDebug` |
| 改完还是旧地址 | 没重新打包，或者装的是旧 APK：`gradlew :app:assembleDebug` 后重装 |

---

## 5. 部署到公网/云服务器时

`https://` 反向代理（Nginx / Caddy）时，客户端只改协议和域名：

```properties
conest.apiBaseUrl=https://conest.example.com/api/v1/
```

WebSocket 地址会自动变成 `wss://conest.example.com/api/v1/realtime`，
不需要额外配置 —— 这也是「地址只有一个来源」的好处。
