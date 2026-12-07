# Paperclip per Windows: stato del lavoro

Punto da cui riprendere lo sviluppo dell'app desktop. Le regole tecniche per chi modifica il codice sono in [`CLAUDE.md`](CLAUDE.md).

## Obiettivo

Un'app Windows (x64 e ARM64) che diventi **uno dei dispositivi dell'utente**, come un altro telefono:

- stesso archivio e stessi formati dell'app Android (database, backup, file `.paperclip`);
- sincronizzazione P2P con il telefono sulla rete locale, come un dispositivo associato;
- interfaccia simile a quella dell'app sui **tablet**.

## Decisioni prese

| Domanda | Scelta | Perché |
|---|---|---|
| App autonoma o client della sincronizzazione? | **Uno dei dispositivi (sincronizza col telefono)**, passando prima da un'app che legge e scrive gli stessi file del telefono | Il valore sta nell'avere lo stesso archivio; i formati in comune si verificano subito sui file veri |
| Linguaggio e interfaccia | **Kotlin + Compose Multiplatform (desktop)** | Interfaccia nativa disegnata con Skia, non web. Stesso linguaggio e stessa UI (Compose) del telefono: si riusano i sorgenti dell'app |
| Scartati | Rust (Tauri, Slint), C# con WinUI 3, interfacce web | Rust e C# obbligano a riscrivere tutto e a inseguire la compatibilità a mano; il web era escluso. Un core Kotlin chiamato da C# non è praticabile: Kotlin/Native non supporta Windows ARM64 |
| Come condividere il codice col telefono | **Senza modificare l'app Android.** `desktop/` è un progetto Gradle separato che compila *in sola lettura* i sorgenti dell'app privi di dipendenze Android | Richiesta esplicita: l'app Android non si tocca per creare quella Windows |

Un primo tentativo spostava il codice comune in un modulo `shared/` e modificava l'app Android. È stato **annullato**: oggi fuori da `desktop/` il repository è identico a prima.

## Struttura

```
desktop/
  settings.gradle.kts      progetto Gradle autonomo; legge il catalogo versioni dell'app come `app`
  build.gradle.kts         elenco dei sorgenti del telefono riusati (phoneSources), packaging, test
  gradle/libs.versions.toml  librerie solo desktop (Compose Multiplatform, SQLite incluso…)
  src/main/kotlin/com/project/paperclip/desktop/
    Main.kt                finestra, barra dei menu, scorciatoie, trascinamento file, avvio della sync
    DesktopStorage.kt      archivio in %LOCALAPPDATA%\Paperclip (paperclip.db + media/)
    DesktopSettings.kt     preferenze del PC (ordine del feed, lettore) in settings.properties
    BackupImport.kt        importazione di un backup del telefono
    FileImport.kt          file del PC (scelti o trascinati) che diventano elementi
    data/DesktopDatabase.kt    il database del telefono, aperto con JdbcSQLiteDriver
    data/JdbcSQLiteDriver.kt   driver SQLite di Room sopra sqlite-jdbc (ha la libreria ARM64)
    data/DesktopRepository.kt  le operazioni di ArchiveRepository del telefono
    backup/BackupArchive.kt    il formato dei backup del telefono (lettura, scrittura, ripristino)
    sync/                  la sincronizzazione P2P del telefono: Protocol (payload, firme,
                           associazione, framing HTTP), DesktopSync (server, jmDNS, sync),
                           DesktopMerger (regole di ArchiveMerger), DeviceStores,
                           HotspotFinder, BluetoothLink (RFCOMM via Winsock e JNA)
    reader/                ArticleLayout (copia offline impaginata, offset delle evidenziazioni),
                           PdfFile (pagine e testo dei PDF con PDFBox)
    ui/                    ArchiveState (stato della finestra), MainLayout (tre pannelli),
                           Sidebar, FeedPane, DetailPane, EditorPane, DevicesPane,
                           ReaderPane, PdfPane, Dialogs, Media (immagini, app di sistema), Theme
  src/test/…               test (vedi sotto)
```

