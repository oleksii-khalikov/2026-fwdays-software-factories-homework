#!/usr/bin/env bash
# Вхід:  /task/input.bundle, VERIFY_COMMAND, для work ще /task/prompt.md
# Вихід: /out/result.bundle, /out/agent.json, /out/agent.err (лише work)
# Коди:  10 помилка агента, 11 немає змін (їх читає DockerTaskRunner)
set -euo pipefail

branch=$(git bundle list-heads /task/input.bundle | sed 's|.* refs/heads/||')
git clone --quiet --branch "$branch" /task/input.bundle /workspace
cd /workspace

if [ "$1" = verify ]; then
  exec bash -c "$VERIFY_COMMAND"
fi

git config --global user.name "Software Factory"
git config --global user.email "software-factory@users.noreply.github.com"
git remote remove origin
base=$(git rev-parse HEAD)
git switch --quiet --create factory-work

if ! claude -p --output-format json --dangerously-skip-permissions \
    < /task/prompt.md > /out/agent.json 2> /out/agent.err; then
  exit 10
fi
# Помилка API може прийти з is_error=true
if [ "$(node -p 'JSON.parse(require("fs").readFileSync("/out/agent.json", "utf8")).is_error')" != "false" ]; then
  exit 10
fi

if [ -n "$(git status --porcelain)" ]; then
  git add --all
  git commit --quiet --message "Apply remaining agent changes"
fi
[ "$(git rev-parse HEAD)" != "$base" ] || exit 11

git update-ref refs/heads/factory-result HEAD
git bundle create --quiet /out/result.bundle "$base..refs/heads/factory-result"
