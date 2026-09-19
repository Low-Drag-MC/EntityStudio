"""Mutation check for the item, block and inventory renderers (doc 38).

Applies one deliberate defect at a time, runs the suite that claims to cover it, and reports whether
it noticed. A mutation that SURVIVES is a claim the tests do not actually make.

Two tables, because the feature has two halves and neither can be reached from JUnit — `ItemStack`
cannot even be class-initialised outside a launched game (see `ESComponent`):

    python tools/mutate_item_render.py --gametest    # where the stack comes from
    python tools/mutate_item_render.py --uitest      # whether it is drawn, and for whom

Each uitest entry is one parallel run of es_item_render (~35 s); each GameTest entry one dedicated
server boot (~20 s).

⚠️ Two things are deliberately NOT in these tables, because a SURVIVED entry left in a table reads as
"nobody covered this" when the truth is "nothing here can".

1. **The block's centring translate** (`VanillaDrawing.drawBlock`). Tried, SURVIVED. The scenario's
   pixel assertion is an A/B of the whole screen — it says "the renderers draw something", which is
   still true of a block half a block from where it belongs. Pinning the position would mean
   asserting where a particular pixel landed, which goes red when somebody moves a camera by a
   degree. The convention is stated in doc 38 §3 and in that method's own comment instead.

2. **The display context on the block path.** There is not one: `renderSingleBlock` has no such
   parameter, and that asymmetry with the item path is Minecraft's, not ours.

The runner (launcher, compile-failure guard, the sweep, ``--only``) is borrowed from
tools/mutate_notify.py, the way every other mutate_*.py in this directory does.
"""
import importlib.util
import pathlib
import subprocess
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

SLOT = "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/EntityItemSlot.java"
INVENTORY = "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/InventoryRendererComponent.java"
ITEM = "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/ItemRendererComponent.java"
DRAWING = "src/main/java/com/lowdragmc/entitystudio/client/prefab/VanillaDrawing.java"
ITEM_DRAWER = "src/main/java/com/lowdragmc/entitystudio/client/prefab/ItemDrawer.java"
CLIENT_COMPONENTS = "src/main/java/com/lowdragmc/entitystudio/client/prefab/ESClientComponents.java"

# (label, path, old, new) — each one run of the GameTest server
GAMETEST_MUTATIONS = [
    ("every named slot reads the main hand, so a helmet is drawn on the hand",
     SLOT,
     "            return host instanceof LivingEntity living "
     "? living.getItemBySlot(equipment) : ItemStack.EMPTY;",
     "            return host instanceof LivingEntity living "
     "? living.getItemBySlot(EquipmentSlot.MAINHAND) : ItemStack.EMPTY;"),

    ("'body' is wired to the chest slot, so animal armour draws what the chest holds",
     SLOT,
     '    BODY("body", EquipmentSlot.BODY),',
     '    BODY("body", EquipmentSlot.CHEST),'),

    ("the container index is not bounds-checked, so an index the entity lacks throws",
     SLOT,
     "        if (handler == null || containerSlot < 0 || containerSlot >= handler.getSlots()) {",
     "        if (handler == null) {"),

    ("a negative container index is stored as typed instead of clamped",
     INVENTORY,
     "        this.containerSlot = Math.max(0, containerSlot);",
     "        this.containerSlot = containerSlot;"),

    ("the container index stops being persisted, so it reloads as slot 0",
     INVENTORY,
     "    @Persisted\n    private int containerSlot;",
     "    private int containerSlot;"),

    # ⚠️ Anchored on the SIGNATURE as well as the body: `return stack;` also appears in the plain
    # accessor two methods up, and an anchor that matches twice mutates whichever comes first.
    ("the item renderer forgets its stack, so an authored prop draws nothing",
     ITEM,
     "    public ItemStack stackFor(@Nullable Entity host) {\n        return stack;",
     "    public ItemStack stackFor(@Nullable Entity host) {\n        return ItemStack.EMPTY;"),
]

# (label, path, old, new) — each one parallel run of es_item_render
UITEST_MUTATIONS = [
    ("the local player stands in for a missing host in the WORLD as well as in a preview",
     DRAWING,
     "        if (host != null || !component.isEditorTree()) {",
     "        if (host != null) {"),

    ("the preview never substitutes, so an editor viewport is permanently empty",
     DRAWING,
     "        return Minecraft.getInstance().player;",
     "        return null;"),

    # ⚠️ Re-anchored 2026-09-19: master's 69dd8700 split the call into `var stack = …` plus an
    # early return for an empty one, so the single line both of these hung off no longer exists.
    ("the drawer resolves the stack without a host, so a wearer's hand is never read",
     ITEM_DRAWER,
     "        var stack = component.stackFor(host);",
     "        var stack = component.stackFor(null);"),

    ("the author's display context is ignored and Minecraft's item-frame one used instead",
     ITEM_DRAWER,
     "        VanillaDrawing.drawItem(context, stack, component.displayContext(),",
     "        VanillaDrawing.drawItem(context, stack, "
     "net.minecraft.world.item.ItemDisplayContext.FIXED,"),

    ("the inventory renderer has no drawer registered, so it silently never draws",
     CLIENT_COMPONENTS,
     "        ComponentDrawers.register(ESComponents.of(\n"
     "                com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent.TYPE),\n"
     "                ItemDrawer.INSTANCE);\n",
     ""),

    ("the block renderer draws nothing at all",
     DRAWING,
     "        if (state == null || state.isAir()) {",
     "        if (state != null) {"),
]


def run_uitest(_entry=None):
    """One parallel run of es_item_render; None when it passed (SURVIVED).

    ⚠️ Through runParTest and not a bare ``runClient -PldTest=…``: the two runners disagree, and the
    one the suite is verified with is the one a sweep has to use.

    ⚠️⚠️ Over SSH, prefix the whole sweep with ``LDLIB2_TEST_EARLY_WINDOW=false`` — a ``-P`` property
    does not reach the child Gradle builds a parallel run forks. See mutate_renderer.run_uitest.
    """
    proc = subprocess.run(
        _mod.launcher() + ["runParTest", "verifyParTest",
                           "-PldTest=es_item_render",
                           "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                           "--console=plain"],
        capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=1800)
    text = proc.stdout + proc.stderr
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = pathlib.Path("build/ldlib2-uitest-par/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "PASS (1/1" in said:
        return None
    lines = [line.strip() for line in said.splitlines()
             if "FAIL" in line or "ERROR" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_gametest(only=None):
    table = _mod.select(GAMETEST_MUTATIONS, only, 0)
    if not table:
        print("no GameTest mutation label contains", repr(only))
        return
    fails = _mod.run_gametests()
    if fails:
        print("ABORTED: GameTest does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_gametests(), lambda entry: entry)


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 0)
    if not table:
        print("no uitest mutation label contains", repr(only))
        return
    fails = run_uitest()
    if fails:
        print("ABORTED: es_item_render does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, run_uitest, lambda entry: entry)


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main_gametest(only)
