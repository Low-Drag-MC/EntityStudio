"""Mutation check for the montage work (doc 24, P4).

Applies one deliberate defect at a time, runs the JUnit suites that claim to cover it, and
reports whether they noticed. A mutation that SURVIVES is a claim the tests do not actually make.

Run from the repository root:  python tools/mutate_montage.py

The component-level chain (the frame advancing the montages before the graph, the join merging
their notifies, the owner moving by their root motion, a script listening before its Begin Play)
is only reachable from GameTest, so it has its own table, run with:

    python tools/mutate_montage.py --gametest

Each GameTest entry is one full runGameTestServer (~1.5 min).

What only a real connection can judge — a copy that is not the authority — has its own table:

    python tools/mutate_montage.py --mp

Each entry there is one full runMpTest of `es_mp_montage` (~70 s).
"""
import pathlib
import subprocess
import sys

INSTANCE = "src/main/java/com/lowdragmc/entitystudio/core/montage/MontageInstance.java"
PLAYER = "src/main/java/com/lowdragmc/entitystudio/core/montage/MontagePlayer.java"
SLOT = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/nodes/SlotNode.java"
DOCUMENT = "src/main/java/com/lowdragmc/entitystudio/gui/editor/montage/MontageDocument.java"
CLIP = "src/main/java/com/lowdragmc/entitystudio/core/clip/Clip.java"

