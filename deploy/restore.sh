#!/bin/sh
# 從備份還原資料庫:sh deploy/restore.sh backups/itinerary-20301231-030000.sql.gz
# 會「覆蓋」目前資料庫的內容,執行前會要求確認。
set -eu
cd "$(dirname "$0")/.."
[ $# -eq 1 ] && [ -f "$1" ] || { echo "用法:sh deploy/restore.sh <備份檔.sql.gz>" >&2; exit 1; }

printf '這會覆蓋目前資料庫的所有資料,確定要還原 %s 嗎?輸入 yes 繼續:' "$1"
read -r answer
[ "$answer" = "yes" ] || { echo "已取消"; exit 1; }

docker compose stop app
gunzip -c "$1" | docker compose exec -T db sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"'
docker compose start app
echo "已還原"