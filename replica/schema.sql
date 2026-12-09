-- BulkHealt: database locale (Room su SQLite) per cucina, ricettario e dispensa.
-- Versione 1 nel codice (KitchenDatabase): ingredient, recipe, recipe_ingredient, recipe_step,
-- recipe_cook_log, import_job. Le altre tabelle qui sotto (alias, dislike, tag, dispensa)
-- arrivano con le migrazioni successive. Schema esatto generato da Room: android/app/schemas/. Room genera queste tabelle dalle @Entity in
-- com.apoorvdarshan.calorietracker.kitchen.data; questo file è il riferimento leggibile.
--
-- Regole valide per tutte le tabelle:
--   * id TEXT = UUID v4 generato in Kotlin (come FoodEntry): niente collisioni se un domani
--     si uniscono due backup o si sincronizza fra dispositivi.
--   * *_at INTEGER = istante in millisecondi epoch UTC.
--   * *_on TEXT    = giorno locale 'YYYY-MM-DD' (per "oggi", scadenze, conferme dispensa).
--   * Niente user_id: il database sta sul telefono di una sola persona. L'accesso è quello
--     del sandbox dell'app; non esiste un server.
--   * CHECK e indici parziali (where ...) qui sotto descrivono le regole, ma Room non li crea:
--     i valori ammessi sono enum Kotlin con TypeConverter, i controlli numerici stanno nei
--     repository. Gli unici vincoli che il database impone davvero sono PK, FK, UNIQUE e NOT NULL.
--   * Diario, profilo e allergie NON stanno qui: restano in DataStore dove l'app originale
--     li tiene già (UserProfile.allergenSensitivities, FoodEntry). Qui solo dati nuovi.

PRAGMA foreign_keys = ON;  -- Room lo attiva per le connessioni che apre

-- ---------------------------------------------------------------------------
-- Dizionario ingredienti: il cuore del confronto ricetta <-> dispensa <-> esclusioni.
-- ---------------------------------------------------------------------------
create table ingredient (
  id              text primary key not null,
  name            text not null,                 -- nome mostrato, nella lingua dell'utente ("Pomodoro")
  normalized_name text not null,                 -- minuscolo, senza accenti, singolare ("pomodoro")
  category        text not null default 'other'
    check (category in ('vegetable','fruit','meat','fish','dairy','egg','grain','legume',
                        'nut_seed','fat_oil','spice_herb','condiment','sweet','drink','other')),
  shelf           text not null default 'pantry'
    check (shelf in ('fresh','pantry','frozen')),  -- dove vive di solito: decide se "resta" in dispensa
  is_basic        integer not null default 0 check (is_basic in (0,1)),
                                                   -- sale, pepe, acqua, olio: mai contati come "mancanti"
  allergens       text not null default '[]',      -- JSON di id CanonicalFoodAllergens (es. ["milk"])
  kcal_100g       real check (kcal_100g is null or kcal_100g >= 0),
  protein_100g    real check (protein_100g is null or protein_100g >= 0),
  carbs_100g      real check (carbs_100g is null or carbs_100g >= 0),
  fat_100g        real check (fat_100g is null or fat_100g >= 0),
  grams_per_unit  real check (grams_per_unit is null or grams_per_unit > 0),
                                                   -- peso medio di "1 pezzo" (uovo 60 g, spicchio 5 g)
  source          text not null default 'seed'
    check (source in ('seed','ai','user','openfoodfacts')),
  created_at      integer not null,
  updated_at      integer not null
);
create unique index ingredient_normalized_name on ingredient (normalized_name);
create index ingredient_category on ingredient (category);

-- Sinonimi e plurali: "pomodori", "pomodorini", "pelati" -> pomodoro.
create table ingredient_alias (
  alias_normalized text primary key not null,
  ingredient_id    text not null references ingredient(id) on delete cascade
);
create index ingredient_alias_ingredient on ingredient_alias (ingredient_id);

