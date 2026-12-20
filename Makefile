OBS = docker compose --profile obs
ALL = docker compose --profile '*'
SERVICES = gateway declarations tariff risk payments transit notices
LOCAL = spring-boot:run -Dspring-boot.run.profiles=local

.PHONY: help kafka-ui import-demo load-trucks obs obs-demo alerts-test backup restore-drill up down clean deps run dev dev-view dev-kill dev-stop ui trucks pay demo load replay test fmt logs cluster-test cluster-up cluster-demo cluster-down argocd

help: ## this list
	@awk -F ':.*## ' '/^[a-z-]+:.*## / {printf "  \033[36m%-14s\033[0m %s\n", $$1, $$2}' $(MAKEFILE_LIST)

up: ## build and start everything
	docker compose up -d --build --wait

down: ## stop, keep the data
	$(ALL) down

clean: ## stop and delete the data
	$(ALL) down -v

deps: ## only what the services need
	docker compose up -d --wait postgres kafka keycloak elasticsearch files rabbitmq mail kafka-ui

run: deps ## one service from source: make run S=tariff
	./mvnw -pl services/$(S) -am $(LOCAL)

dev: ## all services from source, a tmux window each: make dev SERVICES="gateway tariff"
	@! tmux has-session -t =waybill 2>/dev/null || { echo "already running: tmux attach -t waybill"; exit 1; }
	docker compose stop $(SERVICES)
	$(MAKE) deps
	./mvnw -q test-compile
	tmux new-session -d -s waybill -n shell
	for s in $(SERVICES); do \
		tmux new-window -d -t waybill: -n $$s && \
		tmux send-keys -t waybill:$$s "./mvnw -q -pl services/$$s -am $(LOCAL)" Enter || exit 1; done
	@if command -v npm >/dev/null; then \
		tmux new-window -d -t waybill: -n ui && tmux send-keys -t waybill:ui "make ui" Enter; \
	else echo "no npm, so no web page"; fi
	@if [ -n "$$TMUX" ]; then tmux switch-client -t waybill; else tmux attach -t waybill; fi

ui: ## the web page on :5173, make dev starts it too
	cd ui && npm ci --no-audit --no-fund && npm run dev

trucks: ## a dozen trucks on the map for two minutes, one gets lost
	bash demo/trucks.sh

pay: ## play the bank: make pay ID=<declaration>
	bash demo/pay.sh $(ID)

dev-view: ## the logs of make dev in one window, a wide row per service
	@tmux has-session -t =waybill 2>/dev/null || { echo "not running: make dev"; exit 1; }
	@tmux kill-window -t waybill:all 2>/dev/null || true
	@set -e; split="new-window -d -t waybill: -n all"; \
	for s in $$(tmux list-windows -t =waybill -F '#W' | grep -vx shell); do \
		log=/tmp/waybill-$$s.log; \
		tmux capture-pane -p -e -J -S -100 -t waybill:$$s >$$log; \
		tmux pipe-pane -t waybill:$$s "cat >>$$log"; \
		pane=$$(tmux $$split -P -F '#{pane_id}' "tail -n 100 -F $$log"); \
		tmux select-pane -t $$pane -T $$s; \
		tmux select-layout -t waybill:all even-vertical; \
		split="split-window -d -v -t $$pane"; \
	done
	@tmux set-option -w -t waybill:all pane-border-status top
	@tmux set-option -w -t waybill:all pane-border-format ' #{pane_title} '
	@tmux select-layout -t waybill:all even-vertical
	@tmux select-window -t waybill:all
	@if [ -n "$$TMUX" ]; then tmux switch-client -t waybill; else tmux attach -t waybill; fi

dev-kill: ## stop only the services, what they need keeps running
	-tmux kill-session -t =waybill

dev-stop: ## stop the services and what they need, keep the data
	$(ALL) stop
	-tmux kill-session -t =waybill

