# Tremor: how it all works

English · [Русский](GUIDE.ru.md)

Everything the mod does, in plain words. The numbers here are the defaults: almost all of them can be changed in the config, and the difficulty also multiplies most of them (table at the end).

## Where and when it shows up

It appears by itself near players, 40–80 blocks away, somewhere in view or on your way.

Every 30 seconds there's a roll for each player. The base chance is 4%, and it grows in a cave (x2.5), in the dark (x2), deep underground (x1.5) and at night under the open sky (x2). These multiply, so on the surface in daylight it's about once every 10–15 minutes, and in a dark cave it's a couple of minutes.

It doesn't appear in the first minute after you join or change dimension, or within 32 blocks of the world spawn or of players' beds and respawn anchors.

On Peaceful there are none at all: they don't come by themselves, nothing calls them up, lairs don't wake for a raid, and whatever was around when you switched sinks into the ground. A thrown shard is just an item then. If you want them on Peaceful too, there's `spawn.allowPeaceful`.

In the config you can make it appear only in real caves the sky's light doesn't reach (`spawn.undergroundOnly`), and/or only where it's dark enough for hostile mobs (`spawn.darkOnly`). Both are off by default. And `movement.cavesOnly` makes it never come to the surface at all: it doesn't crawl where the sky's light reaches, appears only in caves and leaves alone anyone standing under the open sky. It only works in dimensions with a sky, the Nether isn't affected.

One creature per part of the world. A new one won't appear within 500 blocks of another, and there are at most 4 in a dimension. If two come closer than 100 blocks, the calmer one turns away, calms down and sinks into the ground. (These settings may change later.)

It lives in the Overworld and the Nether. In the Nether it's angrier: it gets angry 1.5 times faster and crawls 1.25 times faster. Also, in the Overworld, the deeper it is, the angrier and faster it gets.

A creature that appeared by itself also leaves by itself: when no player has been within 96 blocks for 2 minutes, or nothing has happened around it for 10 minutes. It sinks into the ground and disappears, and no new one appears nearby for another 10 minutes. After an Awakening it goes deep, and that part of the world stays quiet for an hour.

## How it hears

It only hears what goes through the ground: steps, jumps, landings, broken and placed blocks, explosions, and anything that falls on the ground, like arrows, snowballs and thrown items. It hears mobs too, but barely gets angry at them (it still reacts); what really makes it angry is players.

