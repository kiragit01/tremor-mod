"""Writes the autotest script of the membrane of flesh cut open with a blade (tremor.hollow.cut, a mock):
tools/fleshcut-scripts.py  ->  autotest/fleshcut-films.txt. The script turns the player's eyes tick by tick (look)
with attack pressed, as a hand on the mouse would, so what is filmed is what a player's own cut does.

Two scenes, the same to the eye's angles. In plain light: a way two wide and three high between stone walls, open to
the sky before the membrane and roofed behind it, the HUD off. In the hollow: the same way, roofed all along, built
again inside the hollow where its copy of that place lies (the hollow's own ways are other ways every time, the game
time is in their seed, so a script cannot aim at a membrane across one), the HUD on. The player stands three blocks
before the membrane, on the line between the way's two columns, facing south; so the membrane's +u (east) is on the
LEFT of the screen. Each film is a run of frames, one a tick: <scene><film>_NNNN.png, scene l (light) or g (the
hollow), film a (blow by blow), b (along the vein), s (the vein, a slip), c (one sweep), w (a sweep too slow), f (a
bare hand), k (the other look of the remains, light only). Needs nothing but Python."""
import math
import os

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', 'autotest', 'fleshcut-films.txt')

SETUP = """cmd gamerule sendCommandFeedback true
waitchunks
cmd gamerule commandModificationBlockLimit 2147483647
cmd gamemode spectator
cmd time set noon
cmd gamerule doDaylightCycle false
cmd weather clear
cmd tremor despawn all
cmd tremor awaken stop
config marks.enabled false
config awakening.lethal false
config hollow.level.stillSeconds 60
config hollow.level.breathSeconds 600
config hollow.level.graceSeconds 300
config hollow.level.sinkSeconds 120
hud off
cmd tp @s 300.5 201.0 -899.5 0 10
wait 40
waitchunks
cmd fill 266 186 -934 334 199 -866 minecraft:stone
cmd fill 266 200 -934 334 200 -866 minecraft:grass_block
cmd fill 266 201 -934 334 215 -866 minecraft:air
cmd kill @e[type=!player]
cmd gamemode survival
cmd clear @s
cmd effect clear @s"""

# The way, from where the player stands at 300.5 201 -899.5 (or at the same place of the hollow's copy): stone 10 wide
# and 6 high from 8 to 20 blocks south, the way through it two wide and three high.
WAY = """cmd execute at @s run fill ~-4 ~ ~8 ~5 ~5 ~20 minecraft:stone
cmd execute at @s run fill ~ ~ ~8 ~1 ~2 ~20 minecraft:air"""
# In plain light it is open to the sky as far as the membrane (which comes 14 blocks south).
OPEN = 'cmd execute at @s run fill ~-4 ~3 ~8 ~5 ~5 ~13 minecraft:air'
# Before the membrane: on the line between the way's two columns, 11 blocks south, facing south. In the hollow the
# same place of its copy (slot 0 lies at -288 0 +912 from the world).
POSE = {'l': 'cmd tp @s 301.0 201.0 -888.5 0 0', 'g': 'cmd tp @s 13.0 201.0 23.5 0 0'}
# The membrane is laid from there, three blocks on. In the hollow it is then filmed from a block nearer: its fog eats
# what is three blocks off (as it does the rock there), and one who cuts stands that near anyway.
NEARER = {'l': None, 'g': 'cmd tp @s 13.0 201.0 24.5 0 0'}
FAR = {'l': 3.0, 'g': 2.0}

# Into the hollow from the same place (no membrane left standing there: the copy would take its cells along).
HOLLOW = """cmd tremor hollow cut clear
cmd tp @s 300.5 201.0 -899.5 0 10
wait 20
cmd tremor hollow complication caches off
cmd tremor hollow complication darkness off
cmd tremor hollow complication sleepers off
cmd tremor belly clear
cmd clear @s
cmd effect clear @s
cmd tremor hollow enter
wait 140
waitchunks
cmd tremor hollow status"""
LEAVE = """cmd tremor hollow cut clear
cmd tremor hollow leave
wait 40
cmd tremor hollow complication caches marks
cmd tremor hollow complication darkness marks
cmd tremor hollow complication sleepers marks"""


