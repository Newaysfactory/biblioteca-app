#!/bin/bash
# Prova completa su Mac con LibreOffice, usata da GitHub Actions. Il "GitHub" della prova è una copia locale.
set -eo pipefail
export PATH="/usr/bin:$PATH" # il Python di Apple, quello che c'è su un Mac qualunque
QUI="$(cd "$(dirname "$0")/.." && pwd)"
P="$(mktemp -d)/biblioteca di prova"
mkdir -p "$P"
export GIT_AUTHOR_NAME=Prova GIT_AUTHOR_EMAIL=prova@example.com GIT_COMMITTER_NAME=Prova GIT_COMMITTER_EMAIL=prova@example.com

# Dati inventati e programma preso da questa copia.
git init -q -b main "$P/tel"
# Lo spazio iniziale serve solo ai test dei CSV: dall'Excel verrebbe tolto.
sed 's/^L0004,, /L0004,,/' "$QUI/core/src/test/resources/da_python.csv" > "$P/tel/libri.csv"
cd "$P"
python3 - "$QUI/pc" <<'P'
import sys
sys.path.insert(0, sys.argv[1])
import installa
testo = installa.CATALOGO_VUOTO["posizioni.csv"].replace("NC,", "M,Studio,luogo\nPi,corridoio,luogo\nBOX22,scatola,luogo\nNC,", 1)
open("tel/posizioni.csv", "w", encoding="utf-8", newline="").write(testo)
P
git -C tel add . && git -C tel commit -qm "Dati di prova"
git clone -q --bare tel remoto.git
git clone -q -b main remoto.git dati
python3 - "$QUI" "$P" <<'P'
import sys
from pathlib import Path
sys.path.insert(0, sys.argv[1] + "/pc")
import installa
installa.PROGRAMMA = Path(sys.argv[1]).as_uri()
problema = installa.installa(Path(sys.argv[2]), "prova/remoto")
assert problema is None, problema
P
programma/.venv/bin/python --version
programma/.venv/bin/python -m pip install -q pytest
programma/.venv/bin/python -m pytest -q programma/pc

# Il Portachiavi conserva il token solo per quel repository e se lo riprende.
programma/.venv/bin/python - <<'P'
import sys
from pathlib import Path
sys.path.insert(0, "programma/pc")
import installa
d = Path("prova token"); d.mkdir()
installa.git(d, "init", "-q")
installa.git(d, "remote", "add", "origin", "https://github.com/prova/inesistente.git")
def letto(repo):
    r = installa.git(d, "credential", "fill", input=f"protocol=https\nhost=github.com\npath={repo}.git\n\n")
    return "password=finto2" in r.stdout
installa.usa_token(d, "finto1"); installa.usa_token(d, "finto2")
assert letto("prova/inesistente") and not letto("altro/repository")
print("ok: token nel Portachiavi")
P

sincronizza() { "./Sincronizza biblioteca.command" --non-aprire </dev/null; }
attendi() { grep -qF "$1" <<<"$2" || { echo "Atteso: $1"; echo "$2"; exit 1; }; echo "ok: $1"; }
libreoffice() { # riapre e salva il file, come farebbe l'utente
  /Applications/LibreOffice.app/Contents/MacOS/soffice --headless --convert-to xlsx --outdir "$P/lo" "$P/Biblioteca.xlsx" >/dev/null
  mv "$P/lo/Biblioteca.xlsx" "$P/Biblioteca.xlsx"
}

attendi "Creo Biblioteca.xlsx" "$(sincronizza)"
libreoffice
attendi "Nessuna modifica" "$(sincronizza)"

programma/.venv/bin/python - <<'P'
from openpyxl import load_workbook
wb = load_workbook("Biblioteca.xlsx")
ws = wb["Libreria"]
ws["E2"] = "Prova"
n = next(r for r in range(2, ws.max_row + 1) if not ws.cell(r, 7).value)
for c, v in ((1, "Però, un libro nuovo"), (2, "Autore di Prova"), (4, "nc"), (6, "978-88-17-10610-8")):
    ws.cell(n, c).value = v
wb.save("Biblioteca.xlsx")
P
libreoffice
attendi "Excel: 1 aggiunti, 1 modificati" "$(sincronizza)"
git -C remoto.git show main:libri.csv | grep -q '9788817106108,"Però, un libro nuovo",Autore di Prova,,NC,'
[ "$(git -C remoto.git diff --numstat main~1 main -- libri.csv | cut -f1,2)" = "$(printf '2\t1')" ]
echo "ok: cambiate solo le righe giuste"

# Foglio ancora protetto dopo il salvataggio con LibreOffice.
libreoffice
programma/.venv/bin/python - <<'P'
from openpyxl import load_workbook
ws = load_workbook("Biblioteca.xlsx")["Libreria"]
assert ws.protection.sheet and ws["G2"].protection.locked and not ws["A2"].protection.locked
assert ws.auto_filter.ref and len(ws.data_validations.dataValidation) >= 2
print("ok: protezione, filtri e menu a tendina")
P

# Aperto davvero: la sincronizzazione apre LibreOffice e, finché è aperto, si rifiuta di ripartire.
"./Sincronizza biblioteca.command" </dev/null &
for _ in $(seq 60); do [ -e ".~lock.Biblioteca.xlsx#" ] && break; sleep 1; done
ls -a
pgrep -fl "soffice|open -a" || true
attendi "è aperto" "$(sincronizza || true)"
pkill -f soffice || true
