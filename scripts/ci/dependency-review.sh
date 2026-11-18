#!/usr/bin/env bash
set -euo pipefail

scanner=$1
workspace=$(mktemp -d "$RUNNER_TEMP/invitemagic-osv.XXXXXXXX")
trap 'rm -rf -- "$workspace"' EXIT
: > "$workspace/config.toml"

scan() {
    local source=$1 output=$2 status=0
    "$scanner" scan source --config "$workspace/config.toml" --data-source native \
        --all-packages --format json --output-file "$output" \
        -L "$source/pom.xml" -L "$source/package-lock.json" -L "$source/frontend/package-lock.json" || status=$?
    # OSV reports findings with exit 1. Higher statuses are scanner errors.
    if (( status > 1 )); then return "$status"; fi
    [[ -s "$output" ]]
}

if [[ -n "${PR_BASE:-}" ]]; then
    [[ "$PR_BASE" =~ ^[0-9a-f]{40}$ ]]
    mkdir -p "$workspace/base/frontend"
    for manifest in pom.xml package-lock.json frontend/package-lock.json; do
        git show "$PR_BASE:$manifest" > "$workspace/base/$manifest"
    done
    scan "$workspace/base" "$workspace/base.json"
fi

scan . "$workspace/current.json"
python3 scripts/ci/dependency-report.py "$workspace/current.json" "$workspace/base.json" \
    "$RUNNER_TEMP/dependency-inventory.tsv" >> "$GITHUB_STEP_SUMMARY"
