## v21.0.0.5.alpha
* Added shader graph materials lit by the shader pack: a lit graph takes the sun, shadows and block light of the pack in use, see-through surfaces included, instead of being lit apart from it, and unlit graphs and emission show their own colours under every pack
* Added refraction for shader graph materials, with and without a shader pack
* Added Static Batching on Mesh Renderers, for parts that stay where they are within their prefab: thousands of them are drawn merged in a few draws. A switch in the client settings turns it off
* Added Combine Meshes to model imports, merging a model's many small parts into fewer meshes, whole or by group, and a text or regular expression filter over the import's rows
* Added buildable colliders: with Buildable ticked, blocks can be placed against a collider's faces, and torches, signs, ladders, rails, carpets, vines and fluids hold on them. Collider roofs also keep off the weather, and colliders give cover from vanilla explosions
* Added colliders that block visibility to vanilla's line of sight, so mobs do not see through them
* Added the Lock On component, a target lock for players: the view keeps the body framed, the player faces it, a marker sits on it or points to it from the edge of the screen, and a flick of the mouse switches bodies
* Added the Damage Numbers component, showing damage, heals, critical hits, blocks and immunity where hits land
* Added health, hunger, mana, stamina and poise bars made of LDLib2 UI elements, for HUDs and over bodies with the World Bars component. Client settings say when bars show over bodies, and can turn them on for every living body
* Added the Hit Reaction component: flinches by the side a hit comes from, and montages for being staggered, knocked down or held in another state. The built-in player has one filled in, and a weapon can replace any of them
* Added poise effects, bodies immune to crowd control, `es:disarm`, `es:wither`, `es:in_combat` with the `state.in_combat` tag, and `effect.critical` with a formula node that marks a hit with it
* Added prefabs mounted by default on an entity type, with the `es:default_mounts` data map
* Added the `es:attack_items` and `es:guard_items` item tags, vanilla melee as an attribute (`es:vanilla_melee`), and a mob's own blows counting as hits for abilities, effects and cues
* Added built-in looks for burning, poisoned, stunned, healed, rooted, silenced, disarmed, cleansed and guard-broken bodies
* Added effect shapes that follow a body: given off by its surface, going round it, or chaining it to the ground, and afterimages that copy its pose
* Added to gameplay cues where on the body their effect plays, whether it shows in first person, tag requirements for each row, and playing at the point an attack hit. Cues and tags now also reach clients for bodies with no Ability System
* Added lifecycle events in Java and script graphs for entities, mounts, prefabs and components, and events for riding, movers, physics bodies and sequences
* Added double precision positions (`Vector3d` values and pins) for places far from the world origin
* Added sequence tracks for material parameters and custom primitive data, and a colour picker for their keys
* Added the Inertialization and Dead Blending nodes, fades for animation layers and more options for layered blends
* Added root motion for bodies with no mover, along a player's view for dodges, and kept on imported clips when the model is imported again
* Added blends between cameras on a body and while starting to steer a vehicle, and cameras stopping at model colliders
* Added the Player Facing component: a player's body faces vanilla's way, toward its walk or toward the camera, and turns as fast as set
* Added clients running the physics movers of other players' vehicles, so that they move without lag
* Added ridden bodies staying in the world when their player leaves
* Added Light Sampling to Mesh Renderers, lighting large meshes at each vertex instead of at one place
* Added drawing see-through meshes from far to near, and Back Then Front for two-sided see-through materials
* Added turning off the hotbar's mouse wheel to input contexts, and move windows to montages, during which a body cannot walk, jump or crouch
* Added setting an actor's rotation, following the view as a switch, and aiming at the ground under a body
* Added preloading for sequences, Java abilities and cues, and what slow frames were spent on to `/es spikes`
* Changed ability tag and event listeners to return a `Subscription`, closed to stop listening
* Changed the built-in bar UIs to the two default ones
* Requires LDLib2 2.2.53 and Photon 2.2.15 or newer; bundles KilaGraph 21.1.0.21.a and MineBox3D 21.1.0.7
* Improved the editor with scenes of thousands of parts: importing, listing, gizmo drags and the resource panel no longer stall
* Improved the curve editor: showing one curve alone fits the range to it, and Alt and the wheel zoom about the cursor (thanks @Cupelt)
* Improved path finding over model floors, and stutters from checking prefab files and scanning the disk for assets
* Fixed a crash and a frozen simulation with C2ME, model floors missed by mobs' paths with Lithium, and bodies lost or hidden with EntityCulling
* Fixed placed prefabs turning round by half a turn, front vectors pointing backwards, and control and base rotations not matching an object's
* Fixed rotations losing their heading when looking straight up or down
* Fixed anim dynamics chains drifting far from the world origin
* Fixed health and hunger set by scripts being undone by the next tick, and a body dying twice within one hit
* Fixed montages on watching clients missing their first notifies or firing all they had passed, montage pauses not reaching them, and notifies of clips played by an overlay layer
* Fixed effects and cues left running after their body went, cues playing for damage that was refused, and effects brought by a blow being lost on bodies with no Ability System
* Fixed sequences jumping ahead and back after a long frame, playing before their scene came in, and never catching up on slow clients
* Fixed a player's own moves being lost while a sequence has the view, and names showing over bodies in a cutscene
* Fixed calls and state lost while a body is loading, comes in during a long frame, or a weapon is put on or taken off
* Fixed bodies turned with gravity falling through prefabs or being teleported into the ground, and crates pushed on walls creeping
* Fixed glow maps painting black, imported meshes' textures warping and additive materials adding the fog's colour under some shader packs
* Fixed normals under a non-uniform scale and tangents of mirrored poses
* Fixed blend materials with cut-out textures showing their inside
* Fixed importing glTF files with sparse shape keys
* Fixed mobs turning in place on colliders, and two-sided meshes and moving surfaces in navigation
* Fixed effects and lights still showing under a hidden object
* Fixed a blank world after a far teleport, and the old world being kept after a server reconfigures the client
* Fixed saving assets failing while the file is briefly being read, and every prefab entity being called Prefab Body