-- ---------------------------------------------------------------------------
-- Profilo alimentare: solo i cibi NON graditi. Le allergie restano nel profilo esistente
-- (UserProfile.allergenSensitivities), già usato dai controlli etichetta e dall'AI.
-- ---------------------------------------------------------------------------
create table food_dislike (
  id            text primary key not null,
  target_key    text not null,               -- "ingredient:<uuid>" oppure "category:fish": uno per riga
  ingredient_id text references ingredient(id) on delete cascade,  -- "funghi"
  category      text,                                              -- oppure un'intera categoria: "fish"
  strength      text not null default 'avoid'
    check (strength in ('avoid','never')),  -- avoid: in fondo alla lista; never: nascosta
  created_at    integer not null,
  check ((ingredient_id is null) <> (category is null))  -- esattamente uno dei due (controllo in Kotlin)
);
create unique index food_dislike_target on food_dislike (target_key);
create index food_dislike_ingredient on food_dislike (ingredient_id);

-- ---------------------------------------------------------------------------
-- Ricettario personale.
-- ---------------------------------------------------------------------------
create table recipe (
  id                   text primary key not null,
  title                text not null check (length(trim(title)) > 0),
  description          text,
  servings             integer not null default 2 check (servings between 1 and 50),
  prep_minutes         integer check (prep_minutes is null or prep_minutes >= 0),
  cook_minutes         integer check (cook_minutes is null or cook_minutes >= 0),
  cover_image_filename text,                       -- file nella cartella privata dell'app, come le foto pasto
  source_type          text not null default 'manual'
    check (source_type in ('instagram','tiktok','youtube','web','screenshot','text','manual')),
  source_url           text,                       -- link al reel/sito: si conserva sempre il creator
  source_author        text,                       -- "@nomecreator"
  source_text          text,                       -- testo grezzo condiviso, per ri-estrarre se l'AI migliora
  status               text not null default 'ready'
    check (status in ('draft','ready')),          -- draft = importata, da rivedere
  kcal_per_serving     integer check (kcal_per_serving is null or kcal_per_serving >= 0),
  protein_per_serving  real,
  carbs_per_serving    real,
  fat_per_serving      real,
  nutrition_basis      text not null default 'unknown'
    check (nutrition_basis in ('computed','ai_estimate','manual','unknown')),
  allergens            text not null default '[]', -- JSON, unione degli allergeni degli ingredienti (cache)
  has_unmatched        integer not null default 0 check (has_unmatched in (0,1)),
                                                   -- 1 se qualche ingrediente non è nel dizionario:
                                                   -- allergeni NON verificabili, va mostrato l'avviso
  is_favorite          integer not null default 0 check (is_favorite in (0,1)),
  times_cooked         integer not null default 0,
  last_cooked_at       integer,
  created_at           integer not null,
  updated_at           integer not null
);
-- Lo stesso reel condiviso due volte apre la ricetta esistente invece di duplicarla:
-- il repository cerca source_url (normalizzato: senza ?igsh=, utm_*, slash finale) dentro la
-- stessa transazione dell'inserimento. Indice normale perché Room non crea indici parziali.
create index recipe_source_url on recipe (source_url);
create index recipe_status_updated on recipe (status, updated_at);
create index recipe_kcal on recipe (kcal_per_serving);
create index recipe_favorite on recipe (is_favorite, last_cooked_at);

create table recipe_ingredient (
  id            text primary key not null,
  recipe_id     text not null references recipe(id) on delete cascade,
  position      integer not null,
  raw_text      text not null,                     -- "2 spicchi d'aglio" così come scritto dal creator
  ingredient_id text references ingredient(id) on delete set null,  -- null = non riconosciuto
  name          text,                               -- nome semplice estratto ("aglio"), finché manca l'abbinamento
  quantity      real check (quantity is null or quantity > 0),
  unit          text check (unit is null or unit in
                  ('g','kg','ml','l','piece','clove','tbsp','tsp','cup','pinch','to_taste')),
  grams         real check (grams is null or grams >= 0),  -- quantità convertita, se possibile
  is_optional   integer not null default 0 check (is_optional in (0,1)),
  kcal          integer,                            -- cache per il calcolo per porzione
  protein       real,
  carbs         real,
  fat           real,
  allergens     text not null default '[]'           -- JSON di id CanonicalFoodAllergens per la riga
);
create unique index recipe_ingredient_order on recipe_ingredient (recipe_id, position);
create index recipe_ingredient_ingredient on recipe_ingredient (ingredient_id);

create table recipe_step (
  recipe_id text not null references recipe(id) on delete cascade,
  position  integer not null,
  text      text not null,
  primary key (recipe_id, position)
);

