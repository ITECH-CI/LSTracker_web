# Dossier pour la DAP et la DISD : données à trancher avant la migration de la production (2.2.3)

La version 2.2.3 rattache chaque échantillon à un circuit et à une zone géographique selon des règles explicites. Cinq situations de données restent à trancher par la DAP avant la migration de la production (points 1 à 4 et 6), une vérification technique est à faire (point 5) et la DISD reprend une partie des comptes (point 7). Les points 8 à 11 portent sur la qualité des données qui alimentent les délais : dates d'étape manquantes, échantillons sans site de collecte, zones au délai anormal, type « Autre ». Pour chacune, ce dossier donne le constat, l'effet visible dans l'application, les options et la requête SQL qui produit la liste nominative.

Les chiffres cités viennent de la base de test (2 995 échantillons, régions PORO et HAUT-SASSANDRA). Les listes de décision se produisent sur la base de production, ou sur sa copie restaurée en démonstration.

## Question à poser en premier : les échantillons de KORHOGO 1 jamais acceptés au laboratoire

**Constat.** Sur la base de test, 1 023 échantillons du district KORHOGO 1 ont été déposés au CHR PUBLIC de KORHOGO entre avril et septembre 2024 et sont restés au statut « Transmis labo référence » : aucun n'a été accepté dans LSTracker, aucun n'a reçu de numéro labo. Le district compte 12 résultats rendus pour 1 308 échantillons déposés (12 pour 1 292 reçus sur la base de démonstration).

**Pourquoi c'est la première question.** Ce n'est pas un défaut de l'application ni une erreur de saisie isolée : c'est une question d'organisation du laboratoire. Tant que la réception n'est pas enregistrée dans LSTracker avec le numéro labo, ces échantillons ne peuvent ni avancer ni être mis à jour par la synchronisation OpenELIS, et tous les indicateurs du district (résultats rendus, TAT) mesurent cette absence de saisie plutôt que le circuit.

**Questions à la DAP.**
- Ces échantillons ont-ils été reçus et analysés par le CHR de Korhogo ? Si oui, sous quel numéro labo dans OpenELIS ?
- Qui, au laboratoire, enregistre la réception dans LSTracker ?
- Pour les échantillons déjà analysés : saisie de l'acceptation et du numéro labo, ou clôture selon une procédure à fixer ; pour les échantillons à venir : organisation de la réception.

La situation des autres districts se lit avec la requête 10.3, le détail d'un district avec la requête 10.4 (point 10).

## Exécuter les requêtes

Les requêtes sont en lecture seule. Ouvrir une session psql dont toutes les transactions sont en lecture seule :

```sh
docker exec -it lst_prod_db sh -c \
  'PGOPTIONS="-c default_transaction_read_only=on" psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```

(`lst_demo_db` pour la démonstration.) Puis, dans la session :

```sql
SET search_path TO sample_tracker, public;
```

Aucune requête de ce dossier ne modifie la base. Les corrections décidées passent par les écrans d'administration, par le script `scripts/sql/dates_aberrantes.sql` ou par un changeset Liquibase, jamais par une commande saisie à la main.

## 1. Sites actifs sans circuit

**Constat.** Un site actif n'est rattaché à aucun circuit actif. Sur la base de test : 21 sites, dont 2 ont des collectes (CSR D PUBLIC de KASSIRIME, 29 ; SSSU-SAJ KORHOGO, 22) ; les 19 autres n'en ont aucune.

**Effet.** Les échantillons de ces sites figurent sur la ligne « Non rattaché » de la carte « Circuits ». Sur le mobile, un site sans circuit n'est proposé à aucun convoyeur.

**Options.** Rattacher le site au circuit qui le dessert (Administration › Circuits) ; le désactiver s'il n'est plus desservi ; le laisser en l'état, ses échantillons restant « Non rattaché ».

```sql
SELECT r.name AS region, d.name AS district, s.id AS site_id, s.name AS site, s.dhis_code,
       (SELECT count(*) FROM sample_retrieving sr JOIN sample x ON x.sample_retrieving_id = sr.id
         WHERE sr.site_id = s.id) AS echantillons_collectes
FROM site s
LEFT JOIN district d ON d.id = s.district_id
LEFT JOIN region r ON r.id = d.region_id
WHERE s.is_active
  AND NOT EXISTS (SELECT 1 FROM circuit_site cs JOIN circuit c ON c.id = cs.circuit_id
                  WHERE cs.site_id = s.id AND cs.is_active AND c.is_active)
ORDER BY echantillons_collectes DESC, r.name, d.name, s.name;
```

## 2. Sites rattachés à plusieurs circuits

**Constat.** Un site actif appartient à plusieurs circuits actifs. Sur la base de test : 17 sites. En tête, le CHR PUBLIC DE KORHOGO (15 circuits) et le CHR PUBLIC DE DALOA (12 circuits), suivis du CSUS CAT PUBLIC de KORHOGO (7) : ces trois structures n'ont aucune collecte, ce sont des laboratoires de destination inscrits comme membres des circuits (le script `scripts/sql/labos_dans_les_axes.sql` les recense). Parmi les sites qui collectent : HG PUBLIC de ZOUKOUGBEU (3 circuits, 253 échantillons), HG PUBLIC de SINEMANTIALI (4 ; 78), HG PUBLIC de ISSIA (5 ; 48), HG PUBLIC de M'BENGUE (5 ; 21).

