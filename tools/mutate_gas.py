"""Mutation check for the gameplay ability system (doc 33 §11/§12 — M1 and M2: attributes, the
whole effect layer, abilities).

    python tools/mutate_gas.py             # the JUnit table   (seconds each)
    python tools/mutate_gas.py --gametest  # the GameTest table (one full run each, ~35 s)
    python tools/mutate_gas.py --uitest    # the world table    (one client each, ~45 s)

Same runner as tools/mutate_notify.py; only the tables are ours.

Why this file exists at the same time as the code rather than after it: every number in this layer
is invisible. A wrong aggregation formula, a stack that does not stack, an ability that quietly
re-enters — none of them throws, none of them draws anything, and all of them look like balance.
The only thing that distinguishes "the tests pass" from "the tests would notice" is a table like
this one, run.

⚠️ What this does NOT claim to cover, so that a green sweep is not read for more than it is:

  * **The editor's inspector.** ``EffectDocument.buildConfigurator`` and ``AbilityDocument``'s row
    build real configurators; nothing but a UI scenario sees them. The attribute picker's list
    comes from ``AttributeSets.allAttributeIds``, which IS covered — but that the row uses it, and
    that an author can pick from it, is not.
  * **Replication.** ``AbilitySystemComponent.writeAttributes`` / ``readAttributes`` are exercised
    for shape by the state schema tests, but "the number a watcher sees is the number the server
    has" needs two clients, which is an MP scenario (M3).
  * **The on-demand resolution's caching.** ``AssetFile.Cache`` re-reads when the file's timestamp
    moves. Only a test that writes a file twice can see that, and the effect path has no such test
    yet — what IS covered is that a reference resolves at all, and that a missing one is refused.
  * **Effect replication.** The active list is not on the wire (M4), so nothing here covers a
    watcher seeing somebody else's buffs. What IS covered is that an attribute a periodic effect
    moved is announced — in the GameTest table, because the world cannot see it: ``ESStateSync``
    audits every component every 64 ticks and sends whatever it finds, so a missing announcement
    still reaches the client ~3 s late and every world assertion passes.
  * **Executions.** ``UGameplayEffectExecutionCalculation`` is not built; the CUSTOM magnitude is
    its single-value form and is covered.
"""
import pathlib
import importlib.util
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

ATTR = "src/main/java/com/lowdragmc/entitystudio/core/attributes/"
FX = "src/main/java/com/lowdragmc/entitystudio/core/effects/"
ASC = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/AbilitySystemComponent.java"
CODEC = "src/main/java/com/lowdragmc/entitystudio/runtime/asset/EffectCodec.java"
NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsEffectNodes.java"
ACTIVATION = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/AbilityActivation.java"
GRAPH_BODY = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/GraphAbilityBody.java"
JAVA_BODY = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/JavaAbilityBody.java"
MONTAGE_NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsMontageNodes.java"
DEBUG = "src/main/java/com/lowdragmc/entitystudio/runtime/debug/AbilityDebug.java"
#: M3c — a damage formula as a graph (doc 33 §19).
CALC_NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCalculationNodes.java"
SPEC = "src/main/java/com/lowdragmc/entitystudio/core/effects/EffectSpec.java"
EXECUTIONS = "src/main/java/com/lowdragmc/entitystudio/core/effects/Executions.java"
#: M3b-2 — taking Minecraft's behaviours over (doc 33 §18).
BRIDGE = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/VanillaDamageBridge.java"
ATTR_BRIDGE = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/VanillaAttributeBridge.java"
PLAIN_TARGET = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/PlainBodyTarget.java"
PLAIN_EFFECTS = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/PlainBodyEffects.java"
COLLISION_NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCollisionNodes.java"
COLLIDER = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/ColliderComponent.java"
#: doc 41 — the query layer and its nodes.
QUERY_NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCollisionQueryNodes.java"
#: doc 41 C4 — damage and where it came from.
ES_DAMAGE = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/EsDamage.java"
RADIAL = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/RadialDamage.java"
DAMAGE_EVENTS = "src/main/java/com/lowdragmc/entitystudio/runtime/combat/DamageEvents.java"
COMBAT_NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsCombatNodes.java"
VANILLA_HITS = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/VanillaHits.java"
PROJECTILE_MIXIN = "src/main/java/com/lowdragmc/entitystudio/mixin/ProjectileUtilMixin.java"
CONTAINER_MIXIN = "src/main/java/com/lowdragmc/entitystudio/mixin/LivingEntityDamageContainerMixin.java"
ASSETS = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/GameplayAssets.java"
BUILTIN = "src/main/java/com/lowdragmc/entitystudio/gui/editor/resource/RegistryBuiltinProvider.java"
#: doc 41 C6.1 — target actors and the wait on them.
WAIT_TARGET_DATA = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/tasks/WaitTargetDataTask.java"
TARGET_ACTOR = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/target/GameplayAbilityTargetActor.java"
TRACE_ACTOR = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/target/TraceTargetActor.java"
GROUND_TRACE = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/target/GroundTraceTargetActor.java"
TRACE_QUERY = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/TraceQuery.java"

AGG_SUITE = "*AggregatorTest*"
ATTR_SUITE = "*AttributeContainerTest*"
FX_SUITE = "*EffectApplicationTest*"
ENGINE_SUITE = "*ActiveEffectsTest*"
CODEC_SUITE = "*EffectCodecTest*"
EXEC_SUITE = "*ExecutionsTest*"
DOC_SUITE = "*EffectDocumentTest*"
DOCUMENT = "src/main/java/com/lowdragmc/entitystudio/gui/editor/effects/EffectDocument.java"
EXEC_ROW = "src/main/java/com/lowdragmc/entitystudio/gui/editor/effects/EffectExecutionRow.java"

