"""LiveBags demo film sound design: 100 BPM bed + layered, synthesized foley-style SFX.

Hero sounds (zip, haptic buzz, coin, latch) are built as transient + body + tail, put in one shared
room, and sit ~12-15 dB over the bed. The music drops out before the final zip (silence -> hit).
"""
import numpy as np
from scipy import signal
from scipy.io import wavfile

SR = 48000
DUR = 42.0
N = int(SR * DUR)
rng = np.random.default_rng(7)

music = np.zeros((N, 2))
sfx = np.zeros((N, 2))


def sos(kind, f, order=4):
    return signal.butter(order, f, btype=kind, fs=SR, output="sos")


def filt(x, kind, f, order=4):
    return signal.sosfilt(sos(kind, f, order), x)


def put(buf, t, x, gain=1.0, pan=0.0):
    """Mix mono or stereo x into buf at time t (s). pan -1..1."""
    i = int(t * SR)
    if x.ndim == 1:
        l = np.cos((pan + 1) * np.pi / 4)
        r = np.sin((pan + 1) * np.pi / 4)
        x = np.stack([x * l, x * r], axis=1) * np.sqrt(2)
    j = min(N, i + len(x))
    if j > i:
        buf[i:j] += x[: j - i] * gain


def env_exp(n, tau):
    return np.exp(-np.arange(n) / (tau * SR))


def fade_in(x, ms):
    k = int(ms * SR / 1000)
    if k > 0:
        x[:k] *= np.linspace(0, 1, k)
    return x


def db(x):
    return 10 ** (x / 20)


# ---------------- SFX building blocks ----------------

def click(ms=2.0, lo=2000, hi=9000):
    n = int(ms * SR / 1000) + 64
    x = rng.normal(size=n) * env_exp(n, ms / 1000 / 2.5)
    return fade_in(filt(x, "bandpass", [lo, hi], 2), 0.3)


def thump(f0=90, f1=50, dur=0.32, tau=0.09):
    n = int(dur * SR)
    t = np.arange(n) / SR
    f = f1 + (f0 - f1) * np.exp(-t / 0.05)
    ph = 2 * np.pi * np.cumsum(f) / SR
    return fade_in(np.sin(ph) * env_exp(n, tau), 1.5)


def whoosh(dur=0.7, f0=300, f1=2600, gain=1.0):
    n = int(dur * SR)
    x = rng.normal(size=n)
    out = np.zeros(n)
    blk = 512
    for s in range(0, n, blk):
        k = s / n
        fc = f0 * (f1 / f0) ** k
        b = filt(x[max(0, s - 2048): s + blk], "bandpass", [fc * 0.6, min(fc * 1.6, 20000)], 2)
        out[s: s + blk] = b[-len(out[s: s + blk]):]
    w = np.sin(np.pi * np.linspace(0, 1, n)) ** 1.6
    return out * w * gain


def coin_clink(bright=1.0):
    dur = 0.9
    n = int(dur * SR)
    t = np.arange(n) / SR
    x = np.zeros(n)
    for f, a, tau in [(2950, 1.0, 0.30), (4620, 0.7, 0.22), (6310, 0.5, 0.16), (8120, 0.35, 0.10), (1480, 0.25, 0.35)]:
        f *= 1 + rng.normal() * 0.01
        x += a * np.sin(2 * np.pi * f * t + rng.random() * 6) * np.exp(-t / tau)
    x = fade_in(x, 0.8) * 0.5
    x[: len(click(1.5, 3000, 12000))] += click(1.5, 3000, 12000) * 1.4 * bright
    return x


def coins_inside(dur=0.6):
    """Coins dropping into the bag: muffled jingles."""
    n = int(dur * SR)
    out = np.zeros(n)
    for k in range(7):
        c = coin_clink(0.5)
        c = filt(c, "lowpass", 3800, 2) * (0.55 - 0.05 * k)
        i = int((0.03 + k * dur / 8 + rng.random() * 0.02) * SR)
        j = min(n, i + len(c))
        out[i:j] += c[: j - i]
    return out


def tap():
    x = click(3, 900, 4000) * 0.9
    b = thump(180, 120, 0.06, 0.012) * 0.5
    y = np.zeros(int(0.08 * SR))
    y[: len(x)] += x
    y[: len(b)] += b
    return y


