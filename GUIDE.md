# Tremor: how it all works

English · [Русский](GUIDE.ru.md)

Everything the mod does, in plain words. The numbers here are the defaults: almost all of them can be changed in the config, and the difficulty also multiplies most of them (table at the end).

## Where and when it shows up

It appears by itself near players, 40–80 blocks away, somewhere in view or on your way.

Every 30 seconds there's a roll for each player. The base chance is 4%, and it grows in a cave (x2.5), in the dark (x2), deep underground (x1.5) and at night under the open sky (x2). These multiply, so on the surface in daylight it's about once every 10–15 minutes, and in a dark cave it's a couple of minutes.

It doesn't appear in the first minute after you join or change dimension, or within 32 blocks of the world spawn or of players' beds and respawn anchors.

On Peaceful there are none at all: they don't come by themselves, nothing calls them up, lairs don't wake for a raid, and whatever was around when you switched sinks into the ground. A thrown shard is just an item then. If you want them on Peaceful too, there's `spawn.allowPeaceful`.

In the config you can make it appear only in real caves the sky's light doesn't reach (`spawn.undergroundOnly`), and/or only where it's dark enough for hostile mobs (`spawn.darkOnly`). Both are off by default. And `movement.cavesOnly` makes it never come to the surface at all: it doesn't crawl where the sky's light reaches, appears only in caves and leaves alone anyone standing under the open sky. It only works in dimensions with a sky, the Nether isn't affected.

There can be several around at once, even right next to each other: at most 4 in a dimension come by themselves. Two that hunt the same player don't keep apart anymore, they merge (more on that below). If you want them spread out as before 2.0, there's `spawn.distanceBetween` (how far apart they appear) and `spawn.giveWayDistance` (closer than that, the calmer one sinks into the ground), both off by default.

Two more switches, both off by default. `spawn.horror`: horror mode, it comes three times as often. `spawn.smoothStart`: in a young world it comes by itself only near the bottom of the world, and that height rises 16 blocks a day until on day 7 it comes anywhere. Above that height you only get signs of it: a low rumble from below and, once it's near, the ground trembling underfoot. And what it hears from up there reaches it three times quieter, so only a lot of noise draws it up.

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

If it runs into you while hunting (or at its peak), it hits: about 2 hearts, and it knocks you back, which makes you make a sound. Animals and monsters it runs into get pulled under the ground and die. Only those that matter to someone stay alive in its belly: mobs with a name, tamed ones and villagers. To keep it off some mobs, you can list them in the config in `contact.spareMobs`, for example `["minecraft:villager", "minecraft:wolf"]`, or whole groups by tag, for example `"#minecraft:raiders"`. And `contact.spareTamed` protects every tamed pet from any mod. Or turn it off altogether (`contact.devourMobs`).

