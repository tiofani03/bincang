# syntax=docker/dockerfile:1.7

FROM node:22.23.1-bookworm-slim@sha256:6c74791e557ce11fc957704f6d4fe134a7bc8d6f5ca4403205b2966bd488f6b3 AS builder

WORKDIR /workspace
COPY package.json package-lock.json ./
COPY app/webApp/package.json app/webApp/package.json
RUN --mount=type=cache,target=/root/.npm npm ci

COPY app/webApp app/webApp
ARG VITE_API_URL=""
ENV VITE_API_URL=$VITE_API_URL
RUN npm run build -w webApp

FROM nginx:1.30.3-alpine3.23@sha256:0d3b80406a13a767339fbe2f41406d6c7da727ab89cf8fae399e81f780f814d1

LABEL org.opencontainers.image.title="Bincang Web" \
      org.opencontainers.image.description="React web client for Bincang" \
      org.opencontainers.image.version="1.0.0"

COPY app/webApp/nginx.conf /etc/nginx/nginx.conf
COPY --from=builder --chown=101:101 /workspace/app/webApp/dist /usr/share/nginx/html
RUN nginx -t

USER 101:101
EXPOSE 8080

ENTRYPOINT ["nginx", "-g", "daemon off;"]