MUTATIONS = [
    # ---- the registry's entries are built-ins of the same library (doc 33 §32) ----
    # ⭐⭐⭐ The one that would ship green. A picked built-in is stored as the browser spells it —
    # built-in(es:damage) — and the registry is keyed by the bare id. Without the unwrapping the
    # editor still resolves it (it has a library to fall back on) and a DEDICATED SERVER does not:
    # the effect works in every place the author can look and is null in play.
    ("com.lowdragmc.entitystudio.runtime.ability.GameplayAssetsTest",
     "a built-in picked in the editor is not recognised anywhere without a library",
     ASSETS,
     "        if (ref.startsWith(BUILTIN_PREFIX) && ref.endsWith(\")\")) {\n"
     "            return ref.substring(BUILTIN_PREFIX.length(), ref.length() - 1);\n        }",
     "        { }"),

    # ---- Stacks on an application (doc 33 §31): Unreal's ApplyGameplayEffect...(…, Stacks) ----
    # ⭐⭐ The whole point. Ignoring the count turns one application of three into one of one, which
    # every OTHER stacking test still passes — only the one-node reading sees it.
    ("com.lowdragmc.entitystudio.core.effects.ActiveEffectsTest",
     "an application's stack count is ignored, so asking for three gives one",
     FX + "ActiveEffects.java",
     "            effect.setStacks(capStacks(def, effect.stacks() + spec.stacks()));",
     "            effect.setStacks(capStacks(def, effect.stacks() + 1));"),
    ("com.lowdragmc.entitystudio.core.effects.ActiveEffectsTest",
     "a first application ignores its stack count",
     FX + "ActiveEffects.java",
     "        effect.setStacks(capStacks(def, spec.stacks()));",
     "        { }"),
    # ⚠️ The clamp on the FIRST application is a separate line from the one on stacking — Unreal has
    # both, and without this one a single application walks straight past the limit.
    ("com.lowdragmc.entitystudio.core.effects.ActiveEffectsTest",
     "a first application is not capped, so one of them can pass a limit every later one respects",
     FX + "ActiveEffects.java",
     "        return def.stackLimit() > 0 ? Math.min(capped, def.stackLimit()) : capped;",
     "        return capped;"),
    ("com.lowdragmc.entitystudio.core.effects.ActiveEffectsTest",
     "an instant effect ignores its stack count, so a three-stack hit does single damage",
     FX + "ActiveEffects.java",
     "            execute(spec, spec.stacks());",
     "            execute(spec, 1);"),
    # ⚠️ Unreal's bFactorInStackCount. Surviving would mean nothing reads the flag — which is how it
    # would ship as a checkbox that decorates the editor and does nothing.
    ("com.lowdragmc.entitystudio.core.effects.ActiveEffectsTest",
     "the stacks-scale-modifiers switch is ignored, so turning it off changes nothing",
     FX + "ActiveEffects.java",
     "        return def != null && !def.factorInStackCount() ? magnitude : stacked(magnitude, op, stacks);",
     "        return stacked(magnitude, op, stacks);"),
    ("com.lowdragmc.entitystudio.core.effects.EffectCodecTest",
     "the stacks-scale-modifiers switch is not saved, so the editor resets it on the next Save",
     CODEC,
     "            if (!effect.factorInStackCount()) {\n"
     "                stacking.putBoolean(\"factorInStackCount\", false);\n            }",
     "            { }"),
    ("com.lowdragmc.entitystudio.core.effects.EffectCodecTest",
     "an effect written before the switch existed reads back with stacks no longer scaling",
     CODEC,
     "            builder.factorInStackCount(!stacking.contains(\"factorInStackCount\")\n"
     "                    || stacking.getBoolean(\"factorInStackCount\"));",
     "            builder.factorInStackCount(stacking.getBoolean(\"factorInStackCount\"));"),

    # ---- review round 2026-09-20: the defects two read-only agents found and I reproduced ----
    ("com.lowdragmc.entitystudio.core.effects.ActiveEffectsTest",
     "a live capture is never re-read, so snapshot and live behave the same (the third time)",
     FX + "ActiveEffects.java",
     "            if (def.readsLiveAttributes()) {\n                changed |= refreshLiveModifiers(effect);\n            }",
     "            { }"),
    ("com.lowdragmc.entitystudio.core.effects.ActiveEffectsTest",
     "a live effect is reinstalled every tick whether or not the answer moved",
     FX + "ActiveEffects.java",
     "            if (Float.compare(now, installed[i]) != 0) {",
     "            if (true) {"),
    ("com.lowdragmc.entitystudio.core.effects.ActiveEffectsTest",
     "a period of nothing is compared by identity, so any other instance of zero ticks a "
     "thousand times a second",
     FX + "EffectDef.java",
     "        return duration.lasts() && !period.isNothing();",
     "        return duration.lasts() && period != EffectMagnitude.ZERO;"),
    ("com.lowdragmc.entitystudio.core.effects.ActiveEffectsTest",
     "a period that evaluates to nothing is clamped to a millisecond instead of being refused",
     FX + "ActiveEffects.java",
     "                if (period <= 0f) {",
     "                if (false) {"),
    ("com.lowdragmc.entitystudio.core.effects.ActiveEffectsTest",
     "an effect that starts inhibited keeps the tags its components granted",
     FX + "ActiveEffects.java",
     "        if (!allowed) {\n            setInhibited(effect, true);\n        }",
     "        effect.setInhibited(!allowed);"),

    # ---- a calculation's class defaults, round-tripped and enforced ----
    ("com.lowdragmc.entitystudio.runtime.asset.CalculationCodecTest",
     "an empty declaration denies everything, which zeroes every formula written before the field existed",
     "src/main/java/com/lowdragmc/entitystudio/core/effects/CalculationSettings.java",
     "        if (capture.isEmpty() || wanted == null || wanted.isEmpty()) {",
     "        if (wanted == null || wanted.isEmpty()) {"),
    ("com.lowdragmc.entitystudio.runtime.asset.CalculationCodecTest",
     "a declaration ignores which side it named, so declaring the target's armour allows the source's",
     "src/main/java/com/lowdragmc/entitystudio/core/effects/CalculationSettings.java",
     "            if (declared.attribute().id().equals(wanted.attribute().id())\n"
     "                    && declared.side() == wanted.side()) {",
     "            if (declared.attribute().id().equals(wanted.attribute().id())) {"),
    ("com.lowdragmc.entitystudio.runtime.asset.CalculationCodecTest",
     "a capture's snapshot flag is dropped on the way to disk",
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/CalculationCodec.java",
     "            tag.put(\"capture\", writeCaptures(settings.capture()));",
     "            tag.put(\"capture\", new ListTag());"),

    # ---- the aggregation formula, which every buff in the game is a term in ----
    (AGG_SUITE,
     "the additive multiply composes instead of adding its fractions, so 50% + 50% is 2.25",
     ATTR + "Aggregator.java",
     "                case MULTIPLY_ADDITIVE -> multiplicative += mod.magnitude - ModOp.MULTIPLY_ADDITIVE.bias();",
     "                case MULTIPLY_ADDITIVE -> multiplicative *= mod.magnitude;"),
    (AGG_SUITE,
     "the compound multiply adds its fractions instead of composing, so it is the other multiply",
     ATTR + "Aggregator.java",
     "                case MULTIPLY_COMPOUND -> compound *= mod.magnitude;",
     "                case MULTIPLY_COMPOUND -> compound += mod.magnitude - 1f;"),
    (AGG_SUITE,
     "the final add lands inside the multiplies, so a percentage scales a flat bonus",
     ATTR + "Aggregator.java",
     "        return ((base + additive) * multiplicative / division * compound) + finalAdd;",
     "        return ((base + additive + finalAdd) * multiplicative / division * compound);"),
    (AGG_SUITE,
     "an override is the last one rather than the first",
     ATTR + "Aggregator.java",
     "                case OVERRIDE -> {\n                    return mod.magnitude;\n                }",
     "                case OVERRIDE -> {\n                    finalAdd = mod.magnitude;\n                }"),
    (AGG_SUITE,
     "a divisor of zero reaches the division",
     ATTR + "Aggregator.java",
     "        if (Math.abs(division) < NEARLY_ZERO) {",
     "        if (false) {"),
    (AGG_SUITE,
     "the compound multiply's bias is one, which a stacked modifier would then read",
     ATTR + "ModOp.java",
     "            case MULTIPLY_ADDITIVE, DIVIDE_ADDITIVE -> 1f;",
     "            case MULTIPLY_ADDITIVE, DIVIDE_ADDITIVE, MULTIPLY_COMPOUND -> 1f;"),
    (AGG_SUITE,
     "modifiers are removed by value rather than by what put them there",
     ATTR + "Aggregator.java",
     "        return mods.removeIf(mod -> mod.source == source);",
     "        return mods.removeIf(mod -> true);"),
    (AGG_SUITE,
     "an operator name this build does not know throws instead of degrading",
     ATTR + "ModOp.java",
     "        return ADD_BASE;",
     "        throw new IllegalArgumentException(String.valueOf(name));"),

    # ---- the two values, and the bounds ----
    (ATTR_SUITE,
     "a modifier moves the base, so removing a buff cannot put anything back",
     ATTR + "AttributeContainer.java",
     "        entry.aggregator.add(source, op, magnitude);",
     "        entry.base += magnitude;"),
    (ATTR_SUITE,
     "the constant bounds are not applied, so health goes negative",
     ATTR + "AttributeContainer.java",
     "        float bounded = entry.def.clamp(value);",
     "        float bounded = value;"),
    (ATTR_SUITE,
     "the attribute-valued bound is not applied, so health passes its maximum",
     ATTR + "AttributeContainer.java",
     "        return entry.clamp == null ? bounded : entry.def.clamp(entry.clamp.clamp(this, entry.def, bounded));",
     "        return bounded;"),
    (ATTR_SUITE,
     "a ceiling moving does not drag what it bounds with it",
     ATTR + "AttributeSets.java",
     "                owner.recompute(value);",
     "                { }"),
    (ATTR_SUITE,
     "listeners hear a change that did not happen",
     ATTR + "AttributeContainer.java",
     "        if (updated == entry.current) {\n            return;\n        }",
     "        if (false) {\n            return;\n        }"),
    (ATTR_SUITE,
     "granting a set again resets what the body already had",
     ATTR + "AttributeContainer.java",
     "            if (entries.putIfAbsent(def.id(), new Entry(def)) == null) {",
     "            if (entries.put(def.id(), new Entry(def)) == null) {"),
    (ATTR_SUITE,
     "a meta attribute is allowed to replicate",
     ATTR + "AttributeDef.java",
     "            replicate = false;",
     "            replicate = replicate;"),

    # ---- applying an effect ----
    (FX_SUITE,
     "an instant effect adds a modifier instead of moving the base",
     FX + "EffectApplication.java",
     "            target.setBase(attribute, applyToBase(target.base(attribute), modifier.op(),\n"
     "                    spec.magnitudeOf(modifier, target)));",
     "            target.addModifier(1, attribute, modifier.op(), spec.magnitudeOf(modifier, target));"),
    (FX_SUITE,
     "the instant arithmetic is the aggregation one, so a 1.5 multiply adds half",
     FX + "EffectApplication.java",
     "            case MULTIPLY_ADDITIVE, MULTIPLY_COMPOUND -> base * magnitude;",
     "            case MULTIPLY_ADDITIVE, MULTIPLY_COMPOUND -> base * (1f + magnitude);"),
    (FX_SUITE,
     "an instant divide by zero reaches the division",
     FX + "EffectApplication.java",
     "            case DIVIDE_ADDITIVE -> Math.abs(magnitude) < 1e-8f ? base : base / magnitude;",
     "            case DIVIDE_ADDITIVE -> base / magnitude;"),
    (FX_SUITE,
     "a lasting effect is applied as if it were instant",
     FX + "EffectApplication.java",
     "        if (effect.duration().lasts()) {",
     "        if (false) {"),
    (FX_SUITE,
     "an empty row survives into the runtime and modifies the attribute called nothing",
     FX + "EffectDef.java",
     "                if (modifier != null && !modifier.isEmpty()) {",
     "                if (modifier != null) {"),

    # ---- durations, periods, stacking, components, inhibition (M2) ----
    (ENGINE_SUITE,
     "a periodic effect's modifiers also go into the aggregators, so every tick counts twice",
     FX + "ActiveEffects.java",
     "        if (effect.def().isPeriodic()) {\n            return;\n        }",
     "        if (false) {\n            return;\n        }"),
    (ENGINE_SUITE,
     "a long frame fires one tick instead of every tick it contains",
     FX + "ActiveEffects.java",
     "                while (effect.untilNextTick() <= 0f) {",
     "                if (effect.untilNextTick() <= 0f) {"),
    (ENGINE_SUITE,
     "components are not told about an application, so an instant antidote cures nothing",
     FX + "ActiveEffects.java",
     "        for (EffectComponent component : def.components()) {\n"
     "            component.onApplied(target, spec);\n        }",
     "        { }"),
    (ENGINE_SUITE,
     "an unmet ongoing requirement removes the effect instead of suspending it",
     FX + "ActiveEffects.java",
     "                if (shouldBeInhibited != effect.isInhibited()) {\n"
     "                    setInhibited(effect, shouldBeInhibited);\n                    changed = true;\n                }",
     "                if (shouldBeInhibited) {\n                    remove(effect.handle());\n"
     "                    continue;\n                }"),
    (ENGINE_SUITE,
     "an inhibited effect's clock keeps running while it is dormant",
     FX + "ActiveEffects.java",
     "            if (effect.isInhibited()) {\n                continue;   // dormant: no ticks, no clock\n            }",
     "            if (false) {\n                continue;\n            }"),
    (ENGINE_SUITE,
     "a stack is a second effect rather than one effect worth more",
     FX + "ActiveEffects.java",
     "        ActiveEffect existing = def.stacking() == Stacking.Type.NONE ? null : findStack(def, sourceId);",
     "        ActiveEffect existing = null;"),
    (ENGINE_SUITE,
     "stacking by source ignores who applied it, so two archers share one stack",
     FX + "ActiveEffects.java",
     "            if (def.stacking() == Stacking.Type.AGGREGATE_BY_SOURCE && effect.sourceId() != sourceId) {\n"
     "                continue;\n            }",
     "            if (false) {\n                continue;\n            }"),
    (ENGINE_SUITE,
     "the stack limit is not enforced",
     FX + "ActiveEffects.java",
     "        boolean atLimit = def.stackLimit() > 0 && effect.stacks() >= def.stackLimit();",
     "        boolean atLimit = false;"),
    (ENGINE_SUITE,
     "stack count scales a modifier without taking the operator's bias out first",
     FX + "ActiveEffects.java",
     "        float bias = op.bias();\n        return bias + (magnitude - bias) * stacks;",
     "        return magnitude * stacks;"),
    (ENGINE_SUITE,
     "every stack policy refreshes the duration",
     FX + "ActiveEffects.java",
     "            case NEVER_REFRESH -> { }",
     "            case NEVER_REFRESH -> effect.setRemainingSeconds(spec.durationSeconds(target.attributes()));"),
    (ENGINE_SUITE,
     "an expiring stack takes the whole effect however the policy is set",
     FX + "ActiveEffects.java",
     "        switch (def.stackExpiration()) {",
     "        remove(effect.handle());\n        if (true) return;\n        switch (def.stackExpiration()) {"),
    (ENGINE_SUITE,
     "a dormant immunity still protects",
     FX + "ActiveEffects.java",
     "            if (effect.isInhibited()) {\n                continue;   // a dormant immunity does not protect\n            }",
     "            if (false) {\n                continue;\n            }"),
    (ENGINE_SUITE,
     "a granted tag is kept while the effect is inhibited",
     FX + "EffectComponents.java",
     "                if (inhibited) {\n                    target.removeTag(tag, 1);",
     "                if (false) {\n                    target.removeTag(tag, 1);"),
    # ⚠️ Not the codec's snapshot getter: that form was an EQUIVALENT mutant, because nothing reads
    # the DFU codec — the file form is EffectCodec's NBT. The behaviour lives in readsLive.
    (ENGINE_SUITE,
     "every capture claims to need re-reading, so a snapshot is not one",
     FX + "EffectMagnitude.java",
     "        return type == MagnitudeType.ATTRIBUTE_BASED && !capture.snapshot();",
     "        return true;"),
    (ENGINE_SUITE,
     "an attribute-based magnitude always reads the target, whichever side it names",
     FX + "EffectMagnitude.java",
     "                var from = capture.side() == AttributeCapture.Side.SOURCE ? source : target;",
     "                var from = target;"),
    (ENGINE_SUITE,
     "a modifier's tag filter is ignored",
     FX + "EffectModifier.java",
     "        return targetTags.isEmpty() || (target != null && target.hasAll(targetTags));",
     "        return true;"),

    # ---- what a tick announces, which is the only reason anybody else sees a poison ----
    (ENGINE_SUITE,
     "a tick that executed a periodic effect reports that nothing happened, so no other copy of the "
     "body is ever told the number moved",
     FX + "ActiveEffects.java",
     "                    effect.setUntilNextTick(effect.untilNextTick() + period);\n"
     "                    changed = true;",
     "                    effect.setUntilNextTick(effect.untilNextTick() + period);"),
    (ENGINE_SUITE,
     "an effect running out is not announced, so the modifiers it gave back are given back only here",
     FX + "ActiveEffects.java",
     "                    expire(effect);\n                    changed = true;",
     "                    expire(effect);"),
    (ENGINE_SUITE,
     "every tick announces a change, so a body with one buff on it replicates on every frame forever",
     FX + "ActiveEffects.java",
     "        boolean changed = false;",
     "        boolean changed = true;"),

    # ---- the file format ----
    (CODEC_SUITE,
     "the operator is written by ordinal, which reordering the enum would then change the meaning of",
     CODEC,
     "            each.putString(\"op\", modifier.op().name());",
     "            each.putInt(\"op\", modifier.op().ordinal());"),
    (CODEC_SUITE,
     "an unknown operator loses its whole line rather than degrading",
     CODEC,
     "            modifiers.add(readModifier(modifiersTag.getCompound(i)));",
     "            CompoundTag line = modifiersTag.getCompound(i);\n"
     "            if (line.contains(\"op\") && ModOp.byName(line.getString(\"op\")) == ModOp.ADD_BASE\n"
     "                    && !line.getString(\"op\").equals(\"ADD_BASE\")) continue;\n"
     "            modifiers.add(readModifier(line));"),

    # ---- M3a: executions ------------------------------------------------------------------
    # ⚠️ The arithmetic here is three lines; what is worth breaking is ORDER and SCOPE, which is
    # what these aim at. An entry that only changed a number would be killed by any test at all.
    (EXEC_SUITE,
     "executions run before the modifiers, so 'strip the armour then compute damage' means nothing",
     FX + "ActiveEffects.java",
     # ⚠️ Expressed as "run them early" rather than "delete the late call", because a replacement
     # that is a SUBSTRING of what it replaces makes verify_no_mutations read the CLEAN tree as
     # still mutated — which it did, once.
     "        AttributeContainer attributes = target.attributes();\n"
     "        for (EffectModifier modifier : spec.def().modifiers()) {",
     "        AttributeContainer attributes = target.attributes();\n"
     "        runExecutions(spec, stacks);\n"
     "        for (EffectModifier modifier : spec.def().modifiers()) {"),
    (EXEC_SUITE,
     "a scoped modifier is written to the attribute instead of folded into the calculation",
     FX + "ExecutionContext.java",
     "                captures.put(key, EffectApplication.applyToBase(base, scoped.op(), magnitude));",
     "                if (from != null) from.setBase(scoped.capture().attribute().id(),\n"
     "                        EffectApplication.applyToBase(base, scoped.op(), magnitude));"),
    (EXEC_SUITE,
     "a scoped modifier is ignored, so the calculation reads the raw attribute",
     FX + "ExecutionContext.java",
     "        Float adjusted = scopedCaptures.get(keyOf(capture));\n        if (adjusted != null) {",
     "        Float adjusted = null;\n        if (adjusted != null) {"),
    (EXEC_SUITE,
     "a capture is keyed by attribute alone, so a scoped modifier on the source moves the target's",
     FX + "ExecutionContext.java",
     "        return capture.side().name() + '|' + capture.calculation().name() + '|' "
     "+ capture.attribute().id();",
     "        return capture.attribute().id();"),
    (EXEC_SUITE,
     "the stack count is applied to an execution's output even when it said it had done it",
     FX + "ActiveEffects.java",
     "                boolean scale = !output.isStackCountHandledManually();",
     "                boolean scale = true;"),
    (EXEC_SUITE,
     "the stack count is never applied to an execution's output",
     FX + "ActiveEffects.java",
     "                boolean scale = !output.isStackCountHandledManually();",
     "                boolean scale = false;"),
    (EXEC_SUITE,
     "a row with no calculation holds its effects back instead of applying them",
     FX + "ActiveEffects.java",
     "            boolean triggerConditional = true;\n            if (def.hasCalculation()) {",
     "            boolean triggerConditional = def.hasCalculation();\n            if (def.hasCalculation()) {"),
    (EXEC_SUITE,
     "a missing calculation fires the effects it would have gated",
     FX + "ActiveEffects.java",
     "                if (!Executions.run(def.calculation(), context, output, spec.calculationLibrary())) {\n"
     "                    // nothing registered under that name: it has already said so, and a row whose\n"
     "                    // calculation is missing must not fire the effects it would have gated\n"
     "                    continue;\n                }",
     "                Executions.run(def.calculation(), context, output, spec.calculationLibrary());"),
    (EXEC_SUITE,
     "an execution that said the hit came to nothing brings its effects anyway",
     FX + "ActiveEffects.java",
     "                triggerConditional = output.shouldTriggerConditionalEffects();",
     "                triggerConditional = true;"),
    (EXEC_SUITE,
     "a conditional effect ignores the tags the applier was required to have",
     FX + "ConditionalEffect.java",
     "        return requiredSourceTags.isEmpty() || (sourceTags != null "
     "&& sourceTags.hasAll(requiredSourceTags));",
     "        return true;"),
    (EXEC_SUITE,
     "a conditional effect is looked up in the victim's library instead of the applier's",
     FX + "ActiveEffects.java",
     "        EffectDef def = from.library() == null ? null : from.library().apply(ref);\n"
     "        if (def == null && resolver != null) {\n            def = resolver.apply(ref);\n        }",
     "        EffectDef def = resolver == null ? null : resolver.apply(ref);"),

    # ---- M3a: the meta attributes ----------------------------------------------------------
    # ⚠️ Inside the emit loop, NOT a second call after runExecutions — that was the first version of
    # this entry and it SURVIVED, because consuming an already-empty scratchpad does nothing. An
    # equivalent mutation reads as "nobody tested this" when the truth is "this mutation is a no-op".
    (EXEC_SUITE,
     "the damage scratchpad is consumed after every emitted modifier instead of once at the end",
     FX + "ActiveEffects.java",
     "                    attributes.setBase(id,\n"
     "                            EffectApplication.applyToBase(attributes.base(id), emitted.op(), magnitude));",
     "                    attributes.setBase(id,\n"
     "                            EffectApplication.applyToBase(attributes.base(id), emitted.op(), magnitude));\n"
     "                    AttributeSets.consumeMeta(attributes);"),
    (EXEC_SUITE,
     "damage heals instead of hurting",
     ATTR + "AttributeSets.java",
     "        any |= consume(container, DAMAGE, -1f, onDamage);",
     "        any |= consume(container, DAMAGE, 1f, onDamage);"),
    (EXEC_SUITE,
     "the scratchpad is left full, so the next effect adds the last hit again",
     ATTR + "AttributeSets.java",
     "        container.setBase(meta, 0f);",
     ""),

    # ---- M3a: the snapshot the spec has always claimed to take ------------------------------
    (EXEC_SUITE,
     "the source snapshot is the live container, so buffing the archer moves the arrow already flying",
     FX + "EffectSpec.java",
     "        this.sourceSnapshot = source == null ? null : source.snapshot();",
     "        this.sourceSnapshot = source;"),
    (EXEC_SUITE,
     "every source capture is frozen, so a live one stops following the caster",
     FX + "EffectSpec.java",
     "        return capture != null && !capture.snapshot() ? liveSource() : sourceSnapshot;",
     "        return sourceSnapshot;"),
    (EXEC_SUITE,
     "a snapshot freezes the current into the base, so a BASE_VALUE capture reads the buffed number",
     ATTR + "AttributeContainer.java",
     "            frozen.base = each.getValue().base;",
     "            frozen.base = each.getValue().current;"),

    # ---- M3a: the built-in formula ----------------------------------------------------------
    (EXEC_SUITE,
     "the damage formula ignores armour",
     FX + "DamageExecution.java",
     "        float dealt = Math.max(0f, raw * multiplier - armour);",
     "        float dealt = Math.max(0f, raw * multiplier);"),
    (EXEC_SUITE,
     "armour over the damage heals the victim instead of blocking",
     FX + "DamageExecution.java",
     "        float dealt = Math.max(0f, raw * multiplier - armour);",
     "        float dealt = raw * multiplier - armour;"),
    (EXEC_SUITE,
     "the multiplier is applied after armour rather than before",
     FX + "DamageExecution.java",
     "        float dealt = Math.max(0f, raw * multiplier - armour);",
     "        float dealt = Math.max(0f, (raw - armour) * multiplier);"),
    (EXEC_SUITE,
     "the attacker's power is ignored when nothing set the damage by name",
     FX + "DamageExecution.java",
     "        float raw = context.setByCaller(DAMAGE_CALLER,\n"
     "                context.captureSource(AttributeSets.ATTACK_POWER));",
     "        float raw = context.setByCaller(DAMAGE_CALLER, 0f);"),
    (EXEC_SUITE,
     "a fully blocked hit still brings the effects it would have brought",
     FX + "DamageExecution.java",
     "        if (dealt <= 0f) {\n            output.setTriggerConditionalEffects(false);\n        }",
     ""),
    (EXEC_SUITE,
     "the formula reads the victim's attack power rather than the attacker's",
     FX + "DamageExecution.java",
     "                context.captureSource(AttributeSets.ATTACK_POWER));",
     "                context.captureTarget(AttributeSets.ATTACK_POWER));"),

    # ---- M3a: the codec ---------------------------------------------------------------------
    (CODEC_SUITE,
     "an execution's scoped modifiers are not written, so a head shot loses its multiplier",
     CODEC,
     "            each.put(\"scoped\", scoped);",
     ""),
    (CODEC_SUITE,
     "an execution's conditional effects are not written",
     CODEC,
     "            each.put(\"conditional\", conditional);",
     ""),
    (CODEC_SUITE,
     "an execution's passed-in tags are not written, so a shared formula loses its branch",
     CODEC,
     "            each.put(\"passedInTags\", writeTags(execution.passedInTags()));",
     ""),

    # ---- M3c: the editor keeps what it opened (doc 33 §19.6) ----------------------------------
    # ⚠️⚠️⚠️ The document is a LOSSY COPY by construction: every field has to be read in `of` and
    # written in `toDef`, and one somebody forgot is not a compile error, not a warning and not
    # visible in the inspector — it is an asset that comes back from a Save with part of itself
    # missing. Executions were in neither direction for as long as they existed.
    (DOC_SUITE,
     "opening an effect drops its executions, so saving it deletes the whole damage pipeline",
     DOCUMENT,
     "        for (com.lowdragmc.entitystudio.core.effects.ExecutionDef execution : def.executions()) {\n"
     "            document.executionRows.add(EffectExecutionRow.of(execution));\n        }",
     "        { }"),
    (DOC_SUITE,
     "saving an effect drops its executions",
     DOCUMENT,
     "        for (EffectExecutionRow row : executionRows) {",
     "        for (EffectExecutionRow row : java.util.List.<EffectExecutionRow>of()) {"),
    (DOC_SUITE,
     "a row hands out its live tag container, so an asset changes under the runtime when somebody "
     "types in the inspector",
     EXEC_ROW,
     "        return new ExecutionDef(calculation,\n"
     "                GameplayTagContainer.of(passedInTags.explicit()).immutable(), modifiers, effects);",
     "        return new ExecutionDef(calculation, passedInTags, modifiers, effects);"),
    (DOC_SUITE,
     "a conditional row with no effect named is saved as an empty reference",
     EXEC_ROW,
     "            if (!row.effect.isEmpty()) {\n                effects.add(row.toConditional());\n            }",
     "            effects.add(row.toConditional());"),

    # ---- the debug overlay's readings (es_attribute_debug caught it under a loaded sweep) ----
    ("*AbilityDebugReceiverTest*",
     "a reading that lands after the subscription was dropped is kept, and stays",
     "src/main/java/com/lowdragmc/entitystudio/runtime/debug/AbilityDebugReceiver.java",
     "        if (sent.contains(snapshot.entityId())) {",
     "        if (true) {"),
]

