"""Mutation check for the notify framework (doc 27: typed notifies, tracks, one dispatcher table).

Applies one deliberate defect at a time, runs the JUnit suites that claim to cover it, and
reports whether they noticed. A mutation that SURVIVES is a claim the tests do not actually make.

Run from the repository root:  python tools/mutate_notify.py
                               python tools/mutate_notify.py --only "isImplied,fireInEditor"

The afterFrame chain (ESComponent AFTER bit -> ESUpdateList -> PrefabInstance -> ESEntityRuntime)
is only reachable from GameTest, so it has its own table, run with:

    python tools/mutate_notify.py --gametest

⚠️ That table exists because its one entry SURVIVED the first time: fifteen notify GameTests drove
an AnimGraphInstance by hand and called dispatchNotifies themselves, so the component's afterFrame
could be emptied out and every one of them stayed green.
AnimNotifyGameTest.onAnEntityTheFramesJoinIsWhatDelivers is the test that was missing.

Re-anchored 2026-09-07 for the typed-notify rewrite (doc 27): NotifyEvent carries a Notify
instance, windows are known by id + asset + montage play, the tracks are named and saved.
"""
import pathlib
import subprocess

DISPATCHER = "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyDispatcher.java"
QUEUE = "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyQueue.java"
REF = "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyRef.java"
EVENT = "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyEvent.java"
TRACK = "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyTrack.java"
TYPES = "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyTypes.java"
CLIP = "src/main/java/com/lowdragmc/entitystudio/core/clip/Clip.java"
CODEC = "src/main/java/com/lowdragmc/entitystudio/runtime/asset/NotifyCodec.java"
LIST = "src/main/java/com/lowdragmc/entitystudio/gui/editor/clip/NotifyList.java"
NOTIFIES = "src/main/java/com/lowdragmc/entitystudio/client/notify/PhotonFxNotifies.java"
TIMED = "src/main/java/com/lowdragmc/entitystudio/client/notify/TimedPhotonFxNotify.java"
DRIVE = "src/main/java/com/lowdragmc/entitystudio/client/notify/FxPropertyDrive.java"
CHANNEL = "src/main/java/com/lowdragmc/entitystudio/gui/editor/clip/FxDriveChannel.java"
KEYED = "src/main/java/com/lowdragmc/entitystudio/gui/editor/clip/KeyedDocument.java"

