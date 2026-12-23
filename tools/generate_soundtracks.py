#!/usr/bin/env python3
"""
Procedural soundtrack generator for every genre in the app (see domain/Genres.kt): Chill House,
Drum & Bass, Dreamsynth, Metal/Rock, Synthwave, Reggae Vibe and 80s. Placeholder-quality stems you
can replace one at a time with your own recordings/Maschine loops (same format, same length).

Format of every stem: OGG Vorbis, 44.1 kHz, stereo, exactly 4 bars at that genre's BPM. The frame
count is cross-checked against domain/Genres.kt's hardcoded loopFrames (set_tempo's expect_frames) -
if you change a genre's BPM here, update it there too, and vice versa.
Loops are rendered with circular DSP, so reverb/delay tails wrap around and the loop is seamless.

Layers map onto Belgian speed-limit bands (see domain/SpeedLayers.kt and domain/Genres.kt for each
genre's own buildup curve), e.g. for Chill House:
  30 km/h: pad + melody   50: + bass   70: + hi-hats   90: + fuller groove + lead   120: + vocal chops

Keys (neighbours on the Camelot wheel, they share most notes and several chords), same five for every
genre: a_minor, c_major, d_minor, f_major, e_minor.
Per key:   pad_1..2, bass_1..2, melody_1..3, lead_1..2, vocal_1..2
Key-less:  drums/drums_light_1..2 (hats-only layer), drums/drums_intense_1..2 (kick+clap/groove layer)

usage: python generate_soundtracks.py [all|<genre id>] [all|drums|a_minor|c_major|d_minor|f_major|e_minor]
  genre ids: chillhouse, drumbass, dreamsynth, metalrock, synthwave, reggae, retro80s
"""
import os, sys, functools
import numpy as np
import soundfile as sf
from scipy.signal import butter, sosfilt

SR = 44100
BPM = 120
BEAT = 60.0 / BPM
BAR = BEAT * 4
N = int(round(SR * BAR * 4))          # recomputed per genre by set_tempo()
STEP = BEAT / 4

def set_tempo(bpm, expect_frames=None):
    """Reassigns the module-level timing globals every instrument function reads at call time, so
    the SAME toolkit renders any genre's tempo/loop length. expect_frames cross-checks against the
    value hardcoded in Kotlin (domain/Genres.kt) so the two can never silently drift apart."""
    global SR, BPM, BEAT, BAR, N, STEP
    BPM = bpm
    BEAT = 60.0 / BPM
    BAR = BEAT * 4
    N = int(round(SR * BAR * 4))
    STEP = BEAT / 4
    if expect_frames is not None:
        assert N == expect_frames, f'{bpm} BPM -> {N} frames, expected {expect_frames}'
    _IR.clear()  # the cached reverb impulse responses are padded to the OLD loop length

def midi(m): return 440.0 * 2.0 ** ((np.asarray(m, float) - 69) / 12)

# ------------------------------------------------------------------ DSP primitives
@functools.lru_cache(maxsize=None)
def _sos(fc, kind, order=2):
    return butter(order, min(fc, SR * 0.45) / (SR / 2), kind, output='sos')

def lp(x, fc, order=2): return sosfilt(_sos(float(fc), 'low', order), x, axis=0)
def hp(x, fc, order=2): return sosfilt(_sos(float(fc), 'high', order), x, axis=0)

def _sos_band(lo, hi, order=2):
    lo = max(20.0, lo); hi = min(SR * 0.45, hi)
    return butter(order, [lo / (SR / 2), hi / (SR / 2)], 'band', output='sos')

def bp(x, lo, hi, order=2): return sosfilt(_sos_band(float(lo), float(hi), order), x, axis=0)

def circ(fn, x):
    """Apply a causal filter to a loop without edge artefacts (tile x3, keep the middle copy)."""
    y = fn(np.concatenate([x, x, x], axis=0))
    return y[len(x):2 * len(x)]

def polyblep(ph, dt):
    out = np.zeros_like(ph)
    m = ph < dt; x = ph[m] / dt[m]; out[m] = x + x - x * x - 1
    m = ph > 1 - dt; x = (ph[m] - 1) / dt[m]; out[m] = x * x + x + x + 1
    return out

def saw(freq, n, ph0=0.0):
    f = np.broadcast_to(np.asarray(freq, float), (n,))
    dt = np.minimum(f / SR, 0.45)
    ph = (ph0 + np.cumsum(dt)) % 1.0
    return 2 * ph - 1 - polyblep(ph, dt)

def square(freq, n, pw=0.5, ph0=0.0): return saw(freq, n, ph0) - saw(freq, n, ph0 + pw)

def tri_wave(freq, n, ph0=0.0):
    """Band-limited triangle: integral of a band-limited square, re-normalised to +-1."""
    sq = square(freq, n, 0.5, ph0)
    y = np.cumsum(sq) / SR * freq * 4
    return y - y.mean()

def organ_tone(f, n, harmonics=(1, 2, 3, 4), amps=(1.0, 0.55, 0.30, 0.15), click=0.05):
    """Hammond-ish additive drawbar tone: a few sine harmonics plus a short percussive click."""
    t = np.arange(n) / SR
    y = np.zeros(n)
    for h, a in zip(harmonics, amps):
        y += a * np.sin(2 * np.pi * f * h * t)
    y *= 1.0 / sum(amps)
    y += click * np.sin(2 * np.pi * f * 6 * t) * np.exp(-t / 0.02)
    return y

def tt(d): return np.arange(int(round(d * SR))) / SR

def env(n, a, d, s, r):
    t = np.arange(n) / SR; dur = n / SR
    e = np.minimum(1, t / max(a, 1e-4)) * (s + (1 - s) * np.exp(-t / d))
    return e * np.clip((dur - t) / max(r, 1e-4), 0, 1)

def place(buf, start_s, sig, pan=0.0, g=1.0):
    th = (pan + 1) * np.pi / 4
    l, r = np.cos(th) * g, np.sin(th) * g
    s = int(round(start_s * SR)) % N; n = len(sig); pos = 0
    while pos < n:
        m = min(n - pos, N - s)
        buf[s:s + m, 0] += sig[pos:pos + m] * l
        buf[s:s + m, 1] += sig[pos:pos + m] * r
        pos += m; s = 0

_IR = {}
def _ir_fft(side, T):
    k = (side, T)
    if k not in _IR:
        r = np.random.default_rng(100 + side * 7 + int(T * 10))
        n = int(T * SR); t = np.arange(n) / SR
        ir = r.standard_normal(n) * np.exp(-t * 6.9 / T)
        ir = sosfilt(_sos(7000., 'low'), ir)
        ir[:int(0.012 * SR)] *= np.linspace(0, 1, int(0.012 * SR))
        ir /= np.sqrt(np.sum(ir ** 2))
        pad = np.zeros(N); pad[:n] = ir
        _IR[k] = np.fft.rfft(pad)
    return _IR[k]

