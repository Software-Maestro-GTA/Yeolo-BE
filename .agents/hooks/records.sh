#!/usr/bin/env bash

# Serialize initialization and appends with the same lock on macOS and Linux.
with_records_lock() (
    lock_dir="$REPO_ROOT/.gradle/harness-records.lock"
    attempt=0
    mkdir -p "$(dirname "$lock_dir")" || return
    until mkdir "$lock_dir" 2>/dev/null; do
        if [[ "$attempt" -ge 100 ]]; then
            printf 'Could not lock harness records: %s\n' "$lock_dir" >&2
            return 1
        fi
        attempt=$((attempt + 1))
        sleep 0.05
    done
    trap 'rmdir "$lock_dir"; exit 130' INT
    trap 'rmdir "$lock_dir"; exit 143' TERM
    status=0
    "$@" || status=$?
    rmdir "$lock_dir" || return
    return "$status"
)

create_log_record() {
    local log_file="$REPO_ROOT/log.md"
    if [[ ! -e "$log_file" ]]; then
        (set -o noclobber; printf '# Harness Execution Log\n' > "$log_file")
    fi
}
