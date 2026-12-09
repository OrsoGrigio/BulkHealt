# Architettura: BulkHealt (fork di Fud AI + cucina, ricettario e dispensa)

Data: 2026-12-09. Base: ramo `fork/cleanup`. Fonti: `replica/recon.md`, `replica/features.csv`.

## Decisione di fondo

Niente backend. Tutto sta sul telefono, come già fa Fud AI: è gratis da tenere in piedi, non
richiede account né GDPR lato server, e l'AI on-device (Gemma) o la chiave dell'utente bastano.
Il prezzo: niente sincronizzazione fra dispositivi (c'è il backup su Google Drive dell'app
originale, da estendere) e niente ricette "della community".

## Stack

| strato | scelta | perché |
| --- | --- | --- |
| app | Kotlin + Jetpack Compose (esistente) | è il fork; si aggiunge, non si riscrive |
| dati esistenti | DataStore + JSON (esistente) | diario, profilo, allergie, peso restano dove sono: toccarli rompe i merge con l'originale |
| dati nuovi | **Room su SQLite**, con KSP | servono join e filtri (ricetta x dispensa x esclusioni): con JSON in DataStore andrebbe tutto caricato in memoria |
| lavori in background | WorkManager (già nel progetto) | l'estrazione AI di una ricetta deve sopravvivere alla chiusura dell'app |
| AI | `AiProvider` esistente: Gemma on-device o chiave dell'utente | stesso selettore delle foto pasto; nessun costo per te |
| web | OkHttp esistente | solo per pagine di siti di ricette (schema.org `Recipe`) |
| immagini | cartella privata dell'app, come le foto pasto | stesso meccanismo di backup |
| backup | archivio Drive esistente (`CloudBackupArchive`) + export JSON del db | vedi "Le parti che mordono" |
| codice | pacchetto nuovo `com.apoorvdarshan.calorietracker.kitchen` | separato dal codice originale: i merge futuri non creano conflitti |

## Schema

Tabelle: **10** (`ingredient`, `ingredient_alias`, `food_dislike`, `recipe`, `recipe_ingredient`,
`recipe_step`, `recipe_tag`, `recipe_cook_log`, `pantry_item`, `import_job`).
SQL completo in `replica/schema.sql`.

Accesso: sandbox dell'app, nessun utente multiplo, nessun controllo per riga.

Riuso dall'originale, invece di duplicare:

- **Allergie**: `UserProfile.allergenSensitivities` (già esistente) + `CanonicalFoodAllergens`
  (14 allergeni UE, nomi in 19 lingue) + `AllergenAnalysis` (confronto deterministico). Una sola
  lista: quella che già protegge foto, etichette e barcode protegge anche le ricette.
- **Diario**: una ricetta cucinata diventa un normale `FoodEntry` con i suoi `MealIngredient`;
  Room tiene solo il collegamento (`recipe_cook_log`).
- **Obiettivo**: `WeightGoal` (perdere / mantenere / aumentare) esistente. "Tonificare" arriva in
  fase 4 come obiettivo proteico sopra `MAINTAIN`, non come quarto valore dell'enum (cambiarlo
  tocca onboarding, piani e calcoli dell'originale).

Regole che il database deve garantire, e dove:

| regola | dove |
| --- | --- |
| stesso reel condiviso due volte = stessa ricetta | ricerca su `source_url` normalizzato nella transazione di inserimento |
| una riga di dispensa per ingrediente | PK `pantry_item.ingredient_id` |
| un "non mi piace" per ingrediente o categoria | UNIQUE `food_dislike.target_key` |
| cancellando una ricetta spariscono ingredienti, passi, tag, storico | FK `on delete cascade` |
| cancellando un ingrediente dal dizionario le ricette restano | FK `recipe_ingredient.ingredient_id on delete set null` -> torna "non riconosciuto" |
| ordine degli ingredienti stabile | UNIQUE `(recipe_id, position)` |

## Flussi e interfacce

Non ci sono route HTTP: le "API" sono gli ingressi Android e le funzioni dei repository.

