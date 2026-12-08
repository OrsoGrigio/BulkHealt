# Recon map: app conta calorie con AI (Android)

Riferimenti: YAZIO (`com.yazio.android`), Foodvisor (`io.foodvisor.foodvisor`),
BitePal (`com.pookies.food.ai`), MyFitnessPal (`com.myfitnesspal.android`).
Scope: diario pasti con quattro modi di inserimento (foto AI, codice a barre, ricerca, voce/testo),
obiettivi calorie e macro, peso, acqua, ponte Health Connect con bulkprogram.
Per: app pubblica su Google Play, con lo stesso sviluppatore di bulkprogram. Si parte "pronti per la pubblicazione".
Data: 2026-12-07.

> Analisi clean-room: funzioni e flussi, ricavati solo da fonti pubbliche (schede Play Store,
> centri assistenza, articoli di confronto). Non sono stati usati account, codice o API private.
> Gli screenshot degli originali restano link di riferimento: non vanno mai nell'app.

## Fonti

| # | fonte | URL | note |
| --- | --- | --- | --- |
| 1 | scheda Play YAZIO | https://play.google.com/store/apps/details?id=com.yazio.android&hl=it | 4,5★, 887K recensioni, 50M+ download, 24 screenshot |
| 2 | scheda Play Foodvisor | https://play.google.com/store/apps/details?id=io.foodvisor.foodvisor&hl=it | 4,7★, 224K recensioni, 10M+, 29 screenshot + trailer |
| 3 | scheda Play BitePal | https://play.google.com/store/apps/details?id=com.pookies.food.ai&hl=it | 4,6★, 480K recensioni, 5M+, 8 screenshot |
| 4 | scheda Play MyFitnessPal | https://play.google.com/store/apps/details?id=com.myfitnesspal.android&hl=it | 4,4★, 2,92M recensioni, 100M+, 10 screenshot + trailer |
| 5 | assistenza YAZIO Pro | https://help.yazio.com/hc/en-us/articles/208847005-How-does-Yazio-Pro-support-my-goals | foto AI = Pro |
| 6 | prezzi YAZIO (terzi) | https://calorix.ai/compare/yazio-pro-price/ | foto AI gratis all'inizio, poi spostata in Pro; solo pagamento anticipato |
| 7 | prezzi MyFitnessPal (terzi) | https://calorix.ai/compare/myfitnesspal-premium-price/ | barcode, Meal Scan e voce = Premium |
| 8 | barcode MFP a pagamento (terzi) | https://cibo.health/blog/myfitnesspal-barcode-scanner-paid-alternatives/ | barcode gratis fino a ottobre 2022 |
| 9 | BitePal, recensioni Trustpilot | https://www.trustpilot.com/review/bitepal.app | lamentele su addebiti e disdette |
| 10 | Health Connect, tipi di dato | https://developer.android.com/health-and-fitness/health-connect/data-types | `NutritionRecord`, `ActiveCaloriesBurnedRecord` |
| 11 | bulkprogram `mobile/src/lib/health.ts` | repo OrsoGrigio/bulkprogram | scrive già `ExerciseSession` e `ActiveCaloriesBurned` |

Prezzi delle fonti di terzi: sono pagine di concorrenti, quindi vanno ricontrollati prima del lancio.

## Cosa è a pagamento negli originali (il motivo di questa app)

| funzione | YAZIO | Foodvisor | BitePal | MyFitnessPal |
| --- | --- | --- | --- | --- |
| diario e ricerca manuale | gratis (con pubblicità) | gratis | dopo prova, abbonamento | gratis (con pubblicità) |
| codice a barre | gratis | gratis | ? | **Premium** ($79,99/anno USA) |
| foto AI | **Pro** (era gratis) | **Premium** | **abbonamento** (è il prodotto) | **Premium** (Meal Scan) |
| voce | — | gratis (dichiarato) | **abbonamento** | **Premium** |
| sync Health Connect | **Pro** | Google Fit | ? | gratis (50+ app) |
| micronutrienti | **Pro** | **Premium** | ? | parziale |
| piani pasto / ricette | **Pro** | **Premium** | ? | Premium |
| pubblicità | sì | sì | no | sì |

Schema comune: il diario manuale è gratis, **foto AI, barcode e sync stanno dietro abbonamento**.
L'abbonamento si paga quasi sempre annuale e in anticipo.

## Core loop

**Registro un pasto in pochi secondi e vedo subito quanto mi resta della giornata** (calorie e macro).
Tutto il resto (peso, acqua, ricette, digiuno) serve a farti tornare in questo loop.

## Schermate

