package com.lowdragmc.entitystudio;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.MoveStateBlocks;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffects;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoves;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamSettingsTables;
import com.lowdragmc.entitystudio.runtime.collision.BodyProfiles;
import com.lowdragmc.entitystudio.runtime.collision.CollisionSettingsTables;
import com.lowdragmc.entitystudio.runtime.debug.ComponentCommands;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESPlayerVelocity;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.lowdragmc.entitystudio.runtime.movement.LayeredMoveClass;
import com.lowdragmc.entitystudio.runtime.movement.MoverKinds;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import com.lowdragmc.entitystudio.runtime.navigation.bench.NavBench;
import com.lowdragmc.entitystudio.runtime.navigation.bench.NavBenchHooks;
import com.lowdragmc.entitystudio.runtime.navigation.bench.NavBenchWalker;
import com.lowdragmc.entitystudio.runtime.notify.RuntimeNotifyTypes;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.rpc.EsRpcArgTypes;
import com.lowdragmc.entitystudio.runtime.script.BuiltInMoveGraphs;
import com.lowdragmc.entitystudio.runtime.script.member.BuiltInMemberTargets;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeBuiltins;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.entitystudio.runtime.tags.TagTables;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

@Mod(EntityStudio.MODID)
public class EntityStudio {
    public static final String MODID = "entitystudio";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EntityStudio(IEventBus modEventBus, ModContainer modContainer) {
        // CLIENT type, so a dedicated server never reads it and it never travels to one: what is in
        // here is about this machine's video memory, not about the world.
        modContainer.registerConfig(ModConfig.Type.CLIENT, ESClientConfig.SPEC);
        // SERVER type: the world's own work (navigation's threads and budget), owned by its admin
        modContainer.registerConfig(ModConfig.Type.SERVER, ESServerConfig.SPEC);
        // Before anything can deserialize a prefab: LDLib2 memoizes the accessor it finds for a
        // type on first lookup, so registering after the first component is read would leave that
        // type permanently resolved to the wrong (default) accessor.
        ESAccessors.registerAll();
        ESEntities.register(modEventBus);
        ESAttachments.register(modEventBus);
        modEventBus.addListener(BodyProfiles::register);
        modEventBus.addListener(
                FMLCommonSetupEvent.class,
                event -> event.enqueueWork(() -> {
                    ESCommonComponents.register();
                    if (NavBench.enabled()) {
                        NavBenchWalker.register();
                        NavBenchHooks.register();
                    }
                    // the events a script can hear, before a graph naming one is read — see ESEvents
                    ESEvents.init();
                    // and what their script members are called on — see MemberTargets
                    BuiltInMemberTargets.register();
                    // and the parameter types drawn as more than one pin — see PinExpansions
                    PrefabClass.register();
                    LayeredMoveClass.register();
                    MoverKinds.register();
                    // ⚠️ Both dists, before a packet can arrive. A layered move travels as an index
                    // into the registered list, so the two ends have to have registered the same
                    // list — and registration by class-load does not give that: a client that has
                    // never touched LinearVelocityMove has an empty registry and silently discards
                    // every shove the server sends it. See LayeredMoves.bootstrap.
                    LayeredMoves.bootstrap();
                    // ⚠️ Same reason, same sentence, a different registry. A MoveState block also
                    // registers by class-load, and MoveState's schema is built from that registry —
                    // so a watcher that has never run a movement mode decodes a walking character
                    // against a schema with no room for its legs, and animates it as airborne for
                    // ever. See MoveStateBlocks.bootstrap.
                    MoveStateBlocks.bootstrap();
                    // and a movement base's kind, which a BaseRef carries as its place in the sorted list
                    MovementBaseKinds.bootstrap();
                    // ⚠️ And a third, whose exposure is the worst of the three: a MoveIntent block
                    // is decoded by the SERVER, which never runs a producer and so has no reason to
                    // have touched the class at all. See MoveIntentBlocks.bootstrap.
                    MoveIntentBlocks.bootstrap();
                    // ⚠️ And the instant effect channel, which travels the same way for the same
                    // reason: an effect is an index into the registered list, so a teleport sent by
                    // one side would arrive as whatever kind sits at that index on the other. See
                    // InstantMoveEffects.bootstrap.
                    InstantMoveEffects.bootstrap();
                    // ⚠️ And the settings bundles. These do not replicate, so the hazard is not a
                    // wire one — it is that a bundle registers by class-load, and a mover asked for
                    // its settings before the class was touched would materialise nothing: an
                    // Inspector missing a whole group and a prefab whose numbers silently do not
                    // load. See MovementSettingsTypes.bootstrap.
                    MovementSettingsTypes.bootstrap();
                    // ⚠️ And the modifier channel. Same index-on-the-wire hazard again.
                    MovementModifiers.bootstrap();
                    // ⚠️ And one more of the same shape, one level up: a prefab the ENGINE builds in
                    // code is addressed by name like any other, so a side that has not registered it
                    // cannot build the tree a mount names — and the two ends then disagree about
                    // whether a body is being driven. See BuiltInPrefabs.bootstrap.
                    BuiltInPrefabs.bootstrap();
                    BuiltInBlueprints.bootstrap();
                    // and Unreal's shipped layered moves, which a script names like a movement graph
                    BuiltInMoveGraphs.bootstrap();
                    // ⚠️ And another, whose failure is the loudest: an rpc argument type's ID is
                    // folded into the schema digest, and a digest mismatch makes the receiver drop
                    // EVERY remote call on that entity — the Java ones too — with one warning. See
                    // RpcArgTypes.bootstrap.
                    RpcArgTypes.bootstrap();
                    EsRpcArgTypes.bootstrap();
                    // ⚠️ And a seventh: a collision channel's BIT is its position in the sorted list
                    // of registered ids, so a channel that registered lazily would renumber every
                    // channel after it while volumes filtered with the old bits are still in the
                    // world. See CollisionChannels.bootstrap. The profiles come with them — a
                    // profile's table is built against the registered channels — and then every
                    // collision settings table in the library, which may add to both (doc 41 §3.6).
                    CollisionProfiles.bootstrap();
                    CollisionSettingsTables.load();
                    // and every team settings table: how teams take each other, and their friendly fire
                    TeamSettingsTables.load();
                    // And the notify types both sides have — not for a wire, for the asset files: a
                    // type that is not registered when a clip is read loads as an unknown notify
                    // that never fires. The client adds its sound and effect types on its own side.
                    RuntimeNotifyTypes.bootstrap();
                    // And the state tree node types and schemas, the same way: a node type not registered when a
                    // tree is read loads as an unknown node, and the tree does not compile
                    StateTreeBuiltins.bootstrap();
                    // The kinds of texture source and of material, for the same reason: a material
                    // read before its kind is registered keeps the binding but cannot draw it
                    RuntimeMaterials.bootstrap();
                    // The tag vocabulary: the framework's own roots, then every table in the
                    // library. Both sides, so an asset read on either names tags that exist; the
                    // wire's index table is built separately, by the server, when it starts
                    // (GameplayTagNetwork) and handed to each client on login.
                    EsGameplayTags.bootstrap();
                    MoverTags.bootstrap();
                    TagTables.load();
                    // What the debugger reads off components on the server: a reading names each by
                    // id on the wire, and a client that has not registered one cannot show it. See
                    // ComponentReadings; what a client draws for them is ComponentDebuggers'.
                    ComponentReadings.bootstrap();
                    // and what a debugger may ask the server to do with one — a state tree's breakpoints (doc 55); the
                    // same on both sides, named on the wire as a reading is
                    ComponentCommands.bootstrap();
                    // Before any level tracks anybody: ServerEntity copies the answer into a final
                    // field in its constructor, so a player tracked before this ran would keep the
                    // vanilla answer for the whole session.
                    ESPlayerVelocity.broadcastPlayerVelocity();
                    // The server's own library, with nothing that exists to be looked at. Installed
                    // on both physical sides because a single-player world is one process holding
                    // an integrated server AND its client, and the two must not answer the same
                    // question the same way.
                    ESAssets.installServer(ESAssets.forServer());
                }));
    }
}
