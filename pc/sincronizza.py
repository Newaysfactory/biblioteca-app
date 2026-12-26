"""Sincronizza Biblioteca.xlsx con il repository GitHub dei dati.

Cartella di una biblioteca: Biblioteca.xlsx, dati/ (i CSV) e programma/ (questo repository)."""
import datetime
import os
import shutil
import subprocess
import sys
from pathlib import Path

import foglio
import installa
from modello import (CAMPI_LIBRO, CAMPI_POSIZIONE, MODIFICABILI, TIPI, Errore, leggi_csv,
                     normalizza_isbn, normalizza_posizione, nuovo_id, scrivi_csv, unisci)

PROGRAMMA = Path(__file__).resolve().parent.parent
DATI = PROGRAMMA.parent / "dati"
FILE = (("libri.csv", CAMPI_LIBRO), ("posizioni.csv", CAMPI_POSIZIONE))
COPIE = 20
MOSTRATE = 50  # variazioni elencate una per una


def chiedi_console(domanda, opzioni):
    print("\n" + domanda)
    for i, o in enumerate(opzioni, 1):
        print(f"  {i}) {o}")
    while True:
        s = input("Scelta: ").strip()
        if s.isdigit() and 1 <= int(s) <= len(opzioni):
            return int(s) - 1


def leggi_modifiche(excel, base_l, base_p, impronta):
    """Controlla l'Excel e restituisce (libri, eliminati, posizioni, sigle eliminate)."""
    righe, posizioni = foglio.leggi(excel)
    errori = []

    sigle = [p["sigla"] for p in posizioni]
    for p in posizioni:
        p["tipo"] = p["tipo"].lower() or "luogo"
        if not p["sigla"] or not p["descrizione"] or p["tipo"] not in TIPI:
            errori.append(f"Legenda, «{p['sigla'] or p['descrizione']}»: riga incompleta o tipo non valido")
    if len(set(sigle)) != len(sigle):
        errori.append("Legenda: ci sono sigle ripetute")

    base = {b["id"]: b for b in base_l}
    libri, eliminati, visti = [], set(), set()
    for r in righe:
        dove = f"Riga {r['riga']}"
        if r["elimina"].lower() not in ("", "x"):
            errori.append(f"{dove}: nella colonna Elimina è ammessa solo x")
        if r["id"]:
            if r["id"] not in base:
                errori.append(f"{dove}: id «{r['id']}» sconosciuto")
                continue
            if r["id"] in visti:
                errori.append(f"{dove}: id «{r['id']}» ripetuto")
                continue
            visti.add(r["id"])
            if r["elimina"]:
                eliminati.add(r["id"])
                continue
        elif r["elimina"] or not any(r[c] for c in MODIFICABILI):
            continue
        vecchio = base.get(r["id"])
        if not r["titolo"] and not (vecchio and not vecchio["titolo"]):
            errori.append(f"{dove}: manca il titolo")
        if not vecchio or r["isbn"] != vecchio["isbn"]:
            try:
                r["isbn"] = normalizza_isbn(r["isbn"])
            except ValueError:
                errori.append(f"{dove}: ISBN «{r['isbn']}» non valido")
        if not vecchio or r["posizione"] != vecchio["posizione"]:
            p = normalizza_posizione(r["posizione"], posizioni)
            if p is None:
                errori.append(f"{dove}: posizione «{r['posizione']}» non prevista dalla legenda")
            else:
                r["posizione"] = p
        if not vecchio:
            r["id"] = nuovo_id(impronta, str(r["riga"]), *(r[c] for c in MODIFICABILI))
            r["aggiunto_il"] = r["modificato_il"] = ""
        libri.append({c: r[c] for c in CAMPI_LIBRO})
    mancanti = [b for b in base_l if b["id"] not in visti]
    if mancanti:
        errori.append(f"{len(mancanti)} libri non hanno più la loro riga o il loro id, per esempio "
                      f"«{mancanti[0]['titolo']}». Per eliminare un libro scrivi x nella colonna Elimina")
    if errori:
        altri = f"\n  ... e altri {len(errori) - 20}" if len(errori) > 20 else ""
        raise Errore("Controlla l'Excel:\n  " + "\n  ".join(errori[:20]) + altri)
    return libri, eliminati, posizioni, {p["sigla"] for p in base_p} - set(sigle)


