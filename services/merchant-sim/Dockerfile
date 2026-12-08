# Build context: repo root.  docker build -f services/merchant-sim/Dockerfile -t finlab/merchant-sim:dev .
FROM node:22-alpine AS deps
WORKDIR /app
COPY services/merchant-sim/package.json services/merchant-sim/package-lock.json ./
RUN npm ci --omit=dev && npm cache clean --force

FROM node:22-alpine
# The runtime never installs packages: drop the bundled npm/corepack (and their CVEs).
RUN rm -rf /usr/local/lib/node_modules/npm /usr/local/lib/node_modules/corepack \
    /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack
ENV NODE_ENV=production PORT=9000
WORKDIR /app
COPY --from=deps /app/node_modules ./node_modules
COPY services/merchant-sim/package.json ./
COPY services/merchant-sim/src ./src
USER node
EXPOSE 9000
CMD ["node", "src/server.js"]
