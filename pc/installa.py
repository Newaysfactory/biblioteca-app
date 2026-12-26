"""Prepara la sincronizzazione dell'Excel su un computer, con un token al posto dell'account GitHub.

Questo file funziona anche da solo: `python installa.py [url del repository] [cartella]` scarica il resto.
Si può rilanciare senza danni; una cartella per ogni biblioteca.
"""
import getpass
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

SITO = "https://github.com"
PROGRAMMA = "https://github.com/Newaysfactory/biblioteca-app.git"
ESEMPIO = "https://github.com/Newaysfactory/biblioteca-dati"
UTENTE = "x-access-token"  # con un token GitHub non guarda il nome
WINDOWS = sys.platform == "win32"
AIUTO = "manager" if WINDOWS else "osxkeychain"  # Gestione credenziali di Windows, Portachiavi del Mac


CATALOGO_VUOTO = {
    "libri.csv": "id,isbn,titolo,autore,editore,posizione,categoria,aggiunto_il,modificato_il\n",
    # La stessa di Raccolte.kt.
    "posizioni.csv": "sigla,descrizione,tipo\nNC,non collocato,luogo\n"
                     "1,primo ripiano dall'alto,ripiano\n2,secondo ripiano dall'alto,ripiano\n"
                     "3,terzo ripiano dall'alto,ripiano\n4,quarto ripiano dall'alto,ripiano\n"
                     "5,quinto ripiano dall'alto,ripiano\n/,seconda fila,fila\n//,terza fila,fila\n",
}


def normalizza_repo(testo):
    """"https://github.com/rossi/libri.git" o "rossi/libri" -> "rossi/libri"; None se non è un repository."""
    m = re.fullmatch(r"(?:(?:https?://)?(?:www\.)?github\.com/)?([a-z0-9-]+/[a-z0-9._-]+?)(?:\.git)?/?",
                     testo.strip(), re.I)
    return m.group(1) if m and m.group(1).split("/")[1].strip(".") else None


def repo_di(cartella):
    """Il repository dei dati di questa cartella, come "proprietario/nome"."""
    url = git(cartella, "remote", "get-url", "origin").stdout.strip()
    m = re.search(r"[/:]([^/:]+/[^/]+?)(?:\.git)?/?$", url)
    return m.group(1) if m else ""


def git(cartella, *arg, **altro):
    """Messaggi sempre in inglese, perché vanno riconosciuti, e nessuna domanda da parte di git."""
    amb = {**os.environ, "GIT_TERMINAL_PROMPT": "0", "LC_ALL": "C", "LANGUAGE": ""}
    if con_token(cartella):
        amb["GCM_INTERACTIVE"] = "never"
    return esegui_git(cartella, *arg, env=amb, **altro)


def esegui_git(cartella, *arg, **altro):
    return subprocess.run(["git", "-C", str(cartella), *arg], capture_output=True, text=True,
                          encoding="utf-8", errors="replace", **altro)


def con_token(cartella):
    r = esegui_git(cartella, "config", "--local", f"credential.{SITO}.username")
    return r.stdout.strip() == UTENTE


def problema_accesso(errore):
    """Vero se GitHub ha risposto ma non ha accettato le credenziali. Un repository privato risulta inesistente."""
    e = errore.lower()
    return any(p in e for p in ("authentication failed", "could not read username", "could not read password",
                                "invalid username or", "repository not found", "error: 401", "error: 403",
                                "write access to repository not granted"))


def usa_token(cartella, token):
    """Conserva il token fra le credenziali del computer, solo per questo repository."""
    c = f"credential.{SITO}"
    repo = repo_di(cartella)
    # Un altro account GitHub già presente sul computer non viene né usato né toccato.
    git(cartella, "config", "--local", f"{c}.username", UTENTE)
    git(cartella, "config", "--local", f"{c}.useHttpPath", "true")
    git(cartella, "config", "--local", f"{c}.provider", "generic")
    git(cartella, "config", "--local", "--replace-all", f"{c}.helper", "")
    git(cartella, "config", "--local", "--add", f"{c}.helper", AIUTO)
    git(cartella, "remote", "set-url", "origin", f"{SITO}/{repo}.git")
    protocollo, host = SITO.split("://")
    voce = f"protocol={protocollo}\nhost={host}\npath={repo}.git\nusername={UTENTE}\n"
    git(cartella, "credential", "reject", input=voce + "\n")  # toglie quello vecchio
    git(cartella, "credential", "approve", input=f"{voce}password={token}\n\n")


