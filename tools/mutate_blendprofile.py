"""Mutation check for the blend profile work.

Applies one deliberate defect at a time, runs the BlendProfile tests, and reports whether the
suite noticed. A mutation that SURVIVES is a claim the tests do not actually make.

Run from the repository root:  python tools/mutate_blendprofile.py
"""
import pathlib
import subprocess

MUTATIONS = [
    ("mask default 0 -> 1",
     "src/main/java/com/lowdragmc/entitystudio/core/skeleton/BlendProfileMode.java",
     'BLEND_MASK(0f, "es.blendprofile.mode.blend_mask")',
     'BLEND_MASK(1f, "es.blendprofile.mode.blend_mask")'),

    ("transition ignores its blend profile",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/nodes/StateMachineNode.java",
     "        out.blendPerJoint(tmp, alphas);",
     "        out.blendWith(tmp, alpha);"),

    ("compiler ignores blendMode (always branch filter)",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/compile/AnimGraphCompiler.java",
     'boolean useMasks = "BlendMask".equalsIgnoreCase(node.stringOption("blendMode", "BranchFilter"));',
     "boolean useMasks = false;"),

    ("expand ignores includeChildren",
     "src/main/java/com/lowdragmc/entitystudio/core/skeleton/BlendProfile.java",
     "            if (!entry.includeChildren()) {\n                continue;\n            }",
     "            if (true) {\n                continue;\n            }"),

    ("expand applies entries in reverse",
     "src/main/java/com/lowdragmc/entitystudio/core/skeleton/BlendProfile.java",
     "        for (Entry entry : entries) {\n            int bone = skeleton.indexOf(entry.bone());",
     "        for (Entry entry : entries.reversed()) {\n            int bone = skeleton.indexOf(entry.bone());"),

    ("weight factor no longer clamped to 1",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/BlendProfileWeights.java",
     "        return clamp(alpha * factor, ZERO_ANIMWEIGHT_THRESH, 1f);",
     "        return Math.max(alpha * factor, ZERO_ANIMWEIGHT_THRESH);"),

    ("time factor loses its instant-arrival branch",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/BlendProfileWeights.java",
     "        if (clampedFactor <= ZERO_ANIMWEIGHT_THRESH) {\n"
     "            return 1f;   // no time at all: this bone is already there\n        }",
     "        if (clampedFactor <= ZERO_ANIMWEIGHT_THRESH) {\n            return clamp01(alpha);\n        }"),

    ("binding drops the mode-mismatch report",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/AnimGraphBinding.java",
     "        if (!slot.accepts(resolved.mode())) {",
     "        if (false) {"),

    ("codec forgets entry order (sorts by bone)",
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/SkeletonCodec.java",
     "            for (BlendProfile.Entry boneEntry : profile.entries()) {",
     "            for (BlendProfile.Entry boneEntry : profile.entries().stream()"
     ".sorted(java.util.Comparator.comparing(BlendProfile.Entry::bone)).toList()) {"),

    ("the skeleton stops carrying its tables",
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/SkeletonCodec.java",
     "        writeProfiles(skeleton, tag);",
     "        if (false) writeProfiles(skeleton, tag);"),

    ("a named table is looked up on the wrong thing",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/AnimGraphBinding.java",
     "        BlendProfile resolved = skeleton.profile(slot.name());",
     "        BlendProfile resolved = null;"),

    # ⚠️ The runtime half of includeChildren, as opposed to expand()'s own. Until
    # BlendProfileSubtreeGraphTest existed this mutation SURVIVED: every graph-level test ran on the
    # chain root->spine->arm, where "arm and its subtree" and "arm" are the same set of bones.
    ("the binding strips includeChildren before expanding",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/AnimGraphBinding.java",
     "            profileWeights[i] = profile.expand(skeleton, diagnostics::add);",
     "            profileWeights[i] = new BlendProfile(profile.name(), profile.mode(),\n"
     "                    profile.entries().stream().map(e -> new BlendProfile.Entry(\n"
     "                            e.bone(), e.scale(), false)).toList())\n"
     "                    .expand(skeleton, diagnostics::add);"),

    ("a transition with no profile still reserves a slot",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/compile/AnimGraphCompiler.java",
     "        if (!profileRef.isEmpty()) {",
     "        if (true) {"),
]


def run_tests():
    # ⚠️ Through cmd on Windows, and by ABSOLUTE PATH. Two traps, one symptom:
    #   * Python will not CreateProcess a .bat directly, and `./gradlew` is a shell script
    #     CreateProcess cannot run either — a naive call fails with WinError 193/2;
    #   * and `cmd /c gradlew.bat` still fails here, because this machine sets
    #     NoDefaultCurrentDirectoryInExePath=1, so cmd does not look in the working directory.
    # Either way the RUN fails rather than the tests, which reads as "every mutation was killed".
    # This script reported a clean sweep of 12 while doing exactly that; see the baseline check in
    # main(), which is what makes it impossible to report again.
    launcher = pathlib.Path("gradlew.bat")
    if launcher.exists():
        command = ["cmd", "/c", str(launcher.resolve())]
    else:
        command = ["bash", "gradlew"]
    proc = subprocess.run(
        command + ["test", "--tests", "*BlendProfile*", "--console=plain", "-q"],
        capture_output=True, text=True, timeout=900)
    if proc.returncode == 0:
        return None
    lines = proc.stdout.splitlines() + proc.stderr.splitlines()
    fails = [line.strip() for line in lines if "FAILED" in line and ">" in line]
    return fails or ["(build failed)"]


def main():
    # ⚠️ The unmutated suite first. A harness whose runs fail for a reason of their own reports
    # every mutation as killed — the most convincing wrong answer available, and what this script
    # did for its whole first outing.
    baseline = run_tests()
    if baseline is not None:
        print("ABORTED: the suite does not pass unmutated, so nothing below would mean anything:",
              baseline[:2])
        return
    print("baseline   green")

    survived = []
    for label, path, old, new in MUTATIONS:
        target = pathlib.Path(path)
        original = target.read_text(encoding="utf-8")
        if old not in original:
            print(f"SKIPPED    {label}  <- mutation no longer applies, update this script")
            survived.append(label)
            continue
        target.write_text(original.replace(old, new, 1), encoding="utf-8")
        try:
            fails = run_tests()
        finally:
            target.write_text(original, encoding="utf-8")
        if fails is None:
            print(f"SURVIVED   {label}")
            survived.append(label)
        else:
            print(f"killed     {label}  ({len(fails)} failing)")
            for line in fails[:3]:
                print(f"             {line[:150]}")
    print()
    print("survived:", len(survived), "of", len(MUTATIONS))
    for label in survived:
        print("  -", label)


if __name__ == "__main__":
    main()
