"""Writes the autotest scripts of the lair in the world's second version (proto/lairlook) into autotest/: they share a
long beginning (a meadow over a block of stone big enough for a whole lair, and the lair carved in it) and many
repeated steps, so they are generated. Usage: python tools/lairlook-scripts.py

The lair: its mouth at 545 101 610, seed 21 (five caves, some 120 by 90 blocks, the heart 49 under the meadow).
Every script films in survival or creative as a player sees it; lairlook-check.txt also looks with night vision.
"""
import os

OUT = os.path.join(os.path.dirname(__file__), '..', 'autotest')
MOUTH = '545 101 610'
SEED = 21

PRELUDE = '''cmd tremor status on
waitchunks
cmd gamerule commandModificationBlockLimit 2147483647
cmd gamerule doDaylightCycle false
cmd gamerule doMobSpawning false
cmd gamerule doImmediateRespawn true
cmd gamerule keepInventory true
cmd time set noon
cmd weather clear
cmd difficulty normal
cmd effect clear @s
cmd clear @s
cmd tremor despawn all
cmd tremor lair clear
cmd tremor worldlair clear
cmd gamemode spectator
cmd execute in minecraft:overworld run tp @s 600.5 112 600.5
cmd forceload add 464 464 591 735
cmd forceload add 592 464 735 735
wait 100
waitchunks
cmd kill @e[type=!player]
cmd fill 525 44 536 672 96 655 minecraft:stone
cmd fill 470 97 470 730 99 730 minecraft:dirt
cmd fill 470 100 470 730 100 730 minecraft:grass_block
cmd fill 470 101 470 730 126 730 minecraft:air
cmd kill @e[type=item]
wait 20
cmd tremor worldlair make %s %d
waitfor 2400 worldlair: FORMED
cmd kill @e[type=item]
cmd tremor worldlair list
cmd gamerule sendCommandFeedback false
hud off
''' % (MOUTH, SEED)

# Where the stills of a look round the lair are taken from: a name and the command that goes there.
PLACES = [('entrance', 'go entrance'), ('mouth', 'go mouth'), ('lip', 'go way 2000 in'), ('descent1', 'go way 212 in'),
          ('descent2', 'go way 194 in'), ('descent3', 'go way 176 in'), ('cave1', 'go cave 1'), ('cave2', 'go cave 2'),
          ('cave3', 'go cave 3'), ('cave4', 'go cave 4'), ('cache1', 'go cache 1'), ('cache2', 'go cache 2'),
          ('passage', 'go way 62 in'), ('foot', 'go way 15 in'), ('heart', 'go'), ('sleeper', 'go sleeper')]
# Torches a careful player would have put down on the way in: at these points of the way (seed 21: the descent is
# points 169 to 225, the caves 153-168, 112-124, 74-88 and 32-50, the heart's 0-12).
TORCHES = [212, 196, 180, 160, 140, 118, 100, 80, 60, 46, 36, 24]


def header(text):
    return ''.join('# ' + line + '\n' for line in text.strip().split('\n'))


def look(prefix):
    lines = []
    for name, go in PLACES:
        lines += ['cmd tremor worldlair ' + go, 'wait 40', 'screenshot %s_%s' % (prefix, name)]
    return '\n'.join(lines) + '\n'


def torches():
    lines = []
    for point in TORCHES:
        lines += ['cmd tremor worldlair go way %d' % point, 'cmd execute at @s run setblock ~ ~ ~ minecraft:torch']
    return '\n'.join(lines) + '\n'


def strikes(n):
    """The camera kept on the nearest small one, a swing at it every few ticks: it is hit when it is up."""
    lines = []
    for _ in range(n):
        lines += ['cmd execute as @s at @s run tp @s ~ ~ ~ facing entity @e[type=tremor:mini_tremor,limit=1,sort=nearest] feet',
                  'hold attack 1', 'wait 3']
    return '\n'.join(lines) + '\n'


def swings(n):
    """A swing every few ticks at what the camera is kept on ('lookat lair mini'): a small one is hit when it is up."""
    return '\n'.join(['hold attack 1', 'wait 4'] * n) + '\n'


def write(name, text):
    with open(os.path.join(OUT, name), 'w', encoding='utf-8', newline='\n') as f:
        f.write(text)
    print(name, text.count('\n'), 'lines')


CHECK = header('''
The lair in the world, second version (proto/lairlook), everything once, to check it: the lair carved in the meadow's
stone; a look round it as it is (d_*) and with night vision (n_*: its shape); the way in on foot along it, torches
put down beforehand (w_*); the touch, the first wave and small ones struck (e_*); the finale (f_*); the node and the run
out with the lair closing behind (g_*); the mouth shutting (h_*).
Run: tools/gradle-locked.sh runClientAutotest -Ptremor_autotest_script=lairlook-check.txt
''') + PRELUDE + '''log --- a look round, as it is
''' + look('d') + '''every 2 dh_
cmd tremor worldlair go
wait 140
every 0 dh_
log --- the same with night vision
cmd effect give @s minecraft:night_vision infinite 0 true
wait 20
''' + look('n') + '''cmd tremor worldlair go
wait 10
cmd tp @s ~ ~7 ~ ~ 55
wait 30
screenshot n_heart_high
cmd effect clear @s
log --- the heart's cave with a torch put down
cmd tremor worldlair go
cmd execute at @s run setblock ~ ~ ~ minecraft:torch
wait 30
screenshot c_heart
cmd tremor worldlair go sleeper
wait 30
screenshot c_sleeper
cmd tremor worldlair go
cmd execute at @s run fill ~ ~ ~ ~ ~ ~ minecraft:air replace minecraft:torch
log --- the way in on foot
''' + torches() + '''cmd tremor worldlair go mouth
cmd gamemode survival
wait 10
cmd gamemode creative
wait 30
lookat lair in
press forward
every 4 w_
wait 1500
every 0 w_
release
lookat lair off
log --- the touch and the first wave
cmd gamemode survival
cmd effect give @s minecraft:resistance infinite 4 true
cmd tremor worldlair go
wait 40
hold forward 12
hold use 3
wait 5
cmd tremor worldlair raid
wait 150
every 2 e_
wait 80
''' + strikes(40) + '''every 0 e_
cmd tremor worldlair list
log --- the finale
cmd tremor worldlair go sleeper
cmd tremor worldlair skip 262
every 2 f_
waitfor 900 worldlair: LOOSE
wait 50
every 0 f_
log --- the node, and out
cmd tp @s @e[type=item,limit=1,sort=nearest]
wait 14
cmd tremor worldlair go way 10
every 2 g_
lookat lair out
press forward+sprint
wait 200
release
lookat lair off
cmd tp @s ~ ~ ~ ~180 10
wait 24
lookat lair out
wait 14
press forward+sprint
wait 300
release
lookat lair off
cmd tp @s ~ ~ ~ ~180 10
wait 24
lookat lair out
wait 14
press forward+sprint
waitfor 1600 worldlair: (OUT|CAUGHT)
release
lookat lair off
every 0 g_
cmd tremor worldlair list
log --- the mouth shutting
cmd gamemode spectator
cmd tremor worldlair go entrance
every 4 h_
wait 240
every 0 h_
cmd tremor worldlair list
'''

def back(ticks):
    """The runner stops, looks back down the way for a moment, and runs on."""
    return '\n'.join(['wait %d' % ticks, 'release', 'lookat lair off', 'cmd tp @s ~ ~ ~ ~180 12', 'wait 22',
                      'lookat lair out', 'wait 13', 'press forward+sprint']) + '\n'


FILM = header('''
The lair in the world, second version (proto/lairlook), filmed as a player sees it, no night vision: the mouth from
over the meadow (s_mouth_over); the whole way in on foot, from the meadow down the descent and through the caves to
the heart, a torch put down beforehand every twenty blocks or so (w_*); a sleeper in a cave on the way hearing a walker
and letting a small one out, struck when it comes up (y_*); the heart's cave on arrival in the heart's own light (a_*),
the pulse running to a sleeper (p_*) and out of the heart (q_*), the same with a torch put down (t_*); the touch and the
first wave, small ones struck (e_*); the finale, the big one rising (f_*); the node and the run out, the lair closing
at the heels (g_*); the mouth shutting (h_*). Last, away from the lair, a pool grown to a lair of the old kind with
its tremor on its stain (z_*): the stain's darkening of hills is the lairs' painter's, touched for the new mouth.
Run: tools/gradle-locked.sh runClientAutotest -Ptremor_autotest_script=lairlook-film.txt -Ptremor_autotest_timeout=1500
''') + PRELUDE + '''log --- the mouth
cmd tremor worldlair go entrance
wait 60
waitchunks
screenshot s_mouth_over
log --- the way in on foot
''' + torches() + '''cmd tremor worldlair go mouth
cmd gamemode survival
wait 10
cmd gamemode creative
cmd tp @s ^ ^ ^-9
wait 30
every 2 w_
wait 20
lookat lair in
press forward
wait 1560
release
lookat lair off
every 0 w_
log --- a sleeper on the way hears a walker
cmd tremor worldlair go cave 4
cmd gamemode survival
cmd effect give @s minecraft:resistance infinite 4 true
wait 30
every 2 y_
hold forward 38
lookat lair mini
wait 20
''' + swings(36) + '''lookat lair off
every 0 y_
cmd kill @e[type=tremor:mini_tremor]
log --- the heart's cave on arrival, its own light
cmd gamemode creative
cmd tremor worldlair go way 12 in
wait 60
every 2 a_
wait 100
hold forward 40
wait 40
every 0 a_
log --- the pulse
cmd tremor worldlair go sleeper
wait 40
every 1 p_
wait 140
every 0 p_
cmd tremor worldlair go
wait 40
every 1 q_
wait 140
every 0 q_
log --- with a torch put down
cmd execute at @s run setblock ~ ~ ~ minecraft:torch
wait 20
every 2 t_
wait 90
every 0 t_
cmd execute at @s run fill ~ ~ ~ ~ ~ ~ minecraft:air replace minecraft:torch
log --- the touch and the first wave
cmd gamemode survival
cmd tremor worldlair go
wait 40
every 2 e_
hold forward 12
hold use 3
wait 5
cmd tremor worldlair raid
hold back 9
wait 130
lookat lair mini
''' + swings(46) + '''lookat lair off
every 0 e_
cmd tremor worldlair list
log --- the finale
cmd tremor worldlair go
cmd tp @s ^ ^ ^-2
cmd tremor worldlair skip 262
every 2 f_
waitfor 900 worldlair: LOOSE
wait 50
every 0 f_
log --- the node, and out
cmd execute at @s run tp @s @e[type=item,limit=1,sort=nearest,distance=..16]
wait 12
cmd tremor worldlair go way 14
every 2 g_
lookat lair out
press forward+sprint
''' + back(170) + back(260) + back(260) + '''waitfor 1500 worldlair: OUT
release
lookat lair off
wait 10
every 0 g_
cmd tremor worldlair list
log --- the mouth shutting
cmd gamemode spectator
cmd tremor worldlair go entrance
every 2 h_
wait 240
every 0 h_
cmd tremor worldlair list
log --- elsewhere: a lair of the old kind, its tremor on its stain
cmd gamemode creative
cmd tp @s 690.5 108 706.5 180 30
wait 40
config spawn.baseChance 0
config ambush.enabled false
config lair.riseSeconds 4
cmd execute positioned 690 101 690 run tremor lair make 4
wait 60
cmd execute positioned 690 101 690 run tremor lair grow
wait 300
cmd execute positioned 690 101 690 run tremor lair grow
wait 300
cmd execute positioned 690 101 690 run tremor lair list
every 20 z_
wait 300
every 0 z_
cmd tremor lair clear
cmd tremor despawn all
'''

NATURAL = header('''
The lair in the world, second version (proto/lairlook), in the world's own ground. First one asked for as it forms by
itself, near 250 600 (only where the ground suits: the game log says why it is given up if it does not; its mouth
d_nat_*). Then one forced into whatever ground is there near -50 600: its mouth as it is (d_*), a look round it with
night vision (n_*: the ground's own rock in its walls, the caves and the water it meets, a cache); then its raid's end
by command, the node, and the run out on foot with the lair closing behind (g_*, no torches: dark), the mouth
shutting behind the runner (h_*).
Run: tools/gradle-locked.sh runClientAutotest -Ptremor_autotest_script=lairlook-natural.txt
''') + '''cmd tremor status on
waitchunks
cmd gamerule doDaylightCycle false
cmd gamerule doMobSpawning false
cmd gamerule doImmediateRespawn true
cmd gamerule keepInventory true
cmd time set noon
cmd weather clear
cmd difficulty normal
cmd effect clear @s
cmd clear @s
cmd tremor despawn all
cmd tremor lair clear
cmd tremor worldlair clear
cmd gamemode spectator
cmd execute in minecraft:overworld run tp @s 250.5 150 600.5
wait 120
waitchunks
log --- as one forms by itself
cmd tremor worldlair make natural
waitfor 700 worldlair: (FORMED|GIVEN UP)
cmd tremor worldlair list
hud off
cmd tremor worldlair go entrance
wait 60
waitchunks
screenshot d_nat_entrance
cmd tremor worldlair go mouth
wait 40
screenshot d_nat_mouth
hud on
cmd tremor worldlair clear
log --- forced into the ground elsewhere
cmd execute in minecraft:overworld run tp @s -50.5 150 600.5
wait 120
waitchunks
cmd tremor worldlair make
waitfor 1800 worldlair: (FORMED|GIVEN UP)
cmd tremor worldlair list
cmd gamerule sendCommandFeedback false
hud off
cmd tremor worldlair go entrance
wait 60
waitchunks
screenshot d_entrance
cmd tremor worldlair go mouth
wait 40
screenshot d_mouth
cmd tremor worldlair go way 2000 in
wait 40
screenshot d_lip
cmd effect give @s minecraft:night_vision infinite 0 true
wait 20
''' + look('n') + '''cmd effect clear @s
log --- the raid's end and the way out
cmd gamemode survival
cmd effect give @s minecraft:resistance infinite 4 true
cmd tremor worldlair go
wait 40
cmd tremor worldlair raid
wait 20
cmd tremor worldlair skip 283
every 2 f_
waitfor 900 worldlair: LOOSE
wait 50
every 0 f_
cmd execute at @s run tp @s @e[type=item,limit=1,sort=nearest,distance=..16]
wait 12
cmd tremor worldlair go way 18
every 4 g_
lookat lair out
press forward+sprint
waitfor 1800 worldlair: (OUT|CAUGHT)
release
lookat lair off
every 0 g_
cmd tremor worldlair list
cmd gamemode spectator
cmd tremor worldlair go entrance
every 2 h_
wait 200
every 0 h_
cmd tremor worldlair list
'''