def prova(cartella):
    """None se si può leggere e scrivere, altrimenti che cosa non va. Non cambia nulla su GitHub."""
    r = git(cartella, "fetch", "origin")
    if r.returncode == 0:
        # --dry-run chiede il permesso di scrivere ma non invia nulla. Il commit vuoto serve se il repository è vuoto.
        chi = [x for n in ("name", "email") for x in ("-c", f"user.{n}=prova")]
        vuoto = git(cartella, "mktree", input="").stdout.strip()
        commit = git(cartella, *chi, "commit-tree", vuoto, "-m", "prova").stdout.strip()
        r = git(cartella, "push", "--dry-run", "origin", f"{commit}:refs/heads/prova-accesso")
        if r.returncode and problema_accesso(r.stderr):
            return "Il token può leggere ma non scrivere: serve il permesso Contents: Read and write."
    if r.returncode == 0:
        return None
    if problema_accesso(r.stderr):
        return f"GitHub non accetta il token: è sbagliato, scaduto o non vale per {repo_di(cartella)}."
    return f"Non riesco a collegarmi a GitHub:\n{r.stderr.strip()}"


def leggi_token():
    if not sys.stdin.isatty():
        return ""
    try:
        t = getpass.getpass("Token (mentre lo incolli non si vede; Invio da solo per rinunciare): ")
    except (EOFError, KeyboardInterrupt):
        return ""
    return "".join(c for c in t if "!" <= c <= "~")  # via spazi e caratteri invisibili


def chiedi_token(cartella, leggi=leggi_token, scrivi=print):
    """Chiede il token finché non funziona. Falso se si rinuncia."""
    scrivi("\nServe il token di accesso ai dati. Lo crea chi possiede il repository.")
    while True:
        token = leggi()
        if not token:
            return False
        usa_token(cartella, token)
        problema = prova(cartella)
        if not problema:
            scrivi("Token a posto: il computer lo ricorda.")
            return True
        scrivi(problema)


def chiedi(domanda, predefinito=""):
    if not sys.stdin.isatty():
        return predefinito
    try:
        return input(f"{domanda}{f' [{predefinito}]' if predefinito else ''}: ").strip() or predefinito
    except (EOFError, KeyboardInterrupt):
        return ""


def librerie(programma, scrivi=print):
    python = programma / ".venv" / ("Scripts/python.exe" if WINDOWS else "bin/python")
    if not python.exists():
        scrivi("Preparo Python...")
        subprocess.run([sys.executable, "-m", "venv", str(programma / ".venv")], check=True)
    subprocess.run([str(python), "-m", "pip", "install", "-q", "--disable-pip-version-check",
                    "-r", str(programma / "pc" / "requirements.txt")], check=True)


def scarica_dati(dati, repo, scrivi):
    """Collega la cartella al repository e lo scarica. Restituisce che cosa non va, oppure None."""
    dati.mkdir(parents=True, exist_ok=True)
    if not (dati / ".git").exists():
        git(dati, "init", "-q")
        git(dati, "symbolic-ref", "HEAD", "refs/heads/main")
        git(dati, "remote", "add", "origin", f"{SITO}/{repo}.git")
    # I CSV vanno tenuti byte per byte; .sync è roba di questo computer.
    git(dati, "config", "core.autocrlf", "false")
    esclusi = dati / ".git" / "info" / "exclude"
    esclusi.parent.mkdir(exist_ok=True)
    if not esclusi.exists() or ".sync/" not in esclusi.read_text(encoding="utf-8"):
        with open(esclusi, "a", encoding="utf-8") as f:
            f.write("\n.sync/\n.venv/\n")
    # Senza un nome git non registra le modifiche.
    for campo, valore in (("user.name", "Biblioteca PC" if WINDOWS else "Biblioteca Mac"),
                          ("user.email", "biblioteca@localhost")):
        if git(dati, "config", campo).returncode:
            git(dati, "config", campo, valore)
    if git(dati, "rev-parse", "HEAD").returncode == 0:
        return None  # già scaricato
    # Senza token non si prova nemmeno: git userebbe un altro account del computer o ne chiederebbe uno.
    if (not con_token(dati) or prova(dati)) and not chiedi_token(dati, scrivi=scrivi):
        return "Installazione interrotta: rilanciala quando hai il token."
    if git(dati, "rev-parse", "--verify", "origin/main").returncode == 0:
        r = git(dati, "checkout", "-q", "-B", "main", "--track", "origin/main")
        if r.returncode:
            return r.stderr.strip()
    elif git(dati, "branch", "-r").stdout.strip():
        return f"In {repo} manca il ramo main: su GitHub rinomina così quello principale."
    return None


