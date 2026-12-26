# biblioteca-app

App Android (Kotlin, Compose) per il catalogo di casa. Moduli, installazione e pubblicazione: `README.md`.

## Regole

- Repository **pubblico**: mai dati del catalogo, chiavi, file di firma o indirizzi email, nemmeno nei test o nei commit.
- La logica senza Android va in `core/`, con i suoi test; `app/` contiene solo interfaccia, fotocamera e servizi Android.
- I CSV devono essere identici byte per byte a quelli scritti da `pc/modello.py`. Se cambia il formato, aggiornare entrambe le parti e rigenerare `core/src/test/resources/da_python.csv`.
- Le modifiche fatte senza rete restano in coda e si riapplicano: devono poter essere ripetute senza creare doppioni.
- Nessun repository di dati fisso: ogni biblioteca ha il suo. L'unico nome nel codice serve a convertire i telefoni fermi alla 1.6.1 o prima.
- `pc/` arriva ai computer a ogni push su `main`, senza versioni: ogni sincronizzazione prende l'ultima.
- `pc/installa.py` deve funzionare anche da solo, prima di scaricare il resto: solo libreria standard e Python 3.9. Il token sta fra le credenziali del computer, mai in un file.
- Nell'Excel si filtra ma non si ordina, perché le celle `id` e date sono bloccate. Si elimina un libro con `x` nella colonna `Elimina`.
- Testi dell'app e commit in italiano, brevi.

## Test

    ./gradlew -PsoloCore :core:test
    .venv/Scripts/python.exe -m pytest -q pc

Non serve l'Android SDK. Compilazione, lint e prove su emulatore girano su GitHub Actions a ogni push su `main`; le schermate sono nell'allegato `schermate`.

Pubblicare una versione solo con `main` verde e su richiesta: i telefoni la propongono subito.

## Scelte già fatte

- App nativa e non web: il catalogo SBN non è interrogabile da una pagina web (CORS).
- Dati dei libri da SBN, poi Open Library. Google Books escluso (quota senza chiave).
