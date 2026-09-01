.PHONY: up demo down logs build test frontend backend

up:
	docker compose up --build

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
