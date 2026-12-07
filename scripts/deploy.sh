#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
profile=${PROFILE:-tone-8192}
minikube start -p "$profile" --driver=docker --nodes=2 --cpus=4 \
  --memory="${NODE_MEMORY:-8192mb}" --kubernetes-version=v1.34.0
kubectl --context "$profile" -n kube-system rollout status ds/kindnet --timeout=5m
kubectl --context "$profile" -n kube-system rollout status deploy/coredns --timeout=5m
minikube -p "$profile" addons enable metrics-server
minikube -p "$profile" addons enable ingress
kubectl --context "$profile" -n ingress-nginx rollout status deploy/ingress-nginx-controller --timeout=5m
mvn -B package
docker build -t mephi-tone:1.0 .
bytes=$(docker image inspect --format '{{.Size}}' mephi-tone:1.0)
echo "Размер образа: $bytes байт"
test "$bytes" -lt 150000000
minikube -p "$profile" image load mephi-tone:1.0
k=(kubectl --context "$profile")
# После первого запуска webhook ingress-nginx может стать доступен чуть позже пода.
for attempt in 1 2 3 4 5; do
  if "${k[@]}" apply -f k8s/app.yaml; then break; fi
  if [[ "$attempt" == 5 ]]; then exit 1; fi
  sleep 3
done
"${k[@]}" rollout status -n tone deploy/tone --timeout=5m
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts --force-update
helm upgrade --install prometheus prometheus-community/kube-prometheus-stack \
  --version 72.6.2 --kube-context "$profile" -n monitoring --create-namespace \
  -f monitoring/values.yaml --wait --timeout 15m
"${k[@]}" apply -f monitoring/service-monitor.yaml
"${k[@]}" -n monitoring create configmap tone-dashboard \
  --from-file=monitoring/dashboard.json --dry-run=client -o yaml | \
  "${k[@]}" label --local -f - grafana_dashboard=1 -o yaml | "${k[@]}" apply -f -
