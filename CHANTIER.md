# Reader's Video Editor pour Android — chantier

Plan arrêté le 2026-11-11 par Pierre et Claude (Fable), à mettre en œuvre par une autre
session (Opus). Ce fichier est la seule source : il se lit sans la conversation d'origine.
Tout ce qui est marqué **À VÉRIFIER** est une hypothèse que je n'ai pas pu prouver en
écrivant le plan ; le reste a été lu dans le code cité.

## 0. Mode d'emploi pour la session qui met en œuvre

1. Lire ce fichier en entier, puis les fichiers cités au §3 (ils sont courts, sauf le desktop).
2. Avancer jalon par jalon (§12), dans l'ordre. Un jalon = ses critères d'acceptation
   tous verts, puis un commit poussé. Ne pas entamer le suivant avant.
3. Cocher l'état dans le §15 (journal) à chaque jalon, avec ce qui a été mesuré.
4. Ne rien publier (F-Droid, Play, site) avant que Pierre ait essayé l'APK privé sur son
   téléphone : c'est le jalon 10, et il s'arrête là.
5. Règles de la maison qui s'appliquent ici (mémoire du projet) : émulateur lancé sans
   fenêtre sur son propre port, jamais celui d'une autre session, arrêté en fin de travail ;
   jamais de média personnel comme échantillon ; textes de l'app écrits pour n'importe quel
   utilisateur (ni historique ni jargon) ; six langues ; aucun téléchargement automatique au
   lancement ; mécanismes évidents (pas de geste caché) ; un export est enregistré, puis
   proposé au partage ; voir dans l'application avant d'annoncer qu'une chose marche ; la
   variante privée est construite et livrée à chaque version ; n'étiqueter que ce qui est poussé.

## 1. Ce qu'on construit

Une app Android qui fait une seule chose : **monter une vidéo ou un enregistrement en
surlignant sa transcription**, entièrement sur le téléphone.

    fichier du téléphone → transcription locale (whisper.cpp) → page de texte
    → on surligne ce qu'on garde (ou ce qu'on coupe) → export MP4 (ou M4A)

Décisions prises avec Pierre le 2026-11-11 :

| Sujet | Décision |
|---|---|
| Traduction, doublage, sous-titres traduits | **Hors de l'app.** Rien de la boîte à outils du desktop n'est porté. |
| Sources distantes (YouTube, X) | **Variante privée seulement** (yt-dlp embarqué). La variante publique n'en contient pas une ligne. |
| Longues tâches | **Service de premier plan**, verrou d'éveil, notification avec « Arrêter ». |
| Transcription | **Par morceaux, reprenable** : un processus tué ne perd au plus qu'un morceau. |
| Lenteur | Acceptée. On l'annonce (temps restant mesuré), on ne la cache pas. |

Hors périmètre de la 0.1 (§14) : légendes incrustées, lecture d'un .srt, mode lecture,
finition du son, export des sous-titres, EDL.

## 2. Identité

| | |
|---|---|
| Dossier | `~/code/readers-video-editor-android` |
| Dépôt | `funkypitt/readers-video-editor-android` (créé **privé** ; passe public à la première publication : `gh repo edit --visibility public --accept-visibility-change-consequences`) |
| Nom affiché | Reader's Video Editor |
| applicationId / namespace | `com.freedomfighter.readersvideoeditor` |
| Variantes | dimension `audience` : `publique`, `prive` (même applicationId, `versionCode = 1000 + public`, suffixe `-prive`, comme Podcasts) |
| minSdk / target / compile | 29 / 36 / 36 |
| Outils | AGP 8.7.3, Kotlin 2.0.21, Gradle 8.11.1, Compose BOM 2024.12.01, NDK 27.1.12297006 (mêmes que Podcasts) |
| Licence | MIT (comme le desktop) |
| Première version | 0.1.0, versionCode 1 |

## 3. Ce qu'on réutilise, et où le lire

### 3.1 Le desktop : la méthode de coupe (à porter fonction par fonction)

`~/code/readers-video-editor/readers_video_editor.py` (8 013 lignes ; ne lire que ceci) :

| Lignes | Fonction | Rôle | Porté dans |
|---|---|---|---|
| 53–66 | constantes `PAUSE_GAP=2.0`, `EDGE_GAP=0.3`, `FADE_DEFAULT=0.5`, `FADES`, `IMAGE_FADE_MIN=1.0`, `ANTI_CLICK=0.01`, `ESTIMATED_PLAY=0.25`, `PAUSE_SPEECH=0.15`, `PAUSE_MARK=0.25` | | `cut/Constants.kt` |
| 1976–2006 | `tokens_from_words`, `place_edges` | mots → jetons, avec les passages « sans paroles » | `cut/Tokens.kt` |
| 2030–2056 | `speech_moments` | où la voix parle dans un extrait | `cut/Speech.kt` |
| 2057–2145 | `words_of`, `_strength`, `_spread`, `spread_words` | répartir les mots d'une phrase sur les moments de voix | `cut/Spread.kt` |
| 2146–2162 | `tokens_from_srt` | phrases horodatées → jetons | `cut/Tokens.kt` |
| 2333–2348 | `piece_bounds` | couper un long son en morceaux au point le plus calme | `work/Pieces.kt` |
| 2409–2450 | `repair_word_timings` | mots aux durées aberrantes | `cut/Tokens.kt` (seulement si le jalon 7 retient les temps par mot) |
| 3472–3476 | `margins` | | `cut/Cuts.kt` |
| 3478–3505 | `quiet_point` | l'instant le plus calme près d'une borne | `cut/Cuts.kt` |
| 3508–3535 | `clean_ranges`, `complement` | | `cut/Cuts.kt` |
| 3538–3602 | `compute_cuts` | plages de jetons → morceaux gardés `{d, f, fi, fo, vi, vo, range}` | `cut/Cuts.kt` |
| 3818–3928 | `produce_video` | référence du comportement de l'export (fondus son `hsin`, fondu image, carré) | `export/Exporter.kt` (autre moteur, même résultat) |
| 4053–4110 | `log_text` | le journal .txt du montage | `export/Log.kt` |

Un jeton est `[mot | None, début, fin, phrase]` : `None` = passage sans paroles.

### 3.2 Reader's Podcasts : le patron Android (copier, puis adapter)

`~/code/readers-podcasts` (public, Kotlin + Compose) :

| Fichier | Ce qu'on en prend |
|---|---|
| `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `gradle/`, `gradlew*`, `.gitignore` | tels quels (changer `rootProject.name`) |
| `app/build.gradle.kts` | les variantes `prive`/`publique`, `ndkVersion`, les dépendances ; retirer okhttp, media3-session, les dépendances de test du lecteur de flux |
| `app/src/main/java/.../ui/Theme.kt`, `ui/Common.kt`, `ui/Format.kt`, `data/Palettes.kt`, `data/Prefs.kt`, `Errors.kt`, `data/Exports.kt` | le kit Reader's : thèmes de couleur, tuiles, `T`, `TextRow`, `ScreenTitle`, `Page`, `TextMenu`, `TextPrompt`. Ne garder de `Prefs` que thème, police, taille, alignement, vibration, langue et modèle de transcription. |
| `TranscribeService.kt` (370 lignes) | **le modèle du service** : file, `Live` (état Compose lu par les écrans et la notification), verrou d'éveil 6 h, `onTimeout`, `giveUp`, `remaining()` (temps restant honnête). |
| `transcribe/Transcriber.kt` (112 lignes) | l'appel de whisper par morceaux : `Models.open`, `WhisperSession(handle.path, Vad.modelPath(ctx), Voices.load(ctx))`, `Prompts.style` / `Prompts.forPiece`. |
| `app/src/prive/.../net/Extractor.kt` (224 lignes) et `app/src/publique/.../net/Extractor.kt` (48 lignes) | le patron « même objet, deux sources » et toute la gestion de yt-dlp (init, mise à jour quand YouTube répond 403, `tail` des erreurs). |
| `app/src/main/AndroidManifest.xml` | permissions de service, `extractNativeLibs="true"`, FileProvider des exports |
| `app/src/main/res/values*/strings.xml` | la forme (six langues : `values`, `-fr`, `-de`, `-es`, `-pt`, `-ru`) |
| `fastlane/`, `docs/`, `PRIVACY.md`, `PRIVACY.fr.md`, `README.md` | la forme |

### 3.3 readers-speech : whisper sur le téléphone

Sous-module git `speech/` (`https://github.com/funkypitt/readers-speech.git`, copie de travail
canonique `~/code/readers-speech`). Paquet `com.freedomfighter.readers.speech`.

    WhisperSession(modelPath, vadModelPath?, voices?).run(pcm16k: FloatArray, language?, prompt?, onProgress) : List<Segment>?
    Segment(startMs, endMs, text, newVoice)          // des PHRASES, pas des mots
    Models.NORMAL (ggml-small-q5_1, 190 Mo) / Models.HIGH (large-v3-turbo-q5_0, 574 Mo)
    Models.isDownloaded / download(ctx, m, onProgress, cancelled) / open(ctx, m): ModelHandle?
    Decoder.chunks(ctx, uri, seconds) { samples, rate, startMs -> continuer? }   // décodage en flux
    Resample.to(Pcm(x, rate), 16_000)
    Paragraphs.starts(segments): BooleanArray
    WhisperLib.cancel()

