package com.lowdragmc.entitystudio.runtime.cue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.gui.editor.effects.GameplayCueDocument;
import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link GameplayCueNotifyCodec}: what an {@code es_gameplay_cue} file holds, and the editor's form of it. */
class GameplayCueNotifyCodecTest {

    private static final GameplayTag CRITICAL = GameplayTag.of("effect.critical");

    private static GameplayCueNotifyDef everything() {
        CueParticle spark = new CueParticle(
                "photon:spark",
                CueParticle.Placement.BODY,
                "hand.R",
                true,
                true,
                new Vector3f(0f, 0.5f, 0f),
                new Vector3f(0f, 90f, 0f),
                new Vector3f(2f),
                FirstPersonEffect.HIDE,
                new CueSpawnCondition(
                        0.25f,
                        CueSpawnCondition.LocallyControlledSource.TARGET,
                        CueSpawnCondition.LocallyControlledPolicy.NOT_LOCAL,
                        new GameplayTagRequirements(
                                GameplayTagContainer.of(CRITICAL),
                                GameplayTagContainer.of(GameplayTag.of("effect.test.muffled")),
                                GameplayTagQuery.parse("any(effect.test.loud)")),
                        null));
        CueSound hum = new CueSound(
                "minecraft:block.beacon.ambient",
                "head",
                true,
                0.5f,
                1.5f,
                2f,
                0.25f,
                new CueSpawnCondition(
                        0.75f,
                        CueSpawnCondition.LocallyControlledSource.TARGET,
                        CueSpawnCondition.LocallyControlledPolicy.LOCAL_ONLY,
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.of(GameplayTag.of("state.test.wet")),
                                GameplayTagQuery.EMPTY)));
        return new GameplayCueNotifyDef(
                GameplayTag.of("gameplaycue.test.everything"),
                GameplayCueNotifyDef.Style.LOOPING,
                false,
                CueEffects.of(List.of(CueParticle.of("photon:a", "", false))),
                new CueEffects(
                        List.of(CueParticle.of("photon:b", "", false)),
                        List.of(CueSound.of("minecraft:entity.player.levelup"))),
                new CueEffects(List.of(spark), List.of(hum)),
                CueEffects.of(List.of(
                        CueParticle.following("photon:c", CueParticle.Placement.ABOVE_BODY),
                        CueParticle.following("photon:d", CueParticle.Placement.AROUND_BODY))),
                new CueEffects(null, List.of(CueSound.of("minecraft:block.beacon.deactivate"))));
    }

    @Test
    void aNotifySurvivesTheRoundTrip() {
        GameplayCueNotifyDef written = everything();
        assertEquals(written, GameplayCueNotifyCodec.read(GameplayCueNotifyCodec.write(written)));
    }

    @Test
    void theDefaultsLeaveNothingInTheFile() {
        CompoundTag plain = GameplayCueNotifyCodec.write(new GameplayCueNotifyDef(
                GameplayTag.of("gameplaycue.test.plain"),
                GameplayCueNotifyDef.Style.BURST,
                true,
                new CueEffects(
                        List.of(CueParticle.of("photon:a", "", false)),
                        List.of(CueSound.of("minecraft:entity.player.levelup"))),
                null,
                null,
                null,
                null));
        CompoundTag burst = plain.getCompound("burst");
        CompoundTag particle = burst.getList("particles", 10).getCompound(0);
        assertEquals(List.of("fx"), List.copyOf(particle.getAllKeys()), particle.toString());
        CompoundTag sound = burst.getList("sounds", 10).getCompound(0);
        assertEquals(List.of("sound"), List.copyOf(sound.getAllKeys()), sound.toString());
        assertFalse(plain.contains("override"));
        assertFalse(plain.contains("looping"), "a moment with nothing in it is left out");
    }

    @Test
    void theEditorsFormGivesBackWhatItWasMadeFromAndDropsAHalfFilledRow() {
        GameplayCueNotifyDef def = everything();
        GameplayCueDocument document = GameplayCueDocument.of(def);
        assertEquals(def, document.toDef());

        document.looping().particles().add(new GameplayCueDocument.ParticleRow()); // added, and no FX picked yet
        GameplayCueDocument.SoundRow cleared = new GameplayCueDocument.SoundRow();
        cleared.sound = ""; // and a sound cleared
        document.removal().sounds().add(cleared);
        assertEquals(def, document.toDef(), "a half-filled row does not reach the asset");
    }

    /**
     * A row's tag requirements are the row's own: the Inspector edits the editor's form in place, and neither an asset
     * made from it before nor the asset it was read from may change with it.
     */
    @Test
    void aRowsTagRequirementsAreItsOwn() {
        GameplayCueNotifyDef def = everything();
        GameplayCueDocument document = GameplayCueDocument.of(def);
        GameplayCueNotifyDef made = document.toDef();

        GameplayCueDocument.ParticleRow spark = document.looping().particles().getFirst();
        spark.sourceTagRequirements.require().add(GameplayTag.of("effect.test.edited"));
        spark.targetTagRequirements.ignore().add(GameplayTag.of("state.test.edited"));

        assertEquals(everything(), def, "the asset it was read from");
        assertEquals(everything(), made, "the asset it made before");
        CueSpawnCondition now =
                document.toDef().looping().particles().getFirst().condition();
        assertTrue(now.sourceTagRequirements().require().hasTagExact(GameplayTag.of("effect.test.edited")));
        assertTrue(now.targetTagRequirements().ignore().hasTagExact(GameplayTag.of("state.test.edited")));

        // and what a row hands out is a copy: a caller editing it leaves the row as the asset said
        CueParticle registered = def.looping().particles().getFirst();
        registered.condition().sourceTagRequirements().require().add(GameplayTag.of("effect.test.handed_out"));
        CueSound hum = def.looping().sounds().getFirst();
        hum.condition().targetTagRequirements().ignore().add(GameplayTag.of("state.test.handed_out"));
        assertEquals(everything(), def, "the row handed out copies");

        // and a condition made from requirements somebody keeps editing keeps its own
        GameplayTagRequirements kept = new GameplayTagRequirements();
        CueSpawnCondition made2 = CueSpawnCondition.ALWAYS.withTagRequirements(kept, null);
        kept.require().add(CRITICAL);
        assertTrue(made2.sourceTagRequirements().isEmpty(), "taken as it was given");
    }

    /** An asset's row asks the cue's own tag sets, each its own: the source by the source tags, the target's by its. */
    @Test
    void aRowPlaysOnlyWhenTheCuesTagsMeetIt() {
        CueParticle critOnly = CueParticle.of("photon:big_spark", "", false)
                .onlyWhen(
                        new GameplayTagRequirements(
                                GameplayTagContainer.of(CRITICAL), GameplayTagContainer.EMPTY, GameplayTagQuery.EMPTY),
                        null);
        CueSound dryOnly = CueSound.of("minecraft:block.fire.ambient")
                .onlyWhen(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY,
                                GameplayTagContainer.of(GameplayTag.of("state.test.wet")),
                                GameplayTagQuery.EMPTY));
        GameplayCueParameters crit = told(GameplayTagContainer.of(CRITICAL), GameplayTagContainer.EMPTY);
        GameplayCueParameters plainOnWet =
                told(GameplayTagContainer.EMPTY, GameplayTagContainer.of(GameplayTag.of("state.test.wet")));
        GameplayCueParameters critOnWet =
                told(GameplayTagContainer.of(CRITICAL), GameplayTagContainer.of(GameplayTag.of("state.test.wet")));

        assertTrue(meets(crit, critOnly.condition()));
        assertFalse(meets(plainOnWet, critOnly.condition()));
        assertTrue(meets(crit, dryOnly.condition()));
        assertFalse(meets(critOnWet, dryOnly.condition()));
        assertTrue(
                meets(
                        GameplayCueParameters.NONE,
                        CueSound.of("minecraft:block.fire.ambient").condition()),
                "a row that asks nothing plays for anything");
        assertEquals(
                0.5f,
                new CueParticle(
                                "photon:spark",
                                "",
                                false,
                                null,
                                null,
                                null,
                                new CueSpawnCondition(0.5f, null, null, null, null))
                        .onlyWhen(null, null)
                        .condition()
                        .chanceToPlay(),
                "asking the tags keeps the row's chance");
    }

    private static boolean meets(GameplayCueParameters told, CueSpawnCondition condition) {
        return told.meets(condition.sourceTagRequirements(), condition.targetTagRequirements());
    }

    /**
     * The target's requirements are asked of the target's tags, not the source's — where Unreal's
     * {@code DoesGameplayCueMeetTagRequirements} asks both of the source's.
     */
    @Test
    void theTargetRequirementsAskTheTargetsTags() {
        GameplayTagRequirements wet = new GameplayTagRequirements(
                GameplayTagContainer.of(GameplayTag.of("state.test.wet")),
                GameplayTagContainer.EMPTY,
                GameplayTagQuery.EMPTY);
        GameplayCueParameters wetSource =
                told(GameplayTagContainer.of(GameplayTag.of("state.test.wet")), GameplayTagContainer.EMPTY);
        GameplayCueParameters wetTarget =
                told(GameplayTagContainer.EMPTY, GameplayTagContainer.of(GameplayTag.of("state.test.wet")));

        assertFalse(GameplayCueLibrary.doesGameplayCueMeetTagRequirements(wetSource, null, wet));
        assertTrue(GameplayCueLibrary.doesGameplayCueMeetTagRequirements(wetTarget, null, wet));
        assertTrue(GameplayCueLibrary.doesGameplayCueMeetTagRequirements(wetSource, wet, null));
        assertTrue(
                GameplayCueLibrary.doesGameplayCueMeetTagRequirements(null, null, null),
                "no parameters, no requirements: met");
    }

    /**
     * The two sets cross the wire, and nobody changes them afterwards: a script that broke the struct and a notify
     * share one.
     */
    @Test
    void theTwoTagSetsCrossTheWireAndStayAsTold() {
        GameplayTagContainer source = GameplayTagContainer.of(CRITICAL, GameplayTag.of("effect.damage.fire"));
        GameplayCueParameters sent = told(source, GameplayTagContainer.of(GameplayTag.of("state.test.wet")));
        source.add(GameplayTag.of("effect.test.later"));

        assertFalse(sent.aggregatedSourceTags().hasTag(GameplayTag.of("effect.test.later")), "taken as it was given");
        GameplayCueParameters arrived = GameplayCueParameters.read(sent.write(null), null, null);
        assertEquals(sent.aggregatedSourceTags(), arrived.aggregatedSourceTags());
        assertEquals(sent.aggregatedTargetTags(), arrived.aggregatedTargetTags());
        assertTrue(
                arrived.tagged(CRITICAL, CRITICAL).aggregatedSourceTags().hasTagExact(CRITICAL),
                "and kept as it is handed to the notify that answers it");
        assertThrows(UnsupportedOperationException.class, () -> arrived.aggregatedSourceTags()
                .add(GameplayTag.of("effect.test.later")));
        assertFalse(GameplayCueParameters.NONE.write(null).contains("sourceTags"), "an empty set writes nothing");
        assertEquals(
                net.minecraft.nbt.Tag.TAG_BYTE_ARRAY,
                sent.write(null).get("sourceTags").getId(),
                "as the wire sends tags — by table index when they have one — not as a line of names");
    }

    private static GameplayCueParameters told(GameplayTagContainer source, GameplayTagContainer target) {
        return new GameplayCueParameters(1f, 0f, null, null, null, 1, 1, null, null, null, source, target);
    }
}
