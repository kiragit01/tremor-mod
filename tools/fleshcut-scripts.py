"""Writes the autotest script of the membrane of flesh cut open with a blade (tremor.hollow.cut, a mock), round two:
tools/fleshcut-scripts.py  ->  autotest/fleshcut-films.txt. The script turns the player's eyes tick by tick (look)
and clicks attack, as a hand on the mouse would, so what is filmed is what a player's own blows do.

The way: two wide and three high between stone walls, roofed, built inside the hollow where its copy of the place lies
(the hollow's own ways are other ways every time, the game time is in their seed, so a script cannot aim at a membrane
across one); first two stills of it in plain light, open to the sky before the membrane. The player stands before the
membrane on the line between the way's two columns, facing south; so the membrane's +u (east) is on the LEFT of the
screen: the screen's left edge is u = 32, its right edge u = 0. Each film is a run of frames, one a tick, from the
player's eye with the HUD on: g<film>_NNNN.png, film w (walking into it whole: kept off), l (from the left edge, three
blows to the tear), t (from the top edge, four blows), p (from the right edge, two blows, a pause: it weaves itself
shut; then a blow where it was, which only dents, and one by the edge, which begins anew), h (walking to and fro
before it: the walls heave, their flesh with them). Needs nothing but Python."""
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
# Three blocks before the membrane: on the line between the way's two columns, 11 blocks south, facing south; in the
# hollow the same place of its copy (slot 0 lies at -288 0 +912 from the world). The membrane is laid from there,
# three blocks on; the blows are struck from a block nearer (the hollow's fog eats what is three blocks off, and one
# who cuts stands that near anyway).
POSE = {'l': 'cmd tp @s 301.0 201.0 -888.5 0 0', 'g': 'cmd tp @s 13.0 201.0 23.5 0 0'}
NEARER = {'l': 'cmd tp @s 301.0 201.0 -887.5 0 0', 'g': 'cmd tp @s 13.0 201.0 24.5 0 0'}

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

CENTRE = (16.0, 26.0)


class Film:
    """The lines of the script; the eyes are turned to texels (u, v) of the membrane from `far` blocks before it."""

    def __init__(self):
        self.lines = []
        self.at = CENTRE
        self.far = 2.0
        self.ex = 1.0  # how far along it from its least corner the eye stands (blocks)
        self.centre = CENTRE  # the texel the eyes rest on before and after
        self.pose = POSE['g']
        self.nearer = NEARER['g']

    def add(self, *lines):
        for line in lines:
            self.lines.extend(line.split('\n'))

    def look(self, u, v):
        """The eyes on texel (u, v): the membrane's least corner is `ex` west, 1.62 down and `far` south of the eye."""
        dx, dy, dz = u / 16.0 - self.ex, v / 16.0 - 1.62, self.far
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

    def blow(self, u, v, ticks=6, after=7):
        """One blow at (u, v): the eyes over to it, the click, the arm back (a sword's swing is back in 13 ticks)."""
        self.turn(u, v, ticks)
        self.add('hold attack 2', 'wait %d' % after)  # a hold clicks, as a hand does; a press only holds the key down

    def begin(self, name, rest, near=True, seed=11):
        """To the pose, a membrane laid, the film's frames begun, `rest` ticks of it untouched."""
        self.add('log --- g%s' % name, self.pose, 'cmd tremor hollow cut 1 %d' % seed)
        self.far = 3.0
        if near:
            self.add(self.nearer)
            self.far = 2.0
        self.look(*self.centre)
        self.add('wait 12', 'every 1 g%s_' % name, 'wait %d' % rest)

    def end(self, rest, walk_on):
        """The eyes back to its middle, and (torn open) the walk through."""
        self.turn(*self.centre, 8)
        self.add('wait %d' % rest)
        if walk_on:
            self.add('hold forward 36', 'wait 6')
        self.add('every 0 -')


def walk(f):
    """Walking into it whole from three blocks: kept off it; seen from behind, pressed to it, sliding along it."""
    f.begin('w', 14, near=False)
    f.add('hold forward 44', 'wait 4', 'view back 3', 'wait 4', 'hold forward 24', 'hold forward+left 16',
          'hold forward+right 22', 'wait 6', 'view first', 'wait 4', 'hold back 10', 'wait 8', 'every 0 -')


def left(f):
    """From the left edge of the screen (u = 32) across to its right in three blows, the tear, the walk through."""
    f.begin('l', 16)
    for u, v in ((29.5, 27), (16, 24), (5, 28)):
        f.blow(u, v)
    f.end(30, True)


def top(f):
    """From the top edge down to the floor in four blows, the tear, the walk through."""
    f.begin('t', 16)
    for u, v in ((17, 45.5), (19, 30), (15, 18), (18, 5)):
        f.blow(u, v)
    f.end(30, True)


