# ReplayCoach 1.0

Applicazione Android nativa di una camera con replay ritardato, progettata per
evolvere verso condivisione video peer-to-peer senza dipendere da un server
applicativo per il media.

## Cosa funziona nella release candidate

- richiesta esplicita del permesso camera;
- Camera2 verso encoder hardware AVC/H.264;
- unità codificate conservate in un ring buffer compresso e keyframe-aware;
- registrazione temporizzata selezionabile: 10, 20, 30 o 60 secondi;
- decoder hardware verso `SurfaceView`;
- interfaccia Kotlin/Jetpack Compose con Material 3 e design system centralizzato;
- Home con accesso rapido alla sessione e replay recenti;
- libreria locale basata su MediaStore, con thumbnail e metadati reali;
- player Media3 con ripetizione, velocità 0,25×/0,5×/1× e avanzamento frame;
- rinomina, eliminazione e condivisione dei replay;
- passaggio automatico dalla registrazione al replay in loop;
- stato sessione e statistiche locali essenziali;
- rilascio di camera e codec quando l'app non è più visibile;
- salvataggio del replay appena registrato in MP4;
- condivisione del clip tramite il pannello di condivisione Android;
- porta separata per il futuro publisher real-time.
- selezione automatica del miglior profilo supportato, da 720p/30 fino a
  640×480/20;
- preferenze locali per ritardo e ultimo clip;
- variante release ottimizzata con R8 e resource shrinking;
- nessun permesso Internet e nessun backup dei dati dell'app.

L'app è responsive e funziona sia in verticale sia in orizzontale. All'avvio
della sessione interseca le capacità Camera2 e MediaCodec e seleziona il primo
profilo della quality ladder realmente supportato dal dispositivo. La revisione
dei replay salvati include timeline, avanzamento fotogramma per fotogramma,
velocità ridotta e una modalità Focus che dà priorità al video.

Su Android 10+ i clip vengono pubblicati in `Movies/ReplayCoach`. Su Android
8/9 rimangono nello storage specifico dell'app e vengono condivisi tramite un
provider `content://` in sola lettura, senza richiedere permessi di storage.

## Cosa non finge di avere

- `Condividi clip` condivide un file già salvato: non è ancora lo streaming live;
- la condivisione real-time LAN/WebRTC è progettata, ma non apre ancora socket;
- nessun account, server, analytics, pubblicità o upload;
- rotazione/mirroring GPU e audio non sono inclusi nella v1.

Vedi [DESIGN.md](DESIGN.md) per architettura, protocolli, buffer sizing,
sicurezza, modalità P2P e piano incrementale.

## Aprire e avviare

1. Aprire questa directory con Android Studio.
2. Attendere il sync Gradle.
3. Collegare un dispositivo Android 8+ reale; un emulatore non rappresenta
   correttamente compatibilità e latenza dei codec hardware.
4. Eseguire la configurazione `app`.
5. Concedere la camera, scegliere la durata e premere `Avvia`.

## Cambiare tema senza riscrivere la UI

La UI usa esclusivamente token semantici definiti in
`ui/theme/ReplayCoachTheme.kt`: palette, tipografia, forme e spaziature sono
separate dai componenti. Sono inclusi i preset `Ember` e `Ocean`.

Per cambiare l'intera identità visiva basta sostituire il preset passato in
`MainActivity.kt`:

```kotlin
ReplayCoachTheme(brand = ReplayCoachBrands.Ocean, darkTheme = true) {
    // La schermata non cambia.
}
```

Un nuovo brand richiede solo un altro `ReplayCoachBrand`; pulsanti, pannelli,
stati, dialog e scrim video non contengono colori hard-coded. Il motore
Camera2/MediaCodec rimane in Java perché è già collaudato e isolato dietro le
interfacce `core`; Kotlin lo usa direttamente senza adapter o duplicazioni.

## Verifica da riga di comando

Con una toolchain Android configurata:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintRelease :app:bundleRelease :app:assembleDebug
```

L'APK di prova è in `app/build/outputs/apk/debug/`; l'Android App Bundle è in
`app/build/outputs/bundle/release/`. Senza `keystore.properties` il bundle è
utile per il gate tecnico ma non è pronto per l'upload su Google Play. Per
configurare la firma, copiare `keystore.properties.example` come
`keystore.properties` e inserire i dati dell'upload keystore; file delle chiavi
e password sono esclusi da `.gitignore`.

Per firma, privacy e rollout vedere [RELEASE_CHECKLIST.md](RELEASE_CHECKLIST.md).
La decisione di non introdurre ancora un server è motivata in
[BACKEND.md](BACKEND.md).

## Struttura

```text
ui/
  ReplayCoachApp            Home, Libreria, Player e Impostazioni
  ReplayCoachScreen         sessione live e bridge SurfaceView
  theme/ReplayCoachTheme    design system e preset sostituibili
library/
  ReplayLibraryRepository   indice MediaStore e compatibilità Android 8/9
core/
  ReplaySessionController   macchina a stati e comandi UI
  ReplayPipeline            porta della pipeline locale
  VideoProfileSelector      quality ladder testabile
  RealtimePublisher         porta futura del trasporto P2P
  ClipExporter              contratto dell'export retroattivo
media/
  H264DelayedReplayPipeline Camera2/MediaCodec
  KeyframeRingBuffer        cronologia compressa delimitata da GOP
  Mp4ClipExporter           snapshot H.264 → MP4 in background
storage/
  ReplayClipProvider        condivisione sicura dei file su Android 8/9
connectivity/
  NoOpRealtimePublisher     placeholder esplicito e non ingannevole
```

## Limiti da testare subito su hardware

- alcuni camera HAL possono dichiarare profili poi rifiutati in configurazione;
- l'MP4 riceve il metadata di orientamento, mentre la preview non usa ancora
  una trasformazione OpenGL;
- il decoder di alcuni produttori può introdurre più frame di latenza;
- registrazioni da 60 secondi e replay ripetuti devono essere stressati per
  verificare temperatura e memoria;
- la sessione va provata per almeno 30 minuti per temperatura e consumo.