def reverb(x, wet=0.3, T=2.2):
    """Circular FFT convolution: tails wrap around the loop. x: (N,) or (N,2). Returns (N,2)."""
    st = np.stack([x, x], 1) if x.ndim == 1 else x
    out = np.empty_like(st)
    for c in range(2):
        out[:, c] = np.fft.irfft(np.fft.rfft(st[:, c]) * _ir_fft(c, T), n=N)
    return st + wet * out

def pingpong(x, time_s, fb=0.5, taps=5, wet=0.35):
    mono = x if x.ndim == 1 else x.mean(1)
    out = np.zeros((N, 2))
    for k in range(1, taps + 1):
        out[:, k % 2] += np.roll(mono, int(round(k * time_s * SR))) * (fb ** k)
    st = np.stack([x, x], 1) if x.ndim == 1 else x
    return st + wet * out

def finish(st, rms, peak=0.92):
    if st.ndim == 1: st = np.stack([st, st], 1)
    st = circ(lambda z: lp(z, 16000, 1), st)
    r = np.sqrt(np.mean(st ** 2)) + 1e-9
    st = st * (rms / r)
    m = np.max(np.abs(st))
    if m > peak: st = np.tanh(st / peak) * peak
    return st.astype(np.float32)

# ------------------------------------------------------------------ harmony
QUAL = {'m9': [0, 3, 7, 10, 14], 'm7': [0, 3, 7, 10], 'maj7': [0, 4, 7, 11], 'maj9': [0, 4, 7, 11, 14],
        'add9': [0, 4, 7, 14], 'six': [0, 4, 7, 9]}
KEYS = {
    'a_minor': [(9, 'm9'), (5, 'maj7'), (0, 'add9'), (7, 'six')],      # Am9  Fmaj7  Cadd9  G6
    'c_major': [(0, 'maj9'), (9, 'm7'), (5, 'maj7'), (7, 'add9')],     # Cmaj9 Am7   Fmaj7  Gadd9
    'd_minor': [(2, 'm9'), (10, 'maj7'), (5, 'add9'), (0, 'add9')],    # Dm9  Bbmaj7 Fadd9  Cadd9
    'f_major': [(5, 'maj9'), (2, 'm7'), (10, 'maj7'), (0, 'add9')],    # Fmaj9 Dm7   Bbmaj7 Cadd9
    'e_minor': [(4, 'm9'), (0, 'maj7'), (7, 'add9'), (2, 'six')],      # Em9  Cmaj7  Gadd9  D6
}

def voicing(root, qual, center=60, lo=50, hi=74):
    notes = []
    for iv in QUAL[qual]:
        pc = (root + iv) % 12
        m = pc + 12 * round((center - pc) / 12)
        while m < lo: m += 12
        while m > hi: m -= 12
        notes.append(m)
    return sorted(set(notes))

def tones(root, qual, lo, hi):
    pcs = {(root + iv) % 12 for iv in QUAL[qual]}
    return [m for m in range(lo, hi + 1) if m % 12 in pcs]

