"""
Lee los estados de cuenta de débito de BBVA (PDF) y los cuadra contra los totales y el saldo del banco.
La cuenta mezcla cargos y abonos sin signo: se distinguen por la columna donde está impreso el monto.

Uso: python leer_debito.py estados/   → escribe estados/debito.csv
"""
import csv
import re
import sys
from dataclasses import dataclass, field
from datetime import date
from pathlib import Path

import pdfplumber

MESES = {m: i + 1 for i, m in enumerate("ENE FEB MAR ABR MAY JUN JUL AGO SEP OCT NOV DIC".split())}
DIA = re.compile(r"^(\d{2})/([A-Z]{3})$")
MONTO = re.compile(r"^\d{1,3}(?:,\d{3})*\.\d{2}$")


def dinero(t):
    return float(t.replace(",", ""))


@dataclass
class Mov:
    fecha: date
    concepto: str
    monto: float  # + abono, - cargo
    detalle: list = field(default_factory=list)


def lineas(pagina):
    """Palabras agrupadas por renglón, de arriba a abajo."""
    filas = []
    for w in sorted(pagina.extract_words(), key=lambda w: (w["top"], w["x0"])):
        if filas and abs(filas[-1][0]["top"] - w["top"]) < 3:
            filas[-1].append(w)
        else:
            filas.append([w])
    return [sorted(f, key=lambda w: w["x0"]) for f in filas]


def leer(pdf):
    with pdfplumber.open(pdf) as doc:
        texto = "\n".join(p.extract_text() or "" for p in doc.pages)
        p = re.search(r"Periodo DEL (\d\d)/(\d\d)/(\d{4}) AL (\d\d)/(\d\d)/(\d{4})", texto)
        if not p or "Cuenta Digital" not in texto and "Libret" not in texto:
            return None
        ini, fin = date(int(p[3]), int(p[2]), int(p[1])), date(int(p[6]), int(p[5]), int(p[4]))
        movs, col, dentro = [], None, False
        for pag in doc.pages:
            for f in lineas(pag):
                t = [w["text"] for w in f]
                junto = " ".join(t)
                if "CARGOS" in t and "ABONOS" in t:
                    col = {w["text"]: w["x1"] for w in f if w["text"] in ("CARGOS", "ABONOS", "OPERACION")}
                    dentro = True
                    continue
                if junto.startswith(("Total de Movimientos", "TOTAL IMPORTE", "TOTAL MOVIMIENTOS")):
                    dentro = False
                if not dentro:
                    continue
                d = DIA.match(t[0])
                if d and len(t) > 2 and DIA.match(t[1]):
                    montos = [w for w in f if MONTO.match(w["text"])]
                    if not montos:
                        continue
                    m = montos[0]
                    # Los montos van alineados a la derecha de su columna.
                    abono = abs(m["x1"] - col["ABONOS"]) < abs(m["x1"] - col["CARGOS"])
                    mes = MESES[d[2]]
                    anio = fin.year if mes <= fin.month else ini.year
                    concepto = " ".join(w["text"] for w in f[2:] if w["x1"] < m["x0"])
                    movs.append(Mov(date(anio, mes, int(d[1])), concepto, dinero(m["text"]) * (1 if abono else -1)))
                elif movs and not re.match(r"(Estado de Cuenta|Libret|PAGINA|No\. de C|BBVA MEXICO|Av\. Paseo|La GAT|FECHA|OPER)", junto):
                    movs[-1].detalle.append(junto)
        def total(pat):
            m = re.search(pat, texto)
            return dinero(m[1]) if m else None
        banco = dict(anterior=total(r"Saldo Anterior ([\d,]+\.\d\d)"), final=total(r"Saldo Final ([\d,]+\.\d\d)"),
                     abonos=total(r"Abonos \(\+\) \d+ ([\d,]+\.\d\d)"), cargos=total(r"Cargos \(-\) \d+ ([\d,]+\.\d\d)"))
        n = re.search(r"Abonos \(\+\) (\d+).*?Cargos \(-\) (\d+)", texto, re.S)
        return ini, fin, movs, banco, int(n[1]) + int(n[2]) if n else None


def main(raiz):
    filas, vistos = [], set()
    for pdf in sorted(p for p in raiz.rglob("*.pdf") if p.parent.name == "bbva-debito"):
        r = leer(pdf)
        if not r:
            print(f"{pdf.name}: no es un estado de débito de BBVA")
            continue
        ini, fin, movs, b, n = r
        if fin in vistos:
            print(f"{pdf.name}: periodo repetido, se ignora")
            continue
        vistos.add(fin)
        ab, ca = round(sum(m.monto for m in movs if m.monto > 0), 2), round(-sum(m.monto for m in movs if m.monto < 0), 2)
        ok = ab == b["abonos"] and ca == b["cargos"] and len(movs) == n and abs(b["anterior"] + ab - ca - b["final"]) < 0.01
        print(f"{pdf.name:<20} {ini} a {fin}  {len(movs):>3}/{n} movs  +{ab:,.2f} -{ca:,.2f}  saldo {b['anterior']:,.2f} → {b['final']:,.2f}  [{'OK' if ok else 'DIF'}]")
        filas += [(m.fecha.isoformat(), m.concepto, " / ".join(m.detalle), f"{m.monto:.2f}", pdf.name) for m in movs]
    with open(raiz / "debito.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["fecha", "concepto", "detalle", "monto", "archivo"])
        w.writerows(sorted(filas))


if __name__ == "__main__":
    main(Path(sys.argv[1]))
