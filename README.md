# Biblioteca

App Android per il catalogo di casa: ricerca, scansione degli ISBN (uno alla volta o da una foto di più libri), uso senza rete.
I dati stanno in un repository privato separato; qui c'è solo il codice.

- `core`: regole sui dati, cataloghi SBN e Open Library, sincronizzazione. Test: `./gradlew -PsoloCore :core:test` (non serve l'Android SDK).
- `app`: interfaccia e fotocamera.

Nuova versione: `git tag v1.2.3 && git push origin v1.2.3`. GitHub Actions compila, firma e pubblica l'APK; l'app propone l'aggiornamento all'apertura.

Se cambia il formato dei CSV, rigenerare `core/src/test/resources/da_python.csv` con lo strumento Python e aggiornare entrambe le parti.