Pièges connus (fiche mémoire `project_readers_speech`) : déclarer `ndkVersion` dans l'app
aussi (sinon des `.so` non strippés de 94 Mo) ; `git -c protocol.file.allow=always` pour
ajouter un sous-module depuis un chemin local ; une édition dans `~/code/readers-speech`
n'arrive dans une app qu'après `git -C <app>/speech pull`.

**Deux ajouts au module** (rétro-compatibles, à faire dans `~/code/readers-speech`, commit,
push, puis pull dans notre sous-module ; les autres apps les prendront à leur prochaine version) :

1. `share/ModelFiles.kt` `SIBLINGS` et `src/main/AndroidManifest.xml` `<queries>` : ajouter
   `com.freedomfighter.readersvideoeditor`, pour que l'app lise le modèle qu'une app sœur
   possède déjà au lieu de retélécharger 190 Mo.
2. Rien d'autre avant le jalon 7.

## 4. Architecture

```
app/src/main/java/com/freedomfighter/readersvideoeditor/
  App.kt                  Application : Prefs, Projects
  MainActivity.kt         une activité, navigation par état (comme Podcasts)
  Errors.kt
  data/   Prefs.kt  Palettes.kt  Project.kt  Projects.kt  Exports.kt
  cut/    Constants.kt  Tokens.kt  Speech.kt  Spread.kt  Cuts.kt  Sound.kt      ← Kotlin pur, sans Android
  work/   WorkService.kt  Live.kt  Extract.kt  Pieces.kt  Transcribe.kt  Memory.kt
  export/ Exporter.kt  FadeAudioProcessor.kt  FadeToBlack.kt  Log.kt
  ui/     Theme.kt  Common.kt  Format.kt  HomeScreen.kt  WaitingScreen.kt
          WorkshopScreen.kt  PageView.kt  PlayerPanel.kt  ExportSheet.kt  SettingsScreen.kt
app/src/prive/java/.../net/Fetcher.kt        yt-dlp
app/src/publique/java/.../net/Fetcher.kt     même forme, vide
app/src/test/...                             tests JVM du paquet cut/ contre les valeurs du desktop
tools/golden.py                              fabrique ces valeurs avec le code du desktop
```

`cut/` ne dépend que de la bibliothèque standard : c'est ce qui permet de prouver la parité
avec le desktop par des tests JVM, sans émulateur.

Dépendances de l'app : `project(":speech")`, Compose (BOM), activity-compose, core-ktx,
lifecycle-runtime-compose, coroutines-android, `androidx.media3:media3-exoplayer`,
`media3-ui`, `media3-transformer`, `media3-effect`, `media3-common` (Podcasts est en 1.5.1 ;
prendre la dernière version stable et **le dire dans le journal**), et en
`priveImplementation` `io.github.junkfood02.youtubedl-android:library:0.18.1`.

## 5. Les données d'un projet

`filesDir/projects/<id>/` (`<id>` = 8 caractères hexadécimaux aléatoires) :

| Fichier | Contenu |
|---|---|
| `project.json` | `{id, name, sourceUri, sourceCopied, durationMs, hasVideo, width, height, language, model, stage, heardLanguage, createdAt, openedAt, error}` |
| `audio16k.pcm` | le son entier, mono 16 kHz, **s16le brut** (115 Mo par heure). Sert à whisper, à `speech_moments`, à `quiet_point`. |
| `pieces.json` | `{"bounds": [0, 4801600, …, n]}` en échantillons : les bornes des morceaux |
| `pieces/0000.json` … | un fichier par morceau transcrit : `{"segments": [{startMs, endMs, text, newVoice}], "language": "fr"}`, temps absolus |
| `tokens.json` | `{"tokens": [[mot|null, début, fin, phrase]…], "paragraphs": [indices de jetons], "estimated": true}` |
| `selection.json` | `{"mode": "keep"|"cut", "ranges": [[i, j]…], "fade": 0.5, "imageFade": true, "square": false}` |

`stage` : `new → extracting → extracted → transcribing → ready` (et `error` à part, dans le
champ `error`, sans changer `stage` : on reprend là où c'était).

**Toute écriture est atomique** : écrire `x.tmp`, `fsync`, `renameTo(x)`. C'est ce qui rend
la reprise sûre : un fichier présent est un fichier complet.

La source n'est **pas copiée** quand elle vient du sélecteur de documents (`ACTION_OPEN_DOCUMENT`
+ `takePersistableUriPermission`) : une vidéo pèse des Go. Elle **est copiée** dans
`projects/<id>/source.<ext>` quand l'accès ne peut pas être gardé (partage `ACTION_SEND`,
« ouvrir avec », téléchargement yt-dlp) ; vérifier d'abord l'espace libre (taille × 1,1) et
le dire sinon. Si la source d'un projet n'est plus lisible : ligne « Le fichier d'origine
n'est plus là — le retrouver », qui rouvre le sélecteur.

Supprimer un projet = supprimer son dossier (confirmation par `TextPrompt`).

## 6. Le travail de fond : `WorkService`

Un seul service, une seule tâche à la fois, calqué sur `TranscribeService` de Podcasts.

### 6.1 Déclaration

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROCESSING" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.WAKE_LOCK" />
<uses-permission android:name="android.permission.INTERNET" />   <!-- le modèle ; et yt-dlp en privé -->
<service android:name=".work.WorkService" android:exported="false"
         android:foregroundServiceType="dataSync|mediaProcessing" />
