# Box3D / jBox3D spike (2026-09-08)

Answers the four questions doc 28 §6 had to settle before depending on jBox3D: does the binding
expose the stateless collision API, does it load, what does one query cost, and is it correct.

Not part of any build. Run by hand from a scratch directory.

## Getting the jars

Group `com.github.xpenatan.jBox3D` has **no Maven Central release** — only a rolling snapshot whose
version string is literally `-SNAPSHOT`. Resolve the timestamped build from the metadata first:

```
S=https://central.sonatype.com/repository/maven-snapshots/com/github/xpenatan/jBox3D
curl -s "$S/core/-SNAPSHOT/maven-metadata.xml"          # -> core--<stamp>-<n>.jar
curl -s "$S/shared-jni/-SNAPSHOT/maven-metadata.xml"    # -> shared-jni--<stamp>-<n>.jar
curl -s "$S/desktop-jni/-SNAPSHOT/maven-metadata.xml"   # -> desktop-jni--<stamp>-<n>.jar  (the natives)
```

Plus, from Maven Central (released, 1.2.8):

```
com/github/xpenatan/jParser/{loader-core,api-core,runtime-core}/1.2.8
com/github/xpenatan/jParser/runtime-desktop-jni_windows_x64/1.2.8   # runtime64.dll, per platform
```

⚠️ **`core` is a stub** — every method body is `return null`. The real implementation is in
`shared-jni`, which must come **first** on the classpath. Get this wrong and every query silently
returns null instead of failing.

## Running

```
javac -cp "shared-jni.jar;core.jar;loader-core.jar;api-core.jar;runtime-core.jar" -d . Bench.java
java  -cp ".;shared-jni.jar;core.jar;desktop-jni.jar;loader-core.jar;api-core.jar;runtime-core.jar;runtime-win.jar" Bench
```

| file | what it measures |
|---|---|
| `Bench.java` | native vs plain-Java ray-capsule: agreement, ns/op, bytes allocated per query |
| `Bench2.java` | the JNI boundary alone (`B3.MinFloat` vs `Math.min`) and a heavier op (`CollideCapsules`) |
| `Bench3.java` | whether a query loop grows native memory (inconclusive: `B3.GetByteCount()` reports 0) |
| `Worlds.java` | `B3.GetMaxWorldCount()` — decides whether a physics-bone chain can own a world (returned 0, unresolved) |
| `Sensors.java` | sensor events (doc 41, 2026-09-22): when a pair is reported, both directions, begin/end, no repeats |
| `SensorFilter.java` | whether sensor events respect category/mask both ways (they do) |
| `SensorStepCost.java` | one `Step` with N reporting volumes, laid out as a crowd of 12-part bodies |
| `SensorDestroy.java` | whether destroying either body of a pair ends it (both directions; the shape id may already be invalid) |
| `MixedCost.java` | the cost model doc 41 §13 rests on: hurt boxes moved every tick, blades, triggers, queries — `SetTransform` dominates |

## Results on this machine (Windows x64, JBR 21.0.7)

```
native load: ok=true  23.9 ms          box3d version 0.2.0, single precision
agreement on 1000 rays: agree=1000 disagree=0
native RayCastCapsule + GetHit + GetFraction :   50.4 ns/op   (0 bytes allocated)
plain java ray-capsule                       :    6.0 ns/op
ratio                                        :    8.36x
native trivial call (B3.MinFloat)            :    6.3 ns/op
java   trivial call (Math.min)               :    1.2 ns/op
=> JNI boundary                              :    5.1 ns/op
native CollideCapsules (manifold)            :  144.3 ns/op
max worlds / live worlds                     :  0 / 0   (stub or uninitialised)
```

Natives shipped in `desktop-jni`: `box3d64.dll`, `libbox3d64.so`, `libbox3d64.dylib`,
`libbox3darm64.dylib` — **no linux-arm64**. Total added weight ≈ 3.7 MB.

Conclusions and what they imply are in `docs/design/28-body-and-collision.md` §6.