**Sorgenti del telefono riusati così come sono:** entità e DAO di Room, `Converters`, `FolderTree`, `BackupCrypto`, `LinkUrls`, `SocialEmbed`, `LinkPreviewFetcher`, `RichText`, modelli delle evidenziazioni. A ogni build vengono copiati da `app/src/main/java` in `desktop/build/phoneSources` e compilati da lì. Una modifica a quei file nell'app arriva al desktop alla build successiva.

**Parti con una versione desktop**, perché sul telefono dipendono da Android: apertura del database (`DesktopDatabase`), backup (`BackupArchive`, equivalente a `BackupManager`), operazioni sull'archivio (`DesktopRepository`), sincronizzazione (`sync/`, equivalente a `P2PSyncManager`, `TrustedDevices`, `ArchiveMerger`, `DeletedItems`) e lettore (`ArticleLayout`, equivalente alla pagina di `ReaderMode` più `highlights.js`).

## Fatto finora

- **Fase 0, fattibilità:** finestra Compose su Windows, eseguibile con runtime Java incluso, installer MSI.
- **Fase 1, codice comune:** il desktop compila i sorgenti puri del telefono.
- **Fase 2, archivio e backup:**
  - database con **lo stesso schema del telefono**: stesso hash di identità Room `fab6b8633e8ea7db74853d4dfe70b901`, versione 6;
  - importazione dei backup del telefono, anche cifrati (`PCLIPENC`, password), dal pulsante "Importa backup";
  - feed vero: fissati in cima, niente archiviati né cestino, cartelle e tag, miniature delle foto, Markdown formattato con `RichText`, elementi privati nascosti;
  - scrittura di backup nello stesso formato del telefono (per ora usata solo nei test).
- **Fase 3, ARM64 nativo** (21/11/2026): `JdbcSQLiteDriver` sostituisce `sqlite-bundled`; `run`, test e installer usano il JDK con cui gira Gradle (`packagingJdk`). Con `JAVA_HOME` su un JDK ARM64 l'MSI contiene runtime Java e Skia ARM64 (verificato: `jvm.dll` e `skiko-windows-arm64.dll` con machine `0xAA64`).
- **Fase 4, interfaccia** a tre pannelli (barra laterale, feed, dettaglio):
  - sezioni Tutti, Fissati, Da leggere, Archivio, Cestino; cartelle annidate (crea, rinomina, sposta, elimina), tag, filtro per tipo, ordinamento, ricerca (anche nel testo estratto e nelle evidenziazioni);
  - dettaglio per tipo: nota formattata, checklist da spuntare, link (browser, copia offline), foto e disegni (orientamento EXIF), audio, video e PDF con le app di Windows;
  - editor: nota con la barra del Markdown del telefono (Ctrl+B, Ctrl+I) e testo già formattato mentre si scrive, checklist, link con titolo e anteprima presi dalla pagina e avviso dei doppioni, cartella, tag, fissato;
  - file trascinati nella finestra o scelti dal menu diventano elementi; un backup trascinato viene ripristinato;
  - cestino con ripristino ed eliminazione definitiva, svuotato dopo 30 giorni; gli elementi privati non mostrano nulla.
- **Fase 5, sincronizzazione** col telefono (`sync/`), stesso protocollo: mDNS `_paperclip-sync._tcp`, associazione ECDH P-256 con codice a 6 cifre, richieste firmate HMAC, `/sync`, `/media`, eliminazioni definitive, regole di merge. Automatica con l'app aperta, come la modalità "Con l'app aperta" del telefono. I segreti di associazione sono cifrati con DPAPI di Windows. Solo rete locale.
- **Fase 6, lettore:**
  - copia offline degli articoli con evidenziazioni e note, compatibili con quelle del telefono: il testo di riferimento è lo stesso `textContent` che il WebView del telefono calcola (verificato con Chrome headless su un articolo vero: 6370 caratteri identici);
  - PDF con le evidenziazioni del telefono, nuove evidenziazioni trascinando sul testo, cambio colore ed eliminazione.
