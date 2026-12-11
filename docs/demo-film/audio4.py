"""LiveBags demo film sound design: 100 BPM bed + layered, synthesized foley-style SFX.

Hero sounds (zip, haptic buzz, coin, latch) are built as transient + body + tail, put in one shared
room, and sit ~12-15 dB over the bed. The music drops out before the final zip (silence -> hit).
"""
import numpy as np
from scipy import signal
from scipy.io import wavfile

SR = 48000
DUR = 30.4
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


def note_hz(m):
    return 440 * 2 ** ((m - 69) / 12)


# ================= v2 score: 124 BPM, F major (I-V-vi-IV) =================
B = 60 / 124
BAR = 4 * B
T = dict(hit=BAR, feat=2*BAR, f2=3*BAR, f3=4*BAR, ready=5*BAR, tap=6*BAR, press1=7*BAR, press2=7*BAR+B/2,
         print0=7*BAR+B, approved=7*BAR+2.6*B, dropout=8*BAR-B, zip0=8*BAR, zip1=8*BAR+3.1*B, drop=9*BAR,
         mont=11*BAR, end=13*BAR, fin=15.2*BAR)

def note_hz(m): return 440 * 2 ** ((m - 69) / 12)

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


def kick(t0, g=1.0):
    k = thump(120, 46, 0.32, 0.085); k[:len(click(1.5, 2000, 7000))] += click(1.5, 2000, 7000) * 0.5
    put(music, t0, k, g)
def clap(t0, g=1.0):
    n = int(0.25 * SR); x = np.zeros(n)
    for d in (0, 0.009, 0.019):
        i = int(d * SR); m = n - i
        x[i:] += rng.normal(size=m) * env_exp(m, 0.012 if d < 0.019 else 0.07)
    x = filt(x, "bandpass", [900, 6000], 2); bd = thump(220, 180, 0.08, 0.02) * 0.4; x[:len(bd)] += bd
    put(music, t0, fade_in(x, 0.5) * 0.55, g, pan=0.05)
def hat(t0, g=1.0, open_=False):
    n = int((0.22 if open_ else 0.05) * SR)
    x = filt(rng.normal(size=n), "highpass", 7500, 2) * env_exp(n, 0.06 if open_ else 0.012)
    put(music, t0, x * 0.35, g, pan=0.3)
def saw_note(m, dur, cutoff, det=(-0.006, 0, 0.006)):
    n = int(dur * SR); t = np.arange(n) / SR; x = np.zeros(n)
    for d in det: x += signal.sawtooth(2 * np.pi * note_hz(m) * (1 + d) * t)
    return filt(x / len(det), "lowpass", cutoff, 2)
def bassnote(t0, m, dur, g):
    n = int(dur * SR); t = np.arange(n) / SR
    x = np.tanh(1.8 * (np.sin(2*np.pi*note_hz(m)*t) + 0.4*filt(signal.sawtooth(2*np.pi*note_hz(m)*t), "lowpass", 900, 2)))
    e = np.minimum(1, t / 0.004) * np.minimum(1, (dur - t) / 0.02)
    put(music, t0, x * e, g)
def stab(t0, notes, dur, g, cutoff=3000):
    x = sum(saw_note(m, dur, cutoff) for m in notes) / len(notes)
    t = np.arange(len(x)) / SR
    x *= np.minimum(1, t / 0.005) * np.exp(-t / (dur * 0.5))
    put(music, t0, np.stack([x, np.roll(x, 300)], 1), g)
def lead(t0, m, dur, g):
    n = int(dur * SR); t = np.arange(n) / SR
    ph = 2*np.pi*note_hz(m)*t + 0.003*np.sin(2*np.pi*5.5*t)*np.minimum(1, t/0.15)*200
    x = (signal.square(ph, 0.35) * 0.4 + np.sin(ph)) * np.minimum(1, t / 0.01) * np.exp(-t / 0.35)
    x = filt(x, "lowpass", 5000, 2)
    put(music, t0, x, g, pan=-0.15); put(music, t0 + 0.18, x * 0.35, g, pan=0.6)  # echo
def riser(t0, t1, g=1.0, pitch=True):
    dur = t1 - t0; n = int(dur * SR); t = np.arange(n) / SR; k = t / dur
    w = whoosh(dur, 400, 9000) * 0.9
    x = w * (k ** 1.6)
    if pitch:
        f = 110 * 2 ** (3 * k ** 1.3)
        x += signal.sawtooth(2*np.pi*np.cumsum(f)/SR) * 0.18 * k ** 2
    x[-int(0.004*SR):] *= np.linspace(1, 0, int(0.004*SR))
    put(sfx, t0, np.stack([x, filt(x, "highpass", 300, 1)], 1), g)
