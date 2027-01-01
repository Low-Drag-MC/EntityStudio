# ChangeLogs
## v21.0.0.6.beta
* Added Visible Distance to the objects of a prefab: on the root it says how far away the whole prefab is seen, in place of Minecraft's own distance, past the render distance and where its chunk is not loaded too; on an object it hides that part sooner than the rest. Max Distance in the server settings limits it
* Added support for Distant Horizons: prefabs seen from afar stand in its terrain, with and without a shader pack
* Added Generate LODs to model imports: meshes get up to three coarser versions of themselves, drawn where they are small on the screen, and meshes a file names `_LOD1`, `_LOD2` and so on are used as such. The mesh viewer shows each level
* Added editing Photon effects without leaving the editor: double-click an effect in the assets or open it from where it is picked, and drop one on the hierarchy for an object that plays it
* Added the Blob Shadow component: how wide and how dark the round shadow under a prefab's entity is
* Added Forced Death to effects on a body (cues, notifies, FX Player, scripts): whether they are gone at once with the body or come to their own end
* Added Light Sampling to the Block Renderer
* Added Takes Driver's Input to the Ability System: the keys of whoever steers a body start its abilities too, off by default
* Added Always Update Source Pose to the Slot node, for a state machine that goes on under a montage
* Added the Hull Normal node to material graphs, for outlines and shells without gaps at hard edges
* Added wind sources written in Java (`WindSource`), `EffectTarget.body()` for effect rules, and `Rideable.ridersSit` for bodies whose riders stand
* Changed effects whose body goes: they come to their own end now instead of being cut off, unless Forced Death is on
* Changed `WindSources.sources()` to list `WindSource`s instead of components
* Requires LDLib2 2.2.54 and Photon 3.0.0 or newer; bundles KilaGraph 21.1.0.22 and MineBox3D 21.1.0.8. LDLib2 2.2.54.a is recommended: 2.2.54 can close a graph with unsaved changes without asking
* Improved the search of long paths with filters that change no costs
* Improved prefabs and scenes in the assets with icons of their own
* Fixed a montage's branching point window beginning and ending twice when the playhead stands on its start or its end, which struck twice
* Fixed characters playing the old clip after it is saved again, and animations ending or starting over as their prefab is saved
* Fixed effects flickering, and bodies facing wrong or losing their pose, while a sequence's playhead is dragged or the sequence is changed
* Fixed bodies let go by their sequence, pitched wrong or gone for a frame as their prefab is saved
* Fixed an animation of a sequence played twice or a second late on the player it is for
* Fixed a sequence's timeline jumping to its end when it is zoomed out there
* Fixed an older value being put back on a prefab that was saved over
* Fixed a crash with very many skinned bodies under a shader pack
* Fixed block and item textures showing their whole atlas, and glow maps of an atlas painting black, under some shader packs
* Fixed blocks and items scaled up being lit too dark, and parts flattened by their bone being lit wrong
* Fixed outlines falling apart on models with hard edges
* Fixed JPEG textures of imported models not loading
* Fixed retargeting onto an armature with a scale of its own, such as one exported in centimetres
* Fixed mobs drawn in a slim player's skin having wide arms
* Fixed vector variables of animation blueprints set from outside keeping only their x
* Fixed a player walking on a wall being animated as if standing
* Fixed a mover switched off and on again jerking its body by what it had done or been pushed by before
* Fixed flying and swimming mobs driven by a mover moving twice
* Fixed prefabs on boats, minecarts, items, arrows and the Ender Dragon never being drawn, and facing backwards on minecarts
* Fixed mobs showing for a few frames before the prefab that replaces them, and mobs in a spawner's cage being gone when they wear a skin
* Fixed abilities and attribute sets given by a prefab whose Ability System gives way to another's being lost
* Fixed rigid bodies of several colliders being made again as they turn
* Fixed a wind source with an invalid number stilling the wind of the whole level
* Fixed a crash on a number set on an effect's function slot
* Fixed a message at every prefab opened when the scene last simulated on is gone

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

