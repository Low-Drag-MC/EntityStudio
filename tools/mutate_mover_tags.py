"""Mutation check for the mover's gameplay tags (R10).

What tags a body holds (each mode's own, running moves' and modifiers', the stance's, the ones added
from outside), what the simulation does by them (root motion keeping gravity where the state says,
landing held off), ending features by tag, the tag events, the wire, and the nodes over all of it.

    python tools/mutate_mover_tags.py              # the JUnit table
    python tools/mutate_mover_tags.py --gametest   # the GameTest table (a full server run each)
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/movement/"
MODES = CORE + "modes/"
STATE_TAGS = CORE + "StateTags.java"
LAYERED = CORE + "layered/LayeredMoveGroup.java"
MODIFIERS = CORE + "modifier/MovementModifierGroup.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
CHARACTER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/CharacterMovementComponent.java"
SCRIPT = "src/main/java/com/lowdragmc/entitystudio/runtime/script/"

TAGS = ["*MoverTagsTest*"]
API = ["*MoverGameplayTagsTest*"]
BOTH = TAGS + API
WIRE = ["*TagWireTest*", "*LayeredMoveTest*", "*MovementModifierTest*"]
SAVE = ["*MovementComponentNbtTest*"]

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- each mode's own ----
    (BOTH,
     "walking is not on the ground",
     MODES + "WalkingMode.java",
     "new GameplayTagContainer(List.of(MoverTags.IS_ON_GROUND));",
     "new GameplayTagContainer();"),

    (TAGS,
     "falling does not ask for root motion to keep its gravity",
     MODES + "FallingMode.java",
     "MoverTags.IS_IN_AIR, MoverTags.IS_FALLING, MoverTags.SKIP_VERTICAL_ANIM_ROOT_MOTION));",
     "MoverTags.IS_IN_AIR, MoverTags.IS_FALLING));"),

    # ---- what the body holds ----
    (TAGS,
     "the tags added from outside are not asked",
     STATE_TAGS,
     "        if (exact ? external.hasTagExact(tag) : external.hasTag(tag)) {",
     "        if (false) {"),

    (TAGS,
     "an outside tag answers a parent asked exactly",
     STATE_TAGS,
     "        if (exact ? external.hasTagExact(tag) : external.hasTag(tag)) {",
     "        if (external.hasTag(tag)) {"),

    (BOTH,
     "the mode's tags are not asked",
     STATE_TAGS,
     "        if (mode != null && mode.hasGameplayTag(tag, exact)) {",
     "        if (false) {"),

    (TAGS,
     "a running modifier's tags are not asked",
     STATE_TAGS,
     "        if (state.modifiers.activeHasTag(tag, exact) || state.layered.activeHasTag(tag, exact)) {",
     "        if (state.layered.activeHasTag(tag, exact)) {"),

    (TAGS,
     "a running move's tags are not asked",
     STATE_TAGS,
     "        if (state.modifiers.activeHasTag(tag, exact) || state.layered.activeHasTag(tag, exact)) {",
     "        if (state.modifiers.activeHasTag(tag, exact)) {"),

    (TAGS,
     "the crouch's parent is not found asked loosely",
     STATE_TAGS,
     "(exact ? MoverTags.IS_CROUCHING.matchesExact(tag) : MoverTags.IS_CROUCHING.matches(tag));",
     "MoverTags.IS_CROUCHING.matchesExact(tag);"),

    (BOTH,
     "the mode's tags are not collected",
     STATE_TAGS,
     "            into.addAll(mode.gameplayTags());",
     "            into.addAll(GameplayTagContainer.EMPTY);"),

    (TAGS,
     "running modifiers' tags are not collected",
     STATE_TAGS,
     "        state.modifiers.collectActiveTags(into);\n",
     ""),

    (TAGS,
     "running moves' tags are not collected",
     STATE_TAGS,
     "        state.layered.collectActiveTags(into);\n",
     ""),

    (TAGS,
     "the crouch is not collected",
     STATE_TAGS,
     "        if (legs != null && legs.crouching) {\n            into.add(MoverTags.IS_CROUCHING);",
     "        if (false) {\n            into.add(MoverTags.IS_CROUCHING);"),

    (TAGS,
     "a montage's travel carries no tag of its own",
     CORE + "layered/MontageRootMotionMove.java",
     "            GameplayTagContainer.of(MoverTags.ANIM_ROOT_MOTION_MONTAGE).immutable();",
     "            GameplayTagContainer.EMPTY;"),

    (TAGS,
     "a kind's own tags are found by asking but missing from the collection",
     CORE + "layered/LayeredMove.java",
     "        into.addAll(kindGameplayTags());\n",
     ""),

    # ---- the groups ----
    (TAGS,
     "a modifier cancelled exactly is found by a parent",
     CORE + "modifier/MovementModifier.java",
     "        return exact ? gameplayTags.hasTagExact(tag) || kind.hasTagExact(tag)\n"
     "                : gameplayTags.hasTag(tag) || kind.hasTag(tag);",
     "        return gameplayTags.hasTag(tag) || kind.hasTag(tag);"),

    (TAGS,
     "a queued move cancelled by tag still starts",
     LAYERED,
     "        boolean any = queued.removeIf(move -> move.hasGameplayTag(tag, exact));",
     "        boolean any = false;"),

    (BOTH,
     "a cancelled move is still held",
     LAYERED,
     "            if (!move.cancelRequested && move.hasGameplayTag(tag, exact)) {\n                return true;",
     "            if (move.hasGameplayTag(tag, exact)) {\n                return true;"),

    (TAGS,
     "a cancelled move is still collected",
     LAYERED,
     "            if (!move.cancelRequested) {\n                move.collectGameplayTags(into);",
     "            if (true) {\n                move.collectGameplayTags(into);"),

    (API,
     "a queued move is not a feature",
     LAYERED,
     "        for (int i = 0; i < queued.size(); i++) {\n            if (queued.get(i).hasGameplayTag(tag, exact)) {",
     "        for (int i = 0; i < 0; i++) {\n            if (queued.get(i).hasGameplayTag(tag, exact)) {"),

    (API,
     "a queued modifier is not a feature",
     MODIFIERS,
     "        return activeHasTag(tag, exact) || anyHas(queued, tag, exact);",
     "        return activeHasTag(tag, exact);"),

    # ---- what the simulation does by them ----
    (TAGS,
     "root motion that overrides everything overrides the fall too",
     LAYERED,
     "            return MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY;",
     "            return mix;"),

    (TAGS,
     "any move that overrides everything keeps the fall, root motion or not",
     LAYERED,
     "                && move.hasGameplayTag(MoverTags.ANIM_ROOT_MOTION, false)\n",
     ""),

    (TAGS,
     "root motion keeps the vertical in every mode, asked for or not",
     LAYERED,
     "                && env.tags.has(state, MoverTags.SKIP_VERTICAL_ANIM_ROOT_MOTION, false)) {",
     "                ) {"),

    (TAGS,
     "a move that kept the fall zeroes it as it ends",
     LAYERED,
     "        MoveMixMode mix = mixedAs(move, move.mixMode, state, env);",
     "        MoveMixMode mix = move.mixMode;"),

    (TAGS,
     "disabled landing lands anyway",
     MODES + "FallingMode.java",
     "        if (scratch.onGround && env.tags.heldBySimulation(state, MoverTags.DISABLE_LANDING, false)) {",
     "        if (false) {"),

    (TAGS,
     "a tag added from outside holds the landing off",
     MODES + "FallingMode.java",
     "env.tags.heldBySimulation(state, MoverTags.DISABLE_LANDING, false)",
     "env.tags.has(state, MoverTags.DISABLE_LANDING, false)"),

    (TAGS,
     "a body resting with landing held off is not touching the floor",
     MODES + "FallingMode.java",
     "            legs.land(1f);\n            if (state.velocity.y < 0f) {",
     "            legs.grounded = false;\n            if (state.velocity.y < 0f) {"),

    # ---- the wire and the save ----
    (WIRE,
     "a tag bound for disk is saved by this session's number",
     "src/main/java/com/lowdragmc/entitystudio/core/tags/TagWire.java",
     "        int index = out.onDisk() ? -1 : tag.netIndex();",
     "        int index = tag.netIndex();"),

    (WIRE,
     "a move's save is written into the wire buffer, so its tags go by number",
     LAYERED,
     "        ESStateBytes buffer = payload;\n        if (out.onDisk()) {",
     "        ESStateBytes buffer = payload;\n        if (false) {"),

    (WIRE,
     "a move's tags are read and dropped",
     CORE + "layered/LayeredMove.java",
     "        TagWire.read(in, gameplayTags);",
     "        TagWire.read(in, new GameplayTagContainer());"),

    (TAGS,
     "a copied move forgets its tags",
     CORE + "layered/LayeredMove.java",
     "        into.gameplayTags.set(gameplayTags);",
     "        into.gameplayTags.clear();"),

    (SAVE,
     "a mode's tags are not a thing its Inspector writes",
     MODES + "WalkingMode.java",
     "    @Configurable(name = \"es.movement.mode.gameplay_tags\", tips = \"es.movement.mode.gameplay_tags.tips\")\n"
     "    public GameplayTagContainer gameplayTags",
     "    public GameplayTagContainer gameplayTags"),

    # ---- the component's API and events ----
    (API,
     "Cancel Features leaves the moves running",
     MOVER,
     "        any |= state.layered.cancelByTag(tag, exact);\n",
     ""),

    (API,
     "Has Features does not look at moves",
     MOVER,
     "        return state.modifiers.hasTag(tag, exact) || state.layered.hasTag(tag, exact)\n",
     "        return state.modifiers.hasTag(tag, exact)\n"),

    (API,
     "Has Features does not look at scheduled moves",
     MOVER,
     "                || scheduled.hasMoveWithTag(tag, exact);",
     "                ;"),

    (API,
     "Cancel Features leaves a scheduled move to run",
     MOVER,
     "        any |= scheduled.cancelMovesWithTag(tag, exact);\n",
     ""),

    (API,
     "a proxy cancels what the server will send back",
     MOVER,
     "        if (role == MovementRole.SIMULATED || tag == null || tag.isNone()) {",
     "        if (tag == null || tag.isNone()) {"),

    (API,
     "a listener leaving during a round is iterated over",
     MOVER,
     "        for (GameplayTagListener listener : List.copyOf(tagListeners)) {",
     "        for (GameplayTagListener listener : tagListeners) {"),

    (API,
     "an outside tag added twice is counted",
     MOVER,
     "        if (tag == null || tag.isNone() || externalTags.hasTagExact(tag)) {",
     "        if (tag == null || tag.isNone()) {"),

    (API,
     "an outside tag the simulation already gives is announced",
     MOVER,
     "        if (!dispatchedTags.hasTagExact(tag)) {\n            announceTag(tag, true, externalEvent(), true);",
     "        if (true) {\n            announceTag(tag, true, externalEvent(), true);"),

    (API,
     "the listener's first round announces everything the body already held",
     MOVER,
     "                env.tags.collect(state, dispatchedTags);\n",
     ""),

    (API,
     "a tag going is never announced",
     MOVER,
     "            if (!dispatchedTags.hasTagExact(tag) && !externalTags.hasTagExact(tag)) {",
     "            if (false) {"),

    (API,
     "the simulation announces a tag already held from outside",
     MOVER,
     "            if (!previous.contains(tag) && !externalTags.hasTagExact(tag)) {",
     "            if (!previous.contains(tag)) {"),

    (API,
     "a correction is not marked",
     MOVER,
     "        rolledBackSinceDispatch = true;",
     "        rolledBackSinceDispatch = rolledBackSinceDispatch;"),

    (API,
     "every round after a correction is marked",
     MOVER,
     "        boolean rolledBack = rolledBackSinceDispatch;\n        rolledBackSinceDispatch = false;",
     "        boolean rolledBack = rolledBackSinceDispatch;"),

    (API,
     "IsFalling is not the tag",
     CHARACTER,
     "        return hasGameplayTag(MoverTags.IS_FALLING, true);",
     "        return false;"),
]

# GameTest-only: (label, path, old, new). Each is one full runGameTestServer.
GAMETEST_MUTATIONS = [
    ("a script is never subscribed to its body's tags",
     SCRIPT + "ScriptComponent.java",
     "        listenForMoverTags();\n",
     ""),

    ("an entry on a parent does not hear its children",
     SCRIPT + "ScriptComponent.java",
     "event.tag().matches(wantedTag)",
     "event.tag().matchesExact(wantedTag)"),

    ("the event never says a tag came from outside",
     SCRIPT + "EsMoverTagNodes.java",
     "        ctx.setOutput(\"external\", event != null && event.external());",
     "        ctx.setOutput(\"external\", false);"),

    ("Mover Has Tag ignores Exact",
     SCRIPT + "EsMoverTagNodes.java",
     "                    && mover.hasGameplayTag(tag, Boolean.TRUE.equals(ctx.getInput(\"exact\", Boolean.class, false))));",
     "                    && mover.hasGameplayTag(tag, false));"),

    ("Cancel Features With Tag ignores Exact",
     SCRIPT + "EsMoverTagNodes.java",
     "                    && mover.cancelFeaturesWithTag(tag, Boolean.TRUE.equals(ctx.getInput(\"exact\", Boolean.class, false))));",
     "                    && mover.cancelFeaturesWithTag(tag, false));"),

    ("the animation graph's Has Tag ignores Exact",
     "src/main/java/com/lowdragmc/entitystudio/runtime/eventgraph/EsMovementNodes.java",
     "                    && view.hasGameplayTag(tag, Boolean.TRUE.equals(ctx.getInput(\"exact\", Boolean.class, false))));",
     "                    && view.hasGameplayTag(tag, false));"),

    ("an entry with no filter hears nothing",
     SCRIPT + "ScriptComponent.java",
     "wantedTag == null ? filter.isEmpty() : event.tag().matches(wantedTag)",
     "wantedTag == null ? false : event.tag().matches(wantedTag)"),

    ("a script switched off and on again never subscribes again",
     SCRIPT + "ScriptComponent.java",
     "        moverTagResolved = false;\n        retireRunner();",
     "        retireRunner();"),

    ("the subscription is memoised on nothing that moves when another mount arrives",
     SCRIPT + "ScriptComponent.java",
     "        if (moverTagResolved && host == moverTagHost && epoch == moverTagListenEpoch",
     "        if (moverTagResolved"),

    ("Has Features With Tag ignores Exact",
     SCRIPT + "EsMoverTagNodes.java",
     "                    && mover.hasFeaturesWithTag(tag, Boolean.TRUE.equals(ctx.getInput(\"exact\", Boolean.class, false))));",
     "                    && mover.hasFeaturesWithTag(tag, false));"),

    ("Queue Movement Modifier drops its tags pin",
     SCRIPT + "ModifierKinds.java",
     "                ((GameplayTagContainer) field.get(modifier)).set(GameplayTagContainer.parse(names));",
     "                ((GameplayTagContainer) field.get(modifier)).clear();"),

    ("a mover watching somebody else's body never takes its contact",
     "src/main/java/com/lowdragmc/entitystudio/runtime/movement/SimulatedBackend.java",
     "            observeContact(mover, entity);\n",
     ""),
]

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    else:
        _mod.main(only)
