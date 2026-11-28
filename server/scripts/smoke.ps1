<#
.SYNOPSIS
  CoNest 服务端冒烟脚本：登录 → 建房 → 记账 → 改金额 → 作废 → 恢复 → 校验 → 统计 → 学校名单。

.DESCRIPTION
  只依赖 .NET 自带的 HttpWebRequest，Windows PowerShell 5.1 与 PowerShell 7 都能跑，不需要 curl。
  每次运行用时间戳生成独立邮箱，可重复跑（数据目录里的旧记录会保留，不影响本次断言）。

.EXAMPLE
  # 先启动服务（见 server/README.md），再执行：
  powershell -NoProfile -File .\server\scripts\smoke.ps1

.EXAMPLE
  powershell -NoProfile -File .\server\scripts\smoke.ps1 -BaseUrl http://127.0.0.1:8081
#>
param(
    [string]$BaseUrl = "http://127.0.0.1:8080",
    [string]$RunId = (Get-Date -Format "HHmmss")
)

$ErrorActionPreference = 'Stop'
$script:passed = 0
$script:failed = 0
$script:utf8 = [System.Text.Encoding]::UTF8

function Api {
    param(
        [string]$Method,
        [string]$Path,
        $Body = $null,
        [string]$Token,
        [hashtable]$ExtraHeaders = @{}
    )
    $request = [System.Net.HttpWebRequest]::Create("$BaseUrl/api/v1$Path")
    $request.Method = $Method
    $request.ContentType = 'application/json; charset=utf-8'
    $request.Accept = 'application/json'
    $request.Timeout = 30000
    if ($Token) { $request.Headers.Add('Authorization', "Bearer $Token") }
    foreach ($key in $ExtraHeaders.Keys) { $request.Headers.Add($key, $ExtraHeaders[$key]) }

    if ($null -ne $Body) {
        $bytes = $script:utf8.GetBytes(($Body | ConvertTo-Json -Depth 10 -Compress))
        $request.ContentLength = $bytes.Length
        $stream = $request.GetRequestStream()
        $stream.Write($bytes, 0, $bytes.Length)
        $stream.Dispose()
    } elseif ($Method -ne 'GET') {
        # 明确发空体，避免 HttpWebRequest 因为缺少 Content-Length 报协议错误
        $request.ContentLength = 0
    }

    try {
        $response = $request.GetResponse()
    } catch [System.Net.WebException] {
        $response = $_.Exception.Response
    }

    $status = [int]$response.StatusCode
    $reader = New-Object System.IO.StreamReader($response.GetResponseStream(), $script:utf8)
    $text = $reader.ReadToEnd()
    $reader.Dispose()
    $response.Dispose()
    return [pscustomobject]@{
        Status = $status
        Json   = ($text | ConvertFrom-Json)
    }
}

function Check {
    param([string]$Name, [bool]$Condition, [string]$Detail = "")
    if ($Condition) {
        $script:passed++
        Write-Host ("  [ok]   " + $Name) -ForegroundColor Green
    } else {
        $script:failed++
        Write-Host ("  [FAIL] " + $Name + "  -> " + $Detail) -ForegroundColor Red
    }
}

function Dump($Name, $Value) {
    Write-Host ("  " + $Name + ": " + ($Value | ConvertTo-Json -Depth 10 -Compress))
}

$emailA = "smoke-a-$RunId@conest.local"
$emailB = "smoke-b-$RunId@conest.local"
$password = "Passw0rd$RunId"

Write-Host ""
Write-Host "== CoNest 冒烟 $RunId @ $BaseUrl" -ForegroundColor Cyan
Write-Host ""

# ---------------------------------------------------------------- 1. 认证
Write-Host "1) 认证"
$loginA = Api -Method POST -Path "/auth/login" -Body @{ email = $emailA; password = $password }
Check "POST /auth/login -> code 0" ($loginA.Json.code -eq 0) ($loginA.Json | ConvertTo-Json -Compress)
$tokenA = $loginA.Json.data.accessToken
$userA = $loginA.Json.data.user
Check "登录返回 accessToken/refreshToken" ($tokenA.Length -gt 20 -and $loginA.Json.data.refreshToken.Length -gt 20)
Check "expiresIn = 43200 秒（720 分钟）" ($loginA.Json.data.expiresIn -eq 43200) $loginA.Json.data.expiresIn

$meA = Api -Method GET -Path "/me" -Token $tokenA
Check "GET /me 邮箱一致" ($meA.Json.data.email -eq $emailA) $meA.Json.data.email

$codeDto = Api -Method POST -Path "/auth/email/code" -Body @{ email = $emailA; purpose = "login" }
Check "POST /auth/email/code -> cooldownSeconds 60" ($codeDto.Json.data.cooldownSeconds -eq 60) $codeDto.Json.data.cooldownSeconds
$tooFast = Api -Method POST -Path "/auth/email/code" -Body @{ email = $emailA; purpose = "login" }
Check "60s 内重发 -> 1006/429" ($tooFast.Json.code -eq 1006 -and $tooFast.Status -eq 429) "$($tooFast.Status) $($tooFast.Json.code)"

$registerB = Api -Method POST -Path "/auth/register" -Body @{
    email = $emailB; nickname = "室友$RunId"; password = $password; code = "123456"
}
Check "POST /auth/register -> code 0" ($registerB.Json.code -eq 0) ($registerB.Json | ConvertTo-Json -Compress)
$tokenB = $registerB.Json.data.accessToken
$userB = $registerB.Json.data.user
Check "注册昵称正确" ($userB.nickname -eq "室友$RunId") $userB.nickname
$dupRegister = Api -Method POST -Path "/auth/register" -Body @{
    email = $emailB; nickname = "重复"; password = $password; code = "123456"
}
Check "重复注册 -> 1002/409" ($dupRegister.Json.code -eq 1002 -and $dupRegister.Status -eq 409) "$($dupRegister.Status) $($dupRegister.Json.code)"
$badCode = Api -Method POST -Path "/auth/register" -Body @{
    email = "smoke-c-$RunId@conest.local"; nickname = "x"; password = $password; code = "000000"
}
Check "验证码错 -> 1003" ($badCode.Json.code -eq 1003) $badCode.Json.code
$badLogin = Api -Method POST -Path "/auth/login" -Body @{ email = "error@conest.local"; password = $password }
Check "error@conest.local 登录 -> 1004/401" ($badLogin.Json.code -eq 1004 -and $badLogin.Status -eq 401) "$($badLogin.Status) $($badLogin.Json.code)"
$noToken = Api -Method GET -Path "/me"
Check "无 token -> 1005/401" ($noToken.Json.code -eq 1005 -and $noToken.Status -eq 401) "$($noToken.Status) $($noToken.Json.code)"

