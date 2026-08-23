# ReplayCoach — decisione backend per la v1

## Decisione

La versione 1.0 non usa un backend e non dichiara il permesso Android
`INTERNET`. Camera, buffer, replay ed export MP4 funzionano interamente sul
dispositivo.

Un server nella v1 aggiungerebbe una dipendenza operativa senza risolvere un
problema dell'utente. Inoltre indebolirebbe una promessa semplice e verificabile:
il processo Android non ha il permesso di inviare il video in rete.

## Quando introdurlo

Il primo backend sarà aggiunto insieme alla condivisione live via Internet e
avrà un solo compito: signaling WebRTC effimero. Non memorizzerà né transcoderà
video.

Contratto minimo previsto:

- `POST /v1/sessions`: crea una stanza casuale con TTL di 10 minuti;
- `WebSocket /v1/sessions/{id}`: inoltra offer, answer e candidate ICE;
- payload cifrato con una chiave contenuta nel QR/link di pairing;
- rate limit per IP e stanza;
- nessun account e nessun log del contenuto SDP;
- STUN per il direct path; TURN solo come opzione dichiarata `Relay`.

## Cose che non giustificano ancora un server

- feature flags: la v1 ha una superficie funzionale piccola;
- analytics: prima servono consenso, finalità e metriche azionabili;
- lista clip: è locale e può essere ricostruita da MediaStore;
- pubblicità durante la camera: peggiora l'uso e introduce tracking nel flusso
  principale. Un eventuale annuncio va mostrato fuori dalla sessione.
