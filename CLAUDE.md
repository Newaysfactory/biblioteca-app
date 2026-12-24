# biblioteca-app

App Android (Kotlin, Compose) per il catalogo di casa. Moduli, installazione e pubblicazione: `README.md`.

## Regole

- Repository **pubblico**: mai dati del catalogo, chiavi, file di firma o indirizzi email, nemmeno nei test o nei commit.
- La logica senza Android va in `core/`, con i suoi test; `app/` contiene solo interfaccia, fotocamera e servizi Android.
- I CSV devono essere identici byte per byte a quelli scritti da Python in `biblioteca-dati`. Se cambia il formato, aggiornare entrambe le parti e rigenerare `core/src/test/resources/da_python.csv`.
- Le modifiche fatte senza rete restano in coda e si riapplicano: devono poter essere ripetute senza creare doppioni.
- La scansione singola è la funzione principale; la foto di più libri è un'aggiunta e non deve peggiorarla.
- Testi dell'app e commit in italiano, brevi.

## Test

    ./gradlew -PsoloCore :core:test

Non serve l'Android SDK. Compilazione, lint e prove su emulatore girano su GitHub Actions a ogni push su `main`; le schermate sono nell'allegato `schermate`.

Pubblicare una versione solo con `main` verde e su richiesta: i telefoni la propongono subito.

## Scelte già fatte

- App nativa e non web: il catalogo SBN non è interrogabile da una pagina web (CORS).
- Dati dei libri da SBN, poi Open Library. Google Books escluso (quota senza chiave).