$refresh = Api -Method POST -Path "/auth/refresh" -Body @{ refreshToken = $loginA.Json.data.refreshToken }
Check "POST /auth/refresh 换新 token" ($refresh.Json.code -eq 0 -and $refresh.Json.data.accessToken.Length -gt 20)

# ---------------------------------------------------------------- 2. 宿舍
Write-Host "2) 宿舍"
$dormName = "冒烟宿舍$RunId"
$dorm = Api -Method POST -Path "/dorms" -Body @{ name = $dormName } -Token $tokenA
Check "POST /dorms -> 创建者是宿舍长" ($dorm.Json.code -eq 0 -and $dorm.Json.data.role -eq "leader") ($dorm.Json | ConvertTo-Json -Compress)
Check "邀请码 6 位且不含 I/O/0/1" ($dorm.Json.data.inviteCode -match '^[A-HJ-NP-Z2-9]{6}$') $dorm.Json.data.inviteCode
$dormId = $dorm.Json.data.id
$inviteCode = $dorm.Json.data.inviteCode

$dupDorm = Api -Method POST -Path "/dorms" -Body @{ name = "第二个" } -Token $tokenA
Check "已在宿舍再建 -> 2001/409" ($dupDorm.Json.code -eq 2001 -and $dupDorm.Status -eq 409) "$($dupDorm.Status) $($dupDorm.Json.code)"

$joinB = Api -Method POST -Path "/dorms/join" -Body @{ inviteCode = $inviteCode } -Token $tokenB
Check "POST /dorms/join -> role member, memberCount 2" ($joinB.Json.data.role -eq "member" -and $joinB.Json.data.memberCount -eq 2) ($joinB.Json | ConvertTo-Json -Compress)

$members = Api -Method GET -Path "/dorms/current/members" -Token $tokenA
Check "成员列表 2 人且 joinedAt 升序" (
    $members.Json.data.items.Count -eq 2 -and
    $members.Json.data.items[0].joinedAt -le $members.Json.data.items[1].joinedAt
) ($members.Json | ConvertTo-Json -Compress)

$termEmpty = Api -Method GET -Path "/dorms/current/term" -Token $tokenA
Check "GET term 未配置 -> 空串（不是 null）" (
    $null -ne $termEmpty.Json.data -and $termEmpty.Json.data.startDate -eq "" -and $termEmpty.Json.data.endDate -eq ""
) ($termEmpty.Json | ConvertTo-Json -Compress)
$termPut = Api -Method PUT -Path "/dorms/current/term" -Token $tokenA -Body @{
    name = "第一学期"; startDate = "2026-09-01"; endDate = "2027-01-31"
}
Check "PUT term 保存成功" ($termPut.Json.data.startDate -eq "2026-09-01" -and $termPut.Json.data.updatedBy -eq $userA.id) ($termPut.Json | ConvertTo-Json -Compress)
$termBad = Api -Method PUT -Path "/dorms/current/term" -Token $tokenA -Body @{
    name = "错误区间"; startDate = "2027-01-31"; endDate = "2026-09-01"
}
Check "startDate > endDate -> 1001/400" ($termBad.Json.code -eq 1001 -and $termBad.Status -eq 400) "$($termBad.Status) $($termBad.Json.code)"

# ---------------------------------------------------------------- 3. 账单
Write-Host "3) 账单"
$occurredAt = [DateTimeOffset]::Now.ToString("yyyy-MM-dd'T'HH:mm:sszzz")
$idempotencyKey = [guid]::NewGuid().ToString()
$createBody = @{
    amountMinor    = 3200
    currency       = "CNY"
    note           = "外卖"
    payerId        = $userA.id
    occurredAt     = $occurredAt
    category       = "meal"
    splitMemberIds = @($userA.id, $userB.id)
}
$created = Api -Method POST -Path "/expenses" -Body $createBody -Token $tokenA -ExtraHeaders @{ 'Idempotency-Key' = $idempotencyKey }
$expenseId = $created.Json.data.id
Check "POST /expenses -> version 1 / historyCount 1" (
    $created.Json.code -eq 0 -and $created.Json.data.version -eq 1 -and $created.Json.data.historyCount -eq 1
) ($created.Json | ConvertTo-Json -Compress)
Check "分摊均分 1600/1600" (
    $created.Json.data.splits[0].amountMinor -eq 1600 -and $created.Json.data.splits[1].amountMinor -eq 1600
) ($created.Json.data.splits | ConvertTo-Json -Compress)
Check "headHash 形如 sha256:<64 hex>" ($created.Json.data.headHash -match '^sha256:[0-9a-f]{64}$') $created.Json.data.headHash

$replay1 = Api -Method POST -Path "/expenses" -Body $createBody -Token $tokenA -ExtraHeaders @{ 'Idempotency-Key' = $idempotencyKey }
$replay2 = Api -Method POST -Path "/expenses" -Body $createBody -Token $tokenA -ExtraHeaders @{ 'Idempotency-Key' = $idempotencyKey }
Check "Idempotency-Key 重放返回同一账单（不写第二条）" (
    $replay1.Json.data.id -eq $expenseId -and $replay2.Json.data.id -eq $expenseId -and $replay2.Json.data.historyCount -eq 1
) "$($replay1.Json.data.id) / $($replay2.Json.data.id) / 首次 $expenseId"

$badAmount = Api -Method POST -Path "/expenses" -Body @{
    amountMinor = 0; currency = "CNY"; payerId = $userA.id; occurredAt = $occurredAt
} -Token $tokenA
Check "金额 0 -> 3003/400" ($badAmount.Json.code -eq 3003 -and $badAmount.Status -eq 400) "$($badAmount.Status) $($badAmount.Json.code)"

$badPayer = Api -Method POST -Path "/expenses" -Body @{
    amountMinor = 100; currency = "CNY"; payerId = "u_not_a_member"; occurredAt = $occurredAt
} -Token $tokenA
Check "付款人不是成员 -> 3004/400" ($badPayer.Json.code -eq 3004 -and $badPayer.Status -eq 400) "$($badPayer.Status) $($badPayer.Json.code)"