def crea_catalogo(dati, scrivi, conferma):
    """Se nel repository non c'è un catalogo ne propone uno vuoto. Non tocca i file che ci sono già."""
    mancano = [n for n in CATALOGO_VUOTO if not (dati / n).exists()]
    if not mancano:
        return None
    if conferma(f"In {repo_di(dati)} non c'è ancora un catalogo. Lo creo vuoto? (s/n)").lower() not in ("s", "si", "sì"):
        return "Installazione interrotta: il repository non contiene un catalogo."
    for n in mancano:
        (dati / n).write_bytes(CATALOGO_VUOTO[n].encode("utf-8"))
    git(dati, "add", "--", *mancano)
    r = git(dati, "commit", "-qm", "Catalogo nuovo", "--", *mancano)
    if r.returncode == 0:
        r = git(dati, "push", "-q", "-u", "origin", "main")
    if r.returncode:
        # Si torna indietro, così rilanciando si riprova tutto.
        if git(dati, "rev-parse", "--verify", "HEAD~1").returncode:
            git(dati, "update-ref", "-d", "HEAD")
        else:
            git(dati, "reset", "-q", "--soft", "HEAD~1")
        git(dati, "rm", "-q", "--cached", "--", *mancano)
        for n in mancano:
            (dati / n).unlink()
        return f"Non riesco a creare il catalogo:\n{r.stderr.strip()}"
    scrivi("Catalogo creato.")
    return None


def installa(cartella, repo, scrivi=print, conferma=chiedi):
    dati, programma = cartella / "dati", cartella / "programma"
    problema = scarica_dati(dati, repo, scrivi) or crea_catalogo(dati, scrivi, conferma)
    if problema:
        return problema
    if not programma.exists():
        scrivi("Scarico il programma...")
        r = git(cartella, "clone", "-q", "--depth", "1", "--filter=blob:none", "--sparse", PROGRAMMA, str(programma))
        if r.returncode:
            return f"Non riesco a scaricare il programma:\n{r.stderr.strip()}"
        git(programma, "sparse-checkout", "set", "pc")
    librerie(programma, scrivi)
    avvio = "Sincronizza biblioteca" + (".cmd" if WINDOWS else ".command")
    shutil.copyfile(programma / "pc" / avvio, cartella / avvio)
    if not WINDOWS:
        (cartella / avvio).chmod(0o755)
    scrivi(f"Fatto. Apri con un doppio clic: {cartella / avvio}")
    return None


def scegli_cartella(repo, casa):
    """~/Biblioteca, oppure una accanto col nome del repository se la prima è di un'altra biblioteca."""
    prima = casa / "Biblioteca"
    if not (prima / "dati").exists() or repo_di(prima / "dati").lower() == repo.lower():
        return prima
    return casa / f"Biblioteca {repo.replace('/', ' ')}"


def main():
    if sys.version_info < (3, 9):
        return "Serve Python 3.9 o successivo."
    if not shutil.which("git"):
        return "Manca git: installalo e riprova."
    scritto = sys.argv[1] if len(sys.argv) > 1 else chiedi(f"URL del repository, es. {ESEMPIO}")
    repo = normalizza_repo(scritto)
    if not repo:
        return f"Serve l'URL del repository dei dati, es. {ESEMPIO}"
    if len(sys.argv) > 2:
        cartella = Path(sys.argv[2]).expanduser().resolve()
    else:
        scelta = chiedi("Cartella in cui installare gli script e in cui sarà collocato l'Excel", str(scegli_cartella(repo, Path.home())))
        if not scelta:
            return "Installazione interrotta."
        cartella = Path(scelta).expanduser().resolve()
    if (cartella / "dati" / ".git").exists() and repo_di(cartella / "dati").lower() != repo.lower():
        return f"In {cartella} c'è già un'altra biblioteca ({repo_di(cartella / 'dati')}): scegli un'altra cartella."
    try:
        return installa(cartella, repo)
    except subprocess.CalledProcessError as e:
        return f"Preparazione di Python non riuscita (codice {e.returncode}): controlla la rete e rilancia."


if __name__ == "__main__":
    errore = main()
    if errore:
        print(f"\nATTENZIONE: {errore}")
    if WINDOWS:
        chiedi("Premi Invio per chiudere")
    sys.exit(1 if errore else 0)