EXEC_CTX ="src/main/java/com/lowdragmc/entitystudio/core/effects/ExecutionContext.java"
CALC_CODEC = "src/main/java/com/lowdragmc/entitystudio/runtime/asset/CalculationCodec.java"

GAMETEST_MUTATIONS = [
    # ---- ability tasks (doc 33 §26) ----
    # ⭐ The teardown, which is the whole reason AbilityTask exists rather than a node registering a
    # listener itself. ⚠️ Killable only because the test counts LISTENERS: the first version of it
    # asserted "the graph did not resume", which a second guard already guarantees, and it stayed
    # green with this line deleted.
    ("a task's subscription outlives the ability that took it on",
     ACTIVATION,
     "            for (AbilityTask task : running) {\n                task.cancel();\n            }",
     "            running.clear();"),
    # ⚠️ The direction of the pair. For a round only the "added" arm had a caller and this would have
    # survived: three tests built the added node and nothing built the removed one.
    ("Wait Gameplay Tag Removed waits for the tag to ARRIVE, so it fires on the wrong edge",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTaskNodes.java",
     "            awaitTag(ctx, optionValue(TAG_OPTION, String.class, \"\"), \"removed\", false,",
     "            awaitTag(ctx, optionValue(TAG_OPTION, String.class, \"\"), \"removed\", true,"),
    # the other half: a wait that never registers is a graph that stops dead at the node
    ("a started task is never registered, so the wait hangs and the ability never continues",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTasks.java",
     "        activation.beginTask(id, task);",
     "        if (task == null) { activation.beginTask(id, task); }"),
    # ---- review round 2026-09-21: found by an agent, each reproduced before fixing ----
    # ⭐⭐ The first self-removing attribute listener in the repo. Indexing the live list steps over
    # the listener AFTER the one that removes itself, so a second ability waiting on the same
    # attribute hangs, silently. The two sibling containers already copied; this one did not.
    ("an attribute listener that removes itself makes the next one miss the change",
     "src/main/java/com/lowdragmc/entitystudio/core/attributes/AttributeContainer.java",
     "        for (Listener listener : listeners.toArray(new Listener[0])) {\n"
     "            listener.onAttributeChanged(this, entry.def, previous, updated);",
     "        for (int i = 0; i < listeners.size(); i++) {\n"
     "            listeners.get(i).onAttributeChanged(this, entry.def, previous, updated);"),
    # ⭐ The event that triggered an ability has to reach the graph — Unreal's CurrentEventData.
    ("a triggered ability cannot read the event that started it",
     ACTIVATION,
     "        this.event = event;",
     "        this.event = null;"),
    # ⚠️ An ability must not cancel itself with its own cancel set. Unreal excludes the requesting
    # ability explicitly; we used to rely on it not counting as active yet, which stopped being true.
    ("an ability whose cancel set matches its own asset tags cancels itself as it starts",
     ASC,
     "            if (spec != except && spec.isActive()",
     "            if (spec.isActive()"),

    # ---- target data / area attacks (doc 33 §28) ----
    # ⚠️ "an area attack hits the body that cast it" used to be here, guarding a skip of the caster. C5 took
    # the skip out on purpose — Unreal applies to whatever the target data names, and leaving yourself out
    # is Filter Target Data with No Self — and its opposite is "C5 the caster is quietly skipped again".
    # ⚠️ A body with no ability system is almost everything a character fights in Minecraft. Skipping
    # it makes an area attack look broken the first time it is used on a crowd of zombies.
    ("an area attack passes over everything that has no ability system",
     ASC,
     "            if (plain != null && plain.apply(spec, sourceId)) {",
     "            if (plain == null) {"),
    # ⚠️⚠️ "an area attack resolves on a client too" is NOT an entry here, and the reason is worth
    # writing down rather than leaving as an absence: every GameTest runs on a server, so
    # `!isAuthority()` is false in all of them and the mutation is a permanent survivor. Tried, and
    # removed rather than kept as coverage that is not there. Reaching it needs a second process —
    # an MP scenario — which the whole ability layer still lacks (doc 33 §11's own "not covered" list).

    # ---- gameplay events and triggers (doc 33 §27) ----
    # ⭐ The trigger is what makes an ability an ASSET: the sender names no ability.
    ("an event never starts the ability that declared a trigger for it",
     ASC,
     "                        && event.tag().matches(trigger.tag())\n"
     "                        && internalTryActivateAbility(spec.handle(), scopedPredictionKey, event)) {",
     "                        && event.tag().matches(trigger.tag())\n"
     "                        && (false)) {"),
    # ⚠️ Hierarchy in the right DIRECTION: event.hit.critical reaches a trigger on event.hit, and a
    # trigger on event.hit.critical is NOT reached by event.hit. Swapping the two reads as working.
    ("an event's tag is matched the wrong way round, so detail stops reaching the general case",
     ASC,
     "                        && event.tag().matches(trigger.tag())",
     "                        && trigger.tag().matches(event.tag())"),
    # and the listener half, whose teardown the event task's test counts
    ("a gameplay event reaches the abilities but nothing that was waiting on it",
     ASC,
     "                registration.listener().onGameplayEvent(event);\n                answered++;",
     "                answered++;"),

    # ⚠️⚠️ The hooks are installed lazily by whoever first asks to LISTEN, and a triggered ability is
    # not a listener — without this it answered nothing on a body where nothing else wanted tag
    # events. Shipped that way for as long as it took to run the tests once.
    ("a tag-triggered ability only works on a body where something else happens to watch tags",
     ASC,
     "            if (trigger.source() != AbilityTrigger.Source.GAMEPLAY_EVENT) {\n"
     "                ensureHooks();",
     "            if (trigger.source() == AbilityTrigger.Source.GAMEPLAY_EVENT) {\n"
     "                ensureHooks();"),
    # ⭐⭐ THE difference between the two tag sources, and the one a reader gets wrong: only
    # OWNED_TAG_PRESENT ends when the tag goes. Widening it cuts "when set on fire, scream" short.
    ("a tag-added ability is cancelled when the tag goes, like a tag-present one",
     ASC,
     "                } else if (trigger.source() == AbilityTrigger.Source.OWNED_TAG_PRESENT\n"
     "                        && spec.isActive()) {",
     "                } else if (spec.isActive()) {"),
    # ⚠️ Only on a crossing of zero: a restack is not the body becoming stunned again.
    ("re-applying a stacking tag restarts the ability it triggers",
     ASC,
     "        if (significant) {\n            tagTriggeredAbilities(tag, newCombined);",
     "        if (true) {\n            tagTriggeredAbilities(tag, newCombined);"),

    # ⭐ bStopWhenAbilityEnds: the montage belongs to the cast. ⚠️ Killable only because the test
    # asserts the MONTAGE, not the graph — the graph stops either way, since a resume onto an ended
    # activation is refused. Only the body still swinging tells the two apart.
    ("a cancelled cast leaves its montage playing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTaskNodes.java",
     "                activation.beginTask(ctx.getNode().getUid(), () -> player.stopInstance(id, -1f));",
     "                activation.beginTask(ctx.getNode().getUid(), () -> { });"),
    # and the switch is a switch, not a rule
    ("the montage is stopped whatever the author asked for",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTaskNodes.java",
     "            if (stop == null || stop) {",
     "            if (stop == null || !stop) {"),
    # ⚠️ Unreal answers a body already in the state being waited for AT ONCE; waiting for the next
    # change would hang for ever on the case an author most often means.
    ("a tag task on a body that already holds the tag waits for it to be applied again",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTaskNodes.java",
     "        if (system.hasTag(tag) == wantPresent) {\n            ctx.flow(pin);\n            return;\n        }",
     "        if (false) {\n            ctx.flow(pin);\n            return;\n        }"),

    # ---- review round 2026-09-20: two agents found these, I reproduced each before fixing ----
    ("an ability whose body throws keeps the tags it was holding and can never run again",
     ASC,
     "        boolean started = false;\n        try {\n            activation.start();\n"
     "            started = true;\n        } finally {",
     "        boolean started = false;\n        {\n            activation.start();\n"
     "            started = true;\n        }\n        {"),
    ("the health ceiling drops everybody's modifiers instead of only ours, so another mod's buff "
     "makes one point of damage take nine",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/VanillaAttributeBridge.java",
     "                AttributeModifier ours = ceiling.getModifier(ID);\n"
     "                if (ours != null) {\n                    ceiling.removeModifier(ID);\n                }\n"
     "                theirs = (float) ceiling.getValue();",
     "                AttributeModifier ours = ceiling.getModifier(ID);\n"
     "                if (ours != null) {\n                    ceiling.removeModifier(ID);\n                }\n"
     "                theirs = (float) ceiling.getBaseValue();"),
    ("a cost is checked and spent at level one however the ability was granted",
     ASC,
     "        applyCosts(settings, spec.level());\n        AbilityActivation activation",
     "        applyCosts(settings, 1);\n        AbilityActivation activation"),
    ("ending one ability takes back an owned tag another one is still holding",
     ASC,
     "        if (spec == null || !spec.isActive()) {\n            return;\n        }\n"
     "        for (GameplayTag tag : spec.def().settings().activationOwnedTags()) {\n            removeLooseTag(tag);",
     "        if (spec == null) {\n            return;\n        }\n"
     "        for (GameplayTag tag : spec.def().settings().activationOwnedTags()) {\n            removeLooseTag(tag);"),
    ("an effect that interrupts an ability reports it as a completion, so the graph plays its "
     "follow-through",
     ASC,
     "            if (spec.isActive() && spec.def().settings().assetTags().hasAny(tags)\n"
     "                    && endAbility(spec.handle(), true)) {",
     "            if (spec.isActive() && spec.def().settings().assetTags().hasAny(tags)\n"
     "                    && endAbility(spec.handle())) {"),

    # ---- an effect can be registered from Java, which is what makes a pure-Java layer possible ----
    # ⚠️ Everything else here had two routes; an effect had only the asset, and almost everything in
    # this layer names an effect BY REFERENCE. These are killed by JavaGasExampleGameTest, whose body
    # is built with a library that answers null to everything.
    ("an effect reference reaches only the library, so nothing registered in Java can be named",
     ASSETS,
     "            if (kind == ESAssetKinds.EFFECT) {\n"
     "                return kind.cast(GameplayEffects.def(registryId(ref)));\n            }",
     "            { }"),
    ("a Java formula's conditional effect is dropped, so only what a file declares comes along",
     "src/main/java/com/lowdragmc/entitystudio/core/effects/GameplayEffects.java",
     "        return ref == null ? null : REGISTERED.get(EffectDef.idOf(ref));",
     "        return null;"),

    # ---- a formula's class defaults are a permission, not a hint (doc 33 section 24) ----
    ("a graph formula reads attributes it never declared",
     EXEC_CTX,
     "        if (declaredByGraph && !declared.allows(capture)) {",
     "        if (false) {"),
    ("the row's passed-in tags reach a formula that never asked for them",
     EXEC_CTX,
     "        return !declaredByGraph || declared.requiresPassedInTags()\n"
     "                ? passedInTags : GameplayTagContainer.EMPTY;",
     "        return passedInTags;"),
    ("a formula's declaration is never applied, so every class default is decoration",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/CalculationExecution.java",
     "                    new EsCalculationNodes.Run(context.declaring(settings), output), 0f), entries);",
     "                    new EsCalculationNodes.Run(context, output), 0f), entries);"),
    # ⚠️ The migration guard. Every other calculation test hands the library a BARE graph, which is
    # what every file on disk is, so this one mutation is checked by six tests at once.
    ("a calculation written before the payload had two halves is read as having no graph",
     CALC_CODEC,
     "        return payload.contains(SETTINGS) && payload.size() == 1 ? new CompoundTag() : payload;",
     "        return new CompoundTag();"),
    ("an ability that is already running may be activated again",
     ASC,
     "        if (spec.isActive()) {\n            AbilityActivation running = activations.get(handle);",
     "        if (false) {\n            AbilityActivation running = activations.get(handle);"),
    ("ending an ability does not clear the flag, so it can never run again",
     ASC,
     "        spec.setActive(false);\n        // after the flag is down",
     "        // after the flag is down"),
    ("revoking an ability leaves it running",
     ASC,
     "        if (spec.isActive()) {\n            endAbility(handle, true);\n        }",
     "        if (false) {\n            endAbility(handle, true);\n        }"),
    ("every grant of the same ability shares one handle",
     ASC,
     "        AbilitySpec spec = new AbilitySpec(nextHandle++, ability, level);",
     "        AbilitySpec spec = new AbilitySpec(1, ability, level);"),
    ("activating an ability does not run its graph",
     ASC,
     "        activation.start();",
     "        { }"),

    # ---- M4: the ability is its own graph, run by an activation ----
    ("an ability whose graph has no Activate entry is reported as activated and left running",
     ASC,
     "        if (activation == null || !activation.hasEntry()) {\n            // ⚠️ Said out loud and refused",
     "        if (activation == null) {\n            // ⚠️ Said out loud and refused"),
    ("ending an activation does not sweep up what it was waiting on, so a cancelled cast still "
     "delivers its payoff",
     ACTIVATION,
     "        ESTimers timers = timers();\n        if (timers != null) {\n            timers.clearAll(this);\n        }",
     "        { }"),
    ("an ability's On End entries never run",
     GRAPH_BODY,
     "            runner.execute(run.context(null), endEntries);",
     "            { }"),
    ("every end is reported as a completion, so On End can never tell it was interrupted",
     ACTIVATION,
     "        this.cancelled = cancelled;",
     "        this.cancelled = false;"),
    ("an ability's waits are resumed by whatever component started the run rather than by the "
     "activation, so a wait inside an ability comes back nowhere",
     ACTIVATION,
     "        return ScriptContext.of(system.owner(), system, 0f, extra, this);",
     "        return ScriptContext.of(system.owner(), system, 0f, extra);"),
    ("a resume that arrives after the ability ended is run anyway",
     ACTIVATION,
     "        if (!ended) {\n            body.resume(this, node, extra);\n        }",
     "        { body.resume(this, node, extra); }"),
    ("revoking a running ability ends it as a completion rather than a cancellation",
     ASC,
     "            endAbility(handle, true);",
     "            endAbility(handle, false);"),

    # ---- M4: the gates. Each of these is an ability that runs when it should not, or costs
    # nothing when it should — and every one of them reads from outside as "it just works".
    ("only the first cost is checked and paid, so an ability with a second kind of cost gets it free",
     "src/main/java/com/lowdragmc/entitystudio/core/ability/AbilitySettings.java",
     "        java.util.List<String> all = new java.util.ArrayList<>(additionalCosts.size() + 1);",
     "        if (true) {\n            return hasCost() ? java.util.List.of(costEffect) : java.util.List.of();\n        }\n"
     "        java.util.List<String> all = new java.util.ArrayList<>(additionalCosts.size() + 1);"),

    # ⚠️ Re-anchored when the gate grew a reason: canActivateAbility now delegates to
    # whyNotActivate, so each arm returns a string rather than false. One implementation, two shapes.
    ("an ability runs when it cannot pay for itself",
     ASC,
     "        if (!canAfford(settings, spec.level())) {\n            return \"cannot afford the cost\";\n        }",
     "        { }"),
    ("the cost is checked and never spent, so every ability is free",
     ASC,
     "        applyCosts(settings, spec.level());\n        AbilityActivation activation",
     "        AbilityActivation activation"),
    ("committing does not start the cooldown",
     ASC,
     "        applyCommitEffect(settings.cooldownEffect(), spec.level());\n"
     "        applyCosts(settings, spec.level());",
     "        { }\n"
     "        applyCosts(settings, spec.level());"),
    ("being on cooldown does not stop an ability",
     ASC,
     "        if (isOnCooldown(settings)) {\n            return \"on cooldown\";\n        }",
     "        { }"),
    ("the activation tag requirements are ignored",
     ASC,
     "        if (!settings.activationRequirements().met(ownedTags())) {\n"
     "            return \"tag requirements not met\";\n        }",
     "        { }"),
    ("an ability never gives back the tags it held, so one cast stops the body acting for good",
     ASC,
     "        for (GameplayTag tag : spec.def().settings().activationOwnedTags()) {\n"
     "            removeLooseTag(tag);\n        }\n        spec.setActive(false);",
     "        spec.setActive(false);"),
    ("a block outlives the ability that set it, so the blocked ability never comes back",
     ASC,
     "        rebuildBlockedAbilityTags();",
     "        { }"),
    # ⚠️ The ordering one, and the reason UE puts ActiveCount++ after the cancel pass: an ability
    # whose cancel set matches its own asset tags cancels itself the moment it starts.
    # ---- M4: Play Montage And Wait inside an ability ----
    # ⚠️ Both of these were the shipped behaviour until an ability tried to play a montage, and
    # neither says anything when it is wrong: the montage plays, the pin never fires, the ability
    # waits for ever.
    ("a montage played by an ability delivers its callbacks to the character's script instead of "
     "the ability, so its pins never fire",
     MONTAGE_NODES,
     "                    script.trackPlay(player, id, ctx.getNode(), context.latent());",
     "                    script.trackPlay(player, id, ctx.getNode());"),
    ("the montage tracker is taken from the run's component, which an ability's run has not got",
     MONTAGE_NODES,
     "                ScriptComponent script = context.component() instanceof ScriptComponent own ? own\n"
     "                        : context.owner() == null ? null\n"
     "                                : context.owner().getComponentInChildren(ScriptComponent.class);",
     "                ScriptComponent script = context.component() instanceof ScriptComponent own\n"
     "                        ? own : null;"),

    # ⚠️ "an ability counts as running before it cancels what it interrupts" used to live here,
    # mutating the order of `applyCancelAndBlock` and `spec.setActive(true)`. The order changed in
    # 2026-09-21 — the active flag had to move ahead of the owned tags, because a tag can now START
    # an ability — so self-cancel is prevented by excluding the ability explicitly, as Unreal does.
    # Its replacement is "…cancels itself as it starts", above, which mutates that exclusion.

    ("a client may apply an effect, so an attribute is changed on a copy that does not decide",
     ASC,
     "        if (!isAuthority()) {\n            return -1;\n        }\n        int handle = effects.apply(spec, sourceId);",
     "        int handle = effects.apply(spec, sourceId);"),
    # ⚠️ Two forms of this were EQUIVALENT before this one, and both are worth not repeating:
    #   * deleting the node's `if (def == null)` branch — a null falls straight through to
    #     `applyEffectToSelf(null)`, which refuses it anyway, so only the warning is lost and no
    #     assertion can see a warning;
    #   * making `EffectApplication.apply` return true for a null effect — the node's own guard
    #     short-circuits before it, so that line is never reached from this path.
    # The claim is "a missing reference is not reported as success", so the mutation has to be the
    # node reporting success.
    # ⚠️ A THIRD equivalent form, found when M2 re-anchored this: `applied = true;` used to be the
    # local the node reports, and after the rewrite it is the node's own @OutputPort FIELD, which
    # nothing reads — the mutant compiled, changed nothing and survived. What the node reports is the
    # handle, so the mutation has to move that.
    ("an effect reference that resolves to nothing is reported as applied",
     NODES,
     "                if (def == null) {\n                    ESRpc.warnOnce(\"apply-effect-missing:\" + ref,",
     "                if (def == null) {\n                    handle = 0;\n"
     "                    ESRpc.warnOnce(\"apply-effect-missing:\" + ref,"),

    # ---- M2's node surface: the level, the handle, the query ----
    ("the level pin is ignored and everything applies at level 1",
     NODES,
     "                            ctx.getInput(\"level\", Integer.class, 1),",
     "                            1,"),
    ("Apply Effect hands back a handle that is not the one it made, so nothing can be taken off again",
     NODES,
     "            ctx.setOutput(\"handle\", handle);",
     "            ctx.setOutput(\"handle\", handle > 0 ? handle + 1 : handle);"),
    ("Remove Effect takes off the first thing on the body rather than the one it was handed",
     NODES,
     "                    removed = system.removeEffect(handle);",
     "                    removed = !system.effects().list().isEmpty()\n"
     "                            && system.removeEffect(system.effects().list().get(0).handle());"),
    ("a cure matches every effect rather than the ones its query names",
     NODES,
     "                    removed = system.effects().removeMatching(query);",
     "                    removed = system.effects().list().size();\n"
     "                    system.effects().clear();"),
    ("Effect Stacks reports one for an effect that is on the body, however many stacks it has",
     ASC,
     "            if (effect.def().id().equals(wanted)) {\n                stacks += effect.stacks();\n            }",
     "            if (effect.def().id().equals(wanted)) {\n                stacks = 1;\n            }"),
    # ⚠️ Only an asset named with a capital letter can fail this, which is why POISON_REF in the
    # game test is mixed case on purpose. It shipped this way.
    ("a reference is compared to an id without case-folding, so every asset named with a capital "
     "letter reads as 'not on the body'",
     ASC,
     "        String wanted = EffectDef.idOf(ref);\n        int stacks = 0;",
     "        String wanted = ref == null ? \"\" : ref;\n        int stacks = 0;"),
    ("a stack limit does not cap, so the third application is a third stack",
     FX + "ActiveEffects.java",
     "        boolean atLimit = def.stackLimit() > 0 && effect.stacks() >= def.stackLimit();",
     "        boolean atLimit = false;"),
    # ⚠️ These two are the ToTarget/ToSelf question, and only the two-body test can fail either:
    # with one body the source and the receiver are the same object, so both mutants are EQUIVALENT
    # there and every single-body assertion stays green.
    ("the effect applies with the receiver as its own source, so a source-side capture reads the "
     "victim's numbers",
     NODES,
     # ⚠️ Re-anchored in M3a: the spec now also carries the library it came out of, so the
     # constructor call no longer ends on this line.
     "                            source == null ? null : source.attributes())",
     "                            system.attributes())"),
    ("the effect is looked up in the RECEIVER's library, so what you hit decides whether your attack "
     "exists",
     NODES,
     "                EffectDef def = resolve(source != null ? source : system, ref);",
     "                EffectDef def = resolve(system, ref);"),
    # ---- the attribute debugger's reading -----------------------------------------------------
    # ⚠️ What is worth breaking here is the MARKERS. The numbers are a copy of numbers that are
    # already tested; the claims that are only made here are "a client would not have known this"
    # and "this term came from that effect", and those are the ones that can silently invert.
    ("a modifier forgets which effect added it, so no number can be explained",
     FX + "ActiveEffects.java",
     "            attributes.addModifier(effect.handle(), modifier.attribute().id(), modifier.op(), magnitude);",
     "            attributes.addModifier(0, modifier.attribute().id(), modifier.op(), magnitude);"),
    ("every tag is reported as replicated, so the panel claims the client knew",
     DEBUG,
     "            read.add(new AbilityDebugSnapshot.Tag(tag.name(), system.localTagsForDebug().count(tag), false));",
     "            read.add(new AbilityDebugSnapshot.Tag(tag.name(), system.localTagsForDebug().count(tag), true));"),
    ("the local and replicated tag layers are swapped",
     DEBUG,
     "        for (GameplayTag tag : system.localTagsForDebug().explicitTags()) {",
     "        for (GameplayTag tag : system.replicatedTagsForDebug().explicitTags()) {"),
    ("an attribute's aggregator is not read, so nothing is ever explained",
     DEBUG,
     "        Aggregator aggregator = container.modifiers(id);",
     "        Aggregator aggregator = null;"),
    ("the reading reports current as base, which is what a client would have said anyway",
     DEBUG,
     "            read.add(new AbilityDebugSnapshot.Attribute(id, container.base(id), container.current(id),",
     "            read.add(new AbilityDebugSnapshot.Attribute(id, container.base(id), container.base(id),"),
    ("meta and replicate are swapped on the reading",
     DEBUG,
     "                    def.min(), def.max(), def.meta(), def.replicate(), modifiers(container, id)));",
     "                    def.min(), def.max(), def.replicate(), def.meta(), modifiers(container, id)));"),

    # ⚠️ Only the world can kill this one. The unit test hands the spec a library function directly;
    # what nothing but a real tree can check is that the NODE attaches one at all — without it every
    # conditional, additional and overflow effect falls back to the receiver's library.
    ("the spec does not carry the library it came out of, so the effects it names fall back to the "
     "receiver's",
     NODES,
     "                            .fromLibrary(ref2 -> resolve(from, ref2), from::calculation)\n",
     "\n"),
    # ---- a studio entity that is alive (doc 33 §22) -------------------------------------------
    ("a living entity type is registered with no attribute supplier, so spawning one throws",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/ESEntities.java",
     "        modEventBus.addListener(ESEntities::createAttributes);",
     "        { }"),
    ("vanilla's own walking is switched off even with no mover, so a bare body hangs in the air",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/StudioLivingEntity.java",
     "        if (body.movement() == null) {\n            super.travel(input);\n        }",
     "        { }"),

    # ---- knockback the author controls (doc 33 §21.4) -----------------------------------------
    # ⚠️ Minecraft shoves 0.4 on every hit by itself, so three of these leave a swing that still
    # shoves — just not by the amount anybody asked for. "It moved" is not the assertion.
    ("an effect cannot say a hit does not shove, because zero reads as having said nothing",
     FX + "ActiveEffects.java",
     "        boolean saidShove = mentionsKnockback(spec.def()) | runExecutions(spec, stacks);",
     "        boolean saidShove = runExecutions(spec, stacks);"),
    ("the author's shove is added to Minecraft's instead of replacing it",
     ASC,
     "        authoredKnockback = true;\n    }\n\n    @Override\n    public void finishMetaPass() {",
     "    }\n\n    @Override\n    public void finishMetaPass() {"),
    ("the refusal is raised before our own shove, so the body refuses the very one it asked for",
     ASC,
     "        if (amount > 0f) {\n"
     "            Entity from = spec == null ? null : spec.context().instigator(living.level());",
     "        authoredKnockback = true;\n"
     "        if (amount > 0f) {\n"
     "            Entity from = spec == null ? null : spec.context().instigator(living.level());"),
    ("the refusal is never put down, so one authored shove makes the body immovable for ever",
     ASC,
     "    public void finishMetaPass() {\n        authoredKnockback = false;\n    }",
     "    public void finishMetaPass() {\n    }"),

    # ---- a hit on a body with no ability system (doc 33 §21.3) --------------------------------
    ("a body with no ability system takes nothing, so an effect-on-hit only works against our own",
     ASC,
     "        if (plain != null) {\n            plain.apply(spec, sourceId);\n        }",
     "        { }"),
    ("a plain body's formula reads no armour, so a zombie in iron takes a hit like a naked one",
     PLAIN_TARGET,
     "        seed(AttributeSets.ARMOR, (float) body.getArmorValue());",
     "        { }"),
    ("Minecraft mitigates a hit we already worked out with that body's own numbers, twice over",
     BRIDGE,
     "            if (PlainBodyTarget.isOurComputedHit(container.getSource())) {\n"
     "                standDown(container);\n            }",
     "            { }"),
    # ⚠️ "a lasting effect on a plain body is applied to an object that is about to be thrown away"
    # was here, and it is gone rather than re-anchored: it asserted that such an effect was REFUSED,
    # which is the behaviour PlainBodyEffects replaced. Its successors are in the plain-body block
    # at the end of this table.

    # ---- a swing that applies a gameplay effect (doc 33 §21) ----------------------------------
    # ⚠️ Every one of these leaves the swing swinging. The window still opens, the sweep still finds
    # the body, the hit still arrives — it just stops meaning anything, which is the failure mode
    # this whole layer has.
    ("a hit never applies the effect its window named, so the swing is decoration",
     ASC,
     "        if (victim != null) {\n            victim.applyEffect(spec, sourceId);\n            return;\n        }",
     "        if (victim != null) {\n            return;\n        }"),
    # ⚠️ Re-anchored 2026-09-24 (doc 41 C3): the window's payload became the attack's actions — a
    # list of effects, tag → number Set By Caller rows, attack tags and two events.
    ("the attack's Set By Caller does not reach the effect, so every swing is worth the same",
     ASC,
     "                spec.setByCaller(row.tag.name(), row.value);",
     "                { }"),
    ("only the first of an attack's effects lands",
     ASC,
     "        for (var ref : actions.effects) {\n"
     "            if (!ref.isEmpty()) {\n"
     "                applyHitEffect(hit, ref.ref(), context);\n"
     "            }\n"
     "        }",
     "        if (!actions.effects.isEmpty() && !actions.effects.get(0).isEmpty()) {\n"
     "            applyHitEffect(hit, actions.effects.get(0).ref(), context);\n"
     "        }"),
    ("the attack's tags never reach its effects, so a heavy blow is a light one",
     ASC,
     "        spec.addDynamicAssetTags(hit.actions().attackTags);",
     "        ;"),
    ("a spec's own tags are not the source's, so no requirement ever sees what the blow was",
     "src/main/java/com/lowdragmc/entitystudio/core/effects/ActiveEffects.java",
     "        var specTags = spec.allAssetTags();",
     "        var specTags = new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();"),
    ("a spec's tags leave out the ones this application added",
     SPEC,
     "        all.addAll(dynamicAssetTags);\n        return all;",
     "        return all;"),
    ("the attacker is never sent its event",
     ASC,
     "        sendHitEvent(this, actions.eventToInstigator, hit, context);",
     "        ;"),
    ("the target's event is sent to the attacker instead",
     ASC,
     "                sendHitEvent(victim, actions.eventToTarget, hit, context);",
     "                sendHitEvent(this, actions.eventToTarget, hit, context);"),
    ("an attack's events carry none of its tags",
     ASC,
     "                hit.actions().attackTags, targetTags, context,",
     "                GameplayTagContainer.EMPTY, targetTags, context,"),
    ("the effect is looked up in the VICTIM's library, so who you hit decides whether your attack "
     "exists",
     ASC,
     "String ref, EffectContext context) {\n"
     "        EffectDef def = resolveEffect(ref);",
     "String ref, EffectContext context) {\n"
     "        AbilitySystemComponent struck = AbilitySystems.of(hit.target());\n"
     "        EffectDef def = struck == null || struck.owner() == null || struck.owner().tree() == null ? null\n"
     "                : struck.owner().tree().assets().get(ESAssetKinds.EFFECT, ref);"),
    ("the window forgets what its hits do, so they carry none of it",
     "src/main/java/com/lowdragmc/entitystudio/runtime/notify/AttackNotify.java",
     "                .rules(rules).actions(actions);",
     "                .rules(rules).actions(new AttackActions());"),
    ("a hit from somebody else's client is applied as if it were the server's",
     ASC,
     "        if (hit == null || !hit.authority() || !isAuthority() || !hit.actions().runFor(hit)) {",
     "        if (hit == null || !isAuthority() || !hit.actions().runFor(hit)) {"),
    ("a blow the guard blocked lands its damage anyway",
     ASC,
     "        if (hit == null || !hit.authority() || !isAuthority() || !hit.actions().runFor(hit)) {",
     "        if (hit == null || !hit.authority() || !isAuthority()) {"),
    ("a guard break is blocked like any other blow",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/AttackActions.java",
     "        return whenBlocked || !hit.blocked();",
     "        return !hit.blocked();"),

    # ---- an ability written in Java (doc 33 §20) ----------------------------------------------
    # ⚠️ The point of these is not "Java code ran" — it is that a Java ability goes through the SAME
    # machinery in the SAME order as a graph one. A second, parallel path that happened to work would
    # pass a test that only checked the ability did its job.
    ("an ability written in Java is never looked for, so only graphs exist",
     ACTIVATION,
     "        GameplayAbility written = GameplayAbilities.create(spec.def().id());\n"
     "        if (written != null) {\n"
     "            return new AbilityActivation(system, spec, new JavaAbilityBody(written));\n        }",
     "        { }"),
    ("a Java ability is reported as having no entry, so activating it is refused",
     JAVA_BODY,
     "    public boolean hasEntry() {\n        return true;\n    }",
     "    public boolean hasEntry() {\n        return false;\n    }"),
    ("a Java ability is never granted, because only the library is asked",
     ASSETS,
     "            if (kind == ESAssetKinds.ABILITY) {\n"
     "                return kind.cast(GameplayAbilities.def(registryId(ref)));\n            }",
     "            { }"),
    ("activating a Java ability does not run it",
     JAVA_BODY,
     "        ability.onActivate(run);",
     "        { }"),
    ("a Java ability's On End never runs",
     JAVA_BODY,
     "        ability.onEnd(run, cancelled);",
     "        { }"),
    # ⚠️ The body split's own gates. Each of these used to be a branch inside AbilityActivation;
    # they are still exactly as load-bearing, and now they are somewhere a reader can find them.
    ("a Java ability answers its own events after it has ended",
     JAVA_BODY,
     "        return run.isRunnable() && ability.onEvent(run, name, args);",
     "        return ability.onEvent(run, name, args);"),
    ("an ability's graph runs its custom events after it has ended",
     GRAPH_BODY,
     "        if (run.isRunnable()) {",
     "        if (true) {"),
    ("a graph body never keeps its exec outputs alive, so a chain resumed after a wait reads "
     "nothing its entry set",
     GRAPH_BODY,
     "        runner.retainExecOutputsWhile(() -> !run.hasEnded());",
     "        { }"),
    ("every activation of a Java ability shares one instance, so two casts tread on each other",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/GameplayAbilities.java",
     "        REGISTERED.put(def.id(), new Registered(def, factory));",
     "        GameplayAbility one = factory.get();\n"
     "        REGISTERED.put(def.id(), new Registered(def, () -> one));"),
    # the registries are asked before any library's own sources, for every kind — so the order that
    # stops an asset taking a registered ability's name lives in ESAssets.get
    ("an asset can take a registered ability's name",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/ESAssets.java",
     "        T found = find(registered, kind, ref);\n"
     "        if (found == null) {\n            found = find(sources, kind, ref);\n        }",
     "        T found = find(sources, kind, ref);\n"
     "        if (found == null) {\n            found = find(registered, kind, ref);\n        }"),

    # ---- M3c: a damage formula an author wrote (doc 33 §19) -----------------------------------
    # ⚠️ The whole chain fails as "the hit did nothing", which is also what a correctly blocked hit
    # looks like — so each of these is paired with a test that asserts a hit LANDING.
    ("an authored formula is never looked up, so only the built-in ones exist",
     EXECUTIONS,
     "        if (execution == null && authored != null && id != null) {\n"
     "            execution = authored.apply(id);\n        }",
     "        { }"),
    ("an asset can take a built-in formula's name, so dropping a file into a pack silently replaces "
     "the engine's own arithmetic",
     EXECUTIONS,
     "        Execution execution = id == null ? null : REGISTERED.get(id.toLowerCase(Locale.ROOT));\n"
     "        if (execution == null && authored != null && id != null) {\n"
     "            execution = authored.apply(id);\n        }",
     "        Execution execution = authored == null || id == null ? null : authored.apply(id);\n"
     "        if (execution == null && id != null) {\n"
     "            execution = REGISTERED.get(id.toLowerCase(Locale.ROOT));\n        }"),
    ("the spec does not carry the library its formulas came out of, so a mod's own formula exists "
     "only when it hits one of its own bodies",
     SPEC,
     "        this.calculations = formulas;",
     "        this.calculations = null;"),
    ("a capture ignores the side it names and always reads the victim, which is right by accident "
     "on any single body",
     CALC_NODES,
     "                    AttributeCapture.Side.byName(ctx.getOption(\"side\", String.class, \"TARGET\")),",
     "                    AttributeCapture.Side.TARGET,"),
    ("a formula's output goes nowhere",
     CALC_NODES,
     "                run.output().addOutputModifier(id,",
     "                if (false) run.output().addOutputModifier(id,"),
    ("a formula cannot refuse the row's conditional effects, so a blocked hit still sets them alight",
     CALC_NODES,
     "                run.output().setTriggerConditionalEffects(\n"
     "                        Boolean.TRUE.equals(ctx.getInput(\"should\", Boolean.class, true)));",
     "        { }"),

    # ---- M3b-2: Minecraft's behaviours as dials the ability system owns (doc 33 §18) ----------
    # ⚠️ Every one of these leaves the layer looking implemented. Its failure mode is "the dial does
    # nothing", which from outside is indistinguishable from "the author left it at one" — so each
    # entry breaks one dial, and the three-setting tests (1 / 0 / a half) are what tell them apart.
    # ⚠️⚠️ Several REPLACE A SCALE WITH A BOOLEAN rather than removing it. That is the mistake this
    # layer exists in order not to make, and a suite that only ever checked on-and-off cannot see it.
    ("the incoming effect never runs, so a vanilla hit is always Minecraft's number",
     BRIDGE,
     "        container.setNewDamage(system.incomingDamage(container.getSource().getEntity(), raw));",
     "        { }"),
    ("the damage-taken dial is read and thrown away",
     BRIDGE,
     "        float raw = container.getNewDamage() * system.vanillaFactor(VanillaRule.DAMAGE_TAKEN);",
     "        float raw = container.getNewDamage();"),
    ("a hit we worked out ourselves is worked out a second time, so armour comes off twice",
     BRIDGE,
     "        if (system.isOwnComputedHit(container.getSource())) {\n            return;\n        }",
     "        { }"),
    ("the armour dial is never applied, so Minecraft's reduction is always whole",
     BRIDGE,
     "        scale(container, DamageContainer.Reduction.ARMOR, system, VanillaRule.ARMOR);",
     "        { }"),
    # ⚠️ ASCII-only labels from here down. The sweep PRINTS the label, and this console is cp1252:
    # an emoji in a label crashes the run with UnicodeEncodeError after the mutation has been applied
    # and restored, which looks exactly like the tool being broken. (It happened.)
    ("every mitigation dial is a BOOLEAN - a half is the same as one",
     BRIDGE,
     "        container.addModifier(reduction, (c, amount) -> amount * system.vanillaFactor(rule));",
     "        container.addModifier(reduction, (c, amount) -> system.vanillaApplies(rule) ? amount : 0f);"),
    ("the hurt cooldown dial is ignored, so Minecraft's twenty ticks always stand",
     BRIDGE,
     "        container.setPostAttackInvulnerabilityTicks(\n"
     "                Math.max(0, Math.round(system.vanillaFactor(VanillaRule.HURT_COOLDOWN))));",
     "        { }"),
    ("the knockback dial is a BOOLEAN - half of it shoves you just as far",
     BRIDGE,
     "        if (factor != 1f) {\n            event.setStrength(event.getStrength() * factor);\n        }",
     "        { }"),
    ("the fall dial is a BOOLEAN - feather fall is the same as no dial at all",
     BRIDGE,
     "        if (factor != 1f) {\n"
     "            event.setDamageMultiplier(event.getDamageMultiplier() * factor);\n        }",
     "        { }"),
    ("the healing dial is read and thrown away",
     BRIDGE,
     "        float healed = system.incomingHealing(\n"
     "                event.getAmount() * system.vanillaFactor(VanillaRule.HEALING));",
     "        float healed = system.incomingHealing(event.getAmount());"),
    ("dying clears the body whatever the author said",
     BRIDGE,
     "        if (system != null && system.isAuthority() && system.vanillaApplies(VanillaRule.CLEAR_ON_DEATH)) {",
     "        if (system != null && system.isAuthority()) {"),
    ("our attribute is pushed as its whole value rather than as what we added, so Minecraft's own "
     "base is counted twice",
     ATTR_BRIDGE,
     "        float delta = system.attributes().current(link.ours()) - system.attributes().base(link.ours());",
     "        float delta = system.attributes().current(link.ours());"),
    ("the unit scale is dropped, so a speed buff is twenty times what it says",
     ATTR_BRIDGE,
     "                new AttributeModifier(ID, delta * link.scale(), AttributeModifier.Operation.ADD_VALUE));",
     "                new AttributeModifier(ID, delta, AttributeModifier.Operation.ADD_VALUE));"),
    ("a buff that ends leaves our modifier on Minecraft's attribute for ever",
     ATTR_BRIDGE,
     "            instance.removeModifier(ID);\n            return;",
     "            return;"),
    ("the ceiling is read whole while we are contributing to it, so our own buff is folded into the "
     "base once a tick, for ever",
     ATTR_BRIDGE,
     "                if (ours != null) {\n                    ceiling.removeModifier(ID);\n                }\n"
     "                theirs = (float) ceiling.getValue();",
     "                theirs = (float) ceiling.getValue();"),
    ("writing es:health writes our copy rather than the health bar, so a plain modifier is a no-op "
     "on every living body",
     ASC,
     "            living.setHealth(value);\n            mirrorVanillaHealth(living);\n            return;",
     "            EffectComponent.EffectTarget.super.writeBase(attributeId, value);\n            return;"),
    # ⚠️⚠️⚠️ The one that would be catastrophic and invisible: "not granted" must mean "Minecraft's
    # own behaviour", never zero. A prefab that never asked for the es:vanilla set would otherwise
    # have no armour, no shield, no absorption and no fall damage, and nothing would say why.
    ("a rule the body was never granted reads as zero, so a prefab that declared none of this has "
     "every one of Minecraft's behaviours switched off",
     ASC,
     "        return attributes.has(rule.attribute()) ? attributes.current(rule.attribute()) : rule.defaultValue();",
     "        return attributes.current(rule.attribute());"),
    ("an incoming effect that writes no damage deletes the hit instead of leaving it alone",
     ASC,
     "        if (!BuiltInEffects.produces(def, meta)) {",
     "        if (false) {"),

    # ---- M3b: the bridge to Minecraft's health ------------------------------------------------
    # ⚠️ Every one of these leaves the effect layer's own arithmetic correct. They break the part
    # that only a world has: whether the number that moved was the one on the health bar. A unit
    # test cannot fail any of them — es:health moves either way.
    ("an execution's damage writes our number instead of hurting the body, so nothing ever dies",
     ASC,
     "        living.invulnerableTime = 0;",
     "        if (true) {\n            EffectComponent.EffectTarget.super.damage(amount, spec);\n            return;\n        }"),
    ("vanilla's melee invulnerability is left on, so a second hit inside twenty ticks is silently "
     "eaten and every fast periodic effect does half of what it says",
     ASC,
     "        living.invulnerableTime = 0;\n        // ⚠️⚠️⚠️ <b>This number is final.</b>",
     "        // ⚠️⚠️⚠️ <b>This number is final.</b>"),
    # ⚠️ Re-anchored 2026-09-25 (doc 41 C4): an effect's damage source is built in one place now.
    ("the hit has no attacker, so a kill credits nobody and nothing aggroes",
     ES_DAMAGE,
     "        Entity instigator = spec == null ? null : spec.context().instigator(level);",
     "        Entity instigator = null;"),
    ("our health is not brought back in line after the hit, so every reading lags Minecraft's",
     ASC,
     "        mirrorVanillaHealth(living);\n    }\n\n    /** The same, upwards",
     "    }\n\n    /** The same, upwards"),
    ("healing writes our number rather than going through Minecraft, so nothing sees a heal",
     ASC,
     "        living.heal(amount);",
     "        EffectComponent.EffectTarget.super.heal(amount, spec);"),
    # ⚠️⚠️ The one that goes the OTHER way — mutations usually remove, this one adds. Mirroring the
    # ceiling as well reads like an obvious completion of the same method, and it silently overwrites
    # an es:max_health anything else was using. It already did once: the ability tests count
    # `On End Ability` calls in it, and seven of them failed looking like damage arithmetic.
    # ⚠️ Kept as a mutation even though M3b-2 gave the ceiling a proper home
    # (VanillaAttributeBridge.reconcileVitals): "finish the method by mirroring max health too" is
    # still the obvious-looking edit, and here it is still wrong — this method does not know whether
    # we are pushing a modifier onto Minecraft's ceiling, so it folds our own buff into our base.
    ("the ceiling is mirrored here too, folding our own max-health buff back into the base",
     ASC,
     "        if (attributes.has(AttributeSets.HEALTH) && attributes.base(AttributeSets.HEALTH) != living.getHealth()) {\n"
     "            attributes.setBase(AttributeSets.HEALTH, living.getHealth());\n        }",
     "        if (attributes.has(AttributeSets.HEALTH) && attributes.base(AttributeSets.HEALTH) != living.getHealth()) {\n"
     "            attributes.setBase(AttributeSets.HEALTH, living.getHealth());\n        }\n"
     "        if (attributes.has(AttributeSets.MAX_HEALTH)) {\n"
     "            attributes.setBase(AttributeSets.MAX_HEALTH, living.getMaxHealth());\n        }"),

    # ⚠️⚠️ Here rather than in the world table, where it SURVIVED: ESStateSync audits every component
    # every 64 ticks and sends whatever it finds, so a client watching a poisoned body reaches the
    # right number anyway, ~3 s late, through the safety net. Only the flag itself separates them.
    ("a periodic tick is never announced, so every other copy of the body waits for the audit",
     ASC,
     "        if (isAuthority() && effects.tick(deltaSeconds)) {",
     "        if (isAuthority() && effects.tick(deltaSeconds) && false) {"),
    # ⚠️ Unreal's SpherePos, which this node shipped without. One query now meets volumes and
    # bodies alike (doc 41 §5), so taking the point away takes it from both.
    ("the sphere ignores the point it was given and always sits on the body",
     QUERY_NODES,
     "        if (given != null && (ScriptTargets.wired(ctx.getNode(), \"at\") || given.lengthSquared() > 0f)) {",
     "        if (false) {"),
    # ⚠️⚠️ The other direction, and the one that shipped: an unwired Vector3f pin delivers (0, 0, 0),
    # not null, so "null means unwired" put every area attack at the world's origin. The GameTest that
    # was meant to see it only checked that the body's sphere found nothing, which the origin passes.
    ("an untouched pin is read as a place, so every area attack goes off at the world's origin",
     QUERY_NODES,
     "        if (given != null && (ScriptTargets.wired(ctx.getNode(), \"at\") || given.lengthSquared() > 0f)) {",
     "        if (given != null) {"),
    # ⚠️ The stacks pin on the node. The engine tests above prove the count works; this proves the
    # graph can ask for it — a pin declared and never read looks identical from the engine's side.
    ("the Apply Effect node's stacks pin is never read, so a graph cannot ask for more than one",
     NODES,
     "                            .withStacks(ctx.getInput(\"stacks\", Integer.class, 1)),",
     "                            .withStacks(1),"),
    # ⭐⭐ The defender's side of a Block. The attacker already learns it from Hit.blocked, so this
    # is the half that produced nothing: a shield stopped an arrow and the body holding it had no
    # way to know.
    # ⚠️ Re-anchored 2026-09-24 (doc 41 C2): the defender's side is On Take Hit now, and a block is
    # a hit whose Blocked is set — told to the struck volume and to its body.
    ("the body that blocked is never told, so only the attacker learns a block happened",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/HitEvents.java",
     "            target.takeHit.broadcast(hit);",
     "            target.takeHit.size();"),
    # ⚠️ The Java route. A script on the defending body could hear a block and a Java listener could
    # not — the one-way street this layer exists to remove, and it shipped that way for a round.
    ("a global listener hears every hit but never which of them were blocked",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/HitEvents.java",
     "        BodyEvents.post(new AttackHitEvent(hit));",
     "        new AttackHitEvent(hit);"),
    ("a block is announced to the attacker's volume instead of the one that stopped it",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/HitEvents.java",
     "            hit.targetPart().broadcastTakeHit(hit);",
     "            hit.targetPart().broadcastHit(hit);"),
    # ⚠️ The maintained set, read by Get/Is Overlapping. Answering from a fresh sweep instead would
    # let the node and the events disagree.
    ("the overlapping set is never published, so nothing can ask what is inside a volume",
     COLLIDER,
     "            if (!out.contains(contact.other)) {\n                out.add(contact.other);\n            }",
     "            if (false) {\n                out.add(contact.other);\n            }"),

    # ---- being hit (doc 33 §35): Unreal's OnTakeAnyDamage, which this project had nothing like ----
    # ⭐⭐⭐ The whole event. On Hit only ever fired for OUR windows and only on the attacker, so a
    # zombie hitting an authored character reached no graph anywhere in the world.
    ("a body is never told it was damaged, so only the attacker ever hears about a hit",
     BRIDGE,
     "        DamageEvents.publishDamaged(DamageEvents.Info.of(",
     "        if (system != null) return;\n"
     "        DamageEvents.publishDamaged(DamageEvents.Info.of("),
    ("a graph cannot refuse damage, so Cancel Damage does nothing",
     BRIDGE,
     "        if (DamageEvents.publishIncoming(incoming)) {\n"
     "            event.setCanceled(true);\n        } else if (incoming.changed()) {",
     "        DamageEvents.publishIncoming(incoming);\n        if (incoming.changed()) {"),
    # ⭐⭐ The origin. Without it a parry answers a creeper and fall damage, because our own hits go
    # out spelled exactly like the world's (playerAttack / mobAttack / generic).
    # ⚠️ Re-anchored 2026-09-25 (doc 41 C4): the origin is on the source now, not in a static.
    ("every hit reads as the world's, so nothing can tell an authored attack apart",
     ES_DAMAGE,
     "        return source instanceof EsDamageSource ours ? ours.origin() : EsDamageSource.Origin.VANILLA;",
     "        return EsDamageSource.Origin.VANILLA;"),
    # ⚠️ Computed is one source's, and Apply Damage's raw number is not — letting every source of ours
    # through untouched takes the armour off nobody's formula ever took it off.
    ("every hit of ours counts as already computed, so Apply Damage's number skips the armour",
     ES_DAMAGE,
     "        return source instanceof EsDamageSource ours && ours.computed();",
     "        return source instanceof EsDamageSource;"),
    # ⚠️ The victim check (doc 41 C2 review). The defender hears a hit too, and a riposte it deals
    # from inside On Take Hit is a new blow — carried in, the attacker would read its own window and
    # the defender's shield off the damage it took.
    ("a riposte's effect carries the hit it answers, so the attacker is told it hit itself",
     ES_DAMAGE,
     "        if (kept != null && kept.isOn(victim)) {",
     "        if (kept != null) {"),
    ("an effect's damage forgets the hit that applied it, so a headshot never reaches the damage",
     ES_DAMAGE,
     "            source.hit(result, travel(result, hit == null ? instigator : hit.attacker()));",
     "            { }"),

    # ---- C4 (doc 41 §8): the damage source, the damage events and vanilla's parts ----
    # ⭐⭐⭐ The gate: a graph's Set Damage in On Damage Incoming changes what arrives.
    ("Set Damage changes nothing, so a headshot is never doubled",
     BRIDGE,
     "        } else if (incoming.changed()) {\n            event.setAmount(incoming.amount());\n        }",
     "        }"),
    ("the Set Damage node writes nothing",
     COMBAT_NODES,
     "                incoming.setAmount(Math.max(0f, amount == null ? 0f : amount));",
     "                incoming.changed();"),
    # ⭐⭐ Point and radial are told before any, and only when they are what arrived.
    ("point damage is never told, so On Point Damage never runs",
     DAMAGE_EVENTS,
     "                victim.pointDamage.broadcast(info);",
     "                victim.pointDamage.size();"),
    ("radial damage is never told, so On Radial Damage never runs",
     DAMAGE_EVENTS,
     "                victim.radialDamage.broadcast(info);",
     "                victim.radialDamage.size();"),
    # ⭐⭐⭐ Vanilla's own damage names a part: an arrow's flight, a player's swing.
    ("a vanilla damage never names where it landed",
     ES_DAMAGE,
     "        return VanillaHits.aimedHit(direct, victim);",
     "        return null;"),
    ("a blast's damage never names the part it reached",
     ES_DAMAGE,
     "            return ours.radial() != null ? ours.radial().closest() : ours.hit();",
     "            return ours.hit();"),
    ("an arrow does not remember the volume its flight met",
     PROJECTILE_MIXIN,
     "            if (thrown) {\n                VanillaHits.aimed(shooter, ours);\n            }",
     "            if (thrown) {\n                VanillaHits.aimed(shooter, null);\n            }"),
    ("an arrow into a plain body remembers nothing, so it is not point damage",
     PROJECTILE_MIXIN,
     "            VanillaHits.aimed(shooter, vanilla == null ? null\n"
     "                    : VanillaHits.bodyHit(vanilla.getEntity(), startVec, endVec, inflation));",
     "            VanillaHits.aimed(shooter, null);"),
    ("a player's swing is not found again on the server, so a melee names no part",
     VANILLA_HITS,
     "            aimed(player, met);\n        }",
     "            aimed(player, null);\n        }"),
    ("a remembered hit names whatever the aimer hurts next, whoever it is",
     VANILLA_HITS,
     "        return struck == victim || struck instanceof PartEntity<?> part && part.getParent() == victim ? hit : null;",
     "        return hit;"),
    ("a remembered hit outlives its tick, so a later blow from the same aimer names the old part",
     VANILLA_HITS,
     "        if (hit == null || aimed.tick() != aimer.level().getGameTime()) {",
     "        if (hit == null) {"),
    # ⭐⭐ What an apply answers is what got through.
    ("an apply answers what it asked for, not what got through",
     ES_DAMAGE,
     "        if (target instanceof LivingEntity) {\n            return source.dealt();\n        }",
     "        if (target instanceof LivingEntity) {\n            return amount;\n        }"),
    ("what got through is never recorded, so every apply answers nothing",
     BRIDGE,
     "            ours.recordDealt(event.getNewDamage());",
     "            ours.dealt();"),
    # ⭐⭐ Apply Damage answering a hit on the body it struck is point damage with that hit.
    ("Apply Damage in On Hit forgets the hit, so the victim never learns the part",
     COMBAT_NODES,
     "                actual = hit != null && hit.target() == victim\n"
     "                        ? EsDamage.applyPoint(hit, raw, blame, causer, type)\n"
     "                        : EsDamage.apply(victim, raw, blame, causer, type);",
     "                actual = EsDamage.apply(victim, raw, blame, causer, type);"),
    # ⭐⭐⭐ The blast (Unreal's ApplyRadialDamageWithFalloff), every rule its own line.
    ("a wall that is met first is taken for the victim, so nothing is sheltered",
     ES_DAMAGE,
     "                return blocking.entity() == part.entity() && blocking.volume() == part.volume() ? blocking : null;",
     "                return blocking;"),
    ("a blast is measured to whichever part came first, not the nearest",
     ES_DAMAGE,
     "            hits.sort(Comparator.comparingDouble(hit -> hit.impactPoint().distanceToSqr(origin)));",
     "            hits.sort(Comparator.comparingDouble(hit -> -hit.impactPoint().distanceToSqr(origin)));"),
    # ⚠️ The overlap's ignore is the one gate (a second check on the victim, as Unreal also writes, was
    # a survivor here: nothing could reach it).
    ("a blast hurts its own causer",
     ES_DAMAGE,
     "                .byObjectTypes(dynamicObjectTypes()).ignore(left).ignore(causer).multi();",
     "                .byObjectTypes(dynamicObjectTypes()).ignore(left).multi();"),
    ("the falloff is linear whatever the exponent",
     RADIAL,
     "            return (float) Math.pow(1.0 - (distance - inner) / (outer - inner), falloff);",
     "            return (float) (1.0 - (distance - inner) / (outer - inner));"),
    ("the minimum damage is never the floor",
     RADIAL,
     "            return minimumDamage + (baseDamage - minimumDamage) * scale;",
     "            return baseDamage * scale;"),
    ("full damage reaches past the inner radius",
     RADIAL,
     "            if (falloff == 0f || distance <= inner) {",
     "            if (falloff == 0f || distance <= outer) {"),
    # ⭐⭐ NeoForge's leaked container (doc 41 §8.6).
    ("a refused hit leaves its damage container on the body",
     CONTAINER_MIXIN,
     "            while (damageContainers.size() > depth) {\n                damageContainers.pop();\n            }",
     "            damageContainers.size();"),

    # ---- overlap as a pair (doc 33 §34): Unreal's OnComponentBegin/EndOverlap ----
    # ⭐⭐⭐ THE half that is easy to leave out, and Unreal writes a comment on the line that does it.
    # A volume switched off, unposed or released has to end what it was holding; without it a graph
    # counts a body as inside for ever and nothing looks wrong until somebody tries it.
    ("a volume that stops reporting leaves everything inside it believing it still is",
     COLLIDER,
     "        if (!reportsOverlaps()) {\n            endAllOverlaps();\n            return;\n        }",
     "        if (!reportsOverlaps()) {\n            return;\n        }"),
    # ⚠️ The other direction: a volume that re-reports what it already knew is a stream of pulses,
    # which is what was there before this pair existed.
    ("a volume reports a begin every tick for a body that was already inside",
     COLLIDER,
     "            if (!contacts.contains(contact) && stillThere(contact)) {\n                beginPair(contact);",
     "            if (stillThere(contact)) {\n                beginPair(contact);"),
    # ⚠️⚠️ Plain mobs again. A trigger that notices only authored bodies looks broken the first time
    # anybody walks a cow into it — the same hole Overlap Sphere shipped with. Bodies come through
    # the one query now (doc 41 §5), so leaving them out of it is the way to lose them.
    ("a trigger notices only authored bodies, so no ordinary mob can walk into one",
     COLLIDER,
     "                .preciseFirst(false).multi()) {",
     "                .preciseFirst(false).bodies(false).multi()) {"),
    # ⚠️ Off by default is a deliberate inversion of Unreal's; on by default would put a per-tick
    # query on every hurt box in the world.
    ("every collider reports overlaps whether or not anybody asked",
     COLLIDER,
     "    protected boolean generateOverlapEvents = false;",
     "    protected boolean generateOverlapEvents = true;"),

    # ⚠️⚠️ The decision NOT to replicate, as a guard. Unreal replicates none of this either
    # (UPrimitiveComponent has no DOREPLIFETIME at all) because collision state is derived, and a
    # script here runs on every copy of the entity. One NET field added later — for a reason that
    # will look good at the time — puts the project's most numerous component into the per-entity
    # slot list, the per-tick dirty scan and the periodic audit, and nothing would fail.
    ("a collider starts replicating, so the commonest component takes a slot on every body",
     COLLIDER,
     "    protected boolean collisionEnabled = true;",
     "    protected boolean collisionEnabled = true;\n\n"
     "    @Override\n"
     "    protected void defineState("
     "com.lowdragmc.entitystudio.core.state.ESStateSchema.Builder<ESComponent> builder) {\n"
     "        super.defineState(builder);\n"
     "        builder.as(ColliderComponent.class).bool(\"collisionEnabled\",\n"
     "                com.lowdragmc.entitystudio.core.state.ESStateField.NET,\n"
     "                c -> c.collisionEnabled, ColliderComponent::setCollisionEnabled);\n"
     "    }"),
    # ---- a collider can be switched off (doc 33 §33): Unreal's SetCollisionEnabled ----
    # ⭐⭐ The switch reaching the world. Surviving would mean the flag is stored and read by nothing,
    # which is the "a checkbox that decorates the editor" shape this line keeps producing.
    ("a collider that is switched off is in the world anyway",
     COLLIDER,
     "        if (!isCollisionEnabled() || !Body.enabled(host())) {",
     "        if (!Body.enabled(host())) {"),
    # ⚠️ Off has to be immediate: an attack already sweeping this tick would otherwise still find a
    # volume the graph just took away. Only the no-tick-in-between reading sees this.
    ("switching a collider off waits for the next tick, so a swing in flight still finds it",
     COLLIDER,
     "            if (volume != null) {\n                volume.setEnabled(false);\n            }\n"
     "            inWorld = false;\n            endAllOverlaps();",
     "            endAllOverlaps();"),
    # ⚠️ The node. The component tests above prove the switch works; this proves a graph can reach it.
    ("the Set Collision Enabled node never switches anything",
     COLLISION_NODES,
     "                volume.setCollisionEnabled(flag(ctx, \"enabled\"));",
     "                { }"),
    # ---- lasting effects on bodies with no ability system (doc 33 §30) ----
    # ⭐⭐⭐ The whole feature. For one round this branch refused the spec and warned, which meant a
    # damage-over-time authored here worked on authored characters and did nothing to any mob.
    ("a lasting effect on a plain body is refused again, so no mob can be poisoned",
     PLAIN_TARGET,
     "        if (!parked && spec.def().duration().lasts()) {",
     "        if (spec.def().duration().lasts()) {\n            if (parked) { return false; }"),
    # ⚠️ The sweep that lets a finished one go. Survives on "the plague stopped biting" alone —
    # only the entry count says the table is not growing for ever.
    ("a parked body is never let go, so the table grows by one per poisoned mob for ever",
     PLAIN_EFFECTS,
     "            if (parked.holdsNothing()) {\n                it.remove();\n            }",
     "            if (parked.holdsNothing() && false) {\n                it.remove();\n            }"),
    ("a dead body keeps its entry, so the level holds every mob it ever poisoned",
     PLAIN_EFFECTS,
     "            if (!parked.isAlive()) {",
     "            if (false) {"),
    # ⚠️ The per-tick re-read. Nothing else needs it: writeBase and damage both re-seed health
    # themselves, so only a change made by something ELSE in the world can notice.
    ("a parked body goes on reading the numbers it had when the effect landed",
     PLAIN_TARGET,
     "    void tick(float seconds) {\n        reseed();",
     "    void tick(float seconds) {"),
    ("a parked body is never ticked, so a plague lands once and then stops",
     PLAIN_EFFECTS,
     "            parked.tick(ESUpdateList.TICK_SECONDS);",
     "            if (parked == null) { parked.tick(ESUpdateList.TICK_SECONDS); }"),
    # the tags half: an effect that grants one had nothing to hold it, and "has nothing" was true
    ("a plain body cannot hold a tag, so nothing can ask whether that mob is plagued",
     PLAIN_TARGET,
     "        tags.updateCount(tag, count);",
     "        { }"),

    # ---- C5 (doc 41 §10): hits into abilities, target data, targeting presets ----
    ("C5 every body shares the caster's bare context, so none of them knows where it was hit",
     ASC,
     "entry.addTo(context, false), attributes)",
     "context, attributes)"),
    ("C5 an effect aimed at a list names nobody as its instigator or causer",
     ASC,
     "                EffectContext.from(hostEntity(), hostEntity()), null);",
     "                EffectContext.NONE, null);"),
    ("C5 the caster is quietly skipped again, which Unreal never does",
     ASC,
     "            for (Entity actor : entry.actors()) {",
     "            for (Entity actor : entry.actors()) {\n                if (actor == hostEntity()) { continue; }"),
    ("C5 a wait stops after the first event, whatever Only Trigger Once says",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTasks.java",
     "                resume(pin, value, once);",
     "                resume(pin, value, true);"),
    ("C5 an exact wait hears the children of its tag too",
     ASC,
     "                if (registration.exact() && !itself) {",
     "                if (false) {"),
    ("C5 Wait Gameplay Event forgets Only Match Exact and hears every child",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTaskNodes.java",
     "listened.addEventListener(tag, exact == null || exact,",
     "listened.addEventListener(tag, false,"),
    ("C5 Commit Ability Cost reports success and spends nothing",
     ASC,
     "        applyCosts(settings, spec.level());\n        return true;",
     "        return true;"),
    ("C5 Commit Ability Cost tells nobody, even when asked to",
     ASC,
     "        if (broadcastCommitEvent) {\n            notifyAbilityCommit(spec);\n        }\n        AbilitySettings settings = spec.def().settings();\n        if (!canAfford(",
     "        AbilitySettings settings = spec.def().settings();\n        if (!canAfford("),
    ("C5 Force Cooldown forces nothing",
     ASC,
     "        if (!force && isOnCooldown(settings)) {",
     "        if (isOnCooldown(settings)) {"),
    ("C5 a whole commit never runs Event Commit Execute",
     ASC,
     "            activation.commitExecute();",
     "            { }"),
    ("C5 a kept hit is on whoever asks, so an effect's damage names a part of somebody else",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/KeptHit.java",
     "        return entity != null && targetId != 0 && entity.getId() == targetId;",
     "        return entity != null;"),
    ("C5 a kept hit forgets which swing it was",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/KeptHit.java",
     "new WeakReference<>(info.attackerTree()), info.name(), info.windowId(),",
     "new WeakReference<>(info.attackerTree()), \"\", info.windowId(),"),
    ("C5 Wait Overlap never answers",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTaskNodes.java",
     "                    resumer.fire(\"onOverlap\",",
     "                    if (false) resumer.fire(\"onOverlap\","),
    ("C5 Wait Overlap keeps answering after the first",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTaskNodes.java",
     "            EsAbilityTasks.await(ctx, \"Wait Overlap\", resumer -> {",
     "            EsAbilityTasks.await(ctx, \"Wait Overlap\", false, resumer -> {"),
    ("C5 an async Perform Targeting never reports what it found",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTaskNodes.java",
     "done -> resumer.fire(\"onTargetReady\", done));",
     "done -> { });"),
    ("C5 a preset reference resolves to nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsTargetDataNodes.java",
     "        TargetingPreset preset = context.tree().assets().get(ESAssetKinds.TARGETING_PRESET, ref);",
     "        TargetingPreset preset = null;"),
    ("C5 an area search finds its own source even when told not to",
     "src/main/java/com/lowdragmc/entitystudio/runtime/targeting/tasks/AoeSelection.java",
     "        if (ignoreSourceActor && source != null) {",
     "        if (false) {"),
    ("C5 the allegiance filter keeps friends and drops foes",
     "src/main/java/com/lowdragmc/entitystudio/runtime/targeting/tasks/AllegianceFilter.java",
     "        return keep == Keep.ALLIED ? !allied : allied;",
     "        return keep == Keep.ALLIED ? allied : !allied;"),
    ("C5 a wall hides nothing from a lock-on",
     "src/main/java/com/lowdragmc/entitystudio/runtime/targeting/tasks/LineOfSightFilter.java",
     "        return wall != null && wall.getType() != HitResult.Type.MISS;",
     "        return false;"),
    ("C5 the actor type filter keeps every type",
     "src/main/java/com/lowdragmc/entitystudio/runtime/targeting/tasks/ActorClassFilter.java",
     "        return !requiredActorTypes.isEmpty() || !requiredClasses.isEmpty();",
     "        return false;"),
    ("C5 sorts add raw numbers, so a large scale drowns a small one",
     "src/main/java/com/lowdragmc/entitystudio/runtime/targeting/tasks/SortTask.java",
     "            results.get(i).addScore(max == 0f ? 0f : raw[i] / max * sign);",
     "            results.get(i).addScore(raw[i] * sign);"),
    ("C5 a filter removes as Unreal does, moving the last result into the hole",
     "src/main/java/com/lowdragmc/entitystudio/runtime/targeting/tasks/FilterTask.java",
     "        request.results().removeIf(result -> shouldRemove(request, result));",
     "        var list = request.results();\n        for (int i = list.size() - 1; i >= 0; i--) {\n"
     "            if (shouldRemove(request, list.get(i))) {\n                list.set(i, list.get(list.size() - 1));\n"
     "                list.remove(list.size() - 1);\n            }\n        }"),
    ("C5 a trace from a living body goes nowhere",
     "src/main/java/com/lowdragmc/entitystudio/runtime/targeting/tasks/TraceSelection.java",
     "            return living.getLookAngle();",
     "            return Vec3.ZERO;"),
    # ⚠️ Survived the first sweep: the removed flag is a second gate — the request never runs either way. What
    # only this line does is take it out of the queue NOW, which queued() — the leak reading — now asserts.
    ("C5b a queued search cannot be taken back",
     "src/main/java/com/lowdragmc/entitystudio/runtime/targeting/Targeting.java",
     "        return side.queue.remove(request) | side.pending.remove(request);",
     "        return true;"),
    ("C5b a script's async search never resumes it",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsTargetDataNodes.java",
     "request -> host.resume(node, new Targeted(node, request)));",
     "request -> { });"),
    ("C5b Send Gameplay Event throws its payload away",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsEffectNodes.java",
     "                if (payload != null) {",
     "                if (false) {"),
    ("C5 the time slice is never checked, so a long preset runs in one tick",
     "src/main/java/com/lowdragmc/entitystudio/runtime/targeting/Targeting.java",
     "            if (useTimeSlicing && request.taskIndex < tasks.size() && System.nanoTime() - started >= budget) {",
     "            if (false) {"),
    ("C5 a requeued search piles its rounds up",
     "src/main/java/com/lowdragmc/entitystudio/runtime/targeting/Targeting.java",
     "                request.results().clear();",
     "                { }"),

    # ---- C6 (doc 41 §17.10): owner-only state — what the ability list and the prediction acks ride ----
    ("C6 an owner-only field is sent to every watcher",
     "src/main/java/com/lowdragmc/entitystudio/core/state/ESStateSchema.java",
     "            if ((field.flags() & ESStateField.OWNER) != 0) {\n                owner |= bit;\n"
     "            } else if ((field.flags() & ESStateField.NET) != 0) {",
     "            if ((field.flags() & ESStateField.OWNER) != 0) {\n                owner |= bit;\n"
     "                net |= bit;\n            } else if ((field.flags() & ESStateField.NET) != 0) {"),
    ("C6 a new owner is told only what changed since the last owner was told",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/ESStateSync.java",
     "                    component.stateShadow(schema).forget(schema.ownerMask());\n",
     ""),
    ("C6 the owner's snapshot leaves the owner-only fields out",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/ESStateSync.java",
     "        boolean owner = watcher != null && handle.hasOwnerFields()\n"
     "                && ESEntityRuntime.owningPlayer(target) == watcher;",
     "        boolean owner = false;"),
    ("C6 owner-only fields are published whether or not anybody owns the body",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/ESStateSync.java",
     "            long ownedChanged = owner == null ? 0L\n",
     "            long ownedChanged = false ? 0L\n"),
    # ---- C6: target data and gameplay events on the wire ----
    ("C6 a hit arrives without its body",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/TargetDataTypes.java",
     "            out.putInt(\"entity\", hit.entity().getId());",
     "            out.putInt(\"entity\", 0);"),
    ("C6 a list of bodies is cut short at Unreal's 31",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/TargetDataTypes.java",
     "                    int[] ids = new int[data.bodies().size()];",
     "                    int[] ids = new int[Math.min(31, data.bodies().size())];"),
    ("C6 a place on a body arrives as the world's centre",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/TargetDataTypes.java",
     "            case ACTOR -> out.putInt(\"entity\", location.actor() == null ? 0 : location.actor().getId());",
     "            case ACTOR -> out.putInt(\"entity\", 0);"),
    ("C6 an event leaves its target data behind",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/GameplayEventWire.java",
     "            out.put(\"targetData\", TargetDataTypes.write(event.targetData()));",
     "            { }"),
    # ---- C6: which copy runs an ability, and how the server answers a client (AbilityNetGameTest) ----
    ("C6 net: the server runs a client's request under a key of its own",
     ASC,
     "            boolean serverKey = isAuthority() && (!key.isValidKey()",
     "            boolean serverKey = isAuthority() && (true"),
    ("C6 net: a server window never acknowledges the client's key",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/ScopedPredictionWindow.java",
     "                owner.acknowledgePredictionKey(key);",
     "                { }"),
    ("C6 net: a client may start what only the server may",
     ASC,
     "        if (spec.def().settings().net().securityPolicy().refusesClientExecution()) {",
     "        if (false) {"),
    ("C6 net: a player's predicted ability asked for on the server is not handed to their client",
     ASC,
     "        if (!isLocallyControlled() && (policy == NetExecutionPolicy.LOCAL_ONLY",
     "        if (false && (policy == NetExecutionPolicy.LOCAL_ONLY"),
    ("C6 net: an end for another run stops this one",
     ASC,
     "        if (run == null || !run.activationKey().equals(key)) {",
     "        if (run == null) {"),
    ("C6 net: a run the client may not end is ended by it",
     ASC,
     "        if (run.hasEnded() || !run.canBeEndedByOtherInstance()) {",
     "        if (run.hasEnded()) {"),
    ("C6 net: a client ends what only the server may end",
     ASC,
     "        if (spec == null || spec.def().settings().net().securityPolicy().refusesClientTermination()) {\n"
     "            return;\n        }\n        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, predictionKey)) {",
     "        if (spec == null) {\n"
     "            return;\n        }\n        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(this, predictionKey)) {"),
    ("C6 net: a client's cancel reaches the server as an end",
     ASC,
     "        if (cancelled) {\n            forceCancelAbilityDueToReplication(run);",
     "        if (false) {\n            forceCancelAbilityDueToReplication(run);"),
    ("C6 net: a run waiting on the player outlives the player's run",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/AbilityActivation.java",
     "            if (task.isWaitingOnRemotePlayerData()) {\n                system.forceCancelAbilityDueToReplication(this);",
     "            if (task.isWaitingOnRemotePlayerData()) {\n                { }"),
    ("C6 net: a task that starts waiting on a player who stopped waits for ever",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/AbilityActivation.java",
     "        if (remoteInstanceEnded && !ended) {",
     "        if (false) {"),
    ("C6 net: an event only the server sees starts a player's predicted ability there",
     ASC,
     "            case LOCAL_ONLY, LOCAL_PREDICTED -> isLocallyControlled();",
     "            case LOCAL_ONLY, LOCAL_PREDICTED -> true;"),
    ("C6 net: an activation that waited for its grant never runs",
     ASC,
     "        added.forEach(this::onGiveAbility);\n        handlePendingActivations();",
     "        added.forEach(this::onGiveAbility);"),
    ("C6 net: a pending activation whose grant never came waits for ever",
     ASC,
     "                                + \"when the next ones did; the activation is dropped\", info.handle());\n"
     "                pendingServerActivatedAbilities.clear();",
     "                                + \"when the next ones did; the activation is dropped\", info.handle());"),
    ("C6 net: a grant taken back leaves the owner's run going",
     ASC,
     "            if (!next.contains(old) && old.isActive()) {",
     "            if (false) {"),
    ("C6 net: an acknowledgement lets go of nothing",
     ASC,
     "                PredictionKeyDelegates.catchUpTo(key);",
     "                { }"),
    ("C6 net: keys nobody will acknowledge are kept for ever",
     ASC,
     "                PredictionKeyDelegates.dropStale(key, MAX_STALE_KEYS);",
     "                { }"),
    # ---- C6: the replicated data cache and the confirm / cancel waits (AbilityConfirmGameTest) ----
    ("C6 cache: an aim for a run that is not running is kept for ever",
     ASC,
     "            if (!isRunningUnder(handle, key)) {\n                return;\n            }\n"
     "            AbilityReplicatedDataCache cache = findOrAdd(handle, key);\n            cache.targetData = data",
     "            AbilityReplicatedDataCache cache = findOrAdd(handle, key);\n            cache.targetData = data"),
    ("C6 cache: a signal for a run that is not running is kept for ever",
     ASC,
     "            if (isRunningUnder(handle, key)) {\n                invokeReplicatedEventWithPayload",
     "            if (true) {\n                invokeReplicatedEventWithPayload"),
    ("C6 cache: the first aim sent wins",
     ASC,
     "            cache.targetData = data == null ? TargetDataHandle.EMPTY : data;",
     "            cache.targetData = cache.targetConfirmed ? cache.targetData : data == null ? TargetDataHandle.EMPTY : data;"),
    ("C6 cache: a cancel leaves the aim in place",
     ASC,
     "            cache.reset();\n            cache.targetCancelled = true;",
     "            cache.targetCancelled = true;"),
    ("C6 cache: a listener that came late is not told what already came",
     ASC,
     "            if (cache.targetConfirmed) {\n                TargetDataHandle data = cache.targetData;\n"
     "                GameplayTag tag = cache.applicationTag;\n"
     "                List.copyOf(cache.targetSetListeners).forEach(listener -> listener.accept(data, tag));\n"
     "                return true;",
     "            if (false) {\n                TargetDataHandle data = cache.targetData;\n"
     "                GameplayTag tag = cache.applicationTag;\n"
     "                List.copyOf(cache.targetSetListeners).forEach(listener -> listener.accept(data, tag));\n"
     "                return true;"),
    ("C6 cache: a signal that already came is never answered",
     ASC,
     "        if (cache.event(type).triggered) {",
     "        if (false) {"),
    ("C6 cache: what was sent about a run outlives it",
     ASC,
     "        abilityTargetDataMap.remove(new CacheKey(activation.spec().handle(), activation.activationKey()));",
     ""),
    ("C6 cache: a bound callback hears every confirm",
     ASC,
     "        genericLocalConfirmCallbacks.clear();",
     ""),
    ("C6 cache: a confirm is heard again by the next wait",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/tasks/WaitConfirmCancelTask.java",
     "        run.system().consumeGenericReplicatedEvent(type, run.spec().handle(), run.activationKey());",
     ""),
    ("C6 cache: a server waiting on the player does not say so",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/tasks/WaitConfirmCancelTask.java",
     "        waitingOnPlayer = true;\n        run.notifyTaskWaitingOnPlayerData();",
     "        run.notifyTaskWaitingOnPlayerData();"),
    ("C6 cache: a wait that has its answer keeps the other button",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/tasks/WaitConfirmCancelTask.java",
     "        ending.run();\n        run.endTask(this);",
     "        ending.run();"),
    ("C6 cache: Wait Confirm waits where nothing is predicted",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/tasks/WaitConfirmTask.java",
     "        if (run.mode() == AbilityActivation.ActivationMode.PREDICTING) {",
     "        if (true) {"),

    # ---- C6.1 third batch: target actors and the wait on them (doc 41 §17.10 H) ----
    ("C6 target: the server puts up an actor for a player's aim",
     WAIT_TARGET_DATA,
     "        return run.system().isLocallyControlled() || actor.shouldProduceTargetDataOnServer();",
     "        return true;"),
    ("C6 target: the server's copy does not wait for the player's aim",
     WAIT_TARGET_DATA,
     "        if (system.isLocallyControlled() || actor.shouldProduceTargetDataOnServer()) {\n            return;\n"
     "        }\n        int handle",
     "        if (true) {\n            return;\n        }\n        int handle"),
    ("C6 target: an aim that came first is never answered",
     WAIT_TARGET_DATA,
     "        system.callReplicatedTargetDataDelegatesIfSet(handle, run.activationKey());\n",
     ""),
    ("C6 target: a player's aim is not used up",
     WAIT_TARGET_DATA,
     "        run.system().consumeClientReplicatedTargetData(run.spec().handle(), run.activationKey());\n",
     ""),
    ("C6 target: an aim the actor refuses is taken anyway",
     WAIT_TARGET_DATA,
     "        handOn(actor != null && !actor.onReplicatedTargetDataReceived(data) ? cancelled : validData, data, last);",
     "        handOn(validData, data, last);"),
    ("C6 target: a wait that ends itself stays on the run's list",
     WAIT_TARGET_DATA,
     "    private void endTask() {\n        run.endTask(this);",
     "    private void endTask() {\n        cancel();"),
    ("C6 target: Custom Multi ends on its first answer",
     WAIT_TARGET_DATA,
     "            boolean last = confirmationType != ConfirmationType.CUSTOM_MULTI;\n            handOn(validData, data, last);",
     "            boolean last = true;\n            handOn(validData, data, last);"),
    ("C6 target: the ability ending leaves the actor up",
     WAIT_TARGET_DATA,
     "        unbind.clear();\n        if (targetActor != null) {\n            targetActor.destroy();\n        }",
     "        unbind.clear();"),
    ("C6 target: a refused confirm leaves the actor deaf",
     TARGET_ACTOR,
     "        if (boundLocally) {\n            localBindings.add(system.addGenericLocalConfirmCallback(this::confirmTargeting));\n"
     "        } else if (boundRemotely) {",
     "        if (false) {\n            localBindings.add(system.addGenericLocalConfirmCallback(this::confirmTargeting));\n"
     "        } else if (false) {"),
    ("C6 target: an instant ground trace is asked before it has traced",
     GROUND_TRACE,
     "        if (!traced && sourceActor != null) {",
     "        if (false) {"),
    ("C6 target: with no player a trace looks straight ahead, not where the body looks",
     TRACE_ACTOR,
     "                : new PlayerViewPoints.ViewPoint(source.getEyePosition(), source.getLookAngle());",
     "                : new PlayerViewPoints.ViewPoint(source.getEyePosition(), new Vec3(0, 0, 1));"),
    ("C6 target: a refused spot floats by the shape's height",
     GROUND_TRACE,
     "                    : at(hit, lifted.subtract(0, collisionHeightOffset, 0));",
     "                    : at(hit, lifted);"),
    ("C6 target: a body is somewhere to stand",
     GROUND_TRACE,
     "            if (!local.blocking() || local.entity() instanceof LivingEntity) {",
     "            if (!local.blocking()) {"),
    ("C6 target: a radius keeps what its filter drops",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/target/RadiusTargetActor.java",
     "            if (body instanceof LivingEntity && !hitActors.contains(body) && passesFilter(body)) {",
     "            if (body instanceof LivingEntity && !hitActors.contains(body)) {"),
    ("C6 target: Target Confirm confirms nothing",
     ASC,
     "                actor.confirmTargeting();\n            } else {\n                spawnedTargetActors.add(actor);",
     "            } else {\n                spawnedTargetActors.add(actor);"),
    ("C6 target: a multi wait's last answer leaves its node waiting",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsAbilityTaskNodes.java",
     "        if (task.isLastAnswer()) {\n            resumer.finish(pin, data);",
     "        if (false) {\n            resumer.finish(pin, data);"),
    ("C6 target: what a node published is dropped between a task's resumes",
     GRAPH_BODY,
     "        runner.retainExecOutputsWhile(() -> !run.hasEnded());",
     "        runner.retainExecOutputsWhile(run::isWaiting);"),
    ("C6 target: a sweep meets the blocks along its middle only",
     TRACE_QUERY,
     "        if (shape != null) {\n            sweepBlocks(out, length, blocks, blocking);\n            return;\n        }\n",
     ""),
    ("C6 target: the blocks are many bodies to a sweep",
     TRACE_QUERY,
     "                    out.add(blockInsideAt(pos.immutable(), blocking));\n                    return;",
     "                    out.add(blockInsideAt(pos.immutable(), blocking));\n                    break;"),
    ("C6 target: a ground trace aimed at nothing searches back from the horizon",
     GROUND_TRACE,
     "            HitResult adjusted = hit.blocking() ? adjustCollisionResultForShape(level, from, lifted, source) : null;",
     "            HitResult adjusted = adjustCollisionResultForShape(level, from, lifted, source);"),
    ("C6 target: a trace set off just above the floor starts inside it",
     "src/main/java/com/lowdragmc/entitystudio/runtime/collision/LoadedBlocks.java",
     "                if (part.move(pos).contains(from)) {",
     "                if (part.move(pos).contains(from.add(to.subtract(from).scale(0.001)))) {"),
    ("C6 target: a blade is stopped by the floor it skims",
     "src/main/java/com/lowdragmc/entitystudio/runtime/combat/LevelSweepQuery.java",
     "        List<HitResult> met = filtered(Collision.sweep(level, shape, rotation, from, to)).world(false).multi(hits);",
     "        List<HitResult> met = filtered(Collision.sweep(level, shape, rotation, from, to)).multi(hits);"),
]


