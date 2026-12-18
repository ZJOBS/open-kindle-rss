# syntax=docker/dockerfile:1
# 前端镜像：构建阶段生成静态 SPA，运行阶段由非 root nginx 同源托管并代理 /api 与健康端点。
# 尚未在 Docker 环境实际构建验证，见 docs/17。

FROM node:22-alpine AS build
WORKDIR /workspace

COPY package.json package-lock.json ./
RUN npm ci

COPY . .
RUN npm run build

FROM nginxinc/nginx-unprivileged:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /workspace/dist /usr/share/nginx/html

EXPOSE 8080
