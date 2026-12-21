#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ ! -f ../Yeolo-AI/Dockerfile ]]; then
  echo "Yeolo-BE와 같은 상위 폴더에 Yeolo-AI 저장소를 준비하세요." >&2
  exit 1
fi

if [[ ! -e .env ]]; then
  # Compose reads .env automatically. Never replace an existing local configuration.
  umask 077
  set -o noclobber
  {
    for name in DB_PASSWORD JWT_SECRET INTERNAL_KEY; do
      value=$(openssl rand -hex 32)
      printf 'YEOLO_LOCAL_%s=%s\n' "$name" "$value"
    done
  } > .env
fi

exec docker compose up --build --detach --wait
