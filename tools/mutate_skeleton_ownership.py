"""Mutation check for "the skeleton owns its own bones, and a blueprint can name a rig".

Applies one deliberate defect at a time, runs the suite that is supposed to notice, and reports
whether it did. A mutation that SURVIVES is a claim the tests do not actually make.

Two suites are used, because these behaviours live in two places:
  * ``gametest``  — the resource round trip and the editor's expansion arithmetic (headless).
  * ``uitest``    — the panels, which only exist with a client. ~40 s per mutation.

Run from the repository root:  python tools/mutate_skeleton_ownership.py
"""
import pathlib
import subprocess

GAMETEST = "gametest"
UITEST = "uitest"

MUTATIONS = [
    # ---- the preview model is a body, not the rig -------------------------------------------
    (UITEST, "the mismatch between the previewed body and the rig is never reported",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonPreviewPanel.java",
     "        Skeleton shown = previewedSkeleton();\n        if (shown == foreignFor) {",
     "        Skeleton shown = null;\n        if (shown == foreignFor) {"),

    (GAMETEST, "the editor expands tables against a bare rig instead of the document's",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonEditorState.java",
     "        BlendProfile profile = document.profileAsset(selected);",
     "        BlendProfile profile = null;"),

    (GAMETEST, "the weight cache never notices an edit",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonEditorState.java",
     "        if (weightsVersion == document.version() && key.equals(weightsProfile)) {",
     "        if (weightsVersion != -1 && key.equals(weightsProfile)) {"),

    (GAMETEST, "the weight cache never notices a change of table",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonEditorState.java",
     "        if (weightsVersion == document.version() && key.equals(weightsProfile)) {",
     "        if (weightsVersion == document.version()) {"),

    # ---- a blueprint can be pointed at a rig -------------------------------------------------
    # re-anchored 2026-09-05: the dropdown's own copy of the resolution is gone, it asks AbpRig
    # now -- so this is the same branch as "the skeleton pane resolves the preview model's rig"
    # below, and the two entries only differ in which check is supposed to notice.
    (UITEST, "the blend profile dropdown ignores the Target Skeleton",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/AbpRig.java",
     "        if (!blueprint.targetSkeleton().isEmpty()) {\n"
     "            return AssetLookup.findByRef(SkeletonResource.INSTANCE, blueprint.targetSkeleton());\n"
     "        }",
     "        if (false) {\n"
     "            return AssetLookup.findByRef(SkeletonResource.INSTANCE, blueprint.targetSkeleton());\n"
     "        }"),

    # re-anchored 2026-09-06: the rig choice moved out of the panel into the shared PreviewRig,
    # which every animation editor builds its subject through
    (UITEST, "the preview keeps the model's own rig even when one is named",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/preview/PreviewRig.java",
     "        return new Built(tree, root, modelRoot, poseSource, override.isEmpty() ? own : override, own);",
     "        return new Built(tree, root, modelRoot, poseSource, own, own);"),

    (UITEST, "the preview does not rebuild when the Target Skeleton changes",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/abp/AnimPreviewPanel.java",
     "        String subject = blueprint.previewSubject() + \"\\n\" + blueprint.targetSkeleton();",
     "        String subject = String.valueOf(blueprint.previewSubject());"),

    (GAMETEST, "the Target Skeleton is never written",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/resource/AnimationBlueprintResource.java",
     "        if (!blueprint.targetSkeleton().isEmpty()) {",
     "        if (false) {"),

    (GAMETEST, "the Target Skeleton is never read back",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/resource/AnimationBlueprintResource.java",
     "        blueprint.setTargetSkeleton(tag.getString(AnimationBlueprint.TARGET_SKELETON_TAG));",
     "        blueprint.setTargetSkeleton(\"\");"),

    (GAMETEST, "a blank Target Skeleton is written anyway, dirtying every existing blueprint",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/resource/AnimationBlueprintResource.java",
     "        if (!blueprint.targetSkeleton().isEmpty()) {",
     "        if (true) {"),

    # ---- the details pane's lists, which are what an author actually clicks ------------------
    (UITEST, "Add Blend Profile adds one without selecting it",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonDetailsPanel.java",
     "                            () -> state.setSelectedProfile(state.document.addProfile(\n"
     "                                    \"Blend Mask\", BlendProfileMode.BLEND_MASK))))",
     "                            () -> state.document.addProfile(\n"
     "                                    \"Blend Mask\", BlendProfileMode.BLEND_MASK)))"),

    (UITEST, "the reorder arrows are swapped",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonDetailsPanel.java",
     "                            () -> onSelected(current -> state.document.moveEarlier(current, entry))));",
     "                            () -> onSelected(current -> state.document.moveLater(current, entry))));"),

    (UITEST, "clicking an entry row does not focus its bone",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonDetailsPanel.java",
     "        row.addEventListener(UIEvents.MOUSE_DOWN, e -> state.setFocusedBone(entry.bone));",
     "        row.addEventListener(UIEvents.MOUSE_DOWN, e -> {});"),

    (UITEST, "a bone with no entry gets no editor, only a read-out",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonDetailsPanel.java",
     "        boolean isMask = selectedMode().isMask();\n"
     "        NumberConfigurator scale = new NumberConfigurator(\"es.skeleton.scale\",",
     "        boolean isMask = selectedMode().isMask();\n"
     "        if (!hasEntry(bone)) return group;\n"
     "        NumberConfigurator scale = new NumberConfigurator(\"es.skeleton.scale\","),

    # ⚠️ The two halves of "you can type more than one character into this pane". Both were absent
    # once, and the symptom was the same: the field vanished after the first keystroke.
    (UITEST, "the pane rebuilds on every document change again",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonDetailsPanel.java",
     "    private String signature() {\n"
     "        StringBuilder out = new StringBuilder();",
     "    private String signature() {\n"
     "        StringBuilder out = new StringBuilder();\n"
     "        out.append(state.document.version()).append('|');"),

    (UITEST, "the rebuild is not held off while a field has the keyboard",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonDetailsPanel.java",
     "        if (isChildFocused()) {\n"
     "            return;   // retried next tick",
     "        if (false) {\n"
     "            return;   // retried next tick"),

    (UITEST, "an entry row's x removes nothing",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonDetailsPanel.java",
     "                            () -> onSelected(current -> state.document.remove(current, entry.bone))));",
     "                            () -> { }));"),

    # ---- the authored transition's blend profile, which is a one-string join ------------------
    (GAMETEST, "the front-end reads the transition's blend profile under another key",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/AnimGraphFrontend.java",
     "                attrs.put(\"blendProfile\", result.readStringOption(\"blendProfile\", \"\"));",
     "                attrs.put(\"blendProfile\", result.readStringOption(\"blend_profile\", \"\"));"),

    (GAMETEST, "the front-end never copies the transition's blend profile at all",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/AnimGraphFrontend.java",
     "                attrs.put(\"blendProfile\", result.readStringOption(\"blendProfile\", \"\"));",
     "                attrs.put(\"blendProfile\", \"\");"),

    # ---- the rig check, and the pane that makes a bone name typeable -------------------------
    (GAMETEST, "a branch filter bone is never checked against the rig",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/RigValidation.java",
     "                if (rig.indexOf(entry.bone()) < 0) {",
     "                if (false) {"),

    (GAMETEST, "a mask of the wrong kind is accepted",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/RigValidation.java",
     "        if (profile.mode().isMask() != wanted.isMask()) {",
     "        if (false) {"),

    (GAMETEST, "a transition profile of the wrong kind is accepted",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/RigValidation.java",
     "        if (profile.mode().isMask()) {\n"
     "            problems.add(new Problem(uidOf(node), Component.translatable(\n"
     "                    \"es.rig.check.transition_profile_is_a_mask\", name)));",
     "        if (false) {\n"
     "            problems.add(new Problem(uidOf(node), Component.translatable(\n"
     "                    \"es.rig.check.transition_profile_is_a_mask\", name)));"),

    (GAMETEST, "a table's own missing bones are not reported",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/RigValidation.java",
     "            if (rig.indexOf(entry.bone()) < 0 && !missing.contains(entry.bone())) {",
     "            if (false) {"),

    (GAMETEST, "the rig check fires even when no rig is known",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/RigValidation.java",
     "        if (rig == null) {\n            return problems;\n        }",
     "        if (rig == null) {\n            problems.add(new Problem(null, Component.empty()));\n"
     "            return problems;\n        }"),

    # re-anchored 2026-09-05: RigDrop is not told the node any more (the node-wide drop is gone,
    # and a GameTest cannot reach the row that now decides the mode). What survives of this claim
    # is the bone target refusing a table -- the same mistake, minus the mode.
    # re-anchored 2026-09-07: RigDrop.boneOf now delegates to DraggedRigItem.boneOf, which is where
    # the rule lives (it was written out twice). SkeletonProfileGameTest still calls RigDrop.boneOf,
    # so it reaches this line through the delegation; BoneNameConfigurator reaches it directly.
    (GAMETEST, "a node in blend mask mode still takes a dropped bone",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/DraggedRigItem.java",
     "        return dragged instanceof DraggedRigItem item && item.isBone() ? item.name() : null;",
     "        return dragged instanceof DraggedRigItem item ? item.name() : null;"),

    (GAMETEST, "a mask layer takes a transition profile",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/RigDrop.java",
     # re-anchored 2026-09-05: the rule is maskOf's own, and it asks what kind was dragged
     "        return dragged instanceof DraggedRigItem item && item.isProfileFor(BlendProfileMode.BLEND_MASK)\n"
     "                ? item.name() : null;",
     "        return dragged instanceof DraggedRigItem item && item.kind() == DraggedRigItem.Kind.PROFILE\n"
     "                ? item.name() : null;"),

    (UITEST, "the graph never runs the rig check",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/AnimGraph.java",
     "            RigValidation.report(graphModel, logger);",
     "            if (false) RigValidation.report(graphModel, logger);"),

    # re-anchored 2026-09-24 on the line after: the condition alone is in AbpRig twice (nameOf asks
    # it too), and this is about resolve() — which the runner happened to pick, being first
    (UITEST, "the skeleton pane resolves the preview model's rig even when a target is named",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/AbpRig.java",
     "        if (!blueprint.targetSkeleton().isEmpty()) {\n"
     "            return AssetLookup.findByRef(SkeletonResource.INSTANCE, blueprint.targetSkeleton());",
     "        if (false) {\n"
     "            return AssetLookup.findByRef(SkeletonResource.INSTANCE, blueprint.targetSkeleton());"),

    # re-anchored 2026-09-07: the bone tree is the shared SkeletonTreePanel now, so this is where
    # every editor's bone rows become a drag source
    (UITEST, "the bones are not a drag source",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/SkeletonTreePanel.java",
     "        tree.setDraggable(true)",
     "        tree.setDraggable(false)"),

    # ---- the lists have to follow the document while a field holds the keyboard --------------
    (UITEST, "the lists only refresh when the pane is rebuilt",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/skeleton/LiveRowList.java",
     "        addEventListener(UIEvents.TICK, e -> refresh());",
     "        // addEventListener(UIEvents.TICK, e -> refresh());"),

    # ⚠️ NOT mutated here: "the rename setter captures the name it was built with".
    #
    # That was the real bug — the setter closed over the selected profile's NAME, which a rename
    # makes into a different key, so typing "Torso" over "UpperBody" renamed it to "T" and every
    # later keystroke renamed a profile that no longer existed. It needs no synthetic mutation
    # because the scenario was written against the bug and watched to fail on it: "the document
    # renamed it" and "and the row says the new name" both went red before the capture was removed.
    #
    # Two attempts to express it as a one-line mutation were worse than nothing and are recorded so
    # nobody writes them a third time: reading "the first profile in the document" is EQUIVALENT to
    # reading the selected one when the fixture has a single profile, and declaring the captured
    # local without using it changes no behaviour at all. A mutation that cannot fail proves nothing.

    # ---- the layers are a list, and the pins follow it ---------------------------------------
    (GAMETEST, "removing a layer leaves the ones below it wired to the pin they used to be on",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/nodes/"
     "LayeredBlendPerBoneEditorNode.java",
     "            int from = wanted.get(i).origin();",
     "            int from = i;"),

    (GAMETEST, "every edit re-defines the node, so typing rebuilds the field being typed in",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/nodes/"
     "LayeredBlendPerBoneEditorNode.java",
     "        boolean structural = wanted.size() != before;",
     "        boolean structural = true;"),

    (GAMETEST, "the last layer can be removed after all",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/nodes/"
     "LayeredBlendPerBoneEditorNode.java",
     "        if (layer < 0 || layer >= next.size() || next.size() <= 1) {",
     "        if (layer < 0 || layer >= next.size()) {"),

    (GAMETEST, "an unfilled bone row is dropped on the way in, so + adds nothing",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/BranchFilters.java",
     "            entries.add(new Entry(bone, depth));",
     "            if (!bone.isEmpty()) entries.add(new Entry(bone, depth));"),

    (GAMETEST, "an unfilled row reaches the weight table as a bone with no name",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/AnimGraphFrontend.java",
     "                    BranchFilters.named(BranchFilters.entriesAt(filters, i));",
     "                    BranchFilters.entriesAt(filters, i);"),

    # ⚠️ The UI half. The gametests above cannot press a button, and the button aimed at nothing
    # twice over while this was being written — once with the node off-screen entirely, once with
    # only its second layer below the canvas. Both times every count() passed.
    # ⚠️ The half a model-only assertion is blind to. This shipped: the drop wrote the option and
    # the dropdown went on reading "None", and the test passed because it read the option too.
    (UITEST, "a dropped table is written but the dropdown is never told",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/nodes/BlendProfileOptions.java",
     "                    setValue(((com.lowdragmc.entitystudio.gui.editor.skeleton\n"
     "                            .DraggedRigItem) object).name(), true);",
     "                    updateValueActively(((com.lowdragmc.entitystudio.gui.editor.skeleton\n"
     "                            .DraggedRigItem) object).name());"),

    (UITEST, "the + button builds a row but never tells the node",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/nodes/"
     "LayerListConfigurator.java",
     "        setOnUpdate(node::setLayers);",
     "        setOnUpdate(layers -> { });"),

    # ⚠️ A third mutation that CANNOT fail, recorded so nobody writes it a fourth time: forcing
    # setLayers down its "no re-define" path (`if (true)`) does not stop the + button growing a pin.
    # LDLib2 registers a listener on each option's constant in OptionBuilder.build, so any change
    # that arrives through a configurator re-defines the node on its own — the call in setLayers is
    # what the PROGRAMMATIC callers (addLayer, RigDrop, the raw field) need, and only the game tests
    # can hold that half up. Verified by tracing onDefinePorts, not assumed:
    #   Constant.notifyListeners -> OptionBuilder.lambda$build$1 -> NodeModel.defineNode
]


