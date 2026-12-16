# Development toolchain only: the source is bind-mounted at /workspace (compose.override.yaml).
# The production stage (build dist/, serve it with nginx) arrives with CI.
FROM node:26-alpine AS dev

ARG PNPM_VERSION=12.29.0
RUN npm install -g pnpm@${PNPM_VERSION}

# The container runs as the host user (HOST_UID in .env), which has no passwd entry and no
# home. A world-writable HOME gives pnpm a place for its store and state whatever that uid is.
ENV HOME=/home/dev \
    npm_config_store_dir=/home/dev/.pnpm-store
RUN mkdir -p /home/dev/.pnpm-store && chmod -R 1777 /home/dev

WORKDIR /workspace
EXPOSE 5173
CMD ["sh", "-c", "pnpm install && pnpm dev"]
