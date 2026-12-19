#!/bin/sh
# 備份資料庫到 backups/ 目錄,保留最近 14 份。在專案目錄執行:sh deploy/backup.sh
# 建議用 cron 每天跑一次,例如:0 3 * * * cd /srv/itinerary && sh deploy/backup.sh
set -eu
cd "$(dirname "$0")/.."
mkdir -p backups
file="backups/itinerary-$(date +%Y%m%d-%H%M%S).sql.gz"

# 在資料庫容器裡執行 mysqldump,密碼從容器自己的環境變數讀,不會出現在指令列。
# --single-transaction:不鎖表,備份期間網站可以照常使用。
docker compose exec -T db sh -c 'mysqldump --single-transaction --routines -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"' | gzip > "$file"

# 檔案是空的就代表備份失敗,不要留著假的備份。
if [ ! -s "$file" ]; then
	rm -f "$file"
	echo "備份失敗" >&2
	exit 1
fi
echo "已備份:$file"

# 只保留最近 14 份。
ls -1t backups/itinerary-*.sql.gz | tail -n +15 | while read -r old; do rm -f "$old"; done