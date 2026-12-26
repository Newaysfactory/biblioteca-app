# Biblioteca

App Android per il catalogo di casa: ricerca, scansione degli ISBN, uso senza rete.
I dati di ogni biblioteca stanno in un repository privato a parte; qui c'è solo il codice.

- [App Android](#app-android)
- [Excel sul computer](#excel-sul-computer): [Windows](#windows) e [Mac](#mac)
- [Creare una biblioteca nuova](pc/README.md#una-biblioteca-nuova)

## App Android

Serve un telefono con Android 9 o successivo.

1. Dal telefono apri l'[ultima versione](https://github.com/Newaysfactory/biblioteca-app/releases/latest) e, sotto *Assets*, scarica il file `biblioteca-vX.Y.Z.apk`.
2. Apri il file scaricato. La prima volta Android chiede di autorizzare le installazioni dal browser (o dal gestore file): consenti, torna indietro e tocca *Installa*.
3. Apri **Biblioteca**, scrivi un nome, il repository dei dati (`proprietario/nome`) e la chiave di accesso di quel telefono (vedi sotto), poi tocca *Salva*.
4. Alla prima scansione consenti l'uso della fotocamera.

### Più biblioteche

In *Impostazioni* tocca *Aggiungi biblioteca*. Con più di una, il menu in cima all'elenco passa dall'una all'altra: ricerca, lista da salvare e chiave restano separate.

### Scansione

I libri scansionati finiscono in una lista da controllare e salvare tutti insieme. Con *Indietro* dalla lista si torna all'elenco e la lista si svuota; *Annulla* la rimette. Chiudendo invece la fotocamera, la lista resta e si riprende con *Continua*.

### Chiave di accesso

Ogni telefono ha la sua, così se ne perdi uno revochi solo quella. Si crea con l'account GitHub proprietario dei dati:

1. Apri [Fine-grained personal access tokens](https://github.com/settings/personal-access-tokens/new) e dai un nome che ricordi il telefono.
2. Scegli la scadenza. L'app avvisa due settimane prima: se ne crea un'altra e si incolla al posto della vecchia.
3. *Repository access*: *Only select repositories*, poi solo quello dei dati.
4. *Permissions*: aggiungi *Contents* con accesso *Read and write*.
5. Genera la chiave e copiala subito: GitHub non la mostra più.

La chiave dà accesso ai dati: non condividerla e non scriverla in questo repository. Per revocarla, eliminala dalla [lista delle chiavi](https://github.com/settings/personal-access-tokens).

### Aggiornamenti

All'apertura l'app avvisa se c'è una nuova versione: tocca *Aggiorna* e conferma l'installazione. La prima volta Android chiede di autorizzare le installazioni da Biblioteca. Dati e chiave restano al loro posto: non serve disinstallare.

## Excel sul computer

Il catalogo si consulta e si modifica in `Biblioteca.xlsx`, che si sincronizza con GitHub.
Non serve un account GitHub: bastano l'URL del repository dei dati e un token, da chiedere a chi lo possiede.

### Windows

1. Installa Python e git, un comando alla volta, poi chiudi e riapri il terminale:

       winget install -e --id Python.Python.3.13
       winget install -e --id Git.Git

2. Scarica [installa.py](https://raw.githubusercontent.com/Newaysfactory/biblioteca-app/main/pc/installa.py) (tasto destro, *Salva con nome*) e aprilo con un doppio clic.
3. Rispondi alle tre domande:
   - **URL del repository**: l'indirizzo GitHub dei dati, es. `https://github.com/Newaysfactory/biblioteca-dati`;
   - **Cartella**: dove installare gli script e dove sarà collocato l'Excel. Premi Invio per quella proposta fra parentesi quadre, oppure scrivine un'altra;
   - **Token**: incollalo con il tasto destro e premi Invio. Mentre lo incolli non si vede.

### Mac

Si usa LibreOffice.

1. Nel Terminale: `xcode-select --install` (installa git e Python). Installa anche [LibreOffice](https://it.libreoffice.org).
2. Sempre nel Terminale, un comando alla volta:

       curl -o ~/Downloads/installa.py https://raw.githubusercontent.com/Newaysfactory/biblioteca-app/main/pc/installa.py
       python3 ~/Downloads/installa.py

3. Rispondi alle tre domande:
   - **URL del repository**: l'indirizzo GitHub dei dati, es. `https://github.com/Newaysfactory/biblioteca-dati`;
   - **Cartella**: dove installare gli script e dove sarà collocato l'Excel. Premi Invio per quella proposta fra parentesi quadre, oppure scrivine un'altra;
   - **Token**: incollalo con Cmd+V e premi Invio. Mentre lo incolli non si vede.

Salvando, LibreOffice chiede il formato: tieni quello di Excel (*Mantieni il formato Excel*).

### Uso

Doppio clic su `Sincronizza biblioteca` (`.cmd` su Windows, `.command` su Mac): prende i dati da GitHub, manda le modifiche fatte in `Biblioteca.xlsx`, lo aggiorna e lo apre.
La finestra dice che cosa sta facendo ed elenca le variazioni, sia arrivate da GitHub sia fatte in Excel: `+` aggiunto, `*` modificato, `-` eliminato. Resta aperta finché non premi Invio.

Dopo aver modificato il file: salva, chiudi, doppio clic di nuovo. Il programma si aggiorna da solo a ogni sincronizzazione.

Più biblioteche, token, copie precedenti e formato dei dati: [pc/README.md](pc/README.md).

## Sviluppo

- `core`: regole sui dati, cataloghi SBN e Open Library, sincronizzazione. Test: `./gradlew -PsoloCore :core:test` (non serve l'Android SDK).
- `app`: interfaccia e fotocamera.
- `pc`: sincronizzazione con l'Excel, in Python.

Nuova versione: `git tag v1.2.3 && git push origin v1.2.3`. GitHub Actions controlla che le prove su `main` di quel commit siano passate, poi compila, firma e pubblica l'APK; l'app propone l'aggiornamento all'apertura.

Se cambia il formato dei CSV, rigenerare `core/src/test/resources/da_python.csv` con lo strumento Python e aggiornare entrambe le parti.
