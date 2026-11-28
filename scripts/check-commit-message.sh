#!/usr/bin/env bash
# Checks commit subjects against Conventional Commits (https://www.conventionalcommits.org).
#
#   scripts/check-commit-message.sh FILE         check one message file (used by the commit-msg hook)
#   scripts/check-commit-message.sh --range A..B check every commit in a range (used by CI)
#
# Format: <type>[(scope)][!]: <description>, at most 72 characters, no trailing period.
set -euo pipefail

TYPES="feat|fix|docs|style|refactor|perf|test|build|ci|chore|revert"
PATTERN="^($TYPES)(\([a-z0-9-]+\))?!?: [^ ].*[^.]$"
MAX_LENGTH=72

check_subject() {
  local subject="$1" where="$2"
  # Allow Git-generated subjects.
  if [[ "$subject" =~ ^(Merge|Revert\ \"|fixup!|squash!) ]]; then
    return 0
  fi
  if ! [[ "$subject" =~ $PATTERN ]]; then
    echo "✗ $where: \"$subject\""
    echo "  Expected <type>(<scope>): <description>, type one of: ${TYPES//|/, }"
    return 1
  fi
  if (( ${#subject} > MAX_LENGTH )); then
    echo "✗ $where: subject is ${#subject} characters (max $MAX_LENGTH): \"$subject\""
    return 1
  fi
}

if [[ "${1:-}" == "--range" ]]; then
  status=0
  # Dependency bots (Renovate, Dependabot) write their own Conventional Commits subjects,
  # which can exceed the length limit with long package names.
  while IFS=$'\t' read -r sha author subject; do
    [[ "$author" == *"[bot]" ]] && continue
    check_subject "$subject" "${sha:0:7}" || status=1
  done < <(git log --format=$'%H\t%an\t%s' --no-merges "$2")
  exit $status
fi

subject="$(grep -v '^#' "$1" | head -n 1)"
if ! check_subject "$subject" "commit message"; then
  echo "  Example: feat(player): loop the current phrase"
  exit 1
fi
