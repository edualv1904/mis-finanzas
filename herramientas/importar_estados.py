"""
Carga los movimientos de estados/movimientos.csv a una copia de la base de datos de la app.

Uso: python importar_estados.py estados/movimientos.csv ruta/finanzas.db [--aplicar]
Sin --aplicar solo muestra lo que haría. Con --exportar archivo.json escribe los movimientos
para que la propia app los cargue (ver Registro.importarArchivo), que es lo seguro en el teléfono. Es seguro repetirlo: cada movimiento tiene una
llave única y no se carga dos veces.
"""
import csv
import json
import re
import sqlite3
import sys
import unicodedata
from collections import Counter
from datetime import date, datetime, time, timedelta
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
CATEGORIAS_KT = RAIZ / "app/src/main/java/com/misfinanzas/Categorias.kt"
INTERESES = "Intereses y comisiones"

# Qué se carga y cómo; lo demás (pagos de tarjeta, mensualidades, ajustes, disposiciones) no.
TIPOS = {
    "compra": "gasto",
    "reembolso": "ingreso",
    "interes": "gasto",
    "iva": "gasto",
    "comision": "gasto",
}


def reglas_de_la_app():
    """Las mismas reglas de Categorias.kt, en el mismo orden."""
    texto = CATEGORIAS_KT.read_text(encoding="utf-8")
    return [(c, re.compile(r)) for c, r in re.findall(r'"([^"]+)" to Regex\("""(.+?)"""\)', texto)]


REGLAS = reglas_de_la_app()


def adivinar(comercio: str) -> str:
    c = comercio.upper()
    return next((cat for cat, rx in REGLAS if rx.search(c)), "Otros")


def limpiar(desc: str, tarjeta: str) -> str:
    d = re.sub(r"\s*;\s*Tarjeta Digital \*+\d+", "", desc)
    d = re.sub(r"\s+[A-Z&Ñ]{3,4}\d{6}[A-Z0-9]{3}(MX)?$", "", d)  # RFC pegado al final (Banamex)
    if tarjeta == "Mercado Pago":
        d = re.sub(r"^Compra en\s+", "", d)
        if re.fullmatch(r"0+", d):
            d = "Mercado Pago (comercio no especificado)"
    return re.sub(r"\s+", " ", d).strip()


# No dicen nada del comercio: procesadores de pago y palabras de la propia devolución.
GENERICAS = {"paypal", "merpago", "mercadopago", "mercado", "pago", "clip", "stripe", "rest", "payu", "compra",
             "reembolso", "devolucion", "abono", "digital", "servicio"}


def parecido(a: str, b: str) -> bool:
    """Comparten una palabra propia del comercio, aunque el banco la escriba pegada o con prefijos."""
    def sin_acentos(s):
        return "".join(c for c in unicodedata.normalize("NFD", s.lower()) if unicodedata.category(c) != "Mn")
    a, b = sin_acentos(a), sin_acentos(b)
    def palabras(s):
        return {p for p in re.findall(r"[a-z]{4,}|\d{6,}", s) if p not in GENERICAS}
    return any(p in re.sub(r"[^a-z0-9]", "", b) for p in palabras(a)) or any(p in re.sub(r"[^a-z0-9]", "", a) for p in palabras(b))


# Regalos del banco: no son la devolución de una compra.
CASHBACK = re.compile(r"CASHBACK|BONIFICACI|USO DE PUNTOS|ABONO A CUENTA", re.I)
DIA_MS = 86_400_000


def buscar_compra(dev, compras):
    """La compra que se devolvió: misma tarjeta, comercio parecido, hasta 90 días antes y monto igual o mayor."""
    tarjeta, comercio, monto, fecha = dev
    posibles = [c for c in compras
                if c["tarjeta"] == tarjeta and c["monto"] >= monto - 0.005 and -DIA_MS <= fecha - c["fecha"] <= 90 * DIA_MS
                and parecido(c["comercio"], comercio)]
    return min(posibles, key=lambda c: (round(c["monto"] - monto, 2), fecha - c["fecha"]), default=None)


def mediodia(dia: date) -> int:
    """Sin hora en el estado de cuenta: se guarda a mediodía para que no cambie de día por zona horaria."""
    return int(datetime.combine(dia, time(12, 0)).timestamp() * 1000)