- **Hotspot del telefono** (21/11/2026, versione 1.0.2): un telefono che fa da hotspot non usa mDNS sulla sua interfaccia hotspot (Android 17, `dumpsys servicediscovery`: 0 query, nessun socket su `swlan0`; telefono e tablet si vedevano solo via Bluetooth). Il PC allora cerca Paperclip sul gateway (`sync/HotspotFinder`: porte 32768-60999, riconosciuto dalla risposta esatta del suo server), riconosce il telefono associato con una richiesta firmata e avvia lui associazione e sync (subito, dopo ogni modifica e ogni 2 minuti). Provato col telefono vero: trovato in 11 s, note sincronizzate nei due sensi.
- **Bluetooth su reti diverse** (23/11/2026, versione 1.0.8): PC e telefono nello stesso posto ma su reti diverse (Wi-Fi del campus che isola i dispositivi, telefono con i dati mobili) si sincronizzano via Bluetooth, senza Internet né server di terzi. Scartate Tailscale, relay e cloud (servizi di terzi) e il P2P via Internet (sul campus niente IPv6 né UPnP, il 4G è dietro CGNAT). Nearby del telefono è di Google Play services e su Windows non c'è, quindi il collegamento è RFCOMM standard:
  - telefono (`util/BluetoothLink`, su `main`): un server RFCOMM con l'UUID di Paperclip `7a1e5c0d-3b8f-4e2a-9c61-5d0f2b8a4e17` passa ogni connessione allo stesso `serve()` del socket; parte con Nearby (impostazione, dispositivi associati, permesso `BLUETOOTH_CONNECT`); `PeerRoute.Bluetooth` per riscaricare i media dal PC;
  - PC (`sync/BluetoothLink`): socket `AF_BTH` di Winsock via JNA, ARM64 nativo; elenca i dispositivi accoppiati in Windows (`BluetoothFindFirstDevice`, scartando orologi, audio, tastiere e mouse per classe), si collega al servizio Paperclip per UUID (SDP) e apre il proprio server registrato via SDP (`WSASetService`; attenzione al padding di `CSADDR_INFO`: ogni `SOCKET_ADDRESS` occupa 16 byte);
  - automatico: se un dispositivo associato non è né in rete né sull'hotspot, il PC lo cerca fra gli accoppiati ogni 2 minuti, lo riconosce con una richiesta firmata e sincronizza subito, dopo ogni modifica e ogni 2 minuti; "Sincronizza" e "Cerca via Bluetooth" lo fanno subito. Appena compare in rete si torna alla LAN;
  - requisiti: telefono accoppiato al PC nelle impostazioni Bluetooth di Windows (una volta) e Paperclip associato come sempre; sul telefono app aperta o sync automatica con la ricerca senza rete attiva;
  - limite: il Bluetooth classico rende circa 100-200 KB/s, quindi note e link arrivano in pochi secondi, foto e video pesanti molto più lentamente;
  - provato: enumerazione e registrazione SDP sul PC vero (`BluetoothLinkTest`), sync completa fra due istanze su un Bluetooth simulato (`BluetoothSyncTest`) e, col telefono vero, sync riuscita (dopo la correzione dell'`EOFException`: Android scarta i dati in volo quando un socket RFCOMM si chiude, quindi entrambi i lati aspettano che l'altro chiuda).
- **Funzioni del telefono portate sul PC** (21/11/2026, versioni 1.0.5-1.0.6):
  - backup manuale e automatico (cartella scelta, ultimi file `paperclip_auto_*`), password dei backup salvata con DPAPI, file `.paperclip` (apertura con doppio clic, condivisione dal dettaglio), pagina HTML, esportazione Markdown/segnalibri/CSV Readwise;
  - promemoria come notifiche di Windows (Apri, Tra 10 min, Fatto), icona nell'area di notifica, avvio con Windows ridotto a icona, una sola istanza, Windows Hello per vedere gli elementi privati;
  - copia offline creata dal PC (Readability4J), Evidenziazioni, lettura ad alta voce con le voci di Windows (System.Speech), Riscopri;
  - selezione multipla (Ctrl/Maiusc), regole automatiche, feed RSS, importazione da altre app (segnalibri, Pocket, Google Keep), controllo dei link rotti.