def gradle():
    # ⚠️ Through cmd on Windows, and by ABSOLUTE PATH. Two traps, one symptom:
    #   * Python will not CreateProcess a .bat directly, and `./gradlew` is a shell script
    #     CreateProcess cannot run either — a naive call fails with WinError 193/2;
    #   * and `cmd /c gradlew.bat` still fails here, because this machine sets
    #     NoDefaultCurrentDirectoryInExePath=1, so cmd does not look in the working directory.
    # Both fail the run rather than the tests, which reads as "every mutation was killed" — a
    # perfect score for a harness that never compiled anything. The baseline check below is what
    # makes that impossible to report; this is what makes it not happen.
    launcher = pathlib.Path("gradlew.bat")
    if launcher.exists():
        return ["cmd", "/c", str(launcher.resolve())]
    return ["bash", "gradlew"]


def run(suite):
    """@return None when the suite passed (the mutation SURVIVED), else why it did not.

    ⚠️ A mutation that does not COMPILE is reported separately rather than as a kill. "The build
    broke" and "the tests noticed" look identical from a return code, and a script that conflated
    them would report a perfect score for a set of mutations none of which a test ever ran against.
    """
    if suite == GAMETEST:
        args = ["runGameTestServer", "--console=plain"]
        marker = "required tests passed"
    else:
        args = ["runClient", "-PldTest=es_skeleton_editor", "--console=plain"]
        marker = "status    : PASS"
    proc = subprocess.run(gradle() + args, capture_output=True, text=True, timeout=1800)
    output = proc.stdout + proc.stderr
    if marker in output:
        return None
    broken = [line.strip() for line in output.splitlines() if ".java:" in line and "error:" in line]
    if broken:
        return ["!! DID NOT COMPILE — not a kill: " + broken[0][:120]]
    interesting = ("CHECK FAILED", "timed out after", "[FAIL] step", "Test ", "FAILED")
    lines = [line.strip() for line in output.splitlines()
             if any(token in line for token in interesting)]
    return lines or ["(failed with no recognisable report)"]