Items lying on the ground get pulled under too when it crawls over them (when it isn't calm). They go into its belly, and the only way to get them back is the end of the trial (below). It only leaves alone things the mod itself gave back to a player, after the hollow for example: those never despawn either. This can be turned off in the config (`contact.devourItems`). It doesn't spare what you drop when you die either; if you'd rather it gave you time to come back for your stuff, set `contact.spareDeathDropsSeconds`: for that many seconds after a death it leaves those items alone (0 by default).

## Its rings and its call

The rings it sends while it listens aren't just for show. A ring runs over the ground for up to 32 blocks, and whoever stands on the ground where it passes gives an echo back: a player clearly, a mob faintly. If it found you, something knocks from below and your screen jolts, and now it knows where you are. It doesn't see you in the air at that moment (a jump), in water, or on wool or a carpet. While the rings find nobody and it hears nothing, it sends up to three in a row.

If it hunts for 45 seconds in a row and catches nobody, it calls. It stops for a second, a long low rumble, one wide slow ring over the ground, and another creature comes: the nearest one around, or a new one rises somewhere behind you. It catches up with the first and flows into it on the move. After as long again it calls again, until it's huge. The count only runs while it hears something: go quiet for 8 seconds and it stops.

## Merging and the huge ones

Two creatures hunting the same player go to each other and flow together into one: the heavier one grows, the other crawls into it and shrinks to nothing. The merged one has a bigger hill and reaches farther, and it can take up to nine. When it has been calm for a while, it splits again.

From four merged on, it's huge. A huge one doesn't fit into places much narrower than its hill, so it doesn't go there itself: it sends out small creatures, its police. They come out of its hill when it lost you, or when you're somewhere it can't get to, and comb the ground around it, each its own way. They hear and hunt like any creature. Calm, they crawl back and flow into it.

A police that reaches you doesn't start an Awakening. A hill rises under you and holds you, the screen goes dark, and you're in front of the huge one, held halfway in the ground. It crawls straight at you. And a huge one doesn't take you into the hollow: it takes you into the trial.

## Sleuths

A huge one that lost you also scatters sleuths around where it last heard you, a hundred or so within 32 blocks: points of dust that crawl over floors, walls and ceilings, the ground bulging slightly over each one. If one gets under your feet (sneaking or standing still doesn't help) or one on a wall or a ceiling touches you, it squeaks, bursts into dust, and the huge one knows the place: its police come there. Watch your feet.

## Ambush

When it's wary or hunting and senses a player walking towards it who can't see it, it may lie in wait instead (about a third of the time). It spreads into a wide, low mound under the floor and breathes. It only does this where there are at least four blocks of earth or stone under the floor.

Step on it and the ground turns into quicksand. You have about 2 seconds to get out onto solid ground. After that it holds you tight, and in about 5 seconds it pulls you straight into the hollow.

If you dig up the spot where it lies in wait, it goes into a rage and comes for whoever dug. If you got out of the quicksand in time, it starts hunting. It waits for up to 40 seconds and can lie in wait again after 90.

## Listeners and stalactite crawlers

Where a hunting creature searched and found nobody, it may leave one to three listeners: small still mounds, like a baby monitor. Each one listens around it, and when it hears you (or something lands near it), it sends a signal along the ground to its creature, a small fast bump you can see go. Once it gets there, the creature heard you where you were. A listener breathes now and then and puffs a little dust, so you can spot it. Wool or a carpet over it makes it deaf, wool or a carpet in the signal's way soaks it up, a gap in the ground loses it, and breaking the block it sits in kills it. It sinks away after 4 minutes, or along with its creature.

Stalactite crawlers are something else, not the creature: they hang on the ceilings of dark caves, nearly flat, breathing. One that hears you creeps along the ceiling until it's over you, crackles for a moment (you can still jump away) and drops stalactites: they hit hard (3 hearts), knock you away and break through a block or two where they land, and it drops one more each time it tries. Then it hangs there bulging for a while, easy to see. Light drives it off: it never goes onto a lit ceiling and sinks into the rock where a light comes on, so a lit mine is safe. Breaking the block it's in kills it.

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
- The creature's web lies over the passages, thicker near a heart, and every beat runs out along the passages from the heart. Walk against the beats.
- To break the heart, break the block: a pickaxe is faster, but you can do it by hand.
- If several creatures had merged into the one that took you, there are as many hearts as creatures, up to four, each at the end of its own way in a different end of the hollow, and you have to break them all. Every heart you break while others are left adds time (the bar fills up a little) and gives you its shard right away. Small hearts next to the bar show how many are left, and the beats come from each of them in turn.
- After 10 seconds the edges start closing in. The more noise you make, the faster. They stop a few blocks from where you arrived, and the way to the node always stays open.
- Don't stand still. After 3 seconds in one spot the ground under you softens and starts pulling you in; stay on it for 10 seconds and the ground swallows you. Step off and it sets again.
- You can dig, but it's very slow there.
- There's a ceiling over you, so you can't escape over the top.
- The coordinates in F3 won't help you there: random characters flicker in their place, and now and then something readable comes through. The same during the Awakening, while you're being pulled in, and in the trial.

There's one more way out: a narrow tunnel that starts a few blocks from where you arrived (or right at your feet, if there's no way to walk to it) and leads to the edge. It isn't marked in any way. You only see the light at its end once you're already in it, and when the walls close in, it's just a dark hole in one of them. Only the dust knows: it drifts toward it on a faint draught.

## On the way to the heart

The hollow doesn't just let you walk to the heart. There's one thing on the way for every mark you have (up to five), plus one for every extra heart. Whatever blocks the way is tied by a thick cord to what opens it: follow the cord. What you may meet:

- A passage overgrown with flesh, a plug across it. A cord runs back along the wall to a boil: a few blows burst it, and the plug withers open.
- A membrane over a short way through the rock. Two cuts with a sword or an axe and the way is shorter. Without a blade, take the long way round.
- A mouth in the floor. Step on it and it bites hard. Throw any thing onto it and it snaps shut for good, and if a plug ahead is tied to it, the plug opens. What you threw goes into its belly.
- An ear on the floor, and a throat of flesh ahead. Any step that isn't sneaking (walking, running, jumping) and the throat closes, and opens again after a few seconds of quiet. Sneak through.
- An ear and a knot on the wall. Heard, the knot bursts and lets out ticks that bite for a while, then go under. Sneak, or break the ear first.
- A stalactite crawler on the vault of a hall over the way. It doesn't hear sneaking and hides from a torch.
- A heart held by tentacles from two boils on the walls. While they hold, the heart can't be broken: burst both boils.
- Twin hearts with a cord between them. Break one and you have about ten seconds to break the other, or the first grows back. The other one isn't always next to it: it may be behind a wall of flesh you break by hand, round an obstacle, or down a tunnel.

From the second mark there are also sleepers in the walls: a bulge of the wall breathing slowly. A step from a few blocks away makes it flinch, a step close or anything loud wakes it, and it swells across the way, shutting it for a few seconds. Sneaking is never heard.

From the first mark there are side pockets with things from the creature's belly, and from the fourth, the dark closes in around you when you make noise.

## How it ends

- You broke the heart — victory. You come back out where you were swallowed: a hill rises and lets you go, and there's a shard in your inventory.
- You got out through the tunnel at the edge — you're alive, you keep everything, and you come out a little away from where you were taken. But a crater forms in that place. The heart saves the place, the edge only saves you.
- Time ran out or the soft ground pulled you in — defeat. In the real world, where you were swallowed, a crater forms: an uneven funnel with steep walls, about 12 blocks in radius and 20 deep in the middle, caving in from the top down. On the surface it also takes everything standing over it, hills and trees too. By default you die, and your things end up in rubble caches scattered over the bottom of the crater, some of them buried. Your experience lies there too.

The crater takes everything: chests, furnaces, beds and everything else break and drop along with what they held. Only the rubble caches of an earlier crater stay whole: they sink to the new bottom with everything in them. It only leaves unbreakable blocks and blocks tagged `#tremor:protected`, and it doesn't let water or lava in. Spawn protection can be turned on in the config (`awakening.spawnProtection`). A totem of undying still saves you; `keepInventory` and the curse of vanishing work as usual. If the config says a defeat doesn't kill (`awakening.lethal`), or a totem saved you, you come out on the bottom of the crater alive and with all your things, but badly weakened: 1 health, blindness, nausea, weakness and slowness for half a minute, plus hunger, so you can't sprint until you eat.

## Marks

The creature learns you. Every time it takes you into the hollow, you get a mark ("The creature has learned your steps"), and the more you have, the harder your hollow: the heart farther, the walls faster, more things on the way. The marks are shown under the time bar and stay with you even after a death. A hushing charm takes two off. They can be turned off: `marks.enabled`.

## Lairs under the ground

Rare places deep under the ground, made with the world, in ground nobody has been to yet. On top you'll see a torn mouth in the ground with black around it, and above the caves the grass withers here and there, the ground sags, and black oil seeps down the walls of nearby caves. With no creature near, the seismograph points to the nearest lair's mouth.

Down the mouth is a long ragged descent and a string of caves joined by winding passages, dark, the oil thicker on the walls the deeper you go. Ticks sleep in nests on the floors, walls and ceilings: knots of the creature's web, breathing. A nest that hears you lets a tick out. Veins run from every nest through the passages to the last cave, the deepest and the largest, and there, in its one light, sits the lair's heart, held on its socket by tentacles. In a few dead-end pockets off the passages lie caches with what earlier victims carried.

A tick is a small creature. In the ground it's just a bump crawling your way; near you it comes up for a moment and bites. Its body is stone: a blow only kills it while its heart is open, which is while it strikes, and while it clings to a tentacle mending it. Then a full swing of a sword or an axe kills it (a fist glances off). The resonant helmet shows that moment; without it you strike blind. A resonance arrow kills the ticks around where it lands.

Sneak. Get to the heart and touch it.

## The raid

The heart thumps, the lair wakes, and a while later the first wave comes: ticks let out of the nests one after another. When the wave is over, a crack opens down one of the tentacles, its glowing spots in a column. Break them with a pickaxe, top to bottom: an iron pickaxe or better, a weaker one only glances off. The ticks crawl to the crack and mend it from the bottom up, so kill them or be faster. The last spot gone, the tentacle breaks away, and the next wave comes. A wave a tentacle, three or four of them, and when the last one is gone, the node falls out. While the raid is on, no other creature comes near.

Take the node and run. The lair closes behind you from its deepest part outward like an avalanche: a rumble at your back, dust from the ceiling, the screen shaking the closer it gets. The veins pulse toward the way out. Don't stop: whoever it catches goes into the trial (and if you were carrying the node and you win, it's yours again at home).

