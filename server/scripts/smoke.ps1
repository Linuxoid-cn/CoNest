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
Write-Host ""
if ($script:failed -eq 0) {
    Write-Host "== 结果：$script:passed 项检查全部通过" -ForegroundColor Green
    exit 0
} else {
    Write-Host "== 结果：$script:passed 项通过，$script:failed 项失败" -ForegroundColor Red
    exit 1
}
