# ReplayCoach — system design

Stato: architettura di riferimento con release candidate 1.0, 16 agosto 2026.

## 1. Obiettivo e vincoli

ReplayCoach deve funzionare anzitutto come specchio video ritardato locale:

1. acquisisce la camera;
2. codifica una sola timeline monotona;
3. mostra il video con un ritardo configurabile;
4. conserva una finestra corta in memoria;
5. può materializzare retroattivamente un clip senza interrompere l'acquisizione.

In futuro la stessa sessione deve poter essere vista in tempo reale da un altro
dispositivo senza inviare normalmente il video a un server applicativo.

Vincoli deliberati:

- Android-first, `minSdk 26` per ridurre i rami di compatibilità multimediale;
- local-first, nessun account necessario per replay e salvataggio;
- nessun video caricato automaticamente;
- buffer compresso, non frame bitmap;
- una sessione attiva per volta;
- degradazione controllata su device deboli;
- signaling e trasporto media sono concetti distinti;
- un errore di rete non deve mai fermare il replay locale.

## 2. La decisione più importante

Il confine stabile del sistema non è la camera e non è WebRTC: è una sequenza
ordinata di `EncodedAccessUnit` con timestamp monotoni e metadati del codec.

```text
EncodedAccessUnit
  sessionId        UUID
  track             VIDEO | AUDIO
  codec             H264 | H265 | OPUS
  sequence          UInt64 crescente
  captureTimeUs     tempo monotono del dispositivo
  presentationUs    PTS della timeline
  flags             CONFIG | KEY_FRAME | END_OF_STREAM
  bytes              payload codificato
```

Questo consente a tre funzioni diverse di dipendere dallo stesso contratto:

- il decoder ritardato legge le unità quando diventano mature;
- il clip writer prende uno snapshot delimitato da keyframe;
- un trasporto futuro può adattarle o sostituire l'encoder senza toccare UI e
  dominio.

La release candidate implementa questa forma per il replay locale. L'integrazione
WebRTC potrà invece usare frame raw e il proprio encoder quando necessario: le
API pubbliche di WebRTC non rendono sempre conveniente iniettare H.264 già
codificato. Questa duplicazione è ammessa solo durante la condivisione e viene
isolata dietro `RealtimePublisher`.

## 3. Architettura logica

```mermaid
flowchart LR
    Camera["Camera2 capture"] --> Encoder["Hardware H.264 encoder"]
    Encoder --> Hub["Encoded stream hub"]
    Hub --> Ring["Keyframe-aware ring buffer"]
    Ring --> Scheduler["Delay scheduler"]
    Scheduler --> Decoder["Hardware decoder"]
    Decoder --> Surface["Delayed preview surface"]
    Ring --> Clip["Retroactive clip writer"]

    Camera -. "future raw frames" .-> RTC["WebRTC publisher adapter"]
    RTC --> Peer["Direct peer when reachable"]
    Discovery["QR / NSD / signaling"] --> RTC
```

### Livelli

`app/ui`
: rendering, permessi, controlli e presentazione dello stato. Non conosce
  MediaCodec né socket. È implementato in Kotlin/Jetpack Compose; un design
  system locale espone token semantici e permette di cambiare brand, modalità
  chiara/scura, tipografia e forme senza modificare i componenti.

`library`
: usa MediaStore come fonte autorevole dei clip creati dall'app. Non mantiene
  un database duplicato; su Android 8/9 indicizza i file app-specific esposti
  dal provider in sola lettura. Il player Media3 riceve direttamente la URI
  `content://` e non crea copie temporanee.

`core/session`
: macchina a stati, configurazione della sessione, comandi e porte. È testabile
  senza camera.

`media/local`
: Camera2, encoder, ring buffer, scheduler, decoder e MediaMuxer.

`connectivity/discovery`
: pairing tramite QR, Network Service Discovery in LAN e signaling remoto.

`connectivity/transport`
: `RealtimePublisher` e `RealtimeViewer`, inizialmente stub; WebRTC in una fase
  successiva.

Nella v1 le directory sono package nello stesso modulo per velocizzare il
primo ciclo. Se la condivisione verrà implementata, i package diventeranno
moduli Gradle separati (`core`, `media-android`, `transport-webrtc`, `app`).
Il confine Kotlin/Java è intenzionale: UI e nuova logica applicativa sono in
Kotlin, mentre la pipeline Camera2/MediaCodec già verificata resta Java dietro
porte stabili. Non esiste dipendenza della pipeline da Compose.

## 4. Pipeline locale

### Capture e codifica

- Camera2 scrive direttamente sulla input `Surface` di MediaCodec: niente copie
  CPU dei frame.
- AVC/H.264 hardware con quality ladder 720p/30 → 640×480/20, selezionata
  intersecando i profili dichiarati da Camera2 e MediaCodec.
- keyframe ogni 1–2 secondi: aumenta leggermente il bitrate ma limita il tratto
  da scartare quando si salva o si entra nella timeline.
- PTS e ritardo usano `elapsedRealtimeNanos`, non l'orologio civile.

