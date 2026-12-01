# Plan de développement 2.3.0

Version qui suit la 2.2.4. Elle apporte le cadre de performance demandé par la DAP (cibles, indicateurs, rapports), le transfert d'échantillons entre laboratoires, et les points relevés sur la 2.2.3 qui n'ont pas été traités en 2.2.4.

La 2.2.4 apporte, et ce plan ne reprend donc pas : la nature du prélèvement comme second référentiel, la fenêtre de saisie des dates d'étape, le contrôle des étapes par profil (un convoyeur n'accepte ni ne rejette), l'arrêt du TAT d'un dossier clos, le kilométrage par mois dans les rapports du convoyeur et du district, plusieurs manuels de procédure, et l'écran de synchronisation OpenELIS expliqué.

Sources :
- diligences de la DAP du 05/10/2026 (indicateurs, seuils, canevas de rapport) ;
- `docs/BACKLOG_2.3.0.md` (points relevés sur la 2.2.3, repris en bloc 5) ;
- `docs/REPONSES_OBSERVATIONS_18_11_2026.md` (observations de la recette de la 2.2.3 reportées en 2.3.0, reprises en bloc 5) ;
- `docs/DOSSIER_DAP_2.2.3.md` (données à trancher par la DAP, reprises en bloc 6).

Dépôts concernés : `lstracker_web` (Java 17, Spring Boot, Thymeleaf, PostgreSQL, Liquibase) et `lstracker_mobile` (Flutter).

Charges : jours de développement, hors recette.

---

## Décisions à obtenir avant ou pendant le développement

Chaque bloc indique s'il dépend de l'une d'elles. Un bloc dépendant ne démarre pas sur une hypothèse : il attend la décision ou il est réduit à ce qui n'en dépend pas.