EXAMPLE = "src/main/java/com/lowdragmc/entitystudio/gui/editor/example/GasExample.java"
SWORD = "src/main/java/com/lowdragmc/entitystudio/gui/editor/example/SwordCharacterExample.java"
WITHERED_GAS = "src/main/java/com/lowdragmc/entitystudio/gui/editor/example/WitheredGasExample.java"

#:
#: ⚠️ The world table. Everything above is about one link at a time; these are about the CHAIN —
#: a key bound to an action, an action a script hears, a request that crosses to the server, an
#: ability the server agrees to run, a body that applies an effect, an attribute that moves, and a
#: number that comes back. Six of the seven ways it breaks look identical from outside: nothing
#: happens. Each entry below breaks a different link.
UITEST_MUTATIONS = [
    ("es_gas",
     "the press never activates the ability, so nothing happens anywhere",
     EXAMPLE,
     "        wire(model, pressed, \"next\", activate, \"trigger\");",
     "        if (false) wire(model, pressed, \"next\", activate, \"trigger\");"),
    ("es_gas",
     "the ability's graph never ends it, so only the first press does anything",
     EXAMPLE,
     "        wire(model, apply, \"next\", end, \"trigger\");",
     "        if (false) wire(model, apply, \"next\", end, \"trigger\");"),
    ("es_gas",
     "activating an ability does not run its graph",
     ASC,
     "        activation.start();",
     "        { }"),
    # ---- M4: the ability is an asset with its own graph, and it winds up ----
    ("es_gas",
     "the wind-up never completes, so the poison ability waits for ever and the key stops working",
     EXAMPLE,
     "            wire(model, paid, \"trueExec\", wait, \"trigger\");",
     "            { }"),
    ("es_gas",
     "an ability's wait resumes into the character's script instead of its own graph",
     ACTIVATION,
     "        return ScriptContext.of(system.owner(), system, 0f, extra, this);",
     "        return ScriptContext.of(system.owner(), system, 0f, extra);"),
    ("es_gas",
     "the ability asset is written without its wrapper, so the graph is stored where nothing looks "
     "for it",
     EXAMPLE,
     "                AbilityCodec.write(AbilityDef.of(\"\", abilityGraph(effectRef, 0f), swingGates(costRef))));",
     "                abilityGraph(effectRef, 0f));"),
    ("es_gas",
     "the swing's cost is never spent, so it is free",
     ASC,
     "        applyCosts(settings, spec.level());\n        AbilityActivation activation",
     "        AbilityActivation activation"),
    ("es_gas",
     "an ability never holds the tags it declares, so nothing can be interlocked against it",
     ASC,
     "        for (GameplayTag tag : settings.activationOwnedTags()) {\n            addLooseTag(tag);\n        }",
     "        { }"),
    # ⚠️⚠️ NOT here: "the graph ignores whether it committed". It SURVIVED, and the reason is worth
    # keeping — in the example nothing happens between the check and the commit, so the commit never
    # fails and the false branch is unreachable. It becomes reachable for an ability that commits
    # AFTER waiting (a spell that charges on confirm), which is what the GameTest
    # `anAbilityThatCannotPayWhenItCommitsDoesNotDoItsJob` builds on purpose.
    ("es_gas",
     "the body is never granted the ability, so the activation has nothing to run",
     ASC,
     "            grantAbility(ability, 1);",
     "            { }"),
    ("es_gas",
     "the prefab has no mover, so nothing ever pulls the key out of the keyboard",
     EXAMPLE,
     "        root.addComponent(new com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent());",
     "        { }"),

    # ---- M2's half: the effect that lasts. Each of these is a different way for "the poison did
    # nothing visible" to be true, and from the world they all look the same.
    ("es_gas",
     "the second key is never bound, so H reaches nothing",
     EXAMPLE,
     "        context.bind(new InputBinding(KeySpec.raw(POISON_KEY), new InputMappingDef(poisonActionRef)));",
     "        { }"),
    ("es_gas",
     "a periodic effect's modifiers go into the aggregator as well as being executed, so every bite "
     "is counted twice",
     FX + "ActiveEffects.java",
     "        if (effect.def().isPeriodic()) {\n            return;\n        }",
     "        { }"),
    ("es_gas",
     "the tick clock is never wound back, so a poison bites once and then only counts down",
     FX + "ActiveEffects.java",
     "                    effect.setUntilNextTick(effect.untilNextTick() + period);",
     "                    effect.setUntilNextTick(Float.MAX_VALUE);"),
    # ⚠️ NOT here: `while` → `if` in the periodic loop. It is in the JUnit table above, where a
    # three-second frame can be handed to tick() on purpose; in the world the server's own tick is
    # 50 ms against a one-second period, so the loop never runs twice and the mutant is EQUIVALENT.
    ("es_gas",
     "an expiring effect leaves the tag it granted on the body for good",
     FX + "EffectComponents.java",
     "            if (!active.isInhibited()) {\n                for (GameplayTag tag : tags) {\n"
     "                    target.removeTag(tag, 1);\n                }\n            }",
     "            { }"),
    ("es_gas",
     "a second application starts a second copy rather than stacking onto the one that is there",
     FX + "ActiveEffects.java",
     "        ActiveEffect existing = def.stacking() == Stacking.Type.NONE ? null : findStack(def, sourceId);",
     "        ActiveEffect existing = null;"),
    ("es_gas",
     "a stack does not multiply what the effect does, so two stacks bite as hard as one",
     FX + "ActiveEffects.java",
     "        float bias = op.bias();\n        return bias + (magnitude - bias) * stacks;",
     "        return magnitude;"),
    # ⚠️⚠️ NOT here: "a periodic tick is never announced". It SURVIVED in the world and the reason is
    # worth keeping — `ESStateSync` audits every component once every 64 ticks and sends whatever it
    # finds, so the client reaches the right health anyway, about three seconds late, with an error
    # in the log. The scenario would have to race the audit to see it. The entry lives in the
    # GameTest table, where the dirty flag itself is a reading.

    # ---- the tips are SHOWN, not merely translated ----
    # ⚠️ 72 tip texts for this layer were already in en_us.json and not one was ever displayed.
    # LangCoverageTest cannot see that: a key that resolves and a key nobody asks for look the same
    # to it. The reading has to be the widget.
    ("es_effect_editor",
     "a row's tip is written but never attached, so the explanation is in the lang file and "
     "nowhere else",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/effects/EffectDocument.java",
     "                }, true).setTips(\"es.effect.attribute.tips\"));",
     "                }, true));"),
    # ⚠️ "an effect/ability field is the plain library picker again" were here, and they are gone
    # rather than re-anchored: what they called a defect is the shipped behaviour now. The library
    # picker is right BECAUSE the library holds both routes — the entries above, against
    # RegistryBuiltinProvider, are what guards the half that used to be missing.

    # ---- declaring a game's own attributes, which had zero editor coverage until now ----
    ("es_attribute_set",
     "a row added in the set editor is never written back to the document",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/attributes/AttributeSetDocument.java",
     "        attributes.setOnUpdate(list -> {\n            rows.clear();\n            rows.addAll(list);\n        });",
     "        attributes.setOnUpdate(list -> { });"),
    ("es_attribute_set",
     "the attribute picker forgets the library, so an authored attribute exists at runtime and "
     "not in the editor",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/attributes/AuthoredAttributes.java",
     "            if (document == null) {\n                continue;\n            }",
     "            if (document != null || true) {\n                continue;\n            }"),

    # ---- the registry's entries are built-ins of the same library (doc 33 §32) ----
    # ⚠️ The failure these guard is not "the row looks wrong". It is that a Java-registered ability
    # or a built-in attribute set becomes UNPICKABLE while the authored ones still show, so the
    # field looks like it is working and half the game is missing from it. Both scenarios below read
    # the LIBRARY rather than a widget, which is why one mutation kills them both.
    ("es_effect_editor",
     "the registered half never reaches the library, so only authored assets can be picked",
     BUILTIN,
     "            if (!published.contains(entry.getKey()) && entry.getValue() != null) {\n"
     "                addResource(entry.getKey(), entry.getValue());\n            }",
     "            { }"),
    # ⚠️⚠️ The late half: buildBuiltin runs ONCE, and our own /entitystudio_example java_gas
    # registers from a command long after the editor's library was built. Without the re-derive the
    # panel is simply missing them, with nothing said.
    ("es_effect_editor",
     "the library never re-derives, so anything registered after the editor opened is missing",
     BUILTIN,
     "    public boolean checkAndUpdateResourceProvider() {\n        return sync();",
     "    public boolean checkAndUpdateResourceProvider() {\n        if (true) { return false; }\n        return sync();"),
    ("es_attribute_set",
     "the built-in attribute sets never reach the library, so es:vitals cannot be chosen",
     BUILTIN,
     "        for (var entry : now.entrySet()) {",
     "        for (var entry : java.util.Map.<String, T>of().entrySet()) {"),

    # ---- M3c-4: the sword's hit IS the effect its window names (doc 33 section 23) ----
    # ⚠️ These are the world's own, not a second copy of HitEffectGameTest. What the game test
    # cannot say is whether the EXAMPLE is wired up — every line below is example-authoring code,
    # reached by nothing but a running client that builds the prefab and swings it.
    # ⚠️ "blade" is in all three labels on purpose: it is what `--only blade` selects, and no other
    # entry in any table uses the word (the GAS example has a key, not a weapon).
    ("es_sword",
     "the blade's window never names an effect, so a hit that lands carries nothing",
     SWORD,
     "        attack.actions().effect(damageRef)\n",
     "        attack.actions()\n"),
    ("es_sword",
     "the blade's effect asset has no formula on it, so it applies and decides nothing",
     SWORD,
     "        row.calculation = com.lowdragmc.entitystudio.core.effects.DamageExecution.ID;",
     "        row.calculation = \"\";"),
    ("es_sword",
     "the blade's Set By Caller never reaches the effect, so all three stages hit for the same amount",
     SWORD,
     "                .setByCaller(CharacterExample.DAMAGE_TAG, damage)\n",
     "                .setByCaller(CharacterExample.DAMAGE_TAG, 1f)\n"),

    # ---- the ability layer on a real character (doc 33 §29) ----------------------------------
    # ⚠️⚠️ The bug this scenario was written against and did not catch until it was made to: the
    # area attacks hung their hit on a notify window, and the withered's heavy and skills montages
    # carry no notifies at all — so the cleave and the plague silently never landed.
    ("es_withered_gas",
     "the area attacks hang their hit on a notify window their montage does not have",
     WITHERED_GAS,
     "        wire(model, play, \"onBlendedIn\", overlap, \"trigger\");",
     "        wire(model, play, \"onNotifyBegin\", overlap, \"trigger\");"),
    # ⚠️ The one-vs-crowd contrast, which is the only thing separating the strike from the cleave.
    ("es_withered_gas",
     "the single-target strike reaches as far as the plague, so it is a crowd attack too",
     WITHERED_GAS,
     "        setInputConstant(reach, \"radius\", STRIKE_REACH);",
     "        setInputConstant(reach, \"radius\", PLAGUE_RADIUS);"),
    # ⚠️⚠️ And the lasting-vs-instant contrast: without a period the plague grants its tag and takes
    # nothing, which "the plague landed" alone would call a pass.
    ("es_withered_gas",
     "the plague does not tick, so it marks a body and never bites it",
     WITHERED_GAS,
     "        document.setPeriod(PLAGUE_PERIOD);",
     "        document.setPeriod(0f);"),
    # ⚠️⚠️⚠️ The half of the sphere query that finds ordinary mobs. Without it the node answers an
    # empty list against every pig, zombie and villager in the game.
    ("es_withered_gas",
     "the sphere finds only bodies with volumes of ours, so no ordinary mob is ever in an area attack",
     QUERY_NODES,
     "                    .world(false).multi(found);",
     "                    .world(false).bodies(false).multi(found);"),

    # ---- the blast: a circle aimed on the ground (doc 41 §17.10) ----------------------------------
    ("es_withered_gas",
     "the circle never follows the aim, so it stays where the body stood",
     "src/main/java/com/lowdragmc/entitystudio/client/runtime/ESFrameDriver.java",
     "        com.lowdragmc.entitystudio.runtime.ability.target.TargetActors.tickClient(lastDeltaSeconds);\n",
     ""),
    ("es_withered_gas",
     "the circle's first event comes before its script is resolved, so it is never sized to the blast",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        EsScriptRunner active = runner();\n        List<NodeModel> entries = reticleEntries.get(event.kind());",
     "        EsScriptRunner active = runner;\n        List<NodeModel> entries = reticleEntries.get(event.kind());"),
    ("es_withered_gas",
     "the targeting keys never go on, so a left click swings instead of putting the circle down",
     WITHERED_GAS,
     "        setInputConstant(keysOn, \"enabled\", true);",
     "        setInputConstant(keysOn, \"enabled\", false);"),
    ("es_withered_gas",
     "the blast searches round nowhere in particular rather than where the circle was put down",
     WITHERED_GAS,
     "        wire(model, landed, \"endPoint\", centre, \"literalPosition\");\n",
     ""),
]


