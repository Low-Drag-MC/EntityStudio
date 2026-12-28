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
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamSettingsTables;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.collision.BodyProfiles;
import com.lowdragmc.entitystudio.runtime.collision.CollisionSettingsTables;
import com.lowdragmc.entitystudio.runtime.debug.ComponentCommands;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.entity.DefaultMounts;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESPlayerVelocity;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.lowdragmc.entitystudio.runtime.movement.LayeredMoveClass;
import com.lowdragmc.entitystudio.runtime.movement.MoverKinds;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import com.lowdragmc.entitystudio.runtime.notify.RuntimeNotifyTypes;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.preload.BuiltinPreloads;
import com.lowdragmc.entitystudio.runtime.rpc.EsRpcArgTypes;
import com.lowdragmc.entitystudio.runtime.scene.SceneAssets;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneRegistries;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphs;
import com.lowdragmc.entitystudio.runtime.script.member.BuiltInMemberTargets;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeBuiltins;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.entitystudio.runtime.tags.TagTables;
import com.lowdragmc.lowdraglib2.utils.PackAssets;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.slf4j.Logger;

@Mod(EntityStudio.MODID)
public class EntityStudio {
    public static final String MODID = "es";
    public static final Logger LOGGER = LogUtils.getLogger();

    public EntityStudio(IEventBus modEventBus, ModContainer modContainer) {
        // CLIENT type, so a dedicated server never reads it and it never travels to one: what is in
        // here is about what this machine spends (video memory, its own physics), not about the world.
        modContainer.registerConfig(ModConfig.Type.CLIENT, ESClientConfig.SPEC);
        // SERVER type: the world's own work and rules (navigation, perception, the ragdoll limit), owned by its admin
        modContainer.registerConfig(ModConfig.Type.SERVER, ESServerConfig.SPEC);
        if (FMLEnvironment.dist.isClient()) {
            // the Mods list's Config button: NeoForge's own screen over the two above, named by es.configuration.*
            modContainer.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        }
        // Before anything can deserialize a prefab: LDLib2 memoizes the accessor it finds for a
        // type on first lookup, so registering after the first component is read would leave that
        // type permanently resolved to the wrong (default) accessor.
        ESAccessors.registerAll();
        // a mod's jar holding files of these is a mod with assets (an asset kind's own are registered with the kind):
        // here, as a dedicated server has no editor to register them
        for (String suffix : new String[] {
            PrefabFile.EXTENSION,
            SceneFile.EXTENSION,
            TagTables.SUFFIX,
            CollisionSettingsTables.SUFFIX,
            TeamSettingsTables.SUFFIX
        }) {
            PackAssets.registerSuffix(suffix);
        }
        ESEntities.register(modEventBus);
        ESAttachments.register(modEventBus);
        SceneRegistries.register(modEventBus);
        modEventBus.addListener(BodyProfiles::register);
        modEventBus.addListener(DefaultMounts::register);
        modEventBus.addListener(
                FMLCommonSetupEvent.class,
                event -> event.enqueueWork(() -> {
                    ESCommonComponents.register();
                    // (a development run's navigation bench registers itself here: dev.DevCommands.Setup)
                    // the events a script can hear, before a graph naming one is read — see ESEvents
                    ESEvents.init();
                    // and what their script members are called on — see MemberTargets
                    BuiltInMemberTargets.register();
                    // and the parameter types drawn as more than one pin — see PinExpansions
                    PrefabClass.register();
                    LayeredMoveClass.register();
                    MoverKinds.register();
                    // The registries below are filled here, on both dists, before a packet can arrive or an
                    // asset be read — never by a class happening to load, which can leave the two sides with
                    // different lists, or a registry still empty when it is first asked.
                    // A layered move travels as an index into the registered list: a client that had never
                    // touched LinearVelocityMove silently discarded every shove the server sent it.
                    LayeredMoves.bootstrap();
                    // MoveState's schema is built from this registry: a watcher that had never run a movement
                    // mode decoded a walking character with no room for its legs, airborne for ever.
                    MoveStateBlocks.bootstrap();
                    // a movement base's kind, which a BaseRef carries as its place in the sorted list
                    MovementBaseKinds.bootstrap();
                    Ships.install();
                    // a MoveIntent block is decoded by the server, which never runs a producer and so has no
                    // reason to have touched the class at all
                    MoveIntentBlocks.bootstrap();
                    // an instant effect is an index too: a teleport sent by one side would arrive as whatever
                    // kind sits at that index on the other
                    InstantMoveEffects.bootstrap();
                    // settings bundles do not replicate, but a mover asked for its settings before the class
                    // was touched materialises nothing: an Inspector missing a whole group and a prefab whose
                    // numbers silently do not load
                    MovementSettingsTypes.bootstrap();
                    // modifiers: an index on the wire again
                    MovementModifiers.bootstrap();
                    // a prefab built in code is addressed by name like any other: a side that has not
                    // registered it cannot build the tree a mount names, and the two ends then disagree about
                    // whether a body is being driven
                    Prefabs.bootstrap();
                    // and Unreal's shipped layered moves, which a script names like a movement graph
                    MoveGraphs.bootstrap();
                    // the actions every character has, and the default controls, named like any input asset
                    BuiltinInputs.bootstrap();
                    // an rpc argument type's id is folded into the schema digest, and a digest mismatch makes
                    // the receiver drop every remote call on that entity — the Java ones too — with one warning
                    RpcArgTypes.bootstrap();
                    EsRpcArgTypes.bootstrap();
                    // a collision channel's bit is its position in the sorted list of registered ids, so one
                    // registered lazily would renumber every channel after it while volumes filtered with the
                    // old bits are still in the world (CollisionChannels.bootstrap). The profiles come with
                    // them — a profile's table is built against the registered channels — and then every
                    // collision settings table in the library, which may add to both (doc 41 §3.6).
                    CollisionProfiles.bootstrap();
                    CollisionSettingsTables.load();
                    // and every team settings table: how teams take each other, and their friendly fire
                    TeamSettingsTables.load();
                    // the notify types both sides have — not for a wire, for the asset files: a type that is
                    // not registered when a clip is read loads as an unknown notify that never fires. The
                    // client adds its sound and effect types on its own side.
                    RuntimeNotifyTypes.bootstrap();
                    // what each asset kind and component needs before its first use (doc 66)
                    BuiltinPreloads.register();
                    // scenes as they are placed, read once for every placement, on either side (doc 65 §10.20)
                    ESAssets.registerSource(SceneAssets.INSTANCE);
                    // the built-in player's model, skeleton and clips, shipped in the jar (doc 71 §11)
                    ESAssets.registerSource(PlayerModelAssets.INSTANCE);
                    // the state tree node types and schemas: a node type not registered when a tree is read
                    // loads as an unknown node, and the tree does not compile
                    StateTreeBuiltins.bootstrap();
                    // the kinds of texture source and of material: a material read before its kind is
                    // registered keeps the binding but cannot draw it
                    RuntimeMaterials.bootstrap();
                    // The tag vocabulary: the framework's own roots, then every table in the
                    // library. Both sides, so an asset read on either names tags that exist; the
                    // wire's index table is built separately, by the server, when it starts
                    // (GameplayTagNetwork) and handed to each client on login.
                    EsGameplayTags.bootstrap();
                    MoverTags.bootstrap();
                    TagTables.load();
                    // the three standard sides and how they take each other (es-builtin-res sheet); nobody is put on
                    // one
                    Teams.registerStandard();
                    // the effects that ship, each the standard tag it gives and the rules behind it (es-builtin-res
                    // sheet)
                    StandardEffects.register();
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
                    // an integrated server and its client, and the two must not answer the same
                    // question the same way.
                    ESAssets.installServer(ESAssets.forServer());
                }));
    }
}
