#!/usr/bin/env bash
# First rollout from 9ea2150. Only use for a confirmed historical backlog.
set -Eeuo pipefail
umask 077
cd /www/wwwroot/orion-zr68
tag=${1:?pass a seven-character release tag}
expected=${2:?pass the number of settled orders to exclude}
[[ $tag =~ ^[0-9a-f]{7}$ && $expected =~ ^[1-9][0-9]*$ ]]
repo=ghcr.io/xuishui666
dc=(docker compose -p orion-zr68 -f compose.yaml)
exec 9>.deploy.lock
flock -n 9
tmp=$(mktemp -d)
trap 'rm -f "$tmp/config.json"; rmdir "$tmp" || true' EXIT
for service in api web; do
  old="$repo/orion-key-$service:9ea2150"
  [[ $(docker inspect -f '{{.Config.Image}}' "$("${dc[@]}" ps -q "$service")") == "$old" ]]
  docker image inspect "$old" >/dev/null
  docker --config "$tmp" pull "$repo/orion-key-$service:$tag"
done
if grep -q DELIVERY_WORKER_EXCLUSIONS compose.yaml; then
  echo '已有排除配置，未覆盖。'
  exit 1
fi
ids=$("${dc[@]}" exec -T db sh -c 'psql -XAt -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' <<'SQL'
SELECT string_agg(id::text, ',' ORDER BY id) FROM orders WHERE status='PAID' AND is_deleted=0;
SQL
)
if ! [[ $ids =~ ^[a-f0-9-]{36}(,[a-f0-9-]{36})*$ ]] || [[ $(awk -F, '{print NF}' <<<"$ids") != "$expected" ]]; then
  echo '待发货数量发生变化，未修改配置，避免误过滤新订单。'
  exit 1
fi
backup="compose.yaml.before-$tag-$(date +%Y%m%d-%H%M%S)"
cp -p compose.yaml "$backup"
echo "配置备份 $backup"
up() { "${dc[@]}" up -d --no-deps --pull never "$@"; }
rollback() {
  trap - ERR
  echo '部署失败，恢复原配置和镜像'
  cp -p "$backup" compose.yaml
  up api web
  exit 1
}
trap rollback ERR
sed -Ei "s#(ghcr.io/xuishui666/orion-key-(api|web)):9ea2150#\\1:$tag#g" compose.yaml
sed -i "/^  api: *$/,/^  [^ ]/ { /^    environment: *$/a\\      DELIVERY_WORKER_EXCLUSIONS: \"$ids\"
}" compose.yaml
"${dc[@]}" config --quiet
"${dc[@]}" config --format json | python3 -c '
import json,sys
s=json.load(sys.stdin)["services"]
if s["api"]["environment"].get("DELIVERY_WORKER_EXCLUSIONS") != sys.argv[1]: sys.exit(1)
for name in ("api","web"):
    if s[name]["image"] != "ghcr.io/xuishui666/orion-key-"+name+":"+sys.argv[2]: sys.exit(1)
' "$ids" "$tag"
check() {
  for i in {1..60}; do
    if [[ $(curl -s --max-time 5 -o /dev/null -w '%{http_code}' "$1") == 200 ]]; then
      echo "$1 HTTP 200"
      return 0
    fi
    sleep 3
  done
  return 1
}
echo "自动发货排除 $expected 笔历史订单，正在更新后端"
up api
check http://127.0.0.1:18083/api/site/config
up web
check http://127.0.0.1:13000/
for path in / /order/query /api/site/config; do
  check "https://zr68.manxi.cc$path"
done
trap - ERR
"${dc[@]}" ps
echo "部署完成 $tag"
