# =============================================================================================
# CoNest 服务端镜像（多阶段构建）
#
#   阶段 1（build）  ：eclipse-temurin:17-jdk + gradle wrapper → `:server:installDist`
#   阶段 2（runtime）：eclipse-temurin:17-jre + server/build/install/server（bin/ + lib/*.jar）
#
# 构建上下文必须是**仓库根**：需要 settings.gradle.kts / build.gradle.kts / gradle/ /
# gradlew / shared/ / server/ / app/src/main/assets/（server 的 resources 直接引用学校名单）。
# 在仓库根执行：
#     docker build -f server/Dockerfile -t conest-server .
# 或者直接用 server/docker-compose.yml（里面已把 context 设成 ..）。
# =============================================================================================

# ---------------------------------------------------------------- 阶段 1：构建
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src

# 先只拷构建脚本：改源码时依赖层还能命中缓存
COPY settings.gradle.kts build.gradle.kts gradle.properties /src/
COPY gradle/ /src/gradle/
COPY gradlew gradlew.bat /src/
# 防御性处理：Windows 检出可能是 CRLF，容器里必须 LF + 可执行
RUN sed -i 's/\r$//' /src/gradlew && chmod +x /src/gradlew

# 业务源码 + 学校名单（server/build.gradle.kts 把 app/src/main/assets 加进了 resources）
COPY shared/ /src/shared/
COPY server/ /src/server/
COPY app/src/main/assets/ /src/app/src/main/assets/

# :app 是 Android 模块，AGP 在**配置阶段**就要找 SDK；给个占位 sdk.dir，
# 让 `:server:installDist` 不因 "SDK location not found" 失败（不执行任何 :app 任务）
RUN mkdir -p /opt/android-sdk && printf 'sdk.dir=/opt/android-sdk\n' > /src/local.properties

# 只打服务端分发（不要 --offline：容器内第一次构建需要联网拉依赖）
RUN ./gradlew :server:installDist --no-daemon

# ---------------------------------------------------------------- 阶段 2：运行
FROM eclipse-temurin:17-jre AS runtime

# curl 只用于 HEALTHCHECK
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# 默认监听 0.0.0.0（容器外才能访问），数据目录固定 /data（挂卷）
# installDist 生成的 bin/server 启动脚本会读取 JAVA_OPTS
ENV LANG=C.UTF-8 \
    TZ=Asia/Shanghai \
    JAVA_OPTS="-Dfile.encoding=UTF-8 -Dconest.host=0.0.0.0 -Dconest.dataDir=/data"

WORKDIR /app
COPY --from=build /src/server/build/install/server/ /app/
# 端口/令牌有效期等默认值仍来自这份配置；host 与 dataDir 由上面的 JAVA_OPTS 覆盖
COPY server/config/application.properties /app/config/application.properties

# 非 root 运行；/data 是数据卷（profiles / dorms / dorm_events / expenses / idempotency / secret.key）
RUN useradd --system --uid 10001 --home /app conest \
    && mkdir -p /data \
    && chown -R conest:conest /data /app
USER conest

VOLUME ["/data"]
EXPOSE 8080

# 打公开的 /health：加了后台口令（P15）后 /admin/overview 会 401，不能用它当探针
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD curl -fsS http://127.0.0.1:8080/api/v1/health > /dev/null || exit 1

ENTRYPOINT ["/app/bin/server"]
