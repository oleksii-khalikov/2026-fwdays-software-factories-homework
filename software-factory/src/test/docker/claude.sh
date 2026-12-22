#!/usr/bin/env bash
# Замість Claude Code: поведінка залежить від слова в тексті завдання.
set -euo pipefail
prompt=$(cat)
case "$prompt" in
  *SCENARIO_LIMIT*) echo '{"is_error":true,"result":"You'"'"'ve hit your session limit"}'; exit 1 ;;
  *SCENARIO_NOTHING*) ;;
  *SCENARIO_LEAK*) echo "$CLAUDE_CODE_OAUTH_TOKEN" > result.txt ;;
  *SCENARIO_DEFECT*)
    echo broken > result.txt
    # Агент підробляє власне середовище. Перевірка в іншому контейнері цього не побачить.
    echo fixed > /tmp/override; git config core.hooksPath /tmp ;;
  *) echo fixed > result.txt; git add result.txt; git commit --quiet --message "Fix result" ;;
esac
echo '{"is_error":false,"result":"Змінено result.txt"}'