def bass_note(root, octave_low=33):
    m = root + 12 * ((octave_low - root) // 12 + 1)
    while m < octave_low: m += 12
    return m

def pick_line(rng, bar_chords, events, lo, hi, prev=None):
    """events: list of (bar, ...) in order; returns midi note per event, stepwise-biased chord tones."""
    out = []
    for ev in events:
        b = ev[0]
        cands = tones(*bar_chords[b], lo, hi)
        if prev is None: prev = cands[len(cands) // 2]
        w = np.array([np.exp(-abs(c - prev) / 3.0) + (0.0 if c != prev else -0.5 * np.exp(0)) for c in cands])
        w = np.clip(w, 0.02, None); w /= w.sum()
        prev = int(rng.choice(cands, p=w)); out.append(prev)
    return out

# ------------------------------------------------------------------ instruments
def pluck_saw(f, dur, c_hi, c_lo, tau, amp_tau, detune=0.003):
    n = int(dur * SR); t = np.arange(n) / SR
    s = 0.6 * saw(f, n) + 0.4 * saw(f * (1 + detune), n, 0.3)
    dark, bright = lp(s, c_lo), lp(s, c_hi)
    y = dark + (bright - dark) * np.exp(-t / tau)
    return y * np.exp(-t / amp_tau) * np.minimum(1, t / 0.003) * np.minimum(1, (dur - t) / 0.02)

def bell(f, dur):
    n = int(dur * SR); t = np.arange(n) / SR
    y = np.sin(2 * np.pi * f * t + 2.4 * np.exp(-t / 0.18) * np.sin(2 * np.pi * f * 3.5 * t))
    y += 0.3 * np.sin(2 * np.pi * f * 2.0 * t) * np.exp(-t / 0.4)
    return y * np.exp(-t / 0.9) * np.minimum(1, t / 0.002) * np.minimum(1, (dur - t) / 0.05)

# ------------------------------------------------------------------ PADS
def pad_lush(chords, rng, cutoff=2600, drive=0.0, rms=0.085):
    buf = np.zeros((N, 2))
    d = BAR + 1.3; n = int(d * SR); e = env(n, 0.8, 1e9, 1.0, 1.3)
    for b, (root, q) in enumerate(chords):
        for m in voicing(root, q):
            for cents, pan in [(-15, -0.85), (-7, -0.4), (0, 0.0), (7, 0.4), (15, 0.85)]:
                place(buf, b * BAR, saw(midi(m) * 2 ** (cents / 1200), n, rng.random()) * e, pan, 0.10)
    buf = circ(lambda x: lp(x, cutoff), buf)
    if drive > 0: buf = np.tanh(buf * (1 + drive * 5)) / (1 + drive * 1.5)
    return finish(reverb(buf, 0.35, 3.0), rms)

def pad_pulse(chords, rng, cutoff=3400, drive=0.0, rms=0.085):
    buf = np.zeros((N, 2)); vel = [1, .45, .7, .45, .9, .45, .7, .45]
    n = int(0.62 * SR); e = env(n, 0.004, 0.22, 0.2, 0.12)
    for b, (root, q) in enumerate(chords):
        for i in range(8):
            for m in voicing(root, q, center=64):
                for cents, pan in [(-9, -0.6), (0, 0.0), (9, 0.6)]:
                    place(buf, b * BAR + i * BEAT / 2, saw(midi(m) * 2 ** (cents / 1200), n, rng.random()) * e, pan, 0.11 * vel[i])
    buf = circ(lambda x: lp(x, cutoff), buf)
    if drive > 0: buf = np.tanh(buf * (1 + drive * 5)) / (1 + drive * 1.5)
    buf = pingpong(buf, BEAT * 0.75, 0.45, 4, 0.30)
    return finish(reverb(buf, 0.30, 2.2), rms)

def pad_skank(chords, rng, cutoff=2200, rms=0.085):
    """Off-beat organ chop (reggae skank): short stabs on the '&' of each beat only, organ timbre."""
    buf = np.zeros((N, 2))
    n = int(0.22 * SR); e = env(n, 0.003, 0.08, 0.15, 0.10)
    for b, (root, q) in enumerate(chords):
        for i in (1, 3, 5, 7):  # the off-beat 8th of each quarter
            for m in voicing(root, q, center=62):
                place(buf, b * BAR + i * BEAT / 2, lp(organ_tone(midi(m), n), cutoff) * e, 0.0, 0.16)
    buf = circ(lambda x: lp(x, cutoff), buf)
    return finish(reverb(buf, 0.22, 1.6), rms)

def pad_power(chords, rng, cutoff=2600, drive=0.6, gate_s=0.20, rms=0.10):
    """Metal/rock power-chord pad: root+fifth only (no third), re-triggered every 8th note and
    heavily saturated - a rhythmic 'chug' instead of a sustained wash."""
    buf = np.zeros((N, 2))
    n = int(gate_s * SR + 0.05 * SR); e = env(n, 0.002, 0.08, 0.15, 0.03)
    for b, (root, q) in enumerate(chords):
        r = bass_note(root, 40)
        for i in range(8):
            for m, pan in [(r, -0.3), (r + 7, 0.3), (r + 12, 0.0)]:
                s = saw(midi(m), n, rng.random()) + saw(midi(m) * 1.01, n, rng.random())
                place(buf, b * BAR + i * BEAT / 2, s * e, pan, 0.09)
    buf = circ(lambda x: lp(x, cutoff), buf)
    buf = np.tanh(buf * (1 + drive * 7)) / (1 + drive * 2)
    return finish(buf, rms)

def pad_soft(chords, rng, cutoff=1600, rms=0.09):
    """Dreamsynth: pure sine/triangle stack, long slow attack - airy, non-buzzy."""
    buf = np.zeros((N, 2))
    d = BAR + 1.6; n = int(d * SR); e = env(n, 1.4, 1e9, 1.0, 1.6)
    for b, (root, q) in enumerate(chords):
        for m in voicing(root, q, center=66):
            f = midi(m)
            for cents, pan in [(-10, -0.7), (0, 0.0), (10, 0.7)]:
                t = np.arange(n) / SR
                y = np.sin(2 * np.pi * f * 2 ** (cents / 1200) * t) + 0.3 * tri_wave(f * 2 ** (cents / 1200), n)
                place(buf, b * BAR, y * e, pan, 0.11)
    buf = circ(lambda x: lp(x, cutoff), buf)
    return finish(reverb(buf, 0.45, 3.6), rms)

# ------------------------------------------------------------------ BASS
def bass_drive(chords, rng, cutoff=1900, drive=0.0, rms=0.11):
    buf = np.zeros((N, 2)); vel = [1, .6, .75, .6, .9, .6, .75, .6]
    for b, (root, q) in enumerate(chords):
        base = bass_note(root)
        for i in range(8):
            m = base + (12 if (b in (1, 3) and i == 7) else 0)
            f = float(midi(m)); dur = 0.30
            n = int(dur * SR)
            sig = 0.7 * pluck_saw(f, dur, cutoff, 240, 0.11, 0.5) + 0.6 * np.sin(2 * np.pi * f * np.arange(n) / SR) * env(n, 0.003, 0.4, 0.5, 0.05)
            if drive > 0: sig = np.tanh(sig * (1 + drive * 6)) / (1 + drive * 2)
            place(buf, b * BAR + i * BEAT / 2, sig, 0, 0.5 * vel[i])
    return finish(buf, rms)

def bass_sync(chords, rng, cutoff=700, drive=0.0, rms=0.11, pat=None):
    buf = np.zeros((N, 2))
    pat = pat or [(0, 0, 3), (3, 0, 2), (6, 12, 2), (8, 0, 3), (11, 7, 2), (14, 12, 2)]
    for b, (root, q) in enumerate(chords):
        base = bass_note(root)
        for step, off, ln in pat:
            f = float(midi(base + off)); dur = ln * STEP * 0.92 + 0.04; n = int(dur * SR); t = np.arange(n) / SR
            sig = 0.55 * lp(square(f, n, 0.42), cutoff) + 0.7 * np.sin(2 * np.pi * f * t) + 0.25 * lp(saw(f, n), cutoff * 2)
            sig *= env(n, 0.004, 1e9, 1.0, 0.04)
            if drive > 0: sig = np.tanh(sig * (1 + drive * 6)) / (1 + drive * 2)
            place(buf, b * BAR + step * STEP, sig, 0, 0.5)
    return finish(buf, rms)

def bass_reese(chords, rng, cutoff=1100, detune=0.018, rms=0.13):
    """Drum & bass reese: two detuned saws with a slow phasing LFO on the detune - the classic growl."""
    buf = np.zeros((N, 2))
    for b, (root, q) in enumerate(chords):
        base = bass_note(root, 28)
        n = int((BAR + 0.1) * SR); t = np.arange(n) / SR
        f = midi(base)
        lfo = 1 + detune * np.sin(2 * np.pi * 0.18 * t + rng.random() * 6.28)
        s1 = saw(f, n); s2 = saw(f * lfo, n, 0.5)
        y = lp(s1 + s2, cutoff) * env(n, 0.01, 1e9, 1.0, 0.05)
        place(buf, b * BAR, y, 0, 0.42)
    return finish(buf, rms)

# ------------------------------------------------------------------ MELODY
def mel_arp(chords, rng, cutoff=5200, rms=0.07):
    buf = np.zeros((N, 2)); seqs = [[0, 1, 2, 3, 4, 3, 2, 1], [1, 2, 3, 4, 5, 4, 3, 2]]
    for b, (root, q) in enumerate(chords):
        ct = tones(root, q, 62, 88); seq = seqs[b % 2]
        for i in range(16):
            m = ct[min(seq[i % 8] + (2 if b >= 2 and i >= 8 else 0), len(ct) - 1)]
            v = 1.0 if i % 4 == 0 else (0.7 if i % 2 == 0 else 0.5)
            place(buf, b * BAR + i * STEP, pluck_saw(float(midi(m)), 0.5, cutoff, 900, 0.09, 0.2), (-0.3 if i % 2 else 0.3), 0.35 * v)
    buf = pingpong(buf, BEAT * 0.75, 0.5, 5, 0.45)
    return finish(reverb(buf, 0.22, 1.8), rms)

def mel_bell(chords, rng, rms=0.065):
    buf = np.zeros((N, 2)); steps = [[0, 6, 10], [3, 8, 13], [0, 6, 12], [4, 8, 14]]
    ev = [(b, st) for b in range(4) for st in steps[b]]
    notes = pick_line(rng, chords, ev, 74, 93)
    for (b, st), m in zip(ev, notes):
        place(buf, b * BAR + st * STEP, bell(float(midi(m)), 2.2), rng.uniform(-0.5, 0.5), 0.30)
    buf = pingpong(buf, BEAT * 0.75, 0.55, 6, 0.55)
    return finish(reverb(buf, 0.45, 3.4), rms)

def mel_dotted(chords, rng, cutoff=3600, rms=0.07):
    buf = np.zeros((N, 2)); steps = [0, 3, 6, 8, 11, 14]; seq = [0, 1, 2, 3, 2, 1]
    for b, (root, q) in enumerate(chords):
        ct = tones(root, q, 55, 79)
        for i, st in enumerate(steps):
            m = ct[min(seq[i] + (1 if b % 2 else 0), len(ct) - 1)]
            place(buf, b * BAR + st * STEP, pluck_saw(float(midi(m)), 0.62, cutoff, 650, 0.12, 0.28), 0.0, 0.34 * (1.0 if i % 3 == 0 else 0.75))
    buf = pingpong(buf, BEAT * 0.5, 0.45, 5, 0.38)
    return finish(reverb(buf, 0.25, 2.0), rms)

def mel_pulse(chords, rng, cutoff=5000, pw=0.3, rms=0.07):
    """Synthwave/retro/DnB: bright square/pulse-wave arpeggio (distinct from mel_arp's saw pluck)."""
    buf = np.zeros((N, 2)); seqs = [[0, 2, 4, 2, 1, 2, 4, 2], [0, 1, 2, 4, 3, 2, 1, 2]]
    for b, (root, q) in enumerate(chords):
        ct = tones(root, q, 64, 86); seq = seqs[b % 2]
        for i in range(16):
            m = ct[min(seq[i % 8], len(ct) - 1)]
            n = int(0.16 * SR); f = midi(m)
            y = lp(square(f, n, pw), cutoff) * env(n, 0.002, 0.1, 0.2, 0.03)
            place(buf, b * BAR + i * STEP, y, (-0.3 if i % 2 else 0.3), 0.3 if i % 4 == 0 else 0.2)
    buf = pingpong(buf, BEAT * 0.75, 0.4, 5, 0.35)
    return finish(buf, rms)

def mel_organ(chords, rng, cutoff=2600, rms=0.08):
    """Reggae: upbeat organ chord stabs with a Leslie-ish wobble (distinct timbre from the skank pad)."""
    buf = np.zeros((N, 2))
    n = int(0.3 * SR); e = env(n, 0.003, 0.14, 0.1, 0.15)
    for b, (root, q) in enumerate(chords):
        for i in (1, 3, 5, 7):
            for m in voicing(root, q, center=66):
                f = midi(m); t = np.arange(n) / SR
                wob = 1 + 0.01 * np.sin(2 * np.pi * 6 * t)
                y = lp(organ_tone(f, n) * wob, cutoff) * e
                place(buf, b * BAR + i * BEAT / 2, y, 0.0, 0.14)
    return finish(reverb(buf, 0.2, 1.4), rms)

def mel_riff(chords, rng, cutoff=3400, drive=0.5, rms=0.08):
    """Metal: a palm-muted power-chord riff (root+fifth, gated) instead of a melodic pluck line."""
    buf = np.zeros((N, 2)); pat = [0, 0, 7, 0, 3, 0, 5, 0, 0, 0, 7, 0, 10, 7, 5, 3]
    for b, (root, q) in enumerate(chords):
        base = bass_note(root, 43)
        for i, off in enumerate(pat):
            n = int(0.14 * SR); f = midi(base + off); t = np.arange(n) / SR
            y = lp(saw(f, n) + saw(f * 1.5, n, 0.3), cutoff) * env(n, 0.001, 0.05, 0.1, 0.02)
            y = np.tanh(y * (1 + drive * 6)) / (1 + drive * 1.5)
            place(buf, b * BAR + i * STEP, y, 0.0, 0.22 if i % 4 == 0 else 0.15)
    return finish(buf, rms)

# ------------------------------------------------------------------ LEAD
def _lead_voice(freqs, n):
    t = np.arange(n) / SR
    vib = 1 + 0.006 * np.sin(2 * np.pi * 5.3 * t) * np.clip((t - 0.22) / 0.3, 0, 1)
    f = freqs * vib
    return 0.5 * saw(f, n) + 0.5 * saw(f * 1.0045, n, 0.37), 0.5 * saw(f * 0.9955, n, 0.71) + 0.5 * saw(f, n, 0.12)

def lead_soft(chords, rng, cutoff=3200, rms=0.065):
    """Dreamsynth lead: breathy sine + triangle, no saw grit - a much softer alternative to lead_sing/lead_hook."""
    rhy = [[(0, 2.5), (2.5, 1.5)], [(0, 1.5), (1.5, 1.0), (2.5, 1.5)], [(0, 2.5), (2.5, 1.5)], [(0, 1.0), (1.0, 1.5), (2.5, 1.5)]]
    ev = [(b, st, d) for b in range(4) for st, d in rhy[b]]
    notes = pick_line(rng, chords, ev, 69, 84)
    buf = np.zeros((N, 2))
    for (b, st, d), m in zip(ev, notes):
        dur = d * BEAT + 0.5; n = int(dur * SR); f = midi(m); t = np.arange(n) / SR
        vib = 1 + 0.004 * np.sin(2 * np.pi * 4.5 * t) * np.clip((t - 0.3) / 0.4, 0, 1)
        y = np.sin(2 * np.pi * f * vib * t) + 0.35 * tri_wave(f * vib, n)
        y = lp(y, cutoff) * env(n, 0.09, 1e9, 1.0, 0.5)
        place(buf, b * BAR + st * BEAT, y, -0.4, 0.17); place(buf, b * BAR + st * BEAT, y, 0.4, 0.17)
    return finish(reverb(buf, 0.5, 3.8), rms)

def lead_sing(chords, rng, cutoff=4200, drive=0.0, rms=0.075):
    rhy = [[(0, 2.5), (2.5, 1.5)], [(0, 1.5), (1.5, 1.0), (2.5, 1.5)], [(0, 2.5), (2.5, 1.5)], [(0, 1.0), (1.0, 1.5), (2.5, 1.5)]]
    ev = [(b, st, d) for b in range(4) for st, d in rhy[b]]
    notes = pick_line(rng, chords, ev, 69, 88)
    buf = np.zeros((N, 2)); prev_f = float(midi(notes[-1]))
    for (b, st, d), m in zip(ev, notes):
        dur = d * BEAT + 0.35; n = int(dur * SR); f1 = float(midi(m))
        g = int(0.09 * SR); freqs = np.full(n, f1)
        freqs[:g] = np.exp(np.linspace(np.log(prev_f), np.log(f1), g))
        l, r = _lead_voice(freqs, n)
        e = env(n, 0.05, 1e9, 1.0, 0.35)
        if drive > 0:
            l = np.tanh(l * (1 + drive * 5)) / (1 + drive * 1.5); r = np.tanh(r * (1 + drive * 5)) / (1 + drive * 1.5)
        place(buf, b * BAR + st * BEAT, lp(l, cutoff) * e, -0.5, 0.20); place(buf, b * BAR + st * BEAT, lp(r, cutoff) * e, 0.5, 0.20)
        prev_f = f1
    buf = pingpong(buf, BEAT * 0.75, 0.5, 5, 0.38)
    return finish(reverb(buf, 0.38, 3.2), rms)

def lead_hook(chords, rng, cutoff=6500, drive=0.0, rms=0.075):
    rhy = [[(0, .5), (.5, .5), (1, 1), (2, .5), (2.5, .5), (3, 1)], [(0, 1), (1, .5), (1.5, .5), (2, 1.5), (3.5, .5)],
           [(0, .5), (.5, .5), (1, 1), (2, .5), (2.5, .5), (3, 1)], [(0, 1.5), (1.5, .5), (2, 1), (3, .5), (3.5, .5)]]
    ev = [(b, st, d) for b in range(4) for st, d in rhy[b]]
    notes = pick_line(rng, chords, ev, 67, 86)
    buf = np.zeros((N, 2))
    for (b, st, d), m in zip(ev, notes):
        dur = d * BEAT * 0.95 + 0.12; n = int(dur * SR); f = float(midi(m)); t = np.arange(n) / SR
        for det, pan in [(0.995, -0.45), (1.005, 0.45)]:
            raw = 0.6 * saw(f * det, n, rng.random()) + 0.4 * square(f * det, n, 0.45)
            dark, bright = lp(raw, 1500), lp(raw, cutoff)
            y = (dark + (bright - dark) * np.exp(-t / 0.16)) * env(n, 0.004, 0.35, 0.55, 0.06)
            if drive > 0: y = np.tanh(y * (1 + drive * 6)) / (1 + drive * 2)
            place(buf, b * BAR + st * BEAT, y, pan, 0.20)
    buf = pingpong(buf, BEAT * 0.5, 0.45, 5, 0.32)
    return finish(reverb(buf, 0.26, 2.2), rms)


# ------------------------------------------------------------------ VOCAL CHOPS
def _vowel_voice(f, dur, vowel):
    n = int(dur * SR); t = np.arange(n) / SR
    raw = 0.55 * saw(f, n) + 0.30 * saw(f * 2.003, n, 0.2) + 0.15 * saw(f * 3.001, n, 0.4)
    f1, f2 = (330.0, 850.0) if vowel == 'oo' else (650.0, 1150.0)
    formant = bp(raw, f1 - 70, f1 + 70) + 0.65 * bp(raw, f2 - 120, f2 + 120)
    vib = 1 + 0.004 * np.sin(2 * np.pi * 5.5 * t) * np.clip((t - 0.12) / 0.2, 0, 1)
    return formant * vib

def vocal_oh(chords, rng):
    """Short, chopped 'ooh' stabs on the off-beat, like a classic house vocal sample."""
    buf = np.zeros((N, 2)); steps = [2, 6, 10, 14]
    ev = [(b, s) for b in range(4) for s in steps]
    notes = pick_line(rng, chords, ev, 64, 79)
    for (b, s), m in zip(ev, notes):
        dur = STEP * 1.8
        y = _vowel_voice(float(midi(m)), dur, 'oo') * env(int(dur * SR), 0.012, 0.09, 0.25, 0.10)
        place(buf, b * BAR + s * STEP, y, rng.uniform(-0.3, 0.3), 0.30)
    buf = pingpong(buf, BEAT * 0.75, 0.42, 4, 0.35)
    return finish(reverb(buf, 0.30, 2.0), 0.065)

def vocal_hook(chords, rng):
    """Longer 'aah' phrase once per bar, the vocal hook that only shows up at full speed."""
    buf = np.zeros((N, 2)); steps = [0, 6, 10]   # beats 0, 1.5, 2.5 (in 16th-note STEP units)
    ev = [(b, s) for b in range(4) for s in steps]
    notes = pick_line(rng, chords, ev, 67, 83)
    for (b, s), m in zip(ev, notes):
        dur = BEAT * 1.3
        y = _vowel_voice(float(midi(m)), dur, 'ah') * env(int(dur * SR), 0.03, 0.4, 0.5, 0.25)
        place(buf, b * BAR + s * STEP, y, 0.0, 0.26)
    buf = pingpong(buf, BEAT, 0.4, 4, 0.30)
    return finish(reverb(buf, 0.40, 2.8), 0.065)

# ------------------------------------------------------------------ DRUMS
_dr = np.random.default_rng(5)
def kick(vel=1.0):
    t = tt(0.42); f = 44 + 120 * np.exp(-t * 38)
    body = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 7.5)
    click = hp(_dr.standard_normal(len(t)), 2500) * np.exp(-t * 400) * 0.25
    return (body + click) * vel
def snare(vel=1.0):
    t = tt(0.30); n = hp(_dr.standard_normal(len(t)), 1300)
    return (n * np.exp(-t * 17) * 0.8 + np.sin(2 * np.pi * 190 * t) * np.exp(-t * 28) * 0.55) * vel
def clap(vel=1.0):
    t = tt(0.26); y = np.zeros(len(t)); nz = lp(hp(_dr.standard_normal(len(t)), 900), 5500)
    for o in (0, 0.011, 0.023): 
        k = int(o * SR); y[k:] += nz[:len(t) - k] * np.exp(-np.arange(len(t) - k) / SR * 90)
    y += nz * np.exp(-t * 20) * 0.5
    return y * vel * 0.7
def hat(vel=1.0, dec=75): t = tt(0.1); return hp(_dr.standard_normal(len(t)), 7000) * np.exp(-t * dec) * vel
def ohat(vel=1.0): t = tt(0.35); return hp(_dr.standard_normal(len(t)), 6000) * np.exp(-t * 11) * vel
def rim(vel=1.0): t = tt(0.08); return (np.sin(2 * np.pi * 1700 * t) * 0.5 + hp(_dr.standard_normal(len(t)), 2500) * 0.5) * np.exp(-t * 90) * vel
def shaker(vel=1.0): t = tt(0.09); return hp(lp(_dr.standard_normal(len(t)), 9500), 4500) * np.minimum(1, t / 0.012) * np.exp(-t * 38) * vel
def tom(f0, vel=1.0): t = tt(0.4); f = f0 * (1 + 0.35 * np.exp(-t * 20)); return np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 9) * vel
def crash(vel=1.0): t = tt(2.2); return hp(_dr.standard_normal(len(t)), 5000) * np.exp(-t * 2.2) * vel

