# Tremor 2.6.0

The ninth creature now truly tears a node apart, a nest's heart has to be torn out by hand and lets you hear the world as the creature does, and the huge one has a maw. For NeoForge 1.21.1 and Forge 1.20.1. Update the server and the players together. Worlds and settings from 2.5 carry over. NeoForge never got 2.5.0, so there this update brings everything from it as well: its list is with the 2.5.0 file for Forge. Worlds from 2.0.0 open too.

## The node's burst

- A node holds eight creatures, and the ninth tears it apart. It draws in its oil, falls silent and beats nine times. With each beat a wave runs out from it through the ground and the sky darkens, until it is night in the middle of the day.
- On the ninth beat the ground parts in a rift: up to 150 blocks long, almost twice as wide as before. It opens across your view.
- Under the open sky the whole sky lights up after that, and out of its very middle something comes down to you that is better not seen. It only looks at you from close by and goes back.
- Then all nine come out, angry.
- A burst that has begun cannot be stopped: such a node cannot be dug out, and one blown up tears at once.

## Nests

- A main nest no longer dies from one blow. Wait for it to breathe out, aim at the heart deep in the bud and hold the attack or the use key: your hand goes in, takes hold of the heart and tears it out. If you hold something, the other hand goes.
- Too late for the in-breath, and the petals close on your arm. Strike them till they let go, or in three seconds the nest takes you by the legs. Another player can free you too.
- Tear a heart out, and for 10 seconds you hear the world as the creature does. It is dark, and you see only what a sound has reached: your own pulse, steps, blows. Whoever makes a noise shows red through walls, and the lair's heart beats far off and shows you which way to go.
- A nest's first heart stays with you: your hand takes it away whole. The heart of a nest that has grown back crumbles in your hand, so one lair gives four at most.
- A nest can now be struck in third person (F5) as well.

## An echo in your helmet

- Lay eight nests' hearts around any helmet on a crafting table and their flesh grows into it. Its enchantments, its trim, its name and its wear stay.
- Press X, and for 7 seconds you hear the world as the creature does, wherever you are. Press it again and the helmet clicks: you see far around, but the creature hears the click too. You can change the key in the controls.
- Any helmet can be made resonant now, not just an iron one: lay it on a crafting table with two shards and two amethyst shards. Its enchantments, its trim, its name and its wear stay, and nests' hearts can go into it as well. The resonant helmets you already have work as before.

## The maw

- The police bring you to the huge one, and it no longer rolls over you as a hill. It dives, the ground around you swells and tears into slabs, and from under them its maw comes out and closes over your head.
- A huge one that reaches you by itself eats the same way, if `awakening.onCatch` is set to `SWALLOW` or `KILL`.

## Hills

- A hill is made of what lies in the ground: grass on top, dirt under it, stone below. A crafting table in a field the creature crawls under stays one crafting table, not a pillar of them.
- On steps and walls it is the block itself that moves, not a copy crawling out of a still one.
- The ground a tremor raises is lit and shaded like the ground around it, by torches and lava in caves and with shader packs too: no more flat bright blocks, squares of light or steps of shadow on a tall hill.

## The creature grows

- With time it sometimes comes already big: 10 % of the time from level 1, 20 % from level 2, 30 % from level 3, 40 % from level 4.

## The lair

- One lair gives one node. Carry the node away and the lair closes for good. Only one whose node went back into the ground comes alive again after 10 days.

## The hollow

- Sometimes it is a copy of another place it ate you at before: an old mine, a field, your own house.
- Sometimes you hear your own steps behind you. Stop, and it takes one more step than you did.
- With BSL and Photon it is as dark as without a shader pack again.

## The wasteland, the Depth and the Ebb

- The wasteland's wave is seen from afar even at a short render distance, so you know what to run from.
- The Depth's creature shows itself 20 seconds sooner: it swims out of the dark at about 18 seconds instead of 38.
- However fast you swim, it stays about a breath's swim from you. A good swimmer still gets away.
- It aims its maw at you and turns slowly and heavily. Small moves no longer jerk it about, and it no longer breaks air pockets with its flank.
- With a shader pack it casts a shadow from the sun (Complementary and BSL; Photon on its high and ultra settings). Not on the mod's LOW quality.
- After the tunnels, the blocks closing the way no longer close on a player who jumps into them.
- Coming home from the Ebb never puts you inside blocks any more: you rise out of the oil at your spot or stand on the nearest free ground, and so do the dogs you lead out.

## For servers and modpacks

- New setting `awakening.onCatch`: a caught player can be swallowed at once with no Awakening (`SWALLOW`), or killed with no hollow at all (`KILL`). The default is unchanged. With `KILL`, `awakening.killThings` says where their things go: into the creature's belly (default), on the ground where they died, or gone.
- Two new lists in the `belly` section make the Ebb give exact items. `firstGifts` is given to each player once, the first time they reach the Ebb; `gifts` every time. An entry is an item id with an optional count, e.g. `minecraft:diamond*3`. The items lie on the shore in a cache of their own, and whatever is not taken waits for the player. Random loot stays in the old caches' loot table.

## Fixes

- Punchy and Punchy Moves no longer pose a player a nest's tentacle has caught, and their arms no longer cover half the view.
- When a nest's tentacle grabs your legs, your own shoulder no longer covers the side of the view. In armour it was a whole pauldron.
- With Photon and BSL the oil's wet ring round a lair darkens the ground as without a pack (under Photon it lit up pale yellow, under BSL it went black).
- A block a lair mends comes back with its oil, not as bare stone in the black floor.
- After leaving the Depth the game no longer keeps all of it in memory.
- On NeoForge the resonant helmet can be enchanted like any other helmet.
- A new advancement, Pruning, for your first Lair Vine.
- Resource packs that animate the player through Entity Model Features (Fresh Moves, Fresh Animations) no longer undo the pose of a player a nest's tentacles have caught.
