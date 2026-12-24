#!/usr/bin/env bash
# Runs the es_iris scenario once per shader pack in runs/clientIris/shaderpacks — or another
# scenario of the entitystudio_iris group, named by SCENARIO:
#
#   SCENARIO=es_iris_world_ui tools/iris_pack_sweep.sh
#   SCENARIO=es_iris_helpers tools/iris_pack_sweep.sh   # lines drawn through everything, query lines, the editor
#   SCENARIO=es_iris,es_iris_pbr tools/iris_pack_sweep.sh   # several in one client per pack, a verdict each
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
#   # what is already compiled, for sources edited while it runs
#   GRADLE_ARGS="-x compileJava -x processResources" tools/iris_pack_sweep.sh
#
# Screenshots are kept per pack under build/iris-packs/<scenarios>/<pack>/<scenario>/, because the
# scenario's own output directory is cleared before every run.
set -u

cd "$(dirname "$0")/.." || exit 1

SCENARIO="${SCENARIO:-es_iris}"
IFS=',' read -r -a SCENARIOS <<< "$SCENARIO"
PACKS_DIR="runs/clientIris/shaderpacks"
CONFIG="runs/clientIris/config/iris.properties"
# LABEL names the folder instead: with many scenarios their names make a path Windows does not take
OUT="build/iris-packs/${LABEL:-${SCENARIO//,/+}}"
SUMMARY="$OUT/summary.txt"

mkdir -p "$OUT"
: > "$SUMMARY"

# the options file written for the pack being run, which a run stopped halfway must not leave behind either
written=""
take_back_options() {
    [ -z "$written" ] || rm -f "$written"
    written=""
}
trap take_back_options EXIT
trap 'exit 130' INT TERM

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

    # A pack's own options, for what a pack draws over the frame by itself and a scenario's before / after pixels
    # would read as ours. iterationT writes its name across the middle of the screen for its first twenty seconds or
    # so and fades it out on its own clock (TITLE), which lands between two frames es_iris compares, and its sun rays
    # under water wander over what es_iris_see_through measures there (UNDERWATER_VFOG); iterationRP draws its name the
    # same way (INFO_1). Derivative, Revoxelation and photon ignore what a material says of its own metal, smoothness
    # and glow until told to read it (SPECULAR_MAP and EMISSION_MODE, 0 = the blocks it knows only; RP_SUPPORT;
    # SPECULAR_MAPPING), a graph's as any other's. Read by Iris from <pack>.txt beside the pack; written only when the
    # user has none, and taken away after the run.
    options=""
    case "$name" in
        Derivative*) options=$'SPECULAR_MAP=true\nEMISSION_MODE=1' ;;
        Revoxelation*) options="RP_SUPPORT=true" ;;
        photon*) options="SPECULAR_MAPPING=true" ;;
        iterationT*) options=$'TITLE=false\nUNDERWATER_VFOG=false' ;;
        iterationRP*) options="INFO_1=1" ;;
    esac
    options_file="$PACKS_DIR/$name.txt"
    if [ -n "$options" ] && [ ! -e "$options_file" ]; then
        written="$options_file"
        printf '%s\n' "$options" > "$written"
    fi

    echo "=== $name"
    log="$OUT/${name%.zip}.log"
    # a pack whose client dies before the report is written must not be credited the last pack's
    rm -rf build/ldlib2-uitest
    # unquoted: several arguments, or none
    ./gradlew runClientIris -PesIris -PldTest="$SCENARIO" -PldTestHeadless -PldTestWindow=1920x1080 \
        --console=plain ${GRADLE_ARGS:-} > "$log" 2>&1
    take_back_options

    # what the pack's entity program actually declared, which is the line that explains a failure
    attributes="$(grep -o 'declares [0-9]* attribute(s): .*' "$log" | tail -1)"
    shots="$OUT/${name%.zip}"
    rm -rf "$shots"
    mkdir -p "$shots"
    for scenario in "${SCENARIOS[@]}"; do
        verdict="NO REPORT"
        if grep -q "scenario '$scenario' PASS" "$log"; then
            verdict="PASS"
        elif grep -q "scenario '$scenario' FAIL" "$log"; then
            verdict="FAIL"
        elif grep -q "scenario '$scenario' ERROR" "$log"; then
            verdict="ERROR"
        fi
        printf '%-52s %-24s %-9s %s\n' "$name" "$scenario" "$verdict" "$attributes" >> "$SUMMARY"
        if [ -d "build/ldlib2-uitest/screenshots/$scenario" ]; then
            mkdir -p "$shots/$scenario"
            cp "build/ldlib2-uitest/screenshots/$scenario"/*.png "$shots/$scenario"/ 2>/dev/null
        fi
    done
    # ⚠️ The scenario's own numbers — the pixel counts and the lighting ratio — go to report.json
    # and NOT to the console, so without this line every per-pack measurement is destroyed by the
    # next pack's run. That is how the first sweep ended with 23 verdicts and no data behind them.
    cp build/ldlib2-uitest/report.json "$shots"/ 2>/dev/null
done

echo
echo "=== summary"
cat "$SUMMARY"
