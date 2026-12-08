# Build context = repo root: docker build -f services/wallet-svc/Dockerfile .
FROM golang:1.26-alpine AS build
WORKDIR /src
COPY services/wallet-svc/go.mod services/wallet-svc/go.sum ./
RUN go mod download
COPY services/wallet-svc/ ./
RUN CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/wallet-svc ./cmd/wallet-svc

FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=build /out/wallet-svc /wallet-svc
USER nonroot:nonroot
EXPOSE 50051 8080
ENTRYPOINT ["/wallet-svc"]
