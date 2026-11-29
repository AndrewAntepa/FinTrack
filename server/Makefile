SHELL := /bin/sh

APP := fintrack-server
VERSION ?= dev
COMMIT ?= $(shell git rev-parse --short HEAD 2>/dev/null || echo unknown)
MODULE := github.com/andrew/fintrack/server

.PHONY: build run test fmt tidy clean migrate-up migrate-down docker-up docker-down docker-logs

build:
	mkdir -p bin
	go build -trimpath \
		-ldflags "-s -w -X $(MODULE)/internal/version.Version=$(VERSION) -X $(MODULE)/internal/version.Commit=$(COMMIT)" \
		-o bin/$(APP) ./cmd/fintrack-server

run:
	go run ./cmd/fintrack-server

test:
	go test ./...

fmt:
	go fmt ./...

tidy:
	go mod tidy

clean:
	rm -rf bin

migrate-up:
	docker compose run --rm api migrate up

migrate-down:
	docker compose run --rm api migrate down

docker-up:
	docker compose up -d --build

docker-down:
	docker compose down

docker-logs:
	docker compose logs -f api
