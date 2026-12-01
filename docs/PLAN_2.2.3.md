# Plan de développement 2.2.3

Version livrée avec le procès-verbal de réception du contrat UCP-FM/2026/150. Le plan est réalisé ; les règles finalement retenues (rattachement des échantillons aux circuits, libellés des colonnes) sont décrites dans `CHANGELOG.md` et `docs/RECETTE_2.2.3.md`. La suite est prévue dans `docs/PLAN_2.3.0.md`.

Dépôts concernés :
- web : `lstracker_web` (Java 17, Spring Boot, Thymeleaf, PostgreSQL, Liquibase `src/main/resources/db/changelog`) ;
- mobile : `lstracker_mobile` (Flutter), pour P2 et les libellés seulement.

## Règles de travail

- Une branche par bloc (`feat/2.2.3-habilitations`, `feat/2.2.3-filtres`, etc.), commits au format du dépôt : `feat(portée): message en français`, `fix(...)`, `docs(...)`.
- Chaque bloc passe `./mvnw -B test '-Dtest=!LabSampleTrackerApplicationTests'`. `CHANGELOG.md` n'est rédigé qu'au bloc 7, à partir des commits, pour éviter les conflits entre branches menées en parallèle.
- Contrôles d'autorisation **côté serveur** systématiquement ; masquer un menu ne suffit jamais.
- Modifications de schéma ou de données de référence par changeset Liquibase, jamais à la main.
- Ne rien implémenter de ce qui est prévu ensuite : cibles paramétrables, taux de rendu, taux dans le délai, taux de rejet, rapports DAP, transfert, poste laboratoire web.
- Documentation : la note de version 2.2.3 (bloc 7) se rédige à partir du CHANGELOG, sur le périmètre du contrat ; l'interconnexion OpenELIS n'y est pas présentée comme un apport de cette version.
- Libellés en français, sans tiret cadratin ni demi-cadratin dans les textes affichés.

## Organisation des branches

| Blocs | Dépôt | Branche |
|---|---|---|
| 1 (habilitations) | web | `feat/2.2.3-habilitations` |
| 2, puis 3, puis 4 (tableau de bord), en séquence | web | `feat/2.2.3-tableau-de-bord` |
| 5 (mobile) | mobile | `feat/2.2.3-libelles` |
| 6 et 7, après fusion des trois autres dans `main` | web et mobile | `feat/2.2.3-recette-docs` |

Les blocs 2, 3 et 4 touchent les mêmes fichiers (`home/index.html`, `home-dashboard.js`, `DashboardController`, dépôts du tableau de bord) : ils ne sont pas menés en parallèle. Fusion dans l'ordre : habilitations, tableau de bord, mobile, puis recette et documentation.

## Ordre d'exécution

### Bloc 1. Habilitations (≈ 1,5 j)

Décision : **administration centralisée**. Seuls ADMIN et SUPER_ADMIN écrivent dans l'administration (comptes, maillage, référentiels) ; les régions et districts adressent leurs demandes à l'administration centrale. Aucun rôle d'administration délégué, `@AdminWrite` et `GLOBAL_ROLES` restent inchangés.

Constat : le filtrage par périmètre est fait (`UserScopeService`, tables `app_user_has_region/district/site/lab/circuit`). Il manque des profils nommés pour les niveaux région et district.

**H1. Rôle `SUPERVISEUR_REGION`** : consultation et export limités à ses régions (périmètre issu de ses affectations de région), aucune écriture d'administration. Il n'est pas dans `GLOBAL_ROLES`.

**H2. Rôle `SUPERVISEUR_DISTRICT`** : idem, limité à ses districts.

Pour les deux : ajout dans l'enum `UserRole` et dans la table des rôles par changeset Liquibase ; aucune entrée d'administration dans les menus ; refus en 403 côté serveur de toute écriture d'administration.

**H3. Libellés des profils** dans les formulaires et listes d'utilisateurs :
ADMIN « Administrateur national », SUPER_ADMIN « Administrateur système », MANAGER « Pilotage national (consultation) », SUPERVISEUR_REGION « Superviseur régional », SUPERVISEUR_DISTRICT « Superviseur de district », BIOLOGISTE « Technicien ou superviseur de laboratoire », CONVOYEUR « Convoyeur », USER « Utilisateur (consultation) ».
- Le formulaire impose une affectation de région pour SUPERVISEUR_REGION et de district pour SUPERVISEUR_DISTRICT.
- Vérifier le comportement du mobile pour les deux nouveaux rôles (rôle effectif renvoyé par `/api_v2/auth`) : connexion refusée proprement ou consultation, mais pas de plantage.

Tests unitaires : un SUPERVISEUR_REGION de la région A ne voit aucune donnée de la région B (listes, fiche, export, tableau de bord, API) ; toute écriture d'administration par l'un des deux rôles est refusée.

### Bloc 2. Filtres du tableau de bord (≈ 3,5 j)

