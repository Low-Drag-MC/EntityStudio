# Built-in player model

`es_player.glb` is the model, skeleton and animations behind the built-in `es:player`: open it in Blender, or start
your own animations from it. The mod does not read this file; it ships what the importer made of it,
`src/main/resources/assets/es/player/es_player.nbt`.

- 25 joints, 17 meshes, 129 clips. One unit is one block; the model faces +Z.
- It carries no textures, so it opens plain. Put any 64×64 Minecraft skin on the materials `skin` and `skin_layer`,
  with nearest-neighbour filtering. The `armor_*`, `player_cape` and `worn_elytra` materials take vanilla's armour,
  cape and elytra textures.
- Wide and slim arms are both in it, in the same place, and so are their sleeves: hide `arms_wide` and
  `layer_sleeve_*_wide`, or `arms_slim` and `layer_sleeve_*_slim`.
- `grip_r` and `grip_l` are where held items go.

MIT License, see [LICENSE](../src/main/resources/assets/es/player/LICENSE). Most clips are retargeted from Quaternius'
Universal Animation Library 1 and 2 (CC0); the rest are keyed by hand.