| N° | Décision | Qui | Blocs concernés |
|---|---|---|---|
| D1 | Cibles de durée par étape du parcours (les cibles de TAT par type d'examen sont connues) | DAP | 1 |
| D2 | Période de référence des taux : échantillons collectés sur la période (cohorte, recommandé) ou événements survenus sur la période | DAP | 2, 3 |
| D3 | Destinataires, périodicité et validation des rapports ; format exact des modèles | DAP, avec l'UCP-FM | 3 |
| D4 | Liste des motifs de transfert ; circuit ou trajet ponctuel pour la collecte de transfert | DAP | 4 |
| D5 | Laboratoires proposés à un superviseur : situés dans sa zone, ou recevant les échantillons de sa zone | DAP | 5.2 |
| D6 | Sort des échantillons sans collecte (3600 et 3601 en base de test, liste complète en production) | DAP | 6.1 |
| D7 | Corrections des données des points 8 à 11 du dossier DAP (dates d'étape manquantes, sites de collecte, délais anormaux, type « Autre ») | DAP | 6.2 |
| D8 | Poste laboratoire web : 2.3.0 ou version suivante | Chef de projet | 7 |

---

## Règles de travail

- Une branche par bloc, commits au format du dépôt (`feat(portée): message en français`), PR vers `main`, aucune fusion sans revue.
- Contrôles d'autorisation côté serveur, refus par défaut : un rôle non global sans affectation exploitable ne voit rien. Toute nouvelle requête applique le périmètre de l'utilisateur, avec un test d'intégration PostgreSQL (Testcontainers) qui le prouve, sur le modèle de `ZoneSupervisorAccessIntegrationTest`.
- Tout nouvel indicateur entre dans le contrôle de cohérence (`/coherence`) : même valeur sur le tableau de bord, la répartition, les rapports et les exports, et additivité site › district › région.
- Modifications de schéma et de données de référence par changeset Liquibase uniquement.
- `CHANGELOG.md` rédigé au dernier bloc, à partir des commits.
- Libellés en français, sans tiret cadratin ni demi-cadratin dans les textes affichés. Un libellé nomme ce qu'il compte (échantillons ou résultats). « Circuit » désigne uniquement la tournée du convoyeur.
- Validation sur données réelles avant fusion : base de développement restaurée depuis la production, contrôle de cohérence au vert sur plusieurs combinaisons de filtres, et test navigateur avec les comptes de test (`testregion`, `testdistrict`, `testmanager`).

---

## Bloc 1. Cibles paramétrables (≈ 3 j)

Dépend de D1 pour les cibles par étape ; les cibles de TAT et les seuils sont connus.

- Table des cibles : indicateur (TAT, durée d'étape, taux de rendu, taux de rejet…), étape le cas échéant, type d'échantillon facultatif (absent = valeur par défaut), valeur, unité (jours, pourcentage), sens (« au plus » ou « au moins »), actif, auteur et date de modification.
- Écran Administration › Cibles, réservé aux administrateurs nationaux (lecture pour le pilotage national), journalisé.
- Valeurs initiales par changeset, issues des diligences de la DAP :
  - TAT : EID 21 j, CV 14 j, TB 3 j, HPV 14 j ;
  - taux de rendu des résultats : au moins 95 % ;
  - taux de rejet : moins de 2 %.
- Coloration : vert si la valeur respecte la cible, rouge sinon, gris s'il n'existe pas de cible. Appliquée à la colonne TAT de la répartition, à celle de la liste des échantillons (affichée sans couleur depuis la 2.2.4), aux cartes concernées et au tableau « Durée médiane par étape ». La heatmap relative actuelle de ce tableau est remplacée par la coloration par cible quand une cible existe pour la case, et conservée sinon.
- Infobulle : la cible appliquée et sa source (type d'échantillon ou valeur par défaut).

Critères : modifier une cible change la couleur sans redéploiement ; un type sans cible propre prend la valeur par défaut ; un profil de consultation ne peut pas modifier une cible (403 côté serveur).

---

## Bloc 2. Trois indicateurs du cadre de performance DAP (≈ 2 j)

Dépend de D2 pour la période de référence ; à défaut de décision, retenir la cohorte des échantillons collectés sur la période et l'afficher.

| Indicateur | Formule | Seuil (bloc 1) |
|---|---|---|
| Taux de rendu des résultats | Résultats rendus aux sites / échantillons conformes reçus au laboratoire (reçus moins non conformes) | ≥ 95 % |
| Taux de résultats rendus dans le délai | Résultats rendus dans le délai cible du type / résultats rendus aux sites. Délai = TAT, de la collecte à la remise au site | Cible de TAT du type |
| Taux de rejet | Échantillons non conformes / échantillons reçus au laboratoire | < 2 % |

- Calcul par type d'échantillon, puis global ; numérateur et dénominateur affichés au survol.
- Affichage : cartes du tableau de bord, colonnes de la répartition par zone et ligne « Détails », avec la coloration du bloc 1.
- Une règle de calcul unique, partagée par le tableau de bord, la répartition, les rapports (bloc 3) et le contrôle de cohérence.

Critères : valeurs identiques sur tous les écrans pour les mêmes filtres ; additivité des numérateurs et dénominateurs entre niveaux géographiques ; règle écrite à l'écran (pastille « i »).

---

## Bloc 3. Rapports selon les modèles de la DAP (≈ 5 à 6 j)

Dépend de D2 et D3. Les modèles proposés par la DAP figurent dans le canevas des diligences du 05/10.

- Rendu en trois formes à partir d'une même requête et d'un même objet de données : affichage à l'écran sur le web, puis export Excel et export PDF. Les trois donnent les mêmes chiffres.
- PDF : Jasper, déjà utilisé par les rapports existants. Excel : génération côté serveur (Apache POI), une feuille par section, en-tête avec période, périmètre, filtres, auteur et date.
- Sections du canevas :
  1. Convoyage : échantillons collectés par type d'examen (BI, BS, CV, EID, HPV, TB, PrEP, IVSA, SURV, Autres), et kilométrage par mois selon la règle des rapports du convoyeur et du district.
  2. Réception par catégorie de laboratoire : laboratoires de région ou de district, CAT, plateforme de biologie moléculaire, avec les examens acceptés par catégorie (matrice paramétrable, pas codée en dur).
  3. Gestion des non-conformités : rejets par type d'examen, et par motif (avec la part de « motif non renseigné », 62 sur 64 en base de test).
  4. Rendu des résultats : résultats récupérés au laboratoire, résultats transmis aux sites, par type.
  5. Fonctionnalité du système : régions, districts et établissements sanitaires actifs sur la période.
  6. Les trois indicateurs du bloc 2, avec leurs seuils.
- Périmètre : chaque utilisateur ne produit que le rapport de son périmètre ; le rapport national est réservé aux profils nationaux.
- Journalisation de chaque génération.

Critères : pour un même rapport, les valeurs à l'écran, dans l'Excel et dans le PDF sont identiques et égales à celles du tableau de bord (contrôle ajouté à `/coherence`) ; un superviseur ne peut pas générer un rapport hors de sa zone.

---

## Bloc 4. Transfert d'échantillons entre laboratoires, web et mobile (≈ 10 à 12 j)

Origine : demande N5. Dépend de D4.

### Besoin

Un laboratoire qui a reçu un échantillon peut le transférer vers une autre destination (rupture d'intrants, panne d'automate, plateau technique absent). Le transfert est initié par le laboratoire ; un convoyeur vient chercher l'échantillon et le dépose à la nouvelle destination. Un échantillon peut ainsi passer par plusieurs laboratoires. Transfert à l'unité et par lot. Il en découle deux sortes de collecte : la collecte d'origine (au site de prélèvement) et la collecte de transfert (au laboratoire).

### Modèle de données

- `sample_transfer` : échantillon, laboratoire d'origine du transfert, laboratoire de destination, motif (référentiel paramétrable), lot facultatif, statut (demandé, collecté, déposé, annulé), initiateur, date de demande, convoyeur, date de collecte, date de dépôt.
- `sample_transfer_batch` : référence, laboratoire initiateur, destination, nombre d'échantillons, statut.
- Type de collecte sur l'événement de collecte : `ORIGINE` ou `TRANSFERT`.
- L'échantillon garde son laboratoire de destination initial ; la destination courante est celle du dernier transfert non annulé. Examiner le champ existant `sample_referring_id` avant de créer de nouveaux champs.

### Écrans

- Web : action « Transférer » sur un échantillon reçu et sur une sélection (lot), depuis la liste des échantillons du laboratoire, avec destination et motif ; liste « Transferts en attente de collecte » ; annulation tant que non collecté. Ces actions seront reprises dans le poste laboratoire (bloc 7) quand il existera.
- Mobile, laboratoire : mêmes actions que sur le web.
- Mobile, convoyeur : les transferts à collecter apparaissent dans ses tâches, au même titre que les collectes au site ; collecte et dépôt à l'unité ou par lot.
- Mobile, biologiste : suivi des transferts émis et reçus.
- Fiche de l'échantillon : succession des laboratoires.

### Règles

1. TAT : de la collecte d'origine à la remise du résultat au site, transferts compris. Indicateur « échantillons transférés » et délai propre au transfert (demande › dépôt).
2. Non-conformité imputée au laboratoire qui refuse, y compris après transfert.
3. Périmètre : les utilisateurs des deux laboratoires voient l'échantillon ; le site d'origine continue de le suivre. Un superviseur garde la règle des sites de collecte de sa zone.
4. Un échantillon transféré n'est jamais compté deux fois comme collecté : les collectes de transfert sont comptées à part. Le contrôle de cohérence le vérifie.
5. Synchronisation OpenELIS : le résultat attendu est celui du laboratoire final ; vérifier le mécanisme de rapprochement actuel (numéro labo) avant développement.
6. Rapports (bloc 3) : transferts émis et reçus par laboratoire et par motif.
7. Kilométrage : le trajet de transfert est un trajet à part entière (selon D4), compté une fois dans le kilométrage par mois.
8. Étapes par profil : la demande de transfert est une étape de laboratoire, la collecte et le dépôt du transfert des étapes de convoyeur, avec le contrôle par profil de la synchronisation.
9. Compatibilité : un mobile non mis à jour continue de fonctionner sans voir les transferts ; l'API refuse proprement une action de transfert venant d'une version trop ancienne.

Critères : un transfert complet (demande, collecte, dépôt, résultat) se suit sur la fiche et sur le tableau de bord sans double comptage ; transfert par lot de 20 échantillons en une opération ; tests d'intégration PostgreSQL sur le périmètre des deux laboratoires.

---

## Bloc 5. Points relevés sur la 2.2.3 (≈ 6 à 8 j)

Points 5.1 à 5.7 : détail dans `docs/BACKLOG_2.3.0.md`. Points 5.8 à 5.12 : observations de la recette du 18/11/2026, détail dans `docs/REPONSES_OBSERVATIONS_18_11_2026.md`.

| N° | Point | Où | Dépend de |
|---|---|---|---|
| 5.1 | Fiche échantillon en lecture seule pour les profils de consultation ; un profil de consultation qui ouvre la fiche de modification est renvoyé vers la lecture seule | web | |
| 5.2 | Liste des laboratoires proposée à un superviseur, selon la règle retenue ; choisir un laboratoire n'élargit jamais le périmètre | web | D5 |
| 5.3 | Lien collecte › trajet : le mobile enregistre le trajet (donc le circuit) à la collecte et la synchronisation transmet `ride_id` ; collecte sans trajet toujours acceptée pour les anciens mobiles | mobile, API | |
| 5.4 | Changement de mot de passe imposé sur le mobile quand `password_reset` est vrai, avec le point d'accès d'API correspondant ; le serveur pourra ensuite refuser les appels d'un compte dont l'indicateur reste levé | mobile, API | |
| 5.5 | Carte « Circuits » : mention « 5 premiers circuits sur M » et accès à la liste complète | web | |
| 5.6 | Écart entre la liste des échantillons et la ligne de la répartition (2 échantillons pour un superviseur) : identifier la date de référence en cause, aligner la liste sur la répartition, afficher la date de référence utilisée | web | |
| 5.7 | Remplacer l'appel déprécié `Liquibase.update` dans l'utilitaire de test `PostgresSchema` | tests | |
| 5.8 | Dépôt au laboratoire et récupération des résultats (convoyeur) : rappel, en lecture seule, du site, du kilométrage d'arrivée au site, des dates de prélèvement et de collecte ; consigne de kilométrage (« Doit être > … km ») mise en évidence | mobile | |
| 5.9 | Cartes des échantillons : date de collecte dans les listes du laboratoire, site de collecte dans les cartes « Résultats prêts » (le serveur transmet ce site depuis la 2.2.4) | mobile | |
| 5.10 | Acceptation et rejet (laboratoire) : rappel, en lecture seule, des dates de prélèvement et de collecte | mobile | |
| 5.11 | Résultats prêts en lot : libellés « réalisation » et « validation » alignés sur le bulletin de résultat d'OpenELIS ; date d'acceptation rappelée en lecture seule | mobile | |
| 5.12 | Natures du bilan et du prélèvement lues dans le référentiel du serveur (`/api_v2/meta/full`, publié depuis la 2.2.4) au lieu des listes fixes du mobile, pour qu'un type créé sur le web soit proposé à la saisie | mobile | |

---

## Bloc 6. Données (≈ 1 à 3 j)

- 6.1 Échantillons sans collecte : appliquer la décision D6 sur les échantillons concernés, puis changeset `VALIDATE CONSTRAINT ck_sample_collection_or_requester`. Aucune correction manuelle en base sans décision écrite.
- 6.2 Points 8 à 11 du dossier DAP, selon D7 : dates d'étape manquantes des dossiers clos (date retrouvée ou date de substitution signalée), échantillons sans site de collecte, échantillons restés à l'étape « Transmis » sans numéro labo, reclassement du type « Autre ». Corrections en masse par changeset qui conserve les valeurs d'origine ; contrôle de cohérence au vert après application.

---

## Bloc 7. Poste laboratoire sur le web (≈ 4 à 5 j) : selon D8

Les techniciens de laboratoire disposent d'ordinateurs connectés ; les actions qu'ils font sur le mobile doivent aussi être possibles depuis le web.

- Actions reprises du mobile : accepter un échantillon déposé (avec saisie du numéro labo, nécessaire à la synchronisation OpenELIS) ; rejeter (motif, commentaire, date) ; début et fin d'analyse ; analyse échouée ; résultats prêts (date de validation biologique obligatoire), à l'unité et par lot ; transfert (bloc 4) ; tableau de bord labo et détail d'un échantillon.
- Module réservé aux profils de laboratoire, limité aux laboratoires affectés.
- Une seule logique métier : le web appelle les mêmes services de transition d'état, les mêmes contrôles d'étape par profil et la même fenêtre de saisie des dates que la synchronisation mobile.
- Conflits avec un mobile hors ligne : une étape déjà franchie n'est jamais rétrogradée par une synchronisation plus ancienne ; le conflit est journalisé.
- Canal d'origine (web ou mobile) enregistré dans le journal d'activité.
- Hors champ : files de travail, recherche par code-barres (douchette).

---

## Bloc 8. Scripts d'installation et de mise à jour (≈ 2 à 3 j)

Objectif : une installation et une mise à jour en une commande, sans édition manuelle de l'image. Une mise à jour faite à la main expose à trois erreurs : variables d'environnement perdues avec l'ancien dossier, confusion entre tag, tag `sha-` et empreinte d'image, dossier de bundle réutilisé.

- `scripts/install.sh <demo|prod> <version>` : télécharge le bundle de la release et sa somme de contrôle, vérifie l'intégrité, extrait dans un dossier versionné, génère `.env.<env>` à partir de l'exemple avec des secrets aléatoires (si aucun `.env` n'existe), refuse de démarrer tant qu'il reste un `CHANGE_ME`.
- `scripts/update.sh <demo|prod> <version>` :
  1. vérifie la release (bundle, somme de contrôle, image publiée) ;
  2. résout l'image en **empreinte** (`@sha256:`) et vérifie ses labels (date, commit = commit du tag) ;
  3. conserve le `.env.<env>` existant : il est stocké hors des dossiers de version (`/opt/lstracker/<env>/.env`), et le script signale les variables nouvelles du `.env.example` ;
  4. sauvegarde la base (dump horodaté, taille contrôlée) et l'empreinte de l'image en cours ;
  5. ne recrée que le service applicatif, attend le healthcheck, vérifie que les changesets Liquibase sont passés ;
  6. en cas d'échec, propose le retour arrière automatique (image précédente et restauration du dump).
- `scripts/rollback.sh <demo|prod>` : retour à l'image et au dump enregistrés par la dernière mise à jour.
- Garde-fous : refus d'une version déjà déployée sauf option explicite ; refus d'un `.env` qui changerait le mot de passe d'une base existante ; journal de chaque opération dans `/opt/lstracker/<env>/deploy.log`.
- Vérification de sécurité intégrée : alerte si un conteneur de la pile publie un port de base de données sur `0.0.0.0`.
- Documentation : `docs/DEPLOYMENT.md` réécrit autour de ces trois scripts.

Critères : mise à jour de la démonstration de la 2.2.4 vers la 2.3.0 par la seule commande `update.sh demo 2.3.0` ; retour arrière testé ; aucune valeur secrète affichée à l'écran.

---

## Bloc 9. Vérification et documentation (≈ 2 j)

- `docs/RECETTE_2.3.0.md` : un scénario par point, avec compte de test et résultat attendu.
- `CHANGELOG.md`, `docs/NOTE_VERSION_2.3.0_FR.md`, `docs/IMPACTS_MANUEL_2.3.0.md`.
- Mobile : version `2.3.0`, CHANGELOG.
- Mise à jour du dossier DAP pour les décisions prises et restantes.

---

## Ordre de réalisation

Blocs indépendants les uns des autres, sauf :
- 1, 2 et 3 se font dans cet ordre (cadre de performance) ; la règle de calcul unique du bloc 2 sert ensuite au bloc 4, qui s'y branche pour ne pas compter deux fois un transfert ;
- 4 côté mobile, 5.3 et 5.4 attendent la publication du contrat d'API du transfert (`docs/API_TRANSFERT.md`), écrit avant les écrans web du bloc 4 ;
- 4 et 5.6 touchent la liste des échantillons (action « Transférer », date de référence) : 5.6 est fusionné d'abord ;
- 5.8 à 5.12 se regroupent dans une même version du mobile ;
- 7, s'il est retenu, après la fusion du bloc 4 ;
- 8 peut être fusionné dès qu'il est prêt ; 9 vient en dernier.

Ordre de fusion conseillé : 8, 5 et 6, 1 à 3, 4, 7, 9.

## Synthèse des charges

| Bloc | Charge |
|---|---|
| 1. Cibles paramétrables | 3 j |
| 2. Trois indicateurs DAP | 2 j |
| 3. Rapports modèles DAP | 5 à 6 j |
| 4. Transfert web et mobile | 10 à 12 j |
| 5. Points relevés sur la 2.2.3 | 6 à 8 j |
| 6. Données | 1 à 3 j |
| 8. Scripts d'installation et de mise à jour | 2 à 3 j |
| 9. Vérification et documentation | 2 j |
| **Total sans poste laboratoire** | **≈ 31 à 39 j** |
| 7. Poste laboratoire web, si retenu | + 4 à 5 j |

## Hors champ

Déploiement en démonstration et en production, livrables Word, évolution de l'interopérabilité avec OpenELIS (hors du contrat FM), interopérabilité FHIR et raccordement national (hors périmètre de cette version), files de travail et code-barres du poste laboratoire.
