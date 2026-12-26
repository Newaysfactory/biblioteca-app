# Excel su Mac, con LibreOffice

Non serve un account GitHub: bastano l'URL del repository dei dati e un token, da chiedere a chi lo possiede.

## Installazione

1. Nel Terminale: `xcode-select --install` (installa git e Python). Installa anche [LibreOffice](https://it.libreoffice.org).
2. Sempre nel Terminale, un comando alla volta:

       curl -o ~/Downloads/installa.py https://raw.githubusercontent.com/Newaysfactory/biblioteca-app/main/pc/installa.py
       python3 ~/Downloads/installa.py

3. Rispondi alle tre domande:
   - **URL del repository**: l'indirizzo GitHub dei dati, es. `https://github.com/Newaysfactory/biblioteca-dati`;
   - **Cartella**: dove installare gli script e dove sarà collocato l'Excel. Premi Invio per quella proposta fra parentesi quadre, oppure scrivine un'altra;
   - **Token**: incollalo con Cmd+V e premi Invio. Mentre lo incolli non si vede.

Salvando, LibreOffice chiede il formato: tieni quello di Excel (*Mantieni il formato Excel*).

## Uso

Doppio clic su `Sincronizza biblioteca.command`: prende i dati da GitHub, manda le modifiche fatte in `Biblioteca.xlsx`, lo aggiorna e lo apre.
La finestra dice che cosa sta facendo ed elenca le variazioni, sia arrivate da GitHub sia fatte in Excel: `+` aggiunto, `*` modificato, `-` eliminato. Resta aperta finché non premi Invio.
Dopo aver modificato il file: salva, chiudi, doppio clic di nuovo. Il programma si aggiorna da solo a ogni sincronizzazione.

Più biblioteche, biblioteca nuova e token: [istruzioni comuni](README.md).
