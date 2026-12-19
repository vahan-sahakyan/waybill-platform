.PHONY: up down clean deps run demo load replay test fmt logs

up: ## build and start everything
	docker compose up -d --build --wait

down: ## stop, keep the data
	docker compose down

clean: ## stop and delete the data
	docker compose down -v

deps: ## only postgres and kafka
	docker compose up -d --wait postgres kafka

run: deps ## one service from source: make run S=tariff
	./mvnw -q -pl services/$(S) -am install -DskipTests
	./mvnw -pl services/$(S) spring-boot:run -Dspring-boot.run.profiles=local

demo: ## walk through the failures, after make up
	@set -e; for d in demo/[0-9]*.sh; do bash $$d; done

load: ## a million declarations, then the list query with and without its index
	bash load/run.sh

replay: ## send dead letters again: make replay TOPIC=declaration.lodged
	bash infrastructure/kafka/replay.sh $(TOPIC)

test: ## formatting and all tests, needs Docker
	./mvnw -B verify

fmt: ## format the code
	./mvnw -q spotless:apply

logs:
	docker compose logs -f declarations tariff risk payments