def variazioni(prima, dopo):
    """Che cosa cambia fra due versioni dei dati, una riga per libro o voce di legenda."""
    def confronta(vecchi, nuovi, chiave, campi, nome, dettagli):
        v, n = {r[chiave]: r for r in vecchi}, {r[chiave]: r for r in nuovi}
        for k, r in n.items():
            if k not in v:
                yield f"  + {nome(r)}{dettagli(r)}"
            elif cambi := [f"{c} {v[k][c] or '(vuoto)'} → {r[c] or '(vuoto)'}" for c in campi if v[k][c] != r[c]]:
                yield f"  * {nome(v[k])}: {', '.join(cambi)}"
        yield from (f"  - {nome(r)}" for k, r in v.items() if k not in n)

    righe = [*confronta(prima[0], dopo[0], "id", MODIFICABILI, lambda r: f"«{r['titolo'] or r['isbn'] or r['id']}»",
                        lambda r: (f" di {r['autore']}" if r["autore"] else "") + f", in {r['posizione']}"),
             *confronta(prima[1], dopo[1], "sigla", ["descrizione", "tipo"], lambda r: f"legenda {r['sigla']}",
                        lambda r: f": {r['descrizione']}")]
    return righe[:MOSTRATE] + ([f"  ... e altre {len(righe) - MOSTRATE}"] if len(righe) > MOSTRATE else [])


