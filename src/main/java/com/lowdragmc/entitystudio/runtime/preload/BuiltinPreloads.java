package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.asset.CalculationCodec;
import com.lowdragmc.entitystudio.runtime.asset.SenseCodec;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeNodeGraphCodec;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifies;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsSenseGraph;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodeGraph;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * What the framework's own asset kinds and objects need in turn — both sides'. The client adds what only it does
 * (uploads, compiles, Photon effects) from client setup.
 */
public final class BuiltinPreloads {

    private BuiltinPreloads() {}

    public static void register() {
        Preloads.kind(ESAssetKinds.MONTAGE, (montage, ref, context) -> {
            for (int track = 0; track < montage.slotTrackCount(); track++) {
                for (MontageSegment segment : montage.slotTrack(track).segments()) {
                    context.asset(ESAssetKinds.CLIP, segment.clipName());
                }
            }
            for (int i = 0; i < montage.notifyCount(); i++) {
                Preloads.walkObject(montage.notify(i).instance(), context);
            }
        });
        // what a blow does as it lands
        Preloads.object(AttackNotify.class, (attack, context) -> {
            AttackActions actions = attack.actions();
            actions.effects.forEach(entry -> context.asset(ESAssetKinds.EFFECT, entry.effect()));
            actions.cues.forEach(context::cue);
            actions.more.forEach(action -> Preloads.walkObject(action, context));
        });
        Preloads.kind(ESAssetKinds.CLIP, (clip, ref, context) -> {
            context.asset(ESAssetKinds.CLIP, clip.additive().baseClipRef());
            for (int i = 0; i < clip.notifyCount(); i++) {
                Preloads.walkObject(clip.notify(i).instance(), context);
            }
        });
        Preloads.kind(ESAssetKinds.BLEND_SPACE, (space, ref, context) -> {
            for (int i = 0; i < space.sampleCount(); i++) {
                context.asset(ESAssetKinds.CLIP, space.sample(i).clipName());
            }
        });

        Preloads.kind(ESAssetKinds.ABILITY, (ability, ref, context) -> {
            context.script(ability.graph(), EsAbilityGraph::new);
            AbilitySettings settings = ability.settings();
            context.asset(ESAssetKinds.EFFECT, settings.costEffect());
            context.asset(ESAssetKinds.EFFECT, settings.cooldownEffect());
            settings.additionalCosts().forEach(cost -> context.asset(ESAssetKinds.EFFECT, cost.effect()));
            context.asset(ESAssetKinds.COMBO_GRAPH, settings.comboGraph());
            // one written in Java says what it uses itself; its factory is the game thread's to call
            if (GameplayAbilities.has(ability.id())) {
                context.onGameThread(() -> Preloads.walkObject(GameplayAbilities.create(ability.id()), context));
            }
        });
        Preloads.object(GameplayAbility.class, GameplayAbility::preload);
        Preloads.kind(ESAssetKinds.ABILITY_SET, (set, ref, context) -> {
            set.abilities().forEach(entry -> context.asset(ESAssetKinds.ABILITY, entry.ability()));
            set.effects().forEach(entry -> context.asset(ESAssetKinds.EFFECT, entry.effect()));
            set.attributeSets().forEach(attributes -> context.asset(ESAssetKinds.ATTRIBUTE_SET, attributes));
        });
        // its own rows are objects, which the annotated-field walk does not go into
        Preloads.object(AbilitySystemComponent.class, (system, context) -> system.abilityRefs()
                .forEach(ability -> context.asset(ESAssetKinds.ABILITY, ability)));
        Preloads.object(HitReactionComponent.class, (component, context) -> component
                .reactions()
                .forEach(reaction -> Preloads.walkObject(reaction, context)));
        Preloads.kind(ESAssetKinds.COMBO_GRAPH, (graph, ref, context) -> graph.moves()
                .forEach(move -> context.asset(ESAssetKinds.MONTAGE, move.montage())));
        Preloads.kind(ESAssetKinds.EFFECT, (effect, ref, context) -> {
            effect.executions().forEach(execution -> context.asset(ESAssetKinds.CALCULATION, execution.calculation()));
            effect.overflowEffects().forEach(overflow -> context.asset(ESAssetKinds.EFFECT, overflow));
            effect.cues().forEach(cue -> cue.tags().forEach(context::cue));
        });
        Preloads.kind(ESAssetKinds.GAMEPLAY_CUE, (cue, ref, context) -> Preloads.walkObject(cue, context));
        Preloads.object(GameplayCueNotify.class, GameplayCueNotify::preload);
        Preloads.object(GameplayCueNotifies.Burst.class, (notify, context) -> context.cue(notify.gameplayCue()));
        Preloads.object(GameplayCueNotifies.Looping.class, (notify, context) -> context.cue(notify.gameplayCue()));

        Preloads.kind(ESAssetKinds.SCRIPT, (graph, ref, context) -> context.script(graph, EsScriptGraph::new));
        Preloads.kind(
                ESAssetKinds.CALCULATION,
                (payload, ref, context) -> context.script(CalculationCodec.graphOf(payload), EsCalculationGraph::new));
        Preloads.kind(
                ESAssetKinds.SENSE,
                (payload, ref, context) -> context.script(SenseCodec.graphOf(payload), EsSenseGraph::new));
        Preloads.kind(
                ESAssetKinds.STATE_TREE_NODE,
                (payload, ref, context) -> context.script(
                        StateTreeNodeGraphCodec.graphOf(payload),
                        EsStateTreeNodeGraph.factory(StateTreeNodeGraphCodec.settingsOf(payload).base)));
        // a state tree and a movement graph are compiled where they run: the compile reads graphs. A tree runs on the
        // server, and on a client only when its component says so
        Preloads.kind(ESAssetKinds.STATE_TREE, (tree, ref, context) -> {
            if (!context.clientSide()) {
                context.asset(ESAssetKinds.COMPILED_STATE_TREE, ref);
            }
        });
        Preloads.object(StateTreeComponent.class, (component, context) -> {
            if (context.clientSide() && component.runsOnClients()) {
                context.asset(ESAssetKinds.COMPILED_STATE_TREE, component.getStateTree());
            }
        });
        Preloads.kind(ESAssetKinds.COMPILED_STATE_TREE, (tree, ref, context) -> {
            for (int i = 0; i < tree.numNodes(); i++) {
                Preloads.walkObject(tree.node(i), context);
            }
        });
        Preloads.kind(
                ESAssetKinds.MOVE_GRAPH, (graph, ref, context) -> context.asset(ESAssetKinds.COMPILED_MOVE_GRAPH, ref));
        // a UI template builds UI elements as it is read
        Preloads.loadOnGameThread(ESAssetKinds.UI);

        // a scene's objects wear prefabs: those, as each placement of it brings them in
        Preloads.kind(ESAssetKinds.SCENE, (scene, ref, context) -> scene.entities()
                .forEach(object -> prefabsWorn(object.save(), context)));

        Preloads.kind(ESAssetKinds.SEQUENCE, (sequence, ref, context) -> {
            context.asset(ESAssetKinds.SCRIPT, sequence.director());
            sequence.tracks().forEach(track -> Preloads.walkObject(track, context));
            for (SequenceBinding binding : sequence.played().bindings()) {
                if (context.clientSide() || !binding.clientOnly()) {
                    // a role's is only what an editor shows in its place
                    if (binding.kind() == SequenceBinding.Kind.SPAWN) {
                        context.asset(ESAssetKinds.PREFAB, binding.prefab());
                    }
                    binding.tracks().forEach(track -> Preloads.walkObject(track, context));
                }
            }
        });
        Preloads.object(AnimationTrack.class, (track, context) -> track.sections()
                .forEach(section -> context.asset(
                        section.kind() == AnimationTrack.Kind.MONTAGE ? ESAssetKinds.MONTAGE : ESAssetKinds.CLIP,
                        section.animation())));
        Preloads.object(
                ControlRigTrack.class, (track, context) -> context.asset(ESAssetKinds.CONTROL_RIG, track.rig()));
        Preloads.object(
                FxTrack.class, (track, context) -> track.sections().forEach(section -> context.fx(section.fx())));

        Preloads.object(AnimationBlueprintComponent.class, AnimationBlueprintComponent::preload);
        Preloads.object(AIPerceptionComponent.class, (perception, context) -> perception
                .senseConfigs()
                .forEach(sense -> Preloads.walkObject(sense, context)));
        Preloads.object(MeshRendererBase.class, (renderer, context) -> renderer.materialRefs()
                .forEach(material -> context.asset(ESAssetKinds.MATERIAL, material)));
    }

    /** The prefabs an entity's save wears — its mounts, a prefab body's own among them — and its riders'. */
    private static void prefabsWorn(CompoundTag save, PreloadContext context) {
        ResourceLocation mountsKey = NeoForgeRegistries.ATTACHMENT_TYPES.getKey(ESAttachments.MOUNTS.get());
        Tag mounts = mountsKey == null
                ? null
                : save.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY).get(mountsKey.toString());
        if (mounts != null) {
            ESMounts.CODEC.parse(NbtOps.INSTANCE, mounts).result().ifPresent(worn -> worn.mounts()
                    .forEach(mount -> context.prefab(mount.prefab())));
        }
        ListTag riders = save.getList("Passengers", Tag.TAG_COMPOUND);
        for (int i = 0; i < riders.size(); i++) {
            prefabsWorn(riders.getCompound(i), context);
        }
    }
}
