.PHONY: up demo down logs build test frontend backend init

up:
	docker compose up --build

# The project name isolates fresh Compose volumes from existing local installations.
init:
	@set -euC; umask 077; \
	project="$$(openssl rand -hex 8)"; \
	user="$$(openssl rand -hex 12)"; \
	password="$$(openssl rand -hex 32)"; \
	{ cat .env.example; \
	  printf '\nCOMPOSE_PROJECT_NAME=marketpulse_%s\n' "$$project"; \
	  printf 'DATABASE_USERNAME=u%s\nDATABASE_PASSWORD=%s\n' "$$user" "$$password"; \
	} > .env

demo:
	SPRING_PROFILES_ACTIVE=demo docker compose up --build

down:
	docker compose down

logs:
	docker compose logs -f backend frontend

build: backend frontend

test:
	cd backend && mvn test
	cd frontend && npm ci && npm test

backend:
	cd backend && mvn verify

frontend:
	cd frontend && npm ci && npm run build