$patched = Api -Method PATCH -Path "/expenses/$expenseId" -Token $tokenA -Body @{
    expectedVersion = 1; amountMinor = 3001
}
Check "PATCH 改金额 -> version 2 / historyCount 2" (
    $patched.Json.data.version -eq 2 -and $patched.Json.data.historyCount -eq 2
) ($patched.Json | ConvertTo-Json -Compress)
Check "改金额后分摊 1501/1500（余数从第一人起 +1 分）" (
    $patched.Json.data.splits[0].amountMinor -eq 1501 -and $patched.Json.data.splits[1].amountMinor -eq 1500
) ($patched.Json.data.splits | ConvertTo-Json -Compress)

$stale = Api -Method PATCH -Path "/expenses/$expenseId" -Token $tokenA -Body @{
    expectedVersion = 1; amountMinor = 9999
}
Check "旧版本号 -> 3002/409 且带 latestVersion" (
    $stale.Json.code -eq 3002 -and $stale.Status -eq 409 -and $stale.Json.data.latestVersion -eq 2
) "$($stale.Status) $($stale.Json.code) latest=$($stale.Json.data.latestVersion)"

$missingVersion = Api -Method PATCH -Path "/expenses/$expenseId" -Token $tokenA -Body @{ amountMinor = 3200 }
Check "缺 expectedVersion -> 1001/400" ($missingVersion.Json.code -eq 1001 -and $missingVersion.Status -eq 400) "$($missingVersion.Status) $($missingVersion.Json.code)"

$serverField = Api -Method PATCH -Path "/expenses/$expenseId" -Token $tokenA -Body @{
    expectedVersion = 2; amountMinor = 3200; version = 99
}
Check "客户端提交 version -> 1001/400" ($serverField.Json.code -eq 1001 -and $serverField.Status -eq 400) "$($serverField.Status) $($serverField.Json.code)"

$notLeader = Api -Method PATCH -Path "/expenses/$expenseId" -Token $tokenB -Body @{
    expectedVersion = 2; amountMinor = 3300
}
Check "非宿舍长改账 -> 3005/403" ($notLeader.Json.code -eq 3005 -and $notLeader.Status -eq 403) "$($notLeader.Status) $($notLeader.Json.code)"

# ---------------------------------------------------------------- 4. 作废 / 恢复 / 校验
Write-Host "4) 作废 -> 恢复 -> 链校验"
$revoked = Api -Method POST -Path "/expenses/$expenseId/revoke" -Token $tokenA -Body @{ expectedVersion = 2 }
Check "revoke -> version 3 / status revoked / lastOp revoke" (
    $revoked.Json.data.version -eq 3 -and $revoked.Json.data.status -eq "revoked" -and $revoked.Json.data.lastOp -eq "revoke"
) ($revoked.Json | ConvertTo-Json -Compress)

$summaryAfterRevoke = Api -Method GET -Path "/expenses/summary?period=month&tz=Asia/Shanghai" -Token $tokenA
Check "作废后不计入统计（totals 为空）" ($summaryAfterRevoke.Json.data.totals.Count -eq 0) ($summaryAfterRevoke.Json.data.totals | ConvertTo-Json -Compress)

$revokedAgain = Api -Method POST -Path "/expenses/$expenseId/revoke" -Token $tokenA -Body @{ expectedVersion = 3 }
Check "再作废 -> 3006/409" ($revokedAgain.Json.code -eq 3006 -and $revokedAgain.Status -eq 409) "$($revokedAgain.Status) $($revokedAgain.Json.code)"

$revokedPatch = Api -Method PATCH -Path "/expenses/$expenseId" -Token $tokenA -Body @{ expectedVersion = 3; amountMinor = 5000 }
Check "作废后改账 -> 3006/409" ($revokedPatch.Json.code -eq 3006 -and $revokedPatch.Status -eq 409) "$($revokedPatch.Status) $($revokedPatch.Json.code)"

$restored = Api -Method POST -Path "/expenses/$expenseId/restore" -Token $tokenA -Body @{ expectedVersion = 3 }
Check "restore -> version 4 / status active / lastOp restore" (
    $restored.Json.data.version -eq 4 -and $restored.Json.data.status -eq "active" -and $restored.Json.data.lastOp -eq "restore"
) ($restored.Json | ConvertTo-Json -Compress)

$verify = Api -Method GET -Path "/expenses/$expenseId/verify" -Token $tokenA
Check "GET verify -> valid=true / checkedVersions=4" (
    $verify.Json.data.valid -eq $true -and $verify.Json.data.checkedVersions -eq 4 -and $null -eq $verify.Json.data.brokenAtVersion
) ($verify.Json | ConvertTo-Json -Compress)

$history = Api -Method GET -Path "/expenses/$expenseId/history?limit=50&order=asc" -Token $tokenA
$ops = ($history.Json.data.items | ForEach-Object { $_.change.op }) -join ","
Check "history(asc) 四版顺序 create,edit,revoke,restore" ($ops -eq "create,edit,revoke,restore") $ops
Check "history 里 revoke 版 fields 为空数组" ($history.Json.data.items[2].change.fields.Count -eq 0) ($history.Json.data.items[2].change | ConvertTo-Json -Compress)

# ---------------------------------------------------------------- 5. 统计
Write-Host "5) 统计"
$summary = Api -Method GET -Path "/expenses/summary?period=month&tz=Asia/Shanghai" -Token $tokenA
Check "本月 CNY 合计 3001 分 / 1 笔" (
    $summary.Json.data.totals[0].currency -eq "CNY" -and
    $summary.Json.data.totals[0].totalMinor -eq 3001 -and
    $summary.Json.data.totals[0].count -eq 1
) ($summary.Json.data | ConvertTo-Json -Compress)

$summaryTerm = Api -Method GET -Path "/expenses/summary?period=term&tz=Asia/Shanghai" -Token $tokenA
Check "period=term 用宿舍学期区间（无 fallback）" (
    $summaryTerm.Json.data.start -eq "2026-09-01" -and $summaryTerm.Json.data.end -eq "2027-01-31" -and $summaryTerm.Json.data.fallback -eq $false
) ($summaryTerm.Json.data | ConvertTo-Json -Compress)

$summaryBad = Api -Method GET -Path "/expenses/summary?period=decade" -Token $tokenA
Check "未知周期 -> 1001/400" ($summaryBad.Json.code -eq 1001 -and $summaryBad.Status -eq 400) "$($summaryBad.Status) $($summaryBad.Json.code)"

