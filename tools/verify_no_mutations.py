"""Is any mutation still sitting in the source?

⚠️ Run this before every commit that follows a mutation sweep. A sweep puts each file back in a
`finally:`, which does NOT run when the process is killed — so an interrupted sweep leaves whichever
mutation was in flight in the tree. One did: an entry row's click handler replaced by `e -> {}`,
committed, and caught only because a UI test that had been green went red. Grepping for `if (false)`
missed it; the mutation tables are the only reliable list, so this reads them.

    python tools/verify_no_mutations.py

Imports each script for its mutation tables only — never runs one.

It reports three things:
  * STILL MUTATED  — the mutated text is in the file and the original is not.
  * DRIFTED ANCHOR — the `old` text is not in the file at all. The mutation can no longer be
    applied, so its sweep would silently SKIP it and the coverage it claims is not being checked.
  * UNKNOWN SUITE  — a `--tests` pattern that no JUnit class under src/test answers to. Gradle
    <b>fails the build</b> for a pattern that selects nothing, and a sweep reads a failed build as
    the mutation having been killed — so a renamed test class turns every mutation that named it
    into a false "killed" without a single assertion running.
  * AMBIGUOUS ANCHOR — the `old` text is in the file more than once. The runner refuses those now;
    it used to mutate the first occurrence, wherever that was, and a mutation landing in another
    method survives exactly as if the tests did not test.
"""
import fnmatch
import importlib.util
import pathlib
import re
import sys

SCRIPTS = sorted(pathlib.Path("tools").glob("mutate_*.py"))
# ⚠️ src/test/java ONLY, deliberately: `--tests` selects within Gradle's `test` source set, and the
# GameTest classes ship with the mod under src/main. A pattern naming one of those really would
# select nothing, so reporting it is right rather than noise.
TEST_ROOT = pathlib.Path("src/test/java")
# A `--tests` pattern written straight into a runner rather than into a table — `mutate_blendprofile`
# has one. Those are invisible to `suite_patterns`, so they are read out of the source text instead;
# without this the whole of that file's coverage could go stale while this still printed "clean".
HARDCODED_PATTERN = re.compile(r'"--tests"\s*,\s*"([^"]+)"')


def table(script):
    spec = importlib.util.spec_from_file_location("_mut_" + pathlib.Path(script).stem, script)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)          # module level is only the table + defs
    # EVERY table, not just MUTATIONS + GAMETEST_MUTATIONS: naming them let MP_MUTATIONS — a whole
    # feature's multi-process claims — go unchecked here.
    entries = []
    for name in sorted(vars(module)):
        if name.endswith("MUTATIONS") and isinstance(getattr(module, name), (list, tuple)):
            entries.extend(getattr(module, name))
    return entries


def test_classes():
    """Every JUnit class Gradle's `test` task can run, by fully qualified name."""
    if not TEST_ROOT.is_dir():
        return []
    return [".".join(file.relative_to(TEST_ROOT).with_suffix("").parts)
            for file in TEST_ROOT.rglob("*.java")]


def suite_patterns(entry):
    """The `--tests` patterns an entry names, if it names any.

    A five-field entry starts with the suites, but not every script means a pattern by that:
    ``mutate_skeleton_ownership`` puts the word ``gametest`` or ``uitest`` there to pick a whole
    task. A pattern is told from a keyword by carrying a wildcard or a package dot, which is what
    Gradle matches a class name with.

    ⚠️ So a bare simple class name — ``--tests MontagePlayerTest``, which Gradle also accepts —
    would be read as a task keyword and skipped without a word. No table uses that form; if one
    ever does, this is why it went unchecked.
    """
    if len(entry) <= 4:
        return []
    first = entry[0]
    candidates = first if isinstance(first, list) else [first]
    return [p for p in candidates if isinstance(p, str) and ("*" in p or "." in p or "?" in p)]


def class_part(pattern):
    """The pattern without a trailing method name — `*FooTest.bars*` selects the class `*FooTest`.

    ⚠️ "Ends in a lowercase segment" also describes a bare PACKAGE pattern
    (``com.lowdragmc.entitystudio.core.montage``), which would be cut back to its parent and then
    match nothing. No table has one; if a package pattern is ever added, this is what to fix.
    """
    head, dot, tail = pattern.rpartition(".")
    if dot and tail and tail[:1].islower():
        return head
    return pattern


def matched_by(pattern, classes):
    # ⚠️ fnmatchcase, not fnmatch: fnmatch runs os.path.normcase first, which LOWERCASES on Windows
    # — so a rename that only changed a letter's case would match here and fail on Gradle, and this
    # tool would answer differently on Windows and on CI.
    wanted = class_part(pattern)
    return any(fnmatch.fnmatchcase(name, wanted) or fnmatch.fnmatchcase(name.rsplit(".", 1)[-1], wanted)
               for name in classes)


def main():
    if not SCRIPTS:
        # a "clean" printed with nothing read is the worst answer this could give
        print("no tools/mutate_*.py found - run this from the repository root")
        return 1
    classes = test_classes()
    if not classes:
        print("no JUnit sources under", TEST_ROOT, "- run this from the repository root")
        return 1
    stuck = []
    drifted = []
    unknown = []
    ambiguous = []
    for script in SCRIPTS:
        for entry in table(script):
            # the scripts differ in whether a suite is named first
            path, old, new = entry[-3], entry[-2], entry[-1]
            label = entry[-4] if len(entry) > 4 else entry[0]
            file = pathlib.Path(path)
            text = file.read_text(encoding="utf-8") if file.is_file() else ""
            # `new in text` is vacuously true when new is "" (a deletion), which would report every
            # deletion entry whose `old` had merely drifted as if the tree were mutated
            if new and new in text and old not in text:
                stuck.append((script, label, path))
            elif old not in text:
                drifted.append((script, label, path))
            elif text.count(old) > 1:
                ambiguous.append((script, label, path, text.count(old)))
            for pattern in suite_patterns(entry):
                if not matched_by(pattern, classes):
                    unknown.append((script, label, pattern))
        # and the patterns that are not in a table at all: mutate_blendprofile's runner has the one
        # suite it uses written into the subprocess call, so every one of its entries would report
        # as killed if that class were renamed, with nothing here to say so
        for pattern in HARDCODED_PATTERN.findall(pathlib.Path(script).read_text(encoding="utf-8")):
            if not matched_by(pattern, classes):
                unknown.append((script, "(a --tests pattern written into the runner)", pattern))
    if not stuck and not drifted and not unknown and not ambiguous:
        print("clean — no mutation is left in the source")
        return 0
    if stuck:
        print("STILL MUTATED:")
        for script, label, path in stuck:
            print(f"  - [{script}] {label}\n      {path}")
    if drifted:
        print("DRIFTED ANCHORS (the mutation no longer applies — re-anchor it against the file):")
        for script, label, path in drifted:
            print(f"  - [{script}] {label}\n      {path}")
    if unknown:
        print("UNKNOWN SUITES (no test class answers this --tests pattern, so Gradle would fail the "
              "build and the sweep would read that as a kill):")
        for script, label, pattern in unknown:
            print(f"  - [{script}] {label}\n      {pattern}")
    if ambiguous:
        print("AMBIGUOUS ANCHORS (the anchor is in the file more than once, so the sweep refuses it — "
              "anchor it on something only the intended place has):")
        for script, label, path, count in ambiguous:
            print(f"  - [{script}] {label}  ({count}x)\n      {path}")
    return 1


if __name__ == "__main__":
    sys.exit(main())
