"""Scrittura e lettura di Biblioteca.xlsx."""
import warnings

from openpyxl import Workbook, load_workbook
from openpyxl.styles import Alignment, Font, PatternFill, Protection
from openpyxl.worksheet.datavalidation import DataValidation

from modello import CAMPI_POSIZIONE, MODIFICABILI, TIPI, Errore, ordine, pulisci

# Excel, salvando, riscrive i menu a tendina in un modo che openpyxl non legge e lo segnala. Non si perde niente:
# il foglio viene rigenerato con i suoi menu.
warnings.filterwarnings("ignore", message=".*extension is not supported", module="openpyxl")

COLONNE = [("Titolo", "titolo", 48), ("Autore", "autore", 30), ("Editore", "editore", 30),
           ("Posizione", "posizione", 11), ("Categoria", "categoria", 16), ("ISBN", "isbn", 16),
           ("id", "id", 14), ("Aggiunto il", "aggiunto_il", 12),
           ("Modificato il", "modificato_il", 13), ("Elimina", None, 9)]
INTESTAZIONE = [c[0] for c in COLONNE]
LEGENDA = ["Sigla", "Legenda", "Tipo"]
RIGHE_NUOVE = 300
LIBERA = Protection(locked=False)
GRIGIO = PatternFill("solid", fgColor="EDEDED")
VERDE = PatternFill("solid", fgColor="F1F8E9")


def _testo(cella, valore):
    cella.number_format = "@"
    if valore:
        cella.value = valore
        cella.data_type = "s"  # un titolo che inizia con "=" non è una formula


def _testata(ws, nomi, larghezze):
    for i, (nome, largo) in enumerate(zip(nomi, larghezze), 1):
        c = ws.cell(1, i, nome)
        c.font = Font(bold=True, color="FFFFFF")
        c.fill = PatternFill("solid", fgColor="37474F")
        c.alignment = Alignment(vertical="center")
        ws.column_dimensions[c.column_letter].width = largo
    ws.freeze_panes = "A2"


def _proteggi(ws):
    p = ws.protection
    p.sheet = True
    p.autoFilter = p.formatColumns = p.formatRows = False  # False = consentito


def scrivi(percorso, libri, posizioni):
    wb = Workbook()
    ws = wb.active
    ws.title = "Libreria"
    _testata(ws, INTESTAZIONE, [c[2] for c in COLONNE])
    libri = sorted(libri, key=ordine)
    ultima = len(libri) + 1 + RIGHE_NUOVE
    for r in range(2, ultima + 1):
        libro = libri[r - 2] if r - 2 < len(libri) else None
        for i, (_, campo, _) in enumerate(COLONNE, 1):
            c = ws.cell(r, i)
            _testo(c, libro[campo] if libro and campo else "")
            if campo in MODIFICABILI or campo is None:
                c.protection = LIBERA
                if not libro and campo:
                    c.fill = VERDE
            else:
                c.fill = GRIGIO
    ws.auto_filter.ref = f"A1:J{ultima}"
    _proteggi(ws)

    lg = wb.create_sheet("Legenda")
    _testata(lg, LEGENDA + ["", "Posizioni in uso"], [12, 48, 12, 4, 18])
    for r in range(2, len(posizioni) + 42):
        p = posizioni[r - 2] if r - 2 < len(posizioni) else None
        for i, campo in enumerate(CAMPI_POSIZIONE, 1):
            c = lg.cell(r, i)
            _testo(c, p[campo] if p else "")
            c.protection = LIBERA
    in_uso = sorted({b["posizione"] for b in libri} |
                    {p["sigla"] for p in posizioni if p["tipo"] == "luogo"})
    for r, s in enumerate(in_uso, 2):
        _testo(lg.cell(r, 5), s)
    _proteggi(lg)

    v = DataValidation(type="list", formula1=f"Legenda!$E$2:$E${len(in_uso) + 1}", allow_blank=True,
                       errorStyle="warning", errorTitle="Posizione",
                       error="Posizione mai usata finora. Va bene se rispetta la legenda.")
    v.add(f"D2:D{ultima}")
    e = DataValidation(type="list", formula1='"x"', allow_blank=True, errorTitle="Elimina",
                       error="Scrivi x per eliminare il libro, altrimenti lascia vuoto.")
    e.add(f"J2:J{ultima}")
    ws.add_data_validation(v)
    ws.add_data_validation(e)
    t = DataValidation(type="list", formula1='"%s"' % ",".join(TIPI), allow_blank=True)
    t.add(f"C2:C{len(posizioni) + 41}")
    lg.add_data_validation(t)
    wb.save(percorso)


def _righe(ws, attesa):
    righe = ws.iter_rows(values_only=True)
    testa = [pulisci(x) for x in next(righe, ())][:len(attesa)]
    if testa != attesa:
        raise Errore(f"Foglio {ws.title}: intestazioni cambiate. Attese: {', '.join(attesa)}")
    for n, r in enumerate(righe, 2):
        r = [pulisci(x) for x in r][:len(attesa)]
        r += [""] * (len(attesa) - len(r))
        if any(r):
            yield n, r


def leggi(percorso):
    """Restituisce (libri con chiavi extra 'riga' ed 'elimina', posizioni)."""
    wb = load_workbook(percorso)
    for nome in ("Libreria", "Legenda"):
        if nome not in wb.sheetnames:
            raise Errore(f"Manca il foglio {nome}")
    libri = []
    for n, r in _righe(wb["Libreria"], INTESTAZIONE):
        libro = {campo or "elimina": v for (_, campo, _), v in zip(COLONNE, r)}
        libro["riga"] = n
        libri.append(libro)
    posizioni = [dict(zip(CAMPI_POSIZIONE, r)) for _, r in _righe(wb["Legenda"], LEGENDA)]
    return libri, posizioni
