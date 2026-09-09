"""Mutation check for the preview viewports' Display Info readout (Persona's Mesh Info).

Applies one deliberate defect at a time, runs the suite that claims to cover it, and reports
whether it noticed. A mutation that SURVIVES is a claim the tests do not actually make.

Two tables, because this feature is in two halves:

  * the counting and the lines — JUnit, a few seconds each:

        python tools/mutate_preview_stats.py

  * the drawing and the switch that gates it, which only exist with a client:

        python tools/mutate_preview_stats.py --uitest

    Each entry there is one full ``es_clip_authoring`` (~70 s).

The runner — the launcher, the compile-failure guard, the baseline check and the sweep — is
borrowed from tools/mutate_notify.py, the way mutate_montage/script/rpc borrow it.
"""
import importlib.util
import pathlib
import subprocess
import sys

_spec = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(_mod)

STATS = "src/main/java/com/lowdragmc/entitystudio/gui/editor/view/PreviewStats.java"
OVERLAY = "src/main/java/com/lowdragmc/entitystudio/gui/editor/view/PreviewStatsOverlay.java"
ADAPTER = "src/main/java/com/lowdragmc/entitystudio/gui/editor/prefab/PrefabSceneAdapter.java"

# (suites, label, path, old, new)
MUTATIONS = [
    # ⚠️ There was an `if (!object.isEnabled()) return counts;` here as well, and this sweep found
    # that deleting it changed nothing: isActive() already means "and everything above me is on
    # too". It was removed rather than left as an untested second gate — see PreviewStats.count.
    ("*PreviewStatsTest*",
     "a switched-off renderer is counted anyway",
     STATS,
     "            if (component instanceof MeshRendererBase renderer && renderer.isActive()) {",
     "            if (component instanceof MeshRendererBase renderer) {"),

    ("*PreviewStatsTest*",
     "children are not counted",
     STATS,
     "        for (ESObject child : object.childObjects()) {\n            counts = count(child, counts);\n        }",
     "        for (ESObject child : object.childObjects()) {\n            count(child, counts);\n        }"),

    ("*PreviewStatsTest*",
     "only the first submesh of a mesh is counted",
     STATS,
     "        for (int i = 0; i < mesh.submeshCount(); i++) {",
     "        for (int i = 0; i < Math.min(1, mesh.submeshCount()); i++) {"),

    ("*PreviewStatsTest*",
     "indices are counted as triangles",
     STATS,
     "            triangles += submesh.indices().length / 3;",
     "            triangles += submesh.indices().length;"),

    ("*PreviewStatsTest*",
     "a renderer with no mesh yet still counts as a mesh",
     STATS,
     "        if (mesh == null) {\n            return counts;   // a renderer whose mesh has not resolved draws nothing\n        }",
     "        if (mesh == null) {\n            return counts.plus(0, 0);\n        }"),

    ("*PreviewStatsTest*",
     "the bone count overwrites the counts it was added to",
     STATS,
     "        public Counts withBones(int bones) {\n            return new Counts(triangles, vertices, meshes, bones);",
     "        public Counts withBones(int bones) {\n            return new Counts(0, 0, 0, bones);"),

    ("*PreviewStatsReadoutTest*",
     "an unmeasured viewport reports a cost of zero",
     STATS,
     "        if (millis < 0f) {\n            return \"-\";\n        }",
     "        if (false) {\n            return \"-\";\n        }"),

    ("*PreviewStatsReadoutTest*",
     "sub-millisecond costs are rounded to two decimals, which reads as unmeasured",
     STATS,
     "        return String.format(Locale.ROOT, millis < 1f ? \"%.3f ms\" : \"%.2f ms\", millis);",
     "        return String.format(Locale.ROOT, \"%.2f ms\", millis);"),

    ("*PreviewStatsReadoutTest*",
     "a viewport with no particle scene says it has none in the air",
     STATS,
     "        if (particles >= 0) {",
     "        if (particles > 0) {"),

    ("*PreviewStatsReadoutTest*",
     "the smoothing latches on the first reading instead of averaging",
     STATS,
     "            millis = millis < 0f ? sample : millis + (sample - millis) * WEIGHT;",
     "            millis = millis < 0f ? sample : millis;"),

    ("*PreviewStatsReadoutTest*",
     "big counts are printed in full, past the corner they are drawn in",
     STATS,
     "        if (value < 10_000) {\n            return Integer.toString(value);\n        }",
     "        if (true) {\n            return Integer.toString(value);\n        }"),
]

