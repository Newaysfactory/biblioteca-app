# Excel su PC e Mac

Il catalogo si consulta e si modifica in `Biblioteca.xlsx`, che si sincronizza con un doppio clic. Le copie precedenti sono in `dati/.sync/copie`.

## Installazione e uso

- [Windows, con Excel](WINDOWS.md)
- [Mac, con LibreOffice](MAC.md)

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