def zipper(dur, r0, r1, loud=1.0):
    """Plastic zipper: teeth clicks whose rate rises r0->r1 teeth/s, a resonant body per tooth,
    and fabric friction under it. Returns stereo, panned left->right with the slider."""
    n = int(dur * SR) + int(0.05 * SR)
    out = np.zeros(n)
    # tooth times (rate eases up then a touch faster at the end)
    t, times = 0.0, []
    while t < dur:
        k = t / dur
        rate = r0 + (r1 - r0) * (k ** 0.8)
        times.append(t)
        t += 1.0 / rate * (1 + rng.normal() * 0.08)
    body_n = int(0.007 * SR)
    bt = np.arange(body_n) / SR
    for i, tt in enumerate(times):
        a = (0.75 + 0.25 * rng.random()) * (0.7 + 0.3 * np.sin(np.pi * min(1, tt / dur)))
        c = click(1.2, 2500, 9000) * a
        f = 1100 * (1 + rng.normal() * 0.06)
        body = np.sin(2 * np.pi * f * bt) * np.exp(-bt / 0.0018) * 0.6 * a
        s = int(tt * SR)
        out[s: s + len(c)] += c[: max(0, min(len(c), n - s))]
        out[s: s + body_n] += body[: max(0, min(body_n, n - s))]
    # friction
    fr = filt(rng.normal(size=n), "bandpass", [1400, 5200], 2)
    speed = np.interp(np.arange(n) / SR, [0, dur * 0.15, dur * 0.85, dur, dur + 0.05], [0.2, 0.8, 1.0, 0.5, 0.0])
    out += fr * speed * 0.5
    out = fade_in(out, 1.0)
    out[-int(0.01 * SR):] *= np.linspace(1, 0, int(0.01 * SR))
    out *= loud
    pan = np.interp(np.arange(n), [0, n], [-0.5, 0.5])
    L = out * np.cos((pan + 1) * np.pi / 4)
    R = out * np.sin((pan + 1) * np.pi / 4)
    return np.stack([L, R], axis=1) * np.sqrt(2)


def haptic(dur=0.42, f=168, pulses=1, gap=0.09):
    """Phone vibration motor: a buzzy tone + case rattle + a little sub."""
    one_n = int(dur * SR)
    t = np.arange(one_n) / SR
    motor = np.tanh(2.5 * np.sin(2 * np.pi * f * t + 0.3 * np.sin(2 * np.pi * 7 * t)))
    rattle = filt(rng.normal(size=one_n), "bandpass", [250, 1400], 2) * (0.5 + 0.5 * np.sin(2 * np.pi * f * t))
    sub = np.sin(2 * np.pi * f / 2 * t) * 0.35
    e = np.minimum(1, t / 0.012) * np.minimum(1, (dur - t) / 0.03)
    one = (motor * 0.55 + rattle * 0.5 + sub) * e
    total = np.zeros(int((dur + gap) * pulses * SR) + 10)
    for p in range(pulses):
        s = int(p * (dur + gap) * SR)
        total[s: s + one_n] += one * (1 - 0.15 * p)
    return total


def blip(f=659.25, dur=0.16, bend=1.06):
    n = int(dur * SR)
    t = np.arange(n) / SR
    ff = f * (1 + (bend - 1) * np.minimum(1, t / 0.025))
    ph = 2 * np.pi * np.cumsum(ff) / SR
    x = (np.sin(ph) + 0.25 * np.sin(2 * ph) + 0.08 * np.sin(3 * ph)) * env_exp(n, 0.045)
    return fade_in(x, 2)


def bell(freqs, dur=1.6, tau=0.55):
    n = int(dur * SR)
    t = np.arange(n) / SR
    x = np.zeros(n)
    for i, f in enumerate(freqs):
        for d in (-0.003, 0.003):
            x += np.sin(2 * np.pi * f * (1 + d) * t) * np.exp(-t / (tau * (1 - i * 0.08)))
    return fade_in(x / (2 * len(freqs)), 3)


def latch(big=False):
    y = np.zeros(int(0.5 * SR))
    c = click(2.5, 1500, 8000) * 1.2
    b = thump(140, 90, 0.18, 0.04) * 0.8
    y[: len(c)] += c
    y[: len(b)] += b
    if big:
        s = thump(70, 42, 0.5, 0.16) * 0.9
        y[: len(s)] += s
    return y


# ---------------- music bed (100 BPM) ----------------
BEAT = 0.6
BAR = BEAT * 4


