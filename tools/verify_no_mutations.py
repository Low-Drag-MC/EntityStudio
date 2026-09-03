"""Is any mutation still sitting in the source?

⚠️ Run this before every commit that follows a mutation sweep. A sweep puts each file back in a
`finally:`, which does NOT run when the process is killed — so an interrupted sweep leaves whichever
mutation was in flight in the tree. One did: an entry row's click handler replaced by `e -> {}`,
committed, and caught only because a UI test that had been green went red. Grepping for `if (false)`
missed it; the mutation tables are the only reliable list, so this reads them.

    python tools/verify_no_mutations.py

Imports each script for its MUTATIONS table only — never runs one.
"""
import importlib.util
import pathlib
import sys

SCRIPTS = ["tools/mutate_blendprofile.py", "tools/mutate_skeleton_ownership.py", "tools/mutate_notify.py",
           "tools/mutate_script.py", "tools/mutate_rpc.py", "tools/mutate_montage.py"]


def table(script):
    spec = importlib.util.spec_from_file_location("_mut_" + pathlib.Path(script).stem, script)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)          # module level is only the table + defs
    return list(module.MUTATIONS) + list(getattr(module, "GAMETEST_MUTATIONS", []))


def main():
    stuck = []
    for script in SCRIPTS:
        for entry in table(script):
            # the two scripts differ in whether a suite is named first
            path, old, new = entry[-3], entry[-2], entry[-1]
            text = pathlib.Path(path).read_text(encoding="utf-8")
            if new in text and old not in text:
                stuck.append((script, entry[-4] if len(entry) > 4 else entry[0], path))
    if not stuck:
        print("clean — no mutation is left in the source")
        return 0
    print("STILL MUTATED:")
    for script, label, path in stuck:
        print(f"  - [{script}] {label}\n      {path}")
    return 1


if __name__ == "__main__":
    sys.exit(main())
