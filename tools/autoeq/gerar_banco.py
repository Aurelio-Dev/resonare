#!/usr/bin/env python3
"""Gera o banco do AutoEQ embutido no app Android.

Lê uma cópia do repositório https://github.com/jaakkopasanen/AutoEq (licença
MIT) e grava, para cada fone da lista recomendada (results/README.md), a
correção paramétrica pronta (ParametricEQ.txt) numa linha de texto:

    nome \t fonte da medição \t formato \t pré-amp \t filtros

filtros = "TIPO:freq:ganho:Q" separados por ";" (TIPO = PK, LSC ou HSC).
O arquivo sai compactado (gzip) em
android/app/src/main/assets/autoeq/autoeq.dat (gzip; sem a extensão .gz
porque o build do Android descompacta e renomeia assets .gz).

Só precisa dos ParametricEQ.txt, então dá para clonar sem baixar o resto:

    git clone --depth 1 --filter=blob:none --no-checkout https://github.com/jaakkopasanen/AutoEq.git autoeq
    cd autoeq
    git sparse-checkout set --no-cone '/results/**/*ParametricEQ.txt' '/results/README.md' '/LICENSE'
    git checkout
    python3 tools/autoeq/gerar_banco.py caminho/para/autoeq
"""
import gzip
import os
import re
import subprocess
import sys
import urllib.parse

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT_DIR = os.path.join(ROOT, "android", "app", "src", "main", "assets", "autoeq")

LINE = re.compile(r"^- \[(?P<name>.+)\]\(\./(?P<path>.+)\)\s*$")
FILTER = re.compile(
    r"^Filter\s+\d+:\s+ON\s+(?P<type>PK|LSC|HSC)\s+Fc\s+(?P<fc>[\d.]+)\s+Hz\s+Gain\s+(?P<gain>-?[\d.]+)\s+dB\s+Q\s+(?P<q>[\d.]+)",
)
PREAMP = re.compile(r"^Preamp:\s*(?P<db>-?[\d.]+)\s*dB")


def form_of(rig: str) -> str:
    rig = rig.lower()
    for key in ("in-ear", "over-ear", "earbud"):
        if key in rig:
            return key
    return ""


def num(s: str) -> str:
    """Sem zeros sobrando: 0.70 -> 0.7, 105.0 -> 105."""
    v = float(s)
    t = ("%.2f" % v).rstrip("0").rstrip(".")
    return "0" if t == "-0" else t


def main(src: str) -> None:
    readme = os.path.join(src, "results", "README.md")
    rows, missing = [], 0
    with open(readme, encoding="utf-8") as f:
        for line in f:
            m = LINE.match(line)
            if not m:
                continue
            name = m["name"]
            rel = urllib.parse.unquote(m["path"])
            parts = rel.split("/")
            source = parts[0]
            form = form_of(parts[1]) if len(parts) > 2 else ""
            txt = os.path.join(src, "results", rel, f"{parts[-1]} ParametricEQ.txt")
            if not os.path.isfile(txt):
                missing += 1
                continue
            preamp, filters = "0", []
            with open(txt, encoding="utf-8") as p:
                for l in p:
                    if (pm := PREAMP.match(l)):
                        preamp = num(pm["db"])
                    elif (fm := FILTER.match(l)):
                        filters.append(f'{fm["type"]}:{num(fm["fc"])}:{num(fm["gain"])}:{num(fm["q"])}')
            if not filters:
                missing += 1
                continue
            for field in (name, source):
                assert "\t" not in field and "\n" not in field
            rows.append("\t".join([name, source, form, preamp, ";".join(filters)]))

    commit = subprocess.run(["git", "-C", src, "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()
    date = subprocess.run(["git", "-C", src, "log", "-1", "--format=%cs"], capture_output=True, text=True).stdout.strip()
    header = f"# AutoEq {commit} {date} {len(rows)}"
    os.makedirs(OUT_DIR, exist_ok=True)
    data = ("\n".join([header] + rows) + "\n").encode("utf-8")
    # mtime=0: o mesmo banco gera sempre o mesmo arquivo (diff limpo no git).
    with open(os.path.join(OUT_DIR, "autoeq.dat"), "wb") as raw:
        with gzip.GzipFile(fileobj=raw, mode="wb", compresslevel=9, mtime=0, filename="") as gz:
            gz.write(data)
    with open(os.path.join(src, "LICENSE"), encoding="utf-8") as lic:
        license_text = lic.read()
    with open(os.path.join(OUT_DIR, "LICENSE-AutoEq.txt"), "w", encoding="utf-8") as out:
        out.write("Dados de correção de fones: projeto AutoEq\n")
        out.write("https://github.com/jaakkopasanen/AutoEq (commit %s, %s)\n\n" % (commit, date))
        out.write(license_text)
    print(f"{len(rows)} fones, {missing} sem ParametricEQ.txt, {len(data)} bytes sem compactar")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("uso: gerar_banco.py <cópia do repositório AutoEq>")
    main(sys.argv[1])