$list = Api -Method GET -Path "/expenses?limit=5&tz=Asia/Shanghai" -Token $tokenA
Check "GET /expenses 列表 1 条 + historyCount 4" (
    $list.Json.data.items.Count -eq 1 -and $list.Json.data.items[0].historyCount -eq 4 -and $null -eq $list.Json.data.nextCursor
) ($list.Json.data | ConvertTo-Json -Depth 6 -Compress)

# ---------------------------------------------------------------- 6. 角色：改名 / 转让 / 移除
Write-Host "6) 角色规则（改名 / 转让 / 移除）"
$renameByMember = Api -Method PATCH -Path "/dorms/current" -Token $tokenB -Body @{ name = "改不了" }
Check "非宿舍长改名 -> 3005/403" ($renameByMember.Json.code -eq 3005 -and $renameByMember.Status -eq 403) "$($renameByMember.Status) $($renameByMember.Json.code)"
$rename = Api -Method PATCH -Path "/dorms/current" -Token $tokenA -Body @{ name = "冒烟宿舍B座$RunId" }
Check "宿舍长改名成功" ($rename.Json.data.name -eq "冒烟宿舍B座$RunId") $rename.Json.data.name

$transfer = Api -Method POST -Path "/dorms/current/leader" -Token $tokenA -Body @{ memberId = $userB.id }
Check "转让宿舍长 -> leaderId 变成 B，调用者 role member" (
    $transfer.Json.data.leaderId -eq $userB.id -and $transfer.Json.data.role -eq "member" -and $transfer.Json.data.leaderName -eq "室友$RunId"
) ($transfer.Json | ConvertTo-Json -Compress)

$byNewLeader = Api -Method PATCH -Path "/expenses/$expenseId" -Token $tokenB -Body @{ expectedVersion = 4; amountMinor = 4000 }
Check "新宿舍长可以改账 -> version 5" ($byNewLeader.Json.code -eq 0 -and $byNewLeader.Json.data.version -eq 5) ($byNewLeader.Json | ConvertTo-Json -Compress)
$verify5 = Api -Method GET -Path "/expenses/$expenseId/verify" -Token $tokenA
Check "5 版后链仍自洽（valid=true, checkedVersions=5）" (
    $verify5.Json.data.valid -eq $true -and $verify5.Json.data.checkedVersions -eq 5
) ($verify5.Json | ConvertTo-Json -Compress)

$transferBack = Api -Method POST -Path "/dorms/current/leader" -Token $tokenB -Body @{ memberId = $userA.id }
Check "B 把宿舍长转回 A" ($transferBack.Json.data.leaderId -eq $userA.id) $transferBack.Json.data.leaderId

$removeSelf = Api -Method DELETE -Path "/dorms/current/members/$($userA.id)" -Token $tokenA
Check "移除自己 -> 1001/400" ($removeSelf.Json.code -eq 1001 -and $removeSelf.Status -eq 400) "$($removeSelf.Status) $($removeSelf.Json.code)"

$removed = Api -Method DELETE -Path "/dorms/current/members/$($userB.id)" -Token $tokenA
Check "移除成员 -> memberCount 1，返回更新后的宿舍" (
    $removed.Json.code -eq 0 -and $removed.Json.data.memberCount -eq 1
) ($removed.Json | ConvertTo-Json -Compress)

$bNoDorm = Api -Method GET -Path "/dorms/current" -Token $tokenB
Check "被移除的人 GET /dorms/current -> 2003/404" ($bNoDorm.Json.code -eq 2003 -and $bNoDorm.Status -eq 404) "$($bNoDorm.Status) $($bNoDorm.Json.code)"

$detailAfterRemove = Api -Method GET -Path "/expenses/$expenseId" -Token $tokenA
Check "移除成员后历史账单/commit 保留（historyCount 5）" ($detailAfterRemove.Json.data.historyCount -eq 5) $detailAfterRemove.Json.data.historyCount

# ---------------------------------------------------------------- 7. 学校名单
Write-Host "7) 学校名单"
$catalog = Api -Method GET -Path "/schools/catalog"
Check "catalog 25862 / 3308（version 2）" (
    $catalog.Json.data.middleCount -eq 25862 -and
    $catalog.Json.data.universityCount -eq 3308 -and
    $catalog.Json.data.version -eq 2
) ($catalog.Json.data | ConvertTo-Json -Compress)
$middle = Api -Method GET -Path "/schools/middle"
Check "GET /schools/middle 返回 25862 条数组" ($middle.Json.data.Count -eq 25862) $middle.Json.data.Count
$university = Api -Method GET -Path "/schools/university"
Check "GET /schools/university 返回 3308 条数组" ($university.Json.data.Count -eq 3308) $university.Json.data.Count
Check "名单首条字段齐全（name/province/city/initial）" (
    $null -ne $middle.Json.data[0].name -and $null -ne $middle.Json.data[0].province -and
    $null -ne $middle.Json.data[0].city -and $null -ne $middle.Json.data[0].initial
) ($middle.Json.data[0] | ConvertTo-Json -Compress)

# ---------------------------------------------------------------- 8. 边界
Write-Host "8) 边界"
$presets = Api -Method GET -Path "/avatars/presets" -Token $tokenA
Check "GET /avatars/presets 4 条" ($presets.Json.data.items.Count -eq 4) ($presets.Json.data.items | ConvertTo-Json -Compress)
$ticket = Api -Method POST -Path "/files/upload-ticket" -Token $tokenA -Body @{
    purpose = "avatar"; contentType = "image/jpeg"; sizeBytes = 284313
}
Check "upload-ticket 返回 uploadUrl/fileUrl" (
    $ticket.Json.code -eq 0 -and $ticket.Json.data.uploadUrl -ne "" -and $ticket.Json.data.fileUrl -ne ""
) ($ticket.Json.data | ConvertTo-Json -Compress)
$tooBig = Api -Method POST -Path "/files/upload-ticket" -Token $tokenA -Body @{
    purpose = "avatar"; contentType = "image/jpeg"; sizeBytes = 6291456
}
Check "票据 > 5MB -> 4001/400" ($tooBig.Json.code -eq 4001 -and $tooBig.Status -eq 400) "$($tooBig.Status) $($tooBig.Json.code)"
$realtime = Api -Method GET -Path "/realtime" -Token $tokenA
Check "GET /realtime -> 501 未实现" ($realtime.Status -eq 501) "$($realtime.Status) $($realtime.Json.code)"
$notFound = Api -Method GET -Path "/nope" -Token $tokenA
Check "未知路径 -> 404" ($notFound.Status -eq 404) $notFound.Status
$badJson = Api -Method POST -Path "/auth/login" -Body @{ email = $emailA; password = $password; code = "999999" }
Check "登录带错验证码 -> 1003" ($badJson.Json.code -eq 1003) $badJson.Json.code
$emptyBody = Api -Method POST -Path "/auth/login" -Token $tokenA
Check "空请求体 -> 1001/400" ($emptyBody.Json.code -eq 1001) $emptyBody.Json.code