Ricostruite dalle descrizioni e dagli screenshot pubblici. "Stati visti" = dichiarati o mostrati nelle schede.
Gli stati segnati *(da costruire)* non si vedono nelle fonti, ma l'app non funziona senza.

| ID | schermata | come ci arrivi | scopo | componenti chiave | stati |
| --- | --- | --- | --- | --- | --- |
| S01 | Benvenuto + profilo | primo avvio | sesso, età, altezza, peso, attività | stepper, input numerici, selettori | vuoto, compilato, errore *(da costruire)* |
| S02 | Obiettivo | dopo S01 | perdere / mantenere / aumentare, ritmo settimanale | card scelta, slider kg/settimana | — |
| S03 | Piano calcolato | dopo S02 | kcal giornaliere e macro proposte, modificabili | numero grande, anelli macro, "modifica" | — |
| S04 | Permessi | dopo S03 | fotocamera, notifiche, Health Connect | spiegazione + bottone di sistema | concesso, negato *(da costruire)* |
| S05 | **Oggi (diario)** | tab 1, home | kcal rimanenti, macro, pasti del giorno | anello calorie, barre macro, 4 sezioni pasto, bottone + | vuoto (giorno nuovo), parziale, superato |
| S06 | Selettore data | swipe / freccia su S05 | ieri, domani, calendario | striscia giorni, calendario | — |
| S07 | Aggiungi cibo (hub) | + su S05 o su un pasto | scegli il modo: foto, barcode, cerca, voce | barra ricerca, 3 bottoni grandi, recenti, preferiti | vuoto (primo uso), con recenti |
| S08 | **Fotocamera AI** | S07 → foto | scatta o scegli dalla galleria | mirino, scatto, galleria, flash | senza permesso, offline *(da costruire)* |
| S09 | **Risultato foto AI** | dopo S08 | elenco cibi riconosciuti con grammi stimati, correggibili | lista voci, stepper grammi, "aggiungi voce", conferma | caricamento, riconosciuto, non riconosciuto, errore rete |
| S10 | Scanner barcode | S07 → barcode | legge EAN/UPC | mirino, torcia, inserimento manuale codice | trovato, non trovato → crea prodotto |
| S11 | Ricerca alimenti | S07 → digita | cerca nel database | campo ricerca, filtri (generici/marche), risultati | vuoto, risultati, nessun risultato |
| S12 | Dettaglio alimento | da S09/S10/S11 | porzione, unità, valori, aggiungi al pasto | selettore unità (g, porzione, pezzo), quantità, tabella valori | — |
| S13 | Voce / testo libero | S07 → microfono | "pasta al pomodoro 100 g e una mela" → voci | microfono, trascrizione, lista voci come S09 | ascolto, elaborazione, errore |
| S14 | Crea alimento / ricetta / pasto | S11 "crea" o S10 non trovato | alimento personale, ricetta da ingredienti, pasto salvato | form valori per 100 g, lista ingredienti | — |
| S15 | Riepilogo giorno / nutrienti | tap su anello di S05 | macro in g e %, micronutrienti, per pasto | grafico a torta, tabella | — |
| S16 | Progressi | tab 2 | peso nel tempo, media kcal, aderenza | grafico linea, grafico barre, range 1s/1m/3m/1a | vuoto (meno di 2 pesate), pieno |
| S17 | Registra peso | da S16 o S05 | nuova pesata | input, data | — |
| S18 | Acqua | card su S05 | bicchieri del giorno | contatore +/−, obiettivo | — |
| S19 | Profilo e obiettivi | tab 3 | modifica obiettivo, macro, unità | liste impostazioni | — |
| S20 | Collegamenti (Health Connect) | S19 | permessi, cosa legge e cosa scrive | toggle per tipo di dato, stato | non installato, negato, attivo |
| S21 | Impostazioni | S19 | promemoria pasti, tema, export dati, cancella account | liste, toggle | — |
| S22 | Paywall | funzione Pro | piani e prezzo | card piani, prova gratuita | *(dipende dal modello di business)* |

Escluse dal clone (vedi in fondo): community/feed (Foodvisor, MFP), giardino gamificato (Foodvisor), forzieri e diamanti (YAZIO), procione (BitePal), corsi e coach.

## Flussi

