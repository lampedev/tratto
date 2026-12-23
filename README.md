<div align="center">

<img src="docs/icon.svg" width="112" alt="Icona di Tratto">

# Tratto

**Appunti a mano per tablet Android con S Pen.**<br>
Inchiostro a bassa latenza, PDF **vettoriali** nitidi a qualsiasi zoom, tutto offline.

![Android 14+](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![androidx.ink](https://img.shields.io/badge/androidx.ink-1.1-1E63D6)
![Versione](https://img.shields.io/badge/versione-1.5.5-D97757)
![Permessi](https://img.shields.io/badge/permessi-nessuno-2E7D32)

</div>

<p align="center">
  <img src="docs/img/screen-libreria.jpg" width="100%" alt="La libreria: cartelle colorate e quaderni con la copertina della prima pagina">
</p>

<table>
  <tr>
    <td width="25%"><img src="docs/img/screen-foglio.jpg" alt="Il foglio con la barra degli strumenti"></td>
    <td width="25%"><img src="docs/img/screen-penna.jpg" alt="Opzioni della penna: tipo, spessore, pressione, stabilizzazione, colori"></td>
    <td width="25%"><img src="docs/img/screen-menu.jpg" alt="Il menu del foglio"></td>
    <td width="25%"><img src="docs/img/screen-nuovo-quaderno.jpg" alt="Nuovo quaderno: formato, motivo e colore della carta"></td>
  </tr>
  <tr>
    <td align="center"><sub>Il foglio, con una sola barra</sub></td>
    <td align="center"><sub>Penne, pressione e stabilizzazione</sub></td>
    <td align="center"><sub>Il menu ⋮ del foglio</sub></td>
    <td align="center"><sub>Formato, motivo e colore della carta</sub></td>
  </tr>
</table>

<p align="center">
  <img src="docs/img/onde-energia.jpg" width="32%" alt="Pagina a quadretti su carta blu: energia trasportata dalle onde">
  <img src="docs/img/onde-meccaniche.jpg" width="32%" alt="Pagina a quadretti su carta bianca: onde meccaniche, con un'immagine inserita">
  <img src="docs/img/redox.jpg" width="32%" alt="Pagina a quadretti su carta nera: potenziale redox standard">
  <br><sub>Pagine di appunti su carta blu, bianca e nera (OLED)</sub>
</p>

---

## Perché

Le app di note scritte a mano di solito esportano le pagine come **immagini**: il PDF che si ottiene è sgranato appena si
ingrandisce, pesa molto e il testo dei PDF importati smette di essere selezionabile.

Tratto nasce per risolvere questo problema e si regge su due regole:

1. **La penna deve essere fluida** come quella di Samsung Notes: è la cosa più importante.
2. **L'esportazione deve essere vettoriale**: ogni tratto diventa un tracciato nel PDF, nitido al 100% come al 6400%.
   Se il quaderno nasce da un PDF importato, quel PDF resta intatto e l'inchiostro gli viene scritto sopra.

Tratto è un'app personale, pensata per prendere appunti a lezione e studiare su un Galaxy Tab con S Pen. Funziona su
qualsiasi tablet Android 14+ con un pennino.

## Funzioni

### ✍️ Scrittura
- Inchiostro **[androidx.ink](https://developer.android.com/jetpack/androidx/releases/ink)** a bassa latenza, con previsione del movimento.
- Cinque penne: stilografica, penna a sfera, matita, calligrafica e pennarello, più l'evidenziatore, che sta sotto la scrittura e colora il foglio "in moltiplica" come un evidenziatore vero: il testo nero di PDF e foto resta nero, anche nel PDF esportato.
- Spessore da 1 a 100, con scala esponenziale: il livello 1 resta sottile anche a zoom altissimi. A scelta, lo spessore può seguire lo zoom.
- Sensibilità alla pressione su 3 livelli e stabilizzazione del tratto su 4 livelli, memorizzate in ogni tratto.
- Zoom fino al **1000%**: le curve si infittiscono (Catmull-Rom) e restano lisce.
- **Pagine piene fluide**: i tratti di una pagina sono divisi in gruppi da 120, ognuno con la sua RenderNode. Un
  tratto nuovo o una cancellatura ridisegnano un solo gruppo, non migliaia di tratti. Sullo schermo si disegnano
  solo i gruppi visibili, già pronti come immagine sulla scheda grafica (l'evidenziatore resta diretto, per la
  moltiplica). Su una pagina di 3.000 tratti, nell'emulatore, ogni tratto finito costava 45–133 ms di blocco
  dell'interfaccia: ora 1–6 ms.
- Il palmo appoggiato viene ignorato. Toccando con due dita si annulla. Si può abilitare la scrittura col dito.
- Il tasto laterale della S Pen è disattivato apposta, così non attiva gomme per sbaglio. Un cerchietto in hover mostra dove e quanto grande si scriverà.
- Colori e spessori rapidi nella barra (0–12 colori e 0–6 spessori, modificabili), tavolozza completa, selettore HSV e penne preferite in una barra laterale.

### 🧰 Strumenti
- Gomma che cancella il tratto intero oppure solo la parte toccata, e a scelta **solo l'evidenziatore**, lasciando la
  scrittura.
- **Lazo**: sposta (anche sulla pagina dopo), ridimensiona, ricolora, duplica, elimina, copia e incolla, anche fra quaderni diversi. Funziona anche su foto e immagini.
- **Forme automatiche**: tieni premuto alla fine del tratto, oppure attiva la modalità Forme. Ci sono anche la **linea dritta**, che si aggancia a 0°, 45° e 90°, e il blocco dello zoom.
- Foto dalla galleria e immagini incollate da altre app, salvate in WebP (PNG solo se hanno parti trasparenti).
- Annulla e ripeti, una sola barra compatta in alto e lo **schermo intero** (senza ora né barra in basso, acceso di serie).

### 📄 Fogli
- A4 verticale e orizzontale.
- Fogli vuoti, a righe, a quadretti, a puntini o Cornell, con spaziatura regolabile e linea di margine.
- Carta bianca, **nera (OLED)**, blu progetto, grafite, tinte chiare o un colore libero. Righe e quadretti si adattano alla carta per restare visibili.
- Vista a griglia delle pagine: vai a una pagina, inserisci, duplica, sposta o elimina.
- Segnalibri sulle pagine.

### 📕 PDF
- Importa uno o più PDF dalla libreria, oppure con "Apri con" o "Condividi" da qualsiasi app. Ogni pagina del PDF diventa una pagina del quaderno.
- Si scrive, si evidenzia e si usa il lazo come su un foglio normale, e si possono inserire pagine bianche fra quelle del PDF.
- Il PDF resta **nitido allo zoom**: oltre una certa soglia viene ridisegnata solo la zona visibile, alla risoluzione esatta.
- **Indice del PDF** navigabile.
- In esportazione il PDF originale resta intatto (scansioni non ricompresse, testo selezionabile, segnalibri) e l'inchiostro si aggiunge come tracciati vettoriali con [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android).

### 📥 Da Samsung Notes
- In Samsung Notes si selezionano le note, si sceglie **Condividi → File di Samsung Notes** e poi Tratto; in alternativa **Importa** nella libreria permette di scegliere più file `.sdocx` e PDF insieme.
- Le note diventano quaderni **vettoriali**, non immagini: ogni tratto torna un tratto vero, con la pressione e il colore originali, e si può modificare, selezionare col lazo ed esportare nitido.
- Arrivano anche evidenziatori (sotto l'inchiostro), forme e linee con le frecce, foto incollate, PDF di sfondo e il motivo del foglio: righe, quadretti e puntini restano **alla stessa distanza** di Samsung Notes, quindi la scrittura cade ancora sulle righe.
- Le note annotate su un PDF tornano pagine di PDF su cui scrivere; le note a scorrimento lunghe diventano fogli A4, anche quando sotto c'è un PDF di molte pagine.
- Titolo e date restano quelli della nota. Più note insieme finiscono nella cartella «Samsung Notes»; una nota già importata non si duplica.
- Le caselle di testo diventano un riquadro con lo stesso testo, allo stesso posto. Il testo scritto nel corpo della nota e le registrazioni audio non si importano ancora: alla fine un riepilogo dice in quali note c'erano.
- Il formato `.sdocx` non è pubblico: la lettura segue la documentazione del progetto [sdocx](https://github.com/twangodev/sdocx) di twangodev, verificata sui file d'esempio del suo corpus.

### 🧭 Riordino con un piano
- Un **piano** è un piccolo file JSON (`"tratto": "piano"`) che dice quali cartelle creare, dove mettere ogni quaderno e quali collegamenti aggiungere. Si apre con Tratto (o con **Importa**, anche insieme alle note) e prima di applicarlo si vede un'anteprima.
- I quaderni si riconoscono dalla nota di Samsung Notes da cui sono nati, o dal titolo. Le cartelle che esistono già si riusano, quelle rimaste vuote spariscono, e ripetere lo stesso piano non duplica niente: i piani si possono applicare uno dopo l'altro, per esempio una materia alla volta.
- Serve a far riordinare e collegare gli appunti da qualcun altro, per esempio da Claude che legge le note: le zone dei collegamenti sono quelle delle parole scritte a mano.

### 🔗 Collegamenti
- Con il lazo si seleziona una zona e si sceglie **"Collega a…"**: si sfogliano le cartelle o si cerca, poi si collega un quaderno intero oppure una sua pagina.
- Un tocco col dito sul collegamento lo apre, e "← Torna" riporta dove eri.
- Sul foglio un collegamento è una cornice sottile con un velo grigio, più un bollino col colore della materia a cui porta (verde, arancione, azzurro…): si vede subito dove va, senza coprire la scrittura.
- Anche nel **PDF esportato** i collegamenti si possono cliccare. Quelli verso un altro quaderno funzionano nella copia sincronizzata, con percorsi relativi, nei lettori PDF da computer.
- **Grafo dei collegamenti**, come quello di Obsidian: un pallino per quaderno, una linea per ogni collegamento, i colori delle materie. I pallini si trascinano e le linee li seguono come molle. Un tocco mette in evidenza i quaderni collegati, un secondo tocco apre il quaderno. Il grafo si costruisce solo dai `meta.json`, senza caricare i tratti, quindi resta leggero anche con centinaia di quaderni.
- Tema **chiaro** (come l'app), **scuro** o come il sistema, e un pannello di impostazioni come quello di Obsidian:
  - **Filtri:** ricerca con `path:`, `file:`, `tag:`/`#`, `-` per escludere e `OR`; tag come pallini; orfani sì/no; quaderni nascosti a mano dalla scheda del pallino (per esempio gli indici), da rimostrare quando si vuole.
  - **Gruppi:** colori dati da una ricerca, di serie uno per materia; vince il gruppo più in alto.
  - **Visualizzazione:** frecce, linee sì/no, zoom da cui compaiono i nomi, dimensione dei pallini, spessore delle linee, "Anima" (i quaderni compaiono nell'ordine in cui sono nati).
  - **Forze:** verso il centro, repulsione, forza e distanza dei collegamenti.

### 🗂️ Libreria
- Cartelle annidate in 12 colori, quaderni **preferiti** sempre in cima, **tag** colorati e **ricerca** in tutte le cartelle, senza badare a maiuscole e accenti.
- **Riapri dove eri rimasto**: ogni quaderno o PDF si riapre sull'ultima pagina guardata, da qualunque punto della
  libreria. **Recenti** elenca gli ultimi aperti.
- Ordine per nome ("Lezione 2" viene prima di "Lezione 10"), per data di creazione o per ultima modifica.
- Selezione multipla con pressione lunga: sposta, rinomina, colora, aggiungi tag, esporta, elimina.
- **Tratto aperto due volte**: come Samsung Notes, si può scegliere Tratto per entrambe le metà dello schermo
  diviso o aprirlo in una finestra pop-up mentre è già aperto (per esempio un PDF da una parte e gli appunti
  dall'altra). Altri modi: la scorciatoia "Nuova finestra" tenendo premuta l'icona, "Apri accanto" dalla
  selezione, ⋮ → "Apri un altro quaderno accanto" dall'editor. Lo stesso quaderno non si apre in due finestre
  insieme, così i salvataggi non si pestano.
- Copertine generate dalla prima pagina.

### 📤 Esportazione e sincronizzazione
- PDF vettoriale del quaderno intero o di **pagine scelte** (per esempio "1-5, 8", "solo con appunti", "solo con segnalibro"), oppure PNG, tramite il menu Condividi di Android.
- **Più quaderni insieme** dalla selezione multipla della libreria: un PDF per quaderno, anche di intere cartelle con le sottocartelle. I collegamenti fra i quaderni esportati insieme restano cliccabili se i PDF finiscono nella stessa cartella.
- **Sincronizzazione con una cartella**, per esempio su Google Drive:
  - Tratto copia il PDF di ogni quaderno ripetendo lo stesso albero di cartelle.
  - Riscrive solo i quaderni cambiati e segue rinomine, spostamenti ed eliminazioni.
  - Un quaderno o una cartella spostati non rifanno il PDF: Tratto sposta il file che c'è già, se i collegamenti del PDF restano validi.
  - Non sovrascrive mai file che non ha scritto lui.

### 🔒 Privacy e affidabilità
- **Nessun permesso Android**, nemmeno Internet: tutto resta sul tablet, tranne quello che scegli tu di condividere o sincronizzare.
- Salvataggio automatico mentre scrivi e quando l'app va in secondo piano. Ogni salvataggio è atomico e tiene una copia di sicurezza: se un file si rovina, l'app recupera tutto quello che è ancora leggibile.

## Come funziona l'esportazione vettoriale

```
tratto Ink ──► contorno (androidx.ink) ──► android.graphics.Path ──► PDF (tracciato pieno)
                                                     │
                       PDF importato? ──► PdfBox-Android scrive i tracciati sopra le pagine originali
```

Ogni tratto viene salvato con i suoi punti di input, cioè posizione, pressione e tempo. In esportazione Ink ne calcola il
contorno e il contorno diventa un tracciato PDF: la nitidezza non dipende da alcuna risoluzione. Lo script
[`scripts/check_pdf_vector.py`](scripts/check_pdf_vector.py) verifica che un PDF esportato non contenga immagini, a parte
le foto inserite di proposito. Quelle vanno nel PDF in JPEG alla risoluzione che serve (200 dpi alla misura con cui sono
posate): il PDF di Android le salverebbe senza perdita, tre volte più pesanti.

## Installazione

Tratto non è sul Play Store: si installa l'APK direttamente sul tablet.

1. Compila l'APK (vedi sotto) o procuratelo da chi lo compila.
2. Copialo sul tablet e aprilo, consentendo l'installazione da origini sconosciute.
3. Gli aggiornamenti si installano **sopra** la versione precedente: quaderni e impostazioni restano.

> [!IMPORTANT]
> Android accetta un aggiornamento solo se è firmato con la **stessa chiave** della versione installata. Gli APK di
> release sono firmati con la chiave di debug di chi li compila: se cambia chi compila, prima di installare bisogna
> disinstallare, e così si perdono i quaderni. Conviene sempre esportarli o sincronizzarli prima.

## Compilare

Servono **JDK 21** e l'**Android SDK** con la piattaforma 36 e i build-tools 36.1.0. Gradle si scarica da solo con il wrapper.

```bash
git clone https://github.com/lampedev/tratto.git
cd tratto
echo "sdk.dir=$HOME/Android/Sdk" > local.properties   # o la variabile ANDROID_HOME
./gradlew assembleRelease
```

Gli APK si trovano in `app/build/outputs/apk/release/`:

| File | Per |
|---|---|
| `app-arm64-v8a-release.apk` | tablet e telefoni (il più leggero) |
| `app-x86_64-release.apk` | emulatore |
| `app-universal-release.apk` | tutti e due |

[`env.sh`](env.sh) è un esempio di ambiente con JDK e SDK installati in `~/opt`: `source env.sh && ./gradlew assembleRelease`.

### Banco di prova JVM

[`tools/inkjvm`](tools/inkjvm) compila sul computer gli stessi sorgenti dell'app che riguardano pennelli, modello,
selezione, riconoscitore di forme e formato dei file, usando le librerie Ink per JVM, codice nativo compreso. Così si
possono provare forma dei tratti, forme e salvataggio senza un dispositivo:

```bash
cd tools/inkjvm && ./gradlew run
```

## Struttura del codice

```
app/src/main/java/com/caro/tratto/
├── MainActivity.kt          libreria ⇄ grafo ⇄ editor, PDF e note Samsung ricevuti da altre app
├── Windows.kt               più finestre (schermo diviso, pop-up, scorciatoia): quale quaderno è aperto dove
├── ink/                     pennelli (famiglie androidx.ink, pressione, stabilizzazione)
├── model/                   quaderno, pagine, tratti, collegamenti; motivi della carta
├── editor/                  EditorView: input della penna, zoom e scorrimento, RenderNode per gruppi di tratti,
│                            lazo, gomma, forme, annulla/ripeti, cerchietto in hover
├── data/                    archivio su file (quaderni, cartelle, tag, recenti), formato strokes.bin,
│                            pagine e indice dei PDF, lettura delle note di Samsung Notes (.sdocx)
├── export/                  PDF/PNG, inchiostro sui PDF importati (PdfBox), collegamenti nel PDF,
│                            sincronizzazione su cartella (Storage Access Framework)
└── ui/                      schermate Compose: libreria, grafo (e il suo pannello, GraphSettings.kt), barra
                             dell'editor, impostazioni, dialoghi
```

### Dove finiscono i dati

Tutto sta nella memoria privata dell'app (`filesDir`):

```
notebooks/<id>/meta.json       titolo, cartella, carta, preferito, tag
notebooks/<id>/strokes.bin     pagine e tratti (formato binario versionato, oggi v6) + strokes.bak di sicurezza
notebooks/<id>/source.pdf      il PDF originale, se il quaderno nasce da un PDF
notebooks/<id>/images/         foto inserite
notebooks/<id>/thumb.png       copertina
folders.json · tags.json · recent.json · sync.json · samsung_imports.json
```

Ogni versione nuova di `strokes.bin` legge anche quelle vecchie.

## Tecnologie

| | |
|---|---|
| Linguaggio | Kotlin 2.4 (Kotlin integrato di AGP 9) |
| UI | Jetpack Compose, Material 3 |
| Inchiostro | androidx.ink 1.1 (authoring, brush, geometry, rendering, strokes, storage) e androidx.input motionprediction |
| PDF | `PdfRenderer` per la resa, `PdfDocument` per i quaderni, PdfBox-Android 2.0.27 per scrivere sui PDF importati |
| Build | Gradle 9.6, Android Gradle Plugin 9.4, compileSdk 36, minSdk 34 |

## Stato

Il progetto è giovane (versione **1.5.5**) e va avanti a piccoli passi: un miglioramento per versione, provato in
emulatore e poi sul tablet. Le prossime idee:

- caselle di testo (servirebbero anche per il testo digitato delle note di Samsung Notes);
- aggiungere le pagine di un PDF a un quaderno esistente;
- PDF esportati più leggeri, arrotondando le coordinate dei tracciati;
- apertura istantanea dei quaderni molto lunghi, una pagina alla volta.

## Riconoscimenti

- [androidx.ink](https://developer.android.com/jetpack/androidx/releases/ink) e [Jetpack Compose](https://developer.android.com/compose), Apache 2.0
- [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) di Tom Roush, port di [Apache PDFBox](https://pdfbox.apache.org/), Apache 2.0
- [sdocx](https://github.com/twangodev/sdocx) di twangodev: la documentazione del formato di Samsung Notes (`docs/reverse-engineering`) su cui si basa l'import; il codice di Tratto è scritto da zero
