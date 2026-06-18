#!/usr/bin/env bash
# Phase 1 端到端冒烟。需先起 infra + 三服务。本机有代理，用函数包裹保证 --noproxy '*' 正确生效
# （勿把 '*' 放进变量后无引号使用——会被 shell 通配展开导致代理绕过失效）。
set -e
GW=http://localhost:8080
U=user_$RANDOM
req() { curl.exe -s --noproxy '*' "$@"; }   # 统一带 --noproxy '*'

echo "1) 注册"
req -X POST $GW/api/users/register -H 'Content-Type: application/json' \
  -d "{\"username\":\"$U\",\"password\":\"pw123456\"}"; echo

echo "2) 登录"
LOGIN=$(req -X POST $GW/api/users/login -H 'Content-Type: application/json' \
  -d "{\"username\":\"$U\",\"password\":\"pw123456\"}")
echo "$LOGIN"
ACCESS=$(echo "$LOGIN" | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')
REFRESH=$(echo "$LOGIN" | sed -n 's/.*"refreshToken":"\([^"]*\)".*/\1/p')

echo "3) 经网关访问 /me（应返回真实资料）"
req $GW/api/users/me -H "Authorization: Bearer $ACCESS"; echo

echo "4) 改密码"
req -X POST $GW/api/users/password -H "Authorization: Bearer $ACCESS" \
  -H 'Content-Type: application/json' \
  -d '{"oldPassword":"pw123456","newPassword":"newpass123"}'; echo

echo "5) 用旧 refresh 刷新（应失败：已撤销）"
req -X POST $GW/api/users/refresh -H 'Content-Type: application/json' \
  -d "{\"refreshToken\":\"$REFRESH\"}"; echo

echo "6) 直连下游 user-service（绕过网关，无 X-Internal-Token，应 401）"
req -o /dev/null -w "%{http_code}\n" http://localhost:8001/api/users/me -H 'X-User-Id: 1'

echo "7) 并发打 login 触发限流（5 QPS 上限；期望出现 429）"
# 顺序请求在 Windows 上进程启动慢、QPS 到不了 5，必须并发突发才能压过阈值
TMP=$(mktemp -d)
for i in $(seq 1 40); do
  ( req -o /dev/null -w "%{http_code}\n" -X POST $GW/api/users/login \
      -H 'Content-Type: application/json' -d "{\"username\":\"$U\",\"password\":\"x\"}" > "$TMP/$i" 2>&1 ) &
done
wait
echo "状态码分布:"; cat "$TMP"/* | sort | uniq -c; rm -rf "$TMP"

echo "8) 直连下游 user-service /me 看返回体（应 401 + JSON）"
req http://localhost:8001/api/users/me -H 'X-User-Id: 1'; echo

echo "9) 聚合文档 swagger-config（期望 200）"
req -o /dev/null -w "%{http_code}\n" $GW/v3/api-docs/swagger-config
