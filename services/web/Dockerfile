# Build context: repo root.  docker build -f services/web/Dockerfile -t finlab/web:dev .
FROM node:22-alpine AS build
WORKDIR /app
COPY services/web/package.json services/web/package-lock.json ./
RUN npm ci
COPY services/web/ ./
RUN npm run build

# Unprivileged nginx: runs as uid 101 and listens on 8080.
FROM nginxinc/nginx-unprivileged:1.29-alpine
# Pick up OS security fixes newer than the base image, then drop back to the unprivileged user.
USER root
RUN apk upgrade --no-cache
USER 101
ENV GATEWAY_UPSTREAM=gateway:8080
COPY services/web/nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 8080
