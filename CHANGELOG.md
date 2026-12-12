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