def texels(text):
    return [(int(a) + 0.5, int(b) + 0.5) for a, b in (p.split(',') for p in text.split())]


# The vein of a membrane two wide and three high with the seed 21 (/tremor hollow cut points): each texel's middle.
VEIN = texels('0,34 1,34 2,34 3,34 3,33 4,33 5,33 6,33 6,32 6,31 7,30 8,30 9,29 10,29 11,29 12,29 13,29 14,28 15,28 '
              '15,27 16,26 17,25 17,24 17,23 18,23 19,23 20,23 20,22 21,22 21,21 22,21 22,20 22,19 23,18 23,17 24,17 '
              '24,16 24,15 25,14 25,13 26,12 27,12 27,11 28,11 29,11 30,11 31,10')
CENTRE = (16.0, 26.0)
BLOWS = [(9, 42), (14, 30), (19, 18), (24, 7)]


class Film:
    """The lines of the script; the eyes are turned to texels (u, v) of the membrane."""

    def __init__(self):
        self.lines = []
        self.at = CENTRE
        self.scene = 'l'

    def add(self, *lines):
        for line in lines:
            self.lines.extend(line.split('\n'))

    def look(self, u, v):
        """The eyes on texel (u, v): the membrane's least corner is 1 west, 1.62 down and FAR south of the eye."""
        dx, dy, dz = u / 16.0 - 1.0, v / 16.0 - 1.62, FAR[self.scene]
        self.add('look %.2f %.2f' % (-math.degrees(math.atan2(dx, dz)),
                                     -math.degrees(math.atan2(dy, math.hypot(dx, dz)))))
        self.at = (u, v)

    def turn(self, u, v, ticks):
        """The eyes over to (u, v) in `ticks` ticks, eased, as a hand moves."""
        a = self.at
        for k in range(1, ticks + 1):
            f = k / ticks
            f = f * f * (3 - 2 * f)
            self.look(a[0] + (u - a[0]) * f, a[1] + (v - a[1]) * f)

    def blow(self, u, v, ticks=5, after=7):
        """One blow at (u, v): the eyes over to it, the click, the arm back."""
        self.turn(u, v, ticks)
        self.add('press attack', 'wait 2', 'release', 'wait %d' % after)

    def lead(self, points, speed):
        """The eyes led along `points` at `speed` texels a tick, one look a tick (attack is pressed by the caller)."""
        for u, v in walk(points, speed)[1:]:
            self.look(u, v)

    def begin(self, name, way, look, seed, rest):
        """To the pose, a membrane laid, the film's frames begun, `rest` ticks of it untouched."""
        self.add('log --- %s%s' % (self.scene, name), POSE[self.scene],
                 'cmd tremor hollow cut %s %d %d' % (way, look, seed))
        if NEARER[self.scene]:
            self.add(NEARER[self.scene])
        self.look(*CENTRE)
        self.add('wait 12', 'every 1 %s%s_' % (self.scene, name), 'wait %d' % rest)

    def end(self, rest, walk_on):
        """The eyes back to its middle, and (torn open) the walk through."""
        self.turn(*CENTRE, 8)
        self.add('wait %d' % rest)
        if walk_on:
            self.add('hold forward 36', 'wait 6')
        self.add('every 0 -')


def walk(points, speed):
    """The points along a line of texels, `speed` apart."""
    out = [points[0]]
    k, left = 1, speed
    at = points[0]
    while k < len(points):
        to = points[k]
        d = math.hypot(to[0] - at[0], to[1] - at[1])
        if d <= left:
            left -= d
            at = to
            k += 1
            continue
        at = (at[0] + (to[0] - at[0]) * left / d, at[1] + (to[1] - at[1]) * left / d)
        out.append(at)
        left = speed
    out.append(points[-1])
    return out


def hack(f, name='a', look=1):
    """A: blow by blow from the top edge to the bottom one, the tear, the walk through."""
    f.begin(name, 'hack', look, 11, 16)
    for u, v in BLOWS:
        f.blow(u, v)
    f.end(36, True)