- **Tutti i tipi di elemento del telefono** (versione 1.0.7):
  - **Disegno**: tela 1080×1080 su bianco salvata in PNG, gli stessi 8 colori e 3 spessori del telefono, gomma, annulla e ripeti; si può modificare un disegno o disegnare su una foto (nuovo JPEG alle dimensioni della foto);
  - **Registrazione audio** dal microfono, in WAV mono 22 kHz (Java non codifica AAC; il telefono riproduce e trascrive il WAV);
  - **Foto e video**: si apre la Fotocamera di Windows e quello che salva nel Rullino diventa un elemento per 15 minuti (Java non accede alla webcam);
  - **PDF da immagini**, l'equivalente dello scanner: una pagina A4 per immagine, orientata come l'immagine;
  - note, checklist, link e file importati c'erano già.
- **Versioni pubblicate su GitHub** (stesso numero e stesso tag del telefono, MSI x64 e ARM64):
  - **1.2.0** (05/12/2026): prima versione pubblicata, verifica degli aggiornamenti e sezione Informazioni;
  - **1.3.0** (07/12/2026): promemoria impostabile già nell'editor; notifica e dialogo del promemoria con titolo e descrizione;
  - **1.4.0** (07/12/2026): guida dopo una nuova installazione, novità al primo avvio dopo un aggiornamento, Impostazioni → Novità con il changelog, controllo degli aggiornamenti ripetuto ogni ora.
