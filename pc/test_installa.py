"""Accesso con token, contro un finto GitHub che usa il vero protocollo di git."""
import base64
import os
import shutil
import subprocess
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import pytest

import installa
from modello import CAMPI_LIBRO, Errore, leggi_csv
from sincronizza import Sincronizzatore
from test_sincronizza import Banco, git, per_id

BACKEND = [p for p in Path(subprocess.run(["git", "--exec-path"], capture_output=True, text=True).stdout.strip())
           .glob("git-http-backend*")]
pytestmark = pytest.mark.skipif(not BACKEND, reason="git senza server HTTP")


class FintoGitHub(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def rispondi(self):
        percorso, _, domanda = self.path.partition("?")
        ricevuto = base64.b64decode(self.headers.get("Authorization", "Basic ").split(" ", 1)[1]).decode()
        permesso = self.server.token.get(ricevuto.partition(":")[2])
        if not permesso:
            self.send_response(401)
            self.send_header("WWW-Authenticate", 'Basic realm="GitHub"')
            self.send_header("Content-Length", "0")
            return self.end_headers()
        if "receive-pack" in self.path and permesso != "scrive":
            self.send_response(403)
            self.send_header("Content-Length", "0")
            return self.end_headers()
        if self.headers.get("Transfer-Encoding") == "chunked":
            corpo = b""
            while n := int(self.rfile.readline(), 16):
                corpo += self.rfile.read(n)
                self.rfile.readline()
            self.rfile.readline()
        else:
            corpo = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        r = subprocess.run([str(BACKEND[0])], input=corpo, capture_output=True, env={
            **os.environ, "GIT_PROJECT_ROOT": self.server.radice, "GIT_HTTP_EXPORT_ALL": "1", "REMOTE_USER": "x",
            "PATH_INFO": percorso, "QUERY_STRING": domanda, "REQUEST_METHOD": self.command,
            "CONTENT_TYPE": self.headers.get("Content-Type", ""), "CONTENT_LENGTH": str(len(corpo)),
            "HTTP_CONTENT_ENCODING": self.headers.get("Content-Encoding", "")}).stdout
        testa, _, corpo = r.partition(b"\r\n\r\n")
        voci = [v.split(": ", 1) for v in testa.decode().split("\r\n")]
        self.send_response(int(dict(voci).get("Status", "200").split()[0]))
        for nome, valore in voci:
            if nome != "Status":
                self.send_header(nome, valore)
        self.send_header("Content-Length", str(len(corpo)))
        self.end_headers()
        self.wfile.write(corpo)

    do_GET = do_POST = rispondi


@pytest.fixture
def g(tmp_path, monkeypatch):
    b = Banco(tmp_path)
    server = ThreadingHTTPServer(("127.0.0.1", 0), FintoGitHub)
    server.radice, server.token = str(tmp_path.parent), {"buono": "scrive", "lettura": "legge"}
    threading.Thread(target=server.serve_forever, daemon=True).start()
    monkeypatch.setattr(installa, "SITO", f"http://127.0.0.1:{server.server_port}")
    b.repo = f"{tmp_path.name}/remoto"
    # Mai le credenziali vere del computer.
    monkeypatch.setattr(installa, "AIUTO", f"store --file='{(tmp_path / 'credenziali').as_posix()}'")
    b.server, b.dati_token = server, []
    b.s.leggi_token = lambda: b.dati_token.pop(0) if b.dati_token else ""
    git(b.pc, "remote", "set-url", "origin", f"{installa.SITO}/{b.repo}.git")
    installa.usa_token(b.pc, "buono")
    yield b
    server.shutdown()


def test_prova(g):
    assert installa.prova(g.pc) is None
    installa.usa_token(g.pc, "lettura")
    assert "non scrivere" in installa.prova(g.pc)
    installa.usa_token(g.pc, "sbagliato")
    assert "non accetta" in installa.prova(g.pc)
    g.server.shutdown()
    g.server.server_close()
    assert "Non riesco a collegarmi" in installa.prova(g.pc)


def test_token_scaduto(g):
    g.modifica(("L0001", "Autore", "Da Excel"))
    g.server.token = {"nuovo": "scrive", "lettura": "legge"}
    prima = g.commit()
    with pytest.raises(Errore, match="scaduto"):  # si rinuncia
        g.s.esegui()
    assert g.commit() == prima
    g.dati_token = ["sbagliato", "lettura", "nuovo"]
    g.s.esegui()
    assert g.dati_token == [] and per_id(g.remoto())["L0001"]["autore"] == "Da Excel"
    g.modifica(("L0001", "Autore", "Ancora"))
    g.s.esegui()  # il token è ricordato
    assert per_id(g.remoto())["L0001"]["autore"] == "Ancora"


def test_token_diventato_di_sola_lettura(g):
    g.modifica(("L0001", "Autore", "Da Excel"))
    g.server.token = {"buono": "legge", "nuovo": "scrive"}
    prima = g.commit()
    with pytest.raises(Errore, match="non scriverli"):
        g.s.esegui()
    assert g.commit() == prima and git(g.pc, "status", "--porcelain", "libri.csv") == ""
    g.dati_token = ["nuovo"]
    g.s.esegui()
    assert per_id(g.remoto())["L0001"]["autore"] == "Da Excel"


def test_token_non_scritto_nel_repository(g):
    assert "buono" not in (g.pc / ".git" / "config").read_text()


@pytest.fixture
def nuovo(g, tmp_path, monkeypatch):
    """Installa in una cartella nuova prendendo il programma da questa copia di lavoro."""
    copia = tmp_path / "programma pubblico"
    subprocess.run(["git", "init", "-q", "-b", "main", str(copia)], check=True)
    shutil.copytree(Path(__file__).parent, copia / "pc", ignore=shutil.ignore_patterns("__pycache__", ".*"))
    for k, v in (("user.name", "Prova"), ("user.email", "prova@example.com")):
        git(copia, "config", k, v)
    git(copia, "add", ".")
    git(copia, "commit", "-qm", "programma")
    monkeypatch.setattr(installa, "PROGRAMMA", copia.as_uri())
    g.token, g.copia, g.pc_nuovo = [], copia, tmp_path / "nuovo pc"
    monkeypatch.setattr(installa.chiedi_token, "__defaults__", (lambda: g.token.pop(0) if g.token else "", print))
    return g


def test_installazione_da_zero(nuovo):
    pc = nuovo.pc_nuovo
    assert "interrotta" in installa.installa(pc, nuovo.repo)
    nuovo.token.append("buono")
    assert installa.installa(pc, nuovo.repo) is None  # riprende da dov'era
    assert (pc / "dati" / "libri.csv").read_bytes() == (nuovo.tel / "libri.csv").read_bytes()
    assert installa.installa(pc, nuovo.repo) is None  # rilanciata: non chiede nulla

    # Il file da aprire con un doppio clic funziona, e prende da solo una versione più recente.
    avvio = next(pc.glob("Sincronizza biblioteca.*"))
    def sincronizza():
        r = subprocess.run([str(avvio), "--non-aprire"], capture_output=True, text=True, encoding="utf-8",
                           stdin=subprocess.DEVNULL, timeout=60)
        assert r.returncode == 0, r.stdout + r.stderr
        return r.stdout
    git(pc / "dati", "remote", "set-url", "origin", str(nuovo.tmp / "remoto.git"))  # senza token nel processo a parte
    assert "Libri in catalogo: 3" in sincronizza()
    f = nuovo.copia / "pc" / "sincronizza.py"
    f.write_text(f.read_text(encoding="utf-8").replace("Libri in catalogo:", "Libri in tutto:"), encoding="utf-8")
    git(nuovo.copia, "commit", "-qam", "nuova versione")
    assert "Libri in tutto: 3" in sincronizza()
    assert (pc / "Biblioteca.xlsx").exists()
    assert git(pc / "dati", "status", "--porcelain") == ""


@pytest.mark.parametrize("con_altro", [False, True])
def test_catalogo_nuovo(nuovo, con_altro):
    """Repository appena creato: vuoto, oppure con il solo README che mette GitHub."""
    subprocess.run(["git", "init", "-q", "--bare", "-b", "main", str(nuovo.tmp / "nonni.git")], check=True)
    if con_altro:
        git(nuovo.tel, "checkout", "-q", "--orphan", "nonni")
        git(nuovo.tel, "rm", "-rqf", ".")
        (nuovo.tel / "README.md").write_text("Libri dei nonni")
        git(nuovo.tel, "add", ".")
        git(nuovo.tel, "commit", "-qm", "README")
        git(nuovo.tel, "push", "-q", str(nuovo.tmp / "nonni.git"), "HEAD:main")
    pc, repo = nuovo.pc_nuovo, f"{nuovo.tmp.name}/nonni"
    nuovo.server.token = {"legge": "legge", "buono": "scrive"}
    nuovo.token = ["legge", "buono"]
    assert "non contiene" in installa.installa(pc, repo, conferma=lambda d: "n")
    assert nuovo.token == []
    assert installa.installa(pc, repo, conferma=lambda d: "s") is None
    file = git(nuovo.tmp / "nonni.git", "ls-tree", "--name-only", "main").split()
    assert file == (["README.md"] if con_altro else []) + ["libri.csv", "posizioni.csv"]

    s = Sincronizzatore(pc / "dati", scrivi=lambda t: None)
    s.esegui()
    nuovo.x = s.excel
    nuovo.modifica((None, "Titolo", "Ricette della nonna"))
    s.esegui()
    assert "Ricette della nonna" in git(nuovo.tmp / "nonni.git", "show", "main:libri.csv")
    assert git(pc / "dati", "status", "--porcelain") == ""


def test_repository(tmp_path):
    for t in ("rossi/libri", " https://github.com/rossi/libri.git", "github.com/rossi/libri/"):
        assert installa.normalizza_repo(t) == "rossi/libri"
    for t in ("", "libri", "rossi/..", "a/b/c", "https://esempio.it/rossi/libri", "rossi/li bri"):
        assert installa.normalizza_repo(t) is None
    assert installa.scegli_cartella("rossi/libri", tmp_path) == tmp_path / "Biblioteca"
    dati = tmp_path / "Biblioteca" / "dati"
    dati.mkdir(parents=True)
    git(dati, "init", "-q")
    git(dati, "remote", "add", "origin", "https://github.com/Rossi/libri.git")
    assert installa.scegli_cartella("rossi/libri", tmp_path) == tmp_path / "Biblioteca"
    assert installa.scegli_cartella("nonni/libri", tmp_path) == tmp_path / "Biblioteca nonni libri"
    assert leggi_csv(installa.CATALOGO_VUOTO["libri.csv"], CAMPI_LIBRO) == []
    kotlin = Path(__file__).parent.parent / "core/src/main/kotlin/arca/core/Raccolte.kt"
    if kotlin.exists():  # stessa legenda iniziale nell'app
        testo = kotlin.read_text(encoding="utf-8")
        for riga in installa.CATALOGO_VUOTO["posizioni.csv"].splitlines():
            assert riga + "\\n" in testo
