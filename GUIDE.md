# Tremor: how it all works

English · [Русский](GUIDE.ru.md)

Everything the mod does, in plain words. The numbers here are the defaults: almost all of them can be changed in the config, and the difficulty also multiplies most of them (table at the end).

## Where and when it shows up

It appears by itself near players, 40–80 blocks away, somewhere in view or on your way.

Every 30 seconds there's a roll for each player. The base chance is 4%, and it grows in a cave (x2.5), in the dark (x2), deep underground (x1.5) and at night under the open sky (x2). These multiply, so on the surface in daylight it's about once every 10–15 minutes, and in a dark cave it's a couple of minutes.

It doesn't appear in the first minute after you join or change dimension, or within 32 blocks of the world spawn or of players' beds and respawn anchors.

On Peaceful there are none at all: they don't come by themselves, nothing calls them up, lairs don't wake for a raid, and whatever was around when you switched sinks into the ground. A thrown shard is just an item then. If you want them on Peaceful too, there's `spawn.allowPeaceful`.

In the config you can make it appear only in real caves the sky's light doesn't reach (`spawn.undergroundOnly`), and/or only where it's dark enough for hostile mobs (`spawn.darkOnly`). Both are off by default. And `movement.cavesOnly` makes it never come to the surface at all: it doesn't crawl where the sky's light reaches, appears only in caves and leaves alone anyone standing under the open sky. It only works in dimensions with a sky, the Nether isn't affected.

There can be several around at once, even right next to each other: at most 200 in a dimension come by themselves. Two that hunt the same player don't keep apart anymore, they merge (more on that below). If you want them spread out as before 2.0, there's `spawn.distanceBetween` (how far apart they appear) and `spawn.giveWayDistance` (closer than that, the calmer one sinks into the ground), both off by default.

Two more switches, both off by default. `spawn.horror`: horror mode, it comes three times as often, and every night something rare happens near you (see "Rare situations"). `spawn.smoothStart`: in a young world it comes by itself only near the bottom of the world, and that height rises 16 blocks a day until on day 7 it comes anywhere. Above that height you only get signs of it: a low rumble from below and, once it's near, the ground trembling underfoot. And what it hears from up there reaches it three times quieter, so only a lot of noise draws it up.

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
- Rain drums on the ground from everywhere and confuses it. If it falls on you or on the creature, everything is heard from half the usual distance, in a thunderstorm from a third, and makes it less angry. Under the roof of a house it's the same, but in a cave deeper than 8 blocks and in snowfall it hears as usual. How much the rain gets in its way can be set (`hearing.rainFactor`).
- Boots with Muffled Steps make your steps and landings 5 times quieter.
- An arrow or a thrown item makes noise where it lands, so you can lead the creature away from you.
- It hears a horn, a bell, a note block and a jukebox too, and lightning is the loudest thing of all to it (see "Rare situations").

## Its moods

It has an anger level from 0 to 100. Everything it hears adds to it, and the anger cools down by itself over time, three times faster after 20 seconds of quiet.

- Calm (below 25). It wanders around its area. It reacts only to louder sounds.
- Wary (from 25). At the first sound it freezes and sends waves across the ground: that's it listening, three times better than usual. Then it crawls to where the noise was and listens there again. New sounds on the way turn it toward them. If you freeze, it loses interest after a while.
- Hunting (from 60). Fast, goes for everything it hears. If it comes to where the sound was and finds no one, it searches the area around for a while.
- Peak (100). It goes for sounds even faster and more aggressively, and while it searches, its anger stays at the maximum. It speeds up and brakes sharply and aims where you'll be by the time it gets there (up to 1.5 seconds of your run ahead, no more than 12 blocks), so on Normal and up it catches a sprint-jumper; a sharp turn throws it off. If its mound reaches you (its middle within 3 blocks of you, a merged one's a little farther; not much higher or lower than you, and with nothing between you), the Awakening begins. If it reaches no one in 35 seconds, it cools down to hunting. How to shake it off: stop making noise and quietly walk more than 7 blocks away from where it heard you, or freeze and hope it doesn't reach you. As it grows (below) it catches you from farther, up to 5 blocks, and you have to walk as much farther, up to 9.

It remembers what angered it the most, and that cools down over time. So a mob walking nearby is less likely to lure it away from a player running and jumping, and an explosion draws it even when it's calm.

It crawls over any surface: floors, walls, cave ceilings. It can go through rock to another surface (up to 2 blocks of it at first, up to 5 as it grows; up to 4 with the growth off), and deeper it gnaws its way (see "Walling yourself in"). It jumps across air: 1 block when calm, 2 when wary, 3 when hunting, 5 in a frenzy. It looks like the hill pouring over from one side to the other.

If it runs into you while hunting (or at its peak), it hits: about 2 hearts, and it knocks you back, which makes you make a sound. Animals and monsters it runs into get pulled under the ground and die. Only those that matter to someone stay alive in its belly: mobs with a name, tamed ones and villagers. To keep it off some mobs, you can list them in the config in `contact.spareMobs`, for example `["minecraft:villager", "minecraft:wolf"]`, or whole groups by tag, for example `"#minecraft:raiders"`. And `contact.spareTamed` protects every tamed pet from any mod. Or turn it off altogether (`contact.devourMobs`).

