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

What only a real client can judge — the editor row a per-bone table is picked in, and the two combo
idioms of the sword example, which live in a script graph and an asset rather than in code — has its
own table too, whose entries each name the scenario that judges them:

    python tools/mutate_montage.py --uitest

The runner itself — the launcher, the compile-failure guard, the JUnit and GameTest runs, the
sweep, and the ``--only`` parsing — is borrowed from tools/mutate_notify.py the way
tools/mutate_script.py and tools/mutate_rpc.py borrow it. This file keeps only its three tables
and the one runner that is its own, ``run_mp``. There used to be a copy here, and it had drifted.
"""
import importlib.util
import os
import pathlib
import subprocess
import sys

_notify = importlib.util.spec_from_file_location("_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

INSTANCE = "src/main/java/com/lowdragmc/entitystudio/core/montage/MontageInstance.java"
PLAYER = "src/main/java/com/lowdragmc/entitystudio/core/montage/MontagePlayer.java"
SLOT = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/nodes/SlotNode.java"
DOCUMENT = "src/main/java/com/lowdragmc/entitystudio/gui/editor/montage/MontageDocument.java"
CLIP = "src/main/java/com/lowdragmc/entitystudio/core/clip/Clip.java"
BONE_BLEND = "src/main/java/com/lowdragmc/entitystudio/core/montage/MontageBoneBlend.java"
EVAL_STATE = "src/main/java/com/lowdragmc/entitystudio/core/montage/MontageEvalState.java"
SWORD_INPUT = "src/main/java/com/lowdragmc/entitystudio/gui/editor/example/SwordInputExample.java"
SWORD_EXAMPLE = "src/main/java/com/lowdragmc/entitystudio/gui/editor/example/SwordCharacterExample.java"
PANEL = "src/main/java/com/lowdragmc/entitystudio/gui/editor/montage/MontageBasicSettingsPanel.java"
MONTAGE_EDITOR = "es_montage_editor"
SWORD = "es_sword"
PREDICTION = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/ServerPrediction.java"
MONTAGE = "src/main/java/com/lowdragmc/entitystudio/core/montage/Montage.java"
POSE = "src/main/java/com/lowdragmc/entitystudio/core/montage/MontagePose.java"
TRAVEL = "src/main/java/com/lowdragmc/entitystudio/core/movement/layered/MontageRootMotionMove.java"
CLAIMS = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MontageClaims.java"
BLOCK = "src/main/java/com/lowdragmc/entitystudio/core/movement/MontageMoveIntentBlock.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
ABP = "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java"

# (suites, label, path, old, new) — suites is one --tests pattern or a list of them
MUTATIONS = [
    # ---- the simulation owning the montage's clock (Mover's AnimRootMotionLayeredMove_SimDriven) ----
    # ⚠️⚠️⚠️ The four mutations that used to live here all poked at the move ASKING THE MESH whether
    # its montage was still playing — Unreal's game-thread variant, transcribed. That question is
    # gone, because it was the reported bug: a client advances its montages on the frame and a
    # server on the tick, so the two ends ended their travel a fraction of a tick apart and the
    # server corrected the owner for it. The mutations below are the replacement, and they poke at
    # the thing that decides the travel now: the move's own replicated clock.
    ("*MontageRootMotionMoveTest*",
     "the travel's reach is the whole asset rather than the section it was anchored in",
     TRAVEL,
     "    private float clampToSection(float position) {\n        return Math.clamp(position, sectionStart, sectionEnd);\n",
     "    private float clampToSection(float position) {\n        return position;\n"),

    ("*MontageRootMotionMoveTest*",
     "the elapsed time a replay restores is not the one the travel reads",
     TRAVEL,
     "        float from = clampToSection(startPosition + elapsed * playRate);\n",
     "        float from = clampToSection(startPosition);\n"),

    ("*MontageRootMotionMoveTest*",
     "a restored snapshot forgets how far through the montage it was",
     TRAVEL,
     "        startPosition = in.f32();\n",
     "        startPosition = in.f32();\n        elapsed = 0f;\n"),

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

    # re-anchored 2026-09-18: being cut now also closes the montage's open windows, so the latch
    # shares its branch with closeOpenWindows().
    ("*MontagePlayerTest*",
     "stop forgets to latch interrupted",
     INSTANCE,
     "            interrupted = true;\n",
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
     "                listener.onMontageEnded((Montage) event[0], (String) event[1], (Integer) event[2], (Boolean) event[3]);\n"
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
     POSE,
     "            out.blendWith(sample, w / (accumulated + w));\n",
     "            out.blendWith(sample, 1f);\n"),

    # ---- doc 24 §4.15: a montage's blend, per bone — UBlendProfile::CalculateBoneWeight and the
    # per-bone half of SlotEvaluatePoseWithBlendProfiles
    (["*MontageBoneBlendTest*", "*MontageBlendProfileSlotTest*"],
     "a weight factor does not scale the weight",
     BONE_BLEND,
     "            float scaled = weight * boneFactor;\n",
     "            float scaled = weight;\n"),

    ("*MontageBoneBlendTest*",
     "a per-bone weight is allowed to reach zero",
     BONE_BLEND,
     "        return Math.max(MIN_WEIGHT, Math.min(1f, result));\n",
     "        return Math.min(1f, result);\n"),

    # ⚠️ *MontageBoneBlendTest* alone: every slot-level fixture is LINEAR over [0, 1], where the
    # eased weight and the linear alpha are the same number, so that suite is blind to this one.
    ("*MontageBoneBlendTest*",
     "a time factor divides the eased weight rather than the linear alpha",
     BONE_BLEND,
     "        float alpha = factor > MIN_WEIGHT ? clamp01(linearAlpha / factor) : 1f;\n",
     "        float alpha = factor > MIN_WEIGHT ? clamp01(weight / factor) : 1f;\n"),

    # ---- what the worker sees of the blend: forget any of it and a per-bone blend goes quietly wrong
    ("*MontageBlendProfileSlotTest*",
     "the snapshot forgets which easing the blend uses",
     EVAL_STATE,
     "        this.blendOption = blend.option();\n",
     ""),

    ("*MontageBlendProfileSlotTest*",
     "the snapshot forgets the alpha the blend turned around from",
     EVAL_STATE,
     "        this.blendStartAlpha = instance.blendStartAlpha();\n",
     "        this.blendStartAlpha = 0f;\n"),

    ("*MontageBlendProfileSlotTest*",
     "a blend that reverses never notes where it turned around",
     INSTANCE,
     "            blendStartAlpha = blend.alpha();\n            blend.initializeBlend(blendOut);\n",
     "            blend.initializeBlend(blendOut);\n"),

    ("*MontageBlendProfileSlotTest*",
     "a montage pushed out of its group blends out under no profile at all",
     INSTANCE,
     "            activeBlendProfile = blendOut.blendProfile();\n",
     ""),

    ("*MontagePlayerTest*",
     "the offset is put on the marker alone, so a window on a boundary opens twice",
     INSTANCE,
     "        return currentTrackPos > montage.triggerTimeOf(notifyIndex)\n"
     "                && currentTrackPos <= montage.endTriggerTimeOf(notifyIndex);\n",
     "        NotifyEvent event = montage.notify(notifyIndex);\n"
     "        return currentTrackPos > event.time() && currentTrackPos <= event.endTime();\n"),

    ("*MontageBoneBlendTest*",
     "a time factor forgets the alpha the blend turned around from",
     BONE_BLEND,
     "        float begin = factor > MIN_WEIGHT ? clamp01(startAlpha / factor) : 1f;\n",
     "        float begin = 0f;\n"),

    ("*MontageBoneBlendTest*",
     "a time factor above one makes the bone late instead of leaving it alone",
     BONE_BLEND,
     "        if (boneFactor >= 1f - MIN_WEIGHT) {\n            return weight;\n        }\n",
     ""),

    # ⚠️ *MontageBoneBlendTest* alone, and that is the whole point: a mask's per-bone number is never
    # read on this path (boneWeight answers with the montage's own weight for any mode that is not a
    # factor), so applying one and refusing one produce the same pose. Only the resolution can tell.
    # What the refusal is worth to an author is asserted in es_montage_editor's picker instead.
    ("*MontageBoneBlendTest*",
     "a blend mask is applied to a montage's blend",
     BONE_BLEND,
     "            if (profile.mode().isMask()) {\n",
     "            if (false) {\n"),

    (["*MontageBoneBlendTest*", "*MontagePoseTest*", "*MontageBlendProfileSlotTest*"],
     "the pose underneath keeps nothing where the montages weigh little",
     BONE_BLEND,
     "            accumulated[joint] = sourceKept ? Math.max(0f, 1f - totals[joint]) : 0f;\n",
     "            accumulated[joint] = 0f;\n"),

    (["*MontageBoneBlendTest*", "*MontageBlendProfileSlotTest*"],
     "a montage with no profile is left out of the table it is normalised against",
     BONE_BLEND,
     "        if (profile == null) {\n            java.util.Arrays.fill(out, weight);\n            return;\n        }\n",
     "        if (profile == null) {\n            java.util.Arrays.fill(out, 0f);\n            return;\n        }\n"),

    (["*MontagePoseTest*", "*MontageBlendProfileSlotTest*"],
     "the profile a blend runs under is never picked up from the asset",
     INSTANCE,
     "        activeBlendProfile = blendIn.blendProfile();\n",
     "        activeBlendProfile = \"\";\n"),

    ("*MontageBlendProfileSlotTest*",
     "the profile is kept after the blend it belongs to is over",
     INSTANCE,
     "        if (blend.blendTimeRemaining() < KINDA_SMALL) {\n            activeBlendProfile = \"\";\n        }\n",
     ""),

    ("*MontageBlendProfileSlotTest*",
     "the slot never takes the per-bone path",
     SLOT,
     "        if (anyBlendProfile(instance, s, montages)) {\n",
     "        if (false) {\n"),

    ("*MontagePoseTest*",
     "the server's pose never takes the per-bone path",
     POSE,
     "        if (perBone) {\n",
     "        if (false) {\n"),

    # ---- doc 24 §4.16: a branching point sitting exactly on a section boundary fires just before it
    ("*MontagePlayerTest*",
     "a window closing on a section boundary fires after the boundary was consumed",
     MONTAGE,
     "            if (Math.abs(section.time() - time) <= NOTIFY_TRIGGER_OFFSET) {\n"
     "                return -NOTIFY_TRIGGER_OFFSET;\n            }\n",
     ""),

    # ⚠️ Unreal's own first rule, which an earlier round of this had backwards: a notify at 0 is moved
    # AFTER it (+1e-4), because a sub-stepper that starts at 0 and looks in (from, to] can never
    # report the instant 0 itself — and one at the montage's end is moved before it, for the mirror
    # reason (AnimSequenceBase.cpp:813-824).
    ("*MontagePlayerTest*",
     "a branching point at the very start of a montage can never be reached",
     MONTAGE,
     "        if (time <= 0f) {\n            return NOTIFY_TRIGGER_OFFSET;\n        }\n",
     ""),

    ("*MontagePoseTest*",
     "the server pose puts the travel back on a clip the owner is moved by",
     "src/main/java/com/lowdragmc/entitystudio/core/montage/MontagePose.java",
     "            if (motion != null && !taken) {\n",
     "            if (motion != null) {\n"),

    ("*MoveSolverTest*",
     "an override deletes the mode's vertical velocity as well",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/MovementMixer.java",
     "            if (mix.keepsVerticalVelocity()) {",
     "            if (false) {"),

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

    # ---- the montage's own curves (UAnimMontage's RawCurveData, doc 24 §4.14) -------------------
    ("*SlotNodeTest*",
     "a montage curve adds to the clip's of the same name instead of replacing it",
     SLOT,
     "                        if (montage.curve(clip.curve(c).name()) != null) {\n"
     "                            continue;   // the montage overrides this one — Combine, not accumulate\n"
     "                        }\n",
     ""),

    ("*SlotNodeTest*",
     "the montage's own curves are sampled at zero rather than at its position",
     SLOT,
     "            bound.cursors[c] = montage.curve(c).sample(at, bound.cursors[c], s.curveSample);\n",
     "            bound.cursors[c] = montage.curve(c).sample(0f, bound.cursors[c], s.curveSample);\n"),

    ("*SlotNodeTest*",
     "the montage's own curves go silent in a gap between segments",
     SLOT,
     "            contributeMontageCurves(instance, s, montage, state.position(), share);\n",
     "            if (segmentIndex >= 0) {\n"
     "                contributeMontageCurves(instance, s, montage, state.position(), share);\n"
     "            }\n"),

    ("*SlotNodeTest*",
     "the montage's own curves ignore the montage's weight",
     SLOT,
     "            instance.accumulateCurve(bound.slots[c], share * s.curveSample[0]);\n",
     "            instance.accumulateCurve(bound.slots[c], s.curveSample[0]);\n"),

    ("*MontageDocumentTest*",
     "the document's curves never reach the asset",
     DOCUMENT,
     "                buildCurves().toArray(new com.lowdragmc.entitystudio.core.clip.ClipCurve[0]), tags);\n",
     "                new com.lowdragmc.entitystudio.core.clip.ClipCurve[0], tags);\n"),

    ("*MontageCodecTest*",
     "a montage's tags never reach the file",
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/MontageCodec.java",
     "        if (!montage.tags().isEmpty()) {\n",
     "        if (false) {\n"),

    ("*MontageCodecTest*",
     "a montage's curves are written but never read back",
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/MontageCodec.java",
     "            curves[i] = ClipCodec.readCurve(curvesTag.getCompound(i));\n",
     "            curves[i] = ClipCodec.readCurve(new CompoundTag());\n"),

    # ---- a notify at the position a play/scrub/lap begins at (doc 24 §4.14b)
    ("*MontageZeroNotifyTest*",
     "the first window after a placement starts at the playhead, so a notify on it is missed",
     INSTANCE,
     "        positionPlaced = false;\n"
     "        // outwards, in the direction the step came from — a backwards play crosses its start from\n"
     "        // above; the collectors take a bound outside the montage (AnimationComponent does the same)\n"
     "        return playingForward ? previousSubStepPosition - KINDA_SMALL\n"
     "                : previousSubStepPosition + KINDA_SMALL;\n",
     "        positionPlaced = false;\n"
     "        return previousSubStepPosition;\n"),

    ("*MontageZeroNotifyTest*",
     "every step crosses its own start, not only the one after a placement",
     INSTANCE,
     "        if (!positionPlaced) {\n            return previousSubStepPosition;\n        }\n",
     "        if (false) {\n            return previousSubStepPosition;\n        }\n"),

    ("*MontageZeroNotifyTest*",
     "a section link nudges even when the two sections share their boundary",
     INSTANCE,
     "                        positionPlaced = position != positionBeforeFiringEvents;\n",
     "                        positionPlaced = true;\n"),

    ("*MontageZeroNotifyTest*",
     "a placement onto the position it already sits at still counts as a placement",
     INSTANCE,
     "        positionPlaced |= newPosition != position;\n",
     "        positionPlaced = true;\n"),

    # ---- a montage decision must survive the server trimming a burst of requests
    # A stalled client (the first play of a montage decodes its clip on the spot) sends nothing and
    # then bursts; the burst overruns the queue and the oldest request is discarded. Trimming is
    # right for a stick position and wrong for a decision that is said once.
    ("*ServerPredictionTest*",
     "a trimmed request's montage decision is discarded with it",
     PREDICTION,
     "                var dropped = pending.pollFirstEntry();\n"
     "                carryDecisionForward(dropped == null ? null : dropped.getValue());\n",
     "                pending.pollFirstEntry();\n"),
    ("*ServerPredictionTest*",
     "a carried decision overwrites one the survivor made for itself",
     PREDICTION,
     "        if (!onto.isEmpty()) {\n"
     "            return;   // the survivor said something of its own, and it is the newer word\n"
     "        }\n",
     ""),
    ("*ServerPredictionTest*",
     "a carried START loses the montage position it was anchored at",
     PREDICTION,
     # re-anchored 2026-09-25: the carry is the whole decision now, prediction key included
     "        onto.copyFrom(decision);\n",
     "        onto.copyFrom(decision);\n        onto.startPosition = 0f;\n"),

    # ---- Montage_SetPlayRate / Montage_GetPlayRate (doc 27 §9.14; UE AnimInstance.h:681-719)
    ("*MontagePlayerTest*",
     "a rate with no montage named reaches only the first playing one",
     PLAYER,
     "                instance.setPlayRate(playRate);\n"
     "                any = true;\n"
     "            }\n"
     "        }\n",
     "                instance.setPlayRate(playRate);\n"
     "                any = true;\n"
     "                break;\n"
     "            }\n"
     "        }\n"),

    ("*MontagePlayerTest*",
     "a montage that is not playing reports a rate of 1 rather than 0",
     PLAYER,
     "    public float playRate(@Nullable Montage montage) {\n"
     "        MontageInstance instance = target(montage);\n"
     "        return instance == null ? 0f : instance.playRate();\n",
     "    public float playRate(@Nullable Montage montage) {\n"
     "        MontageInstance instance = target(montage);\n"
     "        return instance == null ? 1f : instance.playRate();\n"),

    # ---- the server's check on the travel a client asks for (MontageClaims, 2026-09-25) ----
    # re-anchored when the refusals got their reasons: the two conditions are two branches now
    ("*MontageClaimsTest*",
     "a START under no key is run on the client's word",
     CLAIMS,
     "        if (claim.predictionKey == 0) {\n            return refuse(Refusal.NO_KEY);\n        }\n",
     ""),

    ("*MontageClaimsTest*",
     "a START naming another montage than its key's play is run",
     CLAIMS,
     "        if (play != null && !play.ref().equals(claim.montageRef)) {\n"
     "            return refuse(Refusal.OTHER_MONTAGE);\n        }\n",
     ""),

    # what the warning says: each refusal and take-back names its own reason
    ("*MontageClaimsTest*",
     "a START under no key is refused as another montage",
     CLAIMS,
     "            return refuse(Refusal.NO_KEY);\n",
     "            return refuse(Refusal.OTHER_MONTAGE);\n"),

    ("*MontageClaimsTest*",
     "a refusal while the client's word counts for nothing is named as another montage",
     CLAIMS,
     "            return refuse(Refusal.UNPROVEN);\n",
     "            return refuse(Refusal.OTHER_MONTAGE);\n"),

    ("*MontageClaimsTest*",
     "a START its play never bore out is taken back as outliving it",
     CLAIMS,
     "                return takeBack(Refusal.NOT_PLAYED);\n",
     "                return takeBack(Refusal.OUTLIVED);\n"),

    ("*MontageClaimsTest*",
     "a claim whose key turns out to be another montage is taken back as never played",
     CLAIMS,
     "                return takeBack(Refusal.OTHER_MONTAGE);\n",
     "                return takeBack(Refusal.NOT_PLAYED);\n"),

    ("*MontageClaimsTest*",
     "a travel outliving its play is taken back as never played",
     CLAIMS,
     "                return takeBack(Refusal.OUTLIVED);\n",
     "                return takeBack(Refusal.NOT_PLAYED);\n"),

    ("*MontageClaimsTest*",
     "a take-back does not say which key it was claimed under",
     CLAIMS,
     "        Action action = new Action(ref, true, 0f, 0f, key, why);\n",
     "        Action action = new Action(ref, true, 0f, 0f, 0, why);\n"),

    ("*MontageClaimsTest*",
     "a START borne out runs at the rate the client said rather than the play's",
     CLAIMS,
     "            begin(claim, play.rate(), false);\n            confirmed++;\n            strict = false;\n"
     "            return play.rate();\n",
     "            begin(claim, claim.playRate, false);\n            confirmed++;\n            strict = false;\n"
     "            return claim.playRate;\n"),

    ("*MontageClaimsTest*",
     "the position tolerance ignores the play's pace",
     CLAIMS,
     "        return Math.abs(play.position() - claimed) <= POSITION_TOLERANCE * Math.max(1f, Math.abs(play.rate()));\n",
     "        return Math.abs(play.position() - claimed) <= POSITION_TOLERANCE;\n"),

    ("*MontageClaimsTest*",
     "a START nothing bears out yet runs faster than real time",
     CLAIMS,
     "Math.max(-1f, Math.min(1f, claim.playRate));\n",
     "claim.playRate;\n"),

    ("*MontageClaimsTest*",
     "a START never borne out runs for ever",
     CLAIMS,
     "            if (age > GRACE_TICKS) {\n",
     "            if (false) {\n"),

    ("*MontageClaimsTest*",
     "a take-back leaves the client's word in credit",
     CLAIMS,
     "        cancelled++;\n        strict = true;\n",
     "        cancelled++;\n"),

    ("*MontageClaimsTest*",
     "a START borne out on arrival leaves the client's word discredited",
     CLAIMS,
     "            confirmed++;\n            strict = false;\n            return play.rate();\n",
     "            confirmed++;\n            return play.rate();\n"),

    ("*MontageClaimsTest*",
     "a claimed travel outlives its play for ever",
     CLAIMS,
     "            if (++orphaned > END_GRACE_TICKS) {\n",
     "            if (++orphaned < 0) {\n"),

    ("*MontageClaimsTest*",
     "the client's CANCEL is not honoured",
     CLAIMS,
     "    void forget(String cancelled) {\n        if (",
     "    void forget(String cancelled) {\n        if (false && "),

    ("*MontageClaimsTest*",
     "a CANCEL naming another montage ends the claim",
     CLAIMS,
     "        if (key != 0 && (cancelled == null || cancelled.isEmpty() || cancelled.equals(ref))) {\n",
     "        if (key != 0) {\n"),

    ("*MontageClaimsTest*",
     "a travel that ended by itself is still held to its play",
     CLAIMS,
     "        if (!running.test(ref)) {\n"
     "            key = 0;   // ran out, or ended by a request: nothing to hold to account\n"
     "            return null;\n"
     "        }\n",
     ""),

    ("*MontageClaimsTest*",
     "a START borne out at another pace than it ran at keeps its own",
     CLAIMS,
     "                if (play.rate() != rate) {\n",
     "                if (false) {\n"),

    ("*MontageMoveIntentBlockTest*",
     "the play's key is not on the wire",
     BLOCK,
     "                    .varInt(\"predictionKey\", ESStateField.NET, b -> b.predictionKey, (b, v) -> b.predictionKey = v)\n",
     ""),

    ("*MontageMoveIntentBlockTest*",
     "copying a request drops the play's key",
     BLOCK,
     "        predictionKey = o.predictionKey;\n",
     ""),

    ("*MontageMoveIntentBlockTest*",
     "two requests under different keys match",
     BLOCK,
     "                && playRate == o.playRate\n                && predictionKey == o.predictionKey;\n",
     "                && playRate == o.playRate;\n"),

    ("*MontageMoveIntentBlockTest*",
     "a CANCEL keeps the key of the START it replaced",
     BLOCK,
     "        predictionKey = 0;\n        return this;\n",
     "        return this;\n"),

    ("*ServerPredictionTest*",
     "a decision carried past a trim loses its play's key",
     PREDICTION,
     "        onto.copyFrom(decision);\n",
     "        onto.copyFrom(decision);\n        onto.predictionKey = 0;\n"),
]


# GameTest-only: (label, path, old, new). Each entry is one full runGameTestServer.
GAMETEST_MUTATIONS = [
    # doc 27 §9.14: the Set Play Rate node ignores its pin and leaves the montage where it was
    ("the Set Play Rate node drops the rate it was given",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsMontageNodes.java",
     "            boolean ok = player != null && which.valid()\n"
     "                    && player.setPlayRate(rate == null ? 1f : rate, which.montage());\n",
     "            boolean ok = player != null && which.valid()\n"
     "                    && player.setPlayRate(1f, which.montage());\n"),

    # ⚠️ Re-anchored when doc 32 moved the pose BETWEEN advancing and dispatching (the notifies of a
    # tick have to be answered with that tick's bones). The flag is what asks for the pose now.
    ("the server never poses a montage",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     "        advanceMontagesAlone(montageStep(deltaSeconds), true);",
     "        advanceMontagesAlone(montageStep(deltaSeconds), false);"),

    ("the server keeps posing a montage that is over",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     "        if (montages.instances().isEmpty()) {\n            serverPoseValid = false;\n            return;\n        }\n",
     "        if (montages.instances().isEmpty()) {\n            return;\n        }\n"),

    ("the script subscribes to the montages only after Begin Play",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        EsScriptRunner active = runner();\n"
     "        listenForMontages();\n"
     "        listenForTags();\n"
     "        listenForMoverTags();\n"
     "        listenForBody();\n"
     "        if (active != null) {\n"
     "            followTreeChanges(active);\n"
     "        }\n"
     "        beginIfDue();\n",
     "        EsScriptRunner active = runner();\n"
     "        listenForTags();\n"
     "        listenForMoverTags();\n"
     "        listenForBody();\n"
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
     "    @Nullable\n"
     "    private static ESObject objectOf(",
     "        return arrived == null ? (context == null ? null : context.owner()) : arrived;\n"
     "    }\n"
     "\n"
     "    @Nullable\n"
     "    private static ESObject objectOf("),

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

    # (a reference variable following a remap is no longer the script's to do: since doc 42 P0.3
    # every reference is re-pointed on the saved data, by ESReferences, for every component at once —
    # tools/mutate_prefab_nesting.py carries that, a GameTest entry included)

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

    ("a component search across an entity takes mount order instead of the driving mount",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsPrefabNodes.java",
     "                    : runtime.find(ESComponent.class, candidate -> EsScriptNodes.matchesType(candidate, id));\n",
     "                    : runtime.findAll(ESComponent.class, new ArrayList<>()).stream()\n"
     "                            .filter(candidate -> EsScriptNodes.matchesType(candidate, id))\n"
     "                            .findFirst().orElse(null);\n"),

    ("a write from outside a host's own handlers goes to the frame cache anyway",
     "src/main/java/com/lowdragmc/entitystudio/runtime/input/EsInputNodes.java",
     "        return host == null ? null : new Aim(host, host == running);\n",
     "        return host == null ? null : new Aim(host, true);\n"),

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

    # re-anchored 2026-09-24: master's 8fb66fa9 put a null guard in front of the scope check
    ("a private variable can be set from outside",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "            if (declaration != null && declaration.getScope() == VariableScope.EXPOSED) {\n",
     "            if (declaration != null && declaration.getScope() != null) {\n"),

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
     "            if (sectionNamed && sectionIndex >= 0) {\n",
     "            if (false) {\n"),

    ("Stop All Montages off still stops the group",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsMontageNodes.java",
     # re-anchored 2026-09-06: the play call is on one line now
     "            id = player.play(montage, ref, rate == null ? 1f : rate, from, stopAll == null || stopAll, key);\n",
     "            id = player.play(montage, ref, rate == null ? 1f : rate, from, true, key);\n"),

    # ---- the montage move riding the request stream (MontageMoveIntentBlock, 2026-09-06) ----
    ("a montage request in the input queues nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java",
     "        if (request.isStart()) {\n",
     "        if (false) {\n"),

    # re-anchored 2026-09-16: a CANCEL now names the montage it ends, so the one line both ops
    # went through became a choice between them — see MontageMoveIntentBlock.cancel(String).
    # re-anchored 2026-09-20: and it carries the blend-out the cut asked for, because a cut montage
    # fades its travel rather than ending it — see MontageRootMotionMove.fadeFrom.
    ("a cancel request is ignored",
     "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java",
     "                : cancelTravelOf(request.montageRef, request.fadeOut);\n",
     "                : false;\n"),

    # ⭐ The fade itself: a cut montage must hand the body LESS every tick, not all of it and not
    # none of it. Both of those shipped — see MontageRootMotionMove.fadeFrom.
    ("a cut montage's travel does not fade at all",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/layered/MontageRootMotionMove.java",
     "                .mul(modelScale * fadeWeight(dt))\n",
     "                .mul(modelScale)\n"),

    # the wiring the unit table cannot reach: which montages a mover's travel is asked about
    ("a mover never finds the montages of its own tree",
     "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java",
     "        env.montages = montagePlayer();\n",
     "        env.montages = null;\n"),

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

    # re-anchored 2026-09-24: a component reference names the component's own id now (doc 42 P0.2)
    ("a component reference resolves to the first component on its object, whatever its id",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/ESComponentRef.java",
     "            if (component.equals(candidate.id())) {\n                return candidate;\n            }\n",
     "            return candidate;\n"),

    ("an asset variable is saved as a plain constant, not as an asset",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptVariableKinds.java",
     "            return EsAssetTypeHandles.kindOf(declaration.getDataTypeHandle()) != null;\n",
     "            return false;\n"),

    # ---- the server's check on the travel a client asks for, wired into the mover (2026-09-25) ----
    ("the server runs a client's START without holding it to its own play",
     MOVER,
     "        if (prediction != null && !env.resimulating) {\n            if (request.isStart()) {\n",
     "        if (false) {\n            if (request.isStart()) {\n"),

    ("the server never reviews the travel it let run",
     MOVER,
     "                    reviewMontageClaims();\n",
     ""),

    ("a take-back leaves the travel running",
     MOVER,
     "                ? cancelTravelOf(action.ref())\n",
     "                ? false\n"),

    ("a re-anchor the review asks for is not made",
     MOVER,
     "                : startMontageTravel(action.ref(), action.position(), action.rate());\n",
     "                : false;\n"),

    ("a START's travel runs at the rate the request said, not the one admitted",
     MOVER,
     "                ? startMontageTravel(request.montageRef, request.startPosition, rate)\n",
     "                ? startMontageTravel(request.montageRef, request.startPosition, request.playRate)\n"),

    # ⚠️ found by es_mp_forged_travel, and not a MontageClaims rule: the mover's held request kept a
    # START and re-ran it every tick for a driver who then did nothing
    ("a montage request is not spent on the tick it reaches",
     MOVER,
     "        if (spent != null) {\n            spent.reset();\n        }\n",
     ""),

    # the body pulled back is all a player sees; the warning is the only thing that says why
    ("a take-back says nothing",
     MOVER,
     "        if (action.takeBack()) {\n            warnRefusedTravel(action.ref(), action.key(), action.reason());\n        }\n",
     ""),

    ("a refused START says nothing",
     MOVER,
     "                    warnRefusedTravel(request.montageRef, request.predictionKey, montageClaims().refusal());\n",
     ""),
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


# The server's check on the travel a client claims (MontageClaims), where only a real connection
# can judge it: the key leaving the client on the request its play made, and a forged claim meeting
# the server. (scenario, label, path, old, new) — one runMpTest of the scenario named each; the
# example characters' scenarios need the library a uitest run seeds (SEED).
#
#     python tools/mutate_montage.py --mp-claims
MP_CLAIMS_MUTATIONS = [
    ("es_mp_attack", "a play's key does not ride its travel's request",
     ABP,
     "instance.assetRef(), instance.position(), instance.playRate(), 0f, instance.predictionKey())) {\n",
     "instance.assetRef(), instance.position(), instance.playRate(), 0f, 0)) {\n"),

    ("es_mp_forged_travel", "the server runs a client's START without holding it to its own play",
     MOVER,
     "        if (prediction != null && !env.resimulating) {\n            if (request.isStart()) {\n",
     "        if (false) {\n            if (request.isStart()) {\n"),

    ("es_mp_forged_travel", "a montage request is not spent on the tick it reaches",
     MOVER,
     "        if (spent != null) {\n            spent.reset();\n        }\n",
     ""),
]

SEED = "runs/uiTestShard0/ldlib2"


# Mutations only a real client can judge: the editor row a blend profile is picked in, and the two
# combo idioms of the sword example, which live in a script graph and an asset rather than in code.
# One uitest scenario each (~60-70 s).
#
#     python tools/mutate_montage.py --uitest
UITEST_MUTATIONS = [
    # doc 24 §4.15: the row a montage's per-bone table is named in
    (MONTAGE_EDITOR, "the Blend Profile row keeps nothing the rig cannot resolve",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/montage/MontageBasicSettingsPanel.java",
     "        if (!current.isEmpty() && !names.contains(current)) {\n            names.add(current);\n        }\n",
     ""),

    (MONTAGE_EDITOR, "the Blend Profile row is not offered at all",
     PANEL,
     "        rows.addConfigurator(profile);\n",
     ""),

    (MONTAGE_EDITOR, "the picker never lists what the rig carries",
     PANEL,
     "            for (var entry : rig.profiles().entrySet()) {\n",
     "            for (var entry : java.util.Map.<String,\n"
     "                    com.lowdragmc.entitystudio.core.skeleton.BlendProfile>of().entrySet()) {\n"),

    (MONTAGE_EDITOR, "the picker offers blend masks, which a montage may not scale its blend by",
     PANEL,
     "                if (!entry.getValue().mode().isMask()) {\n",
     "                if (true) {\n"),

    (SWORD, "the heavy's blend names no per-bone table, so nothing in the example uses one",
     SWORD_EXAMPLE,
     "                new MontageBlend(HEAVY_BLEND_IN, AlphaBlendOption.LINEAR, UPPER_BODY_PROFILE),\n",
     "                new MontageBlend(HEAVY_BLEND_IN, AlphaBlendOption.LINEAR, \"\"),\n"),

    (SWORD, "the example's rig carries no table, because it is the import rather than a copy",
     SWORD_EXAMPLE,
     "            graph.setSkeletonRef(writeRig(name, imported.skeletonRef(), upperBodyRoot));\n",
     "            graph.setSkeletonRef(imported.skeletonRef());\n"),

    # ⚠️ Judged by READING the buffer on the frame the stage changes, not by waiting to see the chain
    # run away: with this set's numbers it never would. A remainder is at most a buffer wide (0.2 s)
    # and the next stage's window is its own cancel point away (0.433 s for stage 2), so the
    # countdown always erases it first — this entry SURVIVED a green run for that reason. The set
    # it would run away on is any whose cancel point falls inside the buffer, which is the fast
    # weapon an author writes next; the test has to make the claim the spend itself makes.
    (SWORD, "the window leaves the press standing instead of spending it",
     SWORD_INPUT,
     "        NodeModel spent = setBuffer(model, advance, \"trueExec\", 0f, 1520, y);\n",
     "        NodeModel spent = setBuffer(model, advance, \"trueExec\", ATTACK_BUFFER_SECONDS, 1520, y);\n"),

    # doc 24 §4.17: a press the window has not opened for yet
    (SWORD, "a press that could not be used is dropped instead of remembered",
     SWORD_INPUT,
     "        setBuffer(model, advance, \"falseExec\", ATTACK_BUFFER_SECONDS, 820, cy + 500);\n",
     "        setBuffer(model, advance, \"falseExec\", 0f, 820, cy + 500);\n"),

    # doc 24 §4.16: the heavy continues by queueing the link, not by jumping
    #
    # ⚠️ On the TRIGGER, not on the `to` constant. Mutating the constant leaves the request to the
    # server standing — it carries the section in its own args — and the server's copy comes back
    # replicated, so the finisher still arrives and the mutation SURVIVES (measured). Cutting the
    # trigger takes the local link and the request with it, which is the defect worth guarding.
    (SWORD, "the heavy's window queues nothing, so the finisher never follows it",
     SWORD_INPUT,
     "        wire(model, queue, \"trueExec\", link, \"trigger\");\n",
     ""),
]


def run_uitest(scenario):
    """One uitest scenario through the parallel runner; None when it passed (SURVIVED).

    ⚠️ Which scenario is part of the entry, unlike tools/mutate_notify.py's runner: the two claims
    here live in two different scenarios, and a sweep that ran the wrong one would report SURVIVED
    for a claim nothing had exercised.
    """
    proc = subprocess.run(_mod.launcher()
                          + ["runParTest", "verifyParTest", "-PldTest=" + scenario, "-PldTestJobs=1",
                             "-PldTestHeadless", "-PldTestWindow=3840x2160", "--console=plain"],
                          capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=1800)
    text = proc.stdout + proc.stderr
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = pathlib.Path("build/ldlib2-uitest-par/shard0/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "status    : PASS" in said:
        return None
    lines = [line.strip() for line in said.splitlines() if "[FAIL]" in line or "[ERR ]" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 1)
    if not table:
        print("no uitest mutation label contains", repr(only))
        return
    for scenario in sorted({entry[0] for entry in table}):
        fails = run_uitest(scenario)
        if fails:
            print("ABORTED:", scenario, "does not pass unmutated:", *fails[:5], sep="\n  ")
            return
    print("baseline   green")
    _mod.sweep(table, lambda entry: run_uitest(entry[0]), lambda entry: entry[1:])


def run_mp(scenario="es_mp_montage"):
    """One run of a montage multi-client scenario — the only runner this file still owns.

    ⚠️ No -q. The verdict line is written through Gradle's own lifecycle logger, which -q silences —
    and a runner that cannot see the verdict reads every run as a failure, which reads as "every
    mutation was killed".

    ⚠️⚠️ <b>Two spellings, because the one this was written against is gone.</b> LDLib2 used to end a
    run with "n/n scenarios passed" and now ends it with "multi-process test: PASS (n/n scenarios,
    ...)". Reading only the old one made every run — including the baseline — look like a failure, so
    this whole table has been aborting before its first mutation ever since that message changed, and
    saying so in a way that reads like the scenario being broken. Found while writing the collision
    sweep, which shares this shape; both accept either now.

    Headless, as every MP run is: two real client windows are not something a sweep should open.

    ⚠️⚠️ ``LDLIB2_TEST_EARLY_WINDOW=false`` in the ENVIRONMENT, not as a ``-P`` property: the client
    sub-builds do not inherit Gradle properties. Without it, on a machine with a display, the run
    comes back with the server's report and no client half — and the verdict reader calls that a
    failed baseline.
    """
    environment = dict(os.environ)
    environment["LDLIB2_TEST_EARLY_WINDOW"] = "false"
    seed = ["-PldMpSeedFrom=" + SEED] if pathlib.Path(SEED).is_dir() else []
    proc = subprocess.run(_mod.launcher()
                          + ["runMpTest", "-PldMpTest=" + scenario, "-PldTestHeadless", "--console=plain"] + seed,
                          capture_output=True, timeout=1800, env=environment, **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    passed = "multi-process test: PASS" in text or "scenarios passed" in text
    if proc.returncode == 0 and passed and "0/1" not in text:
        return None
    fails = [line.strip() for line in text.splitlines()
             if "scenarios passed" in line or "multi-process test" in line
             or "FAILED scenario" in line or "-> FAIL" in line]
    return fails[:5] or ["(build failed for another reason — read the output)"]


def main(only=None):
    # --only a,b,c reruns just the ones a change just added
    table = _mod.select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table for p in (suites if isinstance(suites, list) else [suites])})
    fails = _mod.run_tests(every)
    if fails:
        print("ABORTED: the suites do not pass unmutated, so nothing below would mean anything:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_tests(entry[0]), lambda entry: entry[1:])


def main_gametest(only=None):
    # a change that added a few entries reruns those, not the whole table at a full GameTest run each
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


def main_mp(only=None):
    table = _mod.select(MP_MUTATIONS, only, 0)
    if not table:
        print("no MP mutation label contains", repr(only))
        return
    fails = run_mp()
    if fails:
        print("ABORTED: the multi-process scenario does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: run_mp(), lambda entry: entry)


def main_mp_claims(only=None):
    table = _mod.select(MP_CLAIMS_MUTATIONS, only, 1)
    if not table:
        print("no MP claims mutation label contains", repr(only))
        return
    for scenario in sorted({entry[0] for entry in table}):
        fails = run_mp(scenario)
        if fails:
            print("ABORTED:", scenario, "does not pass unmutated:", *fails[:5], sep="\n  ")
            return
    print("baseline   green")
    _mod.sweep(table, lambda entry: run_mp(entry[0]), lambda entry: entry[1:])


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    elif "--mp-claims" in sys.argv:
        main_mp_claims(only)
    elif "--mp" in sys.argv:
        main_mp(only)
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
