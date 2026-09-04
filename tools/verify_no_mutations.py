"""Is any mutation still sitting in the source?

⚠️ Run this before every commit that follows a mutation sweep. A sweep puts each file back in a
`finally:`, which does NOT run when the process is killed — so an interrupted sweep leaves whichever
mutation was in flight in the tree. One did: an entry row's click handler replaced by `e -> {}`,
committed, and caught only because a UI test that had been green went red. Grepping for `if (false)`
missed it; the mutation tables are the only reliable list, so this reads them.

    python tools/verify_no_mutations.py

Imports each script for its mutation tables only — never runs one.

It reports two things:
  * STILL MUTATED  — the mutated text is in the file and the original is not.
  * DRIFTED ANCHOR — the `old` text is not in the file at all. The mutation can no longer be
    applied, so its sweep would silently SKIP it and the coverage it claims is not being checked.
"""
import importlib.util
import pathlib
import sys

SCRIPTS = sorted(pathlib.Path("tools").glob("mutate_*.py"))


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


def main():
    if not SCRIPTS:
        # a "clean" printed with nothing read is the worst answer this could give
        print("no tools/mutate_*.py found - run this from the repository root")
        return 1
    stuck = []
    drifted = []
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
    if not stuck and not drifted:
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
    return 1


if __name__ == "__main__":
    sys.exit(main())
