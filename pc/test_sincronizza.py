import subprocess
import sys

import pytest
from openpyxl import load_workbook

import foglio
from modello import (CAMPI_LIBRO, CAMPI_POSIZIONE, Errore, leggi_csv, normalizza_isbn,
                     normalizza_posizione, scrivi_csv)
from sincronizza import Sincronizzatore

POS = [dict(zip(CAMPI_POSIZIONE, r)) for r in [
    ("M", "Studio", "luogo"), ("Pi", "corridoio", "luogo"), ("BOX22", "scatola", "luogo"),
    ("NC", "non collocato", "luogo"), ("1", "primo", "ripiano"), ("3", "terzo", "ripiano"),
    ("/", "seconda fila", "fila"), ("//", "terza fila", "fila")]]


def libro(id, titolo, autore="", posizione="NC", isbn=""):
    return dict(zip(CAMPI_LIBRO, [id, isbn, titolo, autore, "Ed, \"uno\"", posizione, "", "", ""]))


LIBRI = [libro("L0001", "Perché no?", "Zeta", "M3"), libro("L0002", "=1+1", "Àbaco", "M/3"),
         libro("L0003", "1984", "Orwell", "BOX22", "9788804668237")]


def git(cartella, *a):
    return subprocess.run(["git", "-C", str(cartella), *a], check=True, capture_output=True,
                          text=True, encoding="utf-8").stdout


class Banco:
    def __init__(self, tmp):
        self.tmp, self.risposte, self.domande, self.uscita = tmp, [], [], []
        subprocess.run(["git", "init", "-q", "--bare", "-b", "main", str(tmp / "remoto.git")], check=True)
        self.pc, self.tel = tmp / "pc" / "dati", tmp / "tel"
        self.pc.parent.mkdir()
        self.clona(self.tel)
        (self.tel / ".gitattributes").write_text("*.csv -text\n")
        self.telefono(LIBRI, POS)
        self.clona(self.pc)
        self.s = Sincronizzatore(self.pc, chiedi=self.chiedi, scrivi=self.uscita.append)
        self.x = self.s.excel
        self.s.esegui()

    def clona(self, dove):
        subprocess.run(["git", "clone", "-q", str(self.tmp / "remoto.git"), str(dove)], check=True,
                       capture_output=True)
        for k, v in (("user.name", "Prova"), ("user.email", "prova@example.com"), ("core.autocrlf", "false")):
            git(dove, "config", k, v)

    def chiedi(self, domanda, opzioni):
        self.domande.append(domanda)
        return self.risposte.pop(0)

    def telefono(self, libri, pos=None):
        if (self.tel / "libri.csv").exists():
            git(self.tel, "pull", "-q")
        (self.tel / "libri.csv").write_bytes(scrivi_csv(libri, CAMPI_LIBRO).encode())
        if pos:
            (self.tel / "posizioni.csv").write_bytes(scrivi_csv(pos, CAMPI_POSIZIONE).encode())
        git(self.tel, "add", ".")
        git(self.tel, "commit", "-qm", "telefono")
        git(self.tel, "push", "-q", "origin", "HEAD:main")

    def remoto(self, nome="libri.csv", campi=CAMPI_LIBRO):
        return leggi_csv(git(self.tmp / "remoto.git", "show", f"main:{nome}"), campi)

    def commit(self):
        return git(self.tmp / "remoto.git", "rev-parse", "main")

    def modifica(self, *celle, foglio_="Libreria"):
        """celle: (id o None per la prima riga libera, colonna, valore)"""
        wb = load_workbook(self.x)
        ws = wb[foglio_]
        for id, col, val in celle:
            c = foglio.INTESTAZIONE.index(col) + 1
            r = next(r for r in range(2, ws.max_row + 1)
                     if (ws.cell(r, 7).value == id if id else not ws.cell(r, 7).value))
            ws.cell(r, c).value = val
        wb.save(self.x)


@pytest.fixture
def b(tmp_path):
    return Banco(tmp_path)


def per_id(libri):
    return {r["id"]: r for r in libri}


def test_csv_andata_e_ritorno():
    t = scrivi_csv(LIBRI, CAMPI_LIBRO)
    assert leggi_csv(t, CAMPI_LIBRO) == LIBRI
    assert '"Ed, ""uno"""' in t and "\r" not in t


def test_isbn():
    assert normalizza_isbn("978-88-04-66823-7") == "9788804668237"
    assert normalizza_isbn("8804668237") == "9788804668237"
    assert normalizza_isbn("") == ""
    for s in ("9788804668238", "8804668238", "4006381333931", "abc", "²" * 13):
        with pytest.raises(ValueError):
            normalizza_isbn(s)


@pytest.mark.parametrize("dato,atteso", [("m3", "M3"), ("M/3", "M/3"), ("pi//1", "Pi//1"), ("", "NC"),
                                         ("box22", "BOX22"), ("BOX223", None), ("M7", None), ("Q", None)])
def test_posizione(dato, atteso):
    assert normalizza_posizione(dato, POS) == atteso