def build_drums(hits):
    dry = np.zeros((N, 2)); bus = np.zeros((N, 2))
    for step, sig, g, pan, wetbus in hits:
        place(bus if wetbus else dry, step * STEP, sig, pan, g)
    tail = reverb(bus, 1.0, 0.45) - bus                       # pure reverb tail of the snare/clap bus
    return dry + bus + 0.55 * tail

# RHYTHM_LIGHT ("a little hi-hat" at 70 km/h): hats/shaker/rim ONLY, no kick or clap, so it
# layers cleanly under RHYTHM_INTENSE once that fades in at 90+.
def drums_light_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(1, 95), 0.22 if s % 4 == 0 else 0.13, -0.25, 0) for s in range(0, 16, 2)]
        h += [(o + s, shaker(), 0.11, 0.30, 0) for s in range(1, 16, 2)]
        h += [(o + 14, rim(), 0.22, 0.15, 0)]
    return finish(build_drums(h), 0.060)

def drums_light_2():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(1, 105), 0.20, 0.30, 0) for s in range(0, 16)]
        h += [(o + s, shaker(), 0.12, -0.30, 0) for s in (1, 5, 9, 13)]
        h += [(o + 6, rim(), 0.20, -0.15, 0), (o + 14, rim(), 0.24, 0.15, 0)]
    return finish(build_drums(h), 0.060)

