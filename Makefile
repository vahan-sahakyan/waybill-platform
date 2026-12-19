.PHONY: up down clean db test logs

up: ## build and start everything
	docker compose up -d --build --wait

down: ## stop, keep the data
	docker compose down

clean: ## stop and delete the data
	docker compose down -v

db: ## only postgres, to run a service from the IDE
	docker compose up -d --wait postgres

test: ## all tests, needs Docker
	./mvnw -B verify

logs:
	docker compose logs -f declarations tariff
