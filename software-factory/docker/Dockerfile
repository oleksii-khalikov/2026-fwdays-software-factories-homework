FROM node:22-bookworm-slim AS node

FROM maven:3.9-eclipse-temurin-21
ARG CLAUDE_CODE_VERSION=2.1.356

RUN apt-get update \
    && apt-get install -y --no-install-recommends git ripgrep \
    && rm -rf /var/lib/apt/lists/*

COPY --from=node /usr/local/bin/node /usr/local/bin/node
COPY --from=node /usr/local/lib/node_modules /usr/local/lib/node_modules
RUN ln -s ../lib/node_modules/npm/bin/npm-cli.js /usr/local/bin/npm \
    && ln -s ../lib/node_modules/npm/bin/npx-cli.js /usr/local/bin/npx \
    && npm install -g @anthropic-ai/claude-code@${CLAUDE_CODE_VERSION} \
    && claude --version

COPY --chmod=755 entrypoint.sh /usr/local/bin/factory-entrypoint

# Claude Code не приймає --dangerously-skip-permissions від root
RUN useradd --create-home --shell /bin/bash agent \
    && mkdir /task /out /workspace \
    && chown agent:agent /out /workspace
USER agent
WORKDIR /workspace
ENV HOME=/home/agent DISABLE_AUTOUPDATER=1 CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1
ENTRYPOINT ["factory-entrypoint"]