create table recipe_tag (
  recipe_id text not null references recipe(id) on delete cascade,
  tag       text not null,                         -- normalizzato: "colazione", "veloce", "proteico"
  primary key (recipe_id, tag)
);
create index recipe_tag_tag on recipe_tag (tag);

-- Ogni volta che una ricetta finisce nel diario. Il pasto vero resta un FoodEntry in DataStore;
-- qui solo il collegamento, così "cucinate di recente" e times_cooked non toccano il modello originale.
create table recipe_cook_log (
  id            text primary key not null,
  recipe_id     text not null references recipe(id) on delete cascade,
  food_entry_id text not null,                     -- UUID del FoodEntry (DataStore): niente FK possibile
  servings      real not null check (servings > 0),
  cooked_at     integer not null
);
create index recipe_cook_log_recipe on recipe_cook_log (recipe_id, cooked_at);
create unique index recipe_cook_log_entry on recipe_cook_log (food_entry_id);

-- ---------------------------------------------------------------------------
-- Dispensa "leggera": una riga per ingrediente.
-- ---------------------------------------------------------------------------
create table pantry_item (
  ingredient_id     text primary key not null references ingredient(id) on delete cascade,
  status            text not null default 'have'
    check (status in ('have','low','out')),
  last_confirmed_on text not null,                 -- giorno locale dell'ultima conferma ("ce l'ho")
  expires_on        text,                          -- facoltativo, solo se l'utente lo inserisce
  added_via         text not null default 'manual'
    check (added_via in ('manual','fridge_photo','receipt','recipe')),
  updated_at        integer not null
);
create index pantry_item_status on pantry_item (status);
-- Regola applicata nella query, non nei dati: un ingrediente 'fresh' conta come disponibile
-- solo se confermato negli ultimi FRESH_DAYS giorni (default 4); 'pantry' e 'frozen' finché
-- status <> 'out'. Così la dispensa non va aggiornata ogni giorno per restare utile.

-- ---------------------------------------------------------------------------
-- Import da condivisione: sopravvive alla chiusura dell'app durante l'estrazione AI.
-- ---------------------------------------------------------------------------
create table import_job (
  id                  text primary key not null,
  status              text not null default 'queued'
    check (status in ('queued','extracting','needs_review','done','failed','cancelled')),
  shared_url          text,
  shared_text         text,
  shared_image_files  text not null default '[]',  -- JSON di nomi file copiati nella cartella privata
  source_package      text,                        -- app che ha condiviso (com.instagram.android)
  recipe_id           text references recipe(id) on delete set null,
  error_code          text,                        -- no_recipe_found, ai_unavailable, network, too_large
  attempts            integer not null default 0 check (attempts between 0 and 5),
  created_at          integer not null,
  updated_at          integer not null,
  check (shared_url is not null or shared_text is not null or shared_image_files <> '[]')
);
create index import_job_status on import_job (status, created_at);

-- ---------------------------------------------------------------------------
-- Query centrale: "cosa cucino con quello che ho" (DAO RecipeDao.cookable).
-- Parametri: :today (YYYY-MM-DD), :fresh_since (today - FRESH_DAYS), :max_missing.
-- Le esclusioni per allergia si applicano DOPO, in Kotlin, perché le allergie stanno in DataStore
-- e il confronto riusa AllergenAnalysis (multilingue, deterministico).
-- ---------------------------------------------------------------------------
-- select r.*,
--        sum(case when ri.is_optional = 0 and i.is_basic = 0 and ri.ingredient_id is not null
--                  and p.ingredient_id is null then 1 else 0 end)            as missing_count,
--        sum(case when ri.is_optional = 0 and coalesce(i.is_basic,0) = 0 then 1 else 0 end) as needed_count,
--        sum(case when ri.ingredient_id is null and ri.is_optional = 0 then 1 else 0 end) as unknown_count
-- from recipe r
-- join recipe_ingredient ri on ri.recipe_id = r.id
-- left join ingredient i on i.id = ri.ingredient_id
-- left join pantry_item p on p.ingredient_id = ri.ingredient_id
--      and p.status <> 'out'
--      and (i.shelf <> 'fresh' or p.last_confirmed_on >= :fresh_since)
-- where r.status = 'ready'
-- group by r.id
-- having missing_count <= :max_missing
-- order by missing_count, unknown_count, r.is_favorite desc, r.last_cooked_at;