def run_uitest(scenario):
    """One run of a scenario.

    ⚠️ ``LDLIB2_TEST_EARLY_WINDOW=false`` in the environment — the client sub-builds do not inherit
    Gradle properties, and without it a machine with a display opens a real window and the run
    stalls until the watchdog kills it, with not one ``[uitest]`` line in the log.
    """
    import os
    import subprocess
    environment = dict(os.environ)
    environment["LDLIB2_TEST_EARLY_WINDOW"] = "false"
    proc = subprocess.run(_mod.launcher()
                          + ["runParTest", "verifyParTest", "-PldTest=" + scenario,
                             "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                             "--console=plain"],
                          capture_output=True, timeout=1800, env=environment, **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    if proc.returncode == 0 and "parallel test: PASS" in text:
        return None
    fails = [line.strip() for line in text.splitlines()
             if "parallel test:" in line or "[ASSERT]" in line or "ERROR -" in line]
    return fails[:5] or ["(build failed for another reason — read the output)"]


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 1)
    if not table:
        print("no scenario mutation label contains", repr(only))
        return
    for scenario in sorted({entry[0] for entry in table}):
        fails = run_uitest(scenario)
        if fails:
            print("ABORTED:", scenario, "does not pass unmutated:", *fails[:5], sep="\n  ")
            return
        print("baseline   green  " + scenario)
    _mod.sweep(table, lambda entry: run_uitest(entry[0]), lambda entry: entry[1:])


def main(only=None):
    table = _mod.select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({entry[0] for entry in table})
    fails = _mod.run_tests(every)
    if fails:
        print("ABORTED: the suite does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_tests(entry[0]), lambda entry: entry[1:])


def main_gametest(only=None):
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


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