# ---------------------------------------------------------------- 9. 多学期（新增）
Write-Host "9) 多学期（CRUD + 统计区间）"

# 任意路径的原始 GET（`/` 与 `/favicon.ico` 不在 /api/v1 前缀下）
function Raw {
    param([string]$Path)
    $request = [System.Net.HttpWebRequest]::Create("$BaseUrl$Path")
    $request.Method = 'GET'
    $request.Timeout = 30000
    try {
        $response = $request.GetResponse()
    } catch [System.Net.WebException] {
        $response = $_.Exception.Response
    }
    $status = [int]$response.StatusCode
    $reader = New-Object System.IO.StreamReader($response.GetResponseStream(), $script:utf8)
    $text = $reader.ReadToEnd()
    $reader.Dispose()
    $response.Dispose()
    $json = $null
    try { $json = $text | ConvertFrom-Json } catch { }
    return [pscustomobject]@{ Status = $status; Text = $text; Json = $json }
}

$emailC = "smoke-c-$RunId@conest.local"
$emailD = "smoke-d-$RunId@conest.local"
$emailE = "smoke-e-$RunId@conest.local"
$loginC = Api -Method POST -Path "/auth/login" -Body @{ email = $emailC; password = $password }
$tokenC = $loginC.Json.data.accessToken
$userC = $loginC.Json.data.user
$loginD = Api -Method POST -Path "/auth/login" -Body @{ email = $emailD; password = $password }
$tokenD = $loginD.Json.data.accessToken
$userD = $loginD.Json.data.user
$loginE = Api -Method POST -Path "/auth/login" -Body @{ email = $emailE; password = $password }
$tokenE = $loginE.Json.data.accessToken

$dormC = Api -Method POST -Path "/dorms" -Body @{ name = "学期宿舍$RunId" } -Token $tokenC
Check "C 建宿舍 -> 邀请码默认永久（ttl/expiresAt 均 null，issuedAt 非空）" (
    $dormC.Json.code -eq 0 -and $null -eq $dormC.Json.data.inviteCodeTtlSeconds -and
    $null -eq $dormC.Json.data.inviteCodeExpiresAt -and $dormC.Json.data.inviteCodeIssuedAt -ne ""
) ($dormC.Json.data | ConvertTo-Json -Compress)
$dormCId = $dormC.Json.data.id
$inviteC = $dormC.Json.data.inviteCode

$joinD = Api -Method POST -Path "/dorms/join" -Body @{ inviteCode = $inviteC } -Token $tokenD
Check "D 用邀请码加入 C 的宿舍" ($joinD.Json.code -eq 0 -and $joinD.Json.data.memberCount -eq 2) ($joinD.Json | ConvertTo-Json -Compress)

$term1 = Api -Method POST -Path "/dorms/current/terms" -Token $tokenC -Body @{
    name = "第一学期"; startDate = "2026-09-01"; endDate = "2027-01-31"
}
Check "POST terms -> 生成 term_<uuid8>" (
    $term1.Json.code -eq 0 -and $term1.Json.data.id -match '^term_[0-9a-f]{8}$'
) ($term1.Json.data | ConvertTo-Json -Compress)
$term1Id = $term1.Json.data.id

$term2 = Api -Method POST -Path "/dorms/current/terms" -Token $tokenC -Body @{
    name = "第二学期"; startDate = "2027-02-20"; endDate = "2027-07-10"
}
Check "POST 第二份学期" ($term2.Json.code -eq 0 -and $term2.Json.data.startDate -eq "2027-02-20") ($term2.Json.data | ConvertTo-Json -Compress)
$term2Id = $term2.Json.data.id

$termList = Api -Method GET -Path "/dorms/current/terms" -Token $tokenC
Check "GET terms 两份且按 startDate 升序" (
    $termList.Json.data.items.Count -eq 2 -and
    $termList.Json.data.items[0].id -eq $term1Id -and
    $termList.Json.data.items[1].id -eq $term2Id
) ($termList.Json.data | ConvertTo-Json -Compress)

$termBadRange = Api -Method POST -Path "/dorms/current/terms" -Token $tokenC -Body @{
    name = "倒置"; startDate = "2027-01-31"; endDate = "2026-09-01"
}
Check "POST terms 倒置区间 -> 1001/400" ($termBadRange.Json.code -eq 1001 -and $termBadRange.Status -eq 400) "$($termBadRange.Status) $($termBadRange.Json.code)"
$termTooLong = Api -Method POST -Path "/dorms/current/terms" -Token $tokenC -Body @{
    name = "跨度超限"; startDate = "2026-01-01"; endDate = "2028-01-01"
}
Check "POST terms 跨度 > 400 天 -> 1001" ($termTooLong.Json.code -eq 1001) "$($termTooLong.Status) $($termTooLong.Json.code)"
$termBadName = Api -Method POST -Path "/dorms/current/terms" -Token $tokenC -Body @{
    name = ("长" * 21); startDate = "2026-01-01"; endDate = "2026-02-01"
}
Check "POST terms 名称 21 字 -> 1001" ($termBadName.Json.code -eq 1001) "$($termBadName.Status) $($termBadName.Json.code)"
$termByMember = Api -Method POST -Path "/dorms/current/terms" -Token $tokenD -Body @{
    name = "成员不许"; startDate = "2026-01-01"; endDate = "2026-02-01"
}
Check "非宿舍长建学期 -> 3005/403" ($termByMember.Json.code -eq 3005 -and $termByMember.Status -eq 403) "$($termByMember.Status) $($termByMember.Json.code)"