def main(csv_path: Path, db_path: Path, aplicar: bool, exportar: str | None = None):
    db = sqlite3.connect(db_path)
    elegidas = dict(db.execute("SELECT comercio, categoria FROM categoria_comercio"))
    # Las mensualidades de compras a meses (fuente 'msi') no son capturas: no deben tapar una compra real.
    existentes = list(db.execute("SELECT tarjeta, monto, fecha, fuente, tipo, id, comercio, claveUnica, moneda FROM transacciones WHERE fuente != 'msi'"))
    claves = {r[0] for r in db.execute("SELECT claveUnica FROM transacciones WHERE claveUnica IS NOT NULL")}
    # Lo que marcaste como duplicado en la app no se vuelve a cargar.
    if db.execute("SELECT 1 FROM sqlite_master WHERE name = 'claves_descartadas'").fetchone():
        claves |= {r[0] for r in db.execute("SELECT clave FROM claves_descartadas")}

    nuevos, repetidos, ya_en_app, ocurrencias = [], 0, [], Counter()
    pendientes, ajustes = [], []
    filas = [r for r in csv.DictReader(open(csv_path, encoding="utf-8")) if r["tipo"] in TIPOS]

    def base_de(r):
        return f"estado|{r['tarjeta']}|{r['fecha']}|{abs(float(r['monto'])):.2f}|{limpiar(r['descripcion'], r['tarjeta'])}"

    # Los del estado que se cargaron a mano (con otra clave) también cuentan como "ya en la app".
    vistas = Counter()
    del_csv = set()
    for r in filas:
        vistas[base_de(r)] += 1
        del_csv.add(f"{base_de(r)}|{vistas[base_de(r)]}")

    for r in filas:
        tipo = TIPOS[r["tipo"]]
        dia = date.fromisoformat(r["fecha"])
        monto = abs(float(r["monto"]))
        comercio = limpiar(r["descripcion"], r["tarjeta"])
        base = base_de(r)
        ocurrencias[base] += 1
        clave = f"{base}|{ocurrencias[base]}"  # dos compras idénticas el mismo día son dos movimientos
        if clave in claves:
            repetidos += 1
            continue
        # Lo que la app ya capturó por notificación (misma tarjeta y monto, ±2 días) no se duplica.
        fecha = mediodia(dia)
        # Cada movimiento de la app cubre uno solo del estado (tres recargas de $25 en el estado y dos en
        # la app = falta una): se usa el más cercano en fecha y se quita de la lista.
        parecidos = [e for e in existentes
                     if e[0] == r["tarjeta"] and e[8] == "MXN" and abs(e[1] - monto) < 0.005 and abs(e[2] - fecha) <= 2 * 86_400_000
                     and (e[3] != "estado" or e[7] not in del_csv)
                     # Una compra y su devolución tienen el mismo monto: no se tapan entre sí.
                     and (e[4] not in ("gasto", "msi") if r["tipo"] == "reembolso" else e[4] != "ingreso")]
        if parecidos:
            existentes.remove(min(parecidos, key=lambda e: abs(e[2] - fecha)))
            ya_en_app.append((r["fecha"], comercio, monto))
            continue
        pendientes.append((r, tipo, monto, comercio, clave, fecha))

    for r, tipo, monto, comercio, clave, fecha in pendientes:
        # El aviso traía otro monto (preautorización, tipo de cambio): misma compra, se corrige con el del banco.
        # Va después de todas las que cuadran exacto, para no quitarles su pareja.
        otras = [e for e in existentes
                 if r["tipo"] == "compra" and e[0] == r["tarjeta"] and e[4] == "gasto" and e[3] not in ("estado", "manual")
                 # Un aviso en dólares no se compara por monto: el estado dice cuánto fue en pesos.
                 and (e[8] != "MXN" or abs(e[1] - monto) <= 0.05 * monto)
                 and abs(e[2] - fecha) <= 4 * DIA_MS and parecido(e[6], comercio)]
        if otras:
            e = min(otras, key=lambda e: (e[8] != "MXN", abs(e[1] - monto), abs(e[2] - fecha)))
            existentes.remove(e)
            ajustes.append((e[5], e[6], e[1], monto, r["fecha"]))
            continue
        if r["tipo"] in ("interes", "iva", "comision"):
            categoria = INTERESES
        else:
            categoria = elegidas.get(comercio) or adivinar(comercio)
        nuevos.append((monto, "MXN", comercio, r["tarjeta"], fecha, categoria, "estado", clave, "", None, tipo))

    print(f"Nuevos: {len(nuevos)} · ya estaban en la app: {len(ya_en_app)} · cargados antes: {repetidos}")
    for x in ya_en_app:
        print("  ya en la app:", *x)
    por_cat = Counter()
    for n in nuevos:
        por_cat[(n[10], n[5])] += n[0]
    for (tipo, cat), total in sorted(por_cat.items(), key=lambda x: -x[1]):
        print(f"  {tipo:8} {cat:24} {total:12,.2f}")

    # Lo que ya estaba en la app como "Otros" (y no elegiste tú) se reclasifica con las reglas actuales.
    recat = [
        (adivinar(c), i)
        for i, c in db.execute("SELECT id, comercio FROM transacciones WHERE categoria = 'Otros' AND tipo = 'gasto'")
        if c not in elegidas and adivinar(c) != "Otros"
    ]
    print(f"Reclasificados de Otros: {len(recat)}")

    print(f"Montos por corregir con el del banco: {len(ajustes)}")
    for i, com, antes, monto, dia in ajustes:
        print(f"  {dia} {com} (id {i}): {antes:,.2f} → {monto:,.2f}")

    # Devoluciones (nuevas o que ya estaban en la app) con la compra que devuelven.
    corregido = {i: monto for i, _, _, monto, _ in ajustes}
    compras = [dict(tarjeta=t, monto=corregido.get(i, m), fecha=f, comercio=c, ref={"compra": i})
               for t, m, f, i, c in db.execute(
                   "SELECT tarjeta, monto, fecha, id, comercio FROM transacciones "
                   "WHERE tipo = 'gasto' AND fuente != 'msi' AND miParte IS NULL")]
    compras += [dict(tarjeta=n[3], monto=n[0], fecha=n[4], comercio=n[2], ref={"compraClave": n[7]}) for n in nuevos if n[10] == "gasto"]
    devueltas = [((t, c, m, f), {"devolucion": i}) for t, c, m, f, i in db.execute(
        "SELECT tarjeta, comercio, monto, fecha, id FROM transacciones WHERE tipo = 'ingreso' ORDER BY fecha")]
    devueltas += [((n[3], n[2], n[0], n[4]), {"devolucionClave": n[7]}) for n in nuevos if n[10] == "ingreso"]
    devoluciones = []
    print("Devoluciones:")
    for dev, ref in devueltas:
        if CASHBACK.search(dev[1]):
            continue
        compra = buscar_compra(dev, compras)
        cuando = datetime.fromtimestamp(dev[3] / 1000).date()
        if not compra:
            print(f"  {cuando} {dev[1]} {dev[2]:,.2f}: sin compra parecida, se queda como ingreso")
            continue
        compras.remove(compra)
        devoluciones.append({**compra["ref"], **ref})
        print(f"  {cuando} {dev[1]} {dev[2]:,.2f} ← {datetime.fromtimestamp(compra['fecha'] / 1000).date()} "
              f"{compra['comercio']} {compra['monto']:,.2f}{'' if abs(compra['monto'] - dev[2]) < 0.005 else ' (parcial o tipo de cambio)'}")

    if exportar:
        campos = ["monto", "moneda", "comercio", "tarjeta", "fecha", "categoria", "fuente", "clave", "nota", "_", "tipo"]
        datos = {
            "nuevos": [{k: v for k, v in zip(campos, n) if k != "_"} for n in nuevos],
            "recategorizar": [{"id": i, "categoria": c} for c, i in recat],
            "ajustarMonto": [{"id": i, "monto": monto} for i, _, _, monto, _ in ajustes],
            "devoluciones": devoluciones,
        }
        Path(exportar).write_text(json.dumps(datos, ensure_ascii=False), encoding="utf-8")
        print(f"Exportado a {exportar}")

    if aplicar:
        # Solo para simular en la copia: los montos y las devoluciones los aplica la app (split, mensualidades).
        db.executemany("UPDATE transacciones SET categoria = ? WHERE id = ?", recat)
        db.executemany(
            "INSERT INTO transacciones (monto, moneda, comercio, tarjeta, fecha, categoria, fuente, claveUnica, nota, claveVinculada, tipo) "
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            nuevos,
        )
        db.commit()
        print("Aplicado.")
    db.close()


if __name__ == "__main__":
    salida = sys.argv[sys.argv.index("--exportar") + 1] if "--exportar" in sys.argv else None
    main(Path(sys.argv[1]), Path(sys.argv[2]), "--aplicar" in sys.argv, salida)
