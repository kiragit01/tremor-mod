"""Writes the autotest scripts of the shards' ritual's second pass (their steps repeat): tools/ritual2-scripts.py
writes autotest/ritual2-escapes.txt (every way out tried and failing) and autotest/ritual2-film.txt (the films).
Run from the repository's root; the scripts say how they are run."""

FIELD = [
    'cmd tremor status on',
    'waitchunks',
    'cmd gamerule commandModificationBlockLimit 2147483647',
    'cmd gamemode spectator',
    'cmd time set noon',
    'cmd weather clear',
    'cmd tremor despawn all',
    'cmd tremor awaken stop',
    'cmd kill @e[type=!player]',
    'cmd tp @s 300.5 240.0 -880.5 0 70',
    'wait 100',
    'waitchunks',

    'cmd fill 220 190 -960 380 199 -800 minecraft:stone',
    'cmd fill 220 200 -960 380 200 -800 minecraft:grass_block',
    'cmd fill 220 201 -960 380 222 -800 minecraft:air',
    'cmd fill 220 223 -960 380 250 -800 minecraft:air',
    'cmd kill @e[type=item]',
    'config ambush.enabled false',
    'config spawn.baseChance 0',
    'hud off',
]

# Between two cases: whatever is left of the one before goes, and the middle of the field is whole again.
RESET = [
    'cmd tremor ritual stop',
    'cmd tremor wasteland leave',
    'wait 60',
    'cmd tremor lair clear',
    'cmd tremor despawn all',
    'cmd tremor awaken stop',
    'cmd gamemode spectator',
    'cmd tp @s 300.5 230.0 -880.5 0 70',
    'wait 20',
    'cmd fill 270 190 -910 330 199 -850 minecraft:stone',
    'cmd fill 270 200 -910 330 200 -850 minecraft:grass_block',
    'cmd fill 270 201 -910 330 240 -850 minecraft:air',
    'cmd kill @e[type=item]',
    'view first',
]

WHERE = 'cmd data get entity @s Pos'


def case(prefix, title, build, stand, held, items=()):
    """One way out: the place is built, the player stands in it, the ritual is called, and while held they try."""
    return ([f'log --- {prefix}: {title}'] + RESET + list(build) + [stand, 'cmd gamemode survival', 'cmd clear @s',
            'cmd effect clear @s'] + list(items) + ['wait 30', WHERE, 'pops on', f'every 5 {prefix}',
            'cmd tremor ritual', 'wait 30'] + list(held)

            + [WHERE, 'waitfor 800 ritual: OVER', 'every 0 -', 'pops off', 'wait 50', f'screenshot {prefix}-wasteland'])


def escapes():
    lines = [
        '# Every ordinary way out of the shards\' ritual tried and failing (NeoForge only), on a flattened field. Each',
        '# case builds its place in the middle, calls the ritual for a player in survival and tries to get away while',
        '# the oil holds them; the player\'s place is printed before and after each try, the report ends each case with',
        '# the wasteland, and frames are taken every 5 ticks: r running and jumping, u building up under their own',
        '# feet, p called from the top of a pillar, d dug into a pit, n in a narrow trench, c in a covered tunnel,',
        '# w swimming in a pond, t thrown twelve blocks aside while they close (as a pearl would).',
        '# Written by tools/ritual2-scripts.py.',
        '# Run: tools/gradle-locked.sh runClientAutotest -Ptremor_autotest_script=ritual2-escapes.txt'
        ' -Ptremor_autotest_timeout=1500',
    ] + FIELD
    lines += case('r', 'running, jumping and sprint-jumping away', [],
                  'cmd tp @s 300.5 201 -880.5 0 25',
                  ['hold forward+sprint 40', WHERE, 'hold forward+sprint+jump 40', 'hold left+sprint 20', 'look 0 8',
                   'wait 40', 'view back', 'wait 60', 'view first'])
    lines += case('u', 'building up under their own feet', [],
                  'cmd tp @s 300.5 201 -880.5 0 90',
                  ['hold jump+use 60', WHERE, 'look 0 8', 'wait 40', 'view back', 'wait 60', 'view first'],
                  ['cmd item replace entity @s weapon.mainhand with minecraft:dirt 64'])

    lines += case('p', 'called from the top of a pillar twelve blocks high',
                  ['cmd fill 300 201 -881 300 212 -881 minecraft:cobblestone'],
                  'cmd tp @s 300.5 213 -880.5 0 30',
                  ['hold forward+sprint 20', 'wait 60', 'view back', 'wait 80', 'view first', 'look 0 40'])
    lines += case('d', 'dug into a pit four blocks deep',
                  ['cmd fill 300 197 -881 300 200 -881 minecraft:air'],
                  'cmd tp @s 300.5 197 -880.5 0 -50',
                  ['hold jump 20', 'wait 40', 'look 0 70', 'wait 40', 'look 0 -80', 'wait 40', 'look 0 -50'])
    lines += case('n', 'in a narrow trench three blocks deep',
                  ['cmd fill 300 198 -900 300 200 -860 minecraft:air'],
                  'cmd tp @s 300.5 198 -880.5 0 -5',
                  ['hold forward+sprint 40', WHERE, 'wait 40', 'look 180 -5', 'wait 40', 'look 0 -25'])
    lines += case('c', 'in a covered tunnel one block wide',
                  ['cmd fill 300 198 -900 300 199 -860 minecraft:air',
                   'cmd setblock 300 197 -894 minecraft:glowstone', 'cmd setblock 300 197 -886 minecraft:glowstone',
                   'cmd setblock 300 197 -878 minecraft:glowstone', 'cmd setblock 300 197 -870 minecraft:glowstone',
                   'cmd setblock 300 197 -862 minecraft:glowstone'],
                  'cmd tp @s 300.5 198 -880.5 0 0',
                  ['hold forward+sprint 40', WHERE, 'wait 60', 'look 180 0', 'wait 40', 'look 0 0'])
    lines += case('w', 'swimming in a pond four blocks deep',
                  ['cmd fill 292 197 -889 308 200 -872 minecraft:water'],
                  'cmd tp @s 300.5 200 -880.5 0 10',
                  ['hold forward+sprint+jump 40', WHERE, 'wait 40', 'look 0 -30', 'wait 60', 'look 0 0'])
    lines += case('t', 'thrown twelve blocks aside while they close, as by a pearl', [],
                  'cmd tp @s 300.5 201 -880.5 0 8',
                  ['waitfor 200 ritual: RISING', 'wait 70', 'cmd tp @s ~12 ~ ~', 'wait 5', WHERE, 'wait 40',
                   'hold forward+sprint 30'])
    lines += RESET + ['quit']
    return lines