```
F01 Primo avvio fino al piano
    S01 -> S02 -> S03 -> S04 -> S05
    clic happy path: ~10 (MFP e YAZIO ne usano molti di più, con il paywall in mezzo)
    edge: valori assurdi (peso 0, età 5), l'utente salta i permessi, cambia idea sull'obiettivo
```
```
F02 Registra un pasto con FOTO (il motivo dell'app)
    S05 -> S07 -> S08 -> S09 (correggi grammi) -> S05
    clic happy path: 4 (+, foto, scatto, conferma)
    edge: niente rete, foto buia o non di cibo, piatto misto (lasagna), più piatti in una foto,
          AI sicura ma sbagliata, porzione molto diversa dalla stima, limite giornaliero di scansioni
```
```
F03 Registra con CODICE A BARRE
    S05 -> S07 -> S10 -> S12 -> S05
    clic happy path: 4
    edge: prodotto non nel database -> S14 (crea e condividi), valori sbagliati nel database,
          prodotto venduto a pezzi ma valori per 100 g
```
```
F04 Registra con RICERCA
    S05 -> S07 -> S11 -> S12 -> S05
    clic happy path: 5 (con la tastiera)
    edge: nome italiano vs inglese, refusi, cibo sfuso (USDA/CREA) vs marca
```
```
F05 Registra con VOCE / TESTO
    S05 -> S07 -> S13 -> S09 -> S05
    clic happy path: 4
    edge: dialetti e nomi locali, quantità vaghe ("un piatto"), niente rete
```
```
F06 Ripeti un pasto (il più usato nella vita reale)
    S05 -> S07 (recenti / "copia da ieri") -> S05
    clic happy path: 2-3
    edge: pasto di ieri con voci cancellate nel frattempo
```
```
F07 Peso e progressi
    S05 o S16 -> S17 -> S16
    edge: pesata importata da Health Connect (bilancia smart) in doppio con quella manuale
```
```
F08 Ponte con bulkprogram (Health Connect)
    S20 -> permessi di sistema -> S05 mostra "bruciate con l'allenamento" e il budget aggiornato
    bulkprogram scrive ActiveCaloriesBurned + ExerciseSession (già fatto)
    l'app calorie legge ActiveCaloriesBurned e scrive NutritionRecord
    edge: Health Connect assente o vecchio, permesso negato, calorie dal telefono e dall'allenamento
          contate due volte (passi + palestra), fuso orario, record cancellati nell'altra app
```
```
F09 Modifica / cancella una voce
    S05 -> voce -> S12 (modifica grammi) o swipe per cancellare
    edge: annulla dopo la cancellazione, voce già inviata a Health Connect (va aggiornata lì)
```

## Componenti

| componente | varianti | stati | usato in |
| --- | --- | --- | --- |
| Anello calorie | grande (home), piccolo (pasto) | sotto obiettivo, vicino, superato | S03 S05 S15 |
| Barra macro | proteine, carboidrati, grassi | 0, parziale, pieno, oltre | S03 S05 S15 |
| Sezione pasto | colazione, pranzo, cena, spuntini (rinominabili?) | vuota, con voci | S05 |
| Riga alimento | normale, da AI (con livello di confidenza), da barcode | default, swipe-cancella, modifica | S05 S09 S11 |
| Stepper quantità | grammi, porzioni, pezzi | default, focus, valore non valido | S09 S12 S13 |
| Selettore unità | g, ml, porzione, pezzo, cucchiaio | — | S12 |
| Bottone azione grande | foto, barcode, voce | default, premuto, disabilitato (offline) | S07 |
| Mirino fotocamera | foto, barcode | permesso negato, caricamento | S08 S10 |
| Card impostazione con toggle | — | on, off, bloccato (permesso) | S20 S21 |
| Grafico linea / barre | peso, kcal | vuoto, dati | S16 |
| Bottom sheet | conferma, scelta pasto | aperto, chiuso | S07 S09 S12 |
| Toast con annulla | — | — | S05 F09 |
| Tab bar | 3-4 tab | attivo, inattivo | globale |

## Modello dati (dedotto)

