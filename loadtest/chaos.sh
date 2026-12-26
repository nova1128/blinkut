#!/usr/bin/env bash
# Stops the catalog consumer, changes stock, restarts it and shows it catching up.
set -euo pipefail
cd "$(dirname "$0")/.."
BASE=${BASE_URL:-http://localhost}
seed() { curl -sf -X POST "$BASE/api/eval/setup" -H 'Content-Type: application/json' \
  -d "{\"store_id\":\"chaos\",\"product_id\":\"p\",\"stock\":$1,\"users\":0}" >/dev/null; }
seed 10; sleep 3; echo "before: $(curl -s "$BASE/api/stores/chaos/products")"
sudo docker compose kill catalog
seed 42; echo "consumer is down, stock set to 42"
sudo docker compose start catalog
# a killed consumer keeps its partitions until the Kafka session times out (about 45 s)
for i in $(seq 1 60); do
  after=$(curl -s "$BASE/api/stores/chaos/products")
  case "$after" in *'"stock":42'*) echo "after:  $after (recovered)"; exit 0 ;; esac
  sleep 2
done
echo "not recovered: $after"; exit 1