def film():
    lines = [
        '# Films of the shards\' ritual\'s second pass (NeoForge only), on a flattened field. Pass a..e, from the held',
        '# player\'s eyes at full speed, a frame every 2 ticks: a eight shards thrown and eaten (the mounds, the rings',
        '# running out), b the wait and the hold (the oil welling up, looking down at it, then up), c the horizon',
        '# closing, d the gathering in front and the huge one coming, e the taking and the wasteland. Pass v, the same',
        '# from behind the player (the bog under them, the horizon closing round them). Pass h, from high above by',
        '# /tremor ritual at the field\'s middle with an armour stand standing in for the player: g the rise and the',
        '# closing, h the gathering and the huge one rolling over the stand. Each pass counts the pops.',
        '# Written by tools/ritual2-scripts.py.',
        '# Run: tools/gradle-locked.sh runClientAutotest -Ptremor_autotest_script=ritual2-film.txt'
        ' -Ptremor_autotest_timeout=1500',
    ] + FIELD
    lines += ['log --- a..e: from the eyes, with real shards'] + RESET + [
        'cmd tp @s 300.5 201 -880.5 0 12', 'cmd gamemode survival', 'cmd clear @s', 'cmd effect clear @s',
        'cmd item replace entity @s weapon.mainhand with tremor:tremor_shard 8', 'wait 40', 'pops on', 'every 2 a']
    for _ in range(8):
        lines += ['hold drop 2', 'wait 5']
    lines += ['waitfor 400 ritual: STILL', 'every 2 b', 'look 0 40', 'wait 26', 'look 0 6',
              'waitfor 200 ritual: RISING', 'every 2 c', 'waitfor 400 ritual: GATHERING', 'every 2 d',
              'waitfor 400 ritual: TAKING', WHERE, 'wait 30', 'every 2 e', 'waitfor 400 ritual: OVER', 'wait 50',
              'every 0 -', 'pops off', 'cmd tremor info']
    lines += ['log --- v: from behind the held player, with real shards'] + RESET + [
        'cmd tp @s 300.5 201 -880.5 0 12', 'cmd gamemode survival', 'cmd clear @s', 'cmd effect clear @s',
        'cmd item replace entity @s weapon.mainhand with tremor:tremor_shard 8', 'view back', 'wait 40', 'pops on',
        'every 3 v']
    for _ in range(8):
        lines += ['hold drop 2', 'wait 5']
    lines += ['waitfor 800 ritual: TAKING', 'wait 60', 'every 0 -', 'pops off', 'view first',
              'waitfor 400 ritual: OVER', 'wait 20']
    lines += ['log --- g, h: from high above, an armour stand in the player\'s place'] + RESET + [
        'cmd summon minecraft:armor_stand 300.5 201 -880.5 {Rotation:[180f,0f],NoGravity:1b}',
        'cmd tp @s 300.5 236.0 -922.5 0 42', 'wait 40', 'pops on', 'every 2 g',
        'cmd tremor ritual at 300.5 201.0 -880.5', 'waitfor 800 ritual: GATHERING',
        # Nearer and from the side for the gathering (it gathers on the side the camera was on) and the taking.
        'cmd tp @s 326.5 216.0 -889.5 90 30', 'every 2 h', 'waitfor 800 ritual: OVER', 'every 0 -', 'pops off',
        'wait 40']

    lines += RESET + ['quit']
    return lines


def write(name, lines):
    with open(f'autotest/{name}', 'w', newline='\n') as out:
        out.write('\n'.join(lines) + '\n')
    print(name, len(lines), 'lines')


if __name__ == '__main__':
    write('ritual2-escapes.txt', escapes())
    write('ritual2-film.txt', film())

