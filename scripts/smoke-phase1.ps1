# Phase 1 端到端冒烟（PowerShell）。需先起 infra + 三服务。
$ErrorActionPreference = 'Stop'
$gw = 'http://localhost:8080'
$u  = "user_$(Get-Random)"

Write-Host '1) 注册';   curl.exe -s --noproxy '*' -X POST "$gw/api/users/register" -H 'Content-Type: application/json' -d "{`"username`":`"$u`",`"password`":`"pw123456`"}"; ''
Write-Host '2) 登录';   $login = curl.exe -s --noproxy '*' -X POST "$gw/api/users/login" -H 'Content-Type: application/json' -d "{`"username`":`"$u`",`"password`":`"pw123456`"}"; $login
$access  = ([regex]'"accessToken":"([^"]*)"').Match($login).Groups[1].Value
$refresh = ([regex]'"refreshToken":"([^"]*)"').Match($login).Groups[1].Value
Write-Host '3) /me';    curl.exe -s --noproxy '*' "$gw/api/users/me" -H "Authorization: Bearer $access"; ''
Write-Host '4) 改密码'; curl.exe -s --noproxy '*' -X POST "$gw/api/users/password" -H "Authorization: Bearer $access" -H 'Content-Type: application/json' -d '{"oldPassword":"pw123456","newPassword":"newpass123"}'; ''
Write-Host '5) 旧 refresh（应失败）'; curl.exe -s --noproxy '*' -X POST "$gw/api/users/refresh" -H 'Content-Type: application/json' -d "{`"refreshToken`":`"$refresh`"}"; ''
Write-Host '6) 直连下游（应 401）'; curl.exe -s --noproxy '*' 'http://localhost:8001/api/users/me' -H 'X-User-Id: 1'; ''
Write-Host '7) 并发 login 触发限流（5 QPS 上限；期望出现 429）'
# 顺序请求 QPS 到不了 5，用 Start-Job 并发突发压过阈值
$jobs = 1..40 | ForEach-Object {
  Start-Job -ScriptBlock { param($gw) curl.exe -s --noproxy '*' -o $null -w "%{http_code}`n" -X POST "$gw/api/users/login" -H 'Content-Type: application/json' -d '{"username":"nouser","password":"x"}' } -ArgumentList $gw
}
$codes = $jobs | Wait-Job | Receive-Job
$jobs | Remove-Job
Write-Host ('状态码分布: ' + (($codes | Group-Object | ForEach-Object { "$($_.Name)x$($_.Count)" }) -join '  '))
Write-Host '8) 聚合文档（期望 200）'; curl.exe -s -o NUL -w "%{http_code}`n" --noproxy '*' "$gw/v3/api-docs/swagger-config"
