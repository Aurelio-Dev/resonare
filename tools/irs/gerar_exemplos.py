"""Gera as IRs de exemplo de docs/exemplos/ (sintéticas, livres de direitos).

- sala-pequena.irs: estéreo, 0,6 s, 44,1 kHz, 16 bits. Reverb curto de sala
  (ruído com decaimento exponencial e agudos caindo mais rápido), com o som
  direto na frente: dá para ouvir bem a diferença ligando e desligando.
- caixas-true-stereo.wav: 4 canais (E->E, E->D, D->E, D->D), 48 kHz, float 32.
  Simula duas caixas de som na frente: cada ouvido escuta também a caixa do
  outro lado, mais baixo, ~0,25 ms depois e sem agudos.
- dirac.irs: mono, 1 amostra. Não muda o som (serve para conferir que o
  convolver não estala nem muda o volume).

Uso: python3 tools/irs/gerar_exemplos.py docs/exemplos
"""
import math
import random
import struct
import sys
from pathlib import Path


def write_wav(path, channels, rate, frames, bits, is_float):
    data = bytearray()
    for f in frames:
        for v in f:
            if is_float:
                data += struct.pack("<f", v)
            else:
                data += struct.pack("<h", max(-32768, min(32767, round(v * 32767))))
    fmt = struct.pack("<HHIIHH", 3 if is_float else 1, channels, rate, rate * channels * bits // 8, channels * bits // 8, bits)
    body = b"WAVE" + b"fmt " + struct.pack("<I", len(fmt)) + fmt + b"data" + struct.pack("<I", len(data)) + bytes(data)
    Path(path).write_bytes(b"RIFF" + struct.pack("<I", len(body)) + body)


def lowpass(x, a):
    y, out = 0.0, []
    for v in x:
        y += a * (v - y)
        out.append(y)
    return out


def room(rate, seconds, seed):
    rnd = random.Random(seed)
    n = int(rate * seconds)
    # Duas faixas de ruído: graves decaem devagar, agudos rápido (absorção do ar e das paredes).
    raw = [rnd.uniform(-1, 1) for _ in range(n)]
    lo = lowpass(raw, 0.08)
    hi = [r - l for r, l in zip(raw, lo)]
    out = []
    for i in range(n):
        t = i / rate
        env_lo = math.exp(-6.9 * t / seconds)        # -60 dB no fim
        env_hi = math.exp(-6.9 * t / (seconds * 0.45))
        onset = min(1.0, t / 0.008)                    # primeiras reflexões em ~8 ms
        out.append(0.35 * onset * (lo[i] * 2.5 * env_lo + hi[i] * env_hi))
    out[0] += 1.0  # som direto
    return out


def main(dest):
    dest = Path(dest)
    dest.mkdir(parents=True, exist_ok=True)
    rate = 44100
    l, r = room(rate, 0.6, 1), room(rate, 0.6, 2)
    peak = max(max(abs(v) for v in l), max(abs(v) for v in r))
    write_wav(dest / "sala-pequena.irs", 2, rate, [(a / peak * 0.9, b / peak * 0.9) for a, b in zip(l, r)], 16, False)

    rate = 48000
    n = 2048
    direct = [0.0] * n
    direct[0] = 1.0
    cross = [0.0] * n
    delay = int(0.00025 * rate)
    imp = [0.0] * n
    imp[delay] = 0.5
    cross = lowpass(imp, 0.12)
    write_wav(dest / "caixas-true-stereo.wav", 4, rate,
              [(direct[i], cross[i], cross[i], direct[i]) for i in range(n)], 32, True)

    write_wav(dest / "dirac.irs", 1, 48000, [(1.0,)], 16, False)


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "docs/exemplos")