END = header('''
The lair in the world, second version (proto/lairlook), its caches and the raid's end, filmed as a player sees it:
the lair of lairlook-film.txt carved in the meadow's stone (the game log tells how many caches were laid and how
many stacks they hold); each pocket seen from inside with night vision (c_1 to c_3); torches put down along the way;
the raid begun by command and its clock run on to the finale, seen from a few blocks off the heart: the sleepers
come in under the floor, the big one rises where the heart stood, the heart is torn off its stalk (f_*); the node
taken (every other dropped thing of the world removed first, so that the nearest one is the node), and the run out on foot
through the caves and up the descent with the lair closing behind, a look back on the way (g_*); the mouth shutting
behind the runner, seen from over the meadow (h_*). Last, as in lairlook-film.txt, a lair of the old kind with its
tremor on its stain (z_*), for the lairs' painter.
Run: tools/gradle-locked.sh runClientAutotest -Ptremor_autotest_script=lairlook-end.txt
''') + PRELUDE + '''log --- its caches, each pocket from inside with night vision
cmd effect give @s minecraft:night_vision infinite 0 true
cmd tremor worldlair go cache 1
wait 40
screenshot c_1
cmd tremor worldlair go cache 2
wait 40
screenshot c_2
cmd tremor worldlair go cache 3
wait 40
screenshot c_3
cmd effect clear @s
''' + torches() + '''cmd kill @e[type=item]
cmd gamemode survival
cmd effect give @s minecraft:resistance infinite 4 true
cmd tremor worldlair go
wait 60
log --- the finale
cmd tremor worldlair raid
wait 20
cmd tremor worldlair skip 281
every 2 f_
waitfor 900 worldlair: LOOSE
wait 56
every 0 f_
log --- the node, and out
cmd execute at @s run tp @s @e[type=item,limit=1,sort=nearest,distance=..16]
wait 12
cmd tremor worldlair go way 14
every 2 g_
lookat lair out
press forward+sprint
wait 150
release
lookat lair off
cmd tp @s ~ ~ ~ ~180 12
wait 18
lookat lair out
wait 12
press forward+sprint
waitfor 1800 worldlair: (OUT|CAUGHT)
wait 20
release
lookat lair off
every 0 g_
cmd tremor worldlair list
log --- the mouth shutting
cmd gamemode spectator
cmd tremor worldlair go entrance
every 2 h_
wait 160
every 0 h_
cmd tp @s 545.5 110 618.5 180 48
wait 20
screenshot h_scar
cmd tremor worldlair list
''' + FILM[FILM.index('log --- elsewhere'):]

CACHES = header('''
The lair in the world, second version (proto/lairlook): its caches. The lair of lairlook-film.txt carved in the
meadow's stone (the game log tells how many caches were laid and how many stacks they hold); each pocket seen from
inside with night vision (c_1 to c_3), and what the first cache holds told by the game (data get).
Run: tools/gradle-locked.sh runClientAutotest -Ptremor_autotest_script=lairlook-caches.txt
''') + PRELUDE + '''cmd effect give @s minecraft:night_vision infinite 0 true
cmd tremor worldlair go cache 1
wait 40
screenshot c_1
cmd tremor worldlair go cache 2
wait 40
screenshot c_2
cmd tremor worldlair go cache 3
wait 40
screenshot c_3
cmd effect clear @s
'''

if __name__ == '__main__':
    write('lairlook-check.txt', CHECK)
    write('lairlook-film.txt', FILM)
    write('lairlook-natural.txt', NATURAL)
    write('lairlook-end.txt', END)
    write('lairlook-caches.txt', CACHES)