$termPatch = Api -Method PATCH -Path "/dorms/current/terms/$term1Id" -Token $tokenC -Body @{ name = "第一学期（改）" }
Check "PATCH term 只改 name，区间不变" (
    $termPatch.Json.code -eq 0 -and $termPatch.Json.data.name -eq "第一学期（改）" -and
    $termPatch.Json.data.startDate -eq "2026-09-01" -and $termPatch.Json.data.id -eq $term1Id
) ($termPatch.Json.data | ConvertTo-Json -Compress)
$termPatchMissing = Api -Method PATCH -Path "/dorms/current/terms/term_00000000" -Token $tokenC -Body @{ name = "不存在" }
Check "PATCH 不存在的学期 -> 1001「学期不存在」" (
    $termPatchMissing.Json.code -eq 1001 -and $termPatchMissing.Json.message -eq "学期不存在"
) "$($termPatchMissing.Json.code) $($termPatchMissing.Json.message)"

# 两份学期各记一笔，验证 summary?termId 的区间边界
$expTerm1 = Api -Method POST -Path "/expenses" -Token $tokenC -Body @{
    amountMinor = 1111; currency = "CNY"; note = "第一学期的一笔"; payerId = $userC.id; occurredAt = "2026-10-15T12:00:00+08:00"
}
$expTerm2 = Api -Method POST -Path "/expenses" -Token $tokenC -Body @{
    amountMinor = 2222; currency = "CNY"; note = "第二学期的一笔"; payerId = $userC.id; occurredAt = "2027-03-15T12:00:00+08:00"
}
Check "两份学期各记一笔账单" ($expTerm1.Json.code -eq 0 -and $expTerm2.Json.code -eq 0) "$($expTerm1.Json.code)/$($expTerm2.Json.code)"

$sumT1 = Api -Method GET -Path "/expenses/summary?period=term&termId=$term1Id&tz=Asia/Shanghai" -Token $tokenC
Check "summary termId=第一学期 -> 2026-09-01~2027-01-31 且只含 1111 分" (
    $sumT1.Json.data.start -eq "2026-09-01" -and $sumT1.Json.data.end -eq "2027-01-31" -and
    $sumT1.Json.data.totals.Count -eq 1 -and $sumT1.Json.data.totals[0].totalMinor -eq 1111 -and
    $sumT1.Json.data.fallback -eq $false
) ($sumT1.Json.data | ConvertTo-Json -Compress)
$sumT2 = Api -Method GET -Path "/expenses/summary?period=term&termId=$term2Id&tz=Asia/Shanghai" -Token $tokenC
Check "summary termId=第二学期 -> 2027-02-20~2027-07-10 且只含 2222 分" (
    $sumT2.Json.data.start -eq "2027-02-20" -and $sumT2.Json.data.end -eq "2027-07-10" -and
    $sumT2.Json.data.totals.Count -eq 1 -and $sumT2.Json.data.totals[0].totalMinor -eq 2222
) ($sumT2.Json.data | ConvertTo-Json -Compress)
$sumTDefault = Api -Method GET -Path "/expenses/summary?period=term&tz=Asia/Shanghai" -Token $tokenC
Check "summary period=term 缺省用当前学期（endDate 最晚 = 第二学期）" (
    $sumTDefault.Json.data.start -eq "2027-02-20" -and $sumTDefault.Json.data.fallback -eq $false
) ($sumTDefault.Json.data | ConvertTo-Json -Compress)
$sumTBad = Api -Method GET -Path "/expenses/summary?period=term&termId=term_nope&tz=Asia/Shanghai" -Token $tokenC
Check "summary 未知 termId -> 1001「学期不存在」" (
    $sumTBad.Json.code -eq 1001 -and $sumTBad.Status -ne 200 -and $sumTBad.Json.message -eq "学期不存在"
) "$($sumTBad.Json.code) $($sumTBad.Json.message)"

# 旧接口兼容：GET 当前学期 / PUT 更新最新一份
$legacyTerm = Api -Method GET -Path "/dorms/current/term" -Token $tokenC
Check "GET /dorms/current/term 返回当前学期（第二学期，带 id）" (
    $legacyTerm.Json.data.id -eq $term2Id -and $legacyTerm.Json.data.name -eq "第二学期"
) ($legacyTerm.Json.data | ConvertTo-Json -Compress)
$legacyPut = Api -Method PUT -Path "/dorms/current/term" -Token $tokenC -Body @{
    name = "第二学期（PUT）"; startDate = "2027-02-20"; endDate = "2027-07-10"
}
Check "PUT /dorms/current/term 更新最新一份（id 不变、不新增）" (
    $legacyPut.Json.code -eq 0 -and $legacyPut.Json.data.id -eq $term2Id -and
    $legacyPut.Json.data.name -eq "第二学期（PUT）"
) ($legacyPut.Json.data | ConvertTo-Json -Compress)
$listAfterPut = Api -Method GET -Path "/dorms/current/terms" -Token $tokenC
Check "PUT 之后仍然是两份学期" ($listAfterPut.Json.data.items.Count -eq 2) $listAfterPut.Json.data.items.Count

$termDelete = Api -Method DELETE -Path "/dorms/current/terms/$term1Id" -Token $tokenC
Check "DELETE term -> data 为空对象 {}" (
    $termDelete.Json.code -eq 0 -and ($termDelete.Json.data | ConvertTo-Json -Compress) -eq "{}"
) ($termDelete.Json | ConvertTo-Json -Compress)
$termDeleteAgain = Api -Method DELETE -Path "/dorms/current/terms/$term1Id" -Token $tokenC
Check "DELETE 已删除的学期 -> 1001「学期不存在」" (
    $termDeleteAgain.Json.code -eq 1001 -and $termDeleteAgain.Json.message -eq "学期不存在"
) "$($termDeleteAgain.Json.code) $($termDeleteAgain.Json.message)"