```

Type passé à `startForeground` : `mediaProcessing` à partir de l'API 35 (le type n'existe
pas avant), `dataSync` en dessous, et `dataSync` toujours pour le téléchargement du modèle
et de yt-dlp. Les deux types ont un budget d'environ 6 h par 24 h sur Android 15+, après
quoi le système appelle `onTimeout` : d'où la reprise. Pour Google Play, chaque type demande
une déclaration avec une vidéo (fiche `reference_play_console_publishing`) : à prévoir au
jalon 10, pas avant.

`START_NOT_STICKY`. Le service n'est démarré que depuis l'activité au premier plan (Android
refuse le démarrage d'un service de premier plan depuis l'arrière-plan) : **la reprise après
une mort du processus se fait quand l'utilisateur rouvre l'app**, par une ligne en tête de
l'accueil (§8.1), pas toute seule.

### 6.2 Les tâches

`Job(projectId, kind)` avec `kind` ∈ `PREPARE` (extraire + transcrire), `EXPORT`, `FETCH`
(privé), `MODEL` (télécharger un modèle seul).

`Live` (objet Compose, comme dans Podcasts) : `projectId`, `phase` ∈ `model | fetch | extract
| transcribe | export | save`, `percent`, `error`, `errorProjectId`, et `remaining(phase, percent)`
repris tel quel.

### 6.3 `PREPARE`, étape par étape

1. **Modèle.** S'il manque (ni ici ni chez une app sœur) : il n'est **pas** téléchargé en
   douce. L'écran d'attente montre « La transcription a besoin d'un modèle de 190 Mo » et un
   bouton « Télécharger » ; ce bouton lance `MODEL`, puis `PREPARE` enchaîne.
2. **Garde-fous** (`work/Memory.kt`) avant de commencer :
   - espace libre ≥ taille de `audio16k.pcm` attendue (durée × 32 000 octets) + 200 Mo ;
   - `ActivityManager.MemoryInfo.availMem` ≥ 600 Mo pour `NORMAL`, ≥ 1 400 Mo pour `HIGH` ;
     `HIGH` n'est proposé que si `totalMem` ≥ 6 Go.
   Sinon : message clair, rien n'est lancé.
3. **Extraction** (`stage = extracting`). `Decoder.chunks(ctx, uri, 30)` → `Resample.to(…, 16_000)`
   → s16le ajouté à `audio16k.pcm.tmp` ; pourcentage par `startMs / durationMs`. À la fin :
   renommer, `stage = extracted`. Interrompue : on recommence l'extraction (elle est rapide :
   **À MESURER**, attendu de l'ordre d'une minute par heure de son).
4. **Bornes** : `piece_bounds` porté (`PIECE = 300 s`, `search = 20 s`, lecture du fichier
   par fenêtres, jamais le son entier en mémoire) → `pieces.json`.
5. **Transcription** (`stage = transcribing`). Une `WhisperSession` pour toute la tâche.
   Pour chaque morceau `k` dont `pieces/%04d.json` n'existe pas :
   - lire ses échantillons dans `audio16k.pcm` (`RandomAccessFile`, s16 → float) ;
   - invite : `Prompts.style(language)` pour le premier, sinon `Prompts.forPiece(language, queue)`
     où `queue` = le texte des 12 derniers segments, **relus dans le fichier du morceau
     précédent** (c'est ce qui marche aussi après une reprise) ;
   - `session.run(...)` ; `null` = arrêté → sortir sans rien écrire ;
   - décaler les temps de `bounds[k] / 16` ms, écrire `pieces/%04d.json` (atomique) ;
   - pourcentage global = (échantillons faits + part du morceau en cours) / total.
   La langue entendue vient du premier morceau (`session.language()`), écrite dans `project.json`.
6. **Jetons.** Tous les morceaux présents → segments mis bout à bout → `tokens_from_srt`
   porté (chaque segment est une « réplique » : ses mots sont répartis sur les moments de voix
   mesurés dans `audio16k.pcm`) → `tokens.json` avec `estimated = true` ; paragraphes par
   `Paragraphs.starts`. `stage = ready`.

### 6.4 Reprise : ce qui doit être vrai

| Événement | Ce qui se passe | Perte |
|---|---|---|
| « Arrêter » (notification ou écran) | `WhisperLib.cancel()`, sortie propre, `stage` inchangé | le morceau en cours |
| Le système tue le processus | rien n'est écrit à moitié | le morceau en cours |
| `onTimeout` (budget de 6 h épuisé) | comme « Arrêter », plus `error = "arrêté par le système"` | le morceau en cours |
| Téléphone éteint, batterie vide | idem | le morceau en cours |
| Réouverture de l'app | l'accueil montre « Transcription interrompue à 43 % — Reprendre » ; un appui relance `PREPARE`, qui saute ce qui existe | — |

Un morceau de 300 s est donc la perte maximale. Ne pas « optimiser » en regroupant les écritures.

Verrou d'éveil partiel, 6 h, libéré dans `finally` et `onDestroy` (comme Podcasts).

## 7. Les temps des mots : le point délicat

whisper, tel que le module l'expose, rend des **phrases** avec leurs bornes, pas des mots.
Le desktop a exactement ce cas quand on lui donne un .srt : il répartit les mots de chaque
réplique sur les moments où la voix parle (`tokens_from_srt`), puis `compute_cuts(...,
estimated=True)` cherche le point calme des deux côtés (± 0,25 s). **La 0.1 fait cela** :
aucune modification du code natif, méthode déjà éprouvée.

Conséquence à dire honnêtement dans le journal : une coupe en fin de phrase tombe juste
(il y a une pause) ; une coupe au milieu d'une phrase dite d'un trait peut tomber à côté du
mot. Le jalon 7 mesure si les temps par jeton de whisper.cpp font mieux, et tranche.

## 8. Les écrans

Kit et thèmes de Podcasts. Une activité, pas de bibliothèque de navigation. Portrait et
paysage tous deux permis.

### 8.1 Accueil

- Titre « Reader's Video Editor ».
- Si une tâche a été interrompue : en tête, « Transcription interrompue à N % — Reprendre ».
- Grande ligne « Ouvrir une vidéo ou un enregistrement » → `ACTION_OPEN_DOCUMENT`, types
  `video/*` et `audio/*`.
- **Privé seulement** (`BuildConfig.REMOTE`) : champ « Adresse YouTube ou X » + « Chercher ».
  Dans la variante publique ce champ n'existe pas (ni la chaîne, ni le code : il est dans
  `src/prive`).
- « Reprendre » : la liste des projets, le plus récent d'abord : nom, durée, état (« prêt »,
  « transcription 43 % », « en attente »). Appui = ouvrir ; ligne « Supprimer » dans le
  projet ouvert, pas par appui long.
- « Réglages ».

L'app est aussi une cible de partage et d'ouverture : `ACTION_SEND` et `ACTION_VIEW` pour
`video/*` et `audio/*` (alias d'activité libellé « Monter avec Reader's Video Editor ») ;
en privé, `ACTION_SEND` `text/plain` contenant une adresse → même chemin que le champ.

### 8.2 Avant la transcription, et l'attente

À l'ouverture d'un fichier neuf : nom, durée, puis deux choix sur la même page — « Langue
parlée » (`Prompts.choices(langue du téléphone)`, « détecter » compris) et « Qualité »
(`normale` / `haute`, avec la taille du modèle et, une fois mesuré, le temps attendu) — et
un bouton « Transcrire ». Rien ne démarre sans cet appui.

Pendant le travail : la phase en clair (« J'écoute la vidéo… 43 % · encore 12 minutes »),
« Arrêter », et une phrase : « Vous pouvez quitter l'app : le travail continue, et reprend là
où il en était s'il est interrompu. » À l'échec : le message et « Réessayer ».

### 8.3 L'atelier

De haut en bas, en portrait :

1. **Image** (`PlayerView` de Media3, sans ses commandes) : bandeau 16:9 sur toute la largeur,
   absent pour un fichier sans image. En paysage : image et commandes à gauche, page à droite.
2. **Commandes de lecture** : −5 s, lecture/pause, +10 s, position / durée, et « Écouter le
   montage » (lecture qui saute ce qui est coupé). Le bouton de lecture a un état d'attente
   visible tant que le lecteur n'est pas prêt.
3. **La page** : le texte en paragraphes, l'heure du paragraphe au-dessus de chacun (appui
   sur l'heure = aller là). Surligné = fond de la couleur d'accent, texte `onAccent` ; coupé
   (en mode « je coupe ») = barré et atténué ; les passages sans paroles sont un jeton visible
   « (sans paroles, 4 s) » qu'on peut surligner comme un mot ; le mot en cours de lecture est souligné.
4. **Barre d'outils**, toujours visible en bas :
   - « Je surligne : **ce que je garde** | ce que je coupe » (segmenté, comme le desktop) ;
   - pendant qu'un passage est sélectionné, cette première ligne devient ses actions :
     **Surligner**, **Effacer**, **Écouter** (à partir du début du passage), ✕ ;
   - Annuler, Rétablir ;
   - « Montage de 1:23 » (durée calculée) et le bouton plein **« Produire »**.

**Le geste de surlignage** (depuis la 0.1.2 ; le geste d'origine, « toucher le premier mot
puis le dernier », s'est révélé peu commode à l'essai) : la sélection de texte du téléphone.
Un appui court sur un mot = écouter à partir de là. Un appui long sélectionne le mot ; sans
lever le doigt on peut l'étendre ; deux poignées sous les extrémités se tirent pour les
déplacer (la poignée pend sous la ligne, le doigt ne cache donc pas ce qu'il vise) ; près du
haut ou du bas de la page, celle-ci défile toute seule. Un appui ailleurs, ✕ ou Retour lâche
la sélection. Tant que rien n'est surligné, une ligne d'aide au-dessus de la barre le dit.
Réalisation : un seul `pointerInput` sur la page, à la passe `Initial` (avant la liste, qui
sinon défilerait), les paragraphes à l'écran inscrits dans une table (`Sheet`) pour trouver
le mot sous un point et dessiner les poignées par-dessus la liste.

Le geste d'origine reste disponible (0.1.3) : réglages → « choisir un passage » bascule entre
« appui long sur un mot, puis les poignées » (par défaut) et « toucher le premier mot, puis le
dernier ». Dans ce second mode la barre retrouve ses trois outils (Écouter, Surligner,
Effacer), le premier mot touché est encadré et la ligne d'aide dit « Touchez maintenant le
dernier mot du passage » avec « Annuler » ; l'appui long n'y fait rien de plus qu'un appui.

**Réalisation de la page** : `LazyColumn` d'un élément par paragraphe ; chaque paragraphe
est un `Text` sur une `AnnotatedString` construite depuis les jetons (une table
`décalage de caractère → indice de jeton`), `onTextLayout` gardé, `pointerInput { detectTapGestures }`
→ `layout.getOffsetForPosition(pos)` → jeton. Les styles (surligné, barré, souligné) se
recalculent par paragraphe seulement ; le mot en cours de lecture ne recompose que son
paragraphe (`derivedStateOf`). Défilement automatique vers le mot lu seulement en lecture
et si l'utilisateur n'a pas fait défiler depuis 3 s.

**État** : `ranges: List<IntRange>` normalisées par `clean_ranges` ; pile d'annulation de
100 états ; chaque changement écrit `selection.json` (différé de 300 ms). Changer de mode
garder/couper **ne touche pas** aux plages (le desktop fait pareil : c'est `inverse`).

**Écouter le montage** : `compute_cuts` sur la sélection courante ; pendant la lecture, une
boucle (toutes les 40 ms) qui, quand la position dépasse `f` du morceau courant, saute à `d`
du suivant, et s'arrête après le dernier.

### 8.4 Produire

Feuille depuis le bas : « Fondu » (0 / 0,2 / 0,5 / 1 / 1,5 s, défaut 0,5), « Fondu au noir
entre les passages » (oui/non), « Format carré » (oui/non), « Sortie » : vidéo MP4, ou son
seul M4A (seul choix si la source n'a pas d'image). Bouton « Produire le montage ».
Puis : jauge, temps restant, « Arrêter ». À la fin : « Montage terminé », le nom du
fichier, et trois lignes : « Regarder », « Partager », « Fermer ».

### 8.5 Réglages

Thème (les dix palettes), police, taille du texte, alignement, vibration ; langue et qualité
de transcription par défaut ; les modèles présents, avec leur taille et « Supprimer » ; en
privé : la version de yt-dlp et « Mettre à jour » ; « À propos » (version, licence, lien du dépôt).

## 9. L'export

Media3 **Transformer**, dans `WorkService` (tâche `EXPORT`). Le Transformer se crée et se
pilote **sur un seul fil qui a un Looper** : le fil principal du service ; la progression se
lit par `getProgress(ProgressHolder)` toutes les 500 ms.

    cuts = compute_cuts(audio16k.pcm, tokens, ranges, fade, durée, inverse = (mode == "cut"), estimated)
    pour chaque morceau c :
        MediaItem(uri) + ClippingConfiguration(startMs = c.d, endMs = c.f)
        EditedMediaItem(effects = Effects(
            audio  = [FadeAudioProcessor(fi = c.fi, fo = c.fo, durée = c.f − c.d)],
            vidéo = [carré ?] + [FadeToBlack(vi, vo, fv = min(fade, durée/2)) si « fondu au noir »]))
    Composition(EditedMediaItemSequence(tous les morceaux))
    Transformer(H.264 + AAC, HDR → SDR par OpenGL) .start(composition, cacheDir/export/<nom>.partial.mp4)

- **`FadeAudioProcessor`** (`BaseAudioProcessor`) : compte les trames depuis `onFlush` ;
  gain d'entrée et de sortie en cosinus surélevé, `g(x) = (1 − cos(πx)) / 2` — c'est la courbe
  `hsin` de ffmpeg que le desktop emploie. Sans fondu demandé : `ANTI_CLICK` (10 ms).
- **`FadeToBlack`** : une `RgbMatrix` dont la matrice dépend du temps de l'image (échelle
  des trois couleurs de 0 à 1). `vi` / `vo` viennent de `compute_cuts` : pas de fondu depuis
  le noir au tout début (la première image est la vignette), ni entre deux morceaux
  séparés de moins de `IMAGE_FADE_MIN`.
  **À VÉRIFIER** : le temps reçu par l'effet repart-il de 0 à chaque morceau, ou garde-t-il
  le temps de la source ? L'écrire pour les deux cas (soustraire `c.d` si besoin) et le
  prouver par le test du jalon 6.
- **Carré** : `Presentation.createForAspectRatio(1f, LAYOUT_SCALE_TO_FIT_WITH_CROP)`.
- **Taille** : celle de la source, plafonnée à 1080 de haut. Débit vidéo : 8 Mbit/s en 1080p,
  5 en 720p, 2,5 en dessous ; son AAC 192 kbit/s.
- **Son seul** : même composition, `setRemoveVideo(true)`, sortie `.m4a`. Pas de MP3 : le
  téléphone n'a pas d'encodeur MP3.
- **Fin** : copier le fichier dans MediaStore — `Movies/Reader's Video Editor/<nom>_edit.mp4`
  (ou `Music/Reader's Video Editor/<nom>_edit.m4a`), `IS_PENDING` pendant l'écriture ; si le
  nom existe, `_edit 2`, etc. Puis le journal `<nom>_edit.txt` dans `Documents/Reader's Video
  Editor/` (`log_text` porté). Supprimer le fichier de cache. « Partager » passe l'adresse
  MediaStore.
- L'export n'est **pas** reprenable : interrompu, il se relance du début (il est rapide,
  l'encodeur est matériel). Le dire dans le message d'échec.
- **À VÉRIFIER** dans les sources de la version de Media3 retenue : les noms exacts
  (`EditedMediaItemSequence`, `Effects`, `Composition.Builder`, `setHdrMode`), et que
  plusieurs morceaux tirés du même fichier se suivent sans trou ni image figée à la jointure.

## 10. La variante privée : YouTube et X

`Fetcher` (dans `src/prive` et `src/publique`, même forme, comme `Extractor` de Podcasts) :

```kotlin
object Fetcher {
    const val AVAILABLE: Boolean
    fun prepare(context: Context)
    fun fetch(context: Context, url: String, directory: File, onProgress: (Int) -> Unit,
              cancelled: () -> Boolean, onUpdating: () -> Unit = {}): Fetched?   // null = arrêté
    data class Fetched(val file: File, val title: String)
    fun cancel(id: String)
    fun update(context: Context): String
    fun version(context: Context): String
}
```

Reprendre de `Extractor.kt` privé : `prepare`, `stale` + mise à jour + second essai,
`tail`, `update` (canal NIGHTLY), `version`, `cancel`.

**Sans ffmpeg** (il pèserait 30 à 40 Mo de plus par architecture) :

1. Premier essai, un seul fichier déjà assemblé : `-f "b[ext=mp4][height<=1080]/b[ext=mp4]"`
   (c'est ce que X sert ; YouTube n'a plus guère que du 360p sous cette forme).
2. Si la hauteur obtenue est < 720 et que le site propose mieux en pistes séparées : deux
   téléchargements, `-f "bv[vcodec^=avc1][height<=1080][ext=mp4]"` et `-f "ba[ext=m4a]"`,
   puis **assemblage sans réencodage** par `MediaExtractor` + `MediaMuxer` (`net/Mux.kt`,
   dans `src/prive`) en un seul MP4. Le titre vient de `-J --skip-download` (voir `describe`).
3. **À VÉRIFIER** sur de vraies adresses (une vidéo YouTube, un post X) à l'émulateur. Si
   l'assemblage par `MediaMuxer` se révèle fragile, repli admis : ajouter
   `youtubedl-android:ffmpeg` en `priveImplementation` et laisser yt-dlp assembler — le noter
   dans le journal avec le poids gagné par l'APK.

Le fichier arrive dans `projects/<id>/source.mp4` (`sourceCopied = true`), le projet prend le
titre de la vidéo, et `PREPARE` suit. Options communes : `--no-playlist --no-mtime --newline --retries 3`.

Variante `prive` : `isDefault = true`, `buildConfigField("boolean", "REMOTE", "true")`,
`versionCode = 1000 + (android.defaultConfig.versionCode ?: 1)`, `versionNameSuffix = "-prive"`,
`ndk { abiFilters += listOf("arm64-v8a", "x86_64") }`. Variante `publique` : `REMOTE = false`.
yt-dlp est sous GPLv3 : la variante privée n'est jamais distribuée (le dire dans le README,
comme Podcasts).

## 11. Les tests

### 11.1 Parité avec le desktop (JVM, sans appareil)

`tools/golden.py`, lancé avec `~/.venvs/readers-video/bin/python` :

- fabrique un son d'essai **synthétique** (`espeak-ng` : six phrases en français et en
  anglais séparées de silences de 0,3 à 3 s, 16 kHz mono) — jamais un fichier personnel ;
- importe `readers_video_editor` (ajouter `~/code/readers-video-editor` au chemin ;
  `QT_QPA_PLATFORM=offscreen`) et appelle les vraies fonctions ;
- écrit dans `app/src/test/resources/golden/` : `voice.pcm`, et pour chaque fonction un JSON
  `{entrées, sortie}` : `speech_moments`, `words_of`, `spread_words`, `tokens_from_words`,
  `tokens_from_srt`, `piece_bounds` (avec un son de 20 min fabriqué par répétition),
  `quiet_point`, `clean_ranges`, `complement`, `compute_cuts` (au moins : garder / couper,
  fondu 0 et 0,5, `estimated` vrai et faux, plages contiguës, première et dernière plages,
  deux plages qui se chevauchent après recherche du point calme).

Les tests Kotlin (`CutParityTest`) relisent ces JSON et exigent l'égalité à 1 ms près.
Le script et ses sorties sont commités : le desktop reste la référence.

### 11.2 Sur l'émulateur

AVD `api36`, sans fenêtre, sur un port à soi (voir `reference_emulator_launch`,
`feedback_shared_emulators`, `feedback_stop_emulators`). Vidéo d'essai synthétique : le
`test.mp4` du desktop se refabrique par `ffmpeg -f lavfi -i testsrc` + la voix `espeak-ng`
(2 min, puis une version de 25 min pour la reprise). `adb push` dans `/sdcard/Movies/`.

Preuves demandées, à consigner dans le journal avec les chiffres :

1. **Reprise** : lancer la transcription de la vidéo de 25 min, `adb shell am force-stop`
   pendant le 3ᵉ morceau, rouvrir, « Reprendre » : les morceaux 0 à 1 ne sont pas refaits
   (dates des fichiers inchangées), le résultat final est identique, à la ponctuation près, à
   une transcription d'une traite.
2. **Export** : `ffprobe` sur la sortie (lancé sur le poste après `adb pull`) : durée = somme
   des morceaux à 0,1 s près ; une image extraite au milieu d'un fondu est plus sombre que
   ses voisines ; le son ne claque pas aux jointures (pic d'échantillon à la jointure sous
   le niveau du son voisin).
3. **Variante publique** : `unzip -l` de l'APK public ne contient ni `libpython`, ni
   `youtubedl`, et `aapt2 dump strings` ne contient pas « YouTube ».

L'émulateur ne prouve rien sur la **vitesse** (ni whisper ni l'encodeur matériel) : les temps
se mesurent sur le téléphone de Pierre, au jalon 10.

### 11.3 Le banc : la chaîne mobile contre le desktop, sur le poste

Ajouté le 2026-11-11 à la demande de Pierre. Le desktop est la version de référence, et
**toute la chaîne mobile peut tourner sur le poste**, sans téléphone ni émulateur :

- whisper : un jumeau de `jni.c` en C (`bench/phone_whisper.c`), compilé contre les **mêmes
  sources vendorisées** (`speech/src/main/cpp/whisper.cpp`), mêmes paramètres, même modèle
  `ggml-small-q5_1.bin`, même détection de voix, mêmes morceaux. Un tel jumeau a déjà servi
  (fiche `project_readers_speech`, bancs des 2026-09-13 et 2026-09-18) mais n'a pas été
  commité : le réécrire ici et le commiter.
- le reste : le paquet `cut/` est du Kotlin pur ; un petit `main` JVM (`bench/Chain.kt`, tâche
  Gradle `:app:benchChain`) lit le son et les segments et écrit jetons et coupes en JSON.

`bench/run.py` fait, pour chaque enregistrement d'essai :

1. la chaîne **desktop** : `transcribe` (faster-whisper, temps par mot) → `tokens_from_words`
   → `compute_cuts(estimated=False)` ;
2. la chaîne **mobile** : jumeau whisper → segments → `Chain.kt` ;
3. l'alignement des deux textes mot à mot (`difflib.SequenceMatcher` sur les mots
   normalisés : les deux whisper n'écrivent pas exactement la même chose) ;
4. le rapport `bench/RAPPORT.md` : taux de mots appariés ; écart des débuts et fins de mots
   (médiane, 90ᵉ centile), **séparément pour les mots en bord de phrase et en milieu de
   phrase** ; puis, pour un jeu fixe de sélections tirées au hasard avec une graine (30 plages
   d'une phrase, 30 de quelques mots en milieu de phrase), l'écart des bornes `d` et `f` des
   coupes entre les deux chaînes, et la part des coupes à moins de 50 ms, 150 ms, plus.

Enregistrements d'essai : lectures LibriVox du domaine public (français et anglais, une
voix posée et une voix rapide, 5 à 10 min chacune), **jamais un fichier personnel** ; les
adresses dans `bench/SOURCES.md`, les sons hors du dépôt.

Ce que le banc permet de **régler**, avec un chiffre avant et après à chaque fois :

- le choix du jalon 7 (répartition ou temps par jeton) : c'est ce banc qui tranche ;
- `ESTIMATED_PLAY` (0,25 s) : jusqu'où chercher le point calme autour d'une borne estimée ;
- la répartition des mots (`_strength`, les poids de `_spread`) ;
- la taille des morceaux (300 s) et l'effet des jointures de morceaux sur le texte ;
- la marge de la détection de voix.

Ses limites, à écrire dans le rapport : le desktop est une **référence, pas la vérité** (ses
temps par mot ont eux-mêmes quelques dizaines de millisecondes d'erreur) ; les deux modèles
diffèrent, donc une part des écarts vient du texte et non des temps ; l'encodage de l'export
ne se compare pas image par image (seulement durées, bornes et niveau du son aux jointures) ;
et la vitesse ne se mesure que sur le téléphone.

Toute constante changée dans `cut/` par rapport au desktop est notée dans `docs/NOTES.md`
avec la mesure qui la justifie, et les tests de parité du §11.1 gardent les valeurs du
desktop comme cas à part (`estimated=False`).

## 12. Les jalons

Chaque jalon se termine par : tests verts, `./gradlew assemblePriveDebug assemblePubliqueDebug`
vert, commit, push, ligne dans le §15.

**J0 — Squelette.** Copier de Podcasts ce que dit le §3.2 ; sous-module `speech` ; les deux
variantes ; manifeste du §6.1 ; icône provisoire ; écran d'accueil vide au thème Reader's.
*Acceptation* : les deux APK de débogage s'installent et s'ouvrent sur l'émulateur ; l'APK
public n'a pas de bibliothèque yt-dlp.

**J1 — La méthode de coupe.** Paquet `cut/`, `tools/golden.py`, `CutParityTest`.
*Acceptation* : toutes les fonctions du §3.1 (sauf `repair_word_timings`, `produce_video`,
`log_text`) à parité avec le desktop.

**J2 — Projets et ouverture.** `Project`, `Projects`, sélecteur de documents, permission
gardée, copie quand il le faut, écran « avant la transcription », liste « Reprendre »,
suppression. *Acceptation* : ouvrir, quitter, tuer l'app, rouvrir : le projet est là.

**J3 — Le service.** `WorkService`, `Live`, notification, `MODEL`, `PREPARE` complet (§6.3),
garde-fous, écran d'attente, reprise. Ajouter l'app aux `SIBLINGS` de readers-speech.
*Acceptation* : preuve n° 1 du §11.2 ; « Arrêter » depuis la notification ; refus propre
quand le modèle manque et qu'il n'y a pas de réseau.

**J4 — L'atelier, sans le son.** `PageView`, les trois outils, le geste en deux appuis,
garder/couper, annuler/rétablir, durée du montage, persistance. *Acceptation* : sur une
transcription de 25 min (≈ 3 500 mots) le défilement reste fluide et un appui surligne en
moins de 100 ms ressentis ; captures d'écran portrait et paysage regardées.

**J5 — Le lecteur.** `PlayerPanel` (ExoPlayer), outil Écouter, mot souligné, « Écouter le
montage ». *Acceptation* : la lecture du montage saute bien les coupes, vérifié par les
positions journalisées ; le bouton montre l'attente.

**J6 — L'export.** §9 en entier, feuille « Produire », écran de fin, journal .txt.
*Acceptation* : preuve n° 2 du §11.2, pour la vidéo, le carré et le son seul ; les deux
**À VÉRIFIER** du §9 tranchés et notés.

**J7 — Les temps des mots (mesure, puis décision).** Dans `~/code/readers-speech/src/main/cpp/jni.c` :
un drapeau global `setTokenTimestamps(boolean)` (faux par défaut : les autres apps ne
changent pas) qui met `params.token_timestamps = true`, et trois lectures
`segmentTokenCount / segmentTokenText / segmentTokenT0T1` (`whisper_full_n_tokens`,
`whisper_full_get_token_data`). Regrouper les jetons en mots (un jeton qui commence par une
espace ouvre un mot ; écarter les jetons spéciaux). **À VÉRIFIER** : avec la détection de
voix (VAD), les temps des jetons sont-ils remis sur le temps du fichier comme ceux des
segments ? Sinon, mesurer sans VAD.
Mesure : **le banc du §11.3** (à construire au début de ce jalon), méthode « répartition »
contre méthode « jetons », toutes deux comparées au desktop ; écart médian et 90ᵉ centile
des bornes de mots et des bornes de coupes en milieu de phrase.
*Décision* : adopter les jetons (`estimated = false`, `repair_word_timings` porté) si leur
erreur médiane est inférieure d'au moins un tiers **et** que le temps de transcription ne
monte pas de plus de 15 % ; sinon garder la répartition. Écrire les chiffres dans le journal
et dans `docs/NOTES.md`.

**J8 — La variante privée.** §10. *Acceptation* : une adresse YouTube et une adresse X
donnent chacune un projet transcrit ; preuve n° 3 du §11.2 ; partage d'une adresse depuis un
navigateur.

**J9 — Finitions.** Réglages ; six langues (en, fr, de, es, pt, ru) relues contre la règle
« pour n'importe quel utilisateur » ; messages d'erreur ; TalkBack sur les boutons ; icône
et bannière (`project_store_assets`) ; `README.md`, `PRIVACY.md` / `.fr.md`,
`docs/NOTES.md`, `fastlane/metadata/android/{en-US,fr-FR}` (description courte :
`feedback_app_descriptions`). *Acceptation* : aucun texte en dur ; les six langues affichées
une fois chacune à l'émulateur.

**J10 — 0.1.0 pour Pierre, et arrêt.** `assemblePriveRelease` → `gallaz-sign … --release-only`
(paquet né après le 2026-09-11) → `~/kDrive/apk/ReadersVideoEditor-prive-v0.1.0.apk`, et par
le bot Telegram s'il fait moins de 50 Mo. Dire à Pierre quoi essayer : une vidéo de 2 min
filmée au téléphone, une d'une heure branchée sur secteur, téléphone verrouillé ; relever les
temps (extraction, transcription par minute de son, export). **Ne pas publier.** La suite
(dépôt public, F-Droid `~/fdroid-repo`, gallaz.ch/apps, mode d'emploi, enregistrement du
paquet pour la vérification des développeurs Android, Google Play et ses déclarations de
service avec vidéos) attend son retour et se fait d'après les fiches `reference_fdroid_repo`,
`reference_apps_site`, `project_readers_manual`, `reference_android_developer_verification`,
`reference_play_console_publishing`.

## 13. Risques, du plus lourd au plus léger

1. **Précision des coupes au milieu d'une phrase** (§7). Parade : jalon 7 ; sinon l'outil
   reste bon pour couper par phrases, et il faut le dire dans la description.
2. **Transformer et les jointures** (§9). Parade de repli si les jointures sont mauvaises :
   exporter chaque morceau à part puis les assembler par `MediaMuxer` (les réglages
   d'encodage étant identiques), ce qui est la méthode du desktop.
3. **Budget de 6 h des services** sur Android 15+ : une vidéo de trois heures avec le modèle
   `haute` peut le dépasser. La reprise couvre le cas ; l'écran doit l'annoncer plutôt que
   de laisser croire à une panne.
4. **Mémoire** avec `haute` sur un téléphone de 6 Go : garde-fou du §6.3, et repli proposé
   sur `normale`.
5. **yt-dlp sans ffmpeg** (§10) : repli prévu.
6. **Source disparue ou permission perdue** : ligne « le retrouver » (§5).

## 14. Après la 0.1 (ne pas commencer sans demande)

- Légendes incrustées façon réseaux sociaux (`caption_cards`, lignes 3293–3360 du desktop)
  par `OverlayEffect` / `TextOverlay`.
- Lire un .srt choisi par l'utilisateur à la place de la transcription.
- Mode lecture (la page seule) et « enregistrer le texte ».
- En privé : sous-titres de YouTube comme transcription toute faite.
- Fichier WAV en sortie.

## 15. Journal

| Date | Jalon | État, mesures, décisions |
|---|---|---|
| 2026-11-11 | plan | Dossier et dépôt créés ; rien n'est codé. |
| 2026-11-11 | plan | Ajout du banc mobile contre desktop (§11.3) ; il remplace la mesure sur voix synthétique au jalon 7. |
| 2026-11-11 | J0 | Squelette : kit Reader's de Podcasts, sous-module `speech` (0d57014), variantes `prive`/`publique`. **Media3 1.11.1** (dernière stable) ; elle est compilée en Kotlin 2.2, d'où **Kotlin 2.2.10** (Podcasts est en 2.0.21 ; AGP reste 8.7.3). llama.cpp exclu de l'APK (`packaging.jniLibs.excludes`) : −17 Mo. APK de débogage : public 37,7 Mo, privé 74 Mo ; le public ne contient ni `libpython` ni yt-dlp. Les deux s'installent et s'ouvrent sur l'émulateur api36 (versionCode 1 / 1001). |
| 2026-11-11 | J1 | Paquet `cut/` (Kotlin pur) : `Speech`, `Spread`, `Tokens` (dont `repairWordTimings`), `Cuts`, `Pieces` (placé dans `cut/` et non `work/` : il est pur, donc testable sans appareil), `Sound` (`ArraySound`, `PcmFileSound`). `tools/golden.py` (voix espeak-ng de 27,8 s + bruit de fond semé, reproductible octet pour octet) ; `CutParityTest` : 10 tests, 180 cas de `compute_cuts`, **parité exacte (écart < 10⁻⁹ s)**. Deux points de portage à connaître : `round(x, 3)` de Python refait par `BigDecimal` HALF_EVEN, `numpy.percentile` refait dans son ordre d'opérations ; et le desktop joint un signe isolé à son mot par une **espace insécable** (`\u00a0`), invisible dans le source. |
| 2026-11-11 | J2 | `Project` / `Projects` (écritures atomiques `tmp` + `fsync` + `rename`), sélecteur de documents avec permission gardée, partage et « ouvrir avec » (alias « Monter avec Reader's Video Editor ») avec copie dans le projet et jauge, page du projet avant transcription (langue, qualité, transcrire, supprimer), « le fichier d'origine n'est plus là — le retrouver » (même durée à la seconde exigée). Textes centralisés dans `tools/strings.py` (six langues, génère les `strings.xml`). `tools/test_media.sh` fabrique les vidéos d'essai (mire + espeak-ng). Vérifié sur l'émulateur : ouvrir par le sélecteur, tuer l'app, rouvrir → le projet est là ; partage depuis l'app Fichiers → copie identique (24 067 209 octets) ; suppression ; fichier d'origine retiré puis retrouvé. Un fichier illisible (droit refusé) est distingué d'un fichier qui n'est pas une vidéo. |
| 2026-11-11 | J3 | `WorkService` (type `mediaProcessing` dès l'API 35, `dataSync` pour un téléchargement, changé à chaque tâche), `Live`, `Prepare` (extraction → bornes → morceaux de 5 min écrits un par un → jetons + paragraphes), garde-fous place et mémoire, notification avec « arrêter », ligne « reprendre la transcription » en tête de l'accueil. readers-speech dba65c3 : l'app ajoutée aux apps sœurs (et Reader's Phone, qui manquait dans `<queries>`). **Preuve n° 1 (§11.2)** sur 25 min : processus tué pendant le 3ᵉ morceau, rouvert, repris → morceaux 0–1 non refaits (dates identiques à la ms), texte final **identique mot pour mot et temps compris** à une transcription d'une traite (3 424 mots). « Arrêter » par la notification : service et notification disparus. Sans réseau ni modèle : refus clair ; avec réseau : modèle de 190 Mo téléchargé en 25 s. Place insuffisante : refus avant de commencer. **Deux corrections tirées des essais** : (1) la détection de langue a pris une voix française pour de l'anglais et whisper a **traduit** → un nouveau projet part désormais de la langue du téléphone, la détection reste un choix explicite ; (2) l'extraction était lente (105 s pour 25 min sur l'émulateur, un sinus par coefficient) → `cut/Resampler` polyphase en flux, mêmes échantillons que le module (écart < 10⁻⁴, `ResamplerTest`), **17 s pour 25 min**. Transcription `normale` sur l'émulateur : ≈ 70 s par morceau de 5 min (≈ 14 min par heure de son ; à mesurer sur le téléphone). AVD dédié `rve` (16 Go, port 5586) : l'AVD partagé `api36` était plein. |
| 2026-11-11 | J4 | Atelier : `Workshop` (plages, mode garder/couper qui ne touche pas aux plages, outils, annuler/rétablir sur 100 états, `selection.json` écrit 300 ms après le dernier changement), `PageView` (un `BasicText` par paragraphe sur une `AnnotatedString`, table caractère → jeton, `getOffsetForPosition` au toucher, l'espace entre deux mots surlignés peint d'un seul trait, passages sans paroles en italique atténué), barre d'outils de boutons compacts (`Seg`) : les lignes du kit, faites pour des listes, tronquaient tout. Durée du montage calculée par `Cuts.compute` sur le son, en tâche de fond. Paysage : commandes à gauche, page à droite. Vérifié sur 25 min (3 424 mots, 150 paragraphes) : geste en deux touches, mot seul (deux fois le même mot), effaceur, mode coupe (barré), sélection rechargée après mort de l'app ; défilement rapide 3 % d'images en retard (médiane 17 ms) et surlignage 19 ms en médiane / 31 ms au 95ᵉ centile, **sur un émulateur à rendu logiciel**. |
| 2026-11-11 | J5 | Lecteur : `Playback` (ExoPlayer interrogé toutes les 40 ms), `Picture` (`PlayerView` sans commandes, à sa forme), `PlayerControls` (−5 s, lecture avec état d'attente « … », +10 s, position, « écouter le montage » / « arrêter l'écoute »). Outil « écouter » : lecture depuis le mot touché ; appui sur l'heure d'un paragraphe : lecture de là ; mot entendu souligné ; la page suit la lecture sauf si on l'a fait défiler dans les 3 dernières secondes ; pause quand l'app passe en arrière-plan. Écouter le montage (3 morceaux, journal) : sauts à **3 à 25 ms** après leur repère, arrêt après le dernier morceau. Image : 26 % de la hauteur au plus en portrait, colonne de gauche en paysage. |
| 2026-11-11 | J6 | Export : `Exporter` (Transformer 1.11.1, H.264 + AAC 192 kbit/s, débit vidéo selon la hauteur, `Presentation.createForAspectRatio` pour le carré, `createForShortSide(1080)` au-delà de 1080, HDR → SDR par OpenGL), `FadeAudioProcessor` (cosinus surélevé = `hsin`), `FadeToBlack` (`RgbMatrix`), `EditLog` (journal du desktop, dans la langue du téléphone), feuille « produire » (fondu, vidéo/son seul, fondu au noir, carré), jauge + « arrêter », écran de fin regarder/partager/fermer ; fichier dans `Movies/Reader's Video Editor/` (`_edit`, `_edit 2`…), son seul dans `Music/…`, journal dans `Documents/…`. **Les deux « À VÉRIFIER » du §9 tranchés** : (1) les noms réels sont `EditedMediaItemSequence.withAudioAndVideoFrom`, `Composition.Builder(sequence).setHdrMode`, `Effects(audioProcessors, videoEffects)`, `RgbMatrix.getMatrix(µs, hdr)` ; (2) le temps reçu par un effet vidéo est celui **de la ligne du montage** (2ᵉ morceau à 3 867 000 µs, 3ᵉ à 12 575 333 µs), ni celui de la source ni zéro : le premier temps reçu sert de début du morceau (juste à une image près). **Preuve n° 2 (§11.2)** sur 3 morceaux de la vidéo de 25 min : export en **4,7 s** sur l'émulateur ; durée 19,663 s pour 19,616 s attendues (+47 ms) ; compteurs de la mire de part et d'autre des jointures conformes aux coupes (pas d'image figée ni de trou) ; luminosité en cosinus de 128 à 1 jusqu'à la jointure puis remontée symétrique sur 0,5 s ; son au raccord : crête 0,0005 et 0,0022 pour une voix à 0,03–0,09, plus grand saut d'échantillon 10 fois sous le 99,9ᵉ centile du fichier. Carré : 360×360. Son seul : M4A sans vidéo, 0,8 s. Non éprouvé : l'échec d'un encodeur (`ExportException` → message et « fermer »). |
| 2026-11-11 | J7 | Banc construit (§11.3) : `bench/phone_whisper.c` (jumeau de `jni.c`, mêmes sources vendorisées, mêmes paramètres ; `bench/build.sh`), `bench/run.py`, `bench/SOURCES.md` (4 lectures LibriVox, 27 min), `bench/RAPPORT.md`. Écart au plan : l'étape « jetons → coupes » de la chaîne téléphone est appelée dans sa forme Python du desktop au lieu d'un `Chain.kt` JVM, ce que la parité exacte prouvée au J1 rend équivalent. **« À VÉRIFIER » tranché par le code** : la copie vendorisée a `whisper_full_get_token_t0/t1`, qui remettent les temps des jetons sur la ligne du fichier malgré la VAD. **Décision : la répartition (A) reste**, les temps des jetons (B) sont rejetés — pires sur les mots partout (ex. 130 contre 88 ms), mieux de 25 % seulement sur les coupes en milieu de phrase, et jusqu'à +46 % de temps de transcription ; le critère (un tiers de mieux, ≤ +15 % de temps) n'est pas rempli ; readers-speech n'est pas modifié. **`ESTIMATED_PLAY` 0,25 → 0,15 s sur le téléphone** : meilleur sur les huit chiffres (médiane et 90ᵉ centile, 4 lectures), test de parité gardant 0,25. Constat à dire à Pierre : une coupe en milieu de phrase tombe en médiane à 150–200 ms de celle du desktop, et une sur dix à plus de 0,4 s. Détail : `docs/NOTES.md`. |
| 2026-11-11 | J8 | Variante privée : `Fetcher` (yt-dlp, mise à jour au plus une fois par jour avant de chercher, reconnaissance des avertissements de YouTube), `Mux` (image H.264 et son AAC assemblés par `MediaMuxer`, sans ffmpeg), `RemoteUi` (champ d'adresse) et textes dans `src/prive` seulement (`tools/strings.py` table `PRIVE`), alias de partage `text/plain` dans le manifeste privé, tâche `FETCH` du service (dossier réservé puis supprimé en cas d'échec). **Correction tirée de l'essai** : le yt-dlp livré (2025.11.12) était refusé par YouTube avec de simples avertissements, non reconnus → mise à jour quotidienne préalable (2026.11.04 obtenue). Écart au plan : après le téléchargement, le projet **attend sur sa page** au lieu d'enchaîner la transcription, pour qu'on choisisse la langue (une vidéo anglaise sur un téléphone français serait sinon traduite). Vérifié : YouTube 1080p en deux pistes assemblées (60 s, H.264 1920×1080 + AAC, 52 s de téléchargement) ; X par partage d'un texte contenant l'adresse (52 s de vidéo en 15 s) ; vidéo YouTube parlée téléchargée puis transcrite (117 mots justes) ; deux vidéos musicales → « aucune parole », confirmé par le jumeau sur le poste. **Preuve n° 3** : APK public sans `libpython`/yt-dlp et sans aucun texte nommant YouTube ou X. |
| 2026-11-11 | J9 | Réglages (thème, police, taille, alignement, vibration ; langue et qualité des nouveaux projets ; modèles présents avec taille et « supprimer », ou « gardé par une autre app Reader's » ; en privé le téléchargeur de vidéos, sa version et « le mettre à jour » ; à propos : version, licence, code source). Boutons à symbole (▶ ❚❚ …) lus par TalkBack (« lire », « pause », « chargement »), rôle bouton et état choisi sur la barre d'outils. Icône et bannière (`store-icon`, `store-banner`) dans `docs/` et `fastlane/`, README (bannière, description, points-clés, construction), `PRIVACY.md` / `.fr.md`, fiches fastlane en-US et fr-FR (résumé ≤ 80 caractères). 181 textes en six langues, aucun en dur. **Épreuve des six langues** (accueil + atelier, variante privée qui contient tous les textes) : aucun reste d'anglais ; **trois défauts trouvés et corrigés** : (1) les messages d'erreur étaient enregistrés en toutes lettres, donc figés dans la langue du moment → codes gardés avec le projet, textes écrits à l'affichage (`ui/ErrorText.kt`) ; (2) une vidéo sans parole proposait « réessayer » et « reprendre la transcription » sans fin → état « aucune parole entendue », ni l'un ni l'autre ; (3) libellés tronqués en allemand et en russe → raccourcis. La version publique refuse de s'installer par-dessus la privée (code 1 contre 1001), comme prévu. |
| 2026-11-11 | J10 | `assemblePriveRelease` → `gallaz-sign --release-only` → **`~/kDrive/apk/ReadersVideoEditor-prive-v0.1.0.apk`** (66,7 Mo, versionCode 1001, signature v3 clé gallaz b9c722e0, non déboguable ; au-dessus des 50 Mo du bot Telegram : kDrive seulement). L'APK signé lui-même éprouvé sur l'émulateur x86_64 : ouverture, téléchargement du modèle, transcription, surlignage, export en 3,2 s. **Non éprouvé : la partie arm64, et toute vitesse sur un vrai téléphone.** Ajout en cours de route, à la demande de Pierre : mise à jour régulière de yt-dlp (au plus une fois par jour avant de chercher, à nouveau sur refus, à la main dans les réglages, affichée pendant qu'elle se fait). Arrêt ici : **rien n'est publié** (dépôt toujours privé, ni F-Droid, ni site, ni Play) en attendant l'essai de Pierre. |
| 2026-11-12 | 0.1.2 | Retour de Pierre : le geste en deux appuis est peu ergonomique, il veut du « standard ». Remplacé par la sélection de texte du téléphone (appui long, glisser, deux poignées, défilement automatique au bord), actions Surligner / Effacer / Écouter / ✕ à la place de la ligne des modes pendant la sélection ; les trois outils disparaissent, l'appui court écoute toujours. Éprouvé sur l'émulateur `rve` avec un projet fabriqué (312 mots, voix de synthèse) : appui long + glisser, poignée tirée jusqu'au bord (la page défile), surligner, sélection dans du surligné, effacer, appui court. **Pas éprouvé sur un vrai téléphone.** |
| 2026-11-12 | 0.1.3 | À la demande de Pierre, les deux gestes sont gardés : réglage « choisir un passage » (`Settings.twoTouches`, faux par défaut = sélection du téléphone). Éprouvé sur l'émulateur `rve` dans les deux modes, bascule comprise. Vu en passant, sans rapport : en rouvrant un projet, l'image reste noire jusqu'à la première lecture (émulateur à rendu logiciel ; à regarder sur le téléphone). |
| 2026-11-14 | 0.1.4 | Publicités proposées comme coupes, alignées sur le desktop 1.12.0 (347cadb) : mêmes listes STRONG / WEAK / EXCEPTIONS (`cut/AdPatterns.kt`, copie de `AD_STRONG`/`AD_WEAK`/`AD_EXCEPTIONS`), même règle (une forte, ou deux faibles différentes ; paragraphes par `paragraph_spans` ; voisins fusionnés à travers les passages sans paroles ; SponsorBlock prime sur le texte qui le chevauche ; clés `sb:`/`tx:` à 0,1 s ; rien de proposé qui soit déjà hors du montage ; accepter = `with_cuts`), tests du desktop portés (`AdsTest`, `RemoteSkipsTest`). `ads.json` du projet comme sur le desktop (`video`, `checked`, `sponsorblock`, `dismissed`). Variante privée : SponsorBlock interrogé après le téléchargement d'une vidéo YouTube (4 premiers caractères du SHA-256 de l'id), à nouveau à l'ouverture tant que `checked` manque ; réglage, oui par défaut. Interface : barre « N passages ressemblent à de la publicité — tout couper / examiner / ignorer », chaque passage encadré d'un trait pointillé, en italique pâle, avec son nom et « couper / garder ». Android ne connaît pas `UNICODE_CHARACTER_CLASS` (IllegalArgumentException, vérifié par dalvikvm) mais son `\b`/`\w` est déjà Unicode : repli sans le drapeau, détection russe vue sur l'émulateur. Éprouvé sur l'émulateur `rve` (projet fabriqué, voix espeak-ng, en/fr/ru), interrogation réelle de SponsorBlock comprise ; **pas vu** : le chemin complet téléchargement YouTube → interrogation (aucune vidéo YouTube téléchargée), un vrai téléphone, une vraie transcription whisper d'une publicité. |
