package com.kernixdev.conest.server.service

import com.kernixdev.conest.server.http.AppBuildListDto
import com.kernixdev.conest.server.http.AppBuildResultDto
import com.kernixdev.conest.server.http.AppBuildRunDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * 极简 GitHub Actions 客户端（P18）：只用 JDK 的 `java.net.http`，不引第三方依赖。
 *
 * 两件事：
 * - `dispatch`：`workflow_dispatch` 触发仓库里的构建流程（`.github/workflows/android-release.yml`）；
 * - `runs`：读最近几次运行，后台页面据此显示「构建中 / 成功 / 失败」。
 *
 * 需要在服务端配置 `githubRepo`（`owner/repo`）与 `githubToken`（`workflow` 权限的 PAT），
 * 没配时页面只显示配置说明，不会报错。
 */
class GitHubActionsClient(
    private val repo: String,
    private val token: String,
    private val workflow: String,
    private val defaultRef: String,
) {

    val configured: Boolean get() = repo.isNotBlank() && token.isNotBlank() && workflow.isNotBlank()

    private val client: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
    }

    /**
     * 触发一次构建（`ref` 空则用配置里的默认分支）。
     *
     * [inputs] 里只有非空值会被送出去：GitHub 对**没在 workflow 里声明**的 input 会直接 422，
     * 所以空值一律不传，由 workflow 的默认值兜底。
     */
    fun dispatch(ref: String, inputs: Map<String, String>): AppBuildResultDto {
        if (!configured) {
            return AppBuildResultDto(
                ok = false,
                message = "服务端还没配置 GitHub 构建：设置 CONEST_GITHUB_REPO 与 CONEST_GITHUB_TOKEN 后重启服务端",
            )
        }
        val target = ref.trim().ifBlank { defaultRef.ifBlank { "main" } }
        val payload = buildJsonObject {
            put("ref", target)
            putJsonObject("inputs") {
                inputs.forEach { (key, value) ->
                    if (value.isNotBlank()) put(key, value.trim())
                }
            }
        }.toString()

        return runCatching {
            val request = HttpRequest.newBuilder(uri("/repos/$repo/actions/workflows/$workflow/dispatches"))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer $token")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, Charsets.UTF_8))
                .build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            when (response.statusCode()) {
                in 200..299 -> AppBuildResultDto(
                    ok = true,
                    message = "已触发 GitHub Actions（$repo · $workflow · $target），大约 2~5 分钟后出新包",
                    ref = target,
                )

                401, 403 -> AppBuildResultDto(
                    ok = false,
                    message = "GitHub 拒绝了这个令牌（${response.statusCode()}）：确认 token 有 workflow 权限",
                    ref = target,
                )

                404 -> AppBuildResultDto(
                    ok = false,
                    message = "找不到仓库或工作流：$repo / $workflow（404），检查名字与分支",
                    ref = target,
                )

                422 -> AppBuildResultDto(
                    ok = false,
                    message = "工作流不接受这次参数（422）：确认 $workflow 里声明了 workflow_dispatch 的 version_name / channel 输入",
                    ref = target,
                )

                else -> AppBuildResultDto(
                    ok = false,
                    message = "GitHub 返回 ${response.statusCode()}：${response.body().take(200)}",
                    ref = target,
                )
            }
        }.getOrElse { AppBuildResultDto(ok = false, message = "调用 GitHub 失败：${it.message ?: "网络错误"}", ref = target) }
    }

    /** 最近几次构建运行。 */
    fun runs(limit: Int = 8): AppBuildListDto {
        if (!configured) {
            return AppBuildListDto(
                configured = false,
                message = "还没配置 GitHub：服务端启动参数加 CONEST_GITHUB_REPO / CONEST_GITHUB_TOKEN 就能在这里一键构建",
            )
        }
        return runCatching {
            val request = HttpRequest.newBuilder(
                uri("/repos/$repo/actions/workflows/$workflow/runs?per_page=${limit.coerceIn(1, 20)}"),
            )
                .timeout(Duration.ofSeconds(12))
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer $token")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .GET()
                .build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            if (response.statusCode() !in 200..299) {
                return AppBuildListDto(
                    configured = true,
                    message = "读取运行记录失败：HTTP ${response.statusCode()}",
                )
            }
            val root = Json.parseToJsonElement(response.body()).jsonObject
            val items = (root["workflow_runs"] as? JsonArray).orEmpty()
            AppBuildListDto(
                configured = true,
                message = "",
                runs = items.mapNotNull { element ->
                    val run = element as? JsonObject ?: return@mapNotNull null
                    AppBuildRunDto(
                        id = run["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                        name = run["display_title"]?.jsonPrimitive?.contentOrNull
                            ?: run["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        status = run["status"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        conclusion = run["conclusion"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        createdAt = run["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        url = run["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        branch = run["head_branch"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    )
                },
            )
        }.getOrElse {
            AppBuildListDto(configured = true, message = "调用 GitHub 失败：${it.message ?: "网络错误"}")
        }
    }

    private fun uri(path: String): URI = URI.create("https://api.github.com$path")

    private fun JsonPrimitive?.asText(): String = this?.contentOrNull.orEmpty()
}
