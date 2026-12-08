# syntax=docker/dockerfile:1
# Build context: repo root.
FROM rust:1-bookworm AS build
RUN apt-get update -qq && apt-get install -y -qq protobuf-compiler && rm -rf /var/lib/apt/lists/*
WORKDIR /app/services/notify-svc
COPY proto /app/proto

# Dependency cache layer: build with stub sources first.
COPY services/notify-svc/Cargo.toml services/notify-svc/Cargo.lock* services/notify-svc/build.rs ./
RUN mkdir src && echo 'fn main() {}' > src/main.rs \
    && cargo build --release; rm -rf src target/release/notify-svc target/release/deps/notify_svc*

COPY services/notify-svc/src ./src
RUN touch src/main.rs && cargo build --release

FROM debian:bookworm-slim
RUN apt-get update -qq && apt-get install -y -qq ca-certificates && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 --no-create-home notify
COPY --from=build /app/services/notify-svc/target/release/notify-svc /usr/local/bin/notify-svc
USER 10001
EXPOSE 50051 8080
ENTRYPOINT ["/usr/local/bin/notify-svc"]