Items lying on the ground get pulled under too when it crawls over them (when it isn't calm). They go into its belly, and the only way to get them back is the end of the trial (below). It only leaves alone things the mod itself gave back to a player, after the hollow for example: those never despawn either. This can be turned off in the config (`contact.devourItems`). It doesn't spare what you drop when you die either; if you'd rather it gave you time to come back for your stuff, set `contact.spareDeathDropsSeconds`: for that many seconds after a death it leaves those items alone (0 by default).

## Its rings and its call

The rings it sends while it listens aren't just for show. A ring runs over the ground at 6 blocks a second for up to 32 blocks, and whoever stands on the ground where it passes gives an echo back: a player clearly, a mob faintly. Before each ring it draws in for a second with a low hum: that's your cue. If it found you, something knocks from below and your screen jolts, and now it knows where you are. It doesn't see you in the air at that moment (a jump), in water, or on wool or a carpet. While the rings find nobody and it hears nothing, it sends up to three in a row.

If it hunts for 45 seconds in a row and catches nobody, it calls. It stops for a second, a long low rumble, one wide slow ring over the ground, and another creature comes: the nearest one around, or a new one rises somewhere behind you. It catches up with the first and flows into it on the move. After as long again it calls again, until it's huge. The count only runs while it hears something: go quiet for 8 seconds and it stops. As it grows it calls sooner, down to 35 seconds. With several players about it also calls by ear (see "The pack").

## Merging and the huge ones

Two creatures hunting the same player within 16 blocks of each other go to each other and flow together into one: the heavier one grows, the other crawls into it and shrinks to nothing. The merged one has a bigger hill and reaches farther, and up to nine can be one. When it has been calm for a while, it splits again.

From four merged on, it's huge: its hill is about 5 blocks high and 11 across when it hunts. A huge one doesn't fit into places much narrower than its hill, so it doesn't go there itself: it sends out small creatures, its police. They come out of its hill when it lost you, or when you're somewhere it can't get to, one every 0.75 seconds, at most 3 at a time, and comb the ground 6 to 12 blocks around it, each its own way. They hear and hunt like any creature. Calm, they crawl back and flow into it. If the huge one is gone, its police become ordinary creatures.

A police that reaches you doesn't start an Awakening. A hill rises under you and holds you, the screen goes dark, and you're in front of the huge one, held halfway in the ground. It crawls straight at you and dives right at your feet. The ground around you swells and tears into slabs, and its maw climbs out from under them and shuts over your head. And a huge one doesn't take you into the hollow: it takes you into the trial (except one gathered in a frenzy from shards you threw: that one takes you into the hollow, and except a pack with other players about: see "The pack").

## The pack

Once a creature has heard at least two different players, it acts as a pack: all its parts are one being, and what one heard, all of them know. In single player none of this happens. A player in creative mode doesn't count for the pack.

- A call by ear. If, hunting or at its peak, it hears two or more players running or jumping (a sprinting step, a landing, a fall, a horse's step under a player; walking, sneaking and the voice don't count) at places over 24 blocks apart within the last 10 seconds, it stops for a second, rumbles and sends out a ring, as at an ordinary call. To each such place no tremor of the pack hunts yet, one more comes: the nearest free one already roaming near that place, or if there's none, a new one rises behind that player. It crawls to where it heard that player and hunts them. The pack calls this way again no sooner than 30 seconds later. The ordinary call by time stays as it was.
- Each has its own aim. A tremor of the pack hunting one player doesn't hear another or grow angry at them if another tremor of the pack already hunts that one, but the pack remembers where they are. Two tremors of the pack hunting different players don't join by themselves.
- They join on the loud one. If one player makes three times the noise of anyone else (running and jumping while the others walk, sneak or stand), then 20 seconds after the call the whole pack goes for them, hears only them, and the tremors that meet flow into one.
- A catch with other players about (the pack heard someone else in the last 30 seconds). The creature decides itself how much of itself to spend on you: a lone one takes you and leaves, as before; of two, one takes you into a hollow of one heart, the other looks for someone else; of three, two take you into a hollow of two hearts, one stays; of four (even a huge one of four), into the hollow, not the trial: three for three hearts if the pack heard one more player, or two for two if it heard two or more; of five and more, if nobody else is heard right now (the last 3 seconds), four take you into the trial, and if someone is, two or three go with you into the hollow. At least one always stays. The rest grow out of the one that took you (it goes under with you) and crawl straight off to where the pack last heard the nearest other player, angry as on a hunt.

## Sleuths

A huge one that lost you also scatters sleuths around where it last heard you, 96 to 128 of them within 32 blocks: points of dust that crawl over floors, walls and ceilings (floors three times as often), the ground bulging slightly over each one. Each wanders its own small patch on ragged paths at about a block a second. If one gets under your feet (sneaking or standing still doesn't help) or one on a wall or a ceiling touches you, it squeaks, bursts into dust, and the huge one knows the place: the nearest free police comes there, or a new one comes out. Watch your feet and step between them.

## Ambush

When it's wary or hunting and senses a player walking towards it who can't see it (within 20 blocks), it may lie in wait instead (about a third of the time). It spreads into a wide, low mound under the floor and breathes. It only does this where there are at least four blocks of earth or stone under the floor.

Step within 3.5 blocks of its middle and the ground turns into quicksand. You have about 2 seconds to get out onto solid ground. After that it holds you tight, and in about 5 seconds it pulls you straight into the hollow.

If you dig up the spot where it lies in wait, it goes into a rage and comes for whoever dug. If you got out of the quicksand in time, it starts hunting. It waits for up to 40 seconds and can lie in wait again after 90.

## Listeners and stalactite crawlers

Where a hunting creature searched and found nobody, it may leave one to three listeners (up to five as it grows): small still mounds, like a baby monitor. Each one listens 12 blocks around it, one and a half times better than the creature, and when it hears you (or something lands near it), it sends a signal along the ground to its creature, a small fast bump you can see go, 7 blocks a second: that's the time you have to stop it. Once it gets there, the creature heard you where you were. A listener breathes now and then and puffs a little dust, so you can spot it. Wool or a carpet over it makes it deaf, wool or a carpet in the signal's way soaks it up, a gap in the ground loses it, and breaking the block it sits in kills it. It sinks away after 4 minutes, or along with its creature.

Stalactite crawlers are something else, not the creature: they hang on the ceilings of dark caves, nearly flat, breathing. They come only underground, near players: a 3% chance every 5 seconds, and no more while one is within 48 blocks of you. One hears 24 blocks around, twice as well as the creature. When it hears you, it creeps along the ceiling at 2 blocks a second until it's over you, crackles for under a second (you can still jump away) and drops stalactites: they hit hard (3 hearts), knock you away and break through a block or two where they land, and it drops one more each time it tries, up to five. Then it hangs there bulging and deaf for 8 seconds, easy to see. Light from level 8 drives it off: it never goes onto a lit ceiling and sinks into the rock where a light comes on, so a lit mine is safe. Breaking the block it's in kills it. A stalactite crawler takes the growth level of whoever it hears: it hears farther, drops more and strikes harder (the table in "It grows").

Resonance arrows destroy both (more on them below).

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

It gets down to you the same way. If you're under the ground deeper than it dives through rock and there's no way to you, it comes up, settles over you and gnaws down through the ground, as deep as 16 blocks: the blocks crack, sag and go into its hill, and the hole comes out ragged, not a neat shaft. And if, hunting or at its peak, it has heard no player for 30 seconds, it digs its way the same to a loud mob it has no way to (its steps or its fall in the last 10 seconds reached it at 0.1 or louder, twice the quietest it hears at all); once begun, it keeps to that place, and hearing a player, it drops the mob. It gnaws and digs faster as it grows.

## Climbing a tree

It doesn't crawl on leaves, but it doesn't bump into them either: it goes along the ground under the crown. If you're up a tree and it can't get to you, after 3 seconds it starts "shaking the trunk". The crown around you (about 6 blocks) falls from the edges in to the trunk in about 4 seconds. Still on leaves — it shakes again.

If the Awakening catches you on leaves, a ragged funnel crumbles away under you within a second, you fall to the ground, and the hill rises there instead.

A hut or a floor of your own leaves won't save you either: the same funnel opens under you, up to 12 layers deep.

In all this it never touches the world border or blocks tagged `#tremor:protected`, and spares spawn protection only if the config says so (`awakening.spawnProtection`, off by default).

## The Awakening

This is when it reached you at the peak of its anger (or almost at once after a thrown shard, more on that below).

1. The build-up. The whole area within 32 blocks of where you stood becomes the creature. Sounds go quiet, the ground breathes, and every step there spreads across the ground in rings. You have 7 seconds to get out of the circle (less as it grows, 2.8 at level 4). The ground grabs at your feet: the longer it goes, the slower you are and the weaker your jumps (by up to 60% at the end), and for the last third your vision goes dark. Got out — that's it, you got away.
2. The swallow. If you didn't escape in time, a hill rises under you for 2.5 seconds, holds you in place and closes over you. The screen goes dark. If you're in water, you get pulled down to the bottom, and if you're on leaves, they crumble away under you. You can look around freely the whole time.

However it ends, after an Awakening the creature itself is gone: it goes deep.

A setting changes what a catch does (`awakening.onCatch`). With `SWALLOW` there's no build-up and nothing to run from: you're held at once, its hill runs over you and swallows you straight into the hollow. With `KILL` the hill takes you in the same way and you die inside it, and the ground settles back with no crater; a huge one eats you with its maw instead (see "Merging and the huge ones"); your things go into the creature's belly, or stay where you stood, or are gone (`awakening.killThings`). With no hollow there are no shards: of the things made from them only resonance arrows and the thumper are left, and a lair still takes you into the trial.

## It grows

The creature grows along with the player. Its level goes by the days played by the one it hunts (the one it heard last, if within 96 blocks): the game counts your play time itself, a day is 20 minutes, and a death doesn't reset it. Hunting nobody, it takes the level of the least played of the players within 96 blocks. At level 0 it's exactly as this guide tells, and every number above is for it. On Calm it grows no further than level 2 (only the Awakening's circle goes by the player's real level). If a number in the config was changed by hand, the growth changes it in the same proportion, and the difficulty, depth and the Nether multiply on top, as always. To turn the growth off: `growth.enabled` in `config/tremor-common.toml` (then it's always as at level 0). An operator sees their own level and days played with `/tremor growth`.

| Level | 0 | 1 | 2 | 3 | 4 |
|---|---|---|---|---|---|
| From the played day (how much play) | 0 | 4 (1 h 20 min) | 10 (3 h 20 min) | 20 (6 h 40 min) | 35 (11 h 40 min) |
| Catches from, blocks from the hill's middle | 3 | 3.75 | 4.25 | 4.75 | 5 |
| Hunting, blocks a second (Normal, on the surface) | 4.8 | 5.4 | 6.0 | 6.5 | 7.0 |
| Peak of its anger, blocks a second | 7.5 | 7.7 | 7.9 | 8.2 | 8.5 |
| The Awakening's circle on Normal, seconds | 7 | 6.3 | 5.6 | 4.2 | 2.8 |
| Calm, goes for a step on stone from, blocks | 11 | 11 | 13 | 13 | 16 |
| Its anger cools three times as fast after quiet of, seconds | 20 | 30 | 30 | 40 | 40 |
| Losing you on a hunt, it searches round the sound: blocks / seconds | 8 / 20 | 10 / 30 | 10 / 30 | 10 / 30 | 10 / 30 |
| At its peak it seeks before cooling down, seconds | 35 | 35 | 35 | 45 | 45 |
| Calls another after hunting for, seconds | 45 | 45 | 40 | 35 | 35 |
| Ambush: chance / again after, seconds | 35 % / 90 | 35 % / 90 | 40 % / 75 | 40 % / 75 | 45 % / 60 |
| Listeners at most | 3 | 3 | 4 | 4 | 5 |
| A second / third thing thrown within 30 seconds weighs | 1 / 1 | 1 / 1 | ½ / ¼ | ½ / ¼ | ½ / ¼ |
| A resonance arrow draws it | ×1 | ×0.85 | ×0.7 | ×0.55 | ×0.4 |
| To draw it off your sound, a mob must be louder by | 1 | 1.25 | 1.5 | 2 | 2.5 |
| Dives through rock no deeper than, blocks | 2 | 2 | 3 | 4 | 5 |
| Comes big from the start: chance / how many are merged in it | none | 10 % / 2 | 20 % / 2 | 30 % / 2–3 | 40 % / 2–3 |
| The swallow, radius in blocks | none | none | none | 8 | 12 |
| A stalactite crawler hears, blocks | 24 | 27.6 | 31.2 | 36 | 42 |
| Stalactites the first time / most at once | 1 / 5 | 1 / 5 | 2 / 6 | 2 / 6 | 3 / 7 |
| A stalactite hits, hearts (Normal) / breaks blocks | 3 / 1–2 | 3 / 1–2 | 3.5 / 1–2 | 4 / 2–3 | 4.5 / 2–3 |
| A tree: waits before shaking / the crown falls / shakes again, seconds | 3 / 4 / 7 | 2.7 / 3.6 / 6.3 | 2.4 / 3.2 / 5.6 | 2.1 / 2.8 / 4.9 | 1.8 / 2.4 / 4.2 |
| Builds its pillar to you faster, times | 1 | 1.15 | 1.3 | 1.5 | 1.75 |
| A wall: waits before gnawing, seconds / each block | 2 / ×1 | 1.8 / ×0.9 | 1.6 / ×0.8 | 1.3 / ×0.65 | 1 / ×0.5 |

At the top of its anger the side of its hill turned to the nearest player it can take draws out smoothly toward them: it begins to stretch once you're within twice its catch distance and is drawn out fully by the catch, so the hill's edge at your feet is where it is at level 0, and it never catches you out of nowhere. A merged one keeps its own extra reach, but no farther than 6 blocks.

From level 2 the arrow trick doesn't work twice in a row: a second thing or arrow landing within 30 seconds of the first weighs half as much to it, a third and every one after a quarter; after 30 seconds it's as the first again. From level 3 you can't run out of the Awakening's circle on Normal, not even sprint-jumping from its middle; on Calm, from level 4.

The swallow (from level 3). If it takes a mob while hunting a player (angry, having heard a player), or takes its third mob in 10 minutes, it swallows a circle of 8 blocks round itself (12 at level 4): along its edge, just inside, a ragged band of its oil runs both ways round in 0.8 seconds. Every mob in the circle goes under the ground (those the config spares it leaves be). A player in the circle starts sinking, but the ground doesn't slow them: you have 4 seconds to walk out (from the very middle of a circle of 8 blocks with 2 seconds to spare, of 12 with 1.1; sneaking from the middle you don't make it). Then it holds you and pulls you under, as an ambush does. Whoever steps into the circle while it's open sinks the same way, with 4 seconds of their own from the moment they stepped in. The circle stays open while someone in it is being pulled, and 2 seconds more once nobody is; if everyone got out, it hunts again. Where the ground can't turn to quicksand (under 60 % of the circle), it takes the mobs but leaves the player be. Not again for 2 minutes.

What the growth doesn't change: it never hears a sneaking or standing player, wool and carpets soak up sound as before; it hears mobs as loud and grows as angry at them as ever, only, choosing where to go, it puts your sound first. A frenzy from a thrown shard catches you as before, from 3 blocks.

## Rare situations

Now and then something happens you don't expect. Six such things:

- The thunderstorm. Lightning is the loudest sound in the world (40, a blast is 20). Every tremor and every lair nest hears a strike as far as it hears at all, up to 96 blocks, however the ground carries it, and even a calm one crawls to where it struck. For two seconds after a strike, within 96 blocks of it, no tremor, nest or listener hears steps (doors, broken blocks and falls are heard as usual): you can run past a nest right after the thunder. In the rain, if it falls on you, its rumble is 40 % quieter, in a thunderstorm 15 % more (under a roof and in snow as usual), so it's easier to miss it coming. But it hears you worse in the rain too (see "How it hears"). A lightning rod and a trident with Channeling make lightning your tool.
- Animals sense it first. When a hunting or raging tremor comes within 48 blocks of animals (farther than you hear its rumble), any animals stop grazing and run from it for 5 seconds, faster than they walk; they run again no sooner than 30 seconds later, if it's still near. Sleeping bats near it take off. Ridden, leashed and tamed ones don't run. It hears a running herd as it hears any mob's steps, and may go after it, but a herd doesn't cover you: it hears you first.
- Horn, bell, note block, jukebox. Blow a horn and the creature hears you where you stand (loudness 16: a calm one comes from some 45 blocks), but jumping or flying nothing goes into the ground. Ring a bell, by hand or by redstone, and it goes to the bell, not to you (16, a village's is heard too). A note block is quiet, like a block set down (6, a calm one comes from some 16 blocks). A jukebox playing a disc sounds every second (12): a calm one comes to it from some 33 blocks and stays by it to the disc's end, growing angrier and angrier, so whoever comes close to it gets taken. On wool a jukebox, a bell and a note block are barely heard. The loudnesses are set in `hearing.loudness`.
- The disc into the belly. If a disc plays to its end with a tremor within 8 blocks of the jukebox, the jukebox cracks for a second and a half and breaks: the jukebox drops, and the disc goes into the creature's belly, to be won back at the end of the trial. Take the disc out sooner, or if no tremor came, nothing breaks. It breaks a block that sounds by itself on redstone the same way: a note block, a bell, a door, a trapdoor or a fence gate sounding with no player or villager within 8 blocks of it. If it came to such a sound and found nobody all through its peak, the nearest such block within 8 blocks of it cracks and breaks, while the rest of the clock stands, so a redstone clock won't hold it for long. What a player or a villager worked themselves in the last 5 minutes (a door they opened, a note block they played) it doesn't break. Where it may not break blocks (`contact.eatBlocks` off, the spawn protection, blocks tagged `#tremor:protected`), it doesn't break these either, and with `contact.eatContainers` off it leaves a jukebox and a bell be.
- The mimic. One tremor in eight (it falls to it for good) is a mimic. It remembers the sounds played within 48 blocks of it in the last 3 minutes: a player's steps, doors, chests, animals, monsters (not its own, not music, not weather), the latest of each kind, up to 16. When it's looking for a player and hasn't heard one for 10 seconds, it stops, its rumble dies down, and 2 seconds later one of the sounds it remembers plays from under the ground beside it, lower and muffled, as if through the earth. Then it searches on; not again for 15 to 40 seconds. It's only a sound for the players within 32 blocks: neither it nor other tremors hear it, and it changes no rule.
- The patient one. Another one in eight (not the same) is patient. Having lost a player (it calmed after a hunt without finding them, or its search ran out), it doesn't roam on but goes to the place of their last sound and lies down right under it: its hill almost flat, only breathing. It waits 3 minutes. While it lies there it's an ambush like any: a step within 3.5 blocks of its middle and the ground turns to quicksand. Any sound but a mob's within 12 blocks of it (a player's step, a door, an arrow landing) springs it straight to the top of its anger, and it rushes at the sound. If nobody comes in 3 minutes, it gets up and lives on as usual. It lies down only where an ambush could.
- The procession. In the overworld at dusk, no more often than every two game days, then with a 0.4 chance each dusk (once in three or four days on average), if you're under the open sky with a living lair 40 to 160 blocks from you, 3 to 5 calm hills rise from the ground 64 to 96 blocks from you, one after another, 7 blocks apart, and go in a chain to the lair's mouth. Their way passes 16 to 32 blocks from you: you see them go, hear their rumble, and can follow. At the mouth each sinks under the ground. They're ordinary calm tremors: whoever stands in the way and makes noise is heard, and the hill that heard leaves the chain and acts as any tremor would; the rest go on.

In horror mode (`spawn.horror`) you don't wait for them: every night in the overworld, at a random moment between dusk and midnight, one of four comes near you, a thunderstorm, a procession, a mimic or a patient one. In the storm a calm creature rises 40 to 80 blocks from you, lightning strikes open ground 16 to 32 blocks from you (this strike lights no fire and hurts nobody), and the creature crawls there. A mimic or a patient one rises just as far off, already hunting, and goes round you 10 to 16 blocks off until it hears you. The procession is as told above, only it doesn't wait for its day. None comes twice until you've seen all four. One that can't happen here tonight (no living lair within reach for the procession, you deep in a cave for the storm) gives way to another and comes on a later night; if only such are left, the one you saw longest ago comes again. It counts as seen once it really happened near you. What you've seen stays with you when you leave the game or die, a night you slept through doesn't count, and players within 96 blocks of each other share one. For filming (operators): `/tremor night` is tonight's at once, `/tremor night <storm|procession|mimic|patient>` the one you name.

## Inside: the hollow

You end up in a copy of the place you were taken from, in this creature's own dimension. Other players see none of it; for them the ground where you stood is flat again, and you vanished without a trace.

Sometimes it's a copy of another place where it ate you before: an old mine, a field, your own house. You still come out where it grabbed you this time, and the crater, if there is one, is there too.

- It's dark there. Black fog, you see about 5 blocks, you can't sprint. A placed torch gives light, but the fog doesn't go anywhere. A faint light around you is just enough to make out the walls next to you.
- Sneak, or stand still for a moment, and your eyes adjust: the fog draws back to 14 blocks, and comes back within half a second once you walk on. The price is the clock: sneaking is slow, and standing still softens the ground (below). The fog thickens as the walls close in.
- You have 60 seconds. The bar at the top of the screen shows how much is left. Time's up — the ground takes you.
- Somewhere 40–60 steps away, through tunnels dug in this place, is its heart, the node. There are 3 to 5 dead ends too.
- The heart beats. Every beat sends a ring through the ground (you hear a dull thud and see dust), and the more the walls have closed, the faster the beats. Go the way the pulses come from.
- The creature's web lies over the passages, thicker near a heart, and every beat runs out along the passages from the heart. Walk against the beats.
- To break the heart, break the block: a pickaxe is faster, but you can do it by hand.
- If several creatures had merged into the one that took you, there are as many hearts as creatures, up to four, each at the end of its own way in a different end of the hollow, and you have to break them all. Every heart you break while others are left adds as much time as the walk to the next one takes, at least 20 seconds (the bar fills up), and gives you its shard right away. Small hearts next to the bar show how many are left, and the beats come from each of them in turn.
- After 10 seconds the edges start closing in. In silence they creep at less than a tenth of a block a second, and your noise adds to that: walking on stone makes them about two and a half times faster, and the noise fades over 3 seconds. Sneaking adds nothing. They stop 6 blocks from where you arrived, and the way to the node always stays open.
- Throw something (an item, an arrow, a snowball) so it lands at least 4 blocks from you, and the closing stops for 4 seconds. It works once in 8 seconds.
- The walls 5 to 14 blocks from you bulge and draw back every couple of seconds, so the passages never look quite the same.
- Now and then you hear steps behind you. They're your own: it repeats them a second late. Stop, and it takes one step more than you did. They do no harm, and it doesn't repeat anyone who sneaks.
- Don't stand still. After 5 seconds in one spot (within a quarter of a block) the ground under you softens and starts pulling you in; stay on it for 10 seconds and the ground swallows you. Step off and it sets again 4 seconds later.
- You can dig, but about seven times slower than usual.
- There's a ceiling over you, so you can't escape over the top.
- The coordinates in F3 won't help you there: random characters flicker in their place, and now and then something readable comes through. The same during the Awakening, while you're being pulled in, and in the trial.

There's one more way out: a narrow tunnel that starts a few blocks from where you arrived (or right at your feet, if there's no way to walk to it) and leads to the edge. It isn't marked in any way. You only see the light at its end once you're already in it (it shows through the fog from up to 16 blocks), and when the walls close in, it's just a dark hole in one of them. The dust gives it away: it drifts toward its mouth on a faint draught. Look around right where you arrive.

## On the way to the heart

The hollow doesn't just let you walk to the heart. There's one thing on the way for every mark you have (up to five), plus one for every extra heart; on the mod's Nightmare difficulty the hardest ones come first. Each adds its own few seconds to your time, as long as it takes to deal with it, so only a mistake costs you. Whatever blocks the way is tied by a thick cord to what opens it: follow the cord. What you may meet:

- A passage overgrown with flesh, a plug across it. Cords run back along the walls to two to four boils some steps before it: one or two full swings of an iron sword burst each, two or four blows of a bare hand (fewer with a stronger weapon, more with a weaker one), and once the last bursts the plug withers open for good.
- A membrane over a short way through the rock, where the passage comes close to itself. Cut it from its edge, two to four full swings of an iron sword by how wide it is (fewer with a stronger weapon or an axe, more with a weaker one; even a fist tears it, only very slowly: 7 to 20 blows), and the way is 8 or more steps shorter. Without a weapon, take the long way round: nobody gets locked in.
- A membrane across the passage itself, shutting the way you have to go. Cut it the same way, from its edge (two to four full swings of an iron sword by how wide it is); anything tears it, even a fist, only slowly: 7 to 20 blows. The time it adds is enough to do it with a fist.
- A mouth in the floor. Step on it and it bites for 6 hearts and stays shut for 3 seconds. Throw any thing onto it and it snaps shut for good, and if a plug 4 steps ahead is tied to it, the plug opens. What you threw goes into its belly.
- An ear on the floor, and a door of flesh ahead. Any step that isn't sneaking (walking, running, jumping) and the door closes; the door itself also hears such a step within 4.5 blocks. It opens again after 3 seconds of quiet. Sneak through. Breaking the ear kills it.
- An ear and a knot on the wall or the ceiling. Heard, the knot bursts and three ticks drop out; they bite for 10 seconds, then go under. Sneak past, or break the ear first and the knot never stirs.
- An ear can also be made deaf: cut its feelers. Shears take one off at once, with a snip or a blow; other blows cut one by how hard they hit: three full swings of an iron sword (notched, hanging by a thread, off), two of a netherite sword or an axe, four of a wooden one, ten of a bare hand. With no feelers left it goes still and hears nothing more, and its door of flesh no longer shuts at all, not even at a step right by it; the cutting itself doesn't set it off.
- A stalactite crawler on the vault of a hall over the way, the same as in caves. It doesn't hear sneaking and sinks into the rock from a torch. Its stalactites don't break through the hollow's floor.
- A heart held by tentacles from two boils on the walls of the last steps. While they hold, the heart can't be broken: burst each boil, three full swings of an iron sword (two of a diamond or netherite one or an axe, four of a wooden one, six of a bare hand).
- Twin hearts with a cord between them. The twin stands a few steps back along the heart's way, round an obstacle: a block stops a short tunnel, you see the twin over it, and you get to it through a passage beside the block. Break one and signals run along the cord: you have about 16 seconds to break the other, or the first grows back. Break both in time and they both go. The first of the pair gives no time; the pair gives as much as one heart.
- Strands of flesh stretched aslant across the passage, four to six of them, held on both walls: wall to wall, down to the floor, up to the ceiling, crossing one another and sagging a little. Walk into one and it gives a little, then holds you back, the way a mob pushes you off. Cut where your crosshair is: how many strikes a strand takes at one place depends on how hard you hit, as with a mob, so a better weapon tears it sooner: one full swing of an iron sword, shears or an axe, two of a wooden sword, five of a bare hand, and a swing that hasn't come back counts for less; a strike somewhere else starts a new wound. A torn strand's two halves stay hanging from its ends. They hang at different depths, so now and then you can squeeze between two without cutting, and where there's room you can crouch under one or jump over it. Once the strands left whole leave a gap you fit through, walk on.

A sword or a tool you strike the hollow's boils, the ear's feelers, the strands or a seam with wears as on a mob.

Nothing goes into the creature's flesh: a torch or a block won't stand in a plug, a boil, a strand, a membrane or a mouth, or on an ear, nor in a lair on a nest or in a tentacle by the heart, only beside them.

From the second mark there are also sleepers in the walls: a bulge of the wall breathing slowly, dust trickling off it. A walking step 4 to 7 blocks away makes it flinch (a jerk, a dry click, a puff of dust: start sneaking), a step within 4 blocks or anything loud (a landing, a broken block) wakes it, and it swells across the way, shutting it for about 4 seconds. Then it sinks back and stays deaf for 3 seconds, so you can walk past. Sneaking is never heard. Asleep, it gives way under your shoulder when you brush past.

From the first mark there are side pockets off the way with things from the creature's belly (one pocket, two from the third mark), and from the fourth, the dark closes in around you when you make noise and draws back when you're quiet.

## How it ends

- You broke the heart — victory. You come back out where you were swallowed: a hill rises and lets you go, and there's a shard in your inventory.
- You got out through the tunnel at the edge — you're alive, you keep everything, and you come out a little away from where you were taken. But a crater forms in that place. The heart saves the place, the edge only saves you.
- Time ran out or the soft ground pulled you in — defeat. In the real world, where you were swallowed, a crater forms: an uneven funnel with steep walls, about 12 blocks in radius and 20 deep in the middle, caving in from the top down. On the surface it also takes everything standing over it, hills and trees too. By default you die, and everything you carried goes into the creature's belly, as whatever it swallows does (side pockets in later hollows give back what it swallowed). Your experience lies on the bottom of the crater. Die in the hollow any other way and your things go into its belly too.

The crater takes everything: chests, furnaces, beds and everything else break and drop along with what they held. Only the rubble caches of an earlier crater stay whole: they sink to the new bottom with everything in them. It only leaves unbreakable blocks and blocks tagged `#tremor:protected`, and it doesn't let water or lava in. Spawn protection can be turned on in the config (`awakening.spawnProtection`). A totem of undying still saves you; `keepInventory` and the curse of vanishing work as usual. If the config says a defeat doesn't kill (`awakening.lethal`), or a totem saved you, you come out on the bottom of the crater alive and with all your things, but badly weakened: 1 health, blindness, nausea, weakness and slowness for half a minute, plus hunger, so you can't sprint until you eat.

## Marks

The creature learns you. Every time it takes you into the hollow, you get a mark ("The creature has learned your steps"), and the more you have, the harder your hollow: the heart 8% farther per mark (up to one and a half times as far), the walls 10% faster per mark (up to 1.8 times), one more thing on the way per mark (up to five), and from the first, second and fourth marks the pockets, the sleepers and the dark (see above). The marks are shown under the time bar and stay with you even after a death. A hushing charm takes two off. They can be turned off: `marks.enabled`.

## Lairs under the ground

Rare places deep under the ground, made with the world, in ground nobody has been to yet. On top you'll see a torn mouth in the ground with black around it, and above the caves the grass withers here and there, the ground sags, and black oil seeps down the walls of nearby caves. With no creature near, the seismograph points to the nearest lair's mouth. And from far off, up to some 300 blocks, you can hear one: in caves at any hour, on the surface at night, now and then a far heartbeat comes from under the ground, from the lair's side. Turn your head till it's in front of you and walk that way; the closer you get, the clearer and more often it beats. A creature awake nearby drowns it out, and so does a raid on any lair around; a lair you've won is silent. Within 48 blocks of its heart, or inside the lair, it beats no more: there the lair speaks for itself. Its oil leads you too: up to some 300 blocks round it, on the ground and on cave floors, lie splashes of black oil, a clot of drops with smaller and fewer flung on from it, each drawn out toward the lair. Go the way they're drawn: the nearer the lair, the more of them, and round a lair you've won there are none. Break or blow up a block with oil on it and that oil is gone for good, even if you put the block back.

Down the mouth is a long ragged descent and a string of 5 caves joined by winding passages, dark, the oil thicker on the walls the deeper you go. Ticks sleep in nests on the floors, walls and ceilings: crowns of the creature's flesh half sunk in the rock round a glowing lump, breathing, the web's strands running into them. There are 2 nests in each cave beside the way through and 5 round the heart. A nest that hears you stirs, swells and lets a tick out. And in the middle of each cave but the heart's grows a main nest, a tulip of flesh: its strands creep out to sounds and grab (more on it below, in "Main nests and the lair's vine"). Veins run from every nest through the passages to the last cave, the deepest and the largest, a pulse running along them on every beat, and there, in its one faint light, sits the lair's heart, a beating clump of flesh held on its socket by three or four tentacles. In 3 dead-end pockets off the passages lie caches (rubble you dig with a shovel) with what earlier victims carried, up to diamond and netherite gear. Win the lair, and one time in four one of its caches still there holds a shard too.

A tick is a small creature. In the ground it's just a bump crawling your way; near you (within 3 blocks) it comes up for a moment as a clump of stone and bites: a heart on the mod's Calm, a heart and a half on Normal, more on Hard and Nightmare. Its body is stone: a blow only kills it while its heart is open, which is from its wind-up through its bite, and all the while it clings to a tentacle mending it. Then any blow of 4 damage or more kills it at once: a full swing of a sword or an axe, an iron pickaxe, an arrow (a fist or a half-charged swing glances off). The resonant helmet shows its heart opening; without it you strike blind and hope for the moment. A resonance arrow kills the ticks around where it lands. Every blow at a tick wears your sword or tool as a blow at a mob does, even one that glances off; so do blows at the tentacles, their glowing spots and the heart.

No mob of the game's own spawns in a lair's ways or within 8 blocks of them: not by itself, not from spawners, not from structures. Sneak. Get to the heart and touch it.

## The raid

The heart thumps, the lair wakes, a bar with the lair's heart shows at the top of the screen, and a while later the first wave comes: ticks let out of the nests one after another, three in the first wave and one more in each next one (half as many again for each extra player), at most 7 out at once. When the wave's last tick is out, a crack opens down one of the tentacles, its glowing spots in a column, the top one lit. Break the lit one with a pickaxe and the next lights below: top to bottom. It takes an iron pickaxe or better; a wooden or stone one only glances off (a knock and some dust). The ticks crawl to the crack and mend it point by point from the bottom up, and at last shut it, so kill them or be faster. The bottom spot gone, the tentacle breaks away and dies into stone, and the next wave comes. A wave a tentacle, and when the last one is gone, the node falls out. Nothing goes on while you wait but the ticks already out, and one more now and then while a crack stands open. The heart beats faster and its light grows brighter with every tentacle. While the raid is on, no other creature comes within 48 blocks.

Take the node and run. The lair closes behind you from its deepest part outward like an avalanche, a little faster than you walk, so sprint: a rumble at your back, dust from the ceiling, the screen shaking once it's within 12 blocks. The veins pulse toward the way out. Don't stop: whoever it catches goes into the trial (and if you were carrying the node and you win, it's yours again at home, and the lair is shut for good). If the lair is shut for good by then, they come home at its mouth on the surface, not in the rock.

Out alive: the lair is shut for good, and no creature rises within 96 blocks of it for 10 days. The node is yours (it's a trap now, more on that below). It won't give a second one: a lair comes alive again after 10 days only if its node went back into the ground. A teleport won't carry the node out, it stays with the creature.

While the lair is alive, its heart's cave mends itself: whatever you break there comes back. So does the floor under the main nest of each other cave (the tulip of flesh in its middle) and right round it. Die in the raid and everything you carried goes into the belly, nothing stays for a run back, and the lair gets stronger: bigger waves and one more tentacle next time.

## The trial

Not everything ends in the hollow. You go into the trial when:

- a huge creature takes you (itself or with its police), if it didn't gather in a frenzy from shards you threw and no other players are about (with them, see "The pack");
- you throw eight shards in a row (the ritual, more on that below);
- a lair under the ground closes on you;
- you walk into the middle of a lair's pool and stand there.

It's three places one after another: the wasteland, the Depth and the Ebb. Where you were taken, a pool of black oil stays in the world.

The rules there are harsh. Being taken (by the wave, by the creature of the Depth, by the oil, or drowning) is a real death, with its own death message: you respawn at your spawn point, and what you carried goes into the creature's belly (unless `keepInventory` is on); on your next run it waits for you there, right after the Depth. A totem of undying still saves you: it's spent as usual and puts you back at the start of the place you were in. Whatever you drop there sinks and goes into the belly too. Your hunger stays full the whole way, so you can always sprint. If you leave the game in the middle, you come back at home, but the run counts as lost.

## The wasteland

A silent pale plain under a soft blue sky. You wander. After 30 seconds, or once you've walked 40 blocks from where you arrived, a wave of the creature's hills comes out of the haze behind you, its blocks always changing, and far ahead a lit hole forms: a ragged funnel going down almost to the bottom of the world, a pillar of light over it, and around it a wide shallow pool of black oil spreading out. Run for it and into the oil: its inner part gives way under you and you sink into the deep black water.

- Don't stop and don't turn back. The wave is slower than it looks: keep sprinting and jumping and it never reaches you, and a lost second or two won't doom you.
- Sleeping hills rise from the plain as the wave appears: three on the way (the first almost on the straight line to the light, the others further to the sides, always a way between them) and three on the sides. They breathe slowly, and a dark stain on the ground shows how far each one reaches. Come within it (some 9 to 11 blocks from its middle) and it wakes: it shudders for about a second, then throws itself up to 8 blocks toward where you'll be if you don't turn, and its ground catches you just like the wave. Turn sharply and it misses. A woken hill stays where it fell, and the wave swallows it later.
- When the wave reaches the pool, it closes round it in a ring. Whoever is outside the ring then (flown off, pearled away) is taken by the oil coming along the ground, and so is whoever stands on the beach inside it and not in the oil.
- Pieces of your own world flicker at the sides as you run: six chunks from around where you were taken, with everything that stood on them, upside down, jerking. You'll never get to them.
- Ender pearls don't help: one that lands anywhere but in the oil is eaten by a small hill of ground rising under it, with no teleport. One that lands in the oil works as usual.
- Whatever you drop sinks into the ground and goes into the belly. Blocks you break there are just eaten.

## The Depth

Under the oil there's water with no bottom and no sky. A lamp floats lit a few blocks in front of you: swim to it and take it, it's the only light you'll have (it shines from either hand). For the first moments the Depth keeps you breathing. Then a creature too big to ever see whole comes out of the dark beside you: a body of shifting blocks that slides past, opens one eye on you and goes back into the dark. You can hold R to skip that scene; a small button in the corner fills while you hold it.

Then the route lights up: lamps hanging on a rope, and along it 7 shelters, small rough dark shells with a pocket of air for one (2 by 2 blocks, a lamp in its roof), got into from below. Each leg is 10–13 seconds of sprint-swimming, and you have 15 seconds of air. The route wanders a little to the sides and up and down, but it never doubles back. Once you reach the first shelter, the creature sets off after you from beyond the fog behind, at one pace the whole way: about 2.9 blocks a second (3 on Hard and Nightmare) against your 3.9 of sprint-swimming. You only gain on it while you sprint-swim; swim without sprinting and it catches you. It never stops, not even while you breathe: from the pocket you see it coming on. Sprint-swim from shelter to shelter and you'll have a few seconds in each to breathe before it reaches the shelter's mouth (6 on Calm, 4.5 on Normal, 4 on Hard and Nightmare); swim slower and you'll have less. Stay longer and it swallows the shelter with you in it. It swallows every shelter its head reaches, and its maw snaps shut on whoever gets 8 blocks past its teeth: a little inside them you can still swim out. Breathe only as long as you need: the longer you stay, the nearer it is when you leave, and toward the end it may already be waiting at the mouth.

Don't swim up. Your body is used to the depth you've been at: it follows you down at once, but up only at a block a second, and never more than 8 blocks over the highest point of the route. Rise faster or higher than that and you get the bends: the edges of the screen go red with veins, your ears ring, your heart pounds, and once it's full, it hurts. Go 30 blocks above the route and the Depth takes you from below.

The route ends at a huge wall of rough dark stone with a hole one block wide, faintly lit from inside, in a broken opening: the rock round it knocked out, rubble at its edge, glow lichen and vine. Water snow drifts into the hole, and for whoever has never swum into it and stays at the wall 5 seconds, a mark lights at it. Behind it:

- The lamp room: a small cave with a shallow pool and air over it. In the barrel on a rock shelf at its side is the Ultraviolet Lamp. Take it. From the moment you come in, the dark spreads over the room to the far tunnel's mouth in 11 seconds (6 on Hard and Nightmare): time to look round once. The way on goes down a hole in the pool's floor at the far end.
- The tunnels: one block wide and one high, flooded, about 170 blocks long (some 45 seconds of sprint-swimming), winding gently up, down and sideways. Air pockets, small rough chambers over the way up a neck one block high with room for your head and a faint light: the first about 15 blocks in, then every 30 to 40. Forks a few blocks before some pockets: the way is the branch where you can make out the pocket's light, the other is a notch one block deep where an oil may lie. Loops, where the tunnel comes back close to itself.
- The oil: a body of black oil some 20 blocks long. Its head always takes the quickest way to you at 2.8 blocks a second (your sprint-swimming makes about 3.3 in these tunnels). Rock one block thick between two tunnels costs it half a second, two blocks two and a half, three it can't take; rock it once turned to oil stays open. So at the loops it comes through the rock. It keeps a breath behind you. While your head is in a pocket's air it never stays still: it sways under the pocket's neck from side to side and up and down, and waits 6 seconds on Calm, 4.5 on Normal, 4 on Hard and Nightmare. It turns toward you with a build-up, not at once. It takes whoever is within about a block of its head.
- The ultraviolet holds it back. Hold attack with the lamp in hand to shine it: while it's lit, the oil draws back at 2.6 blocks a second (2 on Hard). A full charge is 5 seconds of light (3.2 on Hard), shown by a bar on its slot; hold use to wind it back, a second of winding for a second of light, and you swim slower meanwhile. A full charge buys you a crossing or a few blocks, never safety. Your plain lamp flickers and dims the closer the oil is: when it does, turn and shine. In two places (three on Hard and Nightmare) an oil also comes out of a fork's side way to meet you and shuts the tunnel for a few blocks, wall to wall. Keep the light on it: it goes back into its side way and stays there while the light is on the fork; let go before you reach the fork and it comes out again. It never comes out on top of you: once you're at the fork, it waits till you're past. On Calm and Normal such places are only where the tunnel runs straight; on Hard and Nightmare also at turns, where the way goes off aside past the oil you drove back. The first time such an oil shuts your way and you've never yet shone the ultraviolet, time slows to a stop as in an action game: the oil, the pursuer, the specks in the water and you. You can only turn your view a little, and the screen says which key to hold. Hold it and time eases back, the ultraviolet driving the oil back at once, and that oil stays back till you're through the fork. It happens once; in multiplayer nothing stops for anyone else.
- At the end the tunnel comes up a short shaft into a cave with air. A stair of six steps climbs out of it, and as you climb, the oil closes over your eyes.

These Depth numbers follow the mod's difficulty: Calm and Normal play the same, Hard and Nightmare are harder.

## The Ebb

The creature gives back what it couldn't digest. You come up a stair onto the shore of a calm pool of oil, with a light hanging over the abyss in its middle.

- Your things lie in caches around you: stains of oil on the ground, one of your things standing half out of each. Step onto a stain and the oil gives up the rest one after another: everything of yours it swallowed. Three more stains hold what earlier victims carried.
- The mobs it swallowed rise out of the oil along the shore one after another and stay about it, harmless and unharmed: mobs with a name, tamed ones with an owner, villagers and other traders (a modpack can add more with the tag `#tremor:belly_keeps`). A world's belly holds at most 64 mobs and 256 stacks of things, and the oldest go first when it's full.
- You get a Rope from the Depth with three uses (a bar shows what's left). Use it on a mob and the oil takes it: it'll come home with you. Anywhere else the rope does nothing, and it stays behind when you leave.
- Walk into the light to go home. The screen goes black, and you're back where you were taken: the oil spreads over the ground, you rise out of it, then the mobs you tied one after another at its rim, and the stain draws back.

A win cleans the place: the pool draws back, and for 3 days no creature rises within 160 blocks of it, and one that comes that near sinks away.

## The pool and its lair

If the trial killed you (or you left mid-run), the pool where you were taken doesn't go away. It grows into a lair through four stages of a Minecraft day each:

1. The pool spreads and becomes a way back into the trial.
2. From the second stage the ground sinks into a crater, dug wider and deeper at each stage (at the end its radius is 8 blocks and it's 8 deep), and the earth lies round its rim in a few uneven heaps with gaps between them (up to 5 high), which show a lair from far off. Creatures rise out of its black, one every 40 seconds while a player is within 96 blocks, and calm creatures within 96 blocks wander to it and keep around it.
3. More of them gather, up to 3 at the end.
4. Full-grown: a huge one keeps to its middle and doesn't split there.

The black reaches about 28 blocks at its longest tongues: the oil itself in the middle, the ground soaked dark around it, only damp toward the edge. Plants in it wither.

The deep middle of its pool is the way back: a player whose feet sink 2 blocks under its surface is taken into the trial. Walk into the middle and stop; walking along its shallow edge or sprinting across doesn't take you. Only a win of a run that started there, or coming home from a won run onto its stain, ends the lair: its oil is put back, its stain draws back, its creatures scatter, the place is cleaned. The crater stays as the land now is. One the trial takes within 35 blocks of a living pool's or lair's middle goes through it, as from its stain itself: no new pool spreads beside a living one.

A world holds at most 100 such lairs at once (`lair.lairsAtOnce`). Past that, by default a death leaves no new lair; `lair.pastLimit` can make the oldest one end instead. If you don't want them at all, there's `lair.enabled`.

## Shards and what they make

You get a shard for a broken heart.

- Seismograph: a shard, 3 copper ingots and redstone. Its needle points at the creature within 64 blocks and shakes harder the angrier it is. With no creature near, it points to the nearest known lair; with no lair either, it turns slowly.
- Geophone: a shard, an amethyst shard, 2 redstone and 3 cobbled deepslate. A block that gives a redstone signal (1 to 15), the stronger the closer the creature is, within 32 blocks; a comparator next to it shows its mood. Its needle sweeps while it hears something. Wire it to a lamp or a bell and you'll know when the creature is near.
- Muffled Steps: a book, 2 shards, 2 diamonds, an amethyst shard and any wool give an enchanted book. Put it on boots with an anvil: steps and landings are 5 times quieter.
- Resonant helmet: any helmet, 2 shards and 2 amethyst shards. It stays the helmet it was: its enchantments, trim, name and wear carry over. In a lair it shows a tick opening its heart as it strikes, the moment a blow kills it.
- Echo helmet: any helmet, a resonant one too, with eight nests' hearts around it on a crafting table; its enchantments, trim, name and wear carry over. Press X (changed in the controls): the helmet itself stays silent, and for 7 seconds you hear the world as the creature does. Press it again before they are over, and the helmet clicks and the 7 seconds start anew. The click is a noise about as loud as a door: it shows you what is far around you, and the creature where you are. Each press wears the helmet a little.
- Hushing charm: an echo shard, 2 shards, an amethyst shard and any wool. Use it and it takes two marks off.

Resonance arrows need no shard: 8 arrows around an amethyst shard give 8. One rings as it flies and bursts into a pulse where it hits: it destroys the listeners and stalactite crawlers around, soaks up a listener's signal and kills a lair's ticks. A miss into a block rings loud through the ground (18, louder than a door) and may bring the creature. A player or a mob an arrow struck rings with every step for 7 seconds, even sneaking: hearing such a player, the creature goes straight to the top of its anger, and such a mob it goes for and takes. As it grows the arrow angers it as much, but draws it less and less.

Never throw a shard on the ground. Nobody can pick it back up: where it fell, a little mound rises and takes it in a second and a half. And the creature of that area (or a new one that crawls out about 24 blocks from you) goes into a frenzy and comes straight for you, 4.5 times faster than when it hunts and much taller. If it gets to you, the Awakening starts almost at once, you won't have time to run, and the hollow will be a nightmare one: only 30 seconds, the heart further away, the walls close four times faster and with no pause, the ground softens faster, there's no way out through the edge, a victory gives no shard, and a defeat kills you and takes everything you had. If it hasn't reached you in 90 seconds, the frenzy dies down. Several shards thrown in a row (fewer than eight) call as many creatures, but no more than four: they flow together on the way into one, and the hollow has as many hearts as merged. Even a huge one of four takes you into the hollow, not the trial.

If you die with shards in your inventory, the ground takes them right away too.

And eight shards thrown in a row, each within a second and a half of the one before, call a horde. Nothing attacks you while you throw. Then the oil wells up under your feet and holds you: you can't walk or jump, only look around. The world goes silent. Far around you a multitude of creatures rises all at once and comes straight in, flowing together as they close, until in front of you they become one huge one. It comes over you, and you're in the trial. Once called, it can't be put off or got out of.

## The trap: thumper and node

The node you carry out of a lair is a trap for creatures. It works with a thumper: 6 polished deepslate, a piston, a copper ingot and an iron block.

- A thumper strikes the ground every 2 seconds while it has a redstone signal. Every blow is loud, heard even by a calm creature, so the creatures around come to it. Beating on without a break for over 3 minutes, it starts calling new ones: one every 2 minutes, 28 to 40 blocks from it, so leaving it on for long is dangerous.
- Set the node in the ground and the thumper on it. When a creature presses against the node (within 2.5 blocks of it), a blow passes through it and pulls it in: its hill sinks into the node over 2.5 seconds and it's gone. A merged one loses one creature per blow; a huge one breaks the thumper instead.
- A node holds 8. The fuller, the faster it beats, oil and cracks creep over the ground around it, and a comparator reads how full it is.
- The ninth doesn't fit, and the node is torn apart. It draws all its oil back in, goes quiet and beats nine times, and with every beat it gets darker around you. On the ninth the ground splits into a rift, up to 150 blocks long and at least 32 deep, so stand well back. Under an open sky the whole sky then lights up, and something big comes down out of it to have a look at you. After that everything the node held comes up by the rift, angry. Once it has started beating, you can't dig it out.
- Broken, it lets out everything it holds, and they come out angry. Silk Touch digs it out whole, with them inside. Carry a nearly full one and it hums, and creatures hear whoever carries it; die with it and it bursts right there.

## Main nests and the lair's vine

The black vine grown over the rock round a lair is the creature's flesh too, but half dead: shears don't take it, while the lair lives or after it's shut. Over time the vine round a shut lair fades away. Lair Vine comes only from a living main nest, the tulip of flesh in the middle of each cave but the heart's (one whose heart was struck to death gives none till it grows back, a game day later, while its lair lives): its strands creep out to whatever it hears, up to three at once, each to its own sound (a sound within 5 blocks of where one already out is going sends that one on). Cut a strand where it lies with shears (right-click it) and the part beyond the cut drops one Lair Vine for every 3.5 blocks of it, 6 from a full strand of 20 blocks. Each strand is cut and grows back on its own. A cut strand grows back 3.5 blocks a minute, whole again in about six minutes, and till then it reaches only as far as it has grown.

A strand that reaches you takes you by the legs, drags you to its nest and hangs you head down by three tentacles. Cut them: how many strikes a tentacle takes depends on how hard you hit, as with a mob: one full swing of an iron sword, shears or an axe cuts one, a wooden sword two, a bare hand six, and a swing that hasn't come back counts for less. Hung, you strike only those tentacles, never the nest's heart. Once the last one is cut you drop, and as you get up the nest flinches for a second and a half, its tulip still open: strike its heart then (it flinches so at most once in 10 seconds). While it holds someone, every blow at its heart by anyone else squeezes the one held for half a heart, the tentacles tightening: kill it fast at their cost, or cut them free first. The strand dragging someone to its nest can be cut on the way by anyone else: three full swings of an iron sword, two of a diamond or netherite one or an axe, four of a wooden one, one of shears, seven of a bare hand. Hung, you see the world upside down along with your body, while the mouse works as always (to turn it off: `effects.hangUpsideDown`). A body a nest drags or holds wakes the tick nests only if someone else is in the lair; alone, only the tentacles and the snakes deal with you. Having let someone go, a nest hears nothing for 10 seconds and doesn't take that player.

While the cup is open, three snakes of lumps of flesh rise from it and sway. Now and then each strikes whoever the nest holds, or whoever struck its heart or a snake in the last 10 seconds and stands no more than 4.2 blocks from its root: it rears back with its head swollen and glowing, lunges at where you stood and draws back. Whoever got away by then is missed, and a shield holds its lunge. It hits like a tick's bite, an angry nest up to half as hard again. A blow at its glowing head while it rears back parries it: the lunge is broken, and for 2 seconds it doesn't dodge. At rest a snake now and then dodges a blow, and it's cut like a tentacle, only tougher: three full swings of an iron sword or shears, two of a netherite sword or an axe, four of a wooden one. One cut off grows back in 20 seconds while the cup is open.

While a lair closes after its raid, the nests' strands don't drag but only cling to your legs: you walk at a third of your pace until you're 3 blocks from where it caught you or cut the strand (two full swings of an iron sword, three of a wooden or stone one, one of shears, four of a bare hand).

The tulip is a slim cup with its heart at the bottom, and it breathes: on the in-breath its petals clench into a bud and it hears even a sneaking step right by it; on the out-breath their tips part into a mouth and it hears no sneaking step at all. Come up sneaking on the out-breaths, freeze on the in-breaths, stand up at its rim and look down: when the mouth opens under you, aim at the heart and hold attack or use. Your hand goes down into the bud, takes hold of the heart and tears it out in about a second, and the nest dies. With something in your main hand, the other one goes in. Let go of the key early and the heart slips back, and the nest gets a little angrier. Start too late in the out-breath and the petals shut on your arm: they squeeze it for half a heart a second, and after three seconds a strand takes you by the legs. Strike the petals to break free (three full swings of an iron sword, three blows of a bare hand, one of shears); another player can do it for you. An angered nest barely opens its mouth, none at all if it heard you walk: wait till it calms. A blow on its petals it hears right by it.

Tear a heart out, and for the next 10 seconds you hear the world the way the creature does. Your eyes go dark, and you see only what a sound has reached: a wave runs out from a step, a blow or a voice, and whatever it touches shows out of the dark for a moment. Your own pulse lights about five blocks around you. Whoever makes a noise shows red, even through a wall. The lair's flesh is red too: far off behind the rock its heart is beating, and it shows you which way to go.

The first heart of each nest is yours to keep: your hand takes it away whole. Eight of them make an echo helmet. The heart of a nest that has grown back dries up and crumbles in your hand, so one lair gives four at most.

Set it on any face, like glow lichen. Once set, it grows out from its middle in thin long strands, as in the lair: along the floor, up walls, over edges and down sides, never through a block; its middle is filled with thin strands. The strands lie on carpets, pressure plates, slabs and stairs, climb the posts of fences and walls, and go onto doors and trapdoors only at their hinges, on both sides, turning with the panel (elsewhere they pass them as through air). Under tall grass, flowers, large ferns and ripe wheat they lie on the ground. Two lying close braid together. You walk through it and it breaks at once; shears give the vine back, a hand doesn't. Water doesn't wash it away. Broken, it doesn't vanish at once but dies back over a second and a half, from the tips to the middle. Put or take away a block in its way, and only the strands that touched it grow anew.

Lay it by a trap node (its strands within a block and a half of the node), and the node's beats run along it: the fuller the node, the more often and the brighter. A beat passes on to the next vine too if their strands come that close, so you can carry a node's pulse wherever you like. An empty node sends nothing; by a full one the vine smoulders dull red between beats too, so you see from afar that it's time. It gives no redstone signal: it's only for the eyes.

## The mod's blocks

Besides the geophone, the thumper and the node (above), these are the blocks you'll run into. None of them is crafted.

- Heart Node: the hollow's heart. Breaking it is the victory; anywhere else it's just a block.
- Mire: the hollow's soft ground, mud you sink into that holds you like a weak cobweb.
- Quicksand: the ground of an ambush. It looks like the block it was, and gives way and holds the same way.
- Rubble Cache: rubble with things in it, on a crater's bottom and in a lair's pockets. It breaks like gravel (a shovel is faster) and spills what it holds; it doesn't fall, pistons don't move it, and one open to the air glints faintly now and then.
- Oil, Oil Bed, Oil Mass: the creature's black oil, in its pools, the wasteland and the Depth. A shallow pool is slow to wade and quick to cross hopping.
- Oiled Stone: rock soaked in oil, in lairs. Steps on it thud wetly.
- Wasteland Ground (pale, soaked, wet, dried) and its layers: the wasteland's ground.
- Lair Vein and Lair Heart: the creature's flesh grown into the stone round a lair's heart, flashing with every beat, and the heart itself. The heart can't be broken or carried off, only touched; at the raid's end it comes loose as the node.
- Hollow Ear: the ear on the hollow's floor (break it and it dies).

## Advancements

17 of them, in a tab of their own. Their descriptions are hints too. What gives each:

- Tremor: a creature comes near enough to hear or see its hill.
- The Hollow: get into the hollow.
- Tremor Shard: get a shard.
- A Pulse Not Yours: get a resonant helmet.
- The Horde Answers: call the ritual.
- Hush, They Sleep: walk into a living lair.
- Pruning: get Lair Vine.
- The Lair Wakes: be in a lair when its raid begins.
- The Grip Loosens: be in the raid when a tentacle tears away.
- Don't Look Back: take a lair's node.
- Out Alive: get out of the lair with its node.
- The Hunter Hunted: be within 48 blocks of a node under a thumper when it catches a creature.
- The Lair Closes: a lair closes on you and the trial takes you.
- The Wasteland: the trial takes you, any way.
- Down into the Depth: reach the Depth.
- The Ebb: reach the Ebb.
- The Ninth Wave: be within 150 blocks of a full node when it pulls in a ninth creature and bursts. This is the end of the mod, for now.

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
| The creature's growth | no further than level 2 (the Awakening's circle by the real level) | up to level 4 | up to level 4 | up to level 4 |

To turn the whole mod off (for example on a server, or in a modpack until the right quest), there's the game rule `doTremor`: `/gamerule doTremor false` or `/tremor system off`. The creatures disappear, Awakenings are called off, and nothing of the mod runs until you turn it back on.

## With other players

Install it on the server and for every player. Each part of the world where players are can have its own creature. Everyone nearby sees the mound, the ripples and the Awakening, but the hollow is per player: only the one taken gets in. It can take several of you at once, each into their own. The trial too: everyone taken runs their own, at the same time. Several of you can call the ritual at once, even side by side: a shard counts for whoever threw it, and each of you gets their own horde. A lair can be raided together: the ticks go for all of you, everyone's blows count, and the node goes home with whoever carried it out. When a creature hears several players, it acts as a pack: it calls more creatures to each one running far from the others, and takes one, spending only part of itself on them (see "The pack"). A creature has the growth level of whoever it hunts.

## Settings for your PC

In `config/tremor-client.toml`: `render.quality` (LOW / MEDIUM / HIGH) for weaker PCs and `render.style`: BLOCKS (the blocks themselves move) or WARP (a smooth hill).

Also there: `effects.spotHints` (hints at the very spot: where to strike and with what, a ring of a segment per strike round the tool you carry nearest to hand; at a trap, what to throw onto it; at a way that shuts while it hears, your own sneak key; a mark on what to take or where to go (the node at a lair heart's foot, the twins' other heart, the Depth's floating lamp, and in your first Depth, if you are lost, the air pocket to swim to, the barrel with the lamp and the stairs out of its cave); shown the first time you meet a thing, and again if you stand by it a while doing nothing (the lit point at a lair's heart to everyone in the lair once nobody has struck it for 15 seconds); once you have done a thing it no longer shows at first sight, remembered for each player across games; on by default), `effects.hints` (short hints over the hotbar the first time you meet the hollow, a lair's raid and its escape; off by default), `effects.hangUpsideDown` (the view turns upside down while a main nest holds you head down; off keeps it upright), `effects.skipButton` (the button shown while you can skip the Depth's scene; the R key works without it), `effects.hollowSigns` (off: the hollow as before 2.0, the whole ground moving with each beat), `effects.vineReach` (how far the strands of a vine you set crawl out, 6 blocks; 0 is its own face only), `effects.vineDistance` (how far a vine you set is drawn, 48 blocks) and `render.depthCreatureDistance` (how far the Depth's creature is drawn; nearer for weaker PCs).
