# Runbook de déploiement de LSTracker Web

> Workflow simplifié : à chaque release tag `v*`, GitHub Actions build l'image Docker **et** un bundle de déploiement attaché à la GitHub Release. Sur le serveur, un ops télécharge ce bundle (un seul fichier) et lance la stack. Pas de clone git, pas de code source, pas de Maven.

## Sommaire

1. [Vue d'ensemble](#vue-densemble)
2. [Prérequis serveur (une seule fois)](#prérequis-serveur-une-seule-fois)
3. [Récupérer le bundle de release](#récupérer-le-bundle-de-release)
4. [Phase 1 : déploiement DEMO](#phase-1--déploiement-demo)
5. [Phase 2 : validation DEMO](#phase-2--validation-demo)
6. [Phase 3 : déploiement PROD](#phase-3--déploiement-prod)
7. [Phase 4 : validation PROD](#phase-4--validation-prod)
8. [Migration de la production : liste de contrôle](#migration-de-la-production--liste-de-contrôle)
9. [Rollback](#rollback)
10. [Checklist condensée](#checklist-condensée)

---

## Vue d'ensemble

```
GitHub Actions (sur tag v*)
   │
   ├── Build image Docker        →  ghcr.io/itech-ci/labsampletracker:<version>
   └── Génère bundle             →  lstracker-deploy-<version>.tar.gz
                                     (attaché à la GitHub Release)
                                                │
                                                ▼
                                    ┌──────────────────────┐
                                    │  Serveur de déploiement │
                                    │  curl + tar + docker compose up │
                                    └──────────────────────┘
```

Sur le serveur, deux environnements indépendants côte à côte :

| Élément | DEMO | PROD |
|---|---|---|
| Compose file | `docker-compose.demo.yml` | `docker-compose.prod.yml` |
| Env file | `.env.demo` | `.env.prod` |
| App container | `lst_demo_app` | `lst_prod_app` |
| DB container | `lst_demo_db` | `lst_prod_db` |
| Network | `lst_demo_net` | `lst_prod_net` |
| Port app (loopback) | 127.0.0.1:9201 | 127.0.0.1:9200 |
| Port DB (loopback) | 127.0.0.1:5436 | 127.0.0.1:5435 |
| URL publique (via nginx) | `https://lstracker-demo.itech-civ.org` | `https://lstracker.org` |

Networks Docker distincts → isolation totale demo/prod. Bases de données séparées, secrets JWT séparés.

---

## Prérequis serveur (une seule fois)

Si tu déploies sur un serveur où Docker tourne déjà (cas le plus courant si la prod actuelle tourne sous apache2 + Docker), **saute directement à la section suivante**.

### Installer Docker (si serveur vide)

```bash
# OS : Ubuntu 22.04 LTS ou Debian 12
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER
newgrp docker

docker --version          # 24+
docker compose version    # v2+
```

### Firewall (si la demo doit être accessible sans nginx pour validation)

```bash
sudo ufw allow OpenSSH
sudo ufw allow 9201/tcp comment 'LSTracker demo (temporaire pré-nginx)'
sudo ufw enable
```

Pour la **prod via nginx + HTTPS**, voir [NGINX.md](NGINX.md).

---

## Récupérer le bundle de release

Tout commence ici. Choisir la version voulue sur https://github.com/ITECH-CI/LSTracker_web/releases.

```bash
# Variables (adapter la version)
VERSION=2.2.0
URL=https://github.com/ITECH-CI/LSTracker_web/releases/download/v${VERSION}

# Télécharger bundle + checksum
sudo mkdir -p /opt/lstracker
sudo chown $USER:$USER /opt/lstracker
cd /opt/lstracker

curl -fsSLO ${URL}/lstracker-deploy-${VERSION}.tar.gz
curl -fsSLO ${URL}/lstracker-deploy-${VERSION}.tar.gz.sha256

# Vérifier l'intégrité
sha256sum -c lstracker-deploy-${VERSION}.tar.gz.sha256
# lstracker-deploy-2.2.0.tar.gz: OK

# Extraire
tar -xzf lstracker-deploy-${VERSION}.tar.gz
cd lstracker-deploy-${VERSION}

# Vérifier les métadonnées
cat VERSION
ls -la
```

Le dossier contient tout : composes, `.env.example`, configs nginx, scripts ops, docs.

---

## Phase 1 : déploiement DEMO

### 1.1 Préparer `.env.demo`

```bash
cd /opt/lstracker/lstracker-deploy-2.2.0
cp .env.demo.example .env.demo

# Générer les secrets (à copier dans .env.demo)
echo "POSTGRES_PASSWORD=$(openssl rand -base64 48 | tr -dc 'A-Za-z0-9' | head -c 32)"
echo "JWT_SECRET=$(openssl rand -base64 64 | tr -d '\n')"

nano .env.demo
# Remplacer toutes les valeurs CHANGE_ME_*

# Vérifier qu'il n'y a plus aucun CHANGE_ME
grep CHANGE_ME .env.demo && echo "ENCORE DU CHANGE_ME" || echo "OK"

# Protéger le fichier (secrets)
chmod 600 .env.demo
```

### 1.2 Démarrer DEMO

**Sans nginx (phase de validation initiale)** : l'app sera accessible directement sur le port 9201 :

```bash
docker compose --env-file .env.demo \
               -f docker-compose.demo.yml \
               -f docker-compose.demo.public.yml \
               up -d

docker ps --filter "name=lst_demo_"
docker logs lst_demo_app -f --tail 50
# Attendre "Started LabSampleTrackerApplication" puis Ctrl+C
```

**Avec nginx** (recommandé une fois nginx en place, cf. [NGINX.md](NGINX.md)) :

```bash
docker compose --env-file .env.demo \
               -f docker-compose.demo.yml \
               up -d
# Le port 9201 est bindé sur 127.0.0.1, accessible uniquement via nginx
```

### 1.3 Vérifications post-démarrage

```bash
# Healthcheck
curl -fsS http://127.0.0.1:9201/actuator/health
# {"status":"UP"}

# Avec override public.yml : aussi accessible depuis l'extérieur
curl -fsS http://<ip-serveur>:9201/actuator/health   # depuis ton poste

# DB accessible
docker exec lst_demo_db psql -U appuser -d sample_tracker_demo \
  -c "SELECT version();"
```

---

## Phase 2 : validation DEMO

> **Bloque ici jusqu'à ce que la demo soit jugée stable.** N'enchaîne PAS sur la prod sans cette validation.

### 2.1 Tests fonctionnels manuels

- [ ] Login avec un compte admin (créé via SQL initial ou seed)
- [ ] Navigation principale (dashboard, listes, formulaires)
- [ ] Création d'un échantillon → tracking → réception lab
- [ ] Génération de rapport (Jasper)
- [ ] Logout + refresh token cycle

### 2.2 Vérifications sécurité

```bash
# Postgres n'est PAS exposé publiquement (loopback only)
ss -tlnp | grep :5436
# 127.0.0.1:5436 attendu, pas 0.0.0.0

# JWT secret n'est pas un fallback hardcodé
docker exec lst_demo_app env | grep JWT_SECRET | wc -c
# ~ 100 attendu (88 base64 chars + "JWT_SECRET=")
```

### 2.3 Période d'observation

Laisser tourner la DEMO **au moins 48-72h** avec usage réel par les futurs utilisateurs.

```bash
docker logs lst_demo_app --since 24h | grep -iE 'error|exception|fatal' | tail -30
docker stats --no-stream lst_demo_app   # mémoire ne doit pas grimper sans cesse
```

Si rien d'anormal → passer à la **Phase 3**.

---

## Phase 3 : déploiement PROD

> **Prérequis :** Phase 2 validée. Idéalement nginx déjà en place (cf. [NGINX.md](NGINX.md), section migration apache2).

Le bundle déjà téléchargé contient aussi le compose prod. Pas besoin de re-télécharger.

### 3.1 Préparer `.env.prod`

```bash
cd /opt/lstracker/lstracker-deploy-2.2.0
cp .env.prod.example .env.prod

# Générer des secrets DIFFÉRENTS de la demo
echo "POSTGRES_PASSWORD=$(openssl rand -base64 48 | tr -dc 'A-Za-z0-9' | head -c 32)"
echo "JWT_SECRET=$(openssl rand -base64 64 | tr -d '\n')"

nano .env.prod
# Remplacer CHANGE_ME_*. IMPORTANT :
#   - POSTGRES_DB différent de la demo (sample_tracker_prod vs _demo)
#   - POSTGRES_PASSWORD différent de la demo
#   - JWT_SECRET différent de la demo
# Note : POSTGRES_USER reste "appuser" partout (envs isolés par network
# Docker, pas par user). Dumps pg_dump portables entre envs.

grep CHANGE_ME .env.prod   # aucune sortie attendue
chmod 600 .env.prod
```

### 3.2 Démarrer PROD

```bash
docker compose --env-file .env.prod -f docker-compose.prod.yml up -d

docker logs lst_prod_app -f --tail 100
# Attendre "Started LabSampleTrackerApplication"
```

### 3.3 Vérifier PROD

```bash
curl -fsS http://127.0.0.1:9200/actuator/health
ss -tlnp | grep :9200    # 127.0.0.1:9200 attendu

# Containers cohabitent ?
docker ps --filter "name=lst_"
# Doit montrer lst_demo_{app,db} ET lst_prod_{app,db}
```

### 3.4 Configurer nginx pour exposer la PROD

Voir **[NGINX.md](NGINX.md)** §Migration apache2 → nginx pour la migration sans interruption.

### 3.5 Importer les données de production (si migration depuis ancien serveur)

```bash
# Sur l'ancien serveur
pg_dump -h localhost -U appuser sample_tracker > /tmp/prod-dump-$(date +%Y%m%d).sql

# Transférer sur le nouveau
scp ancien-serveur:/tmp/prod-dump-*.sql /tmp/

# Restaurer dans le nouveau container
docker exec -i lst_prod_db psql -U appuser -d sample_tracker_prod \
  < /tmp/prod-dump-YYYYMMDD.sql

# Vérifier
docker exec lst_prod_db psql -U appuser -d sample_tracker_prod \
  -c "SELECT count(*) FROM sample_tracker.app_user;"
```

---

## Phase 4 : validation PROD

### 4.1 Smoke test

- [ ] Login avec un compte réel
- [ ] Action de bout en bout (création + lecture + modification)
- [ ] Aucune erreur 500 dans `docker logs lst_prod_app --tail 100`

### 4.2 Backups automatisés

```bash
crontab -e
```

Ajouter :

```cron
# Backup DB PROD chaque jour à 03h00
0 3 * * * /opt/lstracker/lstracker-deploy-2.2.0/scripts/backup-db.sh prod >> /opt/lstracker/backup.log 2>&1
```

Voir [OPERATIONS.md](OPERATIONS.md) pour le détail.

### 4.3 Monitoring externe

Configurer un uptime monitor sur `https://lstracker.org/` (UptimeRobot, Healthchecks.io). Alerte si DOWN > 2 min.

---

## Mise à jour vers une nouvelle version

C'est là où le workflow bundle brille : pas besoin de modifier le compose, juste de **télécharger le nouveau bundle** et appliquer.

```bash
NEW_VERSION=2.3.0
URL=https://github.com/ITECH-CI/LSTracker_web/releases/download/v${NEW_VERSION}

cd /opt/lstracker
curl -fsSLO ${URL}/lstracker-deploy-${NEW_VERSION}.tar.gz
curl -fsSLO ${URL}/lstracker-deploy-${NEW_VERSION}.tar.gz.sha256
sha256sum -c lstracker-deploy-${NEW_VERSION}.tar.gz.sha256
tar -xzf lstracker-deploy-${NEW_VERSION}.tar.gz

# Backup PRÉ-upgrade obligatoire
cd lstracker-deploy-2.2.0   # ancienne version pour le script
./scripts/backup-db.sh prod

# Copier le .env existant dans le nouveau dossier
cp .env.demo .env.prod /opt/lstracker/lstracker-deploy-${NEW_VERSION}/

# Tester sur DEMO d'abord
cd /opt/lstracker/lstracker-deploy-${NEW_VERSION}
docker compose --env-file .env.demo -f docker-compose.demo.yml up -d
docker logs lst_demo_app -f --tail 50
# Tester pendant 24-72h

# Si OK, appliquer la PROD
docker compose --env-file .env.prod -f docker-compose.prod.yml up -d
docker logs lst_prod_app -f --tail 100
curl -fsS http://127.0.0.1:9200/actuator/health
```

Tu peux supprimer les anciens dossiers `lstracker-deploy-X.Y.Z` après quelques jours de stabilité.

---

## Migration de la production : liste de contrôle

À suivre dans l'ordre, case par case, lors du passage de la production à une nouvelle version (2.2.4 et suivantes). Chaque étape dit comment vérifier qu'elle est faite. Les requêtes citées sont celles de `docs/DOSSIER_DAP_2.2.3.md`, exécutées en lecture seule.

### Avant le jour de la migration

- [ ] La démonstration tourne dans la même version depuis au moins 48 heures, sans erreur dans `docker logs lst_demo_app`.
- [ ] Les décisions de la DAP sont écrites : liste des corrections de dates validée (point 4 du dossier), sort des échantillons sans collecte (point 3), et réponses aux autres points. Sans liste validée, la correction des dates est reportée : le reste de la migration peut avoir lieu.
- [ ] La DISD a la liste des comptes « Utilisateur » à reprendre (requête 7.1) et un responsable désigné pour le faire le jour même.
- [ ] Vérification de la région de test faite (point 5 du dossier) : la requête ne renvoie aucune ligne, ou une région sans aucune donnée rattachée.
- [ ] Utilisateurs prévenus de l'interruption ; convoyeurs et laboratoires invités à synchroniser leurs téléphones avant l'heure de coupure, pour qu'aucune saisie n'attende sur un téléphone pendant la mise à jour.
- [ ] Application mobile de la version publiée et prête à être installée.

### Le jour de la migration

1. **Sauvegarde avant tout changement.**
   - [ ] `./scripts/backup-db.sh prod` exécuté depuis le dossier de la version en service.
   - [ ] Le fichier `/opt/lstracker/backups/prod/lstracker-prod-<horodatage>.sql.gz` existe, sa taille est du même ordre que la sauvegarde de la veille, et il est copié hors du serveur.
   - [ ] Le nom du fichier est noté : c'est lui qu'on restaure en cas de retour arrière.

2. **Nouvelle version et changesets.**
   - [ ] Bundle téléchargé et somme de contrôle vérifiée, `.env.prod` recopié (voir [Mise à jour vers une nouvelle version](#mise-à-jour-vers-une-nouvelle-version)).
   - [ ] `docker compose --env-file .env.prod -f docker-compose.prod.yml up -d`, puis `docker logs lst_prod_app -f` jusqu'à « Started LabSampleTrackerApplication », sans erreur Liquibase.
   - [ ] Les changesets de la version sont passés :

     ```sql
     SELECT id, filename, dateexecuted, exectype
     FROM sample_tracker.databasechangelog
     ORDER BY orderexecuted DESC LIMIT 20;
     ```

     Les changesets annoncés dans le `CHANGELOG.md` de la version figurent en tête, avec `exectype = EXECUTED` et la date du jour.
   - [ ] Les uuid des échantillons sont uniques (2.2.4 et suivantes) :

     ```sql
     SELECT * FROM sample_tracker.sample_uuid_duplicates;
     ```

     La requête ne renvoie aucune ligne et le changeset `013-sample-uuid-unique` figure dans `databasechangelog`. Sinon, le journal de démarrage porte l'avertissement « uuid d'échantillon portés par plusieurs échantillons » : la contrainte d'unicité n'est pas posée et le mobile risque de confondre ces échantillons. Les doublons se traitent à la main (un uuid par échantillon, `gen_random_uuid()::text` pour celui qu'on change), puis l'application est redémarrée : la contrainte se pose alors d'elle-même.
   - [ ] `curl -fsS http://127.0.0.1:9200/actuator/health` renvoie `UP`.

3. **Correction des dates, seulement après validation de la DAP.**
   - [ ] Audit : `scripts/sql/dates_aberrantes.sql` exécuté sans l'option de correction (voir l'en-tête du script). La liste produite est comparée à celle que la DAP a validée ; tout écart arrête l'étape.
   - [ ] Correction : le même script avec `-v corriger=1`. Les valeurs d'origine sont conservées dans la table `sample_dates_avant_correction`.
   - [ ] Contrôle : un second audit ne liste plus que les échantillons laissés « à vérifier », traités à la main selon la décision de la DAP.

4. **Coupure de l'ancienne API mobile (`/api/tracker`).** Aucune application mobile en service ne l'utilise ; elle renvoie des listes d'échantillons sans filtre de périmètre. Elle se coupe dans nginx, sur l'hôte, en ajoutant au bloc `server` de la production, avant `location /` :

   ```nginx
   location /api/tracker/ {
       return 410;
   }
   ```

   - [ ] `sudo nginx -t` sans erreur, puis `sudo systemctl reload nginx`.
   - [ ] `curl -s -o /dev/null -w '%{http_code}\n' https://<domaine>/api/tracker/sample_in_transit` renvoie `410`.
   - [ ] La connexion du mobile (`/api_v2/auth/login`) et une synchronisation fonctionnent toujours.
   - Limite connue de l'ancienne API, sans objet après la coupure : `deliver_sample_at_lab` annonce encore le statut « Transmis » quand le dépôt est figé (échantillon déjà reçu par le laboratoire), alors que le serveur garde le dépôt et le statut enregistrés.

5. **Reprise des comptes « Utilisateur » qui sont des convoyeurs (DISD).**
   - [ ] Chaque compte de la requête 7.1 passe au profil « Convoyeur » depuis Administration › Utilisateurs ; ses circuits restent affectés.
   - [ ] La requête 7.1 ne renvoie plus de compte actif ; la modification figure au journal d'activité.

6. **Vérifications finales.**
   - [ ] Connexion web avec un compte de chaque profil (administrateur, pilotage national, superviseur régional, superviseur de district) : chacun ne voit que son périmètre.
   - [ ] `/coherence` : tous les contrôles au vert, sur la période par défaut et sur une région.
   - [ ] Un téléphone à jour se connecte, synchronise, et une collecte de test apparaît sur le web.
   - [ ] Si la synchronisation OpenELIS est activée : un lancement depuis Administration › Suivi Synchro. OpenELIS se termine sans erreur.
   - [ ] La sauvegarde quotidienne (cron de `backup-db.sh prod`) est toujours en place.

### En cas d'échec

- Avant l'étape 3 : redémarrer la version précédente et restaurer la sauvegarde de l'étape 1 (voir [Rollback](#rollback)).
- Pendant ou après l'étape 3 : la même restauration ramène aussi les dates d'origine ; ne pas tenter de défaire la correction à la main.

### Après la migration

- [ ] Résultat de chaque étape transmis à la DAP et à la DISD (nombre de dates corrigées, comptes repris).
- [ ] Après la décision de la DAP sur les échantillons sans collecte et sa mise en œuvre, la contrainte `ck_sample_collection_or_requester` est validée par un changeset distinct, dans une version ultérieure.

---

## Rollback

### Rollback DEMO ou PROD vers version précédente

```bash
cd /opt/lstracker
ls -d lstracker-deploy-*    # voir les versions disponibles localement

# Backup d'urgence avant rollback
cd lstracker-deploy-2.3.0
./scripts/backup-db.sh prod

# Re-démarrer avec l'ancienne version (le .env est compatible si schéma DB inchangé)
cd /opt/lstracker/lstracker-deploy-2.2.0
docker compose --env-file .env.prod -f docker-compose.prod.yml up -d
docker logs lst_prod_app -f --tail 100
```

Si **schéma DB incompatible** (migration Liquibase qui a tourné) → restaurer le dump pré-upgrade :

```bash
./scripts/restore-db.sh prod /opt/lstracker/backups/prod/lstracker-prod-PRE-UPGRADE.sql.gz
```

---

## Checklist condensée

### Préparation (1 fois)

- [ ] Docker installé et fonctionnel
- [ ] Accès SSH au serveur

### À chaque déploiement initial

- [ ] Bundle téléchargé depuis la Release voulue
- [ ] Checksum SHA256 vérifié
- [ ] `.env.demo` rempli, **aucun CHANGE_ME**, `chmod 600`
- [ ] `docker compose up -d` réussi, 2 containers UP
- [ ] `/actuator/health` retourne UP
- [ ] Login + navigation fonctionnels

### Avant de passer en PROD

- [ ] DEMO observée 48-72h sans erreur
- [ ] `.env.prod` avec secrets **différents** de demo
- [ ] DB name + user **différents** de demo
- [ ] (Si migration) dump importé, count records OK
- [ ] nginx + HTTPS configurés (cf. NGINX.md)

### Post-PROD

- [ ] Backup cron quotidien actif
- [ ] Monitoring externe (uptime)
- [ ] URL communiquée aux users
