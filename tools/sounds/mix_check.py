"""Reads what the game played, recorded by OpenAL Soft's wave writer, and says what needs no ears: how long, the
peak, how many samples sit at full scale (clipping), how loud it was second by second, and the hardest steps from one
sample to the next (a sound cut off or begun at once is a step; a crack or a knock is one too, so each is to be
looked up in the cue log by its second).

Recording a run (nothing comes out of the speakers): in the game's environment TREMOR_AUTOTEST_SOUND=1,
ALSOFT_DRIVERS=wave, ALSOFT_CONF=<file> with
    [general]
    drivers = wave
    frequency = 44100
    channels = stereo
    sample-type = int16
    hrtf = false
    [wave]
    file = <where the WAV goes>

usage: python tools/sounds/mix_check.py <recording.wav> [seconds a line of the loudness table covers, default 5]
"""
import sys
import wave

import numpy as np


def main():
    with wave.open(sys.argv[1], 'rb') as w:
        rate, channels = w.getframerate(), w.getnchannels()
        x = np.frombuffer(w.readframes(w.getnframes()), dtype='<i2').astype(float) / 32768
    x = x.reshape(-1, channels)
    span = float(sys.argv[2]) if len(sys.argv) > 2 else 5
    peak = np.max(np.abs(x))
    print(f'{len(x) / rate:.1f} s, {channels} channels at {rate} Hz; peak {20 * np.log10(peak + 1e-12):.1f} dBFS; '
          f'{int(np.sum(np.abs(x) >= 32767 / 32768))} samples at full scale')
    print('loudness, rms dBFS of the louder channel:')
    n = int(span * rate)
    for i in range(0, len(x), n):
        part = x[i:i + n]
        rms = 20 * np.log10(np.max(np.sqrt(np.mean(part ** 2, axis=0))) + 1e-12)
        pk = 20 * np.log10(np.max(np.abs(part)) + 1e-12)
        print(f'  {i / rate:6.0f} s  rms {rms:6.1f}  peak {pk:6.1f}  ' + '#' * max(0, int((rms + 70) / 2)))
    step = np.max(np.abs(np.diff(x, axis=0)), axis=1)
    print('the hardest steps between two samples (share of full scale), each at least 50 ms from the last:')
    shown = []
    for i in np.argsort(step)[::-1]:
        if all(abs(i - j) > 0.05 * rate for j in shown):
            shown.append(i)
            print(f'  {i / rate:8.2f} s  {step[i]:.3f}')
            if len(shown) == 12:
                break


if __name__ == '__main__':
    main()