def pause(f):
    """From the right edge of the screen (u = 0): two blows, then a pause: it weaves itself shut; a blow where it had
    come to only dents it, one by the edge begins it anew."""
    f.begin('p', 14)
    for u, v in ((2.5, 25), (14, 26)):
        f.blow(u, v)
    f.turn(18, 26, 10)
    f.add('wait 100')
    f.blow(17, 26, after=12)
    f.blow(2.5, 23, after=20)
    f.end(10, False)


def heave(f):
    """Walking to and fro before a whole one: the hollow's walls heave (calm only while one stands still), and the
    flesh smeared on them goes with them."""
    f.begin('h', 10, near=False)
    f.add('hold back 14', 'hold forward 18', 'hold back 18', 'hold forward 18', 'look -35 5', 'hold back 12',
          'hold forward 12', 'look 35 5', 'hold back 12', 'hold forward 12', 'every 0 -')


def films():
    """The whole script."""
    f = Film()
    # Two stills in plain light, the HUD off: the membrane from three blocks, and the rock round it from aside.
    f.add(SETUP, WAY, OPEN, POSE['l'], 'wait 20', 'waitchunks', 'cmd give @s minecraft:iron_sword',
          'log --- plain light', 'cmd tremor hollow cut 1 11', 'look 0 0', 'wait 30', 'screenshot light_front',
          'cmd tp @s 300.35 201.0 -889.0 -28 6', 'wait 20', 'screenshot light_aside',
          # The wall beside it with the membrane itself out of sight: its smear is drawn all the same.
          'cmd tp @s 301.0 201.0 -887.2 -90 10', 'wait 20', 'screenshot light_wall', 'cmd tremor hollow cut clear')
    # The films begin 35 s after the move in: the screen stayed black for up to 30 s after it once (when the server
    # did not get the client's word that the hollow is drawn), and chat lines fade.
    f.add('log --- the hollow', HOLLOW, WAY, POSE['g'], 'wait 20', 'waitchunks', 'cmd give @s minecraft:iron_sword',
          'cmd gamerule sendCommandFeedback false', 'wait 520', 'hud on')
    walk(f)
    heave(f)
    left(f)
    top(f)
    pause(f)
    # Stills of the rock round a whole one in the hollow's light: from three blocks, and from aside.
    f.add('hud off', POSE['g'], 'cmd tremor hollow cut 1 11', 'look 0 0', 'wait 30', 'screenshot hollow_front',
          'cmd tp @s 12.35 201.0 24.0 -30 6', 'wait 20', 'screenshot hollow_aside',
          'cmd tp @s 13.0 201.0 25.3 -90 10', 'wait 20', 'screenshot hollow_wall')
    f.add('cmd gamerule sendCommandFeedback true', LEAVE, 'quit')
    return f.lines


def sizes():
    """Other ways than two by three: the membrane fills the section of the way where it is laid. In the hollow, a way
    two by two and one three by three built where the films' way was (absolute places of the hollow's copy), each:
    a still of it whole from three blocks, then the cut from two blocks to the tear and through (g2: from the left
    edge, three blows; g3: from the top, four), and a still of the torn way from three blocks."""
    f = Film()
    f.add(SETUP, 'log --- the hollow', HOLLOW, 'cmd give @s minecraft:iron_sword',
          'cmd gamerule sendCommandFeedback false', 'wait 520', 'hud on')
    for name, air, x, ex, blows in (
            ('2', 'cmd fill 12 201 20 13 202 32 minecraft:air', 13.0, 1.0, ((29.5, 17), (16, 15), (5, 18))),
            ('3', 'cmd fill 11 201 20 13 203 32 minecraft:air', 12.5, 1.5,
             ((24, 45.5), (26, 33), (22, 20), (25, 6)))):
        f.pose = 'cmd tp @s %.1f 201.0 23.5 0 0' % x
        f.nearer = 'cmd tp @s %.1f 201.0 24.5 0 0' % x
        f.ex = ex
        f.centre = (ex * 16, 18.0 if name == '2' else 26.0)
        f.add('cmd tremor hollow cut clear', 'cmd fill 8 201 20 17 206 32 minecraft:stone', air, f.pose, 'wait 10',
              'hud off', 'cmd tremor hollow cut 1 11', 'look 0 0', 'wait 40', 'screenshot size%s_whole' % name,
              'hud on')
        f.begin(name, 14)
        for u, v in blows:
            f.blow(u, v)
        f.end(30, True)
        f.add('hud off', f.pose, 'look 0 0', 'wait 40', 'screenshot size%s_torn' % name, 'hud on')
    f.add('cmd gamerule sendCommandFeedback true', LEAVE, 'quit')
    return f.lines


if __name__ == '__main__':
    import sys
    sized = len(sys.argv) > 1 and sys.argv[1] == 'sizes'
    lines = sizes() if sized else films()
    path = OUT.replace('films', 'sizes') if sized else OUT
    with open(path, 'w', encoding='utf-8', newline='\n') as out:
        out.write('\n'.join(lines) + '\n')
    print(os.path.normpath(path), len(lines), 'lines')
