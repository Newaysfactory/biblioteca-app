"""Formato dei CSV, regole sui campi e unione delle modifiche."""
import csv
import hashlib
import io
import re
import unicodedata

CAMPI_LIBRO = ["id", "isbn", "titolo", "autore", "editore", "posizione",
               "categoria", "aggiunto_il", "modificato_il"]
MODIFICABILI = ["isbn", "titolo", "autore", "editore", "posizione", "categoria"]
CAMPI_POSIZIONE = ["sigla", "descrizione", "tipo"]
TIPI = ("luogo", "ripiano", "fila")
SENZA_POSTO = "NC"


class Errore(Exception):
    """Problema da mostrare all'utente: nulla è stato inviato."""


def leggi_csv(testo, campi):
    righe = list(csv.reader(io.StringIO(testo, newline=""), strict=True))
    if not righe or righe[0] != campi:
        raise Errore(f"Intestazione CSV inattesa: {righe[:1]}")
    for n, r in enumerate(righe[1:], 2):
        if len(r) != len(campi):
            raise Errore(f"CSV, record {n}: {len(r)} campi invece di {len(campi)}")
    dati = [dict(zip(campi, r)) for r in righe[1:]]
    chiavi = [d[campi[0]] for d in dati]
    if len(set(chiavi)) != len(chiavi) or "" in chiavi:
        raise Errore(f"CSV: valori di '{campi[0]}' vuoti o ripetuti")
    return dati


def scrivi_csv(dati, campi):
    f = io.StringIO(newline="")
    w = csv.writer(f, lineterminator="\n")
    w.writerow(campi)
    w.writerows([d[c] for c in campi] for d in dati)
    return f.getvalue()


def pulisci(valore):
    if valore is None:
        return ""
    if isinstance(valore, float) and valore.is_integer():
        valore = int(valore)
    return re.sub(r"\s+", " ", str(valore)).strip()


def normalizza_isbn(testo):
    """ISBN-13 senza trattini; '' se vuoto; ValueError se non valido."""
    s = re.sub(r"[\s\-\u2010-\u2015]", "", testo).upper()
    if not s:
        return ""
    if re.fullmatch(r"[0-9]{9}[0-9X]", s):
        somma = sum((10 - i) * (10 if c == "X" else int(c)) for i, c in enumerate(s))
        if somma % 11:
            raise ValueError(testo)
        s = "978" + s[:9]
        return s + _controllo13(s)
    if re.fullmatch(r"97[89][0-9]{10}", s) and _controllo13(s[:12]) == s[12]:
        return s
    raise ValueError(testo)


def _controllo13(s):
    return str(-sum(int(c) * (3 if i % 2 else 1) for i, c in enumerate(s)) % 10)


def normalizza_posizione(testo, posizioni):
    """Riporta la sigla alla forma della legenda; None se non è valida."""
    if not testo:
        return SENZA_POSTO
    luoghi = [p["sigla"] for p in posizioni if p["tipo"] == "luogo"]
    file = [p["sigla"] for p in posizioni if p["tipo"] == "fila"]
    ripiani = [p["sigla"] for p in posizioni if p["tipo"] == "ripiano"]
    t = testo.casefold()
    for luogo in luoghi:
        if t == luogo.casefold():
            return luogo
    for luogo in luoghi:
        if luogo == SENZA_POSTO or luogo[-1].isdigit():
            continue
        for fila in [""] + file:
            for ripiano in [""] + ripiani:
                if t == (luogo + fila + ripiano).casefold():
                    return luogo + fila + ripiano
    return None


def ordine(libro):
    def k(s):
        s = unicodedata.normalize("NFKD", s.casefold())
        return "".join(c for c in s if not unicodedata.combining(c))
    return (not libro["autore"], k(libro["autore"]), k(libro["titolo"]), libro["id"])


def nuovo_id(*parti):
    """Id ricavato dal contenuto: rifare la stessa sincronizzazione non duplica."""
    alfabeto = "abcdefghjkmnpqrstuvwxyz23456789"
    n = int.from_bytes(hashlib.sha256("\x1f".join(parti).encode()).digest(), "big")
    s = ""
    for _ in range(10):
        n, r = divmod(n, len(alfabeto))
        s += alfabeto[r]
    return "L" + s


def unisci(base, mie, eliminati, attuali, chiave, campi, chiedi):
    """Applica ad `attuali` ciò che è cambiato fra `base` e `mie`.

    chiedi(domanda, opzioni) restituisce l'indice dell'opzione scelta.
    Restituisce (risultato, chiavi cambiate, chiavi eliminate).
    """
    b = {r[chiave]: r for r in base}
    m = {r[chiave]: r for r in mie}
    risultato, cambiate, tolte = [], set(), set()
    presenti = set()
    for att in attuali:
        k = att[chiave]
        presenti.add(k)
        if k in eliminati:
            tolte.add(k)
            continue
        r = dict(att)
        if k in m:
            prima = b.get(k, {})
            for c in campi:
                mio, suo, vecchio = m[k][c], att[c], prima.get(c)
                if mio == vecchio or mio == suo:
                    continue
                if suo != vecchio:
                    nome = att.get("titolo") or k
                    if chiedi(f"«{nome}», campo {c}: cambiato sia in Excel sia altrove.",
                              [f"Excel: {mio or '(vuoto)'}", f"Altrove: {suo or '(vuoto)'}"]):
                        continue
                r[c] = mio
                cambiate.add(k)
        risultato.append(r)
    for k, r in m.items():
        if k in presenti or k in eliminati:
            continue
        if k in b:
            if all(r[c] == b[k][c] for c in campi):
                continue
            nome = r.get("titolo") or k
            if chiedi(f"«{nome}» è stato modificato in Excel ma eliminato altrove.",
                      ["Ripristinalo", "Lascialo eliminato"]):
                continue
        risultato.append(dict(r))
        cambiate.add(k)
    return risultato, cambiate, tolte
