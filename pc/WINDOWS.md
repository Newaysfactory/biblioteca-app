# Excel su Windows

Non serve un account GitHub: bastano il nome del repository dei dati e un token, da chiedere a chi lo possiede.

## Installazione

1. Installa Python e git, un comando alla volta, poi chiudi e riapri il terminale:

       winget install -e --id Python.Python.3.13
       winget install -e --id Git.Git

2. Scarica [installa.py](https://raw.githubusercontent.com/Newaysfactory/biblioteca-app/main/pc/installa.py) (tasto destro, *Salva con nome*) e aprilo con un doppio clic.
3. Scrivi il repository (`proprietario/nome`), conferma la cartella e incolla il token (tasto destro; non si vede).

## Uso

Doppio clic su `Sincronizza biblioteca.cmd`: prende i dati da GitHub, manda le modifiche fatte in `Biblioteca.xlsx`, lo aggiorna e lo apre.
Dopo aver modificato il file: salva, chiudi, doppio clic di nuovo. Il programma si aggiorna da solo a ogni sincronizzazione.

Più biblioteche, biblioteca nuova e token: [istruzioni comuni](README.md).
