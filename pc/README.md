# Excel su PC e Mac

Doppio clic su `Sincronizza biblioteca`: prende i dati da GitHub, manda le modifiche fatte in `Biblioteca.xlsx`, lo aggiorna e lo apre.
Dopo aver modificato l'Excel: salva, chiudi, doppio clic di nuovo. Le copie precedenti sono in `dati/.sync/copie`.

## Installazione

Non serve un account GitHub: bastano il nome del repository dei dati e un token, da chiedere a chi lo possiede.

### Windows

1. Installa Python e git, un comando alla volta, poi chiudi e riapri il terminale:

       winget install -e --id Python.Python.3.13
       winget install -e --id Git.Git

2. Scarica [installa.py](https://raw.githubusercontent.com/Newaysfactory/biblioteca-app/main/pc/installa.py) (tasto destro, *Salva con nome*) e aprilo con un doppio clic.
3. Scrivi il repository (`proprietario/nome`), conferma la cartella e incolla il token (tasto destro; non si vede).

### Mac, con LibreOffice

1. Nel Terminale: `xcode-select --install` (installa git e Python). Installa anche [LibreOffice](https://it.libreoffice.org).
2. Sempre nel Terminale, un comando alla volta:

       curl -o ~/Downloads/installa.py https://raw.githubusercontent.com/Newaysfactory/biblioteca-app/main/pc/installa.py
       python3 ~/Downloads/installa.py

3. Scrivi il repository, conferma la cartella e incolla il token (non si vede).

Salvando, LibreOffice chiede il formato: tieni quello di Excel (*Mantieni il formato Excel*).

### Più biblioteche

Rilancia `installa.py` con l'altro repository: ogni biblioteca ha la sua cartella, con il suo Excel e il suo token.

## Una biblioteca nuova

1. Su GitHub crea un [repository](https://github.com/new) **privato**, anche vuoto.
2. Crea un [token](https://github.com/settings/personal-access-tokens/new) per ogni telefono e computer, così si revocano da soli: *Only select repositories* con solo quel repository, e *Contents: Read and write*.
3. Aggiungila nell'app o con `installa.py`: se il repository non contiene un catalogo, chiedono se crearlo vuoto.
4. Le posizioni si creano nell'app oppure nel foglio *Legenda* dell'Excel.

Il computer conserva il token nella Gestione credenziali di Windows o nel Portachiavi del Mac, separato da altri account GitHub. Quando scade, la sincronizzazione ne chiede uno nuovo. Chi ha il token può leggere e modificare il catalogo; si revoca dalla [lista](https://github.com/settings/personal-access-tokens).

## Dati

- `libri.csv`: il catalogo. `posizioni.csv`: la legenda (luogo + fila + ripiano, es. `M/3`).
- CSV in UTF-8 senza BOM, virgola, fine riga LF, virgolette solo dove servono. App e PC devono scriverli identici.
- `id` non cambia mai. `isbn` è sempre ISBN-13 senza trattini. Date in formato AAAA-MM-GG.

## Test

    pip install pytest -r pc/requirements.txt
    python -m pytest pc