def vein(f, slip):
    """B: the blade led along the vein from end to end; with `slip`, off it halfway (the blade sticks) and back."""
    f.begin('s' if slip else 'b', 'vein', 1, 21, 34)
    f.turn(*VEIN[2], 10)
    f.add('wait 6', 'press attack')
    if slip:
        f.lead(VEIN[2:27], 0.9)
        u, v = f.at
        f.turn(u + 4, v + 9, 4)   # the hand strays up off the vein
        f.add('wait 9')           # ... and the blade sticks
        f.turn(*VEIN[14], 7)      # back to where the slit closes up to
        f.add('wait 14')
        f.lead(VEIN[14:], 0.9)
    else:
        f.lead(VEIN[2:], 0.9)
    u, v = f.at
    f.look(u + 1, v)
    f.add('wait 5', 'release')
    f.end(30, True)


def sweep(f, slow=False, name=None, look=1):
    """C: one stroke from edge to edge; at 0.6 texels a tick it heals behind the blade and tears nothing."""
    a, b = ((34.0, 22.0), (-3.0, 30.0)) if slow else ((34.0, 30.0), (-3.0, 24.0))
    f.begin(name or ('w' if slow else 'c'), 'sweep', look, 32 if slow else 31, 16)
    f.turn(*a, 8)
    f.add('wait 4', 'press attack')
    f.lead([a, b], 0.6 if slow else 1.5)
    f.add('wait 4', 'release')
    f.end(50 if slow else 34, not slow)


def fist(f):
    """A bare hand: two blows, and the ring each sends over the sheet."""
    f.add('cmd clear @s')
    f.begin('f', 'hack', 1, 12, 10)
    f.blow(17, 27, 5, 24)
    f.blow(11, 20, 5, 24)
    f.add('every 0 -', 'cmd give @s minecraft:iron_sword')


def films(only=''):
    """The whole script, or (to film a few takes again) only the films whose letters are in `only`."""
    takes = {'a': hack, 'b': lambda f: vein(f, False), 's': lambda f: vein(f, True), 'c': sweep,
             'w': lambda f: sweep(f, slow=True), 'k': lambda f: sweep(f, name='k', look=2), 'f': fist}
    f = Film()
    f.add(SETUP, WAY, OPEN, POSE['l'], 'wait 20', 'waitchunks', 'cmd give @s minecraft:iron_sword')
    for letter in 'abscwkf':
        if not only or letter in only:
            takes[letter](f)
    f.scene = 'g'
    # The films begin 35 s after the move in: the screen stays black for up to 30 s (600 ticks) after it when the
    # server does not get the client's word that the hollow is drawn (one run of three here), and chat lines fade.
    f.add('log --- the hollow', HOLLOW, WAY, POSE['g'], 'wait 20', 'waitchunks', 'cmd give @s minecraft:iron_sword',
          'cmd gamerule sendCommandFeedback false', 'wait 520', 'hud on')
    for letter in 'abscwf':
        if not only or letter in only:
            takes[letter](f)
    # Stills of a membrane across the hollow's own ways, as far along the way to the heart as these steps.
    f.add('hud off', 'cmd gamerule sendCommandFeedback true', 'log --- the hollow: its own ways')
    for n, steps in enumerate((30, 10, 10, 10)):
        f.add('cmd tremor hollow walk %d' % steps, 'wait 15', 'screenshot way%d' % n,
              'cmd tremor hollow cut hack 1 11', 'wait 25', 'screenshot way%d_membrane' % n)
    f.add(LEAVE, 'quit')
    return f.lines


if __name__ == '__main__':
    import sys
    only = sys.argv[1] if len(sys.argv) > 1 else ''
    path = OUT.replace('films', 'part') if only else OUT  # a few takes again: fleshcut-part.txt, not kept
    lines = films(only)
    with open(path, 'w', encoding='utf-8', newline='\n') as out:
        out.write('\n'.join(lines) + '\n')
    print(os.path.normpath(path), len(lines), 'lines')