# (suites, label, path, old, new) — suites is one --tests pattern or a list of them
MUTATIONS = [
    ("*NotifyDispatcherTest*",
     "dispatcher begins new states before ending vanished ones",
     DISPATCHER,
     "        for (int i = scratch.size() - 1; i >= 0; i--) {\n"
     "            Active window = scratch.get(i);\n"
     "            deliver(new NotifyFire(window.ref, NotifyPhase.END, 0f, 0f, window.ref.reachedEnd(),\n"
     "                    window.instanceId), window);\n"
     "        }\n"
     "        // 3. begin what is new\n"
     "        for (int i = 0; i < begun.size(); i++) {\n"
     "            Active window = begun.get(i);\n"
     "            deliver(new NotifyFire(window.ref, NotifyPhase.BEGIN, window.ref.event().duration(), 0f,\n"
     "                    false, window.instanceId), window);\n"
     "        }\n"
     "        begun.clear();\n",
     "        // 3. begin what is new\n"
     "        for (int i = 0; i < begun.size(); i++) {\n"
     "            Active window = begun.get(i);\n"
     "            deliver(new NotifyFire(window.ref, NotifyPhase.BEGIN, window.ref.event().duration(), 0f,\n"
     "                    false, window.instanceId), window);\n"
     "        }\n"
     "        begun.clear();\n"
     "        for (int i = scratch.size() - 1; i >= 0; i--) {\n"
     "            Active window = scratch.get(i);\n"
     "            deliver(new NotifyFire(window.ref, NotifyPhase.END, 0f, 0f, window.ref.reachedEnd(),\n"
     "                    window.instanceId), window);\n"
     "        }\n"),

    ("*NotifyDispatcherTest*",
     "endAll tells the notifies while the windows are still on the live list",
     DISPATCHER,
     "        List<Active> ending = new ArrayList<>(active);\n        active.clear();",
     "        List<Active> ending = new ArrayList<>(active);"),

    ("*NotifyDispatcherTest*",
     "an end forgets whether the window played through",
     DISPATCHER,
     "            deliver(new NotifyFire(window.ref, NotifyPhase.END, 0f, 0f, window.ref.reachedEnd(),\n"
     "                    window.instanceId), window);\n",
     "            deliver(new NotifyFire(window.ref, NotifyPhase.END, 0f, 0f, false,\n"
     "                    window.instanceId), window);\n"),

    (["*NotifyDispatcherTest*", "*MontagePlayerTest*", "*SlotNodeTest*", "*AnimGraphInstanceTest*"],
     "a branching-point window is ended by a queue that never mentioned it",
     DISPATCHER,
     "            if (!window.branching && !window.touched) {\n",
     "            if (!window.touched) {\n"),

    (["*NotifyDispatcherTest*", "*AnimationComponentEventTest*"],
     "a type that threw once is never called again (the old design: muted for the instance's lifetime)",
     DISPATCHER,
     "        if (wanted) {\n            NotifyContext ctx = new NotifyContext(fire, host, namedTarget, montages, env);\n",
     "        if (wanted && !warned.contains(notify.type())) {\n            NotifyContext ctx = new NotifyContext(fire, host, namedTarget, montages, env);\n"),

    (["*NotifyDispatcherTest*", "*AnimationComponentEventTest*"],
     "a preview ignores Fire In Editor",
     DISPATCHER,
     "        boolean wanted = !notify.type().isUnknown() && (!env.editorPreview() || event.fireInEditor());\n",
     "        boolean wanted = !notify.type().isUnknown();\n"),

    ("*NotifyQueueTest*",
     "queue ignores the weight threshold",
     QUEUE,
     "        if (weight < event.triggerWeightThreshold()) {\n            return;\n        }\n",
     ""),

    ("*NotifyQueueTest*",
     "queue ignores the dedicated-server opt-out",
     QUEUE,
     "        if (dedicatedServer && !event.triggerOnDedicatedServer()) {\n            return;\n        }\n",
     ""),

    ("*NotifyQueueTest*",
     "queue lets sync-group followers through",
     QUEUE,
     "        if (!sourceIsLeader && !event.triggerOnFollower()) {\n            return;\n        }\n",
     ""),

    ("*NotifyQueueTest*",
     "a state crossed twice in one update is queued twice",
     QUEUE,
     "                if (existing.sameWindow(montageInstanceId, sourceName, event)) {\n",
     "                if (false) {\n"),

    (["*NotifyQueueTest*", "*NotifyDispatcherTest*"],
     "sameWindow is identity again (a rebuilt clip restarts every window)",
     REF,
     "        return this.montageInstanceId == montageInstanceId && this.event.id() == event.id()\n"
     "                && this.sourceName.equals(sourceName);",
     "        return this.event == event;"),

    ("*NotifyQueueTest*",
     "sameWindow forgets the asset (the same id on two clips is one window)",
     REF,
     "        return this.montageInstanceId == montageInstanceId && this.event.id() == event.id()\n"
     "                && this.sourceName.equals(sourceName);",
     "        return this.montageInstanceId == montageInstanceId && this.event.id() == event.id();"),

    ("*NotifyEventTest*",
     "an instant type keeps whatever duration it was given",
     EVENT,
     "                    ? Math.max(duration, MIN_STATE_DURATION) : 0f;\n",
     "                    ? Math.max(duration, MIN_STATE_DURATION) : duration;\n"),

    ("*NotifyEventTest*",
     "a state type has no minimum width (a squashed window becomes a point that never ends)",
     EVENT,
     "                    ? Math.max(duration, MIN_STATE_DURATION) : 0f;\n",
     "                    ? duration : 0f;\n"),

    ("*NotifyTypesTest*",
     "the placeable list ignores canBePlaced (a Montage Notify is offered on a clip)",
     TYPES,
     "            if (type.kind() == kind && type.canBePlaced(source)) {\n",
     "            if (type.kind() == kind) {\n"),

    ("*ClipNotifyWindowTest*",
     "a window never reports reaching its end",
     CLIP,
     "            out.accept(notify, at, cur >= end);",
     "            out.accept(notify, at, false);"),

    ("*ClipNotifyWindowTest*",
     "a window entered this update is missed until the next",
     CLIP,
     "        if (start <= cur && end > prev) {",
     "        if (start <= prev && end > prev) {"),

    ("*NotifyCodecTest*",
     "codec drops the duration (every window saves as a point)",
     CODEC,
     "            tag.putFloat(\"duration\", notify.duration());\n",
     ""),

    ("*NotifyCodecTest*",
     "readAll keeps duplicate ids (two windows the dispatcher cannot tell apart)",
     CODEC,
     "            if (event.id() == 0 || !seen.add(event.id())) {\n",
     "            if (event.id() == 0) {\n"),

    (["*MontageDocumentTest*", "*ClipDocumentTest*"],
     "isImplied ignores a spare row (an empty added track is never written)",
     TRACK,
     "        if (tracks.length > Math.max(1, tracksInUse)) {\n            return false;\n        }\n",
     ""),

    ("*ClipDocumentTest*",
     "isImplied ignores the names (a renamed track is never written)",
     TRACK,
     "            if (!tracks[i].name().equals(defaultName(i))) {\n                return false;\n            }\n",
     ""),

    ("*ClipDocumentTest*",
     "removing a track leaves the gap (later notifies keep their index)",
     LIST,
     "            if (notify.track > index) {\n                notify.track--;\n            }",
     "            if (false) {\n                notify.track--;\n            }"),

    ("*ClipDocumentTest*",
     "inserting a track does not move the notifies below it",
     LIST,
     "            if (notify.track >= index) {\n                notify.track++;\n            }",
     "            if (false) {\n                notify.track++;\n            }"),

    ("*AnimationComponentEventTest*",
     "advance steps but never dispatches",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationComponent.java",
     "        step(seconds);\n        dispatchNotifies(seconds);\n    }",
     "        step(seconds);\n    }"),

    # ---- the client-only types (doc 27 §8.1): the side gate is what keeps a single-player world
    # from playing every sound twice, and what keeps JUnit — which has no game — from reaching Minecraft
    ("*ClientNotifySideTest*",
     "a sound plays on the server side of a shared JVM too",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/PlaySoundNotify.java",
     "        if (!ClientNotifies.deliversHere(env)) {\n"
     "            return;   // the integrated server's dispatcher: same JVM, same registry, not the side that listens\n"
     "        }\n",
     ""),

    # ⚠️ The effect types' own gate line cannot be mutated from JUnit: with it gone, Photon's
    # FXHelper swallows the missing game and answers "no such fx", so nothing throws. The shared
    # question is what is pinned instead — both types ask it.
    ("*ClientNotifySideTest*",
     "every side draws and listens",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/ClientNotifies.java",
     "        return env.clientSide() || env.editorPreview();\n",
     "        return true;\n"),

    ("*PoseBoneLocatorTest*",
     "a bone's world matrix forgets the rig's own transform",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/PoseBoneLocator.java",
     "        dest.set(rig.transform().localToWorld()).mul(pose.matrix(joint));\n",
     "        dest.set(pose.matrix(joint));\n"),

    # ---- the VFX framework (doc 27 §9): anchors, the per-tree registry, the tree's destroy hook
    # re-anchored 2026-09-16: the body fallback moved above the entity one and became the first
    # answer rather than the last, so that it carries the body's rotation — see BoneAnchor.world.
    ("*BoneAnchorTest*",
     "a bone the rig lacks leaves the effect at the origin instead of on the body",
     "src/main/java/com/lowdragmc/entitystudio/client/fx/BoneAnchor.java",
     "        if (body != null && ObjectAnchor.worldOf(body, dest, scratch, partialTicks)) {\n",
     "        if (false) {\n"),

    # ---- the in-game stutter (doc 27 §9.6): the frame's partial ticks have to reach the host
    # matrix, or an attached effect sits at the tick's position while the body is drawn between ticks
    ("*BoneAnchorTest*",
     "the bone anchor asks the pose about the tick instead of the frame",
     "src/main/java/com/lowdragmc/entitystudio/client/fx/BoneAnchor.java",
     "        if (!bone.isEmpty() && bones.boneWorld(bone, dest, partialTicks)) {\n",
     "        if (!bone.isEmpty() && bones.boneWorld(bone, dest)) {\n"),

    # ⚠️ The executor handing Photon's partialTicks to the anchor (PhotonFxExecutor.
    # updateFXObjectFrame: `anchor.world(anchorMatrix, partialTicks)` -> `anchor.world(anchorMatrix, 1f)`)
    # is killed by no JUnit or GameTest: it needs a body walking under a real client. es_character's
    # group "an attached effect rides the body between ticks" is the test — run against the 1f
    # mutant it timed out after 947 polls with the root on one tick position or the other, and
    # against the fix it passed on the first poll with the root strictly between (2026-09-07).

    # ⚠️ A mutation that CANNOT fail, recorded so nobody writes it again: dropping an
    # `isDestroyed()` check beside `tree == null` in ObjectAnchor changed nothing, because
    # PrefabInstance.destroy() detaches every object (attachToTree(null)) before anything can ask —
    # the check was redundant and has been removed rather than kept as a guard nothing reaches.

    ("*LivePhotonFxTest*",
     "dead handles are never pruned",
     "src/main/java/com/lowdragmc/entitystudio/client/fx/LivePhotonFx.java",
     "        live.removeIf(instance -> !instance.isAlive());\n",
     ""),

    ("*LivePhotonFxTest*",
     "stopAll drops instead of draining",
     "src/main/java/com/lowdragmc/entitystudio/client/fx/LivePhotonFx.java",
     "            instance.stop(force);\n",
     "            instance.stop(true);\n"),

    ("*LivePhotonFxTest*",
     "a destroyed tree tells nobody beside it",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/PrefabInstance.java",
     "            for (Runnable listener : listeners) {\n                listener.run();\n            }\n",
     ""),

    # ---- what the window ANIMATES on its fx (doc 27 §10): one property of one object over 0..1
    ("*TimedPhotonFxDrivesTest*",
     "the window's progress is its elapsed seconds, unnormalised",
     TIMED,
     "        return Math.max(0f, Math.min(1f, elapsed / Math.max(duration, 1e-6f)));\n",
     "        return Math.max(0f, elapsed);\n"),

    ("*TimedPhotonFxDrivesTest*",
     "a drive is pushed with the whole scratch rather than its own width",
     DRIVE,
     "                && fx.drive(object, property, sample(progress, out), channels.length);\n",
     "                && fx.drive(object, property, sample(progress, out), out.length);\n"),

    ("*FxPropertyDriveTest*",
     "an unfinished row is guessed at instead of skipped",
     DRIVE,
     "        return !object.isEmpty() && !property.isEmpty() && channels.length > 0;\n",
     "        return channels.length > 0;\n"),

    ("*TimedPhotonFxDrivesTest*",
     "the sampling room never grows for a drive wider than a vector",
     TIMED,
     "                channelScratch = new float[drive.channelCount()];\n",
     ""),

    ("*PreviewFxTimelineTest*",
     "a driven window is pushed once instead of walked tick by tick",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/PreviewFxTimeline.java",
     "        if (driven.isEmpty()) {\n",
     "        if (!driven.isEmpty()) {\n"),

    ("*PreviewFxTimelineTest*",
     "a window that animates something says it does not, so the replay batches its ticks",
     TIMED,
     "        return !drives.isEmpty();\n",
     "        return false;\n"),

    ("*FxPropertyDriveTest*",
     "the channels are handed out by reference by the accessor",
     DRIVE,
     "        return channels.clone();\n",
     "        return channels;\n"),

    ("*FxPropertyDriveTest*",
     "the channels a record was built from are held by reference",
     DRIVE,
     "        channels = channels == null ? new ClipCurve[0] : channels.clone();\n",
     "        channels = channels == null ? new ClipCurve[0] : channels;\n"),

    # ---- the one conversion between the notify's 0..1 and the timeline's seconds (doc 27 §10.4)
    ("*FxDriveChannelTest*",
     "a drive's keys are read as seconds rather than as progress",
     CHANNEL,
     "            keys.add(new KeyedDocument.Key(start + times[k] * length, new float[]{value},\n",
     "            keys.add(new KeyedDocument.Key(times[k], new float[]{value},\n"),

    ("*FxDriveChannelTest*",
     "a dragged key is written back as seconds rather than as progress",
     CHANNEL,
     "            float at = Math.max(0f, Math.min(1f, (key.time() - start) / length));\n",
     "            float at = Math.max(0f, Math.min(1f, key.time()));\n"),

    ("*FxDriveChannelTest*",
     "a tangent crosses the two time axes unconverted",
     CHANNEL,
     "            float in = cubic ? values[k * 3] / length : 0f;\n",
     "            float in = cubic ? values[k * 3] : 0f;\n"),

    ("*FxDriveChannelTest*",
     "a channel writes over a curve it never read",
     CHANNEL,
     "        if (drive == null || channelIndex >= drive.channelCount() || keys.isEmpty()\n"
     "                || drive.channel(channelIndex) != pulled) {\n",
     "        if (drive == null || channelIndex >= drive.channelCount() || keys.isEmpty()) {\n"),

    ("*FxDriveChannelTest*",
     "a window that has moved is never read again",
     CHANNEL,
     "        if (source == pulled && start == builtStart && length == builtLength) {\n",
     "        if (source == pulled) {\n"),

    ("*FxDriveChannelTest*",
     "the keys are never written back out to the notify",
     KEYED,
     "        for (ExternalChannel channel : external.values()) {\n            channel.push();\n        }\n",
     ""),

    ("*FxDriveChannelTest*",
     "a key may be dragged outside the window it is authored across",
     KEYED,
     "        float at = channel.clampTime(newTime);\n",
     "        float at = Math.max(0f, newTime);\n"),

    ("*FxDriveChannelTest*",
     "a key may be INSERTED outside the window, onto the boundary key it then overwrites",
     KEYED,
     "        if (Math.abs(at - time) > TIME_EPSILON) {\n            return null;\n        }\n",
     ""),

    ("*FxDriveChannelTest*",
     "a channel that must hold a value may be emptied",
     KEYED,
     "        if (channel.keys.size() <= channel.minKeys() || !channel.keys.remove(key)) return false;\n",
     "        if (!channel.keys.remove(key)) return false;\n"),

    ("*FxDriveChannelTest*",
     "the row hands out a fresh channel object every time it is asked",
     KEYED,
     "        ExternalChannel existing = external.get(key);\n        if (existing != null) {\n            return (T) existing;\n        }\n",
     ""),

    ("*PreviewFxTimelineTest*",
     "a scrubbed window is replayed as if it had just opened",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/PreviewFxTimeline.java",
     "            out.add(new Spawn(item.time(), plays, item.id(), item.isState()\n"
     "                    ? TimedPhotonFxNotify.progressAt(target - item.time(), item.duration()) : 0f,\n"
     "                    item.isState() ? item.duration() : 0f));\n",
     "            out.add(new Spawn(item.time(), plays, item.id(), 0f,\n"
     "                    item.isState() ? item.duration() : 0f));\n"),

    # ⚠️ The half a viewport cannot show on its own: an edit moves nothing on the timeline, so a
    # scrub that only watches the playhead goes on showing the old effect for a notify the author has
    # just dragged, retargeted or deleted. That was the reported bug.
    ("*PreviewFxTimelineTest*",
     "an edit at an unmoved playhead is not a change",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/PreviewFxTimeline.java",
     "        return simVersion != documentVersion || Math.abs(playhead - simTime) > EPSILON;\n",
     "        return Math.abs(playhead - simTime) > EPSILON;\n"),

    # ⚠️ The door the reported bug came in by: a gizmo drag and every Details row write the notify's
    # own fields and then call this, and nothing else — no other document method is involved. The
    # uitest watches the whole chain (es_montage_editor §10 edits a notify in place and the preview
    # follows); this pins the door itself.
    ("*MontageDocumentTest*",
     "an in-place edit of a notify never reaches the document",
     LIST,
     "    public void notifyEdited() {\n        touched.run();\n    }\n",
     "    public void notifyEdited() {\n    }\n"),

    ("*PreviewFxTimelineTest*",
     "a scene that has never been replayed counts as up to date",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/PreviewFxTimeline.java",
     "        return simVersion != documentVersion || Math.abs(playhead - simTime) > EPSILON;\n",
     "        return simVersion > 0 && simVersion != documentVersion || Math.abs(playhead - simTime) > EPSILON;\n"),

    # ---- Play Rate (doc 27 §9.14): the notify's own rate, times the montage's when asked
    ("*PhotonFxPlayRateTest*",
     "the animation's rate is ignored even when the switch is on",
     NOTIFIES,
     "        return rate * animationRate(ctx);\n",
     "        return rate;\n"),

    ("*PhotonFxPlayRateTest*",
     "the animation's rate is applied whether or not the switch is on",
     NOTIFIES,
     "        if (!notify.followsAnimationRate()) {\n            return rate;\n        }\n",
     "        if (false) {\n            return rate;\n        }\n"),

    ("*PhotonFxPlayRateTest*",
     "a backwards montage plays its FX backwards, which is not a rate",
     NOTIFIES,
     "        return instance == null ? 1f : Math.abs(instance.playRate());\n",
     "        return instance == null ? 1f : instance.playRate();\n"),

    ("*PhotonFxPlayRateTest*",
     "an id no instance answers to reads as some other montage's rate",
     NOTIFIES,
     "        MontageInstance instance = montages.instance(id);\n",
     "        MontageInstance instance = montages.instances().isEmpty() ? null : montages.instances().get(0);\n"),

    ("*PhotonFxPlayRateTest*",
     "a negative Play Rate is kept instead of being clamped to frozen",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/TimedPhotonFxNotify.java",
     "    public void setPlayRate(float playRate) {\n        this.playRate = Math.max(0f, playRate);\n    }\n",
     "    public void setPlayRate(float playRate) {\n        this.playRate = playRate;\n    }\n"),
]


