#!/usr/bin/env bash
set -euo pipefail

CURRENT_TAG="${1:-}"
OUTPUT_FILE="${2:-RELEASE_NOTES.md}"
TARGET_REF="${GITHUB_SHA:-HEAD}"

# Cari tag v* sebelumnya berdasarkan riwayat commit
if [ -n "$CURRENT_TAG" ] && git rev-parse -q --verify "refs/tags/${CURRENT_TAG}" >/dev/null 2>&1; then
  END_REF="refs/tags/${CURRENT_TAG}"
  PREV_TAG="$(git describe --tags --match 'v*' --abbrev=0 "${END_REF}^" 2>/dev/null || true)"
else
  END_REF="$TARGET_REF"
  PREV_TAG="$(git describe --tags --match 'v*' --abbrev=0 "$END_REF" 2>/dev/null || true)"
fi

if [ -n "$PREV_TAG" ]; then
  LOG_ARGS=(--no-merges "--pretty=format:%h%x09%s" "${PREV_TAG}..${END_REF}")
else
  LOG_ARGS=(--no-merges -n 50 "--pretty=format:%h%x09%s" "$END_REF")
fi

FEATURES=""
FIXES=""
PERF=""
IMPROVEMENTS=""
OTHERS=""
TOTAL=0

SKIP_CI_REGEX='\[skip[[:space:]]ci\]'
CC_REGEX='^([a-zA-Z]+)(\(([^)]+)\))?(!)?:[[:space:]]+(.+)$'

append_line() {
  local current="$1"
  local line="$2"
  if [ -n "$current" ]; then
    printf '%s\n%s' "$current" "$line"
  else
    printf '%s' "$line"
  fi
}

while IFS=$'\t' read -r hash subject; do
  subject="${subject//$'\r'/}"
  [ -z "$subject" ] && continue

  # Lewati commit bertanda [skip ci]
  if [[ "$subject" =~ $SKIP_CI_REGEX ]]; then
    continue
  fi

  TYPE=""
  SCOPE=""
  DESC="$subject"

  # Parse format Conventional Commits hanya untuk prefix yang dikenali
  if [[ "$subject" =~ $CC_REGEX ]]; then
    CANDIDATE_TYPE="${BASH_REMATCH[1],,}"
    case "$CANDIDATE_TYPE" in
      feat|feature|fix|bugfix|hotfix|perf|refactor|style|ui|ux|design|chore|ci|docs|build|test)
        TYPE="$CANDIDATE_TYPE"
        SCOPE="${BASH_REMATCH[3]}"
        DESC="${BASH_REMATCH[5]}"
        if [ -n "${BASH_REMATCH[4]}" ]; then
          DESC="**[BREAKING]** ${DESC}"
        fi
        ;;
    esac
  fi

  if [ -n "$SCOPE" ]; then
    ITEM="- **${SCOPE}:** ${DESC} (\`${hash}\`)"
  else
    ITEM="- ${DESC} (\`${hash}\`)"
  fi

  case "$TYPE" in
    feat|feature)
      FEATURES="$(append_line "$FEATURES" "$ITEM")"
      ;;
    fix|bugfix|hotfix)
      FIXES="$(append_line "$FIXES" "$ITEM")"
      ;;
    perf)
      PERF="$(append_line "$PERF" "$ITEM")"
      ;;
    refactor|style|ui|ux|design)
      IMPROVEMENTS="$(append_line "$IMPROVEMENTS" "$ITEM")"
      ;;
    *)
      OTHERS="$(append_line "$OTHERS" "$ITEM")"
      ;;
  esac

  TOTAL=$((TOTAL + 1))
done < <(git log "${LOG_ARGS[@]}")

RELEASE_DATE="$(date -u '+%Y-%m-%d')"
HEADER_TITLE="${CURRENT_TAG:-Build Terbaru}"

{
  echo "## Pembaruan ${HEADER_TITLE}"
  echo ""
  echo "_Tanggal rilis: ${RELEASE_DATE} (UTC)_"
  if [ -n "$PREV_TAG" ]; then
    echo "_Perbandingan dari versi \`${PREV_TAG}\`_"
  fi
  echo ""

  if [ "$TOTAL" -eq 0 ]; then
    if [ -n "$PREV_TAG" ]; then
      echo "- Build rilis ulang atau pemeliharaan rutin (tidak ada commit baru sejak \`${PREV_TAG}\`)."
    else
      echo "- Rilis awal aplikasi."
    fi
  else
    if [ -n "$FEATURES" ]; then
      echo "### Fitur Baru"
      printf '%s\n\n' "$FEATURES"
    fi
    if [ -n "$FIXES" ]; then
      echo "### Perbaikan Bug"
      printf '%s\n\n' "$FIXES"
    fi
    if [ -n "$PERF" ]; then
      echo "### Peningkatan Performa"
      printf '%s\n\n' "$PERF"
    fi
    if [ -n "$IMPROVEMENTS" ]; then
      echo "### Penyempurnaan & Tampilan"
      printf '%s\n\n' "$IMPROVEMENTS"
    fi
    if [ -n "$OTHERS" ]; then
      echo "### Pembaruan Lainnya"
      printf '%s\n\n' "$OTHERS"
    fi
  fi

  if [ -n "${GITHUB_REPOSITORY:-}" ] && [ -n "$PREV_TAG" ] && [ -n "$CURRENT_TAG" ]; then
    echo "---"
    echo "**Full Changelog**: https://github.com/${GITHUB_REPOSITORY}/compare/${PREV_TAG}...${CURRENT_TAG}"
  fi
} > "$OUTPUT_FILE"

echo "Release notes berhasil dibuat di ${OUTPUT_FILE} (${TOTAL} commit diproses)."
