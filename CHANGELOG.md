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
