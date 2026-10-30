package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagAddedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagRemovedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputPressTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputReleaseTask;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.core.movement.MoveInputField;
import com.lowdragmc.entitystudio.runtime.notify.ComboWindowNotify;
import com.lowdragmc.entitystudio.runtime.notify.InputLockWindowNotify;
import com.lowdragmc.entitystudio.runtime.notify.SteeredBy;
import com.lowdragmc.entitystudio.runtime.notify.TagWindowNotify;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SequenceNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.flow.SelectNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.action.WorldEffectNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.string.MatchesNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.SubgraphNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>What a combo character's abilities are made of</b> — the pieces its block, its reactions and whatever else of it
 * is an ability playing a montage are built from, shared by the two characters ({@link AresWitherQueenExample},
 * {@link SnowSwordExample}); their moves are boxes of combo graphs (doc 57 §11), and only the windows those montages
 * carry come from here ({@link #namedComboWindow}, {@link #lockWindow}).
 *
 * <p>Each character writes its own ability graphs out of these, because what one may do besides play
 * differs (an aim, a heal, a buff); how it <b>waits its turn</b> ({@link #waitBehind}), how its
 * {@code starting} tag bridges the frame before its window opens ({@link #windowOpens}), and how it gives back what
 * it holds however it ends ({@link #letGo}) are the same mechanism for every one of them — see {@code AresMoves},
 * "Who waits for whom", for why each piece is the shape it is. What its montage holds the body to — no jumping
 * while it swings, moving walks out of its recovery — is the montage's own Input Lock Window ({@link #lockWindow}).
 */
final class ComboGraphs {

    private ComboGraphs() {
    }

    /**
     * The ability graphs' variables: whether this run still waits its turn — and holds its marker, if it has one — and
     * whether it holds each loose tag it takes — its {@code starting} tag, a flight, a raised block — so that On End
     * gives back exactly what is still held, however the run ended.
     */
    static final String QUEUED_VAR = "queued";
    static final String STARTING_VAR = "starting";
    static final String FLYING_VAR = "flying";
    static final String BLOCKING_VAR = "blocking";
    /**
     * Whether {@link #aim} set this play a warp target — and so whether the play hands the facing to its warp windows
     * ({@link #aimedTurn}). Not a tag: nothing outside the run asks.
     */
    static final String AIMED_VAR = "aimed";

    /**
     * <b>How a run waits its turn</b>: behind whatever is held under {@code behind}; holding
     * {@code marker} while it waits, so that what comes after knows it is there; and holding
     * {@code starting} from the moment it goes until its own committed window has opened — null for
     * a block, which has none. See {@code AresMoves}, "Who waits for whom".
     *
     * <p>A reaction's has no {@code behind} and no {@code marker}: it does not wait ({@link #reaction}).
     */
    record Turn(@Nullable String behind, @Nullable String marker, @Nullable String starting) {

        /**
         * A reaction's: it goes at once, holding {@code starting} until its window opens. What it may not
         * cut refuses it at the gate; what it may, it cancels as it starts.
         */
        static Turn reaction(String starting) {
            return new Turn(null, null, starting);
        }

        boolean waits() {
            return behind != null;
        }
    }

    // ---- writing ----

    /**
     * Writes one of a character's assets into its folder — and takes out of the library's own folder the
     * copy an earlier version of the example left there under the same name, so the library does not
     * list it twice. Exactly that name: nothing else in {@code global} is touched.
     */
    static <T> String write(Resource<T> resource, String folder, String name, T value) {
        var library = ResourceFolders.library(resource);
        if (library != null) {
            var left = library.createSubPath(name);
            if (library.hasResource(left)) {
                library.removeResource(left);
            }
        }
        return CharacterExample.writeAsset(ResourceFolders.folder(resource, folder), name, value);
    }

    static String writeAbility(String folder, String name, CompoundTag graph, AbilitySettings settings) {
        // ⚠️ Through AbilityCodec: an es_ability's payload wraps its graph so the gates sit beside it
        return write(AbilityResource.INSTANCE, folder, name, AbilityCodec.write(AbilityDef.of("", graph, settings)));
    }

    /**
     * <b>The clip as an editable copy that offers root motion</b> — whether or not its root travels.
     *
     * <p>{@link CharacterExample#offeringRootMotion} leaves a clip with no travel where it is; this one
     * does not, because every move should <b>own the body</b> while it plays: a lunge carries it, and a
     * stance that goes nowhere holds it where it stands against the keys, as Unreal's root-motion montage
     * of an in-place sequence does.
     */
    static String rooted(String folder, String assetName, String ref) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        if (clip == null || clip.enableRootMotion()) {
            return ref;
        }
        return CharacterExample.copiedFrom(ref,
                write(ClipResource.INSTANCE, folder, assetName, clip.withRootMotionEnabled(true)));
    }

    // ---- montages ----

    static NotifyEvent tagWindow(float start, float length, String tag, int track) {
        return NotifyEvent.state(0, start, Math.max(0.05f, length), track, new TagWindowNotify(GameplayTag.of(tag)));
    }

    /** <b>A combo window named {@code name}</b> over {@code start}…{@code end}, montage seconds — what a way on names. */
    static NotifyEvent namedComboWindow(float start, float end, String name, int track) {
        return NotifyEvent.state(0, start, Math.max(0.05f, end - start), track, ComboWindowNotify.named(name));
    }

    /**
     * <b>A move's Input Lock Window</b>, over its committed part — {@code start} to {@code end}: {@code fields} held
     * back while it swings ("攻击的时候不可以一边打一边跳"), on the bodies {@code steeredBy} says, and once it has passed,
     * moving ends the move — walking out of the tail of the swing (Move Ends It After), which every move's script
     * used to listen for itself.
     *
     * <p>⚠️ <b>Not the walk</b>, in these characters: a move's root motion already overrides it, and the push under a
     * swing is what steers it with the camera ({@code orientRotationToMovement} off) and what a move waiting its turn
     * aims along as it starts ({@link #aim}) — taken out of the request, the move that was waiting aimed straight
     * ahead.
     */
    static NotifyEvent lockWindow(float start, float end, int track, List<MoveInputField> fields,
                                  SteeredBy steeredBy) {
        return NotifyEvent.state(0, start, Math.max(0.05f, end - start), track,
                new InputLockWindowNotify(fields, true).setSteeredBy(steeredBy));
    }

    /** Ids 1..n in list order — unique within the montage, which is all a notify's id promises. */
    static NotifyEvent[] numbered(List<NotifyEvent> notifies) {
        NotifyEvent[] out = new NotifyEvent[notifies.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = notifies.get(i).withId(i + 1);
        }
        return out;
    }

    // ---- gates ----

    /**
     * Unreal's defaults — predicted on the owner's client — with the retrigger switch chosen, on one instance kept for
     * the grant ({@code InstancedPerActor}): a move runs once at a time, and a second press while it runs is refused —
     * or restarts it, where {@code restarts} — rather than starting a second run beside it, which Unreal's default
     * Per Execution would.
     */
    static AbilityNetSettings net(boolean restarts) {
        return new AbilityNetSettings(NetExecutionPolicy.LOCAL_PREDICTED, NetSecurityPolicy.CLIENT_OR_SERVER,
                true, restarts, false, InstancingPolicy.INSTANCED_PER_ACTOR);
    }

    /**
     * <b>A reaction's gates</b>: started by the event a guard script sends, <b>on the server</b> — which
     * alone knows a blow landed — and on the player's client after it ({@link NetExecutionPolicy#SERVER_INITIATED},
     * Unreal's {@code ServerInitiated}: the server runs it and tells the client to run it too, so the player
     * sees their own reaction, with the event that started it). Refused under {@code refuses}; cancelling
     * {@code cuts} as it starts; holding {@code owned} while it runs, or nothing.
     */
    static AbilitySettings reactionSettings(String abilityTag, String event, List<String> refuses,
                                            List<String> cuts, @Nullable String owned, boolean restarts) {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(abilityTag)),
                refuses.isEmpty() ? null : new GameplayTagRequirements(new GameplayTagContainer(),
                        GameplayTagContainer.ofNames(refuses), null),
                owned == null ? null : GameplayTagContainer.ofNames(List.of(owned)),
                cuts.isEmpty() ? null : GameplayTagContainer.ofNames(cuts),
                null, "", "", null,
                List.of(AbilityTrigger.onEvent(event)),
                new AbilityNetSettings(NetExecutionPolicy.SERVER_INITIATED, NetSecurityPolicy.CLIENT_OR_SERVER,
                        true, restarts, false, InstancingPolicy.INSTANCED_PER_ACTOR));
    }

    // ---- the mechanism every move shares ----

    /**
     * <b>Waiting its turn</b>, and taking it:
     *
     * <pre>
     * queued = true ─► Add Loose Gameplay Tag(marker) ─► Wait Tag Removed(behind — keeps listening)
     *   ─► Branch(queued) ─► Branch(Has Matching Gameplay Tag(behind))
     *        ─no─► [Add Loose Gameplay Tag(starting) ─► starting = true]
     *   ─► Remove Loose Gameplay Tag(marker) ─► queued = false ─► Commit ─► Branch(committed)
     * </pre>
     *
     * The returned branch's true side goes on to play; its false side cancels — a cost or a cooldown
     * that has gone since the press refuses it here.
     *
     * <p>⚠️ <b>It asks again before it goes, and goes on listening if the answer is no.</b> A removal is
     * told to every waiter in turn — the last to start waiting first, as Unreal's broadcast goes — with the
     * count it had when it happened, so with a dodge and a move both waiting for a skill, whichever is told
     * second is told "gone" after the other has taken its turn and put its {@code starting} tag there. Going
     * on that answer, a move cut the dodge on its first frame. The wait keeps listening
     * ({@code Only Trigger Once} off, Unreal's default) and {@code queued} says whether this run still wants
     * the answer; the next removal that is real lets it go.
     *
     * <p>⚠️ <b>Its {@code starting} tag goes on before its marker comes off</b>: the marker is what a
     * waiting move is behind too, and between the two nothing would be held.
     *
     * <p>A turn with no marker waits without one: nothing else asks whether it is waiting.
     */
    static NodeModel waitBehind(CustomGraphModelImpl model, NodeModel from, String fromPin, Turn turn,
                                Map<String, VariableDeclarationModelBase> flags, float x, float y) {
        // ⚠️ the flag before the marker: what the marker going on sets off may cancel this run, and its On End gives the
        // marker back only if the flag says it is held — the other way round it stayed held for good
        NodeModel mark = setFlag(model, from, fromPin, QUEUED_VAR, true, x, y);
        if (turn.marker() != null) {
            NodeModel hold = looseTag(model, true, turn.marker(), x + 240, y);
            wire(model, mark, "next", hold, "trigger");
            mark = hold;
        }
        NodeModel wait = addFunction(model, WaitGameplayTagRemovedTask.class, "waitGameplayTagRemove",
                new Vector2f(x + 480, y));
        setInputConstant(wait, "tag", turn.behind());
        wire(model, mark, "next", wait, "trigger");
        NodeModel waiting = addNode(model, BranchNode.class, new Vector2f(x + 720, y));
        wire(model, wait, "removed", waiting, "in");
        model.createWire(port(waiting, "cond", true),
                model.createVariableNode(flags.get(QUEUED_VAR), new Vector2f(x + 480, y + 160), null, null)
                        .getOutputPort());
        NodeModel stillHeld = hasTag(model, turn.behind(), x + 720, y + 160);
        NodeModel clear = addNode(model, BranchNode.class, new Vector2f(x + 960, y));
        wire(model, waiting, "trueExec", clear, "in");
        wire(model, stillHeld, MemberNodes.RESULT, clear, "cond");

        // what goes on: the starting tag taken, then the marker given back — each only where there is one
        NodeModel last = clear;
        String lastPin = "falseExec";
        if (turn.starting() != null) {
            NodeModel bridge = looseTag(model, true, turn.starting(), x + 1200, y);
            wire(model, last, lastPin, bridge, "trigger");
            last = setFlag(model, bridge, STARTING_VAR, true, x + 1440, y);
            lastPin = "next";
        }
        if (turn.marker() != null) {
            NodeModel release = looseTag(model, false, turn.marker(), x + 1680, y);
            wire(model, last, lastPin, release, "trigger");
            last = release;
            lastPin = "next";
        }
        NodeModel unmark = setFlag(model, last, lastPin, QUEUED_VAR, false, x + 1920, y);
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility", new Vector2f(x + 2160, y));
        wire(model, unmark, "next", commit, "trigger");
        NodeModel paid = addNode(model, BranchNode.class, new Vector2f(x + 2400, y));
        wire(model, commit, "next", paid, "in");
        wire(model, commit, MemberNodes.RESULT, paid, "cond");
        wire(model, paid, "falseExec", cancelAbility(model,
                new Vector2f(x + 2640, y + 160)), "trigger");
        return paid;
    }

    /**
     * <b>Its window opening lets the {@code starting} tag go</b> — off {@code from}'s {@code pin}, beside the play:
     *
     * <pre>
     * Wait Tag Added(window, once) ─► Remove Loose Tag(starting) ─► starting = false
     * </pre>
     *
     * Its window opening is what the {@code starting} tag was holding the place of. Walking out of what follows the
     * window is not here any more: the montage's Input Lock Window says it ({@link #lockWindow}, Move Ends It After),
     * for every move alike, with no script.
     */
    static void windowOpens(CustomGraphModelImpl model, NodeModel from, String pin, String window,
                            String starting, float x, float y) {
        NodeModel opened = addFunction(model, WaitGameplayTagAddedTask.class, "waitGameplayTagAdd",
                new Vector2f(x, y));
        setInputConstant(opened, "tag", window);
        setInputConstant(opened, "onlyTriggerOnce", true);
        wire(model, from, pin, opened, "trigger");
        NodeModel handed = looseTag(model, false, starting, x + 240, y);
        wire(model, opened, "added", handed, "trigger");
        setFlag(model, handed, STARTING_VAR, false, x + 480, y);
    }

    /**
     * {@code On End}'s share: {@code Branch(flag) → Remove Loose Tag(tag) → flag = false} off the sequence's
     * {@code out}th pin — a tag given back only if this run still holds it, however the run ended.
     *
     * <p>⚠️ The flag goes back down with the tag: a move is {@code InstancedPerActor} — one at a time, refused while it
     * runs — and so its graph's variables are still there the next time it starts. A flag left up would give back, at
     * the end of a run that never took the tag, the count another run holds.
     *
     * @return the flag's reset, whose {@code next} runs after it
     */
    static NodeModel letGo(CustomGraphModelImpl model, NodeModel sequence, int out,
                           VariableDeclarationModelBase flag, String tag, float x, float y) {
        NodeModel held = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, sequence, PortIds.out(out), held, "in");
        model.createWire(port(held, "cond", true),
                model.createVariableNode(flag, new Vector2f(x - 240, y + 120), null, null).getOutputPort());
        NodeModel remove = looseTag(model, false, tag, x + 240, y);
        wire(model, held, "trueExec", remove, "trigger");
        return setFlag(model, remove, flag.getName(), false, x + 480, y);
    }

    /** One bool per name, false until a run sets it — see {@link #QUEUED_VAR}. */
    static Map<String, VariableDeclarationModelBase> flags(CustomGraphModelImpl model, String... names) {
        Map<String, VariableDeclarationModelBase> flags = new LinkedHashMap<>();
        for (String name : names) {
            flags.put(name, (VariableDeclarationModelBase) model.createVariable(name, Boolean.class, false,
                    VariableKind.LOCAL));
        }
        return flags;
    }

    /**
     * The section a triggering event's magnitude names, out of {@code sections} in the order it counts
     * them from 0 — as {@code Select}s: {@code m < 0.5 ? s0 : m < 1.5 ? s1 : …}. Unreal's payload carries a
     * number, so a choice made where the press or the blow is known (the player's keys, the server's
     * guard) reaches the run that plays it as one.
     */
    static NodeModel sectionFromMagnitude(CustomGraphModelImpl model, List<String> sections, float x, float y) {
        NodeModel triggering = addFunction(model, AbilityActivation.class, "getTriggeringEventData",
                new Vector2f(x - 720, y));
        NodeModel event = GraphAuthoring.addBreak(model, GameplayEventData.class, new Vector2f(x - 480, y));
        wire(model, triggering, MemberNodes.RESULT, event, MemberNodes.STRUCT);
        NodeModel chosen = null;
        for (int i = sections.size() - 2; i >= 0; i--) {
            NodeModel below = addNode(model, LessThanNode.class, new Vector2f(x - 240, y + i * 120));
            wire(model, event, "eventMagnitude", below, "a");
            setInputConstant(below, "b", i + 0.5f);
            NodeModel select = addNode(model, SelectNode.class, new Vector2f(x, y + i * 120));
            setOption(select, "type", TypeHandles.STRING.getIdentification());
            wire(model, below, "out", select, "cond");
            setInputConstant(select, "ifTrue", sections.get(i));
            if (chosen == null) {
                setInputConstant(select, "ifFalse", sections.get(i + 1));
            } else {
                wire(model, chosen, "out", select, "ifFalse");
            }
            chosen = select;
        }
        return chosen;
    }

    // ---- the block ----

    /**
     * <b>The block</b>: up while the key is held; let go, it comes down, and the ability is over.
     *
     * <pre>
     * Activate ─► Sequence
     *   ├─► (wait its turn) ─► Add Loose Tag(blocking)
     *   │     ─► Play Montage And Wait(start → loop …, not stopped by the end) ─► End
     *   └─► Wait Input Release ─► Branch(block playing) ─► Jump To Section(end) ─► End Ability
     *                                             └ no ─► Cancel Ability
     * On End ─► Branch(queued) ─► Remove Loose Tag(its marker);  Branch(blocking) ─► Remove Loose Tag(blocking)
     * </pre>
     *
     * <p>⭐ Why a block is started by its input id and not by an event: {@code Wait Input Release} is
     * told on the server as well, so the server's copy jumps to the end at the same moment and everybody
     * watching sees it lowered. An event is heard only where it is sent.
     *
     * <p>⚠️ <b>Over as it is let go</b>, while its end section plays on — which is why its montage is
     * not stopped when it ends. Lowering is not blocking, so {@code blocking} goes with it; nothing is
     * held that a move would wait for; and pressing the key again starts a new block from its opening —
     * its parry — where an ability still running would only have been told the key went down. Unreal's
     * {@code AbilityLocalInputPressed} does not start a running spec again either
     * ({@code AbilitySystemComponent_Abilities.cpp:2793-2844}).
     *
     * <p>⭐ <b>Or, with a {@code walkOutEvent}, alive through its lowering</b> — the snow sword's (user's words,
     * 2026-10-03: "格挡完的后摇有点长，要站直了才能走路…可以和平a一样，可以取消后摇动画，直接走路"):
     * <pre>
     *   └─► Wait Input Release ─► Branch(block playing) ─► Jump To Section(end) ─► Remove Loose Tag(blocking)
     *         ─► Wait Input Press ─► Jump To Section(raise) ─► Add Loose Tag(blocking) ─► (Wait Input Release again)
     *   └─► Wait Gameplay Event(walk out, every one) ─► Branch(in its end) ─► End Ability — its montage with it
     *   Play Montage And Wait … On Blend Out ─► End Ability
     * </pre>
     * Walking out is the move keys' event, which the client sends: the client ends the ability, the server ends its
     * copy when it hears — and the montage, stopped when the ability ends, stops on both. (A move walks out of its
     * recovery by its montage's Input Lock Window instead — {@link #lockWindow}; the lowering is a section of a
     * looping montage, which a window that must be passed in full cannot follow.) The key pressed again while it lowers raises it again from {@code raiseSection}, its opening and
     * the parry in it, inside the same run: the press reaches a running spec as Unreal's does, and on the server too.
     * Without a {@code raiseSection} a press there reaches nothing — for a block another ability's press raises. Over
     * as the lowering blends itself out: from then a press starts a new block. A separate ability gated on a
     * "lowering" tag was tried and failed here: the server heard the walk out before its own montage had reached the
     * end, refused it, and played the lowering out under a body already walking away.
     *
     * <p>⚠️ <b>A {@code starting} tag of its turn's bridges the hand-over</b>, as a move's does: taken before its
     * marker comes off ({@link #waitBehind}) and given back once its montage is playing. Without it, a move waiting
     * behind the same skill was let go by the marker's removal, played — and was cut by the block in the same tick,
     * the reverse of "a move goes after it". With it, the move goes the moment the block is up, and cuts it.
     *
     * @param startSection where its montage starts, or null for the start — the opening, and the parry in it
     */
    static CompoundTag blockGraph(String montageRef, Turn turn, String blocking, String endSection) {
        return blockGraph(montageRef, turn, blocking, endSection, null, null, null);
    }

    static CompoundTag blockGraph(String montageRef, Turn turn, String blocking, String endSection,
                                  @Nullable String startSection) {
        return blockGraph(montageRef, turn, blocking, endSection, startSection, null, null);
    }

    /**
     * @param walkOutEvent the event that walks out of its lowering, or null for a block over as its key goes up
     * @param raiseSection where a press during the lowering raises it again from — its opening — or null for a press
     *                     there to reach nothing; with a walk out only
     */
    static CompoundTag blockGraph(String montageRef, Turn turn, String blocking, String endSection,
                                  @Nullable String startSection, @Nullable String walkOutEvent,
                                  @Nullable String raiseSection) {
        boolean walksOut = walkOutEvent != null;
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        Map<String, VariableDeclarationModelBase> flags = turn.starting() == null
                ? flags(model, QUEUED_VAR, BLOCKING_VAR) : flags(model, QUEUED_VAR, BLOCKING_VAR, STARTING_VAR);

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel fork = sequence(model, activate, "next", walksOut ? 3 : 2, 240, 0);
        NodeModel ready = waitBehind(model, fork, PortIds.out(1), turn, flags, 480, 0);
        NodeModel raise = looseTag(model, true, blocking, 2880, 0);
        wire(model, ready, "trueExec", raise, "trigger");
        NodeModel play = InputExample.playMontageAndWait(model,
                montageRef, 3360, 0);
        // over as its key goes up, the lowering plays on; alive through it, ending stops it — on both sides
        setInputConstant(play, "stopWhenAbilityEnds", walksOut);
        if (walksOut) {
            wire(model, guardMix(model, 3120, 240), "out", play, "rootMotionMixMode");
        }
        if (startSection != null) {
            setInputConstant(play, "startSection", startSection);
        }
        wire(model, setFlag(model, raise, BLOCKING_VAR, true, 3120, 0), "next", play, "trigger");
        if (turn.starting() != null) {
            // up: what was bridging the hand-over is let go
            NodeModel handed = looseTag(model, false, turn.starting(), 3600, -300);
            wire(model, play, "next", handed, "trigger");
            setFlag(model, handed, STARTING_VAR, false, 3840, -300);
        }
        wire(model, play, "onCompleted", endAbility(model,
                new Vector2f(3680, -120)), "trigger");
        wire(model, play, "onInterrupted", endAbility(model,
                new Vector2f(3680, 120)), "trigger");

        NodeModel released = addFunction(model, WaitInputReleaseTask.class, "waitInputRelease", new Vector2f(480, 600));
        setInputConstant(released, "testAlreadyReleased", true);
        wire(model, fork, PortIds.out(2), released, "trigger");
        NodeModel up = InputExample.montageFunction(model, "montageIsPlaying", montageRef, 480, 780);
        NodeModel lowering = addNode(model, BranchNode.class, new Vector2f(760, 600));
        wire(model, released, "onRelease", lowering, "in");
        wire(model, up, MemberNodes.RESULT, lowering, "cond");
        NodeModel lower = InputExample.montageFunction(model, "montageJumpToSection", montageRef, 1040, 560);
        setInputConstant(lower, "sectionName", endSection);
        wire(model, lowering, "trueExec", lower, "trigger");
        if (!walksOut) {
            wire(model, lower, "next", endAbility(model,
                    new Vector2f(1320, 560)), "trigger");
        } else {
            // lowering is not blocking
            NodeModel down = looseTag(model, false, blocking, 1320, 560);
            wire(model, lower, "next", down, "trigger");
            NodeModel unmarked = setFlag(model, down, BLOCKING_VAR, false, 1560, 560);
            if (raiseSection != null) {
                // pressed again as it lowers: up again from its opening, and let go of again
                NodeModel again = addFunction(model, WaitInputPressTask.class, "waitInputPress",
                        new Vector2f(1800, 560));
                setInputConstant(again, "testAlreadyPressed", false);
                wire(model, unmarked, "next", again, "trigger");
                NodeModel reraise = InputExample.montageFunction(model, "montageJumpToSection", montageRef,
                        2040, 560);
                setInputConstant(reraise, "sectionName", raiseSection);
                wire(model, again, "onPress", reraise, "trigger");
                NodeModel raisedAgain = looseTag(model, true, blocking, 2280, 560);
                wire(model, reraise, "next", raisedAgain, "trigger");
                NodeModel marked = setFlag(model, raisedAgain, BLOCKING_VAR, true, 2520, 560);
                wire(model, marked, "next", released, "trigger");
            }
            // ⚠️ over as the lowering blends itself out, not once it has: a jump finds no montage to move then, and a
            // press would raise a block with no pose. Over, the press starts a new one from its opening
            wire(model, play, "onBlendOut", endAbility(model, new Vector2f(3680, 360)), "trigger");

            // asking to move while it lowers ends it — its montage with it
            NodeModel asked = addFunction(model, WaitGameplayEventTask.class, "waitGameplayEvent",
                    new Vector2f(480, 960));
            setInputConstant(asked, "eventTag", walkOutEvent);
            setInputConstant(asked, "onlyTriggerOnce", false);
            wire(model, fork, PortIds.out(3), asked, "trigger");
            NodeModel where = InputExample.montageFunction(model, "montageGetCurrentSection", montageRef, 480, 1120);
            NodeModel inEnd = addNode(model, MatchesNode.class, new Vector2f(720, 1120));
            wire(model, where, MemberNodes.RESULT, inEnd, "in");
            setInputConstant(inEnd, "pattern", endSection);
            NodeModel walkOut = addNode(model, BranchNode.class, new Vector2f(960, 960));
            wire(model, asked, "eventReceived", walkOut, "in");
            wire(model, inEnd, "out", walkOut, "cond");
            wire(model, walkOut, "trueExec", endAbility(model, new Vector2f(1200, 960)), "trigger");
        }
        // let go before it was ever raised — still waiting behind a skill: there is nothing to lower
        wire(model, lowering, "falseExec", cancelAbility(model,
                new Vector2f(1040, 720)), "trigger");

        NodeModel after = sequence(model, addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 1200)),
                "next", turn.starting() == null ? 2 : 3, 240, 1200);
        letGo(model, after, 1, flags.get(QUEUED_VAR), turn.marker(), 480, 1200);
        letGo(model, after, 2, flags.get(BLOCKING_VAR), blocking, 480, 1440);
        if (turn.starting() != null) {
            letGo(model, after, 3, flags.get(STARTING_VAR), turn.starting(), 480, 1680);
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>A blow the block took, played on the block's own montage</b>: a jump to {@code toSection}, when
     * it is in {@code fromSection} — on the server, which decided the blow was blocked, and on the
     * player's client, which the server starts this on as well ({@link #reactionSettings}).
     *
     * <pre>
     * Activate ─► Branch(Montage Get Current Section(block) matches from)
     *               ├ yes ─► Montage Jump To Section(block, to) ─► End Ability
     *               └ no ──► End Ability
     * </pre>
     *
     * <p>⚠️ <b>An ability of its own, not a wait inside the block's.</b> The block is the client's
     * prediction and the blow is the server's knowledge: the server's copy of the block could hear it and
     * jump, but the player's would hear nothing — and the jump reaching it in the server's montage record
     * is taken for one already played, since the hit section leads back into the very loop it is in
     * ({@code MontageReplication}: a record naming the section before the one a copy is in is old news).
     *
     * <p>Only out of {@code fromSection}: the opening is a raise the hit was not drawn to follow — a blow
     * landing then is blocked all the same, it only does not reel — and one landing during the reel is
     * that reel.
     */
    static CompoundTag sectionJumpGraph(String montageRef, String fromSection, String toSection) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel where = InputExample.montageFunction(model, "montageGetCurrentSection", montageRef, 0, 200);
        NodeModel inLoop = addNode(model, MatchesNode.class, new Vector2f(280, 200));
        wire(model, where, MemberNodes.RESULT, inLoop, "in");
        setInputConstant(inLoop, "pattern", fromSection);
        NodeModel looping = addNode(model, BranchNode.class, new Vector2f(280, 0));
        wire(model, activate, "next", looping, "in");
        wire(model, inLoop, "out", looping, "cond");
        NodeModel reel = InputExample.montageFunction(model, "montageJumpToSection", montageRef, 560, -80);
        setInputConstant(reel, "sectionName", toSection);
        wire(model, looping, "trueExec", reel, "trigger");
        wire(model, reel, "next", endAbility(model,
                new Vector2f(840, -80)), "trigger");
        wire(model, looping, "falseExec", endAbility(model,
                new Vector2f(560, 120)), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- nodes ----

    /**
     * How every move looks for what to warp toward — see {@link #aimFunction}. What differs from move to move — its
     * montage, whose travel says where it would land; the track time that travel is read to, the end of its first warp
     * window; how far short of a target it stops, on the line back to the body, or where it stands if that is nearer —
     * is what each call gives the function ({@link #callAim}).
     *
     * @param target         the warp target a thing found is set as, stopped short of — its windows carry the body there
     * @param face           and the one the thing itself is set as — its windows face the body to it
     * @param way            the one the point a key asks for is set as, when nothing is found, facing the key's way —
     *                       its windows turn the body to that facing and carry it there
     * @param radius         how far from where it would land a target is looked for, blocks
     * @param giveUp         how far away a target may get before it is let go of, blocks
     * @param inputThreshold how much of a movement key counts as a direction asked for
     * @param aheadCone      how far from the body's facing a key may point and still count as no direction at all,
     *                       degrees — the key that walks it forward, which steers rather than aims
     */
    record Aim(String target, String face, String way, float radius, float giveUp, float inputThreshold,
               float aheadCone) {
    }

    /**
     * <b>The aim, written once</b> — a local subgraph of the ability's graph ({@link #aimFunction}), Unreal's function —
     * and the pins of a call of it ({@link #callAim}): its exec in and out, what is each move's own — the montage it reads
     * its travel off, where it should have landed by, how far short of a thing it stops — and what it gives back,
     * whether it found something to aim at ({@link #AIMED_VAR}).
     */
    record AimFunction(CustomGraphModelImpl inner, String in, String out, String montage, String landsBy,
                       String stopShort, String aimed) {
    }

    /** The aim function's own inputs, as its body reads them. */
    private record AimInputs(VariableDeclarationModelBase montage, VariableDeclarationModelBase landsBy,
                             VariableDeclarationModelBase stopShort) {
    }

    /**
     * <b>The aim, as a function of the ability's graph</b> — a local subgraph (Unreal's function), written once and
     * called by every move that aims ({@link #callAim}) with what is its own. It finds what the move's warp windows bend
     * its travel toward, looked for around <b>where it would land</b> — its own travel to its {@code landsBy}
     * ({@code Extract Root Motion From Animation}, Unreal's {@code UMotionWarpingUtilities}), laid along the way it is
     * going: the movement key's, or the body's facing with none held. A dash that flies six blocks looks six blocks out; a
     * step in place looks in front of the body. It gives back whether it set a target ({@link #AIMED_VAR}).
     *
     * <p>⭐ Once, not once per move: copied into every move's branch, the snow sword's moves graph was fifteen of these —
     * a thousand nodes, a megabyte, and an editor that stalled opening it.
     *
     * <pre>
     * in ─► Sequence ─1─► Remove Warp Target(target, face, way) ─► Extract Root Motion From Animation(montage, 0, lands by)
     *               ─► aimed = false ─► Add Switch Off Condition(target, face, way: give up past) — on every copy
     *          ─2─► Is Locally Controlled
     *                 yes: Branch(|Last Input Vector| > threshold AND Dot(key, facing) < cos(ahead cone))
     *                 yes: along the key  — Branch(Nearest Entity(where it lands, radius).found)
     *                                          yes: Add Or Update Warp Target From Entity(target, follow,
     *                                                   stop short: min(stop short, how far it is))
     *                                               ─► the same for face, no offset ─► aimed = true
     *                                          no:  Add Or Update Warp Target From Location And Yaw(way,
     *                                                   where it lands, To Rotation(key).yaw) ─► aimed = true
     *                 no:  along the facing — the same, but with nothing found it plays as drawn
     *          ─3─► out
     * where it lands = Position + Set Length(direction, |the extracted travel|)
     * </pre>
     *
     * <p>Unreal's own idiom, as the sword example's ({@code SwordInputExample.aim}): the ability sets the target before
     * the montage plays and the windows do the rest; the copy the body is steered from aims, and the server warps by
     * what that copy put in its requests (below).
     * ⚠️ The key with nothing found still sets a target — the point it would land at, that way, under its own name —
     * so the move goes the way it was asked to; the facing with nothing found sets none, and the move plays as drawn.
     * ⚠️ A key within the ahead cone is no direction: it walks the body forward, and with the mouse it steers the move —
     * a target set that way would pin the travel to the point first looked at, and the aimed play's lock would take the
     * steering.
     *
     * <p>⚠️⚠️ <b>Three names, because each wants its own window.</b> Unreal's {@code Facing} turns toward the target's
     * location ({@code RootMotionModifier.cpp:534-539}), and a target stopped short of a thing is a point between the
     * thing and the body ({@code :154-199}): faced, a thing nearer than the stop turns the body's back to it. So the
     * thing is faced under a name of its own, no offset; and the point a key asks for, which the body ends its travel
     * on, has no way to it at all there, so its window turns to the target's own facing instead. The stop is no
     * further than the thing already is: a thing in reach is struck where the body stands, not backed away from.
     *
     * <p>⚠️ <b>Not removed when the move ends</b>, only here, as the next aimed move begins, and by the give-up: a
     * chained move aims before the move it cuts has ended, so an On End that took the targets away would take the new
     * move's. A target left over from the last move does nothing — no window of a montage not playing reads it.
     *
     * <p>⭐ <b>Only the copy the body is steered from looks</b> — Unreal's way with an aim, whose result the server takes
     * rather than finding its own (doc 54 §10, the user's ruling of 2026-10-25, "客户端瞄、服务端用"). The steering
     * client's pick rides the request it simulated with, and is what the server warps by
     * ({@code MotionWarpingIntentBlock.hold}); a body no player steers is steered from the server, and looks there.
     * ⚠️ Each copy used to look for itself, and they picked two ways: the server read the last input of the client's
     * it had run, a tick behind, and had the enemy where it was rather than where the client drew it — measured, all
     * eight of a forty-five second fight's aim corrections. What a pick is let go of at — the give-up — is put on the
     * three names first, on every copy, and the server holds the client's pick to it.
     *
     * @return the function, added to {@code model}'s local subgraphs
     */
    static AimFunction aimFunction(CustomGraphModelImpl model, Aim aim) {
        CustomGraphModelImpl inner = (CustomGraphModelImpl) model.createLocalSubgraphInstance();
        model.addLocalSubgraph(inner);
        VariableDeclarationModelBase in = (VariableDeclarationModelBase) inner.createVariable("in",
                TypeHandles.EXECUTION_FLOW, null, VariableKind.INPUT);
        VariableDeclarationModelBase out = (VariableDeclarationModelBase) inner.createVariable("out",
                TypeHandles.EXECUTION_FLOW, null, VariableKind.OUTPUT);
        VariableDeclarationModelBase montage = (VariableDeclarationModelBase) inner.createVariable("montage",
                String.class, "", VariableKind.INPUT);
        VariableDeclarationModelBase landsBy = (VariableDeclarationModelBase) inner.createVariable("landsBy",
                float.class, 0f, VariableKind.INPUT);
        VariableDeclarationModelBase stopShort = (VariableDeclarationModelBase) inner.createVariable("stopShort",
                float.class, 0f, VariableKind.INPUT);
        VariableDeclarationModelBase aimed = (VariableDeclarationModelBase) inner.createVariable(AIMED_VAR,
                Boolean.class, false, VariableKind.OUTPUT);

        // in ─► Sequence(3) ─3─► out
        var entry = inner.createVariableNode(in, new Vector2f(-240, 0), null, null);
        NodeModel sequence = addNode(inner, SequenceNode.class, new Vector2f(0, 0));
        setOption(sequence, "outputs", 3);
        inner.createWire(port(sequence, "in", true), entry.getOutputPort());
        var exit = inner.createVariableNode(out, new Vector2f(2400, 600), null, null);
        inner.createWire(exit.getInputPort(), port(sequence, PortIds.out(3), false));
        aimBody(inner, sequence, aim, new AimInputs(montage, landsBy, stopShort), 0, 0);
        return new AimFunction(inner, in.getUid().toString(), out.getUid().toString(), montage.getUid().toString(),
                landsBy.getUid().toString(), stopShort.getUid().toString(), aimed.getUid().toString());
    }

    /**
     * A call of the aim function after {@code from}'s {@code fromPin}, with what is this move's own: its montage, the track
     * time its travel is read to (its first warp window's end), how far short of a thing it stops. What follows goes on
     * from the call's {@link AimFunction#out} pin; whether it aimed is its {@link AimFunction#aimed} pin.
     */
    static NodeModel callAim(CustomGraphModelImpl model, AimFunction aim, NodeModel from, String fromPin,
                             String montageRef, float landsBy, float stopShort, float x, float y) {
        NodeModel call = model.createNodeWithType(SubgraphNodeModel.class, "Aim", new Vector2f(x, y), null,
                node -> node.setLocalSubgraph(aim.inner()), SpawnFlags.DEFAULT);
        call.defineNode();
        setInputConstant(call, aim.montage(), montageRef);
        setInputConstant(call, aim.landsBy(), landsBy);
        setInputConstant(call, aim.stopShort(), stopShort);
        wire(model, from, fromPin, call, aim.in());
        return call;
    }

    /** The aim function's body, off {@code sequence}'s first two pins — see {@link #aimFunction}. */
    private static void aimBody(CustomGraphModelImpl model, NodeModel sequence, Aim aim, AimInputs inputs,
                                float x, float y) {
        NodeModel last = sequence;
        String lastPin = PortIds.out(1);
        String[] names = {aim.target(), aim.face(), aim.way()};
        for (int i = 0; i < names.length; i++) {
            NodeModel drop = addFunction(model, com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent.class,
                    "removeWarpTarget", new Vector2f(x + 240 * (i + 1), y - 120));
            setInputConstant(drop, "name", names[i]);
            wire(model, last, lastPin, drop, "trigger");
            last = drop;
            lastPin = "next";
        }

        // how far it would carry the body: the length of its travel to the end of its warp windows — with execution
        // pins, as Unreal's, so it runs in the line and what it answered is read after
        NodeModel travel = addFunction(model, com.lowdragmc.entitystudio.runtime.warp.MotionWarpings.class,
                "extractRootMotionFromAnimation", new Vector2f(x + 960, y - 120));
        model.createWire(port(travel, "animation", true),
                model.createVariableNode(inputs.montage(), new Vector2f(x + 720, y - 40), null, null).getOutputPort());
        setInputConstant(travel, "startTime", 0f);
        model.createWire(port(travel, "endTime", true),
                model.createVariableNode(inputs.landsBy(), new Vector2f(x + 720, y + 40), null, null).getOutputPort());
        wire(model, last, lastPin, travel, "trigger");
        NodeModel unaimed = setFlag(model, travel, AIMED_VAR, false, x + 1200, y - 120);
        NodeModel reach = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class,
                new Vector2f(x + 640, y + 600));
        wire(model, travel, MemberNodes.RESULT, reach, "in");

        // ⭐ Where each of the three is let go of, on every copy, before anything is looked for: the steering client's
        // own aim is held to it, and so is the client's aim on the server, which looks for nothing of its own
        // (MotionWarpingIntentBlock.hold). ⚠️ The give-up for the place too, not the travel to it: a client can already
        // pick any body that near to go for, so a tighter bound on a place guards nothing — and the bound a server holds
        // a pick to is the last aim's until its own copy of this move aims, a frame or two after the client's, which
        // for a place bounded by the travel would be a lunge's worth too short whenever a dash followed a jab
        NodeModel bounded = letGoPast(model, unaimed, "next", aim.target(), aim.giveUp(), x + 1440, y - 120);
        bounded = letGoPast(model, bounded, "next", aim.face(), aim.giveUp(), x + 1680, y - 120);
        letGoPast(model, bounded, "next", aim.way(), aim.giveUp(), x + 1920, y - 120);

        // what is asked for: the movement key, read as the press is — across the ground, so a key that only asks to
        // rise or sink (flying) is no way to aim
        NodeModel input = addFunction(model, com.lowdragmc.entitystudio.runtime.movement.MovementComponent.class,
                "getLastInputVector", new Vector2f(x, y + 240));
        NodeModel flat = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Flatten.class,
                new Vector2f(x + 400, y + 360));
        wire(model, input, MemberNodes.RESULT, flat, "in");
        NodeModel inputLength = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class,
                new Vector2f(x + 240, y + 240));
        wire(model, flat, "out", inputLength, "in");
        NodeModel held = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode.class,
                new Vector2f(x + 400, y + 240));
        wire(model, inputLength, "out", held, "a");
        setInputConstant(held, "b", aim.inputThreshold());

        // the two directions: the key's, of length one; the body's facing
        NodeModel along = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Normalize.class,
                new Vector2f(x + 560, y + 360));
        wire(model, flat, "out", along, "in");
        NodeModel yaw = addFunction(model, com.lowdragmc.entitystudio.runtime.movement.MovementComponent.class,
                "getActorYaw", new Vector2f(x + 400, y + 480));
        NodeModel facing = addNode(model,
                com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorGeometryNodes.FromRotation.class,
                new Vector2f(x + 560, y + 480));
        wire(model, yaw, MemberNodes.RESULT, facing, "yaw");

        // a way asked for: a key held, and pointing off the facing by more than the ahead cone
        NodeModel ahead = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Dot.class,
                new Vector2f(x + 720, y + 420));
        wire(model, along, "out", ahead, "a");
        wire(model, facing, "out", ahead, "b");
        NodeModel aside = addNode(model, LessThanNode.class, new Vector2f(x + 880, y + 420));
        wire(model, ahead, "out", aside, "a");
        setInputConstant(aside, "b", (float) Math.cos(Math.toRadians(aim.aheadCone())));
        NodeModel asked = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.logic.AndNode.class,
                new Vector2f(x + 1040, y + 300));
        wire(model, held, "out", asked, PortIds.in(1));
        wire(model, aside, "out", asked, PortIds.in(2));
        // ⭐ Looked for where the body is steered from and nowhere else — Unreal's way with an aim, whose result the
        // server takes rather than finding its own (doc 54 §10). The steering client puts what it found in the request
        // it simulated with; a body no player steers is steered here, and looks here
        NodeModel steered = addNode(model, com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes
                .IsLocallyControlled.class, new Vector2f(x + 120, y));
        wire(model, sequence, PortIds.out(2), steered, "trigger");
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(x + 240, y));
        wire(model, steered, "trueExec", which, "in");
        wire(model, asked, "out", which, "cond");

        lookAlong(model, which, "trueExec", along, reach, aim, inputs, true, x + 800, y);
        lookAlong(model, which, "falseExec", facing, reach, aim, inputs, false, x + 800, y + 720);
    }

    /**
     * One way of looking: where the move would land along {@code direction}, the nearest living thing but the body
     * within {@link Aim#radius} of it, followed: carried to and stopped short of, and faced — else, when
     * {@code orThere}, the point itself, facing that way.
     */
    private static void lookAlong(CustomGraphModelImpl model, NodeModel from, String fromPin, NodeModel direction,
                                  NodeModel reach, Aim aim, AimInputs inputs, boolean orThere, float x, float y) {
        NodeModel me = addFunction(model, com.lowdragmc.entitystudio.runtime.script.ScriptContext.class,
                "getHostEntity", new Vector2f(x, y + 240));
        NodeModel world = addFunction(model, com.lowdragmc.entitystudio.runtime.script.ScriptContext.class, "getLevel",
                new Vector2f(x, y + 340));
        NodeModel about = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoNode.class,
                new Vector2f(x + 200, y + 240));
        wire(model, me, MemberNodes.RESULT, about, "target");
        NodeModel position = GraphAuthoring.addBlock(model, about,
                com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoBlocks.Position.class);
        NodeModel out = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorGeometryNodes.SetLength.class,
                new Vector2f(x + 200, y + 440));
        wire(model, direction, "out", out, "in");
        wire(model, reach, "out", out, "length");
        NodeModel lands = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Add.class,
                new Vector2f(x + 400, y + 340));
        wire(model, position, "value", lands, "a");
        wire(model, out, "out", lands, "b");
        NodeModel nearest = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.NearestEntityNode.class,
                new Vector2f(x + 600, y + 240));
        wire(model, world, MemberNodes.RESULT, nearest, "level");
        wire(model, lands, "out", nearest, "center");
        wire(model, me, MemberNodes.RESULT, nearest, "exclude");
        setInputConstant(nearest, "radius", (double) aim.radius());
        setInputConstant(nearest, "livingOnly", true);

        NodeModel found = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, from, fromPin, found, "in");
        wire(model, nearest, "found", found, "cond");

        // stopped short of it — no further than it already is
        NodeModel it = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoNode.class,
                new Vector2f(x + 800, y + 240));
        wire(model, nearest, "out", it, "target");
        NodeModel there = GraphAuthoring.addBlock(model, it,
                com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoBlocks.Position.class);
        NodeModel apart = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Distance.class,
                new Vector2f(x + 1000, y + 240));
        wire(model, position, "value", apart, "a");
        wire(model, there, "value", apart, "b");
        NodeModel stop = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.math.MinNode.class,
                new Vector2f(x + 1200, y + 240));
        model.createWire(port(stop, PortIds.in(1), true),
                model.createVariableNode(inputs.stopShort(), new Vector2f(x + 1000, y + 360), null, null)
                        .getOutputPort());
        wire(model, apart, "out", stop, PortIds.in(2));
        NodeModel offset = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Make.class,
                new Vector2f(x + 1400, y + 240));
        wire(model, stop, "out", offset, "x");

        NodeModel carried = lockOn(model, found, "trueExec", nearest, aim.target(), offset, x + 240, y);
        NodeModel faced = lockOn(model, carried, "next", nearest, aim.face(), null, x + 720, y);
        setFlag(model, faced, AIMED_VAR, true, x + 1200, y);
        if (orThere) {
            NodeModel way = addNode(model,
                    com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorGeometryNodes.ToRotation.class,
                    new Vector2f(x + 400, y + 440));
            wire(model, direction, "out", way, "in");
            NodeModel toward = addFunction(model, com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent.class,
                    "addOrUpdateWarpTargetFromLocationAndYaw", new Vector2f(x + 240, y + 240));
            setInputConstant(toward, "name", aim.way());
            wire(model, lands, "out", toward, "location");
            wire(model, way, "yaw", toward, "yaw");
            wire(model, found, "falseExec", toward, "trigger");
            setFlag(model, toward, AIMED_VAR, true, x + 480, y + 240);
        }
    }

    /**
     * {@code Add Or Update Warp Target From Entity(name, the thing found, follow, offset along the line back to the
     * body)} — what it is let go of at was put on the name before anything was looked for ({@link #letGoPast}).
     *
     * @param offset a node whose {@code out} is the offset, or null for none
     * @return the node, to go on from its {@code next}
     */
    private static NodeModel lockOn(CustomGraphModelImpl model, NodeModel from, String fromPin, NodeModel nearest,
                                    String name, @Nullable NodeModel offset, float x, float y) {
        NodeModel add = addFunction(model, com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent.class,
                "addOrUpdateWarpTargetFromEntity", new Vector2f(x, y));
        setInputConstant(add, "name", name);
        setInputConstant(add, "follow", true);
        setInputConstant(add, "direction", com.lowdragmc.entitystudio.core.warp.OffsetDirection.TARGET_TO_OWNER);
        if (offset != null) {
            wire(model, offset, "out", add, "offset");
        }
        wire(model, nearest, "out", add, "entity");
        wire(model, from, fromPin, add, "trigger");
        return add;
    }

    /**
     * {@code Add Switch Off Condition(name, farther than distance across the ground ⇒ cancel)}.
     *
     * @return the add, to go on from its {@code next}
     */
    private static NodeModel letGoPast(CustomGraphModelImpl model, NodeModel from, String fromPin, String name,
                                       float distance, float x, float y) {
        NodeModel tooFar = addFunction(model, com.lowdragmc.entitystudio.runtime.warp.MotionWarpings.class,
                "createSwitchOffDistanceCondition", new Vector2f(x, y + 120));
        setInputConstant(tooFar, "effect", com.lowdragmc.entitystudio.core.warp.SwitchOffEffect.CANCEL_WARPING);
        setInputConstant(tooFar, "operator", com.lowdragmc.entitystudio.core.warp.DistanceCondition.Op.GREATER_THAN);
        setInputConstant(tooFar, "axes", com.lowdragmc.entitystudio.core.warp.DistanceCondition.Axes.IGNORE_VERTICAL);
        setInputConstant(tooFar, "distance", distance);
        NodeModel letGo = addFunction(model, com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent.class,
                "addSwitchOffCondition", new Vector2f(x + 240, y));
        setInputConstant(letGo, "targetName", name);
        wire(model, tooFar, MemberNodes.RESULT, letGo, "condition");
        wire(model, from, fromPin, letGo, "trigger");
        return letGo;
    }

    /**
     * <b>How a guard walked out of takes the body</b>, for Play Montage And Wait's {@code rootMotionMixMode}: on the
     * ground, {@code OverrideVelocity}; in the air, Unreal's default {@code OverrideAll}.
     *
     * <p>⚠️⚠️ Because the guard stops the body, and under {@code OverrideAll} the mode's proposal — the move key's
     * intent with it — is replaced whole (Unreal's {@code MixProposedMoves}, {@code MovementMixer.cpp:191-194}): the
     * animation read "not trying to move" under a key held all along, the locomotion machine went to Idle beneath the
     * guard, and walking out of it showed the standing legs on a body already walking, for the Idle → Walk crossfade
     * (user report, 2026-10-04: "先按住方向键，然后按住右键进入格挡，然后松开右键…会出现一小段人物站直的动画，但是人物同时在
     * 移动"). {@code OverrideVelocity} takes the velocity and the turn and keeps the intent (same file, :200-204), so the
     * machine stays in Walk under the guard while the key is held, and the walk is there as the guard lets go.
     *
     * <p>Only on the ground: Unreal hands a falling body its gravity under root motion for {@code OverrideAll} alone
     * ({@code MovementModeStateMachine.cpp:326-332}) — a guard raised mid-jump under {@code OverrideVelocity} would hang
     * there until it was let go.
     */
    static NodeModel guardMix(CustomGraphModelImpl model, float x, float y) {
        NodeModel grounded = addFunction(model,
                com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent.class, "isGrounded",
                new Vector2f(x - 240, y + 40));
        NodeModel select = addNode(model, SelectNode.class, new Vector2f(x, y));
        // ⚠️ the type option first — see numberSelect; an enum's handle is its class name, as the play's pin is
        setOption(select, "type", com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.class.getName());
        wire(model, grounded, MemberNodes.RESULT, select, "cond");
        setInputConstant(select, "ifTrue", com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.OVERRIDE_VELOCITY);
        setInputConstant(select, "ifFalse", com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode.OVERRIDE_ALL);
        return select;
    }

    /**
     * <b>How an aimed play takes the turning</b>, for Play Montage And Wait's {@code turnDuringRootMotion}: locked when
     * {@link #aim} set a target, else {@code otherwise} — the move's own.
     *
     * <p>⚠️⚠️ Because a warp window does not take the turning by itself. With {@code allowTurnDuringRootMotion} on, the
     * mover's turn composes with root motion, the warped turn included — Unreal's {@code PhysicsRotation} under warped
     * root motion ({@code CharacterMovementComponent.cpp:3043-3055}) — and on a body that faces the camera that turn is
     * back toward the camera: the snow sword's blade landed 11–25° off the pig it had lunged at, and swung back to the
     * camera the tick the window closed. Locked for the play, the warp alone turns the body, and it stays on the target
     * until the montage is done.
     *
     * <p>⚠️ For the whole play, on purpose: the recovery after the last blow holds its facing too, where a lock for the
     * window alone would swing the body back to the camera the moment the blade was through. So an aimed move is not
     * steered — not by W and the mouse either, near a thing it has locked onto; a target that gets away (give up)
     * leaves the facing where it was. Unreal's own lever is the character's
     * {@code bAllowPhysicsRotationDuringAnimRootMotion}, flipped by gameplay; a play's own setting keeps it with the
     * play, predicted with it, rather than on a component both copies would have to flip in step.
     *
     * <p>⚠️ Only the copy that aims knows: the server's copy of a player's move looks for nothing (doc 54 §10), so its
     * play turns as the move's own setting says, and the lock reaches the server with the travel the client asked for —
     * {@code MontageClaims} takes the stricter of the two turns.
     */
    static NodeModel aimedTurn(CustomGraphModelImpl model, VariableDeclarationModelBase aimed,
                               com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn otherwise,
                               float x, float y) {
        NodeModel select = addNode(model, SelectNode.class, new Vector2f(x, y));
        // ⚠️ the type option first — see numberSelect; an enum's handle is its class name, as the play's pin is
        setOption(select, "type", com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn.class.getName());
        model.createWire(port(select, "cond", true),
                model.createVariableNode(aimed, new Vector2f(x - 240, y + 40), null, null).getOutputPort());
        setInputConstant(select, "ifTrue", com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn.LOCKED);
        setInputConstant(select, "ifFalse", otherwise);
        return select;
    }

    static NodeModel sequence(CustomGraphModelImpl model, NodeModel from, String port, int outputs,
                              float x, float y) {
        NodeModel sequence = addNode(model, SequenceNode.class, new Vector2f(x, y));
        setOption(sequence, "outputs", outputs);
        wire(model, from, port, sequence, "in");
        return sequence;
    }

    /** The ability's End Ability. */
    static NodeModel endAbility(CustomGraphModelImpl model, Vector2f at) {
        return addFunction(model, AbilityActivation.class, "endAbility", at);
    }

    /** The ability's Cancel Ability. */
    static NodeModel cancelAbility(CustomGraphModelImpl model, Vector2f at) {
        return addFunction(model, AbilityActivation.class, "cancelAbility", at);
    }

    /** Add Loose Gameplay Tag — or, {@code add} false, Remove Loose Gameplay Tag — of {@code tag}, once. */
    static NodeModel looseTag(CustomGraphModelImpl model, boolean add, String tag, float x, float y) {
        NodeModel node = addFunction(model, AbilitySystemComponent.class,
                add ? "addLooseGameplayTag" : "removeLooseGameplayTag", new Vector2f(x, y));
        setInputConstant(node, "gameplayTag", tag);
        return node;
    }

    /** Has Matching Gameplay Tag({@code tag}) on this body. */
    static NodeModel hasTag(CustomGraphModelImpl model, String tag, float x, float y) {
        NodeModel node = addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", new Vector2f(x, y));
        setInputConstant(node, "tagToCheck", tag);
        return node;
    }

    /** Get Float Attribute({@code attribute}) on this body. */
    static NodeModel attribute(CustomGraphModelImpl model, String attribute, float x, float y) {
        NodeModel node = addFunction(model, AbilitySystemComponent.class, "getFloatAttribute", new Vector2f(x, y));
        setInputConstant(node, "attribute", attribute);
        return node;
    }

    /** Apply Gameplay Effect To Self({@code effectRef}). */
    static NodeModel applyToSelf(CustomGraphModelImpl model, String effectRef, float x, float y) {
        NodeModel node = addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectToSelf",
                new Vector2f(x, y));
        setInputConstant(node, "gameplayEffectClass", effectRef);
        return node;
    }

    /**
     * {@code Make Outgoing Spec(effectRef) → Assign Tag Set By Caller Magnitude(tag) → Apply Gameplay Effect Spec To
     * Self}, the magnitude left to the caller to wire into the returned assignment's {@code magnitude}, or set.
     *
     * @return the assignment and the apply after it: {@code trigger} goes into the first, {@code next} out of the second
     */
    static NodeModel[] specToSelf(CustomGraphModelImpl model, String effectRef, String tag, float x, float y) {
        NodeModel make = addFunction(model, AbilitySystemComponent.class, "makeOutgoingSpec",
                new Vector2f(x, y + 200));
        setInputConstant(make, "gameplayEffectClass", effectRef);
        NodeModel assign = addFunction(model, AbilitySystemLibrary.class,
                "assignTagSetByCallerMagnitude", new Vector2f(x + 260, y));
        setInputConstant(assign, "dataTag", tag);
        wire(model, make, MemberNodes.RESULT, assign, "specHandle");
        NodeModel apply = addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectSpecToSelf",
                new Vector2f(x + 520, y));
        wire(model, assign, "next", apply, "trigger");
        wire(model, assign, MemberNodes.RESULT, apply, "specHandle");
        return new NodeModel[]{assign, apply};
    }

    /**
     * {@code name = value} after {@code from}, with the value a {@code Not} of its opposite — the graph's
     * way of writing a bool literal.
     */
    static NodeModel setFlag(CustomGraphModelImpl model, NodeModel from, String name, boolean value,
                             float x, float y) {
        return setFlag(model, from, "next", name, value, x, y);
    }

    /** The same, after {@code from}'s {@code pin}. */
    static NodeModel setFlag(CustomGraphModelImpl model, NodeModel from, String pin, String name, boolean value,
                             float x, float y) {
        NodeModel literal = addNode(model, NotNode.class, new Vector2f(x, y + 140));
        setInputConstant(literal, "in", !value);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", name);
        wire(model, literal, "out", set, "value");
        wire(model, from, pin, set, "trigger");
        return set;
    }

    /** {@code Branch(Notify Name matches name)} off one of the notified answers. */
    static NodeModel named(CustomGraphModelImpl model, NodeModel play, NodeModel notified, String port,
                           String name, float x, float y) {
        NodeModel matches = addNode(model, MatchesNode.class, new Vector2f(x, y + 160));
        wire(model, play, "notifyName", matches, "in");
        setInputConstant(matches, "pattern", name);
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, notified, port, which, "in");
        wire(model, matches, "out", which, "cond");
        return which;
    }

    /** Send Gameplay Event To Actor({@code event}) — to this body. */
    static NodeModel sendEvent(CustomGraphModelImpl model, String event, float x, float y) {
        NodeModel send = addFunction(model, AbilitySystemLibrary.class,
                "sendGameplayEventToActor", new Vector2f(x, y));
        setInputConstant(send, "eventTag", event);
        return send;
    }

    /**
     * The same, carrying the number {@code from}'s {@code port} answers — as Unreal's payload carries it: Make Gameplay
     * Event Data's Event Magnitude. What a choice made on one side reaches an ability run on another as
     * ({@link #sectionFromMagnitude}).
     */
    static NodeModel sendEvent(CustomGraphModelImpl model, String event, NodeModel from, String port, float x,
                               float y) {
        NodeModel node = sendEvent(model, event, x, y);
        NodeModel payload = addFunction(model, GameplayEventData.class, "makeGameplayEventData",
                new Vector2f(x - 240, y + 160));
        wire(model, from, port, payload, "eventMagnitude");
        wire(model, payload, MemberNodes.RESULT, node, "payload");
        return node;
    }

    /**
     * A {@code Select} over floats. ⚠️ The type option first: both inputs and the output are defined from it, so a
     * constant written before it lands on a pin of the wrong type.
     */
    static NodeModel numberSelect(CustomGraphModelImpl model, NodeModel cond, String condPort,
                                  @Nullable Float ifTrue, @Nullable Float ifFalse, float x, float y) {
        NodeModel node = addNode(model, SelectNode.class, new Vector2f(x, y));
        setOption(node, "type", TypeHandles.FLOAT.getIdentification());
        wire(model, cond, condPort, node, "cond");
        if (ifTrue != null) {
            setInputConstant(node, "ifTrue", ifTrue);
        }
        if (ifFalse != null) {
            setInputConstant(node, "ifFalse", ifFalse);
        }
        return node;
    }

    /** {@code Knock Back} on what struck the blow {@code incoming} offers — the zombie, or the arrow, which is not pushed. */
    static NodeModel knockBack(CustomGraphModelImpl model, NodeModel incoming, float strength, float x, float y) {
        NodeModel push = addFunction(model, CombatLibrary.class, "knockBack", new Vector2f(x, y));
        wire(model, incoming, "causer", push, "actor");
        setInputConstant(push, "strength", strength);
        return push;
    }

    /** Minecraft's {@code Play Sound} at {@code at} in {@code level}, for everyone near — the server's. */
    static NodeModel sound(CustomGraphModelImpl model, NodeModel level, NodeModel at, String sound,
                           float volume, float pitch, float x, float y) {
        NodeModel play = addNode(model, WorldEffectNodes.PlaySound.class, new Vector2f(x, y));
        wire(model, level, MemberNodes.RESULT, play, "level");
        wire(model, at, "out", play, "pos");
        setInputConstant(play, "sound", ResourceLocation.parse(sound));
        setInputConstant(play, "volume", volume);
        setInputConstant(play, "pitch", pitch);
        return play;
    }
}
