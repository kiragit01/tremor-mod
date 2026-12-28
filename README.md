# Tremor

English · [Русский](README.ru.md)

A Minecraft mod about a creature that lives under the ground. You never see the thing itself, only how it moves. It can crawl over any surface at any angle (ceilings, walls, floors, pillars). It reacts to sound, a bit like the Warden.

It takes no damage. You can hide from it or quietly walk away, or it swallows you.

Since 2.0 it also grows: tremors merge into bigger ones, the huge ones send out their own little helpers, there are lairs deep under the ground, and past the hollow there's a whole trial.

For NeoForge 1.21.1 and Forge 1.20.1.

## How it plays

The creature hears sounds through the ground: jumps, steps, breaking and placing blocks, doors, trapdoors and fence gates slamming, explosions, dropped items, and arrows, snowballs and eggs when they hit the ground. Sound travels differently depending on the surface: far through stone, more muffled through sand and gravel, and wool and carpets make almost no sound at all. If you sneak or stand still, it won't hear you.

While it hears nothing, it just wanders around nearby. If there are sounds close by, it starts getting irritated and becomes wary. At that moment it may send rings of waves around itself, listening, and if you make noise right then, it starts hunting and goes for the last sound it heard. While hunting it can react to mobs too and pull them under the ground. Keep making noise and it reaches its last stage of anger, where it gets even faster and more aggressive, and if it reaches a player, the Awakening begins. And if it hunts you for long and can't catch you, it calls another one, and they flow together into one.

Everything in detail, with numbers and all the small stuff, is in the [guide](GUIDE.md).

## What's in it

- **The hollow.** Where it takes you: a dark copy of the place you were taken from. Find its heart and break it before the walls close in. On the way there are things that block the passages, and every time it takes you there are more of them.
- **Merging and the huge ones.** Tremors that hunt the same player merge into one, bigger and with a longer reach. A huge one doesn't fit into narrow places, so it sends small ones, its police, and scatters sleuths, points of dust that squeak under your feet.
- **Growth.** The creature grows along with the player, by the days they've played: it catches from farther, hunts faster, tells you from mobs better, digs its way down to you, and from level 3 swallows a circle of ground round itself: mobs go under, and you have to get out in time.
- **The pack.** With several players about, the creature acts as a pack: it calls more tremors to each one running far from the others, and spends only part of itself on whoever it catches while the rest hunt on.
- **Lairs under the ground.** Rare places deep down: a string of caves with nests of ticks and a heart in the last one. Sneak to the heart, touch it, break the tentacles that hold it, take the node and run while the lair closes behind you.
- **Main nests.** Tulips of flesh breathe in the middle of a lair's caves: their strands creep to sounds, take you by the legs and hang you head down. Sneak up on the out-breath, reach down the open mouth and tear the heart out before the petals shut on your arm. Do it, and for ten seconds you hear the world as the creature does. Their strands give Lair Vine: lay it as decoration and carry a trap's pulse along it.
- **The trial.** Where a huge one takes you, or a lair that caught you: the wasteland, where a wave of hills chases you to a pool of oil, the Depth, black water with something in it and tunnels where the oil hunts you, and the Ebb, where the creature gives back what it swallowed.
- **Rare situations.** A thunderstorm, animals that sense it first, a horn, a bell and a jukebox, a mimic tremor, a patient one waiting under your last sound, and a procession of hills going to a lair at dusk.
- **Small creatures.** Listeners it leaves where it lost you, and stalactite crawlers on dark cave ceilings.
- **Things made from it.** Shards make a seismograph, a geophone and boots that muffle your steps, and turn any helmet into a resonant one. Eight nests' hearts teach any helmet to hear as the creature does. From a lair you carry out a node: with a thumper it becomes a trap for tremors.

## Some answers to questions

**How often does it show up?**

By itself, every now and then, 40 to 80 blocks from you. On the surface in daylight it's rare, on average about once every 10–15 minutes. At night, in the dark, in caves and deep underground it's much more often. If no player comes near it for a long time, or nothing happens for a long time, it sinks into the ground and disappears. In the config you can tune its spawning: only in caves, only in the dark, and how often it shows up. Or you can make it never come to the surface at all.

**Does it follow me all the time?**

No, it isn't tied to a player. It can be right nearby, never hear you, and just leave.

**What if I climb a pillar or a tree?**