### Ring buffer

Le unità sono conservate in RAM come byte compressi. Il buffer ha due limiti:

- limite temporale: `delay + preRoll + safetyMargin`;
- limite in byte: derivato dal profilo e comunque hard-capped.

Stima per 720p a 2,5 Mbit/s:

```text
30 secondi × 2,5 Mbit/s ÷ 8 = circa 9,4 MiB
```

Con overhead e picchi si può riservare un tetto di 20–24 MiB. Se viene superato,
si elimina un intero GOP vecchio e non una singola unità casuale. Così ogni
snapshot decodificabile comincia da un keyframe.

### Riproduzione ritardata

Una AU diventa riproducibile quando:

```text
monotonicNowUs >= captureTimeUs + selectedDelayUs
```

Lo scheduler non usa un `sleep(delay)` per frame: mantiene una priority queue e
si risveglia sul prossimo deadline, così un cambio del ritardo non crea migliaia
di timer. Se l'app è in ritardo, scarta frame non-key fino a recuperare, invece
di accumulare latenza senza limite.

### Cambio del ritardo

- aumento: il decoder può attendere finché la nuova finestra matura;
- diminuzione: il decoder viene riavviato dal keyframe precedente alla nuova
  posizione;
- UI: mostra brevemente `Risincronizzazione`, non una preview congelata senza
  spiegazione.

### Salvataggio retroattivo

Il comando implementato nell'MVP è `SaveClip(before=10s, after=0s)`:

1. acquisisce uno snapshot immutabile degli indici del ring;
2. trova il keyframe precedente al limite iniziale;
3. usa le unità già presenti fino all'istante del comando;
4. riscrive i PTS partendo da zero;
5. muxa in MP4 su MediaStore (`Movies/ReplayCoach`) da Android 10, oppure nello
   storage specifico dell'app su Android 8/9;
6. non blocca encoder, decoder o publisher.

## 5. Condivisione P2P senza server video

“Senza server video” ha tre livelli operativi diversi.

### Modalità A — stessa LAN, zero infrastruttura

- discovery con Android NSD/mDNS;
- pairing tramite QR contenente session ID, endpoint, fingerprint e secret
  monouso;
- connessione diretta tra IP locali;
- media cifrato con DTLS-SRTP/WebRTC;
- nessun servizio internet necessario.

È la modalità più affidabile per palestra, campo e rete Wi-Fi condivisa. Se non
c'è router, una persona può creare un hotspot; il video resta tra i dispositivi.

### Modalità B — Internet direct-only

- signaling via piccolo servizio HTTPS/WebSocket oppure offer/answer scambiati
  fuori banda come QR/link;
- STUN per scoprire gli indirizzi pubblici;
- tentativo ICE con sole candidate host/server-reflexive;
- nessun TURN: se il NAT non permette il collegamento, la sessione fallisce con
  un messaggio chiaro.

STUN e signaling trasportano metadati, non il video.

### Modalità C — Internet affidabile futura

- stessi signaling e WebRTC;
- TURN opzionale come ultima risorsa;
- quando TURN è usato, il media è cifrato end-to-end a livello WebRTC ma passa
  attraverso il relay. Non è più corretto dichiarare “nessun server per il
  video”. L'UI deve mostrare `Diretto` oppure `Relay`.

Non è tecnicamente possibile garantire una connessione P2P remota per ogni
utente senza un relay: CGNAT e NAT simmetrici bloccano una parte dei tentativi.
Il prodotto deve scegliere trasparenza e fallback esplicito, non nascondere
questa proprietà della rete.

## 6. Scelta WebRTC contro protocollo proprietario

Per Internet sceglierei WebRTC perché fornisce già:

- ICE/STUN/TURN;
- DTLS-SRTP;
- congestion control e pacing;
- jitter buffer, NACK e keyframe request;
- adattamento di bitrate e risoluzione;
- statistiche di qualità standard.

Un RTP/QUIC proprietario è accettabile solo per la modalità LAN e per un primo
esperimento. Renderlo sicuro e robusto su rete mobile replicherebbe una parte
considerevole di WebRTC.

L'interfaccia prevista è intenzionalmente indipendente:

```kotlin
interface RealtimePublisher {
    val state: StateFlow<PublishState>
    suspend fun start(config: PublishConfig)
    suspend fun stop()
    fun attach(source: VideoFrameSource)
}
```

La UI vede solo `PublishState`; il replay locale non dipende dall'implementazione.

## 7. Signaling minimo futuro

Il signaling non deve diventare un backend applicativo. Conserva sessioni
effimere con TTL breve e inoltra messaggi opachi:

```json
{
  "protocol": 1,
  "sessionId": "uuid",
  "senderId": "random-per-session",
  "type": "offer|answer|ice|leave",
  "payload": "opaque-encrypted-message",
  "expiresAt": 1786741200
}
```

Proprietà:

- nessun account obbligatorio;
- codice di pairing ad alta entropia, non PIN a quattro cifre da solo;
- TTL indicativo di 10 minuti per il pairing;
- rate limiting per IP/sessione;
- messaggi di signaling cifrabili con una chiave presente nel QR;
- nessun SDP o indirizzo conservato dopo la scadenza;
- metriche aggregate senza session ID persistente.