# ---------------------------------------------------------------- 10. 邀请码有效期
Write-Host "10) 邀请码有效期（TTL / 过期 2004）"
$inviteBefore = (Api -Method GET -Path "/dorms/current" -Token $tokenC).Json.data
$ttlSet = Api -Method PATCH -Path "/dorms/current/invite" -Token $tokenC -Body @{ ttlSeconds = 86400 }
$expiryDelta = $null
try {
    $issued = [DateTimeOffset]::Parse($ttlSet.Json.data.inviteCodeIssuedAt)
    $expires = [DateTimeOffset]::Parse($ttlSet.Json.data.inviteCodeExpiresAt)
    $expiryDelta = ($expires - $issued).TotalSeconds
} catch { }
Check "PATCH invite ttl=86400 -> expiresAt = issuedAt + 86400s，邀请码字符串不变" (
    $ttlSet.Json.code -eq 0 -and $ttlSet.Json.data.inviteCodeTtlSeconds -eq 86400 -and
    $ttlSet.Json.data.inviteCode -eq $inviteBefore.inviteCode -and $expiryDelta -eq 86400
) "$($ttlSet.Json.data.inviteCodeExpiresAt) delta=$expiryDelta"
$ttlBadZero = Api -Method PATCH -Path "/dorms/current/invite" -Token $tokenC -Body @{ ttlSeconds = 0 }
Check "ttl=0 -> 1001/400" ($ttlBadZero.Json.code -eq 1001 -and $ttlBadZero.Status -eq 400) "$($ttlBadZero.Status) $($ttlBadZero.Json.code)"
$ttlTooBig = Api -Method PATCH -Path "/dorms/current/invite" -Token $tokenC -Body @{ ttlSeconds = 315360001 }
Check "ttl > 10 年（315360000）-> 1001" ($ttlTooBig.Json.code -eq 1001) "$($ttlTooBig.Status) $($ttlTooBig.Json.code)"
$ttlByMember = Api -Method PATCH -Path "/dorms/current/invite" -Token $tokenD -Body @{ ttlSeconds = 60 }
Check "非宿舍长改有效期 -> 3005/403" ($ttlByMember.Json.code -eq 3005 -and $ttlByMember.Status -eq 403) "$($ttlByMember.Status) $($ttlByMember.Json.code)"

$ttlOne = Api -Method PATCH -Path "/dorms/current/invite" -Token $tokenC -Body @{ ttlSeconds = 1 }
Check "ttl=1 秒已生效" ($ttlOne.Json.data.inviteCodeTtlSeconds -eq 1) ($ttlOne.Json.data | ConvertTo-Json -Compress)
Start-Sleep -Seconds 2
$joinExpired = Api -Method POST -Path "/dorms/join" -Body @{ inviteCode = $inviteC } -Token $tokenE
Check "邀请码过期 -> 2004/410「邀请码已过期，请向宿舍长要新码」" (
    $joinExpired.Json.code -eq 2004 -and $joinExpired.Status -eq 410 -and
    $joinExpired.Json.message -eq "邀请码已过期，请向宿舍长要新码"
) "$($joinExpired.Status) $($joinExpired.Json.code) $($joinExpired.Json.message)"

$ttlNull = Api -Method PATCH -Path "/dorms/current/invite" -Token $tokenC -Body @{ ttlSeconds = $null }
Check "ttl=null 恢复永久（ttl/expiresAt 均 null）" (
    $ttlNull.Json.code -eq 0 -and $null -eq $ttlNull.Json.data.inviteCodeTtlSeconds -and
    $null -eq $ttlNull.Json.data.inviteCodeExpiresAt -and $ttlNull.Json.data.inviteCode -eq $inviteC
) ($ttlNull.Json.data | ConvertTo-Json -Compress)
$joinE = Api -Method POST -Path "/dorms/join" -Body @{ inviteCode = $inviteC } -Token $tokenE
Check "重新签发后同一个邀请码可用（E 加入，memberCount 3）" (
    $joinE.Json.code -eq 0 -and $joinE.Json.data.memberCount -eq 3
) ($joinE.Json | ConvertTo-Json -Compress)

# ---------------------------------------------------------------- 11. 审计 / 被移除提示
Write-Host "11) 宿舍审计（倒序 / type 过滤）+ /me/removed"
$renameC = Api -Method PATCH -Path "/dorms/current" -Token $tokenC -Body @{ name = "学期宿舍B$RunId" }
Check "C 改名成功（写一条 dorm.renamed）" ($renameC.Json.data.name -eq "学期宿舍B$RunId") $renameC.Json.data.name
$transferToD = Api -Method POST -Path "/dorms/current/leader" -Token $tokenC -Body @{ memberId = $userD.id }
Check "C 转让给 D（写一条 dorm.leader_transferred）" ($transferToD.Json.data.leaderId -eq $userD.id) ($transferToD.Json | ConvertTo-Json -Compress)
$transferBackC = Api -Method POST -Path "/dorms/current/leader" -Token $tokenD -Body @{ memberId = $userC.id }
Check "D 把宿舍长转回 C" ($transferBackC.Json.data.leaderId -eq $userC.id) $transferBackC.Json.data.leaderId
$removeD = Api -Method DELETE -Path "/dorms/current/members/$($userD.id)" -Token $tokenC
Check "C 移除 D（写一条 dorm.member_removed，memberCount 2）" (
    $removeD.Json.code -eq 0 -and $removeD.Json.data.memberCount -eq 2
) ($removeD.Json | ConvertTo-Json -Compress)

$audit = Api -Method GET -Path "/dorms/current/audit?limit=50" -Token $tokenC
$auditTypes = @($audit.Json.data.items | ForEach-Object { $_.type })
Check "GET audit -> 8 种事件类型都有" (
    $auditTypes -contains "dorm.created" -and $auditTypes -contains "dorm.renamed" -and
    $auditTypes -contains "dorm.leader_transferred" -and $auditTypes -contains "dorm.member_removed" -and
    $auditTypes -contains "dorm.invite_ttl_changed" -and $auditTypes -contains "term.created" -and
    $auditTypes -contains "term.updated" -and $auditTypes -contains "term.deleted"
) ($auditTypes -join ",")
Check "audit 按 createdAt 倒序（最新一条 = 移除 D）" (
    $audit.Json.data.items.Count -ge 2 -and
    $audit.Json.data.items[0].type -eq "dorm.member_removed" -and
    $audit.Json.data.items[0].createdAt -ge $audit.Json.data.items[1].createdAt -and
    $audit.Json.data.items[0].targetId -eq $userD.id -and
    $audit.Json.data.items[0].targetName -eq "smoke-d-$RunId"
) ($audit.Json.data.items[0] | ConvertTo-Json -Compress)
$renameEvent = $audit.Json.data.items | Where-Object { $_.type -eq "dorm.renamed" } | Select-Object -First 1
Check "dorm.renamed 的 detail 是「旧名 -> 新名」" (
    $renameEvent.detail.Contains("学期宿舍$RunId") -and $renameEvent.detail.Contains("学期宿舍B$RunId") -and
    $renameEvent.actorId -eq $userC.id
) $renameEvent.detail