That won't save you. If you're up high and it can't crawl to you, it guards you from below. If there's a ceiling, it drops stalactites on you, and under the open sky it sinks underground and builds its own crooked way up to you out of the ground around, then comes up beside you. Bridges and platforms won't help either. On a tree, the creature "shakes the trunk" and the leaves fall. A hut of leaves won't save you either: a funnel just crumbles away under you.

**And if I wall myself in?**

It eats through. A box of blocks only buys time: the harder the block, the longer it chews.

**What happens if it reaches me?**

The Awakening begins, and it has two stages. First the whole area around you (32 blocks) comes "alive": sounds go quiet, the ground breathes, and you have about 7 seconds to run out of that circle, while the ground grabs at your feet. Make it out and you got away. Don't, and a hill rises under you and swallows you.

**And what does "getting inside it" mean?**

Once swallowed, you end up in the hollow. It's a dark copy of the place where the creature pulled you in, but in a separate dimension of its own. There's black fog, you can't sprint, and the edges slowly close in. Somewhere 40–60 steps away, through tunnels with dead ends, its heart (the node) is beating, and if merged tremors took you, there are several. You have about a minute. Break the heart and you come back out where you were taken, carrying a shard. There's one more way out, through the edge, but you have to find it, and then the place you were taken from still gets a crater. Run out of time and a crater opens where you stood; by default you die, and your things end up in caches at the bottom of it.

A huge one doesn't take you into the hollow: it takes you into the trial. Only when it hears other players about may it spend just part of itself on you, and then it's a hollow with several hearts.

**What are shards?**

A shard is what a broken heart gives you. Shards craft a seismograph (its needle points at the creature), a geophone (a redstone signal when it's near), a Muffled Steps book for your boots, a resonant helmet for lairs (made of any helmet), and a hushing charm that takes marks off. And never throw a shard on the ground: the ground takes it right away, and the creature comes straight for you in a frenzy. Eight thrown in a row call much worse.

**Can I play with friends?**

Yes, the mod is made for servers too. Install it on the server and for every player. Everyone who gets swallowed gets their own hollow, and everyone taken into the trial runs their own.

**What about voice chat?**

If you have Simple Voice Chat, it hears you talk: the voice goes into the ground under whoever speaks, like a step. Whispering is quieter.

**Is it heavy?**

The client settings have a quality preset (Low / Medium / High) for weaker PCs. Works with Sodium and Iris, and with Embeddium and Oculus on Forge. Checked with Complementary shaders; other packs may show some things differently.

## Installing

1. Install NeoForge for 1.21.1 or Forge for 1.20.1.
2. Put the mod's jar into the `mods` folder. For a server: on the server and for every player.
3. Optional: Simple Voice Chat.

The mod is on CurseForge (Modrinth is still in review).

## Settings

Difficulty is one switch: Calm, Normal, Hard, Nightmare. It's `difficulty` at the very top of `config/tremor-common.toml`, or `/tremor difficulty` right in the game (operators). Everything else can be tuned too: hearing, anger, speed, spawning, the Awakening, the hollow, the crater, the lairs, the trial, the items. Your own PC's settings (quality, effects) are in `config/tremor-client.toml`. On NeoForge both are also in the game: Mods → Tremor → Config. The difficulty table is in the guide, and every key in the config file has a comment.

## For admins and testing

The `/tremor` commands are for operators only: `spawn`, `spawn near <player>` (the creature appears near that player, already wary, and crawls towards them), `despawn`, `info`, `stage`, `awaken`, `restore`, `difficulty` and more, Tab will suggest the rest. Lairs under the ground are found with `/locate structure tremor:lair`. There's also a multitool (`/give @s tremor:debug_probe`): in your hand it shows what the nearest creature is doing, right click lures it to where you're looking, sneak + right click opens its menu. Alt + right click (or Copy report in the menu) copies a full text report of that moment to the clipboard: paste it whole into a bug report instead of screenshots.

## Building from source

The `main` branch is NeoForge 1.21.1 (needs JDK 21), the `forge-1.20.1` branch is Forge 1.20.1 (JDK 17).

```bash
./gradlew build
```

The jar ends up in `build/libs`. Development notes (in Russian) are in [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Modpacks, videos, rights

Feel free to put the mod in any modpack, public or private, and to make videos and streams with it, monetized ones included. Credit is appreciated but not required. Please don't re-upload the mod to other sites or share modified versions without my permission. All rights reserved.