# GameTest-only: (label, path, old, new). Each entry is one full runGameTestServer (~2 min).
GAMETEST_MUTATIONS = [
    ("the ABP component's afterFrame never dispatches",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     "    public void afterFrame(float deltaSeconds) {\n        if (!frameDispatchPending) {\n            return;\n        }\n",
     "    public void afterFrame(float deltaSeconds) {\n        if (true) {\n            return;\n        }\n"),

    # doc 27 §9.8: a server tree demotes a client-only kind to an UnknownComponent, whatever the
    # registry holds — the integrated server shares the client's (ClientOnlyComponentGameTest).
    # es_fx_player_world is the end-to-end: against this mutant its server-side check went red.
    ("the server tree keeps the client's kind",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/PrefabInstance.java",
     "        if (host != null && !host.level().isClientSide()) {\n            demoteClientOnly(root);\n        }\n",
     ""),

    # doc 27 §9.6: the host matrix at the frame's position, not the tick's (HostToWorldGameTest)
    ("the host matrix ignores the frame and sits on the tick",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/PrefabInstance.java",
     # re-anchored after the collision origin landed: the translation is now measured from an
     # origin and spans three lines, so the old anchor stopped matching (a drifted anchor is a
     # false positive in verify_no_mutations, not a passing mutation)
     "        net.minecraft.world.phys.Vec3 at = host.getPosition(partialTicks);\n"
     "        dest.translation((float) (at.x - originX), (float) (at.y - originY),\n"
     "                (float) (at.z - originZ));\n"
     "        dest.rotate(IESEntity.of(host).esOrientation(partialTicks, new Quaternionf()));\n",
     "        dest.translation((float) (host.getX() - originX), (float) (host.getY() - originY),\n"
     "                (float) (host.getZ() - originZ));\n"
     "        dest.rotate(IESEntity.of(host).esOrientation(1f, new Quaternionf()));\n"),
]