def test_due_volte_senza_modifiche(b):
    prima, righe = b.commit(), foglio.leggi(b.x)
    b.s.esegui()
    b.s.esegui()
    assert b.commit() == prima and foglio.leggi(b.x) == righe
    # Senza novità il file non si tocca; se differisce anche solo nella forma si riscrive.
    contenuto = b.x.read_bytes()
    b.s.esegui()
    assert b.x.read_bytes() == contenuto and "Biblioteca.xlsx è già aggiornato." in b.uscita
    b.modifica(("L0001", "Titolo", "  Perché   no? "), ("L0001", "Posizione", "m3"))
    b.s.esegui()
    assert b.commit() == prima and foglio.leggi(b.x) == righe
    assert b.remoto() == LIBRI


def test_protezione(b):
    ws = load_workbook(b.x)["Libreria"]
    assert ws.protection.sheet
    bloccate = [ws.cell(2, i).protection.locked for i in range(1, 11)]
    assert bloccate == [False] * 6 + [True] * 3 + [False]
    assert ws["A1"].protection.locked


def test_modifica(b):
    b.modifica(("L0001", "Titolo", "  Nuovo   titolo "), ("L0001", "Posizione", "pi/1"),
               ("L0002", "ISBN", 9788845292613))
    b.s.esegui()
    r = per_id(b.remoto())
    assert (r["L0001"]["titolo"], r["L0001"]["posizione"]) == ("Nuovo titolo", "Pi/1")
    assert r["L0002"]["isbn"] == "9788845292613" and r["L0002"]["titolo"] == "=1+1"
    assert r["L0001"]["modificato_il"] and not r["L0001"]["aggiunto_il"]
    assert r["L0003"] == LIBRI[2]


def test_aggiunta(b):
    b.modifica((None, "Titolo", "Aggiunto"))
    b.s.esegui()
    n = [r for r in b.remoto() if r["titolo"] == "Aggiunto"]
    assert len(n) == 1 and n[0]["posizione"] == "NC" and n[0]["aggiunto_il"]
    b.s.esegui()
    assert len(b.remoto()) == 4


def test_aggiunta_non_doppia_se_excel_non_sostituito(b, monkeypatch):
    b.modifica((None, "Titolo", "Aggiunto"))
    def ko(*a):
        raise Errore("aperto")
    with monkeypatch.context() as m:
        m.setattr(b.s, "sostituisci", ko)
        with pytest.raises(Errore):
            b.s.esegui()
    b.s.esegui()
    assert len(b.remoto()) == 4


def test_dice_che_cosa_cambia(b):
    b.telefono([{**LIBRI[0], "posizione": "M/3"}, LIBRI[1], LIBRI[2], libro("L0004", "Dal telefono", "Rossi")])
    b.modifica(("L0003", "Editore", ""), ("L0002", "Elimina", "x"), (None, "Titolo", "Dall'Excel"))
    b.risposte = [1]
    b.uscita.clear()
    b.s.esegui()
    testo = "\n".join(b.uscita)
    da_github, da_excel = testo.split("Modifiche fatte in Excel: 1 aggiunti, 1 modificati, 1 eliminati\n")
    assert "  * «Perché no?»: posizione M3 → M/3\n  + «Dal telefono» di Rossi, in NC\n" in da_github
    assert da_excel.startswith("  * «1984»: editore Ed, \"uno\" → (vuoto)\n  + «Dall'Excel», in NC\n  - «=1+1»\n")
    b.uscita.clear()
    b.s.esegui()
    assert "Nessuna novità da GitHub." in b.uscita and "Nessuna modifica in Excel da inviare." in b.uscita


def test_isbn_gia_presente(b):
    b.modifica((None, "ISBN", "9788804668237"))
    b.modifica((None, "Titolo", "1984 bis"))
    b.risposte = [1]
    b.s.esegui()
    assert len(b.domande) == 1 and len(b.remoto()) == 3


def test_eliminazione(b):
    b.modifica(("L0001", "Elimina", "x"))
    prima = b.commit()
    b.risposte = [0]
    with pytest.raises(Errore, match="Annullato"):
        b.s.esegui()
    assert b.commit() == prima
    b.risposte = [1]
    b.s.esegui()
    assert set(per_id(b.remoto())) == {"L0002", "L0003"}


def test_modifiche_da_entrambe_le_parti(b):
    b.modifica(("L0001", "Autore", "Da Excel"))
    tel = [dict(r) for r in LIBRI] + [libro("Ltel", "Dal telefono")]
    tel[0]["categoria"] = "Arte"
    b.telefono(tel)
    b.s.esegui()
    r = per_id(b.remoto())
    assert (r["L0001"]["autore"], r["L0001"]["categoria"]) == ("Da Excel", "Arte")
    assert "Ltel" in r and not b.domande
    assert "Ltel" in per_id(foglio.leggi(b.x)[0])