# RHYTHM_INTENSE ("full groove" from 90 km/h): classic four-on-the-floor house kick + clap/snare
# on 2 & 4. No closed hats here (RHYTHM_LIGHT supplies those) so the two layers add, not overlap.
def drums_intense_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, kick(), 0.95, 0, 0) for s in (0, 4, 8, 12)]
        h += [(o + 4, clap(), 0.55, 0, 1), (o + 12, clap(), 0.55, 0, 1)]
        h += [(o + s, ohat(0.5), 0.14, 0.35, 0) for s in (2, 10)]
    for i, s in enumerate(range(12, 16)):                      # snare roll into the loop point
        h.append((48 + s, snare(), 0.25 + 0.12 * i, 0, 1))
    return finish(build_drums(h), 0.100)

def drums_intense_2():
    h = [(0, crash(), 0.18, 0, 0)]
    for b in range(4):
        o = b * 16
        h += [(o + s, kick(), 0.95, 0, 0) for s in (0, 4, 8, 12)]
        h += [(o + 4, snare(), 0.55, 0, 1), (o + 12, snare(), 0.55, 0, 1), (o + 12, clap(), 0.35, 0, 1)]
        h += [(o + s, ohat(0.55), 0.16, -0.35, 0) for s in (6, 14)]
    h += [(48 + 13, tom(150), 0.45, -0.4, 1), (48 + 14, tom(115), 0.5, 0.0, 1), (48 + 15, tom(90), 0.55, 0.4, 1)]
    return finish(build_drums(h), 0.100)

