#!/usr/bin/env bash
set -euo pipefail

HARNESS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO_ROOT="$(dirname "$HARNESS_DIR")"
cd "$REPO_ROOT"

scope=FULL
gradle_args=(check)
if [[ $# -gt 0 ]]; then
    scope=TARGETED
    gradle_args=(test)
    while [[ $# -gt 0 ]]; do
        if [[ "$1" != --tests || -z "${2:-}" || "$2" == -* ]]; then
            printf 'Usage: bash .agents/hooks/test.sh [--tests PATTERN]...\n' >&2
            exit 2
        fi
        gradle_args+=(--tests "$2")
        shift 2
    done
fi

# shellcheck source=.agents/hooks/records.sh
source "$HARNESS_DIR/hooks/records.sh"

log_lines=('' "## $scope verification ($(date '+%Y-%m-%d %H:%M:%S %z'))")

append_log() {
    create_log_record || return
    printf '%s\n' "${log_lines[@]}" >> "$REPO_ROOT/log.md"
}

finish_verification() {
    local status=$?
    if ! with_records_lock append_log && [[ "$status" -eq 0 ]]; then
        status=1
    fi
    exit "$status"
}
trap 'finish_verification' EXIT

run_check() {
    local label="$1" status=0 rendered
    shift
    printf -v rendered '%q ' "$@"
    printf '\n[%s] %s\n' "$label" "${rendered% }"
    "$@" || status=$?
    if [[ "$status" -eq 0 ]]; then
        log_lines+=("- $label: PASS (exit=0) · \`${rendered% }\`")
    else
        log_lines+=("- $label: FAIL (exit=$status) · \`${rendered% }\`")
        printf '[%s] stopped verification (exit=%s).\n' "$label" "$status" >&2
        exit "$status"
    fi
}

for hook in .agents/hooks/*.sh; do
    run_check SHELL bash -n "$hook"
done
run_check ENV bash .agents/hooks/preflight.sh
run_check GRADLE ./gradlew --no-daemon "${gradle_args[@]}"
