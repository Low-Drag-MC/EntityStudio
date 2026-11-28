# EntityStudio

An in-game editor for custom Minecraft entities: models, animation, movement, abilities and AI.
NeoForge 1.21.1.

[Documentation](https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/) ·
[Installation](https://low-drag-mc.github.io/LowDragMC-Doc/en/entitystudio/getting-started/installation.html) ·
[Discord](https://discord.com/invite/sDdf2yD9bh)

## Installation

| | |
| --- | --- |
| Minecraft | 1.21.1 |
| Loader | NeoForge 21.1.217 or newer |
| EntityStudio | `entitystudio-1.21.1-<version>-all.jar`. KilaGraph and MineBox3D are inside it. |
| LDLib2 | Install it too: [CurseForge](https://www.curseforge.com/minecraft/mc-mods/ldlib) · [Modrinth](https://modrinth.com/mod/ldlib) |
| Photon | Install it too: [CurseForge](https://www.curseforge.com/minecraft/mc-mods/photon) · [Modrinth](https://modrinth.com/mod/photon-editor) |

Put all three in the `mods` folder, on the client and on the server. In a single-player world, `/es editor` opens
the editor.

## For Mod Developers

```gradle
repositories {
    maven { url = "https://maven.firstdark.dev/snapshots" }   // EntityStudio, LDLib2, KilaGraph, Photon, MineBox3D
    mavenCentral()                                              // jglTF, Jackson
}

dependencies {
    implementation "com.lowdragmc.entitystudio:entitystudio-${minecraft_version}:${entitystudio_version}"
    // only to expose your own classes to scripts (@ScriptCallable, @ScriptProperty, @ScriptStruct)
    annotationProcessor "com.lowdragmc.entitystudio:entitystudio-script-processor:${entitystudio_version}"
}
```

```toml
[[dependencies.${mod_id}]]
    modId = "es"
    type = "required"
    versionRange = "[21.0.0.1,)"
    ordering = "AFTER"
    side = "BOTH"
```

LDLib2, KilaGraph and Photon come along as compile dependencies. Players of your mod install EntityStudio, LDLib2
and Photon.

## Building from Source

JDK 21.

```
./gradlew build                 # the mod jar and its -all jar, in build/libs
./gradlew publishToMavenLocal   # the mod and the annotation processor
```

## License

- EntityStudio is licensed under the [GNU LGPL v3.0](LICENSE).
- It requires [Photon 2](https://github.com/Low-Drag-MC/Photon), which is licensed separately
  ([CC BY-NC-SA 4.0 with additional terms](https://github.com/Low-Drag-MC/Photon/blob/1.21/LICENSE)). Anyone who uses,
  distributes or builds on EntityStudio must also comply with Photon 2's license, including its non-commercial terms;
  see [NOTICE](NOTICE).
- The built-in player model and animations are licensed under MIT: see
  [assets/es/player/LICENSE](src/main/resources/assets/es/player/LICENSE).
