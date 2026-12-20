# Original synth music for the trailer and its demo library. 120 BPM, standard library only.
import math, random, struct, sys, wave
R = 44100; BEAT = 0.5; BAR = 2.0
def hz(n): return 440 * 2 ** ((n - 69) / 12)
CHORDS = [[57,60,64,67], [53,57,60,64], [48,52,55,59], [55,59,62,66]]
def render(seconds, seed=1, transpose=0, full_from=4.0, fade=2.5):
    rnd = random.Random(seed); n = int(seconds * R)
    L = [0.0] * n; Rr = [0.0] * n
    def add(start, dur, fn, pan=0.0, gain=1.0):
        a = int(start * R)
        for i in range(max(0, -a), int(dur * R)):
            j = a + i
            if j >= n: break
            v = fn(i / R) * gain
            L[j] += v * (1 - pan); Rr[j] += v * (1 + pan)
    def kick(t): return math.sin(2*math.pi*(48*t + 70*(1-math.exp(-t*28))/28)) * math.exp(-t*9)
    def hat(t): return (rnd.random()*2-1) * math.exp(-t*70)
    def clap(t): return (rnd.random()*2-1) * math.exp(-t*24) * (1 if t > 0.012 else 0.4)
    bars = int(math.ceil(seconds / BAR))
    for b in range(bars):
        t0 = b * BAR; chord = [c + transpose for c in CHORDS[b % 4]]; on = t0 >= full_from
        for k, note in enumerate(chord):
            f = hz(note)
            add(t0, BAR, lambda t, f=f: (math.sin(2*math.pi*f*t) + 0.35*math.sin(4*math.pi*f*1.003*t))
                * min(1, t*3) * min(1, (BAR-t)*4), pan=(k-1.5)*0.3, gain=0.055)
        for s in range(8):
            note = chord[[0,2,1,3,2,0,3,1][s]] + 12; f = hz(note)
            add(t0 + s*BEAT/2, 0.6, lambda t, f=f: math.sin(2*math.pi*f*t + 1.6*math.sin(2*math.pi*f*2*t)*math.exp(-t*8))
                * math.exp(-t*7), pan=0.5 if s % 2 else -0.5, gain=0.09 if on else 0.06)
        if not on: continue
        for q in range(4):
            add(t0 + q*BEAT, 0.45, kick, gain=0.55)
            add(t0 + q*BEAT + BEAT/2, 0.1, hat, pan=0.3, gain=0.12)
            if q % 2: add(t0 + q*BEAT, 0.2, clap, gain=0.16)
        for s, off in enumerate([0, 0.75, 1.5, 2.5, 3.25]):
            f = hz(chord[0] - 24)
            add(t0 + off*BEAT, 0.34, lambda t, f=f: math.tanh(2.2*math.sin(2*math.pi*f*t)) * math.exp(-t*5), gain=0.2)
    peak = max(max(map(abs, L)), max(map(abs, Rr)))
    out = bytearray()
    for i in range(n):
        g = 0.89 / peak * min(1.0, i / (R*0.05), (n - i) / (R*fade))
        out += struct.pack('<hh', int(L[i]*g*32767), int(Rr[i]*g*32767))
    return bytes(out)
def save(path, data):
    with wave.open(path, 'wb') as w:
        w.setnchannels(2); w.setsampwidth(2); w.setframerate(R); w.writeframes(data)
