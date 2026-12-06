# ChangeLogs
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