@pytest.mark.parametrize("scelta,atteso", [(0, "Da Excel"), (1, "Da telefono")])
def test_stesso_campo(b, scelta, atteso):
    b.modifica(("L0001", "Autore", "Da Excel"))
    tel = [dict(r) for r in LIBRI]
    tel[0]["autore"] = "Da telefono"
    b.telefono(tel)
    b.risposte = [scelta]
    b.s.esegui()
    assert per_id(b.remoto())["L0001"]["autore"] == atteso and len(b.domande) == 1


@pytest.mark.parametrize("celle,testo", [
    ([("L0001", "id", None)], "non hanno più"), ([("L0001", "id", "L0002")], "ripetuto"),
    ([("L0001", "id", "Lboh")], "sconosciuto"), ([("L0001", "ISBN", "123")], "ISBN"),
    ([("L0001", "Posizione", "Q9")], "legenda"), ([("L0001", "Titolo", None)], "titolo")])
def test_errori_non_inviano(b, celle, testo):
    prima = b.commit()
    b.modifica(*celle)
    copia = b.x.read_bytes()
    with pytest.raises(Errore, match=testo):
        b.s.esegui()
    assert b.commit() == prima and b.x.read_bytes() == copia


def test_legenda(b):
    wb = load_workbook(b.x)
    lg = wb["Legenda"]
    lg.cell(len(POS) + 2, 1).value, lg.cell(len(POS) + 2, 2).value = "BOX99", "scatola 99"
    wb.save(b.x)
    b.modifica(("L0001", "Posizione", "box99"))
    b.s.esegui()
    assert b.remoto("posizioni.csv", CAMPI_POSIZIONE)[-1] == {
        "sigla": "BOX99", "descrizione": "scatola 99", "tipo": "luogo"}
    assert per_id(b.remoto())["L0001"]["posizione"] == "BOX99"


def test_sigla_in_uso_non_eliminabile(b):
    wb = load_workbook(b.x)
    for c in range(1, 4):
        wb["Legenda"].cell(4, c).value = None  # BOX22
    wb.save(b.x)
    with pytest.raises(Errore, match="sigle tolte"):
        b.s.esegui()


def test_sigla_rinominata_altrove(b):
    nuovi = [{**l, "posizione": l["posizione"].replace("M", "Mi")} for l in LIBRI]
    b.telefono(nuovi, [{**p, "sigla": "Mi"} if p["sigla"] == "M" else p for p in POS])
    b.modifica(("L0001", "Posizione", "M1"))  # sigla vecchia: non deve passare
    prima = b.commit()
    b.risposte = [0]  # tiene quella dell'Excel
    with pytest.raises(Errore, match="sigle tolte"):
        b.s.esegui()
    assert b.commit() == prima
    b.domande.clear()
    b.modifica(("L0001", "Posizione", "M3"), ("L0002", "Autore", "Nuovo"))
    b.s.esegui()
    assert not b.domande
    libri = per_id(b.remoto())
    assert (libri["L0001"]["posizione"], libri["L0002"]["posizione"], libri["L0002"]["autore"]) == ("Mi3", "Mi/3", "Nuovo")
    assert "M" not in {p["sigla"] for p in b.remoto("posizioni.csv", CAMPI_POSIZIONE)}


def test_aperto_in_libreoffice(b):
    b.modifica(("L0001", "Autore", "Da LibreOffice"))
    prima, segnale = b.commit(), b.x.parent / ".~lock.Biblioteca.xlsx#"
    segnale.write_text("")
    with pytest.raises(Errore, match="LibreOffice"):
        b.s.esegui()
    assert b.commit() == prima
    segnale.unlink()
    b.s.esegui()
    assert per_id(b.remoto())["L0001"]["autore"] == "Da LibreOffice"


@pytest.mark.skipif(sys.platform != "win32", reason="blocco dei file di Windows")
def test_file_aperto(b):
    prima = b.commit()
    import ctypes
    k = ctypes.windll.kernel32
    k.CreateFileW.restype = ctypes.c_void_p
    h = k.CreateFileW(str(b.x), 0x80000000, 1, None, 3, 0, None)  # come Excel: altri solo in lettura
    try:
        with pytest.raises(Errore, match="aperto"):
            b.s.esegui()
    finally:
        k.CloseHandle(ctypes.c_void_p(h))
    assert b.commit() == prima


def test_invio_superato_da_altri(b):
    b.modifica(("L0001", "Autore", "Da Excel"))
    vero, fatto = b.s.invia, []
    def invia(dati, msg):
        if not fatto:
            fatto.append(1)
            b.telefono(LIBRI + [libro("Ltel", "In corsa")])
        return vero(dati, msg)
    b.s.invia = invia
    b.s.esegui()
    r = per_id(b.remoto())
    assert r["L0001"]["autore"] == "Da Excel" and "Ltel" in r


def test_senza_rete(b):
    b.modifica(("L0001", "Autore", "Da Excel"))
    git(b.pc, "remote", "set-url", "origin", str(b.tmp / "assente.git"))
    with pytest.raises(Errore, match="non raggiungibile"):
        b.s.esegui()
    git(b.pc, "remote", "set-url", "origin", str(b.tmp / "remoto.git"))
    b.s.esegui()
    assert per_id(b.remoto())["L0001"]["autore"] == "Da Excel"
