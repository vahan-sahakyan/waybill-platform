.PHONY: up down clean db run test fmt logs

up: ## build and start everything
	docker compose up -d --build --wait

down: ## stop, keep the data
	docker compose down

clean: ## stop and delete the data
	docker compose down -v

db: ## only postgres
	docker compose up -d --wait postgres

run: db ## one service from source: make run S=tariff
	./mvnw -pl services/$(S) spring-boot:run -Dspring-boot.run.profiles=local

test: ## formatting and all tests, needs Docker
	./mvnw -B verify

fmt: ## format the code
	./mvnw -q spotless:apply

logs:
	docker compose logs -f declarations tariff