def note_hz(m):
    return 440 * 2 ** ((m - 69) / 12)


def pad_chord(t0, dur, notes, gain):
    n = int((dur + 1.2) * SR)
    t = np.arange(n) / SR
    x = np.zeros(n)
    for m in notes:
        for det in (-0.004, 0.0, 0.004):
            ph = 2 * np.pi * note_hz(m) * (1 + det) * t
            x += signal.sawtooth(ph) * 0.18 + np.sin(ph) * 0.5
    x = filt(x, "lowpass", 1400, 2)
    e = np.minimum(1, t / 0.45) * np.where(t < dur, 1, np.exp(-(t - dur) / 0.35))
    put(music, t0, x * e / len(notes), gain)


def pluck(t0, m, gain):
    n = int(0.5 * SR)
    t = np.arange(n) / SR
    ph = 2 * np.pi * note_hz(m) * t
    x = (np.sin(ph) + 0.3 * np.sin(2 * ph)) * env_exp(n, 0.12)
    put(music, t0, fade_in(x, 3), gain, pan=0.25 * np.sin(t0 * 2.1))


def kick(t0, gain):
    put(music, t0, thump(110, 48, 0.35, 0.1), gain)


# Fmaj7 | Dm9 | Bbmaj7 | C6/9  (MIDI)
CH = [[53, 57, 60, 64], [50, 57, 60, 64, 65], [46, 53, 57, 62], [48, 55, 62, 64, 69]]
bar_t = 2.4
k = 0
while bar_t < 40.8:
    if 25.8 <= bar_t < 27.6:
        bar_t = 27.6  # silence before the reveal, then back in on the result
    dur = min(BAR, 41.6 - bar_t)
    if bar_t < 25.8:
        dur = min(dur, 25.8 - bar_t)
    g = 0.32 if bar_t < 6 else 0.42
    if bar_t >= 27.6:
        g = 0.5
    pad_chord(bar_t, dur, CH[k % 4], g)
    k += 1
    bar_t += BAR
# arpeggio + soft kick in the feature section
t = 6.0
i = 0
arp = [72, 76, 79, 84, 81, 77, 74, 79]
while t < 25.8:
    if not (21.6 <= t < 23.1):
        pluck(t, arp[i % 8] - (5 if (int((t - 6) / BAR) % 2) else 0), 0.10)
    i += 1
    t += BEAT / 2
t = 6.0
while t < 25.8:
    kick(t, 0.55)
    t += BEAT * 2
t = 27.6
while t < 38.0:
    kick(t, 0.5)
    pluck(t + BEAT, 84, 0.07)
    t += BEAT * 2
# final chord rings out under the end card
pad_chord(39.6, 1.8, [41, 53, 57, 60, 64, 67], 0.55)

# ---------------- SFX timeline ----------------
put(sfx, 0.30, whoosh(0.32, 800, 3500) * 0.25)                 # anticipation
put(sfx, 0.62, thump(95, 52, 0.4, 0.11) * 1.0)                  # Bagsy lands
put(sfx, 0.62, filt(rng.normal(size=int(0.12 * SR)), "lowpass", 1800, 2) * env_exp(int(0.12 * SR), 0.03) * 0.35)
put(sfx, 1.60, coin_clink() * 0.5, pan=0.15)                     # HERO 1: coin into the open bag
put(sfx, 1.62, filt(coins_inside(0.35), "lowpass", 3000, 2) * 0.5)
put(sfx, 2.40, whoosh(0.9, 300, 2400) * 0.45, pan=0.3)           # Bagsy flies to the chip
put(sfx, 3.45, blip(659.25) * 0.35, pan=0.4)                     # chip lands (Bagsy voice, E5)
put(sfx, 3.90, whoosh(0.45, 600, 1800) * 0.18, pan=0.4)
for tt in [7.4, 8.6, 9.8, 11.0]:                                  # quiet price ticks
    put(sfx, tt, click(1.5, 3000, 9000) * 0.18, pan=0.4)