class Sincronizzatore:
    def __init__(self, dati=DATI, excel=None, chiedi=chiedi_console, scrivi=print,
                 leggi_token=installa.leggi_token):
        self.dati = Path(dati)
        self.excel = Path(excel) if excel else self.dati.parent / "Biblioteca.xlsx"
        self.stato = self.dati / ".sync"
        self.chiedi, self.scrivi, self.leggi_token = chiedi, scrivi, leggi_token

    def git(self, *arg, controlla=True):
        r = installa.git(self.dati, *arg)
        if controlla and r.returncode:
            raise Errore(f"git {arg[0]} non riuscito:\n{r.stderr.strip()}")
        return r

    def carica(self, cartella):
        return [leggi_csv((cartella / n).read_bytes().decode("utf-8"), c) for n, c in FILE]

    def salva(self, cartella, dati):
        for (nome, campi), d in zip(FILE, dati):
            (cartella / nome).write_bytes(scrivi_csv(d, campi).encode("utf-8"))

    def controlla_chiuso(self):
        # LibreOffice non blocca il file, ma finché è aperto ne tiene accanto uno di segnalazione.
        if (self.excel.parent / f".~lock.{self.excel.name}#").exists():
            raise Errore(f"{self.excel.name} è aperto in LibreOffice: salvalo, chiudilo e riprova. "
                         "Se invece è già chiuso, aprilo e chiudilo di nuovo.")
        if self.excel.exists():
            try:
                with open(self.excel, "r+b"):
                    pass
            except PermissionError:
                raise Errore(f"{self.excel.name} è aperto: salvalo, chiudilo e riprova.")

    def scarica(self):
        if self.git("status", "--porcelain", "--", "libri.csv", "posizioni.csv").stdout.strip():
            raise Errore("I CSV in 'dati' sono stati modificati a mano: vanno prima ripristinati o salvati in git.")
        r = self.git("fetch", "origin", controlla=False)
        if r.returncode and installa.problema_accesso(r.stderr):
            self.rinnova_accesso("GitHub non accetta l'accesso di questo computer: il token manca, è sbagliato o è scaduto.")
            r = self.git("fetch", "origin", controlla=False)
        if r.returncode and "could not resolve host" in r.stderr.lower():
            raise Errore("Manca la connessione a internet. L'Excel resta com'è: puoi usarlo e sincronizzare più tardi.")
        if r.returncode:
            raise Errore("GitHub non raggiungibile. L'Excel resta com'è: puoi usarlo e "
                         f"sincronizzare più tardi.\n{r.stderr.strip()}")
        self.git("merge", "--ff-only", "@{u}")

    def rinnova_accesso(self, motivo):
        self.scrivi(motivo)
        if not installa.chiedi_token(self.dati, self.leggi_token, self.scrivi):
            raise Errore(f"{motivo}\nL'Excel resta com'è: puoi usarlo e sincronizzare quando hai un token nuovo.")

    def esegui(self):
        self.controlla_chiuso()
        self.stato.mkdir(exist_ok=True)
        for _ in range(3):
            self.scrivi("Scarico i dati da GitHub...")
            self.scarica()
            attuali = self.carica(self.dati)
            nuovi, messaggio = attuali, None
            if self.excel.exists():
                if (self.stato / "base").exists():
                    self.elenca("Novità da GitHub (telefoni o altri computer):",
                                variazioni(self.carica(self.stato / "base"), attuali), "Nessuna novità da GitHub.")
                self.scrivi(f"Leggo {self.excel.name}...")
                nuovi, messaggio = self.applica(attuali)
                self.elenca(f"Modifiche fatte in {messaggio}", variazioni(attuali, nuovi),
                            "Nessuna modifica in Excel da inviare.")
            provvisorio = self.stato / "nuovo.xlsx"
            foglio.scrivi(provvisorio, *nuovi)
            if messaggio:
                self.scrivi("Invio le modifiche a GitHub...")
                if not self.invia(nuovi, messaggio):
                    continue
            if self.gia_uguale(provvisorio, nuovi):
                provvisorio.unlink()
                self.scrivi(f"{self.excel.name} è già aggiornato.")
            else:
                self.scrivi(f"{'Aggiorno' if self.excel.exists() else 'Creo'} {self.excel.name}...")
                self.sostituisci(provvisorio, nuovi)
            self.scrivi(f"Fatto. Libri in catalogo: {len(nuovi[0])}")
            return
        raise Errore("I dati continuano a cambiare: riprova tra poco.")

    def elenca(self, titolo, righe, altrimenti):
        self.scrivi("\n".join([titolo, *righe]) if righe else altrimenti)

    def applica(self, attuali):
        base_dir = self.stato / "base"
        if not base_dir.exists():
            raise Errore(f"Non so da quale versione parte {self.excel.name}. Spostalo altrove e riprova: "
                         "ne verrà creato uno nuovo.")
        base_l, base_p = self.carica(base_dir)
        impronta = scrivi_csv(base_l, CAMPI_LIBRO)
        libri, eliminati, posizioni, sigle_tolte = leggi_modifiche(self.excel, base_l, base_p, impronta)
        att_l, att_p = attuali

        nuove_p, cambiate_p, tolte_p = unisci(base_p, posizioni, sigle_tolte, att_p, "sigla",
                                              ["descrizione", "tipo"], self.chiedi)
        ids_base = {b["id"] for b in base_l}
        isbn = {b["isbn"]: b for b in att_l if b["isbn"] and b["id"] not in eliminati}
        gia = {b["id"] for b in att_l}
        scartati = set()
        for r in libri:
            if r["id"] in ids_base or r["id"] in gia or not r["isbn"]:
                continue
            if r["isbn"] in isbn and self.chiedi(
                    f"«{r['titolo']}»: l'ISBN {r['isbn']} c'è già ({isbn[r['isbn']]['titolo']}).",
                    ["Aggiungi un'altra copia", "Non aggiungere"]):
                scartati.add(r["id"])
            isbn.setdefault(r["isbn"], r)
        libri = [r for r in libri if r["id"] not in scartati]

        nuovi, cambiati, tolti = unisci(base_l, libri, eliminati, att_l, "id", MODIFICABILI, self.chiedi)
        oggi = datetime.date.today().isoformat()
        for r in nuovi:
            if r["id"] in cambiati:
                r["modificato_il"] = oggi
                if r["id"] not in gia and r["id"] not in ids_base:
                    r["aggiunto_il"] = oggi

        # Una sigla tolta dalla legenda, qui o altrove, non deve lasciare libri con una posizione inesistente.
        orfani = [r for r in nuovi if normalizza_posizione(r["posizione"], nuove_p) is None
                  and (r["id"] in cambiati or normalizza_posizione(r["posizione"], att_p) is not None)]
        if orfani:
            raise Errore(f"{len(orfani)} libri usano sigle tolte dalla legenda, per esempio "
                         f"«{orfani[0]['titolo']}» ({orfani[0]['posizione']}).")
        if tolti:
            nomi = [r["titolo"] for r in att_l if r["id"] in tolti]
            elenco = "\n".join(f"  - {t}" for t in nomi[:15]) + ("\n  ..." if len(nomi) > 15 else "")
            if self.chiedi(f"Stai per eliminare {len(nomi)} libri:\n{elenco}", ["Annulla", "Elimina"]) == 0:
                raise Errore("Annullato: non è stato inviato nulla. Togli le x dalla colonna Elimina e riprova.")
        aggiunti = len([r for r in nuovi if r["id"] in cambiati and r["id"] not in gia])
        parti = [f"{n} {t}" for n, t in ((aggiunti, "aggiunti"), (len(cambiati) - aggiunti, "modificati"),
                                         (len(tolti), "eliminati"),
                                         (len(cambiate_p) + len(tolte_p), "voci di legenda")) if n]
        return [nuovi, nuove_p], ("Excel: " + ", ".join(parti)) if parti else None

    def invia(self, dati, messaggio):
        prima = self.git("rev-parse", "HEAD").stdout.strip()
        self.salva(self.dati, dati)
        nomi = [n for n, _ in FILE]
        try:
            self.git("commit", "-m", messaggio, "--", *nomi)
            r = self.git("push", "origin", "HEAD", controlla=False)
        except Errore:
            self.git("checkout", prima, "--", *nomi)
            raise
        if r.returncode == 0:
            return True
        # Solo il commit appena creato: torna indietro lasciando intatto il resto.
        self.git("reset", "--soft", prima)
        self.git("checkout", prima, "--", *nomi)
        if installa.problema_accesso(r.stderr):
            self.rinnova_accesso("Questo computer può leggere i dati ma non scriverli.")
            return False
        if "rejected" in r.stderr or "fetch first" in r.stderr:
            self.scrivi("Nel frattempo i dati sono cambiati: riprovo.")
            return False
        raise Errore(f"Invio a GitHub non riuscito, l'Excel resta com'è:\n{r.stderr.strip()}")

    def gia_uguale(self, provvisorio, dati):
        """Vero se riscrivere l'Excel non cambierebbe niente, nemmeno le righe scartate o scritte in altro modo."""
        base = self.stato / "base"
        return (self.excel.exists() and base.exists() and self.carica(base) == dati
                and foglio.leggi(self.excel) == foglio.leggi(provvisorio))

    def sostituisci(self, provvisorio, dati):
        try:
            self.controlla_chiuso()
        except Errore:
            raise Errore("Dati inviati, ma l'Excel è stato aperto nel frattempo. Chiudilo e sincronizza di nuovo.")
        if self.excel.exists():
            copie = self.stato / "copie"
            copie.mkdir(exist_ok=True)
            ora = datetime.datetime.now().strftime("%Y-%m-%d %H%M%S")
            shutil.copy2(self.excel, copie / f"Biblioteca {ora}.xlsx")
            for vecchia in sorted(copie.glob("Biblioteca *.xlsx"))[:-COPIE]:
                vecchia.unlink()
        try:
            os.replace(provvisorio, self.excel)
        except PermissionError:
            raise Errore("Dati inviati, ma l'Excel è stato aperto nel frattempo. Chiudilo e sincronizza di nuovo.")
        base = self.stato / "base"
        base.mkdir(exist_ok=True)
        self.salva(base, dati)


