#!/usr/bin/env bash
set -euo pipefail

HARNESS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO_ROOT="$(dirname "$HARNESS_DIR")"

# shellcheck source=.agents/hooks/records.sh
source "$HARNESS_DIR/hooks/records.sh"

init_records() {
    if [[ ! -e "$REPO_ROOT/progress.md" ]]; then
        local template="$HARNESS_DIR/templates/progress_template.md"
        if [[ ! -r "$template" ]]; then
            printf 'Missing readable progress template: %s\n' "$template" >&2
            return 1
        fi
        (set -o noclobber; cat "$template" > "$REPO_ROOT/progress.md") || return
    fi
    create_log_record
}

with_records_lock init_records
printf 'Harness records ready.\n'