# uitest-only: (label, path, old, new). Each entry is one `es_montage_editor` (~75 s).
#
# ⚠️ These three are the pushes no headless suite can reach: whether the rate actually arrives at
# Photon. The JUnit table above proves the arithmetic, and would stay green with every one of them
# deleted — the uitest reads the FX runtime's own root time scale (PhotonFxInstance.appliedRate),
# which is the far side of the bridge.
UITEST_MUTATIONS = [
    ("the rate never reaches Photon (the runtime is never told)",
     "src/main/java/com/lowdragmc/entitystudio/client/fx/PhotonFxInstance.java",
     "        FXRuntime runtime = executor == null ? null : executor.getRuntime();\n"
     "        if (runtime != null) {\n            runtime.setRate(playRate);\n        }\n",
     "        FXRuntime runtime = executor == null ? null : executor.getRuntime();\n"
     "        if (runtime == null) {\n            runtime.setRate(playRate);\n        }\n"),

    ("the scrub replay spawns its copies at full speed",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/PreviewFxScrub.java",
     "                    replayed.setPlayRate(plays.playRate());\n",
     ""),

    ("the window pushes the rate only at its spawn, not every tick",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/TimedPhotonFxNotify.java",
     "        running.instance.setPlayRate(PhotonFxNotifies.rateFor(ctx, this));\n",
     ""),

    # doc 27 §9.15: a bone-less FX hangs off the body, and the body is what root motion moves —
    # the montage preview used to answer previewRoot here, which never moves, so a replayed FX sat
    # at the tree's origin while a played one travelled
    ("the montage preview calls the unmoving tree root the body",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/montage/MontagePreviewPanel.java",
     "    public ESObject body() {\n        return host != null ? host : previewRoot;\n    }\n",
     "    public ESObject body() {\n        return previewRoot;\n    }\n"),

    # doc 27 §10.5: a scrub reconstructs a moment, so what the window animates has to be pushed
    # once at the progress the playhead implies — there is no elapsed time to push it from
    ("the scrub replay leaves the animated properties at their authored values",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/PreviewFxScrub.java",
     "                    spawn.effect().pushDrives(replayed, progress);\n",
     ""),

    ("a scrubbed window is replayed as if it had just opened",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/PreviewFxTimeline.java",
     "            out.add(new Spawn(item.time(), plays, item.id(), item.isState()\n"
     "                    ? TimedPhotonFxNotify.progressAt(target - item.time(), item.duration()) : 0f,\n"
     "                    item.isState() ? item.duration() : 0f));\n",
     "            out.add(new Spawn(item.time(), plays, item.id(), 0f,\n"
     "                    item.isState() ? item.duration() : 0f));\n"),

    # doc 27 §10.2.1: a COLOR slot is a gradient of stops on Photon's timeline — its channelCount()
    # is 0 and its apply(target, float[]) is an empty method — so a colour drive samples Photon's own
    # colour function and writes it through ColorPropertyType's own door
    ("a colour is written through the applier that does nothing with channels",
     "src/main/java/com/lowdragmc/entitystudio/client/fx/PhotonFxInstance.java",
     "            color.applyFunction(target, colorOf(values, channels));\n",
     "            color.apply(target, values);\n"),

    ("a colour drive samples its gradient where the window opened rather than where it is",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/FxColorDrive.java",
     "        HDRColor sampled = sample(progress);\n",
     "        HDRColor sampled = sample(0f);\n"),

    # doc 27 §10.3: LDLib2 binds a control to the instance it was built from, and a retarget hands
    # back a new drive — a row that is not rebuilt keeps Photon's colour control on the discarded one
    ("a retargeted colour row keeps the control bound to the drive it discarded",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/TimedPhotonFxNotify.java",
     "        if (before != after) {\n",
     "        if (before.getClass() != after.getClass()) {\n"),

    # doc 27 §10.3: a freshly bound row holds the FX's OWN value, so adding one changes nothing
    ("a freshly bound row seeds itself with zero rather than the FX's authored value",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/TimedPhotonFxNotify.java",
     "        return FxPropertyDrive.seeded(object, to, authored,\n",
     "        return FxPropertyDrive.seeded(object, to, new float[authored.length],\n"),

    # doc 27 §10.4: one scratch buffer serves every drive of a window, so a width that does not match
    # the property must be refused whole rather than written in part
    ("a drive of the wrong width is written in part instead of refused",
     "src/main/java/com/lowdragmc/entitystudio/client/fx/PhotonFxInstance.java",
     "        if (type.channelCount() != channels) {\n",
     "        if (type.channelCount() > channels) {\n"),

    # doc 27 §10.2.1: the tag says which kind of drive it is, and only a colour one may be read by
    # FxColorDrive — a colour that lost its kind comes back as a numeric drive with no channels
    ("a saved colour animation does not say it is one",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/FxColorDrive.java",
     "        tag.putString(KIND, COLOR_KIND);\n",
     ""),

    ("a row that names nothing yet still gets a track of its own",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/clip/timeline/FxDriveTrack.java",
     "                if (drives.get(i) instanceof FxPropertyDrive curves && curves.channelCount() > 0) {\n",
     "                if (drives.get(i) instanceof FxPropertyDrive curves) {\n"),

    ("an HDR colour loses the intensity Photon keeps beside it",
     "src/main/java/com/lowdragmc/entitystudio/client/notify/FxColorDrive.java",
     "        if (channelCount() > FxPropertyTypes.COLOR_CHANNELS) {\n"
     "            out[FxPropertyTypes.COLOR_CHANNELS] = sampled.getIntensity();\n        }\n",
     ""),

    # ⚠️ No entry for "a picker opens on the last query's candidates": that fix is in LDLib2's own
    # SearchComponent.show() (2.2.39.7) and this tool only mutates files under src/. The claim is
    # asserted in es_montage_editor §10, and it was measured against the unfixed widget — one
    # candidate, the entry matching the value already chosen.

    ("the montage's timeline offers no row for what a window animates",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/montage/MontageTimelineView.java",
     "            notifyLanes.add(new NotifyLane(lane, trackNames.get(lane),\n"
     "                    FxDriveTrack.rowsOf(document, lane)));\n",
     "            notifyLanes.add(new NotifyLane(lane, trackNames.get(lane), List.of()));\n"),
]