def verify_clean():
    """Every mutation reverted?

    ⚠️ Run this before committing, and run it first thing here. A sweep restores each file in a
    `finally:`, which does NOT run if the process is killed — and a killed sweep leaves whichever
    mutation was in flight sitting in the source. One did exactly that: `e -> {}` in place of an
    entry row's click handler, committed, and found only because a UI test that had been green went
    red. Grepping for `if (false)` missed it, because not every mutation looks like that; the
    mutation table itself is the only reliable list.
    """
    stuck = []
    for _suite, label, path, old, new in MUTATIONS:
        text = pathlib.Path(path).read_text(encoding='utf-8')
        if new in text and old not in text:
            stuck.append((label, path))
    return stuck


def main(only=None):
    """@param only comma-separated substrings; run just the mutations whose label contains one
    of them. A full sweep is ~40 min and a change usually adds three — a
    change usually adds three. The baseline still runs, because a harness that cannot run the suite
    at all reports every mutation as killed."""
    parts = [] if only is None else [p.strip() for p in only.split(',') if p.strip()]
    selected = [m for m in MUTATIONS if not parts or any(p in m[1] for p in parts)]
    if not selected:
        print(f"no mutation matches {only!r}")
        return
    stuck = verify_clean()
    if stuck:
        print("ABORTED: a mutation is still in the source — a previous run was killed before it "
              "could put it back. Revert these first:")
        for label, path in stuck:
            print(f"  - {label}\n      {path}")
        return

    # ⚠️ The baseline, first, for every suite this run will use. A harness whose runs fail for a
    # reason of their own reports every mutation as killed, which is the most convincing wrong
    # answer available — and is exactly what this script did until the launcher above was fixed.
    for suite in sorted({suite for suite, *_ in selected}):
        baseline = run(suite)
        if baseline is not None:
            print(f"ABORTED: the {suite} suite does not pass unmutated, so nothing below would "
                  f"mean anything: {baseline[:2]}")
            return
        print(f"baseline   [{suite}] green")

    survived = []
    for suite, label, path, old, new in selected:
        target = pathlib.Path(path)
        original = target.read_text(encoding="utf-8")
        if old not in original:
            print(f"SKIPPED    [{suite}] {label}  <- no longer applies, update this script")
            survived.append(label)
            continue
        target.write_text(original.replace(old, new, 1), encoding="utf-8")
        try:
            fails = run(suite)
        finally:
            # ⚠️ By string replacement, never `git checkout --`: this worktree has uncommitted work
            # and a checkout has destroyed a whole afternoon of it once already.
            target.write_text(original, encoding="utf-8")
        if fails is None:
            print(f"SURVIVED   [{suite}] {label}")
            survived.append(label)
        else:
            print(f"killed     [{suite}] {label}")
            for line in fails[:2]:
                print(f"             {line[:150]}")
    print()
    print("survived:", len(survived), "of", len(selected))
    for label in survived:
        print("  -", label)


if __name__ == "__main__":
    import sys
    if "--verify" in sys.argv:
        # `python tools/mutate_skeleton_ownership.py --verify` — run before committing
        left = verify_clean()
        print("clean" if not left else "STILL MUTATED: " + ", ".join(l for l, _ in left))
        sys.exit(1 if left else 0)
    only = None
    if "--only" in sys.argv:
        only = sys.argv[sys.argv.index("--only") + 1]
    main(only)