```
UserProfile   sesso, data_nascita, altezza_cm, livello_attività, unità (metrico)
              evidenza: S01 di tutte e quattro le app | confidenza: alta

Goal          tipo (perdere | mantenere | aumentare), kg_a_settimana, kcal_giorno,
              proteine_g, carboidrati_g, grassi_g, inizio, fine?
              evidenza: S02 S03, MFP "obiettivi personali", "obiettivi macro" | confidenza: alta
              nota: storicizzato, così i giorni passati mantengono l'obiettivo che avevano

Food          id, nome, marca?, barcode?, fonte (openfoodfacts | usda | crea | utente | ai),
              id_esterno, kcal_100g, proteine, carboidrati, grassi, fibre, zuccheri, sale,
              micronutrienti (json), porzioni (json: nome, grammi)
              evidenza: S10 S11 S12, "4 milioni di voci" YAZIO, "14 milioni" MFP | confidenza: alta

DiaryEntry    id, giorno (data locale), pasto (colazione | pranzo | cena | spuntino), food_id?,
              nome_snapshot, grammi, kcal, macro (snapshot), metodo (foto | barcode | ricerca | voce | rapido),
              foto_id?, confidenza_ai?, creato_il, hc_record_id?
              evidenza: S05 S09 | confidenza: alta
              nota: i valori sono copiati nella voce, così se il cibo cambia il diario passato non cambia

PhotoScan     id, uri_locale, stato (in_attesa | fatto | errore), risposta_ai (json), modello, creato_il
              evidenza: S08 S09 | confidenza: media (struttura interna dedotta)

Recipe / SavedMeal   id, nome, porzioni, ingredienti (food_id, grammi)
              evidenza: S14, "salva ricette e pasti" MFP e Foodvisor | confidenza: alta

WeightLog     id, data, kg, fonte (manuale | health_connect)
WaterLog      id, giorno, ml
ActivityDay   giorno, kcal_attive (da Health Connect), passi?  -> cache in lettura, mai la fonte di verità
              evidenza: S16 S18, sync Health Connect | confidenza: alta
```

Relazioni: User 1-n Goal (storico), Day 1-n DiaryEntry, DiaryEntry n-1 Food, Recipe 1-n ingredienti -> Food,
PhotoScan 1-n DiaryEntry.

## Matrice funzioni

Vedi `features.csv`. Must: 21, should: 14, could: 9, skip: 8.

## Cosa non si può (o non conviene) copiare