**Effet.** Les collectes ne portent pas de trajet (aucune des 3 263 collectes de la base de test), donc le circuit d'un échantillon se déduit de son site. Quand le site appartient à plusieurs circuits, l'échantillon ne peut être attribué à aucun d'eux : il figure sur la ligne « Sites partagés entre plusieurs circuits ». Chaque échantillon reste compté une seule fois.

**Options.** Pour chaque site, désigner le circuit qui le dessert réellement et retirer les autres rattachements ; retirer des circuits les laboratoires qui n'y collectent pas ; ou confirmer le partage, les échantillons restant sur la ligne « Sites partagés ».

```sql
SELECT r.name AS region, d.name AS district, s.id AS site_id, s.name AS site,
       count(*) AS nb_circuits,
       string_agg(c.circuit_number, ', ' ORDER BY c.circuit_number) AS circuits,
       (SELECT count(*) FROM sample_retrieving sr JOIN sample x ON x.sample_retrieving_id = sr.id
         WHERE sr.site_id = s.id) AS echantillons_collectes
FROM circuit_site cs
JOIN circuit c ON c.id = cs.circuit_id
JOIN site s ON s.id = cs.site_id
LEFT JOIN district d ON d.id = s.district_id
LEFT JOIN region r ON r.id = d.region_id
WHERE cs.is_active AND c.is_active AND s.is_active
GROUP BY r.name, d.name, s.id, s.name
HAVING count(*) > 1
ORDER BY nb_circuits DESC, s.name;
```

## 3. Échantillons sans collecte

**Constat.** Un échantillon n'est rattaché à aucune collecte. Sur la base de test : 2 échantillons, 3600 (CV) et 3601 (BS), enregistrés en septembre 2025, sans numéro d'échantillon ni de laboratoire, au statut « en cours d'acheminement ». Leur site demandeur est renseigné (CHR PUBLIC DE DALOA et CSR DM PUBLIC de BANDIAHI, district DALOA).

**Effet.** Ils sont comptés dans la zone de leur site demandeur (HAUT-SASSANDRA, DALOA) et visibles des superviseurs de cette zone. Sans collecte, ils n'ont ni convoyeur ni date d'enlèvement. Un échantillon qui n'aurait ni collecte ni site demandeur figurerait sur la ligne « Zone non renseignée » des comptes nationaux.

**Contrainte de base.** Depuis la 2.2.3, la contrainte `ck_sample_collection_or_requester` refuse tout nouvel échantillon sans collecte ni site demandeur ; elle n'est pas encore validée sur les lignes existantes. Sa validation, par un changeset distinct, suppose que la seconde requête ci-dessous renvoie 0 (c'est le cas sur la base de test).

**Options.** Conserver ces échantillons, rattachés par leur site demandeur ; les rattacher à leur collecte réelle si elle est retrouvée ; les supprimer s'il s'agit de saisies de test ou de doublons.

```sql
SELECT x.id, x.sample_identifier, x.lab_number, st.name AS type,
       COALESCE(ss.description, ss.status) AS statut,
       x.collection_date, x.created_at,
       s.name AS site_demandeur, d.name AS district, r.name AS region,
       l.lab_name AS labo_destination,
       CASE WHEN x.requester_site_id IS NULL THEN 'sans zone' ELSE 'zone du site demandeur' END AS rattachement
FROM sample x
LEFT JOIN sample_type st ON st.id = x.sample_type_id
LEFT JOIN sample_status ss ON ss.id = x.sample_status_id
LEFT JOIN site s ON s.id = x.requester_site_id
LEFT JOIN district d ON d.id = s.district_id
LEFT JOIN region r ON r.id = d.region_id
LEFT JOIN lab l ON l.id = x.destination_lab_id
WHERE x.sample_retrieving_id IS NULL
ORDER BY x.id;

-- Lignes qui empêcheraient la validation de la contrainte (attendu : 0)
SELECT count(*) AS sans_collecte_ni_site_demandeur
FROM sample WHERE sample_retrieving_id IS NULL AND requester_site_id IS NULL;
```

## 4. Échantillons à l'année de collecte aberrante

**Constat.** La date de collecte est antérieure au 1ᵉʳ janvier 2024 ou future. Il s'agit de fautes de frappe sur l'année, saisies avant le contrôle des dates. Sur la base de test : 23 échantillons (année 0024 : 7 ; 0204 : 5 ; 0219 : 1 ; 2021 : 10), tous enregistrés en 2024. Sur la base de production, l'audit avait relevé 423 échantillons sur 46 392 portant une date aberrante.

**Effet.** Ces échantillons sortent de toutes les périodes du tableau de bord et des rapports.

