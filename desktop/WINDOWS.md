# Paperclip per Windows: stato del lavoro

Punto da cui riprendere lo sviluppo dell'app desktop. Le regole tecniche per chi modifica il codice sono in [`CLAUDE.md`](CLAUDE.md).

## Obiettivo

Un'app Windows (x64 e ARM64) che diventi **uno dei dispositivi dell'utente**, come un altro telefono:

- stesso archivio e stessi formati dell'app Android (database, backup, file `.paperclip`);
- in futuro, sincronizzazione P2P con il telefono sulla rete locale;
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
    Main.kt                finestra: feed, importazione backup, richiesta password
    DesktopStorage.kt      archivio in %LOCALAPPDATA%\Paperclip (paperclip.db + media/)
    BackupImport.kt        importazione di un backup del telefono
    data/DesktopDatabase.kt    il database del telefono, aperto con SQLite incluso
    backup/BackupArchive.kt    il formato dei backup del telefono (lettura, scrittura, ripristino)
  src/test/…               test (vedi sotto)
```

**Sorgenti del telefono riusati così come sono:** entità e DAO di Room, `Converters`, `FolderTree`, `BackupCrypto`, `LinkUrls`, `SocialEmbed`, `LinkPreviewFetcher`, `RichText`, modelli delle evidenziazioni. A ogni build vengono copiati da `app/src/main/java` in `desktop/build/phoneSources` e compilati da lì. Una modifica a quei file nell'app arriva al desktop alla build successiva.

**Parti con una versione desktop**, perché sul telefono dipendono da Android: apertura del database (`DesktopDatabase`) e backup (`BackupArchive`, equivalente a `BackupManager`).

## Fatto finora

- **Fase 0, fattibilità:** finestra Compose su Windows, eseguibile con runtime Java incluso, installer MSI.
- **Fase 1, codice comune:** il desktop compila i sorgenti puri del telefono.
- **Fase 2, archivio e backup:**
  - database con **lo stesso schema del telefono**: stesso hash di identità Room `fab6b8633e8ea7db74853d4dfe70b901`, versione 6;
  - importazione dei backup del telefono, anche cifrati (`PCLIPENC`, password), dal pulsante "Importa backup";
  - feed vero: fissati in cima, niente archiviati né cestino, cartelle e tag, miniature delle foto, Markdown formattato con `RichText`, elementi privati nascosti;
  - scrittura di backup nello stesso formato del telefono (per ora usata solo nei test).
- **Problemi trovati e risolti:**
  - **Percorsi dei file multimediali:** Windows usa `\`, il telefono riconosce i file cercando `/media/`. Il desktop scrive sempre i percorsi con `/` e accetta anche `\` in ingresso.
  - **Importazione fallita nell'app installata:** al runtime Java ridotto mancava il modulo `jdk.unsupported`, che serve a Gson. Ora è incluso, e un test lo controlla (vedi sotto).

## Come si usa

Tutti i comandi vanno lanciati dalla cartella `desktop/`, con `JAVA_HOME` sul JDK di Android Studio (`…\Android Studio\jbr`):

| Comando | Cosa fa |
|---|---|
| `gradlew run` | avvia l'app |
| `gradlew test` | test con il JDK normale |
| `gradlew check` | test, più gli stessi test sul runtime Java dell'app impacchettata (`testPackagedRuntime`) |
| `gradlew createDistributable` | crea `build/compose/binaries/main/app/Paperclip/Paperclip.exe` |
| `gradlew packageMsi` | crea l'installer `build/compose/binaries/main/msi/Paperclip-1.0.0.msi` |

**Test su un backup vero.** Il backup resta fuori dal repository: si passa con le variabili d'ambiente `PAPERCLIP_TEST_BACKUP` (percorso del file) e `PAPERCLIP_TEST_BACKUP_PASSWORD` (se è cifrato). Senza le variabili, quei test vengono saltati.

**I test:**
- `BackupArchiveTest`: andata e ritorno di un backup, percorsi tra telefono e desktop, password errata, backup vero;
- `DesktopImportTest`: dal file al feed, sul backup vero;
- `PhoneSchemaTest`: il database desktop deve restare dichiarato come quello del telefono, con lo stesso hash di schema.

Ultima esecuzione: 8 test su 8 superati, sia con il JDK sia con il runtime impacchettato.

## Problemi aperti

1. **ARM64 nativo.** Il driver SQLite ufficiale (`androidx.sqlite:sqlite-bundled`) non ha la libreria per Windows ARM64, solo x64. La versione x64 gira sui PC ARM in emulazione. Per l'ARM64 nativo serve un `SQLiteDriver` sopra `org.xerial:sqlite-jdbc`, che ha `Windows/aarch64`. L'installer ARM64 va costruito su una macchina ARM64 o su un runner CI ARM (GitHub Actions `windows-11-arm`).
2. **Se l'app Android cambia il database** (nuova versione, nuova migrazione), `PhoneSchemaTest` fallisce. Va aggiornato `DesktopDatabase`, scritta la migrazione per il desktop e aggiunto il nuovo hash in `phoneIdentityHashes`.
3. **Il formato dei backup è duplicato** (`BackupArchive` sul desktop, `BackupManager` sul telefono), perché il file del telefono dipende da Android. I test sul backup vero servono a scoprire se divergono.
4. **Memoria:** circa 430 MB all'avvio (JVM più Skia), da ottimizzare.

## Prossimi passi

1. **Fase 3, interfaccia da tablet.** Riusare le schermate Compose del telefono che non dipendono da Android: candidate `SettingsScreen`, `FolderTagManagerScreen`, `HighlightsScreen`, `ReminderDialog`, `AppTopBar`, `SwipeableCard`, `BulkEditDialogs`, `ResurfaceSection`. Rifare per desktop dettaglio, editor e card del feed, che usano Intent, Coil Android ecc. Servono anche le icone Material e la navigazione multipiattaforma.
2. **Esportare backup** dall'interfaccia e verificare che il telefono li importi.
3. **File `.paperclip`** (condivisione) e **merge** degli archivi, con le stesse regole del telefono (`ArchiveMerger`).
4. **Fase 4, sincronizzazione P2P** col telefono: mDNS `_paperclip-sync._tcp`, associazione con ECDH P-256 e codice a 6 cifre, richieste firmate HMAC, `/sync` e `/media`. Solo sulla rete locale: Nearby (Bluetooth) esiste solo con Play services.
5. **Funzioni Windows:** promemoria come notifiche, icona nella tray, Windows Hello per gli elementi privati, OCR e sintesi vocale di Windows, lettore degli articoli offline e dei PDF.
6. **ARM64 nativo** (problema aperto 1) e una build CI per x64 e ARM64.