# (suites, label, path, old, new) — suites is one --tests pattern or a list of them
MUTATIONS = [
    (["*ClipNotifyWindowTest*", "*MontagePlayerTest*", "*AnimGraphInstanceTest*"],
     "playing backwards crosses no point notify",
     CLIP,
     "            if (start < prev && start >= cur) {\n                out.accept(notify, at, false);\n            }\n            return;\n        }\n        double end = base + notify.endTime();\n        if (start < prev && end >= cur) {\n",
     "            return;\n        }\n        double end = base + notify.endTime();\n        if (start < prev && end >= cur) {\n"),

    ("*MontagePlayerTest*",
     "the auto blend-out gate reads the forward link when playing backwards",
     INSTANCE,
     "                    int next = playingForward ? nextSections[sectionIndex] : prevSections[sectionIndex];\n",
     "                    int next = nextSections[sectionIndex];\n"),

    ("*MontagePlayerTest*",
     "a section boundary reached backwards follows the forward link",
     INSTANCE,
     "                    int recentNext = playingForward ? nextSections[current] : prevSections[current];\n",
     "                    int recentNext = nextSections[current];\n"),

    ("*MontagePlayerTest*",
     "stop forgets to latch interrupted",
     INSTANCE,
     "        if (!interrupted && interrupt) {\n            interrupted = true;\n        }\n",
     ""),

    ("*MontagePlayerTest*",
     "a second stop restarts the blend instead of only shortening it",
     INSTANCE,
     "        } else if (blendOut.time() < blend.blendTime()) {\n",
     "        } else if (true) {\n"),

    ("*MontagePlayerTest*",
     "the automatic blend-out never triggers",
     INSTANCE,
     "                        if (playTimeToEnd <= Math.max(trigger, KINDA_SMALL)) {\n",
     "                        if (false) {\n"),

    # re-anchored 2026-09-07: the instance no longer keeps its own window table; it asks the
    # player's BranchingPointSink (the one NotifyDispatcher) to end what it has open
    ("*MontagePlayerTest*",
     "terminate ends an open window as if it had been reached",
     INSTANCE,
     "            if (sink.isActive(this, event)) {\n                sink.end(this, event, false);\n            }\n",
     "            if (sink.isActive(this, event)) {\n                sink.end(this, event, true);\n            }\n"),

    ("*MontagePlayerTest*",
     "play does not stop the group first",
     PLAYER,
     "        if (stopAllInGroup) {\n            stopAllInGroup(montage.group(), montage.blendIn());\n        }\n",
     ""),

    ("*MontagePlayerTest*",
     "ended is delivered before blending-out",
     PLAYER,
     "        MontageListener[] targets = listeners.toArray(new MontageListener[0]);\n"
     "        Object[][] outs = blendingOut.toArray(new Object[0][]);\n",
     "        MontageListener[] targets = listeners.toArray(new MontageListener[0]);\n"
     "        Object[][] endsFirst = ended.toArray(new Object[0][]);\n"
     "        ended.clear();\n"
     "        for (Object[] event : endsFirst) {\n"
     "            for (MontageListener listener : targets) {\n"
     "                listener.onMontageEnded((Montage) event[0], (Integer) event[1], (Boolean) event[2]);\n"
     "            }\n"
     "        }\n"
     "        Object[][] outs = blendingOut.toArray(new Object[0][]);\n"),

    ("*MontagePlayerTest*",
     "segment-clip notifies ignore slot relevance",
     PLAYER,
     "            if (!isSlotRelevant(track.slot())) {\n                continue;\n            }\n",
     ""),

    ("*MontagePlayerTest*",
     "branching points are queued as well as fired",
     PLAYER,
     "        if (instance != null && !event.isBranchingPoint()) {\n",
     "        if (instance != null) {\n"),

    # re-anchored 2026-09-05: the gate moved out of the player into MontageRootMotion
    ("*MontagePlayerTest*",
     "root motion is taken from clips that do not offer it",
     "src/main/java/com/lowdragmc/entitystudio/core/montage/MontageRootMotion.java",
     "            if (clip == null || !clip.enableRootMotion() || clip.rootMotion() == null) {\n",
     "            if (clip == null || clip.rootMotion() == null) {\n"),

    ("*SlotNodeTest*",
     "the slot keeps updating its source while the montages own the pose",
     SLOT,
     "        if (relevant(s.sourceWeight)) {\n            source.update(instance, weight * s.sourceWeight, dt);\n        }\n",
     "        source.update(instance, weight * Math.max(s.sourceWeight, 1e-3f), dt);\n"),

    ("*SlotNodeTest*",
     "the slot puts root travel back into the pose of a clip that offered it",
     SLOT,
     "        if (motion != null && !taken) {\n",
     "        if (motion != null) {\n"),

    ("*SlotNodeTest*",
     "the join never merges the montages' queue",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/AnimGraphInstance.java",
     # re-anchored 2026-09-05: only the root instance drains the queue now (syncHost == null)
     "        if (syncHost == null && montages != null && !montages.notifyQueue().isEmpty()) {\n"
     "            notifyQueue.addAll(montages.notifyQueue());\n"
     "            montages.notifyQueue().reset();\n"
     "        }\n",
     ""),

    ("*MontageTest*",
     "the last frame belongs to no section",
     "src/main/java/com/lowdragmc/entitystudio/core/montage/Montage.java",
     "        if (position >= length) {\n            return start <= position && end >= position;\n        }\n",
     ""),

    ("*MontagePoseTest*",
     "the server pose ignores the montage's weight",
     "src/main/java/com/lowdragmc/entitystudio/core/montage/MontagePose.java",
     "            out.blendWith(sample, w / (accumulated + w));\n",
     "            out.blendWith(sample, 1f);\n"),

    ("*MontagePoseTest*",
     "the server pose puts the travel back on a clip the owner is moved by",
     "src/main/java/com/lowdragmc/entitystudio/core/montage/MontagePose.java",
     "            if (motion != null && !taken) {\n",
     "            if (motion != null) {\n"),

    ("*MoveSolverTest*",
     "an override deletes the mode's vertical velocity as well",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveSolver.java",
     "            float keepY = mix.keepsVerticalVelocity() ? proposed.velocity.y : layered.velocity.y;\n",
     "            float keepY = layered.velocity.y;\n"),

    ("*MoveSolverTest*",
     "a finished move zeroes the fall speed it had been leaving alone",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/layered/LayeredMoveGroup.java",
     "                float keepY = residualKeepsVertical ? out.velocity.y : residual.y;\n",
     "                float keepY = residual.y;\n"),

    ("*MontageSegmentTest*",
     "a backwards segment plays from its start",
     "src/main/java/com/lowdragmc/entitystudio/core/montage/MontageSegment.java",
     "        return rate > 0f ? animStart + delta * rate : animEnd + delta * rate;\n",
     "        return animStart + delta * rate;\n"),

    ("*AlphaBlendTest*",
     "update swallows the overshoot",
     "src/main/java/com/lowdragmc/entitystudio/core/montage/AlphaBlend.java",
     "                float overshoot = deltaSeconds - blendTimeRemaining;\n"
     "                blendTimeRemaining = 0f;\n"
     "                setAlpha(1f);\n"
     "                return overshoot;\n",
     "                blendTimeRemaining = 0f;\n"
     "                setAlpha(1f);\n"
     "                return 0f;\n"),

    ("*MontageDocumentTest*",
     "a block dragged left of the first cannot get in front of it",
     DOCUMENT,
     "        segment.startPos = startPos;\n        collapse(slot);\n",
     "        segment.startPos = Math.max(0f, startPos);\n        collapse(slot);\n"),

    ("*MontageDocumentTest*",
     "renaming a section breaks the links to it",
     DOCUMENT,
     "        for (Section other : sections) {\n"
     "            if (other.next.equals(old)) {\n"
     "                other.next = name;\n"
     "            }\n"
     "        }\n",
     ""),

    ("*MontageCodecTest*",
     "the codec drops the blend-out trigger time",
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/MontageCodec.java",
     "        if (montage.blendOutTriggerTime() != Montage.BLEND_OUT_TRIGGER_DEFAULT) {\n"
     "            tag.putFloat(\"blendOutTriggerTime\", montage.blendOutTriggerTime());\n"
     "        }\n",
     ""),

    # re-anchored 2026-09-07: the lanes became NotifyList's tracks, and Persona's "Remove Notify
    # Track" may take the notifies with it when asked — the refusal is only for the plain call
    ("*ClipDocumentTest*",
     "a notify track in use can be removed without being asked to take its notifies",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/clip/NotifyList.java",
     "        if (occupied && !withNotifies) {\n            return false;\n        }\n",
     ""),
]