- **F1** : option explicite « Tout » (valeur 0) en tête de chaque liste de filtre, sélectionnée par défaut (aujourd'hui option vide + placeholder select2).
- **F2** : filtre « Type de labo » alimenté par les valeurs de `lab.lab_type`, avec libellés lisibles (DISTRICT « Laboratoire de district », REGION « Laboratoire régional », CAT « CAT », PLATEFORME « Plateforme de biologie moléculaire », HUB « Hub »). Paramètre propagé à tous les points d'accès de `DashboardController` et aux exports ; la liste « Laboratoire » se restreint au type choisi.
- **F3** : filtre « Type d'échantillon ». Le paramètre `sample_type` existe sur un seul point d'accès (l. 65) : l'ajouter à l'écran et à tous les points d'accès et requêtes (`DashboardNativeRepository`, `DashboardAdvancedRepository`, `DashboardRepository`).
- Le filtre de périmètre utilisateur reste appliqué en plus des filtres choisis.

Critère : pour chaque combinaison de filtres, le contrôle de cohérence entre écrans (`ConsistencyCheckService`) reste au vert.

### Bloc 3. Présentation et indicateurs (≈ 4,75 j)

- **T1** : retirer toute comparaison avec la période précédente : bandeau « Comparée à », tendances des cartes (`renderTrend`), appel `dashboard/data/funnel-previous` dans `home-dashboard.js`, mentions « comparée à la précédente » dans les infobulles. Le point d'accès serveur peut rester.
- **T2** : tableau de répartition (`templates/home/index.html` vers l. 325) : titre « Répartition par zone géographique » (niveau courant dans le sous-titre et le fil d'Ariane) ; retrait des colonnes « Rang » et « Écart moy. » ; en-têtes explicites (« Échantillons collectés », « Échantillons en cours d'acheminement », « Échantillons livrés », « Échantillons non conformes », « Résultats rendus »…) ; colonne « Détails » ouvrant une ligne dépliable : répartition par type d'échantillon, durées médianes par étape, non-conformités, lien vers la liste des échantillons filtrée.
- **P1** : remplacer la carte « Convoyeurs les plus actifs » par une carte « Circuits » : échantillons collectés, déposés, délai médian d'acheminement (collecte › premier dépôt), nombre de sites desservis. Rattachement : `sample_retrieving.ride_id` › `ride.circuit_id` ; sans trajet, ligne « Non rattaché ». Sites desservis : `circuit_site` actifs. **Conserver** la mini-carte « Convoyeurs actifs ».
- **P2** : « En transit » devient « En cours d'acheminement » partout : cartes, tableau, infobulles, exports CSV, rapports Jasper (`src/main/resources/reports`), et mobile.
- **P3** : retirer la coloration figée du TAT (vert < 3 j, orange < 7 j, rouge au-delà) et l'infobulle qui la décrit. Afficher la valeur sans couleur. Les cibles sont prévues en 2.3.0.

### Bloc 4. Libellés (≈ 1 j, web et mobile)

| Actuel | Nouveau |
|---|---|
| Parcours de l'échantillon | Étapes de l'échantillon |
| Parcours par type d'échantillon | Étapes des échantillons par type |
| Évolution dans le temps | Évolution des échantillons dans le temps |
| Répartition par type | Échantillons collectés par type |
| Durée médiane par étape (jours) | Durée médiane par étape, en jours (échantillons de la période) |
| en transit maintenant | en cours d'acheminement actuellement |
| Résultats collectés | Résultats récupérés au laboratoire |
| Laboratoires les plus lents · TAT labo | Laboratoires les plus lents (délai au laboratoire) |
| Taux de non-conformité par site | Échantillons non conformes par site (taux) |

« Circuit » reste réservé à la tournée du convoyeur. Mettre les infobulles en cohérence.

### Bloc 5. Mobile (≈ 0,5 j)

Report de P2 et du bloc 4 dans `lstracker_mobile`, version `2.2.3+10`, entrée CHANGELOG.

### Bloc 6. Vérification (≈ 0,5 j)

- Tests unitaires verts, contrôle de cohérence au vert.
- Liste de contrôle manuelle à produire dans `docs/RECETTE_2.2.3.md` : un scénario par point (H1 à P3), avec le compte de test et le résultat attendu.
- Vérifier la redirection après connexion (correctif `5bd0719`) depuis une session vierge.

### Bloc 7. Documentation (≈ 1 j)

- `CHANGELOG.md` complet pour la 2.2.3.
- `docs/NOTE_VERSION_2.2.3_FR.md` (voir règles de travail).
- `docs/IMPACTS_MANUEL_2.2.3.md` : liste, par chapitre du manuel utilisateur, des passages à mettre à jour (profils, filtres, tableau par zone géographique, circuits, « en cours d'acheminement », « Étapes de l'échantillon », retrait du comparatif de période, des rangs et de la coloration TAT). Les fichiers Word du dossier FM sont mis à jour hors de ce dépôt.

## Hors champ

Déploiement en démonstration et en production, livrables Word du dossier FM, tout élément prévu ensuite (`docs/PLAN_2.3.0.md`).
