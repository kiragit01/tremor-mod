"""Writes the autotest scripts of the membrane of flesh cut open with a blade (tremor.hollow.cut, a mock):
tools/fleshcut-scripts.py <name> [...]  ->  autotest/fleshcut-<name>.txt. A script turns the player's eyes tick by
tick (look) with attack pressed, as a hand on the mouse would, so what is filmed is what a player's own cut does.
Needs nothing but Python."""
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', 'autotest')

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
cmd effect clear @s
"""

# The tunnel in plain light: two wide (x 300..301), three high (y 201..203), along z, open at both ends.
TUNNEL = """cmd fill 296 201 -892 305 206 -880 minecraft:stone
cmd fill 300 201 -892 301 203 -880 minecraft:air
"""


class Scene:
    """A membrane across z (it runs along x) with its least corner at `corner`, looked at from `eye`."""

    def __init__(self, eye, corner):
        self.eye, self.corner = eye, corner
        self.lines = []

    def angles(self, u, v):
        dx = self.corner[0] + u / 16.0 - self.eye[0]
        dy = self.corner[1] + v / 16.0 - self.eye[1]
        dz = self.corner[2] + 0.5 - self.eye[2]
        return -math.degrees(math.atan2(dx, dz)), -math.degrees(math.atan2(dy, math.hypot(dx, dz)))

    def add(self, *lines):
        self.lines.extend(lines)

    def look(self, u, v):
        self.add('look %.2f %.2f' % self.angles(u, v))

    def blow(self, u, v, after=8):
        """One blow at (u, v): the click, then the arm back."""
        self.look(u, v)
        self.add('press attack', 'wait 2', 'release', 'wait %d' % after)

    def lead(self, points, speed, hold=True):
        """Attack held, the eyes led along `points` at `speed` texels a tick, one look a tick."""
        path = walk(points, speed)
        self.look(*path[0])
        if hold:
            self.add('press attack')
        for u, v in path[1:]:
            self.look(u, v)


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


def light(eye_z=-888.5):
    """The scene in plain light: the player in the tunnel, the membrane three blocks ahead."""
    return Scene((301.0, 201 + 1.62, eye_z), (300, 201, math.floor(eye_z) + 3))


def try_script():
    """A first look at everything, in plain light: stills and short runs of frames."""
    s = light()
    s.add(SETUP.strip(), TUNNEL.strip(), 'cmd give @s minecraft:iron_sword', 'cmd tp @s 301.0 201 -888.5 0 0',
          'wait 20', 'waitchunks')
    s.add('log --- hack', 'cmd tremor hollow cut hack 1 11', 'look 0 0', 'wait 10', 'screenshot h_rest')
    s.add('every 1 h_')
    for i, (u, v) in enumerate([(9, 42), (14, 30), (19, 18), (24, 7)]):
        s.blow(u, v, 10)
    s.add('look 0 0', 'wait 50', 'every 0 -', 'screenshot h_torn')
    s.add('hold forward 40', 'screenshot h_through')
    for seed in (21, 22, 23, 24):
        s.add('cmd tp @s 301.0 201 -888.5 0 0', 'wait 5', 'log --- vein %d' % seed,
              'cmd tremor hollow cut vein 1 %d' % seed, 'cmd tremor hollow cut points', 'wait 30',
              'screenshot v_rest%d' % seed)
    s.add('log --- sweep', 'cmd tremor hollow cut sweep 1 31', 'wait 10', 'every 1 s_')
    s.lead([(-3, 26), (36, 20)], 1.5)
    s.add('wait 6', 'release', 'look 0 0', 'wait 40', 'every 0 -', 'screenshot s_torn')
    s.add('log --- sweep too slow', 'cmd tremor hollow cut sweep 1 32', 'wait 10', 'every 2 w_')
    s.lead([(-3, 30), (36, 24)], 0.6)
    s.add('release', 'wait 50', 'every 0 -')
    s.add('log --- a fist', 'cmd clear @s', 'cmd tremor hollow cut hack 1 12', 'wait 10', 'every 1 f_')
    s.blow(16, 26, 20)
    s.add('every 0 -', 'cmd tremor hollow cut clear', 'quit')
    return s.lines


SCRIPTS = {'try': try_script}

if __name__ == '__main__':
    for name in sys.argv[1:] or SCRIPTS:
        path = os.path.join(OUT, 'fleshcut-%s.txt' % name)
        with open(path, 'w', encoding='utf-8', newline='\n') as f:
            f.write('\n'.join(SCRIPTS[name]()) + '\n')
        print(os.path.normpath(path))
