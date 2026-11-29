"""Reads a cue log of the trial's sounds (the game writes one with TREMOR_CUE_LOG=<file> in its environment:
tremor.client.sound.TrialSounds) and says what was heard, in order, and whether anything in it is wrong.

usage: python tools/sounds/cue_log.py <log> [--once cue,cue,...]
A line of the log: game tick, seconds since the log began, what, text. What: mark (the part of the trial the client is
in), play (a cue once), try (/tremor sound play), step (a step in the oil), skip (a cue out of hearing), loop+ and
loop- (a loop wanted and no longer wanted), state (once a second: how loud each loop is aimed, and how much of the
place's sound the screen's black leaves).

Checked: a loop is never started while it is on; no loop is left on at the end; no one-shot is played again within
half a second of itself (the same cue stacked on itself), but the ones made to come again and again (steps, bubbles,
heartbeats); every cue named with --once was played exactly once.
"""
import sys

#: Cues that are meant to repeat close together.
REPEATING = {'oil_step', 'oil_gulp', 'heart', 'breath', 'oil_rise', 'lamp_click', 'belly_keep'}


def main():
    path = sys.argv[1]
    once = sys.argv[3].split(',') if len(sys.argv) > 3 and sys.argv[2] == '--once' else []
    rows = []
    for line in open(path, encoding='utf-8'):
        parts = line.rstrip('\n').split('\t')
        if len(parts) == 4:
            rows.append((int(parts[0]), float(parts[1]), parts[2], parts[3]))
    problems, on, last, count, loud = [], {}, {}, {}, {}
    print(f'{"s":>7}  what   text')
    for tick, sec, what, text in rows:
        cue = text.split('.')[0] if what in ('play', 'try', 'step', 'skip', 'loop+', 'loop-') else ''
        if what == 'state':
            # The loudest each loop was aimed while on, for its line when it goes off.
            words = text.split()
            for name, value in zip(words[2::2], words[3::2]):
                loud[name] = max(loud.get(name, 0), float(value))
            continue
        if what == 'loop+':
            if cue in on:
                problems.append(f'{sec:.2f} s: {cue} started while it was on')
            on[cue] = sec
            loud[cue] = 0
        elif what == 'loop-':
            if cue not in on:
                problems.append(f'{sec:.2f} s: {cue} stopped while it was off')
            else:
                text += f'   (on {sec - on.pop(cue):.1f} s, aimed {loud.get(cue, 0):.2f} at its loudest)'
        elif what in ('play', 'step'):
            count[cue] = count.get(cue, 0) + 1
            if cue in last and sec - last[cue] < 0.5 and cue not in REPEATING:
                problems.append(f'{sec:.2f} s: {cue} played again {sec - last[cue]:.2f} s after itself')
            last[cue] = sec
            if what == 'step' and count[cue] > 3:
                continue  # the first few steps are enough to read
        print(f'{sec:7.2f}  {what:6s} {text}')
    for cue, since in on.items():
        problems.append(f'{cue} is still on at the end (since {since:.2f} s)')
    for cue in once:
        if count.get(cue, 0) != 1:
            problems.append(f'{cue} was played {count.get(cue, 0)} times, not once')
    print()
    print('played: ' + ', '.join(f'{cue} x{n}' for cue, n in sorted(count.items())))
    print('\n'.join(['PROBLEMS:'] + problems) if problems else 'no problems: every loop started and stopped once at a time, nothing stacked'
          + (', and each of ' + ', '.join(once) + ' sounded once' if once else ''))
    return 1 if problems else 0


if __name__ == '__main__':
    sys.exit(main())
