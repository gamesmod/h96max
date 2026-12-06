#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

usage() {
  cat <<'EOF'
Usage:
  tools/codex-mistral.sh check
  tools/codex-mistral.sh delegate [--complexity auto|routine|complex] [--model MODEL] [--max-tokens N] < task.txt

Environment:
  MISTRAL_API_KEY        required; never printed or stored by this tool
  MISTRAL_ROUTINE_MODEL  default: mistral-small-latest
  MISTRAL_COMPLEX_MODEL  default: mistral-large
EOF
}

command_name="${1:-}"
if [[ -z "$command_name" ]]; then
  usage
  exit 64
fi
shift

case "$command_name" in
  check)
    [[ "$#" -eq 0 ]] || { usage >&2; exit 64; }
    exec python3 -B "$repo_root/tools/mistral_delegate.py" check
    ;;
  delegate)
    exec python3 -B "$repo_root/tools/mistral_delegate.py" delegate "$@"
    ;;
  *)
    usage >&2
    exit 64
    ;;
esac