def impact(t0, g=1.0, big=True):
    b = thump(85, 34, 1.2, 0.35) * 1.2
    n = int(1.6 * SR); cr = filt(rng.normal(size=n), "highpass", 3000, 2) * env_exp(n, 0.45) * 0.35
    put(sfx, t0, b, g); put(sfx, t0, np.stack([cr, np.roll(cr, 500)], 1), g * (1 if big else 0.5))
def sparkle(t0, g=1.0):
    for i, m in enumerate([84, 88, 91, 96, 100]):
        put(sfx, t0 + i * 0.045, bell([note_hz(m)], 1.0, 0.35), g * 0.5, pan=-0.6 + 0.3 * i)

# chords: F  C  Dm  Bb (bass roots)
CH = [([65, 69, 72], 41), ([64, 67, 72], 36), ([62, 65, 69], 38), ([62, 65, 70], 34)]
HOOK = [77, 76, 72, 74, 72, 69, 72, 81]   # one bar of eighths (F major hook)
groove_bars = [b for b in range(1, 13)]   # hit..end
for b in range(1, 13):
    t0 = b * BAR
    chord, root = CH[b % 4]
    build = 5 <= b < 9                      # breakdown from ready -> drop
    if b == 8: continue                     # the hero zip bar: near silence
    for q in range(4):
        tq = t0 + q * B
        if not build: kick(tq, 0.95)
        elif b == 7 and q == 0: kick(tq, 0.6)
        if q in (1, 3) and not build: clap(tq, 0.9)
        if not build: hat(tq + B / 2, 0.8, open_=(q == 3))
        for e in range(2):
            if not build: bassnote(tq + e * B / 2, root, B / 2 * 0.9, 0.32 if b >= 9 else 0.26)
    if build:
        pad_chord(t0, BAR * 0.98, chord, 0.22) if b < 8 else None
        for s in range(8): stab(t0 + s * B / 2, chord, 0.1, 0.05 + 0.02 * s / 8, 1200)
    else:
        for s in (0, 1.5, 3, 3.5) if b < 9 else (0, 0.75, 1.5, 2.5, 3, 3.5):
            stab(t0 + s * B, chord, 0.16, 0.16 if b >= 9 else 0.11, 3500 if b >= 9 else 2200)
    if b >= 9:  # drop hook lead
        for i, m in enumerate(HOOK):
            lead(t0 + i * B / 2, m - (0 if b % 2 else 2 * (i == 7)), B / 2 * 0.9, 0.16)
        pad_chord(t0, BAR, [c + 12 for c in chord], 0.1)
# intro bar: filtered pad under the ASMR zip
pad_chord(0.0, BAR * 0.95, [53, 57, 60, 65], 0.09)
# outro: sustained chord + logo
pad_chord(T['end'], 3.2, [53, 60, 65, 69, 72], 0.2)
bassnote(T['end'], 29, 1.6, 0.3)

# sidechain duck the music on kicks
duck = np.ones(N)
for b in range(1, 13):
    if 5 <= b < 9: continue
    for q in range(4):
        i = int((b * BAR + q * B) * SR); n = int(0.22 * SR)
        duck[i:i+n] = np.minimum(duck[i:i+n], 1 - 0.55 * np.exp(-np.arange(n) / (0.07 * SR))[:len(duck[i:i+n])])
music *= duck[:, None]

# ================= SFX =================
# HOOK: dry, close ASMR zip + coins + wink ping, riser into the hit
# INTRO: the bag's heartbeat (lub-dub every 2 beats), screen wakes on the hit
def heartbeat(t0, g):
    put(sfx, t0, thump(70, 42, 0.3, 0.07), g); put(sfx, t0 + 0.16, thump(62, 40, 0.3, 0.08), g * 0.65)
