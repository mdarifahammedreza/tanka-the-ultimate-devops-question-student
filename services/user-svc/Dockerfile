# Build context = repo root: docker build -f services/user-svc/Dockerfile .
FROM golang:1.26-alpine AS build
WORKDIR /src
COPY services/user-svc/go.mod services/user-svc/go.sum ./
RUN go mod download
COPY services/user-svc/ ./
RUN CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/user-svc ./cmd/user-svc

FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=build /out/user-svc /user-svc
USER nonroot:nonroot
EXPOSE 50051 8080
ENTRYPOINT ["/user-svc"]
