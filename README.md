# Biblioteca

App Android per il catalogo di casa: ricerca, scansione degli ISBN, uso senza rete.
I dati di ogni biblioteca stanno in un repository privato a parte; qui c'è solo il codice.

- [App Android](#app-android)
- [Excel sul computer](#excel-sul-computer): [Windows](#windows), [Mac](#mac) e [Mac vecchio, senza Xcode](#mac-vecchio-senza-xcode)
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

I libri scansionati finiscono in una lista da controllare e salvare tutti insieme. Con *Indietro* dalla lista si torna all'elenco e la lista si svuota; per riaverla, *Impostazioni* → *Annulla ultima modifica*, che vale anche per salvataggi, spostamenti, modifiche ed eliminazioni. Chiudendo invece la fotocamera, la lista resta e si riprende con *Continua*.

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

### Mac vecchio, senza Xcode

Per i Mac su cui `xcode-select --install` o Xcode non funzionano, per esempio un MacBook Pro del 2009 con macOS Catalina 10.15. Xcode non serve: Python e git si installano a parte. Se compare una finestra che propone gli strumenti per sviluppatori, chiudila con *Annulla*.

1. **LibreOffice**: se c'è già, passa al punto 2. Altrimenti installa la [25.8](https://download.documentfoundation.org/libreoffice/stable/25.8.7/mac/x86_64/), l'ultima per Catalina: le successive chiedono macOS 11.
2. **Python**: scarica [python-3.13.11-macos11.pkg](https://www.python.org/ftp/python/3.13.11/python-3.13.11-macos11.pkg), aprilo con un doppio clic e segui l'installazione. Nonostante il nome, va bene da macOS 10.13 in su.
3. **git**: scarica [git-2.33.0-intel-universal-mavericks.dmg](https://sourceforge.net/projects/git-osx-installer/files/git-2.33.0-intel-universal-mavericks.dmg/download) e aprilo. Nella finestra che compare fai **clic destro** (o Ctrl+clic) sul file `.pkg`, scegli *Apri* e poi ancora *Apri*: con il doppio clic macOS lo blocca, perché lo sviluppatore non è registrato presso Apple. Se lo blocca comunque: *Preferenze di Sistema* → *Sicurezza e Privacy* → *Generali* → *Apri comunque*. È una versione del 2021, l'ultima pronta da installare: usala solo per questo programma.
4. Chiudi il Terminale (Cmd+Q), riaprilo (*Applicazioni* → *Utility* → *Terminale*) e controlla:

       which python3 git
       python3 --version
       git --version

   Le risposte **devono** essere queste:

       /usr/local/bin/python3
       /usr/local/bin/git
       Python 3.13.11
       git version 2.33.0

   Se anche uno solo dei due percorsi è diverso, scrivi questo comando, chiudi e riapri il Terminale e ricontrolla:

       echo 'export PATH="/usr/local/bin:$PATH"' | tee -a ~/.zprofile ~/.bash_profile

5. Scarica e avvia l'installazione, un comando alla volta:

       curl -o ~/Downloads/installa.py https://raw.githubusercontent.com/Newaysfactory/biblioteca-app/main/pc/installa.py
       python3 ~/Downloads/installa.py

6. Rispondi alle tre domande:
   - **URL del repository**: l'indirizzo GitHub dei dati, es. `https://github.com/Newaysfactory/biblioteca-dati`;
   - **Cartella**: premi Invio per quella proposta, `Biblioteca` nella tua cartella Inizio;
   - **Token**: incollalo con Cmd+V e premi Invio. Mentre lo incolli non si vede.

   Può volerci qualche minuto. Alla fine compare *Fatto*, con il percorso del file da aprire.
7. Nel Finder apri la cartella `Biblioteca` (*Vai* → *Inizio*) e fai doppio clic su `Sincronizza biblioteca.command`. La prima volta crea `Biblioteca.xlsx`; premi Invio e si apre in LibreOffice.

Salvando, LibreOffice chiede il formato: tieni quello di Excel (*Mantieni il formato Excel*).

Se qualcosa non va:

- **`xcrun: error` o `invalid active developer path`**: il Terminale usa ancora i comandi di Apple, ripeti il punto 4.
- **Installazione interrotta a metà**: rilancia il punto 5, si riprende senza danni.
- **Il doppio clic su `Sincronizza biblioteca.command` non parte**: nel Terminale scrivi `bash ~/Biblioteca/"Sincronizza biblioteca.command"`.

### Uso

Doppio clic su `Sincronizza biblioteca` (`.cmd` su Windows, `.command` su Mac): prende i dati da GitHub, manda le modifiche fatte in `Biblioteca.xlsx`, lo aggiorna e lo apre.
La finestra dice che cosa sta facendo ed elenca le variazioni, sia arrivate da GitHub sia fatte in Excel: `+` aggiunto, `*` modificato, `-` eliminato. Resta aperta finché non premi Invio, poi si chiude e si apre il file.

Dopo aver modificato il file: salva, chiudi, doppio clic di nuovo. Il programma si aggiorna da solo a ogni sincronizzazione.

Più biblioteche, token, copie precedenti e formato dei dati: [pc/README.md](pc/README.md).

## Sviluppo

- `core`: regole sui dati, cataloghi SBN e Open Library, sincronizzazione. Test: `./gradlew -PsoloCore :core:test` (non serve l'Android SDK).
- `app`: interfaccia e fotocamera.
- `pc`: sincronizzazione con l'Excel, in Python.

Nuova versione: `git tag v1.2.3 && git push origin v1.2.3`. GitHub Actions controlla che le prove su `main` di quel commit siano passate, poi compila, firma e pubblica l'APK; l'app propone l'aggiornamento all'apertura.

Se cambia il formato dei CSV, rigenerare `core/src/test/resources/da_python.csv` con lo strumento Python e aggiornare entrambe le parti.
