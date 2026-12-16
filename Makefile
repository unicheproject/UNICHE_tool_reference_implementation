# Thin wrappers around docker compose. QUICKSTART.md explains each step.

COMPOSE := docker compose

.PHONY: help setup up down clean ps logs smoke e2e catalogue-api-check catalogue-api-update repository-api-check repository-api-update backend-test backend-compile

## help: list the targets
help:
	@grep -E '^## ' $(MAKEFILE_LIST) | sed 's/^## /  /'

## setup: create .env from .env.example (if missing) with your uid/gid filled in
setup:
	@if [ -f .env ]; then echo ".env exists, left unchanged"; else \
		sed -e "s/^HOST_UID=.*/HOST_UID=$$(id -u)/" -e "s/^HOST_GID=.*/HOST_GID=$$(id -g)/" .env.example > .env \
		&& echo "created .env"; fi

## up: build the dev images, start the stack, wait until every service is healthy
up: setup
	$(COMPOSE) up -d --build --wait --wait-timeout 600

## down: stop the stack, keep the database and the dependency caches
down:
	$(COMPOSE) down

## clean: stop the stack and drop its volumes (database, Maven cache, pnpm store)
clean:
	$(COMPOSE) down -v

## ps: show the state of the services
ps:
	$(COMPOSE) ps

## logs: follow the logs; one service with `make logs s=tool_authoring_backend`
logs:
	$(COMPOSE) logs -f --tail=100 $(s)

## catalogue-api-check: compare the live Catalogue OpenAPI document with the tracked copy in docs/
catalogue-api-check:
	@./scripts/api-snapshot.sh catalogue check

## catalogue-api-update: replace the tracked copy with the live document (then review and commit)
catalogue-api-update:
	@./scripts/api-snapshot.sh catalogue update

## repository-api-check: compare the live Repository OpenAPI document with the tracked copy in docs/
repository-api-check:
	@./scripts/api-snapshot.sh repository check

## repository-api-update: replace the tracked copy with the live document (then review and commit)
repository-api-update:
	@./scripts/api-snapshot.sh repository update

## smoke: check the three URLs and the CORS behaviour of the running stack
smoke:
	@./scripts/smoke.sh

## e2e: browser test against the live IdP and Catalogue; needs .env.e2e.local (see QUICKSTART.md)
e2e:
	@cd e2e && { [ -d node_modules ] || npm install --silent; } && node run.mjs

## backend-test: run the backend tests in the running backend container
backend-test:
	$(COMPOSE) exec tool_authoring_backend ./mvnw -B test

## backend-compile: recompile the backend so that devtools restarts it
backend-compile:
	$(COMPOSE) exec tool_authoring_backend ./mvnw -B -q compile
