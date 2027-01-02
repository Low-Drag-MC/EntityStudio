# EntityStudio

<div align="center">

**An entity editor that runs inside Minecraft: models, animation, physics, abilities, AI and cutscenes, all in one place.**

[![GitHub stars](https://img.shields.io/github/stars/Low-Drag-MC/EntityStudio?style=for-the-badge&logo=github)](https://github.com/Low-Drag-MC/EntityStudio/stargazers)
[![CurseForge](https://img.shields.io/badge/CurseForge-EntityStudio-F16436?style=for-the-badge&logo=curseforge)](https://www.curseforge.com/minecraft/mc-mods/entitystudio)
[![Latest Maven version](https://img.shields.io/maven-metadata/v?style=for-the-badge&label=latest&metadataUrl=https%3A%2F%2Fmaven.firstdark.dev%2Fsnapshots%2Fcom%2Flowdragmc%2Fentitystudio%2Fentitystudio-1.21.1%2Fmaven-metadata.xml)](https://maven.firstdark.dev/#/snapshots/com/lowdragmc/entitystudio/entitystudio-1.21.1)
[![NeoForge](https://img.shields.io/badge/NeoForge-1.21.1-E04E14?style=for-the-badge)](https://neoforged.net/)
[![License: LGPL v3](https://img.shields.io/badge/license-LGPL%20v3-3DA639?style=for-the-badge)](LICENSE)

[Documentation](https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/) |
[Your First Entity](https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/getting-started/first-entity.html) |
[Examples](https://github.com/Low-Drag-MC/EntityStudioExamples) |
[CurseForge](https://www.curseforge.com/minecraft/mc-mods/entitystudio) |
[Discord](https://discord.com/invite/sDdf2yD9bh)

</div>

---

EntityStudio (ES) is an editor and a framework for custom entities, inspired by Unreal and Unity. Import a model, give it animations, a way to move, abilities and a mind of its own, and try it without leaving the game. Use the visual editor, write it in Java, or mix the two.

ES is in beta, so things can still change between versions.

## Videos

<table>
<tr>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=2PsZVKEcmfQ"><img src="https://img.youtube.com/vi/2PsZVKEcmfQ/maxresdefault.jpg" alt="EntityStudio teaser"></a><br>
<strong><a href="https://www.youtube.com/watch?v=2PsZVKEcmfQ">Teaser</a></strong> <sub>6 min</sub><br>
A dragon fight, paused halfway through to see how it was made.
</td>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg"><img src="https://img.youtube.com/vi/iIyNVpy1qSg/maxresdefault.jpg" alt="EntityStudio features in detail"></a><br>
<strong><a href="https://www.youtube.com/watch?v=iIyNVpy1qSg">Features in Detail</a></strong> <sub>14 min</sub><br>
Everything ES can do, feature by feature, and eight small games an AI made with it.
</td>
</tr>
</table>

## Features

<table>
<tr>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=23s"><img src=".github/readme/prefabs.webp" alt="A prefab opened in the editor: a gatehouse made of two towers and their lamps"></a><br>
<strong>Prefabs and Scenes</strong> <sub><a href="https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/prefabs/">Docs</a> · <a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=23s">Video 0:23</a></sub><br>
Build an entity out of objects and components, and put prefabs inside prefabs. Change one, and everything that uses it follows. One entity can wear many of them at once: a look, a weapon, wings. A whole scene can be a prefab too.
</td>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=88s"><img src=".github/readme/play_in_editor.webp" alt="A fight running inside the editor window"></a><br>
<strong>Play in the Editor</strong> <sub><a href="https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/editor/simulation.html">Docs</a> · <a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=88s">Video 1:28</a></sub><br>
Press play and try it right there. Pause, step frame by frame, and change values while it runs. Stop, and everything is back as it was.
</td>
</tr>
<tr>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=118s"><img src=".github/readme/animation_blueprint.webp" alt="A state machine lighting up as the player climbs a wall"></a><br>
<strong>Animation Blueprints</strong> <sub><a href="https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/animation/animation-blueprint/">Docs</a> · <a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=118s">Video 1:58</a></sub><br>
State machines, blend spaces, layers, slots, aim offsets and montages. The running state lights up, so you can see why a body does what it does.
</td>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=157s"><img src=".github/readme/ik.webp" alt="Setting a hand on a sword with IK in the editor"></a><br>
<strong>IK, Control Rig and Retargeting</strong> <sub><a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=157s">Video 2:37</a></sub><br>
Feet that find the ground and hands that hold what they should, full body IK, procedural animation with Control Rig, and one set of animations for bodies of any shape.
</td>
</tr>
<tr>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=224s"><img src=".github/readme/physics.webp" alt="A stone tower coming apart after a wrecking ball hit it"></a><br>
<strong>Physics</strong> <sub><a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=224s">Video 3:44</a></sub><br>
Our own engine, MineBox3D, is built in. Rigid bodies, colliders and constraints are components. Ragdolls are generated in one click, and cloth is painted on.
</td>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=293s"><img src=".github/readme/movement.webp" alt="Players walking on the side of a small cube-shaped planet"></a><br>
<strong>Movement</strong> <sub><a href="https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/movement/">Docs</a> · <a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=293s">Video 4:53</a></sub><br>
Walking, swimming, climbing and flying, or a mode you write yourself. With network prediction and correction, gravity in any direction, and Motion Warping for attacks that land where they should.
</td>
</tr>
<tr>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=346s"><img src=".github/readme/vehicles.webp" alt="A player driving a wooden house that walks on four stone legs"></a><br>
<strong>Vehicles and Cameras</strong> <sub><a href="https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/movement/camera/">Docs</a> · <a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=346s">Video 5:46</a></sub><br>
Mounting, driving and network sync are taken care of, whether it is a car, a dragon or a walking house. Cameras are components, with a spring arm that stays out of walls.
</td>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=396s"><img src=".github/readme/abilities.webp" alt="A player fighting a boss in a ring of fire"></a><br>
<strong>Combos and Abilities</strong> <sub><a href="https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/gameplay/">Docs</a> · <a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=396s">Video 6:36</a></sub><br>
Connect attacks in the Combo Graph. Abilities, attributes, effects and tags are modeled on Unreal's GAS, and Gameplay Cues play what you see and hear.
</td>
</tr>
<tr>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=459s"><img src=".github/readme/pathfinding.webp" alt="A path through a huge round maze, found region by region"></a><br>
<strong>AI</strong> <sub><a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=459s">Video 7:39</a></sub><br>
State Trees with breakpoints, sight and hearing, and hierarchical pathfinding for very large maps that keeps up when blocks change.
</td>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=506s"><img src=".github/readme/materials.webp" alt="A material that burns away, and its parameters"></a><br>
<strong>Materials</strong> <sub><a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=506s">Video 8:26</a></sub><br>
A Shader Graph for surfaces, overlay materials for outlines and shields, your own GLSL, and post-processing. Works with Iris shader packs.
</td>
</tr>
<tr>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=572s"><img src=".github/readme/performance.webp" alt="An army of animated piglins that reaches the horizon"></a><br>
<strong>Performance</strong> <sub><a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=572s">Video 9:32</a></sub><br>
GPU instancing, static batching, LODs made on import, and skinning in a compute shader. Works with Distant Horizons, for things you can see from far away.
</td>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=617s"><img src=".github/readme/sequence.webp" alt="A cutscene on the timeline, with its cameras, animation and effects"></a><br>
<strong>Sequence</strong> <sub><a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=617s">Video 10:17</a></sub><br>
Cutscenes with cameras, animation, effects and sound on one timeline. Scrub through it and see the result live.
</td>
</tr>
<tr>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=657s"><img src=".github/readme/scripting.webp" alt="A Java method on the left, and the node made from it on the right"></a><br>
<strong>Visual Scripting</strong> <sub><a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=657s">Video 10:57</a></sub><br>
Events, variables, functions, delays and replication, as nodes. Put <code>@ScriptCallable</code> on a Java method, and it becomes a node at compile time.
</td>
<td width="50%" valign="top">
<a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=702s"><img src=".github/readme/java.webp" alt="The teaser's dragon, written in Java and opened in the editor"></a><br>
<strong>Java API</strong> <sub><a href="https://www.youtube.com/watch?v=iIyNVpy1qSg&t=702s">Video 11:42</a></sub><br>
Whatever the editor makes, Java can make too, by hand or with an AI agent. Assets made in code open in the editor like any other.
</td>
</tr>
</table>

Effects are made with [Photon](https://github.com/Low-Drag-MC/Photon), and you can edit them without leaving the ES editor.

## Examples

Ten things made with ES, in one open-source mod: [EntityStudioExamples](https://github.com/Low-Drag-MC/EntityStudioExamples). Play them, open them in the editor, and copy what you need. The last eight were made by an AI on its own, from the idea to the testing.

<table>
<tr>
<td width="20%" align="center"><a href="https://github.com/Low-Drag-MC/EntityStudioExamples#the-cinderfall-fight"><img src="https://raw.githubusercontent.com/Low-Drag-MC/EntityStudioExamples/master/docs/images/cinderfall.jpg" alt="The cinderfall fight"></a><br><sub>The cinderfall fight</sub></td>
<td width="20%" align="center"><a href="https://github.com/Low-Drag-MC/EntityStudioExamples#the-sports-car"><img src="https://raw.githubusercontent.com/Low-Drag-MC/EntityStudioExamples/master/docs/images/vehicle.jpg" alt="The sports car"></a><br><sub>The sports car</sub></td>
<td width="20%" align="center"><a href="https://github.com/Low-Drag-MC/EntityStudioExamples#living-chess"><img src="https://raw.githubusercontent.com/Low-Drag-MC/EntityStudioExamples/master/docs/images/chess.jpg" alt="Living chess"></a><br><sub>Living chess</sub></td>
<td width="20%" align="center"><a href="https://github.com/Low-Drag-MC/EntityStudioExamples#the-owls-shop"><img src="https://raw.githubusercontent.com/Low-Drag-MC/EntityStudioExamples/master/docs/images/shop.jpg" alt="The owl's shop"></a><br><sub>The owl's shop</sub></td>
<td width="20%" align="center"><a href="https://github.com/Low-Drag-MC/EntityStudioExamples#croak--roll"><img src="https://raw.githubusercontent.com/Low-Drag-MC/EntityStudioExamples/master/docs/images/band.jpg" alt="Croak &amp; Roll"></a><br><sub>Croak &amp; Roll</sub></td>
</tr>
<tr>
<td width="20%" align="center"><a href="https://github.com/Low-Drag-MC/EntityStudioExamples#this-side-up"><img src="https://raw.githubusercontent.com/Low-Drag-MC/EntityStudioExamples/master/docs/images/gravity.jpg" alt="This Side Up"></a><br><sub>This Side Up</sub></td>
<td width="20%" align="center"><a href="https://github.com/Low-Drag-MC/EntityStudioExamples#the-hill-that-walks"><img src="https://raw.githubusercontent.com/Low-Drag-MC/EntityStudioExamples/master/docs/images/colossus.jpg" alt="The Hill That Walks"></a><br><sub>The Hill That Walks</sub></td>
<td width="20%" align="center"><a href="https://github.com/Low-Drag-MC/EntityStudioExamples#the-nursery-floor-war"><img src="https://raw.githubusercontent.com/Low-Drag-MC/EntityStudioExamples/master/docs/images/tabletop.jpg" alt="The Nursery Floor War"></a><br><sub>The Nursery Floor War</sub></td>
<td width="20%" align="center"><a href="https://github.com/Low-Drag-MC/EntityStudioExamples#clutch"><img src="https://raw.githubusercontent.com/Low-Drag-MC/EntityStudioExamples/master/docs/images/claw.jpg" alt="Clutch"></a><br><sub>Clutch</sub></td>
<td width="20%" align="center"><a href="https://github.com/Low-Drag-MC/EntityStudioExamples#the-sea-in-a-bottle"><img src="https://raw.githubusercontent.com/Low-Drag-MC/EntityStudioExamples/master/docs/images/fishing.jpg" alt="The Sea in a Bottle"></a><br><sub>The Sea in a Bottle</sub></td>
</tr>
</table>

## Getting Started

1. Install [EntityStudio](https://www.curseforge.com/minecraft/mc-mods/entitystudio), [LDLib2](https://www.curseforge.com/minecraft/mc-mods/ldlib) and [Photon](https://www.curseforge.com/minecraft/mc-mods/photon), on the client and on the server.
2. Open a single-player world and run `/es editor`.
3. Follow [Your First Entity](https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/getting-started/first-entity.html), from an empty prefab to an entity in the world.

| | |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.217 or newer |
| LDLib2 | 2.2.54 or newer, 2.2.54.a recommended |
| Photon | 3.0.0 or newer |

KilaGraph and MineBox3D are inside the ES jar (`entitystudio-1.21.1-<version>-all.jar`), so there is nothing else to install. If you know Unity or Unreal, [Coming from Other Engines](https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/getting-started/coming-from-other-engines.html) tells you what is called what here.

## For Mod Developers

The latest versions on Maven:

[![entitystudio](https://img.shields.io/badge/dynamic/xml?url=https%3A%2F%2Fmaven.firstdark.dev%2Fsnapshots%2Fcom%2Flowdragmc%2Fentitystudio%2Fentitystudio-1.21.1%2Fmaven-metadata.xml&query=%2F%2Fmetadata%2Fversioning%2Flatest&label=entitystudio&cacheSeconds=300)](https://maven.firstdark.dev/#/snapshots/com/lowdragmc/entitystudio/entitystudio-1.21.1)
[![ldlib2](https://img.shields.io/badge/dynamic/xml?url=https%3A%2F%2Fmaven.firstdark.dev%2Fsnapshots%2Fcom%2Flowdragmc%2Fldlib2%2Fldlib2-neoforge-1.21.1%2Fmaven-metadata.xml&query=%2F%2Fmetadata%2Fversioning%2Flatest&label=ldlib2&cacheSeconds=300)](https://maven.firstdark.dev/#/snapshots/com/lowdragmc/ldlib2/ldlib2-neoforge-1.21.1)
[![photon](https://img.shields.io/badge/dynamic/xml?url=https%3A%2F%2Fmaven.firstdark.dev%2Fsnapshots%2Fcom%2Flowdragmc%2Fphoton%2Fphoton-neoforge-1.21.1%2Fmaven-metadata.xml&query=%2F%2Fmetadata%2Fversioning%2Flatest&label=photon&cacheSeconds=300)](https://maven.firstdark.dev/#/snapshots/com/lowdragmc/photon/photon-neoforge-1.21.1)

```gradle
repositories {
    maven { url = "https://maven.firstdark.dev/snapshots" }   // EntityStudio, LDLib2, KilaGraph, Photon, MineBox3D
    mavenCentral()                                              // jglTF, Jackson
}

dependencies {
    // what EntityStudio is built on: always the `all` jars
    implementation "com.lowdragmc.ldlib2:ldlib2-neoforge-${minecraft_version}:${ldlib2_version}:all"
    implementation "com.lowdragmc.photon:photon-neoforge-${minecraft_version}:${photon_version}:all"

    implementation "com.lowdragmc.entitystudio:entitystudio-${minecraft_version}:${entitystudio_version}"
    // only to turn your own Java methods into script nodes (@ScriptCallable, @ScriptProperty, @ScriptStruct)
    annotationProcessor "com.lowdragmc.entitystudio:entitystudio-script-processor:${entitystudio_version}"
}
```

KilaGraph and MineBox3D come along with EntityStudio, so they need no lines of their own.

Declare all three mods in `neoforge.mods.toml`. Players of your mod install them too.

```toml
[[dependencies.${mod_id}]]
    modId = "es"
    type = "required"
    versionRange = "[21.0.0.6.beta,)"
    ordering = "AFTER"
    side = "BOTH"

[[dependencies.${mod_id}]]
    modId = "ldlib2"
    type = "required"
    versionRange = "[2.2.54,)"
    ordering = "AFTER"
    side = "BOTH"

[[dependencies.${mod_id}]]
    modId = "photon"
    type = "required"
    versionRange = "[3.0.0,)"
    ordering = "AFTER"
    side = "BOTH"
```

Put a prefab into the world, or on somebody:

```java
// an entity of its own
StudioEntities.spawnLiving(
        level, ResourceLocation.parse("mymod:beast"), position, new Quaternionf(),
        StudioEntities.Options.DEFAULT, null);

// worn by a player or a mob, over what they look like already
ESMount.mountPrefab(player, "wings", "mymod:wings", false, false, false, false);
```

Make one in code. It opens in the editor like any other:

```java
var root = new ESObject("beast");
var beast = PrefabBuilder.instantiate(root, MESH, SKELETON);   // from an imported model

beast.getComponent(AnimationComponent.class).playAnimation(LOOK_AROUND);

var heart = new LightComponent();
heart.color = 0xFF35E0E6;
beast.findByName("Heart").addComponent(heart);

PrefabLoader.write(ResourceLocation.parse("mymod:beast"), root);
```

Turn a method into a script node. Its parameters become the pins, and its Javadoc the tooltip:

```java
public final class Quakes {

    /**
     * Throws everything near into the air.
     *
     * @param body  who strikes the ground
     * @param reach how far it is felt, in blocks
     * @param power how hard it throws
     */
    @ScriptCallable
    public static void slam(@ScriptPin(defaultToSelf = true) Entity body, int reach, float power) {
        for (Entity near : body.level().getEntities(body, body.getBoundingBox().inflate(reach))) {
            near.push(0, power, 0);
        }
    }
}
```

## Building from Source

JDK 21.

```
./gradlew build                 # the mod jar and its -all jar, in build/libs
./gradlew publishToMavenLocal   # the mod and the annotation processor
```

## Links

- [Documentation](https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/)
- [EntityStudioExamples](https://github.com/Low-Drag-MC/EntityStudioExamples)
- [CurseForge project](https://www.curseforge.com/minecraft/mc-mods/entitystudio)
- [Discord community](https://discord.com/invite/sDdf2yD9bh)
- QQ group: `589640834`
- Made with [LDLib2](https://github.com/Low-Drag-MC/LDLib2), [KilaGraph](https://github.com/Low-Drag-MC/KilaGraph), [Photon](https://github.com/Low-Drag-MC/Photon) and [MineBox3D](https://github.com/Low-Drag-MC/MineBox3D)

## License

- EntityStudio is licensed under the [GNU LGPL v3.0](LICENSE).
- It needs [Photon](https://github.com/Low-Drag-MC/Photon), which is licensed under the LGPL v3.0 too, from version 3 on. See [NOTICE](NOTICE).
- The built-in player model and its animations are under the MIT license: see [assets/es/player/LICENSE](src/main/resources/assets/es/player/LICENSE).
