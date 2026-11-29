# syntax=docker/dockerfile:1

FROM golang:1.23-alpine AS build

WORKDIR /src

# Copy the full source. go.mod and go.sum are committed.
COPY . .

ARG VERSION=dev
ARG COMMIT=unknown

RUN go mod tidy
RUN mkdir -p /out
RUN CGO_ENABLED=0 GOOS=linux go build \
    -trimpath \
    -ldflags "-s -w -X github.com/andrew/fintrack/server/internal/version.Version=${VERSION} -X github.com/andrew/fintrack/server/internal/version.Commit=${COMMIT}" \
    -o /out/fintrack-server \
    ./cmd/fintrack-server

FROM scratch

COPY --from=build /out/fintrack-server /fintrack-server

# Numeric non-root user; no shell and no package manager in the final image.
USER 65532:65532

EXPOSE 8080

ENTRYPOINT ["/fintrack-server"]