def apri(percorso):
    if sys.platform == "win32":
        os.startfile(percorso)
    elif subprocess.run(["open", "-a", "LibreOffice", str(percorso)], capture_output=True).returncode:
        subprocess.run(["open", str(percorso)])


# $1: terminale. Aspetta che lo script sia finito, altrimenti macOS chiederebbe conferma. Se dopo 5 secondi c'è ancora
# qualcosa in corso, la sincronizzazione è partita da un Terminale usato a mano: la finestra resta.
CHIUDI_FINESTRA = """
finestra=$(osascript -e "tell application \\"Terminal\\" to get id of first window whose tty of selected tab is \\"$1\\"") || exit
for _ in $(seq 25); do
  if [ -z "$(ps -t "${1#/dev/}" -o pid=)" ]; then
    exec osascript -e "tell application \\"Terminal\\" to close window id $finestra"
  fi
  sleep 0.2
done
"""


def chiudi_terminale():
    """Sul Mac la finestra resterebbe aperta anche a script finito; su Windows si chiude da sola."""
    if sys.platform == "darwin" and os.environ.get("TERM_PROGRAM") == "Apple_Terminal" and sys.stdin.isatty():
        subprocess.Popen(["/bin/bash", "-c", CHIUDI_FINESTRA, "chiudi", os.ttyname(0)], start_new_session=True,
                         stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def aggiorna_programma():
    """Prende le correzioni pubblicate. Vero se è cambiato qualcosa; senza rete si va avanti con quello che c'è."""
    if PROGRAMMA.name != "programma" or "--aggiornato" in sys.argv:
        return False  # copia di lavoro, oppure già fatto
    print("Cerco aggiornamenti del programma...")
    prima = installa.git(PROGRAMMA, "rev-parse", "HEAD").stdout
    if installa.git(PROGRAMMA, "pull", "-q", "--ff-only").returncode:
        return False
    if installa.git(PROGRAMMA, "rev-parse", "HEAD").stdout == prima:
        return False
    installa.librerie(PROGRAMMA)
    print("Programma aggiornato.")
    return True


def main():
    if aggiorna_programma():
        return subprocess.run([sys.executable, __file__, *sys.argv[1:], "--aggiornato"]).returncode
    s = Sincronizzatore()
    try:
        s.esegui()
    except Errore as e:
        print(f"\nATTENZIONE: {e}")
        return 1
    if "--non-aprire" not in sys.argv:
        # Qui e non nel file di avvio: quello già installato sui computer non si aggiorna.
        installa.chiedi(f"\nPremi Invio per aprire {s.excel.name}")
        apri(s.excel)
        chiudi_terminale()
    return 0


if __name__ == "__main__":
    sys.exit(main())