## v21.0.0.4.alpha
* Added convex hull and mesh colliders: a hull wraps its own points or a named mesh and can be part of a rigid body or a query, while a mesh collider is only there to be hit, like a concave mesh collider. A new Solid collider preset makes walls, floors and rocks
* Added a Tools menu to the editor's top bar, with tools registered from Java by `EditorTools.register`, and a Collider Generator tool that gives each mesh of the selected objects, or of the whole prefab, its own collider: the cheapest sphere, capsule, box or convex hull that follows it closely enough, or the mesh itself, picked from a list and optionally made a rigid body
* Added multi-select to the prefab editor: Ctrl and Shift in the Hierarchy and Ctrl+click in the viewport select several objects, which Delete, Duplicate, Copy, Paste and the transform gizmo act on together, the gizmo turning and scaling them about the last one selected, which the Inspector shows
* Added a right-click menu to the prefab viewport, with the Hierarchy's actions, Hide in Editor, Frame Selected, Frame All and Reset Camera, and clicking the middle of the axis triad while looking along an axis turns to the opposite view
* Added excluding with a leading `-` to the Hierarchy and runtime panel searches, and Ctrl+A to the Hierarchy, selecting every row shown
* Added dragging a mesh into the Hierarchy, making an object with a Mesh Renderer and the mesh's imported materials
* Added Custom Primitive Data: numbers each renderer gives the material parameters that read them, so renderers sharing a material can look different and still be drawn together. Shader graph variables and plain GLSL shaders (`MaterialParam#withCustomPrimitiveData`) can read them, renderers set their defaults in the Inspector, and scripts change them at runtime
* Added mod asset folders: mods and resource packs can ship EntityStudio assets, looked up in the game folder first, then resource packs, then mod jars
* Added riding prefab bodies: the player vanilla names as a body's controlling passenger steers its mover, a component implementing `Rideable` answers vanilla's riding questions (seats, who steers, where riders get off), the built-in player has a Ride animation layer, and script nodes tell who rides what
* Added movers moving by their prefab's root rigid body, so a vehicle's body can be made of its prefab's colliders, and extension points for movers written in Java
* Added the Audio component, a sound that plays where its object is and follows changes to its fields from scripts, animations and sequences while it plays
* Added the built-in player's other hand on the bow string or the crossbow stock, following the view's pitch, and its hands on fishing rods and potions
* Added a config screen to EntityStudio's entry in the mod list
* Requires LDLib2 2.2.50 and Photon 2.2.12 or newer; bundles KilaGraph 21.1.0.19 and MineBox3D 21.1.0.5
* Improved drawing many prefabs, editor viewports included: one instance upload a frame, sorted draws, draws shared across meshes and posing in one dispatch under shader packs, flat draw lists for trees that are not moving, and material and static bounds caches, each switchable in the client config
* Improved culling: placed prefabs, editor viewports and shadow passes skip what is out of view, and placed prefabs now cast shadows
* Improved memory use: idle render pools and per-frame buffers shrink, and draw lists and meshes no longer used are freed
* Improved big prefabs with many colliders: solid colliders that are not moving are no longer walked and placed again every tick
* Improved the editor's frame rate with big hierarchies, and resizing the resource panel
* Fixed undo history in the prefab editor: component switches are recorded, edits that change nothing are not, undoing a reparent or a cancelled gizmo drag puts objects back exactly, undo finds components replaced since, the Inspector shows what undo brought back, and 100 steps are kept instead of 20
* Fixed mesh thumbnails blanking editor panels
* Fixed editor text vanishing under shader packs, `es:lit` emission not glowing under them, shadows on large faces under them, and two-sided faces lit wrong from behind
* Fixed see-through materials still writing depth, and see-through World UIs hidden by bodies drawn after them
* Fixed glTF imports taking linear colours as shown and metalness as 0, and colour-only materials importing as the missing texture
* Fixed ragdolls falling through solid colliders that are not moving, and parts joined to a rigid body falling on clients before the body arrived
* Fixed a mover loaded from a save starting again from rest, and movement mode pickers offering other movers' modes
* Fixed a single-player world's server reading the player's keys, moving bodies nobody controlled with the player's input
* Fixed players getting off a ride landing as if from a fall, swinging round, and waiting a second before stepping round
* Fixed montage root motion carrying the mesh off its body for riders and bodies with no mover; such montages now play in place
* Fixed Play on a scene turning Edit Mode off
* Fixed the built-in player's walk, and its upper and lower body blending at the waist
## v21.0.0.3.alpha
* Added composable player extensions: prefabs worn beside the `es:player` body add their own input, abilities, animation layers and montages without replacing it. The Anim Layer Overlay component links a blueprint's layers into the body's, with Animation Layer Interface assets and a Get Main Variable node, the Ability Grant component gives attribute sets, ability sets and abilities while the prefab is worn, and `es:player` now offers 13 animation layers and 3 montage slots to fill
* Added attaching an object to another mount's object, such as a weapon to a hand bone, from the Inspector's Attach To row, or with `ESObject#attachTo` and `detach` and their nodes so it can switch at runtime, for example from a montage notify
* Added the Follow Pose component, which poses a rig like the rig it hangs from and moves bones only it has by the leader's playing montage, the Copy Pose From Mesh node, and Montage Sync Follow and Stop Following
* Added hiding bones and material sections on Skinned Mesh Renderers (`hideBoneByName`, `unHideBoneByName`, `isBoneHiddenByName`, `showMaterialSection`, `showAllMaterialSections` and their nodes)
* Added prefab Pre-mounts, the prefabs a prefab is worn with: they are mounted with it when it is simulated or played, and shown with it in animation editor previews
* Added a Replicates switch to components and objects, sending the server's changes to every client: whether a component is enabled, what a renderer shows and which blueprint an overlay adds, and an object's enabled state, visibility and local transform
* Added the Suppresses Host AI mount flag, which turns off a vanilla mob's own AI while the mount is worn
* Added shader graphs as shaders: a material picks a graph as its shader and edits the graph's exposed values as its parameters, scripts set them like any other, and `ShaderGraphs.register` adds a graph built in Java
* Added shader graphs reading the scene's colour and depth in any blend mode, editor viewports included, and drawing under Iris shader packs, where the Cast Shadow switch and `es:unlit` now work too
* Added built-in shader graphs, a 3D material preview, a texture picker in the material editor, and materials on World UI panels
* Added LabPBR 1.3 support under Iris shader packs, packing imported PBR textures into LabPBR normal and specular maps
* Added material values and script-moved objects drawn smoothly between the ticks they are set in, a Smooth Parameters switch on renderers, and a Teleport pin on the transform setters for moves that should jump
* Added the IK Rig and IK Retargeter assets, skeleton remapping between compatible skeletons, and the Retarget Clip node, which plays a clip made for another skeleton
* Added pixel-accurate picking in the prefab viewport: a click selects the object drawn under the cursor in the Hierarchy too, a click on empty space clears the selection, and the selected object is outlined
* Added rename, Delete and editing keys to the prefab Hierarchy
* Added Input Pose to state machines inside animation layers, an Alpha input type and a LOD threshold to Anim Dynamics, and curve options to layered blends
* Added jumping from a Linked Anim Layer node to the overlay running it by double-clicking it in the debugger
* Added a Body pin to Spawn Prefab and the Spawn Actor ability task for living bodies
* Added Tag Query rows to ability requirements and combo ways, per-move costs to combos, and a Poise Break Effect row to the Ability System
* Added names and descriptions to built-in attributes and effects, a registered folder of code-declared tags under Tags, and reordering to attribute sets
* Added a key menu (delete, interpolation, tangents) to curves, and a front view and film bars to the camera preview
* Added the player's skin to editor previews of the built-in player, which is now also the default preview of its physics assets
* Added warnings for asset references that find nothing (shown red, logged once), attributes shadowed by another set, duplicate Slot nodes in a blueprint, two cue assets answering one tag, cue nodes that do nothing on a client, executions and Burst cues that never run, meta modifiers a lasting effect ignores, and combos missing their windows
* Changed the license to LGPL v3, with Photon 2's terms in NOTICE
* Changed model imports to keep a model's own size by default, with fitting to a height left as an option, and to take only the skin's bones as joints, so nodes above the root no longer import as extra joints
* Changed mod updates to leave models already imported as they are instead of importing them again
* Changed simulation to no longer guess a mode, playing a prefab as the player by default; `/es mount` without a mount id mounts on `body`
* Moved the switch allowing Rigid Body anim nodes from Pose Source onto the Animation Blueprint component
* Requires LDLib2 2.2.49 and Photon 2.2.12 or newer; bundles KilaGraph 21.1.0.18
* Improved animation layers to evaluate their input pose only when the layer reaches it
* Improved names, tooltips and descriptions across the GAS, combo, notify, montage and movement editors, the ability debugger to show input tags and replication mode, and `/es attr` and the ability and effect lists to print short asset names
* Fixed armour: `es:armor` and Minecraft's armour are now one number, formulas no longer take it off twice, hits with no damage type or on bodies that are not living no longer skip it, other mods' armour multipliers apply, and every attacker's hits follow the same rules
* Fixed effect damage opening a hurt cooldown that ate the next hits, `damage_taken` 0 surviving the void and `/kill`, and effect kills not crediting the player who caused them
* Fixed super armour letting stuns, knock-ups, shoves, knockback and Punch arrows through
* Fixed poison and burning taking the applier's damage type, waiting a second to bite and pushing their victims, and traps' typeless hits pushing theirs
* Fixed props skipping the team check, On Damage Incoming and their own refusal and after-damage events, their armour past 30, and a negative hit healing its target
* Fixed lasting effects and deaths on bodies without an Ability System, `event.kill` not sent for them, and plain players' lasting effects staying behind through a portal
* Fixed effects skipping end crystals and ender dragon parts, a hit on the dragon counted once per part, and player hits on them skipping vanilla's protections
* Fixed combos never paying their ability's cost and self-committing combo graphs paying twice, hold links going on while ability input is blocked, a queued combo move swallowing its key's release, combo event triggers not following a re-saved graph, and global scale not slowing combo moves
* Fixed abilities an effect grants having no input tags, Target Has modifier rows not following the target's tags, max health ignoring changed sets on a started body, effect clocks drifting, and a period due at expiry racing the expiry
* Fixed new AOE and trace presets finding nothing by default, `tracetag` refusing `es:` ids, Add GameplayCueWithParams dropping the ability level, `VanillaRule.register` missing the `es:vanilla` set, and the built-in stamina and mana costs
* Fixed `es:vanilla_hurt_sound`, a Java `setBase` on an attribute, and server-given attribute sets not reaching clients, and server RPCs dropped on mounts without control
* Fixed montages matched by name instead of asset path, Montage Set Position not announcing a section change, the owner's Set Next Section and Set Play Rate being undone, and additive montage curves added as values instead of deltas
* Fixed additive clips adding root motion as if not additive and lifting root travel out of the pose, root lock ignoring each clip's Enable Root Motion, and Everything moving the owner by clips without root motion
* Fixed a play-once state's exit time closing after one frame and ignoring a backwards play rate
* Fixed layer call site wires landing on the wrong input, linked layers not restarting with their call site, and a layer added in the editor not passing its input pose through
* Fixed retarget bakes turning the first frame and flipping key signs
* Fixed `MovementComponent#setVelocity` not being predicted, players moved by ES movement taking no fall damage, and swimming flipping to falling while bobbing at the surface
* Fixed shoulder cameras aiming from the eyes instead of the crosshair, and fixed-angle cameras aiming at the screen centre
* Fixed `/es spawn` facing away, and `/es param` and `/es flag` targets
* Fixed transform gizmo undo history in the prefab and scene editors, and state machine and blend space edits not being undoable
* Fixed Inspector overlay edits not linking or reaching clients, and the layer overlay list not being reorderable
* Fixed selecting an attached object crashing the editor
* Fixed Ctrl+S saving the prefab instead of the asset editor or document being worked in
* Fixed the clip editor's Make Copy dropping unsaved edits, Create Editable Copy not opening its copy, imported materials and physics assets not being copyable from tabs, and new montages, clips and blend spaces not taking their file's name
* Fixed type checks missing variable types read back from a save, stale diagnostics after leaving a blueprint subgraph, and references to registered stand-ins shown as missing
* Fixed dropdowns not scrolling text that does not fit, frame-all stopping at 0.8 zoom on big state machines, and double-clicking a source model not opening out its assets
