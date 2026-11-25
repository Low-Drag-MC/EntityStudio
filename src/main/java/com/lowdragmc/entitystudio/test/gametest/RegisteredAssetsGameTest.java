package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.InputActions;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.prefab.AnimBlueprints;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphs;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Everything registered in Java, as the editor's registered folders list it and as a pick from one names it: listed
 * by {@link ESAssets#registeredRefs} for every kind, and found in both spellings — the bare id code writes and the
 * panel's {@code built-in(registered:…)} — by whatever asks for it, in a game with no editor.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RegisteredAssetsGameTest {

    private static final ResourceLocation BLUEPRINT = ResourceLocation.parse("estest:registered/blueprint");

    private RegisteredAssetsGameTest() {}

    /** The rule every registry keeps: what it lists, it finds in either spelling, as the same object. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everythingListedIsFoundInBothSpellings(GameTestHelper helper) {
        List<String> wrong = new ArrayList<>();
        int values = 0;
        for (ESAssetKind<?> kind : ESAssetKinds.all()) {
            for (String id : ESAssets.registeredRefs(kind)) {
                assertTrue(
                        helper, kind + " lists the bare id, not the panel's spelling", !RegistryRefs.isPickerRef(id));
                Object bare = ESAssets.registeredAsset(kind, id);
                if (bare == null) {
                    continue; // code, not a value of the kind: its own registry is asked (below)
                }
                values++;
                if (ESAssets.registeredAsset(kind, RegistryRefs.pickerRef(id)) != bare) {
                    wrong.add(kind + " " + id);
                }
            }
        }
        assertTrue(helper, "each value found as the same object in both spellings, not " + wrong, wrong.isEmpty());
        assertTrue(helper, "and there were values to check: " + values, values > 0);
        helper.succeed();
    }

    /** The shipped ones, each where its kind lists it: inputs, the formulas, the moves, the materials. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatShipsIsListedWithWhatAModRegisters(GameTestHelper helper) {
        assertTrue(
                helper,
                "the built-in actions",
                ESAssets.registeredRefs(ESAssetKinds.INPUT_ACTION).contains(BuiltinInputs.MOVE));
        assertTrue(
                helper,
                "the built-in controls",
                ESAssets.registeredRefs(ESAssetKinds.INPUT_CONTEXT).contains(BuiltinInputs.DEFAULT_CONTROLS));
        assertTrue(
                helper,
                "the Java formulas",
                ESAssets.registeredRefs(ESAssetKinds.CALCULATION).contains(DamageExecution.ID));
        assertTrue(
                helper,
                "the Java moves",
                ESAssets.registeredRefs(ESAssetKinds.MOVE_GRAPH).contains(MoveGraphs.LAUNCH.toString()));
        assertTrue(
                helper,
                "the built-in materials",
                ESAssets.registeredRefs(ESAssetKinds.MATERIAL).contains(MaterialData.PLAYER));
        assertTrue(
                helper,
                "a built-in material is found with no library",
                ESAssets.NONE.get(ESAssetKinds.MATERIAL, MaterialData.PLAYER) != null);
        helper.succeed();
    }

    /** A sequence defined in Java is a registered asset like any other: listed, found in both spellings, and undefined. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDefinedSequenceIsARegisteredAsset(GameTestHelper helper) {
        String id = "estest:registered/sequence";
        Sequences.unregister(id);
        Sequence sequence =
                Sequences.register(id, Sequence.builder().duration(1f).build());
        assertTrue(
                helper, "listed", ESAssets.registeredRefs(ESAssetKinds.SEQUENCE).contains(id));
        assertTrue(
                helper,
                "found by every way in, in both spellings",
                ESAssets.NONE.get(ESAssetKinds.SEQUENCE, id) == sequence
                        && ESAssets.NONE.get(ESAssetKinds.SEQUENCE, RegistryRefs.pickerRef(id)) == sequence
                        && Sequences.find(RegistryRefs.pickerRef(id), false) == sequence
                        && Sequences.find("EStest:Registered/Sequence", false) == sequence);
        Sequences.unregister(id);
        assertTrue(
                helper,
                "and gone once undefined",
                !ESAssets.registeredRefs(ESAssetKinds.SEQUENCE).contains(id) && Sequences.find(id, false) == null);
        helper.succeed();
    }

    /**
     * Code that is not a value of its kind — a blueprint, a move, a formula, an input written in Java — is listed, and
     * its own registry, which is what runs it, takes the panel's spelling as it takes the id.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void codeIsFoundByItsOwnRegistryInBothSpellings(GameTestHelper helper) {
        AnimBlueprintSource source = rootMotion -> null;
        AnimBlueprints.register(BLUEPRINT, source);
        String blueprint = BLUEPRINT.toString();
        assertTrue(
                helper,
                "a blueprint is listed",
                ESAssets.registeredRefs(ESAssetKinds.BLUEPRINT).contains(blueprint));
        assertTrue(
                helper,
                "and is not handed over as a blueprint file",
                ESAssets.NONE.get(ESAssetKinds.BLUEPRINT, blueprint) == null);
        assertTrue(
                helper,
                "a blueprint in both spellings",
                AnimBlueprints.get(RegistryRefs.pickerRef(blueprint)) == source);
        String launch = MoveGraphs.LAUNCH.toString();
        assertTrue(
                helper,
                "a move in both spellings",
                MoveGraphs.get(RegistryRefs.pickerRef(launch)) == MoveGraphs.get(launch)
                        && MoveGraphs.get(launch) != null);
        assertTrue(
                helper,
                "a formula in both spellings",
                Executions.registered(DamageExecution.ID) != null
                        && Executions.registered(RegistryRefs.pickerRef(DamageExecution.ID))
                                == Executions.registered(DamageExecution.ID));
        assertTrue(
                helper,
                "an input in both spellings",
                InputActions.get(BuiltinInputs.MOVE) != null
                        && InputActions.get(RegistryRefs.pickerRef(BuiltinInputs.MOVE))
                                == InputActions.get(BuiltinInputs.MOVE));
        assertTrue(
                helper,
                "and a binding naming it either way binds the one action the input runtime keys it by",
                new InputMappingDef(RegistryRefs.pickerRef(BuiltinInputs.MOVE))
                        .actionId()
                        .equals(BuiltinInputs.MOVE));
        assertTrue(
                helper,
                "a file reference is none of them",
                AnimBlueprints.get("file(./ldlib2/assets/es/blueprint.es_blueprint)") == null
                        && MoveGraphs.get("file(./ldlib2/assets/es/move.es_move)") == null);
        helper.succeed();
    }

    /**
     * What client code builds (the built-in player's blueprint, which only the editor can assemble) is registered as a
     * client-only source: listed in the registered folder, found by a client's library, never by a server's, an
     * integrated one included.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientOnlySourceIsNotAServers(GameTestHelper helper) {
        CompoundTag built = new CompoundTag();
        ESAssets.registerSource(new AssetSource() {
            @Nullable
            @Override
            public <T> T find(ESAssetKind<T> kind, String ref) {
                // both spellings, as every registered source answers (everythingListedIsFoundInBothSpellings)
                String id = RegistryRefs.isPickerRef(ref) ? RegistryRefs.bareId(ref) : ref;
                return kind == ESAssetKinds.BLUEPRINT && CLIENT_BUILT.equals(id) ? kind.cast(built) : null;
            }

            @Override
            public List<String> refs(ESAssetKind<?> kind) {
                return kind == ESAssetKinds.BLUEPRINT ? List.of(CLIENT_BUILT) : List.of();
            }

            @Override
            public boolean isClientOnly() {
                return true;
            }
        });
        ESAssets client = ESAssets.of();
        ESAssets server = ESAssets.forServer();
        assertTrue(
                helper,
                "a client's library finds it and lists it",
                client.get(ESAssetKinds.BLUEPRINT, CLIENT_BUILT) == built
                        && client.refs(ESAssetKinds.BLUEPRINT).contains(CLIENT_BUILT));
        assertTrue(
                helper,
                "a server's neither finds it nor lists it",
                server.get(ESAssetKinds.BLUEPRINT, CLIENT_BUILT) == null
                        && !server.refs(ESAssetKinds.BLUEPRINT).contains(CLIENT_BUILT));
        assertTrue(
                helper,
                "the registered folder lists it, a value",
                ESAssets.registeredRefs(ESAssetKinds.BLUEPRINT).contains(CLIENT_BUILT)
                        && ESAssets.registeredAsset(ESAssetKinds.BLUEPRINT, CLIENT_BUILT) == built);
        helper.succeed();
    }

    private static final String CLIENT_BUILT = "estest_client_built_blueprint";
}
