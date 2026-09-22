"""Mutation check for the shared settings collection — Unreal's UMoverComponent::SharedSettings.

Settings were one struct with every number anybody shared, admitted to by a rule I invented ("at
least two modes have to read it"). They are a collection of typed bundles now, each declared by the
modes and transitions that read it.

    python tools/mutate_settings.py             # the JUnit table
    python tools/mutate_settings.py --gametest  # the GameTest table (one full run per entry)

⚠️⚠️⚠️ The entry worth reading is "a slow does not reach the swim speed". That was not a mutation
when it was written — it was the shipped behaviour. The swim and fly speeds were fields on their
modes, a modifier derives SETTINGS, so every movement debuff in the game silently stopped applying
the moment a body stepped into water and started again when it climbed out. Nothing threw, nothing
logged, and no test could see it because no test had a slowed body in a pond.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

SHARED = "src/main/java/com/lowdragmc/entitystudio/core/movement/SharedSettings.java"
COMMON = "src/main/java/com/lowdragmc/entitystudio/core/movement/settings/CommonLegacySettings.java"
SCALED = "src/main/java/com/lowdragmc/entitystudio/core/movement/modifier/ScaledSpeedModifier.java"
CAP = "src/main/java/com/lowdragmc/entitystudio/core/movement/modifier/SpeedCapModifier.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
WALKING = "src/main/java/com/lowdragmc/entitystudio/core/movement/modes/WalkingMode.java"
FLUID = "src/main/java/com/lowdragmc/entitystudio/core/movement/transitions/EnterFluidTransition.java"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the collection ----

    ("*SharedSettingsTest*",
     "installing replaces the bundle, so a refresh throws away everything the author set",
     SHARED,
     "        T existing = (T) byIndex[index];\n"
     "        if (existing == null) {\n"
     "            existing = type.create();\n"
     "            byIndex[index] = existing;\n"
     "        }\n"
     "        return existing;",
     "        T fresh = type.create();\n"
     "        byIndex[index] = fresh;\n"
     "        return fresh;"),

    # ⚠️⚠️⚠️ The trap one level up from the vector one: a derived collection holding the author's
    # objects has every modifier writing straight into the prefab.
    ("*SharedSettingsTest*",
     "the derived collection shares the author's bundles, so a modifier writes the prefab",
     SHARED,
     "            if (byIndex[i] == null) {\n"
     "                byIndex[i] = MovementSettingsTypes.byIndex(i).create();\n"
     "            }\n"
     "            byIndex[i].copyFrom(source);",
     "            byIndex[i] = source;"),

    ("*SharedSettingsTest*",
     "a bundle the author does not carry survives in the derived copy",
     SHARED,
     "            if (source == null) {\n"
     "                // the source does not carry this kind, so neither may the copy — a derived\n"
     "                // collection holding a bundle the author's does not is a mode reading numbers\n"
     "                // nobody set\n"
     "                byIndex[i] = null;\n"
     "                continue;\n"
     "            }",
     "            if (source == null) {\n"
     "                continue;\n"
     "            }"),

    # ⚠️ Registration order is not portable between installations; the Inspector and the NBT map
    # both walk this.
    ("*SharedSettingsTest*",
     "the bundles come back in registration order rather than by id",
     SHARED,
     "        for (MovementSettingsType<?> type : MovementSettingsTypes.sorted()) {",
     "        for (int i = 0; i < MovementSettingsTypes.count(); i++) {\n"
     "            MovementSettingsType<?> type = MovementSettingsTypes.byIndex(i);"),

    # ---- the defect this whole refactor exists for ----

    ("*MovementModifierTest*",
     "a slow does not reach the swim speed, so every debuff stops applying in water",
     SCALED,
     "        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);\n"
     "        if (water != null) {\n"
     "            water.swimSpeed *= speedScale;\n"
     "            water.verticalSwimSpeed *= speedScale;\n"
     "        }",
     ""),

    ("*MovementModifierTest*",
     "a slow does not reach the fly speed, so every debuff stops applying in the air",
     SCALED,
     "        FlightSettings flight = settings.get(FlightSettings.TYPE);\n"
     "        if (flight != null) {\n"
     "            flight.flySpeed *= speedScale;\n"
     "            flight.verticalSpeed *= speedScale;\n"
     "        }",
     ""),

    ("*MovementModifierTest*",
     "a speed cap holds only on the ground, so a player can step into water to exceed it",
     CAP,
     "        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);\n"
     "        if (water != null) {\n"
     "            water.swimSpeed = Math.min(water.swimSpeed, cap);\n"
     "        }",
     ""),

    # ⚠️ A mover that carries no such bundle must be unharmed, not thrown at. A flying sword with
    # no swim mode is a perfectly good mover.
    ("*MovementModifierTest*",
     "a modifier assumes every mover carries every bundle and throws on the ones that do not",
     SCALED,
     "        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);\n"
     "        if (water != null) {\n"
     "            water.swimSpeed *= speedScale;",
     "        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);\n"
     "        {\n"
     "            water.swimSpeed *= speedScale;"),

    # ---- what a mover ends up carrying ----

    ("*SharedSettingsRefreshTest*",
     "a refresh keeps bundles nothing declares any more",
     MOVER,
     "        settings.clear();\n"
     "        for (MovementSettingsType<?> type : sharedSettingsClasses()) {",
     "        for (MovementSettingsType<?> type : sharedSettingsClasses()) {"),

    ("*SharedSettingsRefreshTest*",
     "the modes' declarations are ignored, so a mover carries only what the component asked for",
     MOVER,
     "        for (MovementMode mode : modes.all()) {\n"
     "            for (MovementSettingsType<?> type : mode.sharedSettingsClasses()) {\n"
     "                settings.install(type);\n"
     "            }\n"
     "        }",
     ""),

    ("*SharedSettingsRefreshTest*",
     "the planar constraint is left to the modes, so no mover has one at all",
     MOVER,
     "        return List.of(PlanarConstraintSettings.TYPE);",
     "        return List.of();"),

    # ⚠️⚠️⚠️ "The settings are empty until something else happens to touch the modes" is not a rule
    # anybody would guess, find, or report as anything other than "movement does nothing".
    ("*SharedSettingsRefreshTest*",
     "asking for the settings does not build the table first, so a fresh mover answers null",
     MOVER,
     "    public SharedSettings settings() {\n"
     "        modes();\n"
     "        return settings;\n"
     "    }",
     "    public SharedSettings settings() {\n"
     "        return settings;\n"
     "    }"),

    # ---- the stance numbers, which moved out of the walking mode ----

    # ---- on disk ----

    ("*MovementComponentNbtTest*",
     "the settings bundles are never written, so an authored number does not survive a save",
     MOVER,
     "        for (MovementSettings bundle : settings.all()) {\n"
     "            put(settingTags, bundle.type().id(), bundle, provider);\n"
     "        }",
     ""),

    ("*MovementComponentNbtTest*",
     "the settings bundles are never read back, so a loaded prefab runs on the defaults",
     MOVER,
     "        for (MovementSettings bundle : settings.all()) {\n"
     "            read(settingTags, bundle.type().id(), bundle, provider);\n"
     "        }",
     ""),

    # ⚠️ The transition declared the swimming bundle so the depth would be there to read. Without
    # the declaration the bundle is still installed — the swimming MODE declares it too — which is
    # why this is about the rule reading it rather than about the declaration.
    ("*MovementComponentNbtTest*",
     "the fluid rule reads a hard-coded depth instead of the authored one",
     FLUID,
     "        return env.fluidHeight >= water.startImmersionDepth ? common.swimmingMovementMode : null;",
     "        return env.fluidHeight >= 0.6f ? common.swimmingMovementMode : null;"),

    (["*MoveSolverTest*", "*StanceTest*"],
     "the stance multipliers are ignored, so crouching and sprinting are the same speed",
     WALKING,
     "        StanceSettings stances = settings.get(StanceSettings.TYPE);\n"
     "        if (stances == null) {\n"
     "            return 1f;   // a mover whose author took the stance numbers away has one speed\n"
     "        }",
     "        StanceSettings stances = settings.get(StanceSettings.TYPE);\n"
     "        if (stances != null) {\n"
     "            return 1f;\n"
     "        }"),
]

GAMETEST_MUTATIONS = [
    # ⚠️⚠️⚠️ The shipped behaviour before this refactor, as a mutation.
    ("a slow does not reach the swim speed, so every debuff stops applying in water",
     SCALED,
     "        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);\n"
     "        if (water != null) {\n"
     "            water.swimSpeed *= speedScale;\n"
     "            water.verticalSwimSpeed *= speedScale;\n"
     "        }",
     ""),

    # ⭐ The three mode names are read, not merely declared. A settings field nothing consults is
    # the shape this project keeps catching itself in — "the rule was copied, the extension point
    # was not built" — so each of them is a mutation that has to kill something.
    ("a landing body ignores the authored ground mode and hands over to a literal",
     COMMON,
     "    public String groundMovementMode = MovementModes.WALKING;",
     "    public String groundMovementMode = \"es:definitely_not_walking\";"),

    ("a body leaving the ground ignores the authored air mode",
     COMMON,
     "    public String airMovementMode = MovementModes.FALLING;",
     "    public String airMovementMode = \"es:definitely_not_falling\";"),

    ("a body entering water ignores the authored swimming mode",
     COMMON,
     "    public String swimmingMovementMode = MovementModes.SWIMMING;",
     "    public String swimmingMovementMode = \"es:definitely_not_swimming\";"),
]

# uitest-only: (label, path, old, new). Each entry is one `es_movement_settings` (~25 s).
#
# ⚠️⚠️ The Inspector is a layer neither table above can reach. Every claim here is about what an
# author SEES — which group a number is in — and every one of them is green in the data tests
# whatever the panel does.
UITEST_MUTATIONS = [
    ("no group is drawn per settings bundle, so the numbers are nowhere in the Inspector",
     MOVER,
     "        for (MovementSettings bundle : settings.all()) {\n"
     "            addGroup(father, bundle.displayName(), bundle);\n"
     "        }",
     ""),

    ("every bundle's group is headed by its registry id rather than by its display name",
     MOVER,
     "            addGroup(father, bundle.displayName(), bundle);",
     "            addGroup(father, bundle.type().id(), bundle);"),

    # ⚠️ Only the component's own, so the ones the modes declared vanish — which on screen is a
    # mover that has a Planar Constraint group and no speeds at all.
    ("only the component's own bundles are drawn, so the modes' numbers disappear",
     MOVER,
     "        for (MovementMode mode : modes.all()) {\n"
     "            for (MovementSettingsType<?> type : mode.sharedSettingsClasses()) {\n"
     "                settings.install(type);\n"
     "            }\n"
     "        }",
     ""),

    ("the swim speed goes back on the swimming mode, where no modifier can reach it",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/settings/SwimmingSettings.java",
     "    @Configurable(name = \"es.movement.swim_speed\", tips = \"es.movement.swim_speed.tips\")\n"
     "    @ConfigNumber(range = {0, 20}, wheel = 0.1)\n"
     "    public float swimSpeed = 2.2f;",
     "    public float swimSpeed = 2.2f;"),
]

main = _mod.main


def run_uitest(_entry=None):
    """One `es_movement_settings` through the parallel runner; None when it passed (SURVIVED).

    ⚠️ Through `runParTest` rather than a bare `runClient -PldTest=…`: the two runners disagree,
    and the one the suite is verified with is the one a sweep has to use — `mutate_preview_stats`
    records a direct run whose baseline failed on a step nine sections from anything it touched.
    """
    import pathlib as _pathlib
    import subprocess
    proc = subprocess.run(
        _mod.launcher() + ["runParTest", "verifyParTest", "-PldTest=es_movement_settings",
                           "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                           "--console=plain"],
        capture_output=True, timeout=1800, **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = _pathlib.Path("build/ldlib2-uitest-par/shard0/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "status    : PASS" in said:
        return None
    lines = [line.strip() for line in said.splitlines() if "[FAIL]" in line or "[ERR ]" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 0)
    if not table:
        print("no uitest mutation label contains", repr(only))
        return
    fails = run_uitest()
    if fails:
        print("ABORTED: es_movement_settings does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, run_uitest, lambda entry: entry)


if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