- **Problemi trovati e risolti:**
  - **Percorsi dei file multimediali:** Windows usa `\`, il telefono riconosce i file cercando `/media/`. Il desktop scrive sempre i percorsi con `/` e accetta anche `\` in ingresso.
  - **Importazione fallita nell'app installata:** al runtime Java ridotto mancava il modulo `jdk.unsupported`, che serve a Gson. Ora è incluso, e un test lo controlla (vedi sotto).
  - **sqlite-jdbc e i metadati:** invalida quelli di un ResultSet quando le righe finiscono, ma Room legge i nomi delle colonne anche dopo: `JdbcSQLiteDriver` li legge una volta dalla query preparata.
  - **JDK x64 su PC ARM:** i toolchain di Gradle non distinguono l'architettura e su questo PC scelgono un JDK x64 (emulato), che poi non carica la Skia ARM64. Per questo run, test e pacchetto usano il JDK di Gradle.

## Aggiornamenti

C'è una sola app Paperclip installata, e ogni nuovo MSI la sostituisce. Per un nuovo installer basta alzare `appVersion` in `build.gradle.kts` (diventa `packageVersion`), insieme alla versione del telefono, e prendere il `CHANGELOG.md` da `main`.

Così com'è, l'MSI di jpackage installava ogni versione accanto alle precedenti. La sua azione `JpFindRelatedProducts` cancellava le versioni trovate da Windows Installer (`JP_UPGRADABLE_FOUND`, `MIGRATE`, visto con `msiexec /l*v`), e `RemoveExistingProducts` era in una posizione non valida, prima di `InstallValidate`. `packaging/fix-msi-upgrade.ps1`, eseguito da `fixMsiUpgrade` subito dopo `packageMsi`:
- toglie quell'azione;
- sposta `RemoveExistingProducts` fra `InstallValidate` e `InstallInitialize`: le versioni vecchie si disinstallano, poi si installa la nuova;
- rende una versione più nuova solo "rilevata" e ferma l'installazione con un messaggio (`PcBlockDowngrade`).

Lo script controlla il risultato e fa fallire la build se jpackage cambia l'MSI. Solo il formato MSI: un `.exe` conterrebbe l'MSI non corretto.

Provato il 21/11/2026:
- la 1.0.3 ha rimosso le versioni 1.0.0, 1.0.1 e 1.0.2 installate in parallelo;
- la 1.0.4 ha sostituito la 1.0.3;
- la 1.0.3 sopra la 1.0.4 viene rifiutata;
- l'archivio e i collegamenti restano.

## Come si usa

Tutti i comandi vanno lanciati dalla cartella `desktop/`, con `JAVA_HOME` su un JDK 21 completo **della stessa architettura dell'app che si vuole**: su questo PC (Surface, Snapdragon X) `C:\Users\franc\.jdks\ms-21-aarch64` per ARM64. Gli altri JDK in `.jdks` sono x64.

| Comando | Cosa fa |
|---|---|
| `gradlew run` | avvia l'app |
| `gradlew test` | test con il JDK normale |
| `gradlew check` | test, più gli stessi test sul runtime Java dell'app impacchettata (`testPackagedRuntime`) |
| `gradlew createDistributable` | crea `build/compose/binaries/main/app/Paperclip/Paperclip.exe` |
| `gradlew packageMsi` | crea l'installer `build/compose/binaries/main/msi/Paperclip-<versione>.msi`, corretto per gli aggiornamenti |

**Test su un backup vero.** Il backup resta fuori dal repository: si passa con le variabili d'ambiente `PAPERCLIP_TEST_BACKUP` (percorso del file) e `PAPERCLIP_TEST_BACKUP_PASSWORD` (se è cifrato). Senza le variabili, quei test vengono saltati.

**I test:**
- `BackupArchiveTest`: andata e ritorno di un backup, percorsi tra telefono e desktop, password errata, backup vero;
- `DesktopImportTest`: dal file al feed, sul backup vero;
- `PhoneSchemaTest`: il database desktop deve restare dichiarato come quello del telefono, con lo stesso hash di schema;
- `JdbcSQLiteDriverTest`: Room sul driver sqlite-jdbc (scritture, transazioni, annullamento, flow, riapertura);
- `DesktopSyncTest`: due istanze si associano e si sincronizzano su socket veri (cartelle annidate, tag, file, modifiche, eliminazioni, richieste non firmate rifiutate);
- `BluetoothSyncTest`: due istanze senza rete in comune si trovano e si sincronizzano su un Bluetooth simulato (media nei due sensi, modifiche automatiche, chiamanti non associati rifiutati);
- `BluetoothLinkTest`: indirizzi e GUID nel formato di Windows; sul PC con Bluetooth, dispositivi accoppiati e server registrato via SDP;
- `ArticleLayoutTest`: testo e offset del lettore come sul telefono; con `PAPERCLIP_READER_DUMP` scrive le pagine del lettore per il confronto con Chromium;
- `PdfFileTest`: i PDF del backup si aprono, si disegnano e danno il testo con le posizioni;
- `ScreenshotTest`: non è un controllo; con `PAPERCLIP_SCREENSHOTS` salva le schermate della finestra disegnata fuori schermo.

Ultima esecuzione (21/11/2026, JDK ARM64, backup vero): 24 test superati, sia con il JDK sia con il runtime impacchettato.

## Problemi aperti

1. ~~L'MSI non sostituisce la versione precedente~~: risolto nella 1.0.3 (vedi "Aggiornamenti").
2. **Se l'app Android cambia il database** (nuova versione, nuova migrazione), `PhoneSchemaTest` fallisce. Va aggiornato `DesktopDatabase`, scritta la migrazione per il desktop e aggiunto il nuovo hash in `phoneIdentityHashes`.
3. **Codice duplicato dal telefono**, perché quei file dipendono da Android: formato dei backup (`BackupArchive`), protocollo e merge della sync (`sync/`), impaginazione del lettore (`ArticleLayout`). Una modifica al protocollo o al lettore sul telefono va ripetuta qui.
4. **Memoria:** circa 430 MB all'avvio (JVM più Skia), da ottimizzare.

## Prossimi passi

1. **Da provare sul PC vero:** promemoria, Windows Hello, lettura ad alta voce, disegno, registrazione, fotocamera, PDF da immagini.
2. **Ancora solo sul telefono:** trascrizione dell'audio, OCR di foto e PDF scansionati (arrivano con la sync), cartelle condivise con altre persone, Nearby fra telefoni (il PC usa invece il Bluetooth RFCOMM).
4. **Sync via Bluetooth più veloce o avviata dal telefono:** oggi la avvia sempre il PC; il telefono potrebbe cercare il PC fra i suoi accoppiati. Per i file pesanti, Wi-Fi Direct (decine di MB/s, senza Internet) richiede un componente WinRT nativo su Windows.
3. **Dimensioni:** l'MSI pesa circa 119 MB (runtime Java, Skia, icone Material complete); ProGuard sulle icone lo ridurrebbe.