### F1. Profilo alimentare

| ingresso | fa | input | output |
| --- | --- | --- | --- |
| Impostazioni > Profilo alimentare | lista a spunta allergeni (14 UE) + campo libero | id allergene | `UserProfile.allergenSensitivities` (esistente) |
| stessa schermata, sezione "Non mi piace" | cerca ingrediente o categoria | ingrediente/categoria, avoid/never | `FoodDislikeRepository.add/remove` |
| avviso fisso | "L'AI può sbagliare: controlla sempre le etichette" | | testo, nessun dato |

### F2. Import ricetta da condivisione (fase 2, la prima da costruire)

| ingresso | fa | input | output |
| --- | --- | --- | --- |
| `ShareImportActivity` con `ACTION_SEND` `text/plain` | link o testo da Instagram, TikTok, YouTube, browser, Note | `EXTRA_TEXT`, pacchetto di origine | `import_job` in coda |
| stessa, `ACTION_SEND` / `SEND_MULTIPLE` `image/*` | screenshot della ricetta | URI immagini -> copiate nella cartella privata | `import_job` in coda |
| `RecipeImportWorker` (WorkManager, rete facoltativa) | sceglie la strada: sito con JSON-LD `Recipe` -> parser; testo -> AI; immagini -> AI visione | `import_job.id` | `recipe` in `draft` + `needs_review`, oppure `failed` con `error_code` |
| schermata Revisione import | l'utente corregge titolo, porzioni, ingredienti abbinati | bozza | `recipe.status = ready` |
| `RecipeRepository.importFromShare` | deduplica su `source_url` | | ricetta nuova o esistente |

Strade per sorgente (cosa arriva davvero con la condivisione):

| sorgente | cosa arriva | strada |
| --- | --- | --- |
| sito di ricette (GialloZafferano, blog) | link | si scarica la pagina e si legge `schema.org/Recipe`: preciso, senza AI per la struttura |
| Instagram, TikTok | [Probabile] **solo il link**, senza didascalia | non si scarica la pagina (termini Meta/TikTok). L'app chiede: "copia la didascalia o fai uno screenshot", e salva comunque il link al creator |
| YouTube | link | stesso piano B; in futuro descrizione via YouTube Data API ufficiale con chiave dell'utente |
| testo copiato, Note, WhatsApp | testo | AI estrae direttamente |
| screenshot | immagini | AI visione (Gemma E4B/E2B legge testo nelle immagini; qualità da verificare nel test) |

### F3. Ricettario

| funzione | fa |
| --- | --- |
| `RecipeDao.list(filter)` | per tag, preferiti, calorie per porzione, testo nel titolo (`LIKE`) |
| `RecipeDao.byIngredient(ids)` | ricette che contengono tutti gli ingredienti scelti |
| `RecipeRepository.recomputeNutrition(id)` | ricalcola calorie/macro per porzione dagli ingredienti, allergeni, `has_unmatched` |

### F4. Cosa cucino stasera (fase 3)

| funzione | fa |
| --- | --- |
| `RecipeDao.cookable(today, freshSince, maxMissing)` | query in `schema.sql`: ricette ordinate per ingredienti mancanti |
| `KitchenFilter.apply(list, profile, dislikes, kcalLeft)` in Kotlin | toglie le ricette con allergeni del profilo, nasconde i `never`, mette in fondo gli `avoid`, segna "allergeni non verificabili" se `has_unmatched`, filtra per calorie rimaste oggi |
| `PantryRepository.confirm(ingredients, today)` | "oggi ho questi": aggiorna `last_confirmed_on` |
| `FridgePhotoWorker` | foto del frigo -> AI -> lista ingredienti proposti da confermare (mai aggiunti senza conferma) |

### F5. Cucina e registra

| funzione | fa |
| --- | --- |
| `RecipeRepository.logToDiary(id, servings, meal)` | crea un `FoodEntry` (DataStore, flusso esistente, anche Health Connect) + `recipe_cook_log`, aggiorna `times_cooked` |