- **Il database alimenti degli originali** (14M voci MFP, 4M YAZIO): è dato loro, in buona parte inserito dagli utenti.
  Si sostituisce con **Open Food Facts** (barcode, licenza ODbL: va citato, e le modifiche al database vanno condivise),
  **USDA FoodData Central** (pubblico dominio) e **tabelle CREA** (alimenti italiani: licenza da verificare prima di includerle nell'app).
- **Il loro modello di riconoscimento foto**: non si copia. Si usa un modello di visione generico via API (Claude, Gemini...).
  Questo vuol dire un **costo per foto** e un **server obbligatorio** se l'app è pubblica: la chiave API non può stare nell'APK.
- **Ricette editoriali** (3.500+ YAZIO): contenuto loro. Al massimo ricette dell'utente.
- **Community, feed, amici**: è la rete di utenti, non una funzione. Fuori scope.
- **Gamification** (seme/giardino Foodvisor, forzieri e diamanti YAZIO, procione BitePal): è il loro marchio,
  e le recensioni italiane la indicano come il motivo per cui la gente se ne va.
- **Piani dietetici "da esperti" e consigli medici**: rischio regolatorio (indicazioni sanitarie). Restano calcoli, non prescrizioni.
- **Nomi, loghi, colori, testi e screenshot** delle quattro app.

## Dimensioni

Schermate 22, flussi 9, entità 9.
Parti difficili:
1. **Foto AI**: qualità della stima delle porzioni, costi API, server proxy con limiti per utente (se pubblica).
2. **Database alimenti in italiano**: Open Food Facts è ottimo sui prodotti confezionati e scarso su "pasta al ragù della nonna".
   La ricerca nei nomi italiani è il punto in cui le app gratuite perdono.
3. **Ponte Health Connect**: niente conteggi doppi (passi + palestra), aggiornare o cancellare `NutritionRecord`
   quando l'utente modifica una voce, gestire i permessi negati.
4. *(Se pubblica)* account e backup, abbonamento o limiti gratuiti per coprire il costo delle foto, privacy GDPR su dati sanitari.

Dimensione: **M** (qualche settimana) per la versione personale, solo sul telefono, con chiave API dell'utente.
**L** per una versione pubblicabile con server, limiti per utente e pagamenti.

## Alternative open source (controllate il 2026-12-08)

| progetto | licenza | piattaforma | foto AI | barcode | Health Connect | note |
| --- | --- | --- | --- | --- | --- | --- |
| [Fud AI](https://github.com/apoorvdarshan/fud-ai) | MIT | Android (Kotlin/Compose) + iOS | sì, chiave propria gratis; abbonamento ospitato opzionale | sì (Open Food Facts) | sì, opzionale | voce, testo, multi-foto, coach AI, acqua, digiuno, **anche allenamenti**; 3.500 commit, molto attivo; 19 lingue |
| [alexandrslesarenko/calorie](https://github.com/alexandrslesarenko/calorie) | da verificare | Android | sì (Claude Haiku o Gemini, chiave propria) | sì | sì (legge l'attività) | cache delle risposte, "pesato da cotto", obiettivo storicizzato, italiano incluso |
| [Nut AI](https://github.com/Blueturboguy07/nut-ai) | da verificare | iOS + Android (React Native/Expo) | sì, con intervallo di incertezza | ? | ? | DB USDA incluso; chiave propria, nessun server |
| [OpenNutriTracker](https://github.com/simonoppowa/OpenNutriTracker) | GPLv3 | Android + iOS (Flutter) | no | sì | ? | OFF + USDA + BLS tedesco; il più popolare su AlternativeTo |
| [Waistline](https://github.com/davidhealey/waistline) | GPLv3 | Android | no | sì | ? | su F-Droid |

Conclusione: la foto AI "senza abbonamento" esiste già open source. Il modello che funziona è
**chiave API dell'utente** (gratis per lo sviluppatore) + **servizio ospitato a pagamento** opzionale (Fud AI).

## Base scelta: fork di Fud AI (decisione 2026-12-08)

Repository: OrsoGrigio/BulkHealt, fork di apoorvdarshan/fud-ai (MIT, copyright Apoorv Darshan: la nota va mantenuta).
Si lavora solo sull'app **Android** (`android/`, Kotlin + Jetpack Compose). La cartella `ios/` resta ferma.

Cosa c'è già (letto dal codice, 521 file Kotlin):
- inserimento con foto, multi-foto, barcode (ML Kit + Open Food Facts), testo, voce (anche on-device)
- AI con chiave dell'utente (BYOK) e modelli on-device (LiteRT)
- Health Connect: scrive `NutritionRecord`, `HydrationRecord`, `WeightRecord`, `BodyFatRecord`; legge `ActiveCaloriesBurnedRecord`, `TotalCaloriesBurnedRecord`, `ExerciseSessionRecord`
- peso, grasso corporeo, acqua, digiuno, widget, backup, export, coach AI

Da togliere o sostituire prima di pubblicare:
- **marchio**: nome "Fud AI", `applicationId` `com.apoorvdarshan.calorietracker`, icona (fornita dall'autore, non coperta da licenza chiara), mascotte
- **servizi dell'autore**: `https://fud-ai.app/api/hosted-ai/v1` (AI ospitata), `https://fud-ai.app/api/challenge/v1` (sfida settimanale), link a privacy e termini di fud-ai.app, condivisione pasti (`MealShare`)
- **pagamenti RevenueCat** e tip jar collegati ai prodotti dell'autore
- **sezione allenamenti** (16 file `workouts`, illustrazioni scaricate dal CDN dell'autore): la fa già bulkprogram
- verificare `THIRD_PARTY_NOTICES.md` e `ASSET_CREDITS.md` per ogni asset che resta

Limite tecnico importante: i dati sono salvati in **DataStore Preferences come JSON** (`PreferencesStore`, `FoodRepository`),
non in un database. Va bene per un diario, non per ricettario, dispensa e ricerca per ingredienti:
le nuove funzioni vanno su **Room (SQLite)**, senza migrare subito il diario esistente.

## Nuove funzioni (richiesta 2026-12-08), in fasi

1. **Profilo alimentare**: cibi che non piacciono (evitati quando possibile) e **allergie/intolleranze** (escluse sempre,
   con avviso che l'AI può sbagliare e che le etichette vanno controllate). Obiettivo: perdere, mantenere, aumentare, tonificare.
2. **Ricettario personale con import da condivisione**: share intent Android da Instagram, YouTube, TikTok, browser;
   link + testo o screenshot -> l'AI estrae titolo, ingredienti con dosi, passaggi, porzioni e calorie; link al creator conservato.
   Siti web: schema.org `Recipe` quando c'è. Reel con ricetta solo nell'audio: zona grigia rispetto ai termini di Meta, da decidere prima della pubblicazione;
   piano B sempre disponibile: screenshot o testo copiato.
3. **"Cosa cucino stasera"**: ricettario x ingredienti disponibili x esclusioni x calorie rimaste nel giorno.
   Dispensa leggera: ingredienti a lunga conservazione salvati; freschi spuntati o fotografati al momento.
   Corrispondenza con tolleranza ("manca 1 ingrediente", sostituzioni).
4. **Proposte di pasti equilibrati e piano settimanale** per obiettivo, con lista della spesa.

Partire da 2 e 3: risolvono il caso d'uso principale e sono il motivo per sceglierla rispetto ad altre app.
Concorrenti per le singole funzioni: Deglaze, Honeydew, ReciMe, Flavorish (ricette da reel), Samsung Food (ricettario, piani, preferenze).
