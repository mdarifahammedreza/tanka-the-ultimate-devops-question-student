# Build context: repo root.  docker build -f services/gateway/Dockerfile -t finlab/gateway:dev .
FROM node:22-alpine AS deps
WORKDIR /app
COPY services/gateway/package.json services/gateway/package-lock.json ./
RUN npm ci --omit=dev && npm cache clean --force

FROM node:22-alpine
# The runtime never installs packages: drop the bundled npm/corepack (and their CVEs).
RUN rm -rf /usr/local/lib/node_modules/npm /usr/local/lib/node_modules/corepack \
    /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack
ENV NODE_ENV=production PORT=8080 PROTO_DIR=/app/proto
WORKDIR /app/services/gateway
COPY --from=deps /app/node_modules ./node_modules
COPY services/gateway/package.json services/gateway/openapi.yaml ./
COPY services/gateway/src ./src
COPY proto /app/proto
USER node
EXPOSE 8080
CMD ["node", "src/server.js"]