demo: ## walk through the failures, after make up or make dev. Only some: make demo D="3 5"
	@set -e; for n in $(or $(D),1 2 3 4 5 6 7 8 9); do bash demo/$$n-*.sh; done

import-demo: ## rates from an oracle database, killed half way and started again
	bash demo/rate-import.sh

load-trucks: ## 2,000 positions a second, deletes the trips there are: make load-trucks MINUTES=30
	bash load/trucks.sh

load: ## a million declarations, then the list query with and without its index
	bash load/run.sh

kafka-ui: ## topics, messages and consumers on :8088, make dev starts it too
	docker compose up -d --wait kafka-ui

obs: ## grafana on :3010, prometheus on :9190, alert mails on :8098
	$(OBS) up -d --wait prometheus alertmanager grafana mail

obs-demo: ## kafka stops, and somebody gets a mail about it
	bash demo/alert.sh

alerts-test: ## the alert rules against made-up numbers
	docker run --rm -v "$$PWD/deploy/observability/files:/f:ro" -w /f --entrypoint promtool \
		prom/prometheus:v3.17.0 test rules rules_test.yml

backup: ## a full copy of postgres, the log after it is archived all the time
	bash infrastructure/postgres/backup.sh

restore-drill: ## delete everything, then go back to the second before
	bash demo/restore.sh

replay: ## send dead letters again: make replay TOPIC=declaration.lodged
	bash infrastructure/kafka/replay.sh $(TOPIC)

test: ## formatting and all tests, needs Docker
	./mvnw -B verify

fmt: ## format the code
	./mvnw -q spotless:apply

logs: ## follow the services started by make up
	docker compose logs -f $(SERVICES)

cluster-test: ## this checkout in a throwaway k3d cluster, with a good and a bad rollout
	bash deploy/test.sh

# the rest runs what waybill-gitops says, not this checkout
ARGOCD = v3.6.7
GITOPS = https://raw.githubusercontent.com/vahan-sahakyan/waybill-gitops/main
ON_CLUSTER = GATEWAY=http://waybill.localhost:8090 LOGIN=http://login.localhost:8090

cluster-up: ## k3d cluster, kept in sync by argo cd
	k3d cluster create waybill --config deploy/k3d.yaml --wait
	kubectl create namespace openbao
	openssl rand 32 | kubectl -n openbao create secret generic openbao-unseal --from-file=key=/dev/stdin
	curl -fsSL $(GITOPS)/bootstrap/local-seed.env | kubectl -n openbao create secret generic openbao-seed --from-env-file=/dev/stdin
	kubectl create namespace argocd
	kubectl -n argocd apply --server-side -f https://raw.githubusercontent.com/argoproj/argo-cd/$(ARGOCD)/manifests/install.yaml
	kubectl wait --for=condition=Established crd/applications.argoproj.io --timeout=60s
	kubectl apply --server-side --field-manager=waybill -f $(GITOPS)/bootstrap/argocd.yaml
	kubectl -n argocd rollout restart statefulset/argocd-application-controller
	kubectl -n argocd rollout status deploy/argocd-repo-server --timeout=300s
	kubectl apply -f $(GITOPS)/bootstrap/root.yaml
	kubectl -n argocd wait app/root --for=jsonpath='{.status.operationState.phase}'=Succeeded --timeout=1800s
	for s in declarations tariff risk payments transit notices gateway; do \
		kubectl -n waybill wait --for=create deploy/$$s --timeout=300s && \
		kubectl -n waybill wait --for=condition=Available deploy/$$s --timeout=1800s || exit 1; done

cluster-demo: ## the payment failures, against the cluster
	$(ON_CLUSTER) bash demo/3-payments.sh

argocd: ## argo cd on https://localhost:9443, user admin
	@kubectl -n argocd get secret argocd-initial-admin-secret -o jsonpath='{.data.password}' | base64 -d; echo
	kubectl -n argocd port-forward svc/argocd-server 9443:443

cluster-down: ## delete the cluster and its data
	k3d cluster delete waybill