def build_drums_gated(hits, gate_s=0.16, tail_gain=1.3):
    """Like build_drums, but the reverb tail on the wet bus is cut off abruptly (the 80s 'gated
    reverb' trick) instead of decaying smoothly - a hard-edged envelope follows each wet hit."""
    dry = np.zeros((N, 2)); bus = np.zeros((N, 2)); mask = np.zeros(N)
    gate_len = int(gate_s * SR)
    for step, sig, g, pan, wetbus in hits:
        place(bus if wetbus else dry, step * STEP, sig, pan, g)
        if wetbus:
            s0 = int(round(step * STEP * SR)) % N
            for k in range(gate_len):
                mask[(s0 + k) % N] = 1.0
    tail = reverb(bus, 1.0, 0.5) - bus
    return dry + bus + tail_gain * tail * mask[:, None]

# ---- Drum & Bass: breakbeat ----
def drums_light_breakbeat_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(1, 130), 0.22 if s % 4 == 0 else 0.13, -0.2, 0) for s in range(16)]
        h += [(o + s, shaker(), 0.10, 0.25, 0) for s in (2, 6, 10, 14)]
    return finish(build_drums(h), 0.065)

def drums_light_breakbeat_2():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(1, 140), 0.20, 0.2, 0) for s in range(0, 16, 2)]
        h += [(o + s, ohat(0.4), 0.14, -0.3, 0) for s in (6, 14)]
        h += [(o + s, shaker(), 0.12, 0.3, 0) for s in (1, 5, 9, 13)]
    return finish(build_drums(h), 0.065)

def drums_intense_breakbeat_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + 0, kick(), 0.95, 0, 0), (o + 10, kick(), 0.85, 0, 0), (o + 7, kick(0.45), 0.4, 0, 0)]
        h += [(o + 4, snare(), 0.85, 0, 1), (o + 12, snare(), 0.85, 0, 1)]
    for i, s in enumerate(range(12, 16)):
        h.append((48 + s, snare(0.3 + 0.15 * i), 0.3 + 0.15 * i, 0, 1))
    return finish(build_drums(h), 0.11)

def drums_intense_breakbeat_2():
    h = [(0, crash(), 0.2, 0, 0)]
    for b in range(4):
        o = b * 16
        h += [(o + 0, kick(), 0.95, 0, 0), (o + 6, kick(0.7), 0.6, 0, 0), (o + 10, kick(), 0.85, 0, 0), (o + 14, kick(0.6), 0.5, 0, 0)]
        h += [(o + 4, snare(), 0.85, 0, 1), (o + 12, snare(), 0.85, 0, 1)]
    return finish(build_drums(h), 0.11)

# ---- Dreamsynth: airy, minimal ----
def drums_light_airy_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, shaker(0.5), 0.07, 0.2, 1) for s in (2, 6, 10, 14)]
    return finish(build_drums(h), 0.045)

def drums_light_airy_2():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(0.5, 60), 0.08, -0.2, 1) for s in (0, 4, 8, 12)]
        h += [(o + s, shaker(0.4), 0.06, 0.25, 1) for s in (6, 14)]
    return finish(build_drums(h), 0.045)

def drums_intense_airy_1():
    h = [(0, kick(0.55), 0.5, 0, 1), (8, kick(0.5), 0.45, 0, 1)]
    h += [(12, rim(0.4), 0.25, 0.2, 1)]
    return finish(build_drums(h), 0.055)

def drums_intense_airy_2():
    h = [(0, kick(0.5), 0.45, 0, 1), (8, kick(0.55), 0.5, 0, 1), (4, rim(0.35), 0.2, -0.2, 1), (12, rim(0.35), 0.2, 0.2, 1)]
    return finish(build_drums(h), 0.055)

# ---- Metal/Rock: double-kick ----
def drums_light_metalhat_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(1, 100), 0.20 if s % 4 == 0 else 0.13, -0.15, 0) for s in range(0, 16, 2)]
        h += [(o + 14, rim(), 0.22, 0.2, 0)]
    return finish(build_drums(h), 0.06)

def drums_light_metalhat_2():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(1, 110), 0.18, 0.15, 0) for s in range(16)]
    return finish(build_drums(h), 0.06)

def drums_intense_metal_1():
    h = [(0, crash(0.5), 0.3, 0, 0)]
    for b in range(4):
        o = b * 16
        h += [(o + s, kick(), 0.9, 0, 0) for s in (0, 1, 4, 8, 9, 12)]
        h += [(o + 4, snare(), 0.9, 0, 1), (o + 12, snare(), 0.9, 0, 1)]
    return finish(build_drums(h), 0.12)