Lavori in background: `RecipeImportWorker` (a richiesta, al massimo 3 tentativi con attesa
crescente), `FridgePhotoWorker` (a richiesta). Niente lavori periodici.

## Le parti che mordono

- **Abbinare gli ingredienti** (il rischio più grosso). "2 spicchi d'aglio", "aglio tritato" e
  "garlic" devono diventare lo stesso ingrediente, altrimenti dispensa ed esclusioni non
  funzionano. Piano: dizionario iniziale di ~300 ingredienti italiani con sinonimi e plurali;
  l'AI propone l'abbinamento, l'utente conferma nella revisione; ciò che non si abbina resta
  `ingredient_id = null` e la ricetta mostra "allergeni non verificabili".
- **Allergie**. Mai dire "adatta agli allergici". Esclusione rigida se un ingrediente abbinato
  ha l'allergene; avviso se ci sono ingredienti non abbinati; il testo grezzo viene comunque
  confrontato con `AllergenAnalysis.mentionsAny`. Un test per ogni allergene UE.
- **Instagram non manda la didascalia** [Probabile]. La funzione "condividi il reel e la ricetta
  si salva da sola" non si può avere rispettando i termini. Il flusso reale è link + screenshot o
  didascalia copiata: va detto chiaramente nell'interfaccia, non nascosto.
- **Qualità dell'AI on-device** nell'estrarre una ricetta da uno screenshot: da misurare col test
  che stai facendo. Se E2B/E4B non basta, l'import resta l'unico punto dove suggerire la chiave
  personale.
- **Unità e grammi**. "1 cucchiaio", "q.b.", "1 tazza": conversione per ingrediente
  (`grams_per_unit`, densità). Dove non si sa, le calorie restano stima AI (`nutrition_basis`).
- **Backup**. Il backup su Drive dell'originale salva un JSON e le foto, non i file Room: senza
  intervento il ricettario **non viene salvato**. Aggiungere al `CloudBackupArchive` un export
  JSON del database (versionato) e il ripristino; anche "cancella tutti i dati" deve svuotarlo.
- **Migrazioni Room**. `exportSchema = true`, schemi nel repository, test di migrazione, mai
  `fallbackToDestructiveMigration`: perdere il ricettario di qualcuno è il peggior bug possibile.
- **Chiusura dell'app durante l'import**: WorkManager + `import_job` persistente.
- **Duplicati**: link con parametri di tracciamento diversi (`?igsh=`, `utm_`) vanno normalizzati.
- **Giorni e fusi orari**: dispensa e "oggi" usano il giorno locale (`YYYY-MM-DD`), istanti in UTC.
- **Merge con l'originale**: tutto il nuovo codice in `kitchen/`, l'unico punto di contatto col
  codice esistente sono 3 file (manifest per lo share, navigazione, backup).

## Ordine di costruzione

1. **Fetta verticale** (brutta ma completa): condividi un testo di ricetta -> import con AI ->
   revisione -> ricetta salvata -> "registra nel diario" -> la vedi nel diario e in Health Connect.
   Tabelle: `recipe`, `recipe_ingredient`, `recipe_step`, `import_job`, `recipe_cook_log`,
   `ingredient` (vuota + inserimento dall'AI). Ingressi: `ShareImportActivity`,
   `RecipeImportWorker`, schermata revisione, dettaglio ricetta.
2. **Indispensabili** (`must` in `features.csv`): import da screenshot e da sito, ricettario con
   ricerca per ingrediente, calorie per porzione, profilo alimentare (allergie a spunta + non mi
   piace), dispensa, "cosa cucino stasera", backup del database.
3. **Utili** (`should`): foto del frigo, abbinamento con tolleranza e sostituzioni, filtro per
   calorie rimaste, obiettivo "tonificare", proposte di pasti equilibrati.
4. **Facoltative** (`could`): piano settimanale e lista della spesa, import dall'audio dei reel
   (solo dopo aver deciso sui termini Meta).

Prossimo passo: la fetta verticale. Il design (`/replica-design`) può aspettare: si riusano i
componenti Compose dell'app originale finché la funzione non dimostra di valere.