**Options.** Appliquer la correction proposée (même jour, même mois, même heure, année la plus proche de la date d'enregistrement) ; corriger à la main les cas que la DAP juge douteux ; ou les laisser hors des périodes. La correction se fait par `scripts/sql/dates_aberrantes.sql`, qui garde les valeurs d'origine et couvre aussi les autres dates d'étape : audit seul par défaut, correction avec `-v corriger=1` une fois l'audit examiné.

```sql
SELECT x.id, x.sample_identifier, x.lab_number,
       to_char(x.collection_date, 'YYYY-MM-DD HH24:MI') AS collecte_saisie,
       to_char(x.created_at, 'YYYY-MM-DD HH24:MI') AS enregistre_le,
       extract(year FROM x.collection_date)::int AS annee_saisie,
       (SELECT y FROM generate_series(extract(year FROM x.created_at)::int - 1,
                                      extract(year FROM x.created_at)::int + 1) AS y
         WHERE x.collection_date + make_interval(years => y - extract(year FROM x.collection_date)::int) <= localtimestamp
         ORDER BY abs(extract(epoch FROM (x.collection_date
                   + make_interval(years => y - extract(year FROM x.collection_date)::int) - x.created_at)))
         LIMIT 1) AS annee_proposee,
       COALESCE(sc.name, sd.name) AS site, r.name AS region
FROM sample x
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site sc ON sc.id = sr.site_id
LEFT JOIN site sd ON sd.id = x.requester_site_id
LEFT JOIN district d ON d.id = COALESCE(sc.district_id, sd.district_id)
LEFT JOIN region r ON r.id = d.region_id
WHERE x.collection_date < TIMESTAMP '2024-01-01' OR x.collection_date > localtimestamp
ORDER BY annee_saisie, x.id;

-- Synthèse par année saisie
SELECT extract(year FROM collection_date)::int AS annee_saisie, count(*) AS echantillons
FROM sample
WHERE collection_date < TIMESTAMP '2024-01-01' OR collection_date > localtimestamp
GROUP BY 1 ORDER BY 1;
```

## 5. Vérification avant migration : région de test « Pkom Region »

**Constat.** La base de test contient une région de test, « Pkom Region », avec un district « Pkom DIs », sans site, laboratoire, rattachement de circuit, affectation d'utilisateur ni échantillon. Elle ne doit pas exister en production.

**À faire avant la migration.** Exécuter la requête sur la base de production :
- aucune ligne : rien à faire ;
- une ligne dont tous les compteurs sont à 0 : désactiver le district puis la région depuis Administration › Districts et Administration › Régions ;
- un compteur non nul : ne pas migrer en l'état ; identifier les données rattachées et les soumettre à l'administration centrale.

```sql
SELECT r.id AS region_id, r.name AS region, r.is_active,
       (SELECT count(*) FROM district d WHERE d.region_id = r.id) AS districts,
       (SELECT string_agg(d.name || CASE WHEN d.is_active THEN '' ELSE ' (inactif)' END, ', ')
          FROM district d WHERE d.region_id = r.id) AS noms_districts,
       (SELECT count(*) FROM site s JOIN district d ON d.id = s.district_id WHERE d.region_id = r.id) AS sites,
       (SELECT count(*) FROM lab l JOIN district d ON d.id = l.district_id WHERE d.region_id = r.id) AS labos,
       (SELECT count(*) FROM circuit_site cs JOIN site s ON s.id = cs.site_id
          JOIN district d ON d.id = s.district_id WHERE d.region_id = r.id) AS rattachements_circuit,
       (SELECT count(*) FROM app_user_has_region h WHERE h.region_id = r.id)
       + (SELECT count(*) FROM app_user_has_district h JOIN district d ON d.id = h.district_id
            WHERE d.region_id = r.id)
       + (SELECT count(*) FROM app_user_has_site h JOIN site s ON s.id = h.site_id
            JOIN district d ON d.id = s.district_id WHERE d.region_id = r.id) AS affectations_utilisateurs,
       (SELECT count(*) FROM sample x
          LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
          JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
          JOIN district d ON d.id = s.district_id WHERE d.region_id = r.id) AS echantillons
FROM region r
WHERE r.name ILIKE '%pkom%';
```

## 6. Non-conformités sans motif de rejet

**Constat.** Un échantillon au statut « non conforme » n'a aucun motif pris dans le référentiel des types de rejet : la raison n'existe qu'en commentaire libre, quand elle existe. Sur la base de test : 62 non-conformités sur 64, dont 30 sur 31 dans HAUT-SASSANDRA et 32 sur 33 dans PORO. Le commentaire est presque toujours renseigné (« échantillon hémolysé », « fiche sans échantillon », « échantillon insuffisant »…), avec des graphies variables pour une même raison. Le commentaire le plus fréquent, « échantillon non parvenu » et ses variantes (environ 18 échantillons), ne correspond à aucun motif du référentiel.

**Effet.** La répartition des non-conformités par motif (ligne « Détails » du tableau par zone) et tout indicateur par motif sont vides ou presque, alors que les non-conformités sont bien comptées.

**Options.** Établir la correspondance entre les commentaires libres et les motifs du référentiel (requête 6.3), puis l'appliquer en gardant le commentaire d'origine ; décider si « échantillon non parvenu » relève d'une non-conformité, d'un motif à créer ou d'un autre traitement (échantillon perdu) ; laisser « Autres » pour les commentaires sans correspondance. La correspondance retenue s'applique par un script relu ou un changeset Liquibase, pas par une saisie à la main.

```sql
-- 6.1 Par région
SELECT COALESCE(r.name, 'Zone non renseignée') AS region,
       count(*) AS non_conformes,
       count(*) FILTER (WHERE NOT EXISTS (SELECT 1 FROM sample_rejection sj
                          WHERE sj.sample_id = x.id AND sj.sample_rejection_type_id IS NOT NULL)) AS sans_motif
FROM sample x
JOIN sample_status ss ON ss.id = x.sample_status_id
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
LEFT JOIN district d ON d.id = s.district_id
LEFT JOIN region r ON r.id = d.region_id
WHERE ss.status = 'NON_CONFORM'
GROUP BY r.name
ORDER BY sans_motif DESC, region;

-- 6.2 Par site
SELECT COALESCE(r.name, 'Zone non renseignée') AS region, d.name AS district, s.name AS site,
       count(*) AS non_conformes,
       count(*) FILTER (WHERE NOT EXISTS (SELECT 1 FROM sample_rejection sj
                          WHERE sj.sample_id = x.id AND sj.sample_rejection_type_id IS NOT NULL)) AS sans_motif
FROM sample x
JOIN sample_status ss ON ss.id = x.sample_status_id
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
LEFT JOIN district d ON d.id = s.district_id
LEFT JOIN region r ON r.id = d.region_id
WHERE ss.status = 'NON_CONFORM'
GROUP BY r.name, d.name, s.name
ORDER BY sans_motif DESC, region, district, site;

-- 6.3 Commentaires libres des non-conformités sans motif, pour établir la correspondance
SELECT COALESCE(NULLIF(lower(trim(sj.comment)), ''), '(aucun commentaire)') AS commentaire,
       count(DISTINCT x.id) AS echantillons
FROM sample x
JOIN sample_status ss ON ss.id = x.sample_status_id
LEFT JOIN sample_rejection sj ON sj.sample_id = x.id
WHERE ss.status = 'NON_CONFORM'
  AND NOT EXISTS (SELECT 1 FROM sample_rejection t
                  WHERE t.sample_id = x.id AND t.sample_rejection_type_id IS NOT NULL)
GROUP BY 1
ORDER BY echantillons DESC, commentaire;

-- 6.4 Liste nominative
SELECT x.id, x.lab_number, st.name AS type,
       to_char(x.rejection_date, 'YYYY-MM-DD') AS date_rejet,
       s.name AS site, r.name AS region, l.lab_name AS labo_destination,
       string_agg(DISTINCT NULLIF(trim(sj.comment), ''), ' / ') AS commentaire
FROM sample x
JOIN sample_status ss ON ss.id = x.sample_status_id
LEFT JOIN sample_type st ON st.id = x.sample_type_id
LEFT JOIN sample_rejection sj ON sj.sample_id = x.id
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
LEFT JOIN district d ON d.id = s.district_id
LEFT JOIN region r ON r.id = d.region_id
LEFT JOIN lab l ON l.id = x.destination_lab_id
WHERE ss.status = 'NON_CONFORM'
  AND NOT EXISTS (SELECT 1 FROM sample_rejection t
                  WHERE t.sample_id = x.id AND t.sample_rejection_type_id IS NOT NULL)
GROUP BY x.id, x.lab_number, st.name, x.rejection_date, s.name, r.name, l.lab_name
ORDER BY r.name, s.name, x.id;

-- 6.5 Référentiel des motifs de rejet
SELECT id, rejection_type, is_active FROM sample_rejection_type ORDER BY rejection_type;
```

## 7. Pour la DISD : comptes au profil « Utilisateur » qui sont des convoyeurs

**Constat.** Des comptes de convoyeur ont le rôle USER (« Utilisateur (consultation) ») et le type d'utilisateur CONVOYEUR. Sur la base de test : 17 comptes, tous actifs, contre 2 au rôle CONVOYEUR. Ils fonctionnent, car le serveur et le mobile tiennent compte du type d'utilisateur, mais la liste des comptes les affiche comme des profils de consultation et toute règle fondée sur le rôle les traite comme tels. La même situation existe pour 16 comptes de laboratoire (rôle USER, type BIOLOGISTE).

**À faire lors de la reprise des comptes.** Passer ces comptes au profil « Convoyeur » depuis Administration › Utilisateurs, en vérifiant que leurs circuits restent affectés ; la modification est journalisée. Le même traitement vers « Technicien ou superviseur de laboratoire » est à décider pour les comptes de laboratoire.

```sql
-- 7.1 Comptes USER de type convoyeur
SELECT u.id, u.login, u.first_name, u.last_name, u.user_level, u.is_active,
       to_char(u.last_login, 'YYYY-MM-DD') AS derniere_connexion,
       (SELECT count(*) FROM app_user_has_circuit h WHERE h.app_user_id = u.id) AS circuits,
       (SELECT count(*) FROM sample_retrieving sr WHERE sr.app_user_id = u.id) AS collectes
FROM app_user u
WHERE u.role = 'USER' AND upper(u.user_type) = 'CONVOYEUR'
ORDER BY u.is_active DESC, u.login;

-- 7.2 Synthèse des comptes USER par type d'utilisateur
SELECT COALESCE(user_type, '(vide)') AS type_utilisateur, count(*) AS comptes,
       count(*) FILTER (WHERE is_active) AS actifs
FROM app_user WHERE role = 'USER'
GROUP BY 1 ORDER BY comptes DESC;
```

## 8. Échantillons à statut final sans la date correspondante

**Constat.** Un échantillon porte un statut final sans la date de l'étape qui l'a clos : « Résultat sur site » sans date de remise du résultat, « Non conforme » sans date de rejet, « Échec d'analyse » sans date de fin d'analyse. Sur la base de test : 43 échantillons, dont 39 « Résultat sur site » (collectés entre le 14 mai et le 14 juin 2024, sans aucune date après la collecte ni événement de suivi au-delà de l'enlèvement), 3 « Échec d'analyse » et 1 « Non conforme ». La même vérification sur les statuts intermédiaires relève 94 échantillons « Transmis labo référence » sans date de dépôt et 1 « Accepté labo référence » sans date d'acceptation.

**Effet.** Dans la liste des échantillons, le délai d'un échantillon clos se calcule jusqu'à la date de clôture ; sans elle, il continue de courir jusqu'à aujourd'hui. Ces échantillons sont absents du TAT médian (qui exige la date de remise du résultat) et des résultats rendus de la période, alors qu'ils figurent dans la colonne « Résultats rendus aux sites » de la répartition, qui compte les statuts.

**Options.** Renseigner la date quand le laboratoire peut la retrouver (registre, OpenELIS) ; à défaut, retenir une date de substitution que la DAP désigne (par exemple la dernière modification de l'échantillon), signalée comme telle ; ou laisser en l'état, le délai de ces échantillons restant faux. Une correction en masse passe par un changeset Liquibase qui conserve les valeurs d'origine.

```sql
-- 8.1 Synthèse : chaque statut et la date qu'il suppose
WITH attendu AS (
  SELECT x.id, ss.status, COALESCE(ss.description, ss.status) AS statut,
         CASE ss.status
           WHEN 'RECEIVED_AT_HUB'           THEN x.deliver_at_hub_date
           WHEN 'RECEIVED_AT_REFERENCE_LAB' THEN x.deliver_at_lab_date
           WHEN 'RECEIVED_AT_DISTRICT_LAB'  THEN x.deliver_at_lab_date
           WHEN 'RECEIVED_AT_TB_LAB'        THEN x.deliver_at_lab_date
           WHEN 'ACCEPTED_AT_HUB'           THEN x.accepted_at_hub_date
           WHEN 'ACCEPTED_AT_REFERENCE_LAB' THEN x.accepted_at_lab_date
           WHEN 'ACCEPTED_AT_DISTRICT_LAB'  THEN x.accepted_at_lab_date
           WHEN 'ACCEPTED_AT_TB_LAB'        THEN x.accepted_at_lab_date
           WHEN 'ANALYSIS_DONE'             THEN x.analysis_completed_date
           WHEN 'ANALYSIS_FAILED'           THEN x.analysis_completed_date
           WHEN 'RESULT_COLLECTED'          THEN x.result_collection_date
           WHEN 'RESULT_ON_SITE'            THEN x.result_delivery_date
           WHEN 'NON_CONFORM'               THEN x.rejection_date
           ELSE x.collection_date END AS date_etape
  FROM sample x JOIN sample_status ss ON ss.id = x.sample_status_id)
SELECT status, statut, count(*) AS echantillons,
       count(*) FILTER (WHERE date_etape IS NULL) AS sans_date,
       status IN ('RESULT_ON_SITE', 'NON_CONFORM', 'ANALYSIS_FAILED') AS statut_final
FROM attendu
GROUP BY status, statut
ORDER BY statut_final DESC, sans_date DESC, status;

-- 8.2 Liste nominative des statuts finaux sans date
SELECT x.id, x.sample_identifier, x.lab_number, st.name AS type,
       COALESCE(ss.description, ss.status) AS statut,
       CASE ss.status WHEN 'RESULT_ON_SITE' THEN 'remise du résultat'
                      WHEN 'NON_CONFORM'    THEN 'rejet'
                      ELSE 'fin d''analyse' END AS date_manquante,
       to_char(x.collection_date, 'YYYY-MM-DD') AS collecte,
       to_char(x.deliver_at_lab_date, 'YYYY-MM-DD') AS depot_labo,
       to_char(x.analysis_completed_date, 'YYYY-MM-DD') AS fin_analyse,
       to_char(x.result_collection_date, 'YYYY-MM-DD') AS resultat_recupere,
       to_char(x.lastupdated_at, 'YYYY-MM-DD') AS derniere_modification,
       (SELECT string_agg(DISTINCT te.event_type, ', ') FROM tracking_event te
         WHERE te.sample_id = x.id) AS evenements_suivi,
       s.name AS site, r.name AS region, l.lab_name AS labo_destination
FROM sample x
JOIN sample_status ss ON ss.id = x.sample_status_id
LEFT JOIN sample_type st ON st.id = x.sample_type_id
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
LEFT JOIN district d ON d.id = s.district_id
LEFT JOIN region r ON r.id = d.region_id
LEFT JOIN lab l ON l.id = x.destination_lab_id
WHERE (ss.status = 'RESULT_ON_SITE'  AND x.result_delivery_date IS NULL)
   OR (ss.status = 'NON_CONFORM'     AND x.rejection_date IS NULL)
   OR (ss.status = 'ANALYSIS_FAILED' AND x.analysis_completed_date IS NULL)
ORDER BY ss.status, r.name, s.name, x.id;
```

## 9. Échantillons sans site de collecte renseigné

**Constat.** Toute collecte porte un site (la base l'impose). Un échantillon n'a donc pas de site de collecte quand il n'est rattaché à aucune collecte ; sa zone vient alors de son site demandeur, s'il est renseigné. Il reste sans zone si ni l'un ni l'autre n'existe, ou si le site n'a pas de district. Sur la base de test : 2 échantillons sans site de collecte (3600 et 3601, voir le point 3), tous deux rattachés par leur site demandeur ; aucun échantillon sans zone, aucun site sans district.

**Effet.** Un échantillon rattaché par son site demandeur est compté dans la zone de ce site, sans convoyeur ni date d'enlèvement : il pèse sur les délais d'acheminement de la zone sans que le transport soit connu. Un échantillon sans zone figure sur la ligne « Zone non renseignée » des comptes nationaux et n'est visible d'aucun superviseur de zone.

**Options.** Par laboratoire et par mois d'enregistrement (9.2 montre d'où viennent ces saisies) : rattacher l'échantillon à la collecte retrouvée ; confirmer le site demandeur comme zone de rattachement ; compléter le district des sites qui n'en ont pas (Administration › Sites) ; supprimer les saisies de test ou les doublons.

```sql
-- 9.1 Synthèse par origine de la zone
SELECT CASE WHEN x.sample_retrieving_id IS NOT NULL THEN 'site de collecte'
            WHEN x.requester_site_id IS NOT NULL   THEN 'site demandeur, sans collecte'
            ELSE 'ni collecte ni site demandeur' END AS rattachement,
       count(*) AS echantillons,
       count(*) FILTER (WHERE s.id IS NOT NULL AND s.district_id IS NULL) AS site_sans_district
FROM sample x
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
GROUP BY 1 ORDER BY 2 DESC;

-- 9.2 Échantillons sans site de collecte, par laboratoire de destination et mois d'enregistrement
SELECT COALESCE(l.lab_name, '(aucun)') AS labo_destination,
       to_char(x.created_at, 'YYYY-MM') AS mois_enregistrement,
       count(*) AS echantillons,
       count(*) FILTER (WHERE x.requester_site_id IS NULL) AS sans_site_demandeur,
       count(x.lab_number) AS avec_numero_labo
FROM sample x
LEFT JOIN lab l ON l.id = x.destination_lab_id
WHERE x.sample_retrieving_id IS NULL
GROUP BY 1, 2 ORDER BY 1, 2;

-- 9.3 Sites sans district et leurs échantillons
SELECT s.id AS site_id, s.name AS site, s.dhis_code, s.is_active,
       (SELECT count(*) FROM sample x LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
         WHERE COALESCE(sr.site_id, x.requester_site_id) = s.id) AS echantillons
FROM site s
WHERE s.district_id IS NULL
ORDER BY echantillons DESC, s.name;
```

La liste nominative des échantillons sans collecte est la requête du point 3.

## 10. Zones au délai anormal et districts où les résultats ne sont pas rendus

**Constat.** Deux situations faussent la lecture des délais par zone.

- Des zones ont un TAT médian (remise du résultat au site moins collecte, sur les échantillons dont le résultat est remis) très supérieur aux autres. Sur la base de démonstration : MARAHOUE, 121 jours de médiane. Sur la base de test : HAUT-SASSANDRA 25,2 jours et PORO 21,4 jours, mais SINEMATIALI affiche 365 278 jours sur 2 résultats rendus, dont l'un porte une collecte saisie en l'an 0024 (point 4) ; HAUT-SASSANDRA compte aussi 2 délais négatifs.
- Des districts reçoivent beaucoup d'échantillons et rendent peu de résultats. Sur la base de démonstration : KORHOGO 1, 12 résultats rendus pour 1 292 échantillons reçus. Sur la base de test, le même district compte 1 308 échantillons déposés au CHR PUBLIC de KORHOGO pour 12 rendus : 1 023 sont restés au statut « Transmis labo référence » (déposés entre avril et septembre 2024), aucun n'a de numéro labo. Ils n'ont jamais été acceptés dans l'application, et la synchronisation OpenELIS ne peut pas les mettre à jour sans ce numéro. Les 249 échantillons acceptés, eux, ont presque tous un numéro labo (248) : la synchronisation peut les faire avancer.

**Effet.** La médiane d'une zone est tirée par quelques échantillons aux dates fausses (année erronée, voir le point 4 ; dates finales manquantes, voir le point 8) ou par un arriéré réel. Pour un district dont les échantillons restent à l'étape « Transmis », le taux de résultats rendus et le TAT ne mesurent pas le circuit : ils mesurent l'absence de saisie de l'acceptation au laboratoire.

Depuis la 2.2.4, l'application écarte de tous les délais un échantillon dont une date d'étape précède le 1er janvier 2024 ou est dans le futur (il reste compté dans les volumes) : SINEMATIALI n'affiche plus 365 278 jours. Les requêtes 10.1 et 10.2 calculent les délais bruts, sans cette exclusion, pour retrouver ces échantillons.

**Options.** Pour chaque zone au délai anormal, distinguer, avec la liste 10.2, les erreurs de date (corrigées comme au point 4) des retards réels (signalés à la région). Pour chaque district où les résultats ne sont pas rendus, établir avec le laboratoire de destination si les échantillons ont été analysés : si oui, saisir l'acceptation et le numéro labo pour que la synchronisation OpenELIS reprenne les résultats ; sinon, les clore (non conformes ou perdus) selon la procédure de la DAP.

```sql
-- 10.1 TAT par région et par district (définition du tableau de bord)
SELECT CASE WHEN grouping(r.name) = 1 THEN '(national)' ELSE COALESCE(r.name, 'Zone non renseignée') END AS region,
       CASE WHEN grouping(d.name) = 1 THEN '(toute la région)' ELSE COALESCE(d.name, 'Zone non renseignée') END AS district,
       count(*) AS echantillons,
       count(x.result_delivery_date) AS resultats_rendus,
       round(percentile_cont(0.5) WITHIN GROUP (ORDER BY
             extract(epoch FROM (x.result_delivery_date - x.collection_date)) / 86400.0)::numeric, 1) AS tat_median_j,
       round(percentile_cont(0.9) WITHIN GROUP (ORDER BY
             extract(epoch FROM (x.result_delivery_date - x.collection_date)) / 86400.0)::numeric, 1) AS tat_p90_j,
       count(*) FILTER (WHERE x.result_delivery_date - x.collection_date > interval '90 days') AS plus_de_90_j,
       count(*) FILTER (WHERE x.result_delivery_date < x.collection_date) AS negatifs
FROM sample x
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
LEFT JOIN district d ON d.id = s.district_id
LEFT JOIN region r ON r.id = d.region_id
GROUP BY ROLLUP (r.name, d.name)
ORDER BY tat_median_j DESC NULLS LAST;

-- 10.2 Échantillons d'une zone au délai supérieur à 90 jours (remplacer MARAHOUE)
SELECT x.id, x.lab_number, st.name AS type, d.name AS district, s.name AS site,
       to_char(x.collection_date, 'YYYY-MM-DD') AS collecte,
       to_char(x.deliver_at_lab_date, 'YYYY-MM-DD') AS depot_labo,
       to_char(x.accepted_at_lab_date, 'YYYY-MM-DD') AS acceptation,
       to_char(x.analysis_completed_date, 'YYYY-MM-DD') AS fin_analyse,
       to_char(x.result_delivery_date, 'YYYY-MM-DD') AS remise_resultat,
       floor(extract(epoch FROM (x.result_delivery_date - x.collection_date)) / 86400)::int AS tat_j,
       to_char(x.created_at, 'YYYY-MM-DD') AS enregistre_le
FROM sample x
LEFT JOIN sample_type st ON st.id = x.sample_type_id
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
LEFT JOIN district d ON d.id = s.district_id
LEFT JOIN region r ON r.id = d.region_id
WHERE r.name = 'MARAHOUE'
  AND x.result_delivery_date - x.collection_date > interval '90 days'
ORDER BY tat_j DESC;

-- 10.3 Échantillons reçus et résultats rendus par district, avec l'étape où ils restent
SELECT COALESCE(r.name, 'Zone non renseignée') AS region,
       COALESCE(d.name, 'Zone non renseignée') AS district,
       count(*) AS echantillons,
       count(x.deliver_at_lab_date) AS deposes_au_labo,
       count(*) FILTER (WHERE ss.status = 'RESULT_ON_SITE') AS resultats_rendus,
       count(*) FILTER (WHERE ss.status LIKE 'RECEIVED_AT_%') AS en_attente_acceptation,
       count(*) FILTER (WHERE ss.status LIKE 'ACCEPTED_AT_%') AS acceptes_sans_resultat,
       count(*) FILTER (WHERE ss.status IN ('ANALYSIS_DONE', 'RESULT_COLLECTED')) AS resultat_non_remis,
       count(*) FILTER (WHERE ss.status IN ('RECEIVED_AT_REFERENCE_LAB', 'RECEIVED_AT_DISTRICT_LAB',
                                            'RECEIVED_AT_TB_LAB', 'ACCEPTED_AT_REFERENCE_LAB',
                                            'ACCEPTED_AT_DISTRICT_LAB', 'ACCEPTED_AT_TB_LAB')
                          AND x.lab_number IS NULL) AS au_labo_sans_numero_labo
FROM sample x
JOIN sample_status ss ON ss.id = x.sample_status_id
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
LEFT JOIN district d ON d.id = s.district_id
LEFT JOIN region r ON r.id = d.region_id
GROUP BY 1, 2
ORDER BY deposes_au_labo DESC;

-- 10.4 Détail d'un district par laboratoire de destination et statut (remplacer KORHOGO 1)
SELECT l.lab_name AS labo_destination, COALESCE(ss.description, ss.status) AS statut,
       count(*) AS echantillons, count(x.lab_number) AS avec_numero_labo,
       to_char(min(x.deliver_at_lab_date), 'YYYY-MM-DD') AS premier_depot,
       to_char(max(x.deliver_at_lab_date), 'YYYY-MM-DD') AS dernier_depot
FROM sample x
JOIN sample_status ss ON ss.id = x.sample_status_id
LEFT JOIN lab l ON l.id = x.destination_lab_id
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
LEFT JOIN district d ON d.id = s.district_id
WHERE d.name = 'KORHOGO 1'
GROUP BY 1, 2
ORDER BY echantillons DESC;
```

## 11. Type d'échantillon « Autre » : délai entre dépôt et acceptation

**Constat.** Sur la base de démonstration, le type « Autre » a une médiane de 84 jours entre le dépôt au laboratoire et son acceptation, contre quelques jours pour les autres types (de 3,1 à 6,1 jours sur la base de test, qui ne contient aucun échantillon « Autre »). Le type « Autre » regroupe des échantillons dont la nature exacte n'est pas saisie ; un laboratoire peut les laisser en attente faute de savoir à quel poste les orienter.

**Effet.** Le tableau de bord affiche ce délai à l'étape « dépôt → réception » du type « Autre ». Ces échantillons allongent aussi le TAT de leur zone.

**Options.** Vérifier avec les laboratoires concernés si ces échantillons sont réellement acceptés tardivement ou si l'acceptation est saisie en rattrapage ; reclasser vers le bon type ceux dont la nature est connue (un administrateur national modifie le type depuis la fiche de l'échantillon ; la modification est journalisée) ; préciser dans la procédure quand le type « Autre » est permis.

```sql
-- 11.1 Délai dépôt → acceptation par type (définition du tableau de bord)
SELECT st.name AS type, count(*) AS echantillons,
       round(percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM (
             COALESCE(x.accepted_at_lab_date, x.accepted_at_hub_date)
             - COALESCE(x.deliver_at_lab_date, x.deliver_at_hub_date))) / 86400.0)::numeric, 1) AS median_j,
       round(percentile_cont(0.9) WITHIN GROUP (ORDER BY extract(epoch FROM (
             COALESCE(x.accepted_at_lab_date, x.accepted_at_hub_date)
             - COALESCE(x.deliver_at_lab_date, x.deliver_at_hub_date))) / 86400.0)::numeric, 1) AS p90_j
FROM sample x
JOIN sample_type st ON st.id = x.sample_type_id
WHERE COALESCE(x.accepted_at_lab_date, x.accepted_at_hub_date)
      >= COALESCE(x.deliver_at_lab_date, x.deliver_at_hub_date)
GROUP BY st.name
ORDER BY median_j DESC;

-- 11.2 Type « Autre » par laboratoire et mois de dépôt
SELECT l.lab_name AS laboratoire,
       to_char(COALESCE(x.deliver_at_lab_date, x.deliver_at_hub_date), 'YYYY-MM') AS mois_depot,
       count(*) AS echantillons,
       count(COALESCE(x.accepted_at_lab_date, x.accepted_at_hub_date)) AS acceptes,
       round(percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM (
             COALESCE(x.accepted_at_lab_date, x.accepted_at_hub_date)
             - COALESCE(x.deliver_at_lab_date, x.deliver_at_hub_date))) / 86400.0)::numeric, 1) AS median_j
FROM sample x
JOIN sample_type st ON st.id = x.sample_type_id
LEFT JOIN lab l ON l.id = COALESCE(x.reference_lab_id, x.destination_lab_id)
WHERE st.name = 'Autre'
  AND COALESCE(x.deliver_at_lab_date, x.deliver_at_hub_date) IS NOT NULL
GROUP BY 1, 2
ORDER BY 1, 2;

-- 11.3 Liste nominative du type « Autre » accepté plus de 30 jours après le dépôt
SELECT x.id, x.sample_identifier, x.lab_number, x.sample_nature,
       l.lab_name AS laboratoire, s.name AS site,
       to_char(COALESCE(x.deliver_at_lab_date, x.deliver_at_hub_date), 'YYYY-MM-DD') AS depot,
       to_char(COALESCE(x.accepted_at_lab_date, x.accepted_at_hub_date), 'YYYY-MM-DD') AS acceptation,
       floor(extract(epoch FROM (COALESCE(x.accepted_at_lab_date, x.accepted_at_hub_date)
             - COALESCE(x.deliver_at_lab_date, x.deliver_at_hub_date))) / 86400)::int AS delai_j,
       to_char(x.lastupdated_at, 'YYYY-MM-DD') AS derniere_modification
FROM sample x
JOIN sample_type st ON st.id = x.sample_type_id
LEFT JOIN lab l ON l.id = COALESCE(x.reference_lab_id, x.destination_lab_id)
LEFT JOIN sample_retrieving sr ON sr.id = x.sample_retrieving_id
LEFT JOIN site s ON s.id = COALESCE(sr.site_id, x.requester_site_id)
WHERE st.name = 'Autre'
  AND COALESCE(x.accepted_at_lab_date, x.accepted_at_hub_date)
      - COALESCE(x.deliver_at_lab_date, x.deliver_at_hub_date) > interval '30 days'
ORDER BY delai_j DESC;
```

## Décisions attendues

Le point 10 pour KORHOGO 1 (voir la question à poser en premier) passe avant les autres : il conditionne la lecture des indicateurs du district.

| Point | Liste | Base de test | Décision attendue |
|---|---|---|---|
| 1. Sites actifs sans circuit | Requête 1 | 21 sites, dont 2 avec collectes | Rattacher, désactiver ou laisser « Non rattaché » |
| 2. Sites rattachés à plusieurs circuits | Requête 2 | 17 sites ; CHR de Korhogo (15 circuits) et CHR de Daloa (12) en tête | Circuit principal par site, retrait des laboratoires, ou partage confirmé |
| 3. Échantillons sans collecte | Requête 3 | 3600 et 3601 | Conserver, rattacher ou supprimer |
| 4. Années de collecte aberrantes | Requête 4 | 23 échantillons | Correction proposée, correction manuelle ou statu quo |
| 5. Région de test | Requête 5 | « Pkom Region », vide | Vérification technique, sans décision de la DAP |
| 6. Non-conformités sans motif | Requêtes 6.1 à 6.5 | 62 sur 64, dont 30 sur 31 dans HAUT-SASSANDRA | DAP : correspondance commentaires et motifs, sort de « échantillon non parvenu » |
| 7. Comptes USER de type convoyeur | Requêtes 7.1 et 7.2 | 17 comptes (et 16 de type BIOLOGISTE) | DISD : passage au profil Convoyeur à la reprise des comptes |
| 8. Statut final sans date | Requêtes 8.1 et 8.2 | 43 échantillons (39 « Résultat sur site ») ; 95 statuts intermédiaires sans date | Date retrouvée, date de substitution signalée, ou statu quo |
| 9. Sans site de collecte | Requêtes 9.1 à 9.3, liste du point 3 | 2 échantillons, rattachés par leur site demandeur ; aucun site sans district | Rattachement confirmé, collecte retrouvée, district complété ou suppression |
| 10. Délais anormaux, résultats non rendus (**à poser en premier pour KORHOGO 1**) | Requêtes 10.1 à 10.4 | SINEMATIALI (date aberrante) ; KORHOGO 1 : 1 023 échantillons non acceptés, sans numéro labo | Tri erreurs de date et retards réels ; acceptation et numéro labo saisis, ou clôture |
| 11. Type « Autre » | Requêtes 11.1 à 11.3 | Aucun échantillon « Autre » (84 j de médiane en démonstration) | Reclassement des types connus ; règle d'usage de « Autre » |
