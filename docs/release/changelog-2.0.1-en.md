# Tremor 2.0.1

Fixes after 2.0.0. For NeoForge 1.21.1 and Forge 1.20.1.

- A lair's oil now follows the blocks you break: in the hole it runs on from the floor and fades deeper in, with no sharp cut at the rim. In a living lair and after it has closed alike; the blocks it closed with keep their oil too.
- The short way behind a seam no longer leads into a drop you can't fit through: where it goes down it's cut a block higher.
- Vines on blocks pushed out (a tremor's or a tick's hill, the hollow's walls) no longer streak down their sides.
- Forge: ticks, sleepers and the hollow's event parts no longer vanish or go astray with EntityCulling.
- Forge: the mod draws with its own buffers past ImmediatelyFast, which broke the picture. If anything is still off with it or with EntityCulling, let me know.