- What you walk on matters. Stone carries sound far, sand and gravel less, wool and carpets almost nothing. Leaves rustle under your feet louder than a step on stone.
- Doors, trapdoors and fence gates slam loudly. Placing and breaking blocks is heard well too.
- If you stand on a door, a trapdoor or a fence, your steps go into the block under them.
- Sound from above reaches the ground under you: on a pillar you're heard through the pillar itself, on a bridge or a platform through the air under you, but worse. An explosion in the air is heard too.
- Sprinting is the loudest thing, apart from falls. Riding a horse or a minecart is louder than walking.
- Sneaking and standing still make no sound.
- It never hears further than 96 blocks, and most sounds it hears from much closer.
- The deeper, the worse. Below y=40 it starts to get meaner, and from y=-40 down it hears 1.5 times better, gets angry 1.5 times faster and crawls 1.25 times faster (in the Nether it's like that by default).
- With Simple Voice Chat, talking counts too: your voice goes into the ground under you, and the louder you talk, the further it carries. A whisper is about a third as loud. This can be turned off.
- Boots with Muffled Steps make your steps and landings 5 times quieter.
- An arrow or a thrown item makes noise where it lands, so you can lead the creature away from you.

## Its moods

It has an anger level from 0 to 100. Everything it hears adds to it, and the anger cools down by itself over time, three times faster after 20 seconds of quiet.

- Calm (below 25). It wanders around its area. It reacts only to louder sounds.
- Wary (from 25). At the first sound it freezes and sends waves across the ground: that's it listening, three times better than usual. Then it crawls to where the noise was and listens there again. New sounds on the way turn it toward them. If you freeze, it loses interest after a while.
- Hunting (from 60). Fast, goes for everything it hears. If it comes to where the sound was and finds no one, it searches the area around for a while.
- Peak (100). It goes for sounds even faster and more aggressively, and while it searches, its anger stays at the maximum. If its mound reaches you (its middle within 3 blocks of you, a merged one's a little farther; not much higher or lower than you, and with nothing between you), the Awakening begins. If it reaches no one in 35 seconds, it cools down to hunting. How to shake it off: stop making noise and quietly walk more than 7 blocks away from where it heard you, or freeze and hope it doesn't reach you.

It remembers what angered it the most, and that cools down over time. So a mob walking nearby is less likely to lure it away from a player running and jumping, and an explosion draws it even when it's calm.

It crawls over any surface: floors, walls, cave ceilings. It can go through up to 4 blocks of rock to another surface and jumps across air: 1 block when calm, 2 when wary, 3 when hunting, 5 in a frenzy. It looks like the hill pouring over from one side to the other.

If it runs into you while hunting (or at its peak), it hits: about 2 hearts, and it knocks you back, which makes you make a sound. Animals and monsters it runs into get pulled under the ground and die. To keep it off some mobs, you can list them in the config in `contact.spareMobs`, for example `["minecraft:villager", "minecraft:wolf"]`, or whole groups by tag, for example `"#minecraft:raiders"`. And `contact.spareTamed` protects every tamed pet from any mod. Or turn it off altogether (`contact.devourMobs`).

Items lying on the ground get pulled under too when it crawls over them (when it isn't calm). There's no getting them back. It only leaves alone things the mod itself gave back to a player, after the hollow for example: those never despawn either. This can be turned off in the config (`contact.devourItems`). It doesn't spare what you drop when you die either; if you'd rather it gave you time to come back for your stuff, set `contact.spareDeathDropsSeconds`: for that many seconds after a death it leaves those items alone (0 by default).

## Ambush

When it's wary or hunting and senses a player walking towards it who can't see it, it may lie in wait instead (about a third of the time). It spreads into a wide, low mound under the floor and breathes. It only does this where there are at least four blocks of earth or stone under the floor.

Step on it and the ground turns into quicksand. You have about 2 seconds to get out onto solid ground. After that it holds you tight, and in about 5 seconds it pulls you straight into the hollow.

If you dig up the spot where it lies in wait, it goes into a rage and comes for whoever dug. If you got out of the quicksand in time, it starts hunting. It waits for up to 40 seconds and can lie in wait again after 90.

## Climbing up high

It doesn't crawl on raised ground narrower than 3 blocks (`movement.minGroundWidth`), so it can't get up a pillar or a thin wall. But if you're more than 5 blocks above the ground and it can't crawl to you, it doesn't leave: it guards you from below (for up to 2 minutes).

- If there's a ceiling, it sends a small mound up. It crawls across the ceiling over you, shakes and drops a stalactite. At that moment the creature turns into quicksand for a second, and the hit knocks you into it.
- If there's no ceiling, or three stalactites missed, after 10 seconds it sinks underground and builds a heap up to you out of the ground around: a crooked trunk with holes and growths. Pits stay around where it took the ground. The longer it builds, the faster. Once it's done, it comes up right beside you.
- Build higher and it builds higher. Walk off sideways along a bridge or up a staircase and it follows, growing blocks around your path, even if you break the bridge behind you. However you leave, down or with a jump to another spot too, what it built grows on toward you out of its nearest part, at any angle: while it's after you it never starts a new pillar.
- A frenzied one drops no stalactites and doesn't wait: it builds at once, faster than any and wilder, its blocks catching on corners and climbing on diagonals. If what you stand on is sand or gravel, it may eat it out from under you instead.
- Pillars of doors and trapdoors don't help, and neither does sand (it packs it into sandstone).
- If it knocked you down, it comes down after you.

Stalactites and building can be turned off: `contact.stalactites` and `contact.buildUp`.

## Walling yourself in

A box of blocks doesn't save you, it only buys time. If the creature is hunting you and gets stuck at your wall, after a couple of seconds it starts eating through. Even at the peak of its anger the Awakening doesn't start through a wall: it eats through first. Its hill swells against the wall, and it tears at a few blocks at once around the spot nearest you: they crack as if someone were digging them, give one after another at uneven moments, sag and get dragged down into its hill, crumbling. The hole comes out ragged. Then the next few, until there's nothing between you, and it swells in through the hole. Until then its hill stays on its side of the wall: the floor under you doesn't stir. If it can't find its way to you, it first comes up to the wall. The harder the block, the longer it takes: cobblestone holds it for about 12 seconds a block, obsidian for a minute and a half. While it eats, it doesn't calm down. A frenzied one eats three times faster and wider. If you're up high on sand or gravel, it eats it out from under you and the rest comes down with you; on anything else it builds up to you instead. It doesn't touch what you can't break yourself (bedrock, barriers, portal frames). Whatever was in a chest or barrel it eats is swallowed along with it.

## Climbing a tree

It doesn't crawl on leaves, but it doesn't bump into them either: it goes along the ground under the crown. If you're up a tree and it can't get to you, after 3 seconds it starts "shaking the trunk". The crown around you (about 6 blocks) falls from the edges in to the trunk in about 4 seconds. Still on leaves — it shakes again.

If the Awakening catches you on leaves, a ragged funnel crumbles away under you within a second, you fall to the ground, and the hill rises there instead.

A hut or a floor of your own leaves won't save you either: the same funnel opens under you, up to 12 layers deep.

In all this it never touches the world border or blocks tagged `#tremor:protected`, and spares spawn protection only if the config says so (`awakening.spawnProtection`, off by default).

## The Awakening

This is when it reached you at the peak of its anger (or almost at once after a thrown shard, more on that below).

1. The build-up. The whole area within 32 blocks of where you stood becomes the creature. Sounds go quiet, the ground breathes, and every step there spreads across the ground in rings. You have 7 seconds to get out of the circle. The ground grabs at your feet: the longer it goes, the slower you are and the weaker your jumps, and for the last third your vision goes dark. Got out — that's it, you got away.
2. The swallow. If you didn't escape in time, a hill rises under you, holds you in place and closes over you. The screen goes dark. If you're in water, you get pulled down to the bottom, and if you're on leaves, they crumble away under you. You can look around freely the whole time.

However it ends, after an Awakening the creature itself is gone: it goes deep.

## Inside: the hollow

You end up in a copy of the place you were taken from, in this creature's own dimension. Other players see none of it; for them the ground where you stood is flat again, and you vanished without a trace.

- It's dark there. Black fog, you see about 5 blocks, you can't sprint. A placed torch gives light, but the fog doesn't go anywhere.
- You have 60 seconds. The bar at the top of the screen shows how much is left. Time's up — the ground takes you.
- Somewhere 40–60 steps away, through tunnels dug in this place, is its heart, the node. There are dead ends too.
- The heart beats. Every beat sends a ring through the ground (you hear a dull thud and see dust), and the more the walls have closed, the faster the beats. Go the way the pulses come from.
- To break the heart, break the block: a pickaxe is faster, but you can do it by hand.
- If several creatures had merged into the one that took you, there are as many hearts as creatures, up to four, each at the end of its own way in a different end of the hollow, and you have to break them all. Every heart you break while others are left adds time (the bar fills up a little) and gives you its shard right away. Small hearts next to the bar show how many are left, and the beats come from each of them in turn.
- After 10 seconds the edges start closing in. The more noise you make, the faster. They stop a few blocks from where you arrived, and the way to the node always stays open.
- Don't stand still. After 3 seconds in one spot the ground under you softens and starts pulling you in; stay on it for 10 seconds and the ground swallows you. Step off and it sets again.
- You can dig, but it's very slow there.
- There's a ceiling over you, so you can't escape over the top.
- The coordinates in F3 won't help you there: random characters flicker in their place. The same during the Awakening, while you're being pulled in.

There's one more way out: a narrow tunnel that starts a few blocks from where you arrived (or right at your feet, if there's no way to walk to it) and leads to the edge. It isn't marked in any way. You only see the light at its end once you're already in it, and when the walls close in, it's just a dark hole in one of them.

## How it ends

- You broke the heart — victory. You come back out where you were swallowed: a hill rises and lets you go, and there's a shard in your inventory.
- You got out through the tunnel at the edge — you're alive, you keep everything, and you come out a little away from where you were taken. But a crater forms in that place. The heart saves the place, the edge only saves you.
- Time ran out or the soft ground pulled you in — defeat. In the real world, where you were swallowed, a crater forms: an uneven funnel with steep walls, about 12 blocks in radius and 20 deep in the middle, caving in from the top down. On the surface it also takes everything standing over it, hills and trees too. By default you die, and your things end up in rubble caches scattered over the bottom of the crater, some of them buried. Your experience lies there too.

The crater takes everything: chests, furnaces, beds and everything else break and drop along with what they held. Only the rubble caches of an earlier crater stay whole: they sink to the new bottom with everything in them. It only leaves unbreakable blocks and blocks tagged `#tremor:protected`, and it doesn't let water or lava in. Spawn protection can be turned on in the config (`awakening.spawnProtection`). A totem of undying still saves you; `keepInventory` and the curse of vanishing work as usual. If the config says a defeat doesn't kill (`awakening.lethal`), or a totem saved you, you come out on the bottom of the crater alive and with all your things, but badly weakened: 1 health, blindness, nausea, weakness and slowness for half a minute, plus hunger, so you can't sprint until you eat.

## Shards and what they make

You get a shard for a broken heart.

- Seismograph: a shard, 3 copper ingots and redstone. Its needle points at the creature within 64 blocks and shakes harder the angrier it is.
- Geophone: a shard, an amethyst shard, 2 redstone and 3 cobbled deepslate. A block that gives a redstone signal (1 to 15), the stronger the closer the creature is, within 32 blocks; a comparator next to it shows its mood. Wire it to a lamp or a bell and you'll know when the creature is near.
- Muffled Steps: a book, 2 shards, 2 diamonds, an amethyst shard and any wool give an enchanted book. Put it on boots with an anvil: steps and landings are 5 times quieter.

Never throw a shard on the ground. Nobody can pick it back up: where it fell, a little mound rises and takes it in a second and a half. And the creature of that area (or a new one that crawls out about 24 blocks from you) goes into a frenzy and comes straight for you, 4.5 times faster than when it hunts and much taller. If it gets to you, the Awakening starts almost at once, you won't have time to run, and the hollow will be a nightmare one: only 30 seconds, the heart further away, the walls close four times faster and with no pause, the ground softens faster, there's no way out through the edge, a victory gives no shard, and a defeat kills you and takes everything you had. If it hasn't reached you in 90 seconds, the frenzy dies down.

If you die with shards in your inventory, the ground takes them right away too.

## Difficulty

One setting for the whole mod: `difficulty` in `config/tremor-common.toml`, the command `/tremor difficulty <calm|normal|hard|nightmare>` in the game (operators), or the multitool menu. It multiplies the other settings rather than replacing them, so whatever you tuned by hand stays tuned, just softer or harsher.

| | Calm | Normal | Hard | Nightmare |
|---|---|---|---|---|
| Loudness it needs to hear you | x1.5 (hears less) | x1 | x0.75 | x0.6 |
| Anger from what it hears | x0.6 | x1 | x1.3 | x1.6 |
| Speed | x0.85 | x1 | x1.15 | x1.3 |
| Chance to show up | x0.5 | x1 | x1.5 | x2 |
| Most creatures in a dimension | 2 fewer (at least 1) | as in the config | 1 more | 2 more |
| Time to get out of the zone | x1.7 | x1 | x0.7 | x0.55 |
| Time in the hollow | x1.5 | x1 | x0.83 | x0.67 |
| Distance to the heart | x0.75 | x1 | x1.17 | x1.33 |
| How fast the walls close | x0.75 | x1 | x1.25 | x1.5 |
| Ambush chance | x0.45 | x1 | x1.4 | x2 |
| Damage of its hit | x0.5 | x1 | x1.5 | x2 |
| Defeat in the hollow | doesn't kill | as in the config (kills by default) | kills | kills and takes everything |

To turn the whole mod off (for example on a server, or in a modpack until the right quest), there's the game rule `doTremor`: `/gamerule doTremor false` or `/tremor system off`. The creatures disappear, Awakenings are called off, and nothing of the mod runs until you turn it back on.

## With other players

Install it on the server and for every player. Each part of the world where players are can have its own creature. Everyone nearby sees the mound, the ripples and the Awakening, but the hollow is per player: only one gets in.

## Settings for your PC

In `config/tremor-client.toml`: `render.quality` (LOW / MEDIUM / HIGH) for weaker PCs and `render.style`: BLOCKS (the blocks themselves move) or WARP (a smooth hill).
