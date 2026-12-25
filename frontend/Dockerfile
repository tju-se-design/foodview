# syntax=docker/dockerfile:1

FROM node:26-slim AS builder
WORKDIR /workspace

RUN corepack enable && corepack prepare pnpm@12.18.0 --activate

COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
RUN pnpm install --frozen-lockfile

COPY . .
RUN pnpm type-check && pnpm build:h5

FROM nginx:1.27-alpine AS runtime
ENV TZ=Asia/Shanghai

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /workspace/dist/build/h5 /usr/share/nginx/html

EXPOSE 80
