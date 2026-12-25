# Biblioteca

App Android per il catalogo di casa: ricerca, scansione degli ISBN (uno alla volta o da una foto di più libri), uso senza rete.
I dati stanno in un repository privato separato; qui c'è solo il codice.

## Installazione

Serve un telefono con Android 9 o successivo.

1. Dal telefono apri l'[ultima versione](https://github.com/Newaysfactory/biblioteca-app/releases/latest) e, sotto *Assets*, scarica il file `biblioteca-vX.Y.Z.apk`.
2. Apri il file scaricato. La prima volta Android chiede di autorizzare le installazioni dal browser (o dal gestore file): consenti, torna indietro e tocca *Installa*.
3. Apri **Biblioteca**, incolla la chiave di accesso di quel telefono (vedi sotto) e tocca *Salva*.
4. Alla prima scansione consenti l'uso della fotocamera.

### Chiave di accesso

Ogni telefono ha la sua, così se ne perdi uno revochi solo quella. Si crea con l'account GitHub proprietario dei dati:

1. Apri [Fine-grained personal access tokens](https://github.com/settings/personal-access-tokens/new) e dai un nome che ricordi il telefono.
2. Scegli la scadenza. Quando la chiave scade se ne crea un'altra e si incolla nell'app.
3. *Repository access*: *Only select repositories*, poi solo `biblioteca-dati`.
4. *Permissions*: aggiungi *Contents* con accesso *Read and write*.
5. Genera la chiave e copiala subito: GitHub non la mostra più.

La chiave dà accesso ai dati: non condividerla e non scriverla in questo repository. Per revocarla, eliminala dalla [lista delle chiavi](https://github.com/settings/personal-access-tokens).

### Aggiornamenti

All'apertura l'app avvisa se c'è una nuova versione: tocca *Aggiorna* e conferma l'installazione. La prima volta Android chiede di autorizzare le installazioni da Biblioteca. Dati e chiave restano al loro posto: non serve disinstallare.

## Sviluppo

- `core`: regole sui dati, cataloghi SBN e Open Library, sincronizzazione. Test: `./gradlew -PsoloCore :core:test` (non serve l'Android SDK).
- `app`: interfaccia e fotocamera.

Nuova versione: `git tag v1.2.3 && git push origin v1.2.3`. GitHub Actions controlla che le prove su `main` di quel commit siano passate, poi compila, firma e pubblica l'APK; l'app propone l'aggiornamento all'apertura.

Se cambia il formato dei CSV, rigenerare `core/src/test/resources/da_python.csv` con lo strumento Python e aggiornare entrambe le parti.