Out alive: the lair is shut for good, and no creature rises within 96 blocks of it for 10 days. The node is yours (it's a trap now, more on that below).

While the lair is alive, its heart's cave mends itself: whatever you break there comes back. Die in the raid and everything you carried goes into the belly, nothing stays for a run back, and the lair gets stronger: bigger waves and one more tentacle next time.

## The trial

Not everything ends in the hollow. You go into the trial when:

- a huge creature takes you (itself or with its police);
- you throw eight shards in a row (the ritual, more on that below);
- a lair under the ground closes on you;
- you walk into the middle of a lair's pool and stand there.

It's three places one after another: the wasteland, the Depth and the belly's shore. Where you were taken, a pool of black oil stays in the world.

The rules there are harsh. Being taken (by the wave, by the creature of the Depth, by the oil, or drowning) is a real death: what you carried goes into the creature's belly, and on your next run it waits for you in the lamp room. A totem of undying still saves you and puts you back at the start of the place you were in. Whatever you drop there sinks and goes into the belly too. Your hunger stays full the whole way, so you can always sprint. If you leave the game in the middle, you come back at home, but the run counts as lost.

## The wasteland

A silent plain under a soft sky, a different ground each time. You wander. Then a wave of the creature's hills comes out of the haze behind you, and far ahead a lit hole opens in a wide pool of black oil. Run for it and into the oil: its middle gives way under you and you sink.

- Don't stop and don't turn back. The wave takes whoever isn't in the oil.
- Sleeping hills stand on the way, three ahead and three on the sides, with a way between them. Come too close and one wakes: it shakes for a moment and throws itself where you'll be if you don't turn. Turn sharply.
- Pieces of your own world flicker at the sides as you run. You'll never get to them.
- Ender pearls don't help: the ground eats them, unless one lands in the oil.

## The Depth

Under the oil there's water with no bottom and no sky. A lamp floats lit in front of you: take it, it's the only light you'll have. Something lives in that water. It's too big to see whole. (You can hold R to skip that scene.)

Then the way goes on: lamps hanging on a rope, and along it shelters, small dark shells with air inside, got into from below. Each leg is 10–13 seconds of sprint-swimming, and you have 15 seconds of air. Breathe in a shelter and swim on, because once you reach the first shelter, the thing comes back along the route after you and swallows every shelter it reaches. Every second you spend breathing is ground you lose.

Don't swim up. Rise too fast or too high and you get the bends: the edges of the screen go red, your ears ring, your heart pounds, and then it hurts. Swim too far up and the Depth takes you from below.

The route ends at a huge wall with a lit hole one block wide. Behind it:

- The lamp room. In a barrel on a shelf by its pool is the Ultraviolet Lamp. Take it. If the trial killed you before, your things wait in barrels on the other side of the room, but the dark comes from there first, and every stack you take out is time it gains.
- The tunnels: one block wide, flooded, winding, about 45 seconds of sprint-swimming. Air pockets now and then, faintly lit, up a short neck. At a fork, the way is the one where you can make out the light of a pocket.
- The oil comes after you. It always takes the shortest way to you, through a block or two of rock if it has to, and lurks while you breathe. Only the ultraviolet holds it back: hold attack with the lamp in hand to shine it, hold use to wind its charge (you swim slower meanwhile). A full charge buys you a crossing or a few blocks, never safety. When your plain lamp starts to flicker, the oil is close. Sometimes the oil also lies across the way, and you have to shine it off.
- At the end a shaft goes up into a cave with air. Climb out, through the black.

## The belly's shore

The creature gives back what it couldn't digest. You come out on the shore of a calm pool of oil, with the light hanging over the abyss.

- Your things lie in caches around you: everything it swallowed of yours, and whatever you lost in the trial. A few more caches hold what earlier victims carried.
- The mobs it swallowed rise out of the oil along the shore and stay there, harmless: named and tamed ones and villagers.
- You get a Rope from the Depth with three uses. Use it on a mob and the oil takes it: it'll come home with you.
- Walk into the light to go home. You come back where you were taken, rising out of the oil, and the mobs you tied come up after you.

A win cleans the place: the pool draws back, and for 3 days no creature rises within 160 blocks of it.

## The pool and its lair

If the trial killed you, the pool where you were taken doesn't go away. It grows into a lair over four Minecraft days: the black spreads, the ground sinks into a crater with heaps of earth round its rim, plants wither, and creatures gather and keep around it. At the end a huge one sits in its middle and doesn't split there.

The deep middle of its pool is a way back into the trial: walk in and stop, and you sink. Only a win of a run that started there ends the lair: its oil goes, its creatures scatter, the place is cleaned. The crater stays.

A world holds at most 3 such lairs at once, and past that a death leaves none (`lair.maxLairs`, `lair.pastLimit`). If you don't want them at all, there's `lair.enabled`.

## Shards and what they make

You get a shard for a broken heart.

- Seismograph: a shard, 3 copper ingots and redstone. Its needle points at the creature within 64 blocks and shakes harder the angrier it is. With no creature near, it points to the nearest known lair; with no lair either, it turns slowly.
- Geophone: a shard, an amethyst shard, 2 redstone and 3 cobbled deepslate. A block that gives a redstone signal (1 to 15), the stronger the closer the creature is, within 32 blocks; a comparator next to it shows its mood. Its needle sweeps while it hears something. Wire it to a lamp or a bell and you'll know when the creature is near.
- Muffled Steps: a book, 2 shards, 2 diamonds, an amethyst shard and any wool give an enchanted book. Put it on boots with an anvil: steps and landings are 5 times quieter.
- Resonant helmet: an iron helmet, 2 shards and 2 amethyst shards. It guards as an iron helmet, and in a lair it shows a tick opening its heart as it strikes, the moment a blow kills it.
- Hushing charm: an echo shard, 2 shards, an amethyst shard and any wool. Use it and it takes two marks off.

Resonance arrows need no shard: 8 arrows around an amethyst shard give 8. One rings as it flies and bursts into a pulse where it hits: it destroys the listeners and stalactite crawlers around, soaks up a listener's signal and kills a lair's ticks. A miss into a block rings through the ground and may bring the creature.

Never throw a shard on the ground. Nobody can pick it back up: where it fell, a little mound rises and takes it in a second and a half. And the creature of that area (or a new one that crawls out about 24 blocks from you) goes into a frenzy and comes straight for you, 4.5 times faster than when it hunts and much taller. If it gets to you, the Awakening starts almost at once, you won't have time to run, and the hollow will be a nightmare one: only 30 seconds, the heart further away, the walls close four times faster and with no pause, the ground softens faster, there's no way out through the edge, a victory gives no shard, and a defeat kills you and takes everything you had. If it hasn't reached you in 90 seconds, the frenzy dies down.

If you die with shards in your inventory, the ground takes them right away too.

And eight shards thrown in a row, each within a second and a half of the one before, call a horde. Nothing attacks you while you throw. Then the oil wells up under your feet and holds you: you can't walk or jump, only look around. The world goes silent. Far around you a multitude of creatures rises all at once and comes straight in, flowing together as they close, until in front of you they become one huge one. It comes over you, and you're in the trial. Once called, it can't be put off or got out of.

## The trap: thumper and node

The node you carry out of a lair is a trap for creatures. It works with a thumper: 6 polished deepslate, a piston, a copper ingot and an iron block.

- A thumper strikes the ground while it has a redstone signal. Every blow is loud, so the creatures around hear it and come.
- Set the node in the ground and the thumper on it. When a creature presses against the node, a blow passes through it and pulls it in: its hill sinks into the node and it's gone. A merged one loses one creature per blow; a huge one breaks the thumper instead.
- A node holds 8. The fuller, the faster it beats, oil and cracks creep over the ground around it, and a comparator reads how full it is. Overfull, it bursts.
- Broken, it lets out everything it holds, and they come out angry. Silk Touch digs it out whole, with them inside. Carry a nearly full one and it hums, and creatures hear whoever carries it; die with it and it bursts right there.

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

Install it on the server and for every player. Each part of the world where players are can have its own creature. Everyone nearby sees the mound, the ripples and the Awakening, but the hollow is per player: only one gets in. The trial too: everyone taken runs their own, at the same time. A lair can be raided together: the ticks go for all of you, everyone's blows count, and the node goes home with whoever carried it out.

## Settings for your PC

In `config/tremor-client.toml`: `render.quality` (LOW / MEDIUM / HIGH) for weaker PCs and `render.style`: BLOCKS (the blocks themselves move) or WARP (a smooth hill).

Also there: `effects.hints` (short hints over the hotbar the first time you meet the hollow, a lair's raid and its escape; off by default), `effects.skipButton` (the button shown while you can skip the Depth's scene; the R key works without it), `effects.hollowSigns` (off: the hollow as before 2.0, the whole ground moving with each beat) and `render.depthCreatureDistance` (how far the Depth's creature is drawn; nearer for weaker PCs).