# GameTest-only: (label, path, old, new). Each entry is one full runGameTestServer.
GAMETEST_MUTATIONS = [
    ("the server never poses a montage",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     "        advanceMontagesAlone(montageStep(deltaSeconds));\n        evaluateServerPose();\n",
     "        advanceMontagesAlone(montageStep(deltaSeconds));\n"),

    ("the server keeps posing a montage that is over",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     "        if (montages.instances().isEmpty()) {\n            serverPoseValid = false;\n            return;\n        }\n",
     "        if (montages.instances().isEmpty()) {\n            return;\n        }\n"),

    ("the script subscribes to the montages only after Begin Play",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        EsScriptRunner active = runner();\n"
     "        listenForMontages();\n"
     "        if (active != null) {\n"
     "            followTreeChanges(active);\n"
     "        }\n"
     "        beginIfDue();\n",
     "        EsScriptRunner active = runner();\n"
     "        if (active != null) {\n"
     "            followTreeChanges(active);\n"
     "        }\n"
     "        beginIfDue();\n"
     "        listenForMontages();\n"),

    # ⚠️ The tick, not the frame. A GameTest entity is a SERVER entity, so its montages advance on
    # updateTick (doc 24 §4.5) and removing the frame's advance would be invisible here — the old
    # entry aimed at the frame and, after that split, could not have been killed by anything in
    # this table. The frame half is covered by the editor's preview, which is a uitest.
    ("the tick never advances the montages",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     "        montages.advance(deltaSeconds);\n",
     ""),

    # not a montage defect, but it is the montage suite that found it: a call that arrives before
    # the tree is built used to be dropped, and the multi-process run lost one about one time in three
    ("a call that arrives before the tree is dropped instead of held",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/ESRpc.java",
     "            if (attemptsLeft > 1 && ESEntityRuntime.of(entity) == null) {\n"
     "                hold(entity, message, null);\n"
     "            }\n"
     "            return;\n"
     "        }\n"
     "        if (target.definition.kind() == RpcKind.SERVER) {\n",
     "            return;\n"
     "        }\n"
     "        if (target.definition.kind() == RpcKind.SERVER) {\n"),

    ("a montage's root motion never reaches the owner",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     "                for (int i = 0; i < 4; i++) {\n"
     "                    rootMotionDelta[i] += montageRootMotion[i];\n"
     "                }\n"
     "                any = true;\n",
     ""),

    # ---- script targets and variables (doc 24 §12) ----
    ("a target wired to nothing falls back to the owner",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptTargets.java",
     "        return arrived;\n"
     "    }\n"
     "\n"
     "    /** Whether the node's target pin has a wire into it.",
     "        return arrived == null ? (context == null ? null : context.owner()) : arrived;\n"
     "    }\n"
     "\n"
     "    /** Whether the node's target pin has a wire into it."),

    ("a wired target is never noticed",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptTargets.java",
     "        return port != null && !port.getConnectedWires().isEmpty();\n",
     "        return false;\n"),

    ("a switched-off script still hears input",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        if (active == null || input.isEmpty() || !isActive()) {\n",
     "        if (active == null || input.isEmpty()) {\n"),

    ("a switched-off script still answers rpc",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        if (active == null || !isActive()) {\n"
     "            return;   // a switched-off script's entries are as silent as the rest of it\n"
     "        }\n",
     "        if (active == null) {\n"
     "            return;\n"
     "        }\n"),

    # re-anchored 2026-09-06 when the runner was told to keep entry publications for a pending resume (doc 24 §14.4)
    ("the instance values are never applied to a rebuilt runner",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "                applyOverrides(runner);\n"
     "                if (!pendingVariables.isEmpty()) {\n",
     "                if (!pendingVariables.isEmpty()) {\n"),

    # the regression a review round shipped on 2026-09-05: a montage that ended on its own left its
    # root-motion move to expire on the ASSET's length, playing the unplayed sections' travel into the body
    ("a montage that ran its length leaves its root-motion move to expire on the asset's length",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     # re-anchored 2026-09-06: the end now asks the request stream first, so the mover lookup is the anchor
     "            var mover = hostMover();\n"
     "            boolean byRequest = carriedByRequest;\n",
     "            var mover = interrupted ? hostMover() : null;\n"
     "            boolean byRequest = carriedByRequest;\n"),

    # re-anchored 2026-09-05 when the variable kinds became a registry (doc 24 §12.9)
    ("a reference variable does not follow the prefab's uuid remap",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "                entry.setValue(ScriptVariableKinds.wrap(kind, kind.remap(stored, oldToNew), null));\n",
     ""),

    ("only one script component fits on an object",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/ESCommonComponents.java",
     "                        com.lowdragmc.entitystudio.runtime.script.ScriptComponent::new)\n"
     "                .category(ESComponentType.CONTROL)\n"
     "                .allowMultiple());\n",
     "                        com.lowdragmc.entitystudio.runtime.script.ScriptComponent::new)\n"
     "                .category(ESComponentType.CONTROL));\n"),

    # ---- the review round (doc 24 §12.5): targets everywhere, external intent, variables ----
    ("what another object asked of a body is never taken",
     "src/main/java/com/lowdragmc/entitystudio/runtime/control/PlayerInputComponent.java",
     "        boolean external = externalCache.touched();\n",
     "        boolean external = false;\n"),

    ("a write from outside a host's own handlers goes to the frame cache anyway",
     "src/main/java/com/lowdragmc/entitystudio/runtime/input/EsInputNodes.java",
     "        return new Aim(host, host == running);\n",
     "        return new Aim(host, true);\n"),

    ("a switched-off script still claims the body",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        return isActive() && runner() != null && !input.isEmpty();\n",
     "        return runner() != null && !input.isEmpty();\n"),

    ("a restore from NBT leaves the runner's old values in place",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        List<VariableDeclarationModelBase> exposed = exposedVariables(runner);\n"
     "        for (VariableDeclarationModelBase declaration : exposed) {\n"
     "            runner.clearVariable(declaration.getName());\n"
     "        }\n",
     "        List<VariableDeclarationModelBase> exposed = exposedVariables(runner);\n"),

    ("clearing a value writes null instead of forgetting it",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "            active.clearVariable(name);   // absent, so the graph reads the declaration's default\n",
     "            active.setVariable(name, null);\n"),

    ("a private variable can be set from outside",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "            if (declaration.getScope() == VariableScope.EXPOSED) {\n",
     "            if (declaration.getScope() != null) {\n"),

    ("a reference is not re-resolved when the tree changes shape",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        resolvedStructureEpoch = root.structureEpoch();\n"
     "        for (Map.Entry<String, CompoundTag> entry : variableOverrides.entrySet()) {\n",
     "        resolvedStructureEpoch = root.structureEpoch();\n"
     "        for (Map.Entry<String, CompoundTag> entry : java.util.Map.<String, CompoundTag>of().entrySet()) {\n"),

    # re-anchored 2026-09-05: the saved shape is {kind, value} and a component off any tree — no
    # declaration to check against — is taken on the kind's word
    ("a saved reference reads as its uuid, not as null, when unresolved",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptVariableKinds.java",
     "        return kind.load(saved.get(VALUE_KEY), declaration);\n",
     "        return declaration == null ? null : kind.load(saved.get(VALUE_KEY), declaration);\n"),

    ("Get Script Variable ignores what was written and reads the declaration",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        return active.hasVariable(name) ? active.variable(name) : declaredDefault(declaration);\n",
     "        return declaredDefault(declaration);\n"),

    ("Set Component Enabled switches nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptNodes.java",
     "            if (component != null) {\n"
     "                component.setEnabled(ctx.getInput(\"enabled\", Boolean.class, true));\n"
     "            }\n",
     ""),

    ("an unwired montage target looks only at the owner's own components",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsMontageNodes.java",
     "        AnimationBlueprintComponent component = object.getComponentInChildren(AnimationBlueprintComponent.class);\n",
     "        AnimationBlueprintComponent component = object.getComponent(AnimationBlueprintComponent.class);\n"),

    ("the cast to the chosen script is skipped",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptNodes.java",
     "        boolean casts = scriptRef.isEmpty() || scriptRef.equals(script.scriptRef());\n",
     "        boolean casts = true;\n"),

    ("an interrupted blend-out calls back On Blend Out",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     # re-anchored 2026-09-05: resumePlay is told which player it heard from
     "                resumePlay(player, instance.instanceId(), interrupted ? \"onInterrupted\" : \"onBlendOut\", \"\", false);\n",
     "                resumePlay(player, instance.instanceId(), \"onBlendOut\", \"\", false);\n"),

    ("Starting Section is ignored",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsMontageNodes.java",
     # re-anchored 2026-09-06: the play now starts AT the section instead of playing then jumping
     "                if (sectionNamed && sectionIndex >= 0) {\n",
     "                if (false) {\n"),

    ("Stop All Montages off still stops the group",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsMontageNodes.java",
     # re-anchored 2026-09-06: the play call is on one line now
     "                id = player.play(montage, ref, rate == null ? 1f : rate, from, stopAll == null || stopAll, key);\n",
     "                id = player.play(montage, ref, rate == null ? 1f : rate, from, true, key);\n"),

    # ---- the montage move riding the request stream (MontageMoveIntentBlock, 2026-09-06) ----
    ("a montage request in the input queues nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java",
     "        if (request.isStart()) {\n",
     "        if (false) {\n"),

    ("a cancel request is ignored",
     "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java",
     "        boolean changed = state.layered.cancel(MontageRootMotionMove.TYPE);\n",
     "        boolean changed = false;\n"),

    ("a predicted montage on the authority still queues its own move",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     "            if (predicted(instance) && mover.isSteeredByRequests()) {\n",
     "            if (false) {\n"),

    ("a script listens to the whole tree's first blueprint, not its owner's",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     # re-anchored 2026-09-05: the lookup only happens when an entry wants to hear
     "        MontagePlayer player = montageEntries.isEmpty() ? null : EsMontageNodes.playerOn(owner);\n",
     "        MontagePlayer player = montageEntries.isEmpty() ? null : EsMontageNodes.playerOn(owner == null ? null : owner.root());\n"),

    # ---- the object and component kit, the variable kinds (doc 24 §12.9) ----
    # ⚠️ the replacement has to be text the source does not already contain — "return
    # root.findByName(path);" is in there at a deeper indent, and a substring match on it made both
    # the sweep and verify_no_mutations see the mutation as already applied
    ("Get ESObject takes a path's last name and walks a bare one",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptNodes.java",
     "        if (path.indexOf('/') < 0) {\n            return root.findByName(path);\n        }\n",
     "        if (path.indexOf('/') >= 0) {\n            return root.findByName(path.substring(path.lastIndexOf('/') + 1));\n        }\n"),

    ("Get ESComponent ignores its index",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptNodes.java",
     "            ESComponent found = at >= 0 && at < candidates.size() ? candidates.get(at) : null;\n",
     "            ESComponent found = candidates.isEmpty() ? null : candidates.get(0);\n"),

    ("Is ESComponent Enabled ignores the switch",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptNodes.java",
     "            ctx.setOutput(\"enabled\", component != null && component.isEnabled());\n",
     "            ctx.setOutput(\"enabled\", component != null);\n"),

    ("a component reference resolves to the first of its type, whatever its index",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/ESComponentRef.java",
     "                if (seen == index) {\n                    return candidate;\n                }\n                seen++;\n",
     "                return candidate;\n"),

    ("an asset variable is saved as a plain constant, not as an asset",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptVariableKinds.java",
     "            return EsAssetTypeHandles.kindOf(declaration.getDataTypeHandle()) != null;\n",
     "            return false;\n"),
]


# Mutations only the MULTI-PROCESS suite can judge: they are about what a copy of an entity does on
# a machine that is not the authority, which neither JUnit nor a GameTest has. One full runMpTest of
# the montage scenario each (~70 s), so this table is deliberately short.
#
#     python tools/mutate_montage.py --mp
MP_MUTATIONS = [
    # ⚠️ This one is a fix's own regression test. Minecraft never draws the local player in first
    # person, so the owning client's prefab gets no frame at all; without the tick fallback its
    # predicted montage freezes — which every single-process suite reports as green.
    ("a copy nothing draws never advances its montages",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     # re-anchored 2026-09-05: the tick fallback also stands down when a frame already advanced them
     "            if (montages.instances().isEmpty() || drawnRecently() || frameAdvancedMontages) {\n",
     "            if (true) {\n"),

    ("the record's prediction key is ignored, so a predicted play is played again",
     "src/main/java/com/lowdragmc/entitystudio/core/montage/MontageReplication.java",
     "        MontageInstance predicted = player.instanceByPredictionKey(record.predictionKey());\n",
     "        MontageInstance predicted = null;\n"),
]


def launcher():
    # ⚠️ by ABSOLUTE PATH: this machine sets NoDefaultCurrentDirectoryInExePath=1, so
    # `cmd /c gradlew.bat` does not look in the working directory and the RUN fails, which
    # reads as "every mutation was killed" — the baseline check in main() is the other guard
    bat = pathlib.Path("gradlew.bat")
    return ["cmd", "/c", str(bat.resolve())] if bat.exists() else ["bash", "gradlew"]


def compile_failed(text):
    return any("Compilation failed" in line or ("error:" in line and ".java" in line)
               for line in text.splitlines())


def run_gametests():
    proc = subprocess.run(launcher() + ["runGameTestServer", "--console=plain", "-q"],
                          capture_output=True, text=True, timeout=1800)
    text = proc.stdout + proc.stderr
    if compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    if proc.returncode == 0 and "required tests passed" in text:
        return None
    fails = [line.strip() for line in text.splitlines() if "required tests failed" in line or "FAILED" in line]
    return fails[:5] or ["(build failed for another reason — read the output)"]


def run_mp():
    # ⚠️ No -q. The verdict line ("LDLib2 MP test: n/n scenarios passed") is written through
    # Gradle's own lifecycle logger, which -q silences — and a runner that cannot see the verdict
    # reads every run as a failure, which reads as "every mutation was killed".
    # headless, as every MP run is: two real client windows are not something a sweep should open
    proc = subprocess.run(launcher() + ["runMpTest", "-PldMpTest=es_mp_montage", "-PldTestHeadless", "--console=plain"],
                          capture_output=True, text=True, timeout=1800)
    text = proc.stdout + proc.stderr
    if compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    if proc.returncode == 0 and "scenarios passed" in text and "0/1" not in text:
        return None
    fails = [line.strip() for line in text.splitlines()
             if "scenarios passed" in line or "FAILED scenario" in line or "-> FAIL" in line]
    return fails[:5] or ["(build failed for another reason — read the output)"]


def run_tests(suites):
    command = launcher()
    patterns = suites if isinstance(suites, list) else [suites]
    args = ["test"]
    for pattern in patterns:
        args += ["--tests", pattern]
    proc = subprocess.run(command + args + ["--console=plain", "-q"], capture_output=True, text=True, timeout=900)
    if proc.returncode == 0:
        return None
    lines = (proc.stdout + proc.stderr).splitlines()
    if compile_failed(proc.stdout + proc.stderr):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    fails = [line.strip() for line in lines if "FAILED" in line and ">" in line]
    # "1 test completed, 1 failed" for a suite of one, "N tests completed" otherwise
    counts = [line.strip() for line in lines if "test" in line and "completed" in line]
    return fails or counts or ["(build failed for another reason — read the output)"]


def sweep(table, run, label_of):
    survived = []
    for entry in table:
        label, path, old, new = label_of(entry)
        target = pathlib.Path(path)
        original = target.read_text(encoding="utf-8")
        if old not in original:
            print(f"SKIPPED    {label}  <- mutation no longer applies, update this script")
            continue
        target.write_text(original.replace(old, new, 1), encoding="utf-8")
        try:
            fails = run(entry)
        finally:
            target.write_text(original, encoding="utf-8")
        if fails is None:
            print(f"SURVIVED   {label}")
            survived.append(label)
        elif fails[0].startswith("(COMPILE FAILED"):
            print(f"INVALID    {label}  <- did not compile; fix the mutation")
            survived.append(label + " (invalid)")
        else:
            print(f"killed     {label}  ({len(fails)} failing)")
            for line in fails[:3]:
                print(f"             {line}")
    print()
    print("survivors:", len(survived))
    for label in survived:
        print("  -", label)


def argv_value(flag):
    """The argument that follows ``flag``, or None when the flag is absent — or is last, with
    nothing after it to read (``--only`` at the end of the line used to raise IndexError)."""
    if flag not in sys.argv:
        return None
    value = sys.argv.index(flag) + 1
    return sys.argv[value] if value < len(sys.argv) else None


def select(table, only, label_index):
    """--only a,b,c: the entries whose label — at ``label_index``, since the tables differ in
    whether a suite is named first — contains one of the comma-separated pieces. None takes all."""
    if only is None:
        return list(table)
    pieces = only.split(",")
    return [entry for entry in table if any(p in entry[label_index] for p in pieces)]


def main_gametest(only=None):
    # a change that added a few entries reruns those, not the whole table at a full GameTest run each
    table = select(GAMETEST_MUTATIONS, only, 0)
    if not table:
        print("no GameTest mutation label contains", repr(only))
        return
    fails = run_gametests()
    if fails:
        print("ABORTED: GameTest does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    sweep(table, lambda entry: run_gametests(), lambda entry: entry)


def main_mp(only=None):
    table = select(MP_MUTATIONS, only, 0)
    if not table:
        print("no MP mutation label contains", repr(only))
        return
    fails = run_mp()
    if fails:
        print("ABORTED: the multi-process scenario does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    sweep(table, lambda entry: run_mp(), lambda entry: entry)


def main(only=None):
    # --only a,b,c reruns just the ones a change just added
    table = select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table for p in (suites if isinstance(suites, list) else [suites])})
    fails = run_tests(every)
    if fails:
        print("ABORTED: the suites do not pass unmutated, so nothing below would mean anything:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    sweep(table, lambda entry: run_tests(entry[0]), lambda entry: entry[1:])


if __name__ == "__main__":
    only = argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    elif "--mp" in sys.argv:
        main_mp(only)
    else:
        main(only)