# One es_clip_authoring per entry — the drawing, and the switch that decides whether it happens.
UITEST_MUTATIONS = [
    ("the readout draws whatever the option says",
     OVERLAY,
     "        if (!shown.getAsBoolean()) {\n            return;\n        }",
     "        if (false) {\n            return;\n        }"),

    ("the option is read once, at the wrong end: the readout never appears",
     OVERLAY,
     "    public static boolean isShown() {\n        return EditorPrefs.flag(EditorPrefs.SHOW_STATS, false);",
     "    public static boolean isShown() {\n        return false;"),

    ("the menu entry writes nothing",
     OVERLAY,
     "                on -> EditorPrefs.setFlag(EditorPrefs.SHOW_STATS, on));",
     "                on -> {\n                });"),

    ("the readout counts a body that is no longer on screen (the tree captured once)",
     OVERLAY,
     "                Skeleton skeleton = rig.get();\n"
     "                return PreviewStats.of(root.get())\n"
     "                        .withBones(skeleton == null ? 0 : skeleton.jointCount());",
     "                return PreviewStats.of(root.get());"),

    ("the animation cost is never measured",
     ADAPTER,
     "            animationTime.sample(System.nanoTime() - started);",
     "            if (false) animationTime.sample(System.nanoTime() - started);"),
]


def run_uitest(_entry=None):
    """@return None when the scenario passed (the mutation SURVIVED), else why it did not.

    ⚠️ Through the PARALLEL runner with one job, and not a bare ``runClient -PldTest=...``. The
    direct run was tried first and its <b>baseline</b> failed — on a window-drag step nine sections
    before anything this feature touches, which the same commit passes under ``runParTest``. Two
    runners, two answers; the one the suite is verified with is the one a sweep has to use, or every
    "killed" below is the runner's and not the mutation's.
    """
    # ⚠️ encoding + errors are not optional here: a client run prints bytes that Windows' default
    # cp1252 cannot decode, and the reader thread dies with stdout None — which this function would
    # then read as "the run failed", i.e. as every mutation being killed.
    proc = subprocess.run(
        _mod.launcher() + ["runParTest", "verifyParTest", "-PldTest=es_clip_authoring",
                           "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                           "--console=plain"],
        capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=1800)
    text = proc.stdout + proc.stderr
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = pathlib.Path("build/ldlib2-uitest-par/shard0/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "status    : PASS" in said:
        return None
    lines = [line.strip() for line in said.splitlines()
             if "[FAIL]" in line or "[ERR ]" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 0)
    if not table:
        print("no uitest mutation label contains", repr(only))
        return
    # ⚠️ The baseline first, always. A harness whose runs fail for a reason of their own reports
    # every mutation as killed — an earlier sweep in this project did exactly that for a whole
    # outing, and every "killed" in it meant nothing.
    fails = run_uitest()
    if fails:
        print("ABORTED: es_clip_authoring does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, run_uitest, lambda entry: entry)


def main_junit(only=None):
    """The borrowed sweep over THIS file's table — mutate_notify's own main() reads its own."""
    table = _mod.select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table
                    for p in (suites if isinstance(suites, list) else [suites])})
    fails = _mod.run_tests(every)
    if fails:
        print("ABORTED: the suites do not pass unmutated, so nothing below would mean anything:",
              *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_tests(entry[0]), lambda entry: entry[1:])


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main_junit(only)