for i in range(4): heartbeat(0.04 + i * 2 * B * 0.5 + 0.0, 0.0)  # placeholder (silent)
for i in range(2): heartbeat(10 % (2 * B) * 0 + ((2 * B - (10 % (2 * B))) % (2 * B)) + 0.08 * 2 * B + i * 2 * B, 1.1)
for i in range(2): heartbeat(((2 * B - (10 % (2 * B))) % (2 * B)) + 0.08 * 2 * B + (i + 2) * 2 * B, 0.7)
put(sfx, 0.5, whoosh(0.9, 200, 1800), 0.25)
put(sfx, T['hit'] - 0.05, blip(1046.5, 0.25, 1.12), 0.4)
put(sfx, T['hit'], bell([note_hz(77), note_hz(84), note_hz(89)], 1.6, 0.5), 0.5)
riser(0.6, T['hit'], 0.55)
impact(T['hit'], 0.9)
# features
put(sfx, T['feat'] - 0.25, whoosh(0.5, 300, 4000), 0.5)
for i in range(4): put(sfx, T['feat'] + i * B, blip(880 + i * 110, 0.08, 1.0), 0.12)   # price ticks
put(sfx, T['f2'], haptic(0.28, 172), 0.85); put(sfx, T['f2'] + 2 * B, haptic(0.28, 172), 0.85)
put(sfx, T['f3'], bell([note_hz(84), note_hz(88), note_hz(91)], 1.4, 0.5), 0.55)
put(sfx, T['f3'], haptic(0.18, 180, 2, 0.06), 0.7)
for i in range(6): put(sfx, T['f3'] + 0.02 + i * 0.05, click(1.5, 3000, 9000), 0.25, pan=rng.uniform(-.7, .7))
# breakdown riser ready -> tap, then the tap
riser(T['ready'], T['tap'], 0.35, pitch=False)
put(sfx, T['ready'] + 0.3, whoosh(0.55, 300, 3500), 0.6)
put(sfx, T['ready'] + 0.85, click(2, 1500, 6000), 0.4)
put(sfx, T['tap'], tap(), 1.2)
put(sfx, T['tap'] + 0.02, zipper(0.24, 30, 40, 1.1), 1.0)   # half zip
put(sfx, T['tap'], haptic(0.16, 176), 0.8)
put(sfx, T['tap'] + 0.1, whoosh(0.42, 250, 2200), 0.55)     # sheet glides up
# Seed Vault: double press, fingerprint scan, approved
for tp in (T['press1'], T['press2']):
    put(sfx, tp, latch(False), 0.75); put(sfx, tp, haptic(0.08, 190), 0.55)
n = int((T['approved'] - T['print0']) * SR); tt = np.arange(n) / SR
scan = np.sin(2*np.pi*np.cumsum(600 + 900 * tt / tt[-1]) / SR) * 0.25 * np.minimum(1, tt / 0.05)
put(sfx, T['print0'], scan, 0.45)
put(sfx, T['approved'], bell([note_hz(81), note_hz(88)], 0.9, 0.3), 0.6)
put(sfx, T['approved'], haptic(0.2, 176), 0.8)
riser(T['print0'], T['dropout'], 0.65)                        # tension...
# ...then silence, and the hero zip (dry, loud, alone)
put(sfx, T['zip0'], zipper(T['zip1'] - T['zip0'], 16, 52, 1.6), 1.0)
put(sfx, T['zip0'] + 0.62, coins_inside(0.7), 0.85)
put(sfx, T['zip1'], latch(True), 1.2)
put(sfx, T['zip1'] + 0.02, haptic(0.36, 168), 1.0)
# THE DROP
impact(T['drop'], 1.25)
put(sfx, T['drop'] - 0.1, whoosh(0.3, 2000, 9000), 0.4)
sparkle(T['drop'] + 0.05, 0.9)
for i in range(14): put(sfx, T['drop'] + 0.03 + i * 0.04, coin_clink(0.6), 0.12, pan=rng.uniform(-.8, .8))
# montage: whoosh per feature
for i in range(4):
    ts = T['mont'] + i * 2 * B
    put(sfx, ts - 0.2, whoosh(0.4, 400, 5000), 0.45)
put(sfx, T['mont'] + 0.25, haptic(0.12, 170), 0.5)
put(sfx, T['mont'] + 2 * B, bell([note_hz(88), note_hz(95)], 0.8, 0.3), 0.4)
# end card: impact, little zip, wink sparkle
impact(T['end'] + 0.1, 0.7, big=False)
put(sfx, T['end'] + 1.6, zipper(0.7, 24, 44, 0.9), 0.9)
put(sfx, T['end'] + 2.32, latch(False), 0.9)
sparkle(T['end'] + 2.35, 0.7)

# room on sfx (short), music/sfx balance; duck music under the hero zip bar is already silent
ir_n = int(0.5 * SR); ir = rng.normal(size=ir_n) * env_exp(ir_n, 0.12); ir[0] = 6; ir /= np.abs(ir).sum() / 4
wet = np.stack([signal.fftconvolve(sfx[:, c], ir)[:N] for c in (0, 1)], 1)
mix = music * 0.8 + sfx * 0.85 + wet * 0.12
end = int(T['fin'] * SR + 0.9 * SR)
mix[end:] *= 0
f = int(0.5 * SR); mix[end - f:end] *= np.linspace(1, 0, f)[:, None]
mix /= np.max(np.abs(mix)) + 1e-9
wavfile.write("mix_raw.wav", SR, (mix * 0.5).astype(np.float32))
print("ok", T)