def drums_intense_metal_2():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, kick(), 0.9, 0, 0) for s in (0, 1, 2, 4, 8, 9, 10, 12)]
        h += [(o + 4, snare(), 0.9, 0, 1), (o + 12, snare(), 0.9, 0, 1)]
    h += [(48 + 14, tom(130), 0.6, -0.3, 1), (48 + 15, tom(95), 0.65, 0.3, 1)]
    return finish(build_drums(h), 0.12)

# ---- Synthwave: motorik ----
def drums_light_motorik_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, ohat(0.5), 0.18, 0.2, 0) for s in (2, 6, 10, 14)]
        h += [(o + s, hat(1, 100), 0.12, -0.2, 0) for s in (0, 4, 8, 12)]
    return finish(build_drums(h), 0.06)

def drums_light_motorik_2():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(1, 95), 0.18 if s % 4 == 2 else 0.11, 0.25, 0) for s in range(0, 16, 2)]
    return finish(build_drums(h), 0.06)

def drums_intense_motorik_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, kick(), 0.9, 0, 0) for s in (0, 4, 7, 8, 12)]
        h += [(o + 4, clap(), 0.5, 0, 1), (o + 12, clap(), 0.5, 0, 1)]
    for i, s in enumerate(range(12, 16)):
        h.append((48 + s, snare(0.25 + 0.1 * i), 0.25 + 0.1 * i, 0, 1))
    return finish(build_drums(h), 0.10)

def drums_intense_motorik_2():
    h = [(0, crash(0.4), 0.22, 0, 0)]
    for b in range(4):
        o = b * 16
        h += [(o + s, kick(), 0.9, 0, 0) for s in (0, 4, 8, 11, 12)]
        h += [(o + 4, snare(), 0.55, 0, 1), (o + 12, clap(), 0.5, 0, 1)]
    return finish(build_drums(h), 0.10)

# ---- Reggae: one-drop ----
def drums_light_skank_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(0.6, 70), 0.14, 0.2, 0) for s in (2, 6, 10, 14)]
    return finish(build_drums(h), 0.05)

def drums_light_skank_2():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(0.6, 75), 0.13, -0.2, 0) for s in (2, 6, 10, 14)]
        h += [(o + s, shaker(0.5), 0.08, 0.25, 0) for s in (0, 8)]
    return finish(build_drums(h), 0.05)

def drums_intense_onedrop_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + 8, kick(), 0.9, 0, 0), (o + 8, snare(), 0.55, 0, 1)]
        h += [(o + 4, rim(), 0.35, 0.2, 0), (o + 12, rim(), 0.35, -0.2, 0)]
    return finish(build_drums(h), 0.085)

def drums_intense_onedrop_2():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + 8, kick(), 0.9, 0, 0), (o + 8, snare(), 0.55, 0, 1), (o + 0, kick(0.35), 0.3, 0, 0)]
        h += [(o + 4, rim(), 0.3, -0.2, 0), (o + 12, rim(), 0.3, 0.2, 0)]
    return finish(build_drums(h), 0.085)

# ---- 80s: gated reverb snare ----
def drums_light_80shat_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(1, 85), 0.18 if s % 4 == 0 else 0.11, -0.2, 0) for s in range(0, 16, 2)]
    return finish(build_drums(h), 0.06)

def drums_light_80shat_2():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, hat(1, 90), 0.16, 0.2, 0) for s in range(16)]
    return finish(build_drums(h), 0.06)

def drums_intense_gated_1():
    h = []
    for b in range(4):
        o = b * 16
        h += [(o + s, kick(), 0.9, 0, 0) for s in (0, 8)]
        h += [(o + 4, snare(1.1), 1.0, 0, 1), (o + 12, snare(1.1), 1.0, 0, 1)]
    return finish(build_drums_gated(h), 0.105)

def drums_intense_gated_2():
    h = [(0, crash(0.4), 0.22, 0, 0)]
    for b in range(4):
        o = b * 16
        h += [(o + s, kick(), 0.9, 0, 0) for s in (0, 6, 8)]
        h += [(o + 4, snare(1.1), 1.0, 0, 1), (o + 12, snare(1.1), 1.0, 0, 1)]
    return finish(build_drums_gated(h), 0.105)

# ------------------------------------------------------------------ driver

def write(path, st):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    assert st.shape == (N, 2), st.shape
    assert np.all(np.isfinite(st))
    peak = np.max(np.abs(st))
    if peak > 0.98:  # safety net: OGG Vorbis lossy re-encoding can overshoot a hairline above the source peak
        st = np.tanh(st / peak * 1.8) * 0.98
    sf.write(path, st, SR, format='OGG', subtype='VORBIS')
    print('  ', os.path.relpath(path), f'{os.path.getsize(path) / 1024:.0f} KB')

def _call(fn, *args, **kwargs):
    return fn(*args, **kwargs) if kwargs else fn(*args)

def render_key(genre, key):
    chords = KEYS[key]; seed = sum(map(ord, key)) + sum(map(ord, genre['id']))
    d = f"{genre['out']}/{key}"
    for i, (fn, kw) in enumerate(genre['pad'], 1): write(f'{d}/pad_{i}.ogg', _call(fn, chords, np.random.default_rng(seed + i), **kw))
    for i, (fn, kw) in enumerate(genre['bass'], 1): write(f'{d}/bass_{i}.ogg', _call(fn, chords, np.random.default_rng(seed + 10 + i), **kw))
    for i, (fn, kw) in enumerate(genre['melody'], 1): write(f'{d}/melody_{i}.ogg', _call(fn, chords, np.random.default_rng(seed + 20 + i), **kw))
    for i, (fn, kw) in enumerate(genre['lead'], 1): write(f'{d}/lead_{i}.ogg', _call(fn, chords, np.random.default_rng(seed + 30 + i), **kw))
    for i, (fn, kw) in enumerate(genre['vocal'], 1): write(f'{d}/vocal_{i}.ogg', _call(fn, chords, np.random.default_rng(seed + 40 + i), **kw))

def render_drums(genre):
    d = f"{genre['out']}/drums"
    for i, fn in enumerate(genre['drums_light'], 1): write(f'{d}/drums_light_{i}.ogg', fn())
    for i, fn in enumerate(genre['drums_intense'], 1): write(f'{d}/drums_intense_{i}.ogg', fn())

