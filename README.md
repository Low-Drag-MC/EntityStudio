# EntityStudio

An in-game studio for Minecraft entities on NeoForge 1.21.1: prefabs, skeletal animation and animation
blueprints, montages, movement, collision, abilities and node-graph scripts, all authored in editors inside the
game.

## Java Integration

EntityStudio is published to the FirstDark Maven snapshots repository (from its first release on). It is built on
LDLib2, KilaGraph and Photon, which come with it as dependencies; the repositories below are the ones its
dependencies live in.

```gradle
repositories {
    maven { url = "https://maven.firstdark.dev/snapshots" }   // EntityStudio, LDLib2, KilaGraph, Photon
    mavenCentral()                                              // jglTF, Jackson, jParser
    maven {                                                     // jBox3D, the collision library
        url = "https://central.sonatype.com/repository/maven-snapshots"
        content { includeGroup "com.github.xpenatan.jBox3D" }
    }
}

dependencies {
    implementation "com.lowdragmc.entitystudio:entitystudio-${minecraft_version}:${entitystudio_version}"
}
```

```properties
minecraft_version=1.21.1
entitystudio_version=21.0.0.1
```

Declare the dependency in your `neoforge.mods.toml`:

```toml
[[dependencies.${mod_id}]]
    modId = "entitystudio"
    type = "required"
    versionRange = "[21.0.0.1,)"
    ordering = "AFTER"
    side = "BOTH"
```

Players install the one EntityStudio jar (`entitystudio-1.21.1-<version>-all.jar`): LDLib2, KilaGraph and
Photon are inside it.

### Exposing your own classes to scripts

Scripts call Java directly: a method marked `@ScriptCallable` becomes a node, a field marked `@ScriptProperty`
gets Get and Set nodes, a record marked `@ScriptStruct` gets Break and Make nodes — Unreal's `UFUNCTION`,
`UPROPERTY` and `USTRUCT`. The javadoc is what the node says about itself.

The nodes are written at compile time by EntityStudio's annotation processor, so a mod that marks its own
classes adds it, at the same version as the mod:

```gradle
dependencies {
    implementation "com.lowdragmc.entitystudio:entitystudio-${minecraft_version}:${entitystudio_version}"
    annotationProcessor "com.lowdragmc.entitystudio:entitystudio-script-processor:${entitystudio_version}"
}
```

```java
@ScriptClass(category = "mymod")
public class LanternComponent extends ESComponent {

    public static final String TYPE = "mymod_lantern";

    @Override
    public String type() {
        return TYPE;
    }

    /** How bright it burns, 0 to 1. */
    @ScriptProperty
    public float brightness;

    /**
     * Lights the lantern for a while.
     *
     * @param seconds how long it stays lit
     */
    @ScriptCallable
    public void light(float seconds) {
        // ...
    }
}
```

A component is registered once, in common setup, to be added to a prefab:
`ESComponents.register(LanternComponent.TYPE, LanternComponent::new)`. Its script members need nothing more: for
each marked class the processor writes a `<Class>_ScriptMembers` table beside it, and EntityStudio finds the
tables through NeoForge's mod scan. What a script cannot use (a private member, an
array, a checked exception, a parameter named like one of the node's own pins, …) is a compile error saying what
to do instead. Without the processor the annotations still compile, but the members do not appear in scripts,
and the log names each annotated class that has no table. Members of a local or anonymous class are never seen —
javac hands a processor none — so mark a named class. If a `getter`/`setter` you name is written by Lombok, list
Lombok's `annotationProcessor` first: processors run in the order they are declared.

The annotations — `ScriptCallable`, `ScriptProperty`, `ScriptStruct`, `ScriptPin` and `ScriptClass` in
`com.lowdragmc.entitystudio.core.script` — document every option.

#### Translating your members

The javadoc is the English a node shows, and every piece of it has a lang key a language file can translate —
Unreal's display names and tooltips work the same way. With the class above in a package `com.example.lantern`, in
your mod's `assets/<modid>/lang/zh_cn.json`:

```json
{
  "es.member.com.example.lantern.LanternComponent.light": "点亮",
  "es.member.com.example.lantern.LanternComponent.light.desc": "让灯笼亮一段时间。",
  "es.member.com.example.lantern.LanternComponent.light.in.seconds": "亮多久",
  "es.member.com.example.lantern.LanternComponent.brightness": "亮度",
  "es.pin.seconds": "秒数"
}
```

`es.member.<class>.<name>` is a member's name, `.desc` its whole javadoc (the hover is its first sentence),
`.in.<parameter>` / `.out.returnValue` a pin's line, `.keywords` more words to search by, and `es.pin.<parameter>`
a parameter's label, shared by every member with a parameter of that name. The processor lists every key your
classes have, with its English, in `META-INF/es-script-members/<class>.lang.json` in your build output — that is the
list to translate from. A key a language file does not have shows the javadoc's English.

## Building from Source

JDK 21. The versions of LDLib2, KilaGraph and Photon are pinned in `gradle.properties`.

```
./gradlew build                 # the mod jar and its -all jar, in build/libs
./gradlew publishToMavenLocal   # the mod and the annotation processor, for a local mod to depend on
```

## License

LGPL v3.0.