put(sfx, 13.2, haptic(0.45), gain=0.38, pan=0.3)                  # HERO 2: haptic steps
put(sfx, 15.0, haptic(0.45), gain=0.38, pan=0.3)
put(sfx, 18.0, thump(160, 90, 0.15, 0.03) * 0.5 + 0, pan=0.3)     # confetti pop
put(sfx, 18.0, click(4, 1500, 9000) * 0.6, pan=0.3)
put(sfx, 18.02, bell([1318.5, 1661.2, 1975.5, 2637.0], 1.8, 0.6) * 0.5, pan=0.3)
put(sfx, 23.1, whoosh(0.75, 200, 1200) * 0.35)                    # push-in
put(sfx, 24.05, tap(), gain=0.9)                                  # tap 1
put(sfx, 24.05, zipper(0.25, 70, 95), gain=1.9)                   # half zip
put(sfx, 24.05, haptic(0.18), gain=0.6)
put(sfx, 24.12, blip(830.6) * 0.3)                                # "1 more tap" pill (G#5)
put(sfx, 26.40, tap(), gain=0.95)                                 # tap 2
put(sfx, 26.40, zipper(0.85, 60, 175, loud=1.0), gain=2.6)       # HERO 3: the full zip
put(sfx, 26.62, coins_inside(0.6) * 0.75)
put(sfx, 26.95, haptic(0.22, pulses=2, gap=0.08), gain=0.45)       # haptic double buzz
put(sfx, 27.25, latch(big=True), gain=1.0)                         # zipped shut
put(sfx, 27.27, bell([1975.5, 2637.0, 3951.1], 1.4, 0.45) * 0.35, pan=0.2)  # sparkle + wink
put(sfx, 27.60, blip(659.25, 0.22) * 0.35)                         # "Profit bagged" chime (E5 -> B5)
put(sfx, 27.75, blip(987.8, 0.3) * 0.35)
put(sfx, 30.6, whoosh(0.8, 250, 1600) * 0.35, pan=-0.2)            # rotate to desk
put(sfx, 34.2, whoosh(0.7, 1600, 300) * 0.3, pan=0.2)              # rotate back
put(sfx, 35.0, bell([1046.5, 1318.5, 1568.0], 1.6, 0.5) * 0.4, pan=0.3)   # Seeker shimmer
for i in range(5):
    put(sfx, 35.3 + i * 0.16, blip([659.25, 740, 830.6, 880, 987.8][i], 0.12) * 0.16, pan=0.35)
put(sfx, 37.8, whoosh(0.7, 1200, 200) * 0.35)                      # phone leaves
put(sfx, 38.25, blip(659.25, 0.18) * 0.3, pan=-0.4)               # Bagsy pops in
put(sfx, 39.6, zipper(0.7, 60, 150), gain=2.0, pan=-0.4)          # final zip
put(sfx, 40.3, latch(big=True), gain=1.0, pan=-0.3)                # HERO 4: final latch
put(sfx, 40.32, bell([1318.5, 1975.5, 2637.0], 1.6, 0.5) * 0.3, pan=-0.3)

# ---------------- shared room on the SFX bus ----------------
ir_n = int(0.8 * SR)
ir = rng.normal(size=(ir_n, 2)) * np.exp(-np.arange(ir_n) / (0.18 * SR))[:, None]
ir = np.stack([filt(ir[:, 0], "lowpass", 5000, 2), filt(ir[:, 1], "lowpass", 5000, 2)], axis=1)
ir /= np.sqrt((ir ** 2).sum(axis=0))
wet = np.stack([signal.fftconvolve(sfx[:, c], ir[:, c])[:N] for c in range(2)], axis=1)
sfx_bus = sfx + wet * db(-20)

# ---------------- ducking: music dips under hero hits ----------------
duck = np.ones(N)
for t0, t1 in [(1.5, 2.1), (13.1, 13.8), (14.9, 15.6), (17.95, 18.6), (23.95, 24.6)]:
    a, b = int(t0 * SR), int(t1 * SR)
    duck[a:b] = np.minimum(duck[a:b], db(-6))
duck = signal.sosfiltfilt(sos("lowpass", 8, 1), duck)
music *= duck[:, None]
# fade the bed out at the very end
music[int(41.0 * SR):] *= np.linspace(1, 0, N - int(41.0 * SR))[:, None]
# low-shelf-ish weight: add a touch of sub from the kicks already in

mix = music * db(-7) + sfx_bus * db(0)
mix[-int(0.4 * SR):] *= np.linspace(1, 0, int(0.4 * SR))[:, None]
mix /= np.max(np.abs(mix)) * 1.12
wavfile.write("mix_raw.wav", SR, mix.astype(np.float32))
print("peak", np.max(np.abs(mix)))