def run_uitest(_entry=None):
    """One `es_montage_editor` through the PARALLEL runner; None when it passed (SURVIVED).

    ⚠️ Through runParTest and not a bare `runClient -PldTest=…`: the two runners disagree, and the
    one the suite is verified with is the one a sweep has to use (see tools/mutate_preview_stats.py,
    where a direct run's baseline failed on a step nine sections from anything it touched).

    ⚠️⚠️ <b>Only `es_montage_editor` runs here</b>, so every entry in UITEST_MUTATIONS has to be
    killable in that scenario. A claim asserted only in `es_notify_tracks` would be reported as
    SURVIVED however well it is covered — or, worse, be read as "no test covers it". Add the
    assertion to this scenario, or run that one by hand for the entry.
    """
    proc = subprocess.run(
        launcher() + ["runParTest", "verifyParTest", "-PldTest=es_montage_editor",
                      "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                      "--console=plain"],
        capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=1800)
    text = proc.stdout + proc.stderr
    if compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = pathlib.Path("build/ldlib2-uitest-par/shard0/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "status    : PASS" in said:
        return None
    lines = [line.strip() for line in said.splitlines() if "[FAIL]" in line or "[ERR ]" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_uitest(only=None):
    table = select(UITEST_MUTATIONS, only, 0)
    if not table:
        print("no uitest mutation label contains", repr(only))
        return
    fails = run_uitest()
    if fails:
        print("ABORTED: es_montage_editor does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    sweep(table, run_uitest, lambda entry: entry)


def launcher():
    # ⚠️ by ABSOLUTE PATH: this machine sets NoDefaultCurrentDirectoryInExePath=1, so
    # `cmd /c gradlew.bat` does not look in the working directory and the RUN fails, which
    # reads as "every mutation was killed" — the baseline check in main() is the other guard
    bat = pathlib.Path("gradlew.bat")
    return ["cmd", "/c", str(bat.resolve())] if bat.exists() else ["bash", "gradlew"]


#: How every runner here reads a build's output.
#:
#: ⚠️ **UTF-8 with replacement, not ``text=True``.** ``text=True`` decodes with the system locale,
#: which on this machine is cp1252 — and a Gradle run whose output contains one byte cp1252 has no
#: character for (a stack trace, a log line with an em dash, a test name with an arrow) makes
#: ``subprocess.run`` hand back ``stdout=None`` **without raising**. The runner then crashes on
#: ``proc.stdout + proc.stderr`` mid-sweep, or — worse, if it happened to be guarded — reads an
#: empty verdict and calls every mutation killed. Cost an MP sweep to find.
DECODE = {"encoding": "utf-8", "errors": "replace"}


def compile_failed(text):
    return any("Compilation failed" in line or ("error:" in line and ".java" in line)
               for line in text.splitlines())


def run_gametests():
    proc = subprocess.run(launcher() + ["runGameTestServer", "--console=plain", "-q"],
                          capture_output=True, timeout=1800, **DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    if proc.returncode == 0 and "required tests passed" in text:
        return None
    fails = [line.strip() for line in text.splitlines() if "required tests failed" in line or "FAILED" in line]
    return fails[:5] or ["(build failed for another reason — read the output)"]


def run_tests(suites):
    command = launcher()
    patterns = suites if isinstance(suites, list) else [suites]
    args = ["test"]
    for pattern in patterns:
        args += ["--tests", pattern]
    proc = subprocess.run(command + args + ["--console=plain", "-q"], capture_output=True,
                          timeout=900, **DECODE)
    if proc.returncode == 0:
        return None
    output = (proc.stdout or "") + (proc.stderr or "")
    lines = output.splitlines()
    # ⚠️ a mutation that does not COMPILE also fails the build, and that is not a kill: the tests
    # never ran. Tell the two apart, or a sweep of typos reads as a clean sweep.
    if compile_failed(output):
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
        # Text mode on purpose: the checkout is autocrlf, so the file on disk is CRLF while every
        # anchor in a table is written with \n. Universal newlines make the two meet; bytes would
        # not, and every entry would read as "no longer applies".
        original = target.read_text(encoding="utf-8")
        if old not in original:
            print(f"SKIPPED    {label}  <- mutation no longer applies, update this script")
            continue
        # ⚠️ An anchor found more than once used to be replaced at its FIRST occurrence, which is
        # wherever the file happens to repeat the line first — another method, as often as not. The
        # mutation then lands somewhere the tests have no reason to notice, survives, and reads
        # exactly like a test that does not test (doc 42 P2: a loop header ESObject has six of).
        occurrences = original.count(old)
        if occurrences > 1:
            print(f"AMBIGUOUS  {label}  <- the anchor is in the file {occurrences} times; "
                  "anchor it on something only the intended place has")
            survived.append(label + " (ambiguous)")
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
    """The argument after ``flag``, or None when the flag is absent or last on the line."""
    import sys
    if flag not in sys.argv:
        return None
    value = sys.argv.index(flag) + 1
    return sys.argv[value] if value < len(sys.argv) else None


def select(table, only, label_index):
    """--only a,b,c: the entries whose label (at ``label_index`` — the JUnit tables name a suite
    first) contains one of the comma-separated pieces; None takes the whole table. Shared by the
    sweeps that borrow this module's runners."""
    if only is None:
        return list(table)
    pieces = only.split(",")
    return [entry for entry in table if any(p in entry[label_index] for p in pieces)]


def main_gametest(only=None):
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


def main(only=None):
    # ⚠️ The unmutated suites first. A harness whose runs fail for a reason of their own
    # reports every mutation as "killed" — which is what an earlier sweep did for a whole outing.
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
    import sys
    only = argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
