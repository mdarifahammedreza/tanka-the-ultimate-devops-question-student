.PHONY: help up up-ha down clean ps logs smoke proto-lint build
COMPOSE = docker compose
HA = -f docker-compose.yml -f docker-compose.ha.yml

help: ## list targets
	@grep -E "^[a-z-]+:.*##" $(MAKEFILE_LIST) | awk -F":.*## " "{printf \"  %-12s %s\\n\", \$$1, \$$2}"
build: ## build all service images
	$(COMPOSE) build
up: ## start the full stack (single-node Mongo)
	$(COMPOSE) up -d --build
up-ha: ## start the stack with sharded Mongo
	$(COMPOSE) $(HA) up -d --build
down: ## stop the stack (keep data)
	$(COMPOSE) $(HA) down
clean: ## stop the stack and delete all data volumes
	$(COMPOSE) $(HA) down -v
ps: ## show container status
	$(COMPOSE) ps
logs: ## follow logs (make logs s=payment-svc)
	$(COMPOSE) logs -f $(s)
smoke: ## run the end-to-end smoke test against localhost
	WEB=http://localhost:8081 ./scripts/smoke.sh
proto-lint: ## lint protobuf contracts with buf
	cd proto && buf lint