$auditFiltered = Api -Method GET -Path "/dorms/current/audit?limit=50&type=term.created" -Token $tokenC
$otherTypes = @($auditFiltered.Json.data.items | Where-Object { $_.type -ne "term.created" }).Count
Check "audit?type=term.created 只剩该类型且 >= 1 条" (
    $otherTypes -eq 0 -and $auditFiltered.Json.data.items.Count -ge 1
) "$($auditFiltered.Json.data.items.Count) 条"

$auditPage1 = Api -Method GET -Path "/dorms/current/audit?limit=2" -Token $tokenC
Check "audit limit=2 -> 2 条 + nextCursor" (
    $auditPage1.Json.data.items.Count -eq 2 -and $null -ne $auditPage1.Json.data.nextCursor
) $auditPage1.Json.data.nextCursor
$auditPage2 = Api -Method GET -Path "/dorms/current/audit?limit=2&cursor=$($auditPage1.Json.data.nextCursor)" -Token $tokenC
Check "audit 第二页与第一页不重复" (
    $auditPage2.Json.data.items[0].id -ne $auditPage1.Json.data.items[0].id -and
    $auditPage2.Json.data.items[0].id -ne $auditPage1.Json.data.items[1].id
) "$($auditPage1.Json.data.items[0].id) / $($auditPage2.Json.data.items[0].id)"

$auditByOutsider = Api -Method GET -Path "/dorms/current/audit" -Token $tokenB
Check "非成员读审计 -> 2003/404" ($auditByOutsider.Json.code -eq 2003 -and $auditByOutsider.Status -eq 404) "$($auditByOutsider.Status) $($auditByOutsider.Json.code)"

# /me/removed：B 在 §6 被 A 移除，D 在 §11 被 C 移除
$meRemovedB = Api -Method GET -Path "/me/removed" -Token $tokenB
Check "/me/removed（B）返回被移除的宿舍、时间与操作人" (
    $meRemovedB.Json.data.items.Count -eq 1 -and
    $meRemovedB.Json.data.items[0].dormId -eq $dormId -and
    $meRemovedB.Json.data.items[0].dormName -eq "冒烟宿舍B座$RunId" -and
    $meRemovedB.Json.data.items[0].removedAt -ne "" -and
    $meRemovedB.Json.data.items[0].removedBy -ne ""
) ($meRemovedB.Json.data | ConvertTo-Json -Compress)
$meRemovedD = Api -Method GET -Path "/me/removed" -Token $tokenD
Check "/me/removed（D）指向 C 的宿舍" (
    $meRemovedD.Json.data.items.Count -eq 1 -and
    $meRemovedD.Json.data.items[0].dormId -eq $dormCId
) ($meRemovedD.Json.data | ConvertTo-Json -Compress)
$meRemovedA = Api -Method GET -Path "/me/removed" -Token $tokenA
Check "没被移除过 -> 空数组" ($meRemovedA.Json.code -eq 0 -and $meRemovedA.Json.data.items.Count -eq 0) ($meRemovedA.Json.data | ConvertTo-Json -Compress)

# ---------------------------------------------------------------- 12. 仪表盘
Write-Host "12) 仪表盘（HTML + admin overview）"
$homePage = Raw -Path "/"
Check "GET / -> 200 且 HTML 含 CoNest / 10 秒自动刷新" (
    $homePage.Status -eq 200 -and $homePage.Text -match "CoNest" -and $homePage.Text -match "10 秒自动刷新"
) "$($homePage.Status) len=$($homePage.Text.Length)"
$overview = Raw -Path "/api/v1/admin/overview"
$ov = $overview.Json
Check "GET /api/v1/admin/overview -> code 0 且计数齐全" (
    $ov.code -eq 0 -and $ov.data.version -eq "0.10.0" -and $ov.data.counts.users -ge 5 -and
    $ov.data.counts.dorms -ge 2 -and $ov.data.counts.expenses -ge 2 -and
    $ov.data.counts.commits -ge 2 -and $ov.data.counts.auditEvents -ge 8
) ($ov.data.counts | ConvertTo-Json -Compress)
Check "overview 路由表含 / 与 /api/v1/admin/overview" (
    @($ov.data.routes | Where-Object { $_.path -eq "/" }).Count -eq 1 -and
    @($ov.data.routes | Where-Object { $_.path -eq "/api/v1/admin/overview" }).Count -eq 1 -and
    $ov.data.routes.Count -ge 30
) "$($ov.data.routes.Count) 条"
Check "overview 最近事件 <= 20 且倒序" (
    $ov.data.recentEvents.Count -le 20 -and $ov.data.recentEvents.Count -ge 1 -and
    $ov.data.recentEvents[0].createdAt -ge $ov.data.recentEvents[-1].createdAt
) $ov.data.recentEvents.Count
Check "HTML 里的用户数与 overview 同源同值" (
    $homePage.Text.Contains("<div class=""value"">$($ov.data.counts.users)</div>")
) "users=$($ov.data.counts.users)"
Check "GET /favicon.ico -> 200（浏览器自动请求，不刷 404 日志）" (
    (Raw -Path "/favicon.ico").Status -eq 200
) ""

# ---------------------------------------------------------------- 结果
Write-Host ""
Write-Host "== 关键响应（可直接粘进 README）" -ForegroundColor Cyan
Dump "login(user)" $loginA.Json.data.user
Dump "dorm" $dorm.Json.data
Dump "expense.create" $created.Json.data
Dump "expense.afterPatch" $patched.Json.data
Dump "expense.revoked" $revoked.Json.data
Dump "expense.restored" $restored.Json.data
Dump "verify" $verify5.Json.data
Dump "summary(month)" $summary.Json.data
Dump "summary(term)" $summaryTerm.Json.data
Dump "schools.catalog" $catalog.Json.data
Dump "terms" $termList.Json.data
Dump "summary(termId=第一学期)" $sumT1.Json.data
Dump "audit(最新一条)" $audit.Json.data.items[0]
Dump "me/removed(B)" $meRemovedB.Json.data
Dump "admin.overview.counts" $ov.data.counts
Write-Host ""
if ($script:failed -eq 0) {
    Write-Host "== 结果：$script:passed 项检查全部通过" -ForegroundColor Green
    exit 0
} else {
    Write-Host "== 结果：$script:passed 项通过，$script:failed 项失败" -ForegroundColor Red
    exit 1
}
