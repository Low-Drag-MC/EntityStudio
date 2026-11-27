#!/usr/bin/env bash
# Runs the es_iris scenario once per shader pack in runs/clientIris/shaderpacks — or another
# scenario of the entitystudio_iris group, named by SCENARIO:
#
#   SCENARIO=es_iris_world_ui tools/iris_pack_sweep.sh
#   SCENARIO=es_iris_helpers tools/iris_pack_sweep.sh   # lines drawn through everything, query lines, the editor
#
# The acceptance question for doc 37 is not "does it work under Complementary" but "does it work
# under the packs people actually have", and packs disagree with each other about far more than
# lighting: which gbuffer programs exist, how many render targets each writes, and — the one that
# bit us — which vertex attributes the entity program ends up declaring. One pack passing proves
# very little; the spread is the result.
#
#   tools/iris_pack_sweep.sh                 # every pack
#   tools/iris_pack_sweep.sh BSL Complementary   # only packs whose name contains one of these
#
# Screenshots are kept per pack under build/iris-packs/<pack>/, because the scenario's own output
# directory is cleared before every run.
set -u

cd "$(dirname "$0")/.." || exit 1

SCENARIO="${SCENARIO:-es_iris}"
PACKS_DIR="runs/clientIris/shaderpacks"
CONFIG="runs/clientIris/config/iris.properties"
OUT="build/iris-packs/$SCENARIO"
SUMMARY="$OUT/summary.txt"

mkdir -p "$OUT"
: > "$SUMMARY"

shopt -s nullglob
for pack in "$PACKS_DIR"/*.zip; do
    name="$(basename "$pack")"

    if [ "$#" -gt 0 ]; then
        match=0
        for filter in "$@"; do
            case "$name" in *"$filter"*) match=1 ;; esac
        done
        [ "$match" -eq 1 ] || continue
    fi

    # ⚠️ Rewritten whole rather than edited in place: Iris rewrites this file itself on every launch
    # (it adds its own defaults), so a sed over the previous run's copy accumulates whatever the last
    # pack left behind.
    cat > "$CONFIG" <<EOF
#Written by tools/iris_pack_sweep.sh
enableShaders=true
shaderPack=$name
maxShadowRenderDistance=32
disableUpdateMessage=true
EOF

    echo "=== $name"
    log="$OUT/${name%.zip}.log"
    ./gradlew runClientIris -PesIris -PldTest="$SCENARIO" -PldTestHeadless -PldTestWindow=1920x1080 \
        --console=plain > "$log" 2>&1

    verdict="NO REPORT"
    if grep -q "scenario '$SCENARIO' PASS" "$log"; then
        verdict="PASS"
    elif grep -q "scenario '$SCENARIO' FAIL" "$log"; then
        verdict="FAIL"
    elif grep -q "scenario '$SCENARIO' ERROR" "$log"; then
        verdict="ERROR"
    fi

    # what the pack's entity program actually declared, which is the line that explains a failure
    attributes="$(grep -o 'declares [0-9]* attribute(s): .*' "$log" | tail -1)"
    printf '%-52s %-9s %s\n' "$name" "$verdict" "$attributes" >> "$SUMMARY"

    shots="$OUT/${name%.zip}"
    rm -rf "$shots"
    mkdir -p "$shots"
    if [ -d "build/ldlib2-uitest/screenshots/$SCENARIO" ]; then
        cp "build/ldlib2-uitest/screenshots/$SCENARIO"/*.png "$shots"/ 2>/dev/null
    fi
    # ⚠️ The scenario's own numbers — the pixel counts and the lighting ratio — go to report.json
    # and NOT to the console, so without this line every per-pack measurement is destroyed by the
    # next pack's run. That is how the first sweep ended with 23 verdicts and no data behind them.
    cp build/ldlib2-uitest/report.json "$shots"/ 2>/dev/null
done

echo
echo "=== summary"
cat "$SUMMARY"
