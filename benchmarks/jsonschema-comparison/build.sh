#!/usr/bin/env bash
# Builds the corpus once per generator and times clean `bal build`s. Usage: ./build.sh <results-dir> [runs]
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
BAL="$HERE/../../target/ballerina-runtime/bin/bal"
RESULTS=$(mkdir -p "$1" && cd "$1" && pwd); RUNS=${2:-3}
DOCS_IMPORT='import ballerina/jsonschema as _;'
for mode in ${MODES:-openapi jsonschema jsonschema-docs}; do
    work="$RESULTS/build-$mode"
    rm -rf "$work" && mkdir -p "$work"
    (cd "$HERE/corpus" && tar cf - --exclude target --exclude Dependencies.toml .) | (cd "$work" && tar xf -)
    if [ "$mode" = openapi ] || [ "$mode" = runtime-same ]; then
        # The openapi generator fails to compile these tools.
        sed -i '' '/BEGIN openapi-unsupported/,/END openapi-unsupported/d' "$work/main.bal"
    fi
    if [ "$mode" = runtime-import-once ]; then
        # One import in the root module only; the plugin must reach the other files and modules itself.
        printf '%s\n%s' "$DOCS_IMPORT" "$(cat "$work/main.bal")" > "$work/main.bal"
    fi
    if [ "$mode" = jsonschema-docs ] || [ "$mode" = runtime-docs ]; then
        # The doc-comment plugin only rewrites documents that import ballerina/jsonschema.
        for file in "$work/main.bal" "$work/modules/models/models.bal"; do
            printf '%s\n%s' "$DOCS_IMPORT" "$(cat "$file")" > "$file"
        done
    fi
    case "$mode" in openapi) generator=openapi ;; runtime*) generator=runtime ;; *) generator=jsonschema ;; esac
    for run in $(seq "$RUNS"); do
        rm -rf "$work/target"
        start=$(python3 -c 'import time; print(time.time())')
        (cd "$work" && MCP_SCHEMA_GENERATOR=$generator "$BAL" build > "$RESULTS/$mode.build.log" 2>&1)
        python3 -c "import time; print('$mode build $run', round(time.time() - $start, 2), 's')"
    done
    cp "$work/target/bin/schema_corpus.jar" "$RESULTS/$mode.jar"
done
