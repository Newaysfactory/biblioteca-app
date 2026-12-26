# Excel su Windows

Non serve un account GitHub: bastano l'URL del repository dei dati e un token, da chiedere a chi lo possiede.

## Installazione

1. Installa Python e git, un comando alla volta, poi chiudi e riapri il terminale:

       winget install -e --id Python.Python.3.13
       winget install -e --id Git.Git

2. Scarica [installa.py](https://raw.githubusercontent.com/Newaysfactory/biblioteca-app/main/pc/installa.py) (tasto destro, *Salva con nome*) e aprilo con un doppio clic.
3. Rispondi alle tre domande:
   - **URL del repository**: l'indirizzo GitHub dei dati, es. `https://github.com/Newaysfactory/biblioteca-dati`;
   - **Cartella**: dove installare gli script e dove sarà collocato l'Excel. Premi Invio per quella proposta fra parentesi quadre, oppure scrivine un'altra;
   - **Token**: incollalo con il tasto destro e premi Invio. Mentre lo incolli non si vede.

## Uso

Doppio clic su `Sincronizza biblioteca.cmd`: prende i dati da GitHub, manda le modifiche fatte in `Biblioteca.xlsx`, lo aggiorna e lo apre.
La finestra dice che cosa sta facendo ed elenca le variazioni, sia arrivate da GitHub sia fatte in Excel: `+` aggiunto, `*` modificato, `-` eliminato. Resta aperta finché non premi Invio.
Dopo aver modificato il file: salva, chiudi, doppio clic di nuovo. Il programma si aggiorna da solo a ogni sincronizzazione.

Più biblioteche, biblioteca nuova e token: [istruzioni comuni](README.md).