## 8. Macchina a stati

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> RequestingPermission: Start
    RequestingPermission --> Starting: Granted
    RequestingPermission --> Error: Denied
    Starting --> Buffering: Codec ready
    Buffering --> Replaying: Delay window mature
    Replaying --> Rebuffering: Delay/profile change
    Rebuffering --> Replaying: Keyframe decoded
    Replaying --> SavingClip: Save command
    SavingClip --> Replaying: Snapshot queued
    Replaying --> Stopping: Stop
    Error --> Idle: Reset
    Stopping --> Idle: Resources released
```

La pubblicazione è una regione di stato parallela (`Offline`, `Pairing`,
`Connecting`, `Direct`, `Relayed`, `Failed`) e non modifica lo stato locale.

## 9. Audio

Nel primo prodotto terrei l'audio disattivato per default:

- un replay ritardato dagli altoparlanti genera feedback acustico;
- lo sport training spesso richiede soprattutto il gesto;
- audio e video aggiungono sincronizzazione e permesso microfono.

Per la condivisione remota, audio Opus opzionale. Per il replay locale si usa
solo con cuffie o output remoto, con echo cancellation esplicitamente testata.

## 10. Sicurezza e privacy

- camera attiva solo con Activity visibile nel primo rilascio;
- indicatore persistente di sessione e pulsante stop sempre disponibile;
- clip salvati solo dopo azione esplicita;
- cache temporanea in RAM; eventuali segmenti su disco cifrati e auto-eliminati;
- fingerprint del peer mostrabile prima del collegamento;
- token di pairing monouso;
- nessuna enumerazione pubblica delle sessioni;
- analytics separati dal media e disattivabili;
- niente ads nella schermata camera o durante pairing/replay.

## 11. Failure mode e risposta

| Evento | Risposta del sistema |
|---|---|
| Encoder hardware non disponibile | prova profilo inferiore; poi errore esplicito |
| Thermal throttling | riduce FPS, poi risoluzione; conserva il ritardo |
| Memoria sotto pressione | riduce buffer massimo/GOP vecchi; non usa bitmap |
| Decoder resta indietro | drop fino al prossimo keyframe |
| Camera interrotta da chiamata | transizione a `Error/Paused`, rilascio ordinato |
| Peer lento | WebRTC adatta bitrate; mai rallentare il replay locale |
| Cambio rete | ICE restart; buffer locale continua |
| Direct P2P impossibile | fallimento direct-only o consenso esplicito al relay |
| App in background | stop camera nel MVP; foreground service solo se motivato |

## 12. Osservabilità senza raccogliere video

Metriche locali/esportabili:

- tempo di apertura camera;
- FPS acquisiti, codificati, decodificati e scartati;
- latenza target e latenza effettiva p50/p95;
- bitrate, dimensione buffer e uso memoria;
- temperatura/thermal status;
- tipo di collegamento `LAN/direct/relay`;
- RTT, packet loss e jitter da WebRTC stats.

Nessun frame, nome rete, IP completo o identificatore persistente deve entrare
nei log diagnostici standard.

## 13. Piano incrementale

### Fase 0 — prototipo

- camera → encoder H.264 → ring → decoder → Surface;
- ritardo locale selezionabile;
- state machine e interfacce per clip e realtime;
- zero dipendenze multimediali esterne.

Completata.

### Fase 1 — MVP robusto

- 720p/30 e fallback automatici (implementato);
- salvataggio retroattivo MP4 (implementato);
- rotazione e mirroring corretti via pipeline GPU;
- test su almeno un Qualcomm, Exynos/Pixel e device economico;
- benchmark termico da 30 minuti.

Release candidate pronta; restano bloccanti i tre punti di verifica hardware e
la firma upload descritti in `RELEASE_CHECKLIST.md`.

### Fase 2 — P2P LAN

- WebRTC o trasporto sperimentale LAN dietro le stesse porte;
- QR + NSD;
- viewer Android/web;
- autenticazione e cifratura verificate.

### Fase 3 — Internet direct-only

- signaling effimero;
- STUN, ICE restart e metriche di successo;
- UI trasparente sul fallimento P2P.

### Fase 4 — affidabilità opzionale

- TURN opt-in;
- indicatore direct/relay;
- controllo remoto, bitrate adattivo e più viewer con limiti espliciti.

## 14. Decisioni rimandate intenzionalmente

- libreria WebRTC e strategia di aggiornamento;
- signaling self-hosted o servizio gestito;
- supporto iOS/web;
- E2EE aggiuntiva sopra SRTP per relay non fidato;
- più viewer: mesh P2P aumenta upload linearmente, quindi oltre 2–3 viewer può
  richiedere SFU e cambia il vincolo “nessun server video”;
- registrazione in background;
- audio nel replay locale.

Queste decisioni non devono contaminare il core locale finché i test utenti non
dimostrano che la condivisione è realmente usata.
