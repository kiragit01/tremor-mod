# Tremor 2.5.1

Fixes and improvements. For NeoForge 1.21.1 and Forge 1.20.1. Update the server and the players together.

- The Depth's creature shows itself 20 seconds sooner. The far call now comes at 7 seconds, the creature swims out of the dark at about 18 seconds instead of 38, and its eye opens at 31. The scene itself is the same.
- With Punchy Moves, a player caught by a main nest's tentacle is no longer posed by its animations: dragged, their arms stay over their head; hung, they hang toward the floor. In first person two huge arms no longer cover half the view.
- With Punchy, while a tentacle holds the player, Punchy's hand with the held item no longer shows in first person. It comes back once the player is let go.
- The Depth's creature no longer falls far behind: however fast you swim, it stays about a breath's swim from you. A good swimmer still gets away.
- The Depth's creature aims its maw at you and keeps you near its middle. Small moves up and down no longer jerk it about; when you swim far off its middle it comes round slowly and heavily. It no longer breaks air pockets with its flank.
- With a shader pack the Depth's creature casts a shadow from the sun, the shape of what you see of it, coming in with it out of the fog (Complementary and BSL; Photon on its high and ultra settings). Not on the mod's LOW quality.
- With Photon and BSL the oil's wet ring round a lair darkens the ground as without a pack (under Photon it lit up pale yellow, under BSL it went black).
- With BSL and Photon the hollow is as dark as without a pack again.
- The wasteland's wave is seen from afar even at a short render distance, so you know what to run from.
- After the tunnels, the blocks closing the way no longer close on a player who jumps into them: no more getting stuck there.
- For modpacks: two new lists in the config's `belly` section make the Ebb give exact items. `firstGifts` is given to each player once, the first time they reach the Ebb; `gifts` every time. An entry is an item id with an optional count, e.g. `minecraft:diamond*3`. The items lie on the shore in a cache of their own, and whatever is not taken waits for the player like their own things. Random loot stays in the old caches' loot table.
- After leaving the Depth the game no longer keeps the whole Depth in memory until you next go in.
- New setting `awakening.onCatch`: a caught player can be swallowed at once with no Awakening (`SWALLOW`), or killed inside the tremor's hill with no hollow at all (`KILL`); either way the tremor's hill runs over them. The default is unchanged. With `KILL`, `awakening.killThings` says where their things go: into the creature's belly (default), on the ground where they died, or gone.
- Coming home from the Ebb after a won trial never puts you inside blocks any more. After the shards' ritual your way home was kept two blocks down in its mud, so on a path, a slab or a step's edge you came back buried, and a block placed on your spot while you were away was where you were put. Now you rise out of the oil at your spot or a block beside it, or else stand on the nearest free ground, and the dogs you lead out come up onto paths and slabs, not into them.
- The ground a tremor raises (its hills, the Awakening's breathing ground, the hollow's floor) is now lit and shaded like the ground around it, by torches and lava in caves and with shader packs too: no more flat, brighter blocks, light in squares or bright edges in tunnels. Blocks raised higher than a block drop the shade they had in the ground, so a tall hill no longer shows steps of shadow.
- A block a world lair mends (the floor under a cave's nest) comes back with its oil: it came back as bare stone in the black floor.
- A new advancement, Pruning, for your first Lair Vine: it is cut with shears from a main nest's strand.