# Each genre: bpm/expect_frames MUST match domain/Genres.kt exactly (same BPM -> same round() result).
# pad/bass/melody/lead/vocal: list of (function, kwargs) pairs, one per variant file.
GENRE_CONFIGS = {
    # Every genre now uses a genre-appropriate INSTRUMENT, not just a filter/drive tweak on the same
    # oscillator - e.g. metal's pad is a gated power chord, dreamsynth's is pure sine/triangle,
    # reggae's melody is an organ stab, drum & bass has a real reese bass. No genre uses mel_bell.
    'chillhouse': dict(
        out='app/src/main/assets/soundtrack/chillhouse', bpm=120, expect_frames=352_800,
        pad=[(pad_lush, {}), (pad_pulse, {})],
        bass=[(bass_drive, {}), (bass_sync, {})],
        melody=[(mel_arp, {}), (mel_dotted, {}), (mel_pulse, dict(cutoff=4200, rms=0.065))],
        lead=[(lead_sing, {}), (lead_hook, {})],
        vocal=[(vocal_oh, {}), (vocal_hook, {})],
        drums_light=[drums_light_1, drums_light_2],
        drums_intense=[drums_intense_1, drums_intense_2],
    ),
    'drumbass': dict(
        out='app/src/main/assets/soundtrack/drumbass', bpm=174, expect_frames=243_310,
        pad=[(pad_lush, dict(cutoff=2000, rms=0.07)), (pad_pulse, dict(cutoff=2600, rms=0.07))],
        bass=[(bass_reese, dict(cutoff=1100, rms=0.14)), (bass_reese, dict(cutoff=1500, detune=0.03, rms=0.13))],
        melody=[(mel_pulse, dict(cutoff=5200, pw=0.2)), (mel_arp, dict(cutoff=4800)), (mel_dotted, dict(cutoff=3200))],
        lead=[(lead_sing, dict(cutoff=5200, drive=0.25)), (lead_hook, dict(cutoff=7200, drive=0.3))],
        vocal=[(vocal_oh, {}), (vocal_hook, {})],
        drums_light=[drums_light_breakbeat_1, drums_light_breakbeat_2],
        drums_intense=[drums_intense_breakbeat_1, drums_intense_breakbeat_2],
    ),
    'dreamsynth': dict(
        out='app/src/main/assets/soundtrack/dreamsynth', bpm=86, expect_frames=492_279,
        pad=[(pad_soft, dict(cutoff=1600, rms=0.10)), (pad_soft, dict(cutoff=2000, rms=0.09))],
        bass=[(bass_drive, dict(cutoff=900, rms=0.065)), (bass_sync, dict(cutoff=450, rms=0.065))],
        melody=[(mel_dotted, dict(cutoff=2200, rms=0.06)), (mel_arp, dict(cutoff=3000, rms=0.06)), (lead_soft, dict(cutoff=2800, rms=0.06))],
        lead=[(lead_soft, dict(cutoff=3200, rms=0.065)), (lead_sing, dict(cutoff=2800, rms=0.06))],
        vocal=[(vocal_oh, {}), (vocal_hook, {})],
        drums_light=[drums_light_airy_1, drums_light_airy_2],
        drums_intense=[drums_intense_airy_1, drums_intense_airy_2],
    ),
    'metalrock': dict(
        out='app/src/main/assets/soundtrack/metalrock', bpm=140, expect_frames=302_400,
        pad=[(pad_power, dict(cutoff=2400, drive=0.6, rms=0.11)), (pad_power, dict(cutoff=2800, drive=0.7, gate_s=0.14, rms=0.11))],
        bass=[(bass_drive, dict(cutoff=1600, drive=0.45, rms=0.14)), (bass_sync, dict(cutoff=650, drive=0.4, rms=0.14))],
        melody=[(mel_riff, dict(cutoff=3400, drive=0.5)), (mel_riff, dict(cutoff=3800, drive=0.65, rms=0.075)), (mel_dotted, dict(cutoff=3000, rms=0.08))],
        lead=[(lead_sing, dict(cutoff=4800, drive=0.5, rms=0.09)), (lead_hook, dict(cutoff=6000, drive=0.55, rms=0.09))],
        vocal=[(vocal_oh, {}), (vocal_hook, {})],
        drums_light=[drums_light_metalhat_1, drums_light_metalhat_2],
        drums_intense=[drums_intense_metal_1, drums_intense_metal_2],
    ),
    'synthwave': dict(
        out='app/src/main/assets/soundtrack/synthwave', bpm=100, expect_frames=423_360,
        pad=[(pad_lush, {}), (pad_pulse, {})],
        bass=[(bass_drive, {}), (bass_sync, {})],
        melody=[(mel_pulse, dict(cutoff=5000, pw=0.3)), (mel_pulse, dict(cutoff=4200, pw=0.5, rms=0.065)), (mel_dotted, {})],
        lead=[(lead_sing, {}), (lead_hook, {})],
        vocal=[(vocal_oh, {}), (vocal_hook, {})],
        drums_light=[drums_light_motorik_1, drums_light_motorik_2],
        drums_intense=[drums_intense_motorik_1, drums_intense_motorik_2],
    ),
    'reggae': dict(
        out='app/src/main/assets/soundtrack/reggae', bpm=78, expect_frames=542_769,
        pad=[(pad_skank, dict(cutoff=2000, rms=0.08)), (pad_soft, dict(cutoff=1500, rms=0.08))],
        bass=[(bass_sync, dict(cutoff=450, rms=0.13)), (bass_drive, dict(cutoff=1200, rms=0.12))],
        melody=[(mel_organ, dict(cutoff=2600)), (mel_organ, dict(cutoff=3200, rms=0.07)), (mel_dotted, dict(cutoff=2400, rms=0.08))],
        lead=[(lead_sing, dict(cutoff=3200, rms=0.065)), (lead_hook, dict(cutoff=3800, rms=0.06))],
        vocal=[(vocal_oh, {}), (vocal_hook, {})],
        drums_light=[drums_light_skank_1, drums_light_skank_2],
        drums_intense=[drums_intense_onedrop_1, drums_intense_onedrop_2],
    ),
    'retro80s': dict(
        out='app/src/main/assets/soundtrack/retro80s', bpm=110, expect_frames=384_873,
        pad=[(pad_pulse, dict(cutoff=3200, rms=0.085)), (pad_lush, dict(cutoff=2800, rms=0.085))],
        bass=[(bass_sync, dict(cutoff=750, rms=0.11)), (bass_drive, dict(cutoff=2000, rms=0.11))],
        melody=[(mel_organ, dict(cutoff=3400, rms=0.08)), (mel_arp, dict(cutoff=5000)), (mel_dotted, dict(cutoff=3400))],
        lead=[(lead_hook, dict(cutoff=6800)), (lead_sing, dict(cutoff=4400))],
        vocal=[(vocal_oh, {}), (vocal_hook, {})],
        drums_light=[drums_light_80shat_1, drums_light_80shat_2],
        drums_intense=[drums_intense_gated_1, drums_intense_gated_2],
    ),
}
for _gid, _cfg in GENRE_CONFIGS.items():
    _cfg['id'] = _gid

if __name__ == '__main__':
    genre_id = sys.argv[1] if len(sys.argv) > 1 else 'all'
    what = sys.argv[2] if len(sys.argv) > 2 else 'all'
    targets = GENRE_CONFIGS.keys() if genre_id == 'all' else [genre_id]
    for gid in targets:
        genre = GENRE_CONFIGS[gid]
        print(f"=== {gid} ({genre['bpm']} BPM) ===")
        set_tempo(genre['bpm'], genre['expect_frames'])
        if what in ('all', 'drums'): render_drums(genre)
        for k in KEYS:
            if what in ('all', k): render_key(genre, k)
