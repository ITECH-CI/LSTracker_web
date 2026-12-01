# Référentiels exposés au mobile

Contrat de `GET /api_v2/meta/full` à partir de la version 2.2.4, et règles d'envoi des échantillons qui en dépendent (`POST /api_v2/sync/samples/push`). Les ajouts sont tous additifs : un client qui ne les connaît pas continue de fonctionner sans changement (voir [Rétrocompatibilité](#rétrocompatibilité)).

## Point d'accès

`GET /api_v2/meta/full`, authentifié par le jeton de `/api_v2/auth/login` (en-tête `Authorization: Bearer …`). Réponse JSON, objet unique.

Le client remplace l'ensemble de ses référentiels locaux à chaque appel. `version` est une chaîne opaque, à comparer telle quelle : elle n'est pas numérique.

## Champs existants (inchangés)

| Champ | Contenu |
|---|---|
| `version` | Chaîne opaque. |
| `labs` | Laboratoires proposés à la saisie pour ce compte : `id`, `name`, `labType`. |
| `allLabs` | Tous les laboratoires, pour afficher ceux qu'un échantillon référence : `id`, `name`, `labType`. |
| `circuits` | Circuits du compte : `id`, `name`. |
| `sites` | Sites de collecte du compte : `id`, `name`, `dhisCode`. |
| `circuitSites` | Rattachement des sites aux circuits : `circuitId`, `siteId`. |
| `rejectionTypes` | Motifs de rejet : `id`, `name`. |

## Champs ajoutés en 2.2.4

### `sampleTypes` : natures du bilan

Référentiel `sample_type` existant (écran d'administration « Nature du bilan »). Tableau d'objets :

| Clé | Type | Contenu |
|---|---|---|
| `id` | entier | Identifiant serveur. |
| `code` | chaîne | Code court, unique (`BI`, `BS`, `CV`, `EID`, `TB`, `HPV`, `PrEP`, `IVSA`, `Autre`). C'est la valeur envoyée dans `sample_type` à la synchronisation. |
| `label` | chaîne | Libellé à afficher (« Bilan Initial », « Charge Virale »…). Égal au code si la description est vide. |
| `active` | booléen | `false` : élément désactivé. |
| `order` | entier | Ordre d'affichage croissant. |

Correspondance avec la table : `code` = `sample_type.name`, `label` = `sample_type.description` (ou `name` si elle est vide), `active` = `sample_type.is_active`, `order` = `sample_type.display_order` (colonne ajoutée en 2.2.4, initialisée dans l'ordre actuel des identifiants).

### `sampleNatures` : natures du prélèvement

Nouveau référentiel `sample_nature` (écran d'administration « Nature du prélèvement »). Même forme que `sampleTypes` : `id`, `code`, `label`, `active`, `order`.

Valeurs initiales, dans cet ordre. Le code reprend, en majuscules, la valeur que le mobile envoie aujourd'hui dans `sample_nature` ; le libellé est celui à afficher.

| `code` | `label` |
|---|---|
| `DBS` | DBS |
| `SANG TOTAL` | Sang total |
| `PLASMA` | Plasma |
| `PSC` | PSC |
| `CRACHAT` | Crachat |
| `LCR` | LCR |
| `SELLES` | Selles |
| `PV` | PV |
| `AUTRE` | Autre |

### Règles communes aux deux référentiels

- Les deux tableaux contiennent **tous** les éléments, actifs et désactivés, triés par `order` puis par `label`. Un élément désactivé reste nécessaire pour afficher un échantillon déjà saisi avec cette valeur.
- À la saisie, le client ne propose que les éléments `active: true`.
- Un élément n'est jamais supprimé, seulement désactivé : un `id` ou un `code` reçu reste valable.

### `entryWindowDays` : fenêtre de saisie des dates

Entier, toujours présent : nombre de jours en arrière autorisés pour une date d'étape (collecte, dépôt, acceptation, analyse, résultats, rejet). Valeur par défaut : 30 ; réglée côté serveur par la propriété `lstracker.saisie.fenetre-jours`. La date de prélèvement suit une règle propre (voir plus bas).

**À la saisie** (web, et saisie sur le mobile), une date d'étape doit être :

- postérieure ou égale au début du jour calendaire `aujourd'hui − entryWindowDays`, à l'heure du serveur ;
- antérieure ou égale à l'instant présent, à 5 minutes près : aucune date dans le futur ;
- postérieure ou égale au 1er janvier 2024, garde-fou absolu.

Le serveur applique cette règle strictement à la saisie web. Le mobile l'applique à sa propre saisie, pour le confort de l'utilisateur.

**À la synchronisation**, une saisie faite hors ligne peut arriver après plusieurs jours. Le serveur ne refuse que les dates impossibles :

- antérieures au 1er janvier 2024 ;
- postérieures à l'instant de réception de plus de 24 heures.

Ces échantillons sont refusés avec le code `DATE_OUT_OF_WINDOW`. Une date antérieure à `aujourd'hui − entryWindowDays` reste acceptée : l'échantillon est enregistré, l'écart est journalisé et la date est inscrite dans la liste des dates à vérifier (table `sample_date_review`).

**Date de prélèvement** (`collection_date`). C'est une date clinique : un prélèvement (un DBS, par exemple) peut attendre longtemps au site avant la collecte. Elle n'est pas soumise à `entryWindowDays` et doit être :

- postérieure ou égale au 1er janvier 2024 ;
- antérieure ou égale à la date de collecte (`pickup_date`, sinon la date d'enregistrement de la collecte) ;
- jamais dans le futur (même tolérance d'horloge que les autres dates : 5 minutes sur le web, 24 heures à la synchronisation).

Le serveur applique cette règle sur le web comme à la synchronisation (refus `DATE_OUT_OF_WINDOW`) et n'inscrit jamais la date de prélèvement dans la liste des dates à vérifier. Le mobile applique la même règle et affiche en plus un avertissement, non bloquant, quand la date de prélèvement précède la date de collecte de plus de 60 jours.

Seules les dates saisies ou modifiées sont contrôlées : une date déjà enregistrée et renvoyée telle quelle n'est jamais refusée.

## Exemple de réponse

```json
{
  "version": "v-4-12-87-6-87-18",
  "labs": [{ "id": 6, "name": "Labo de district A", "labType": "DISTRICT" }],
  "allLabs": [{ "id": 6, "name": "Labo de district A", "labType": "DISTRICT" }],
  "circuits": [{ "id": 1, "name": "Circuit 1" }],
  "sites": [{ "id": 101, "name": "Site A", "dhisCode": "SITE-A" }],
  "circuitSites": [{ "circuitId": 1, "siteId": 101 }],
  "rejectionTypes": [{ "id": 1, "name": "Échantillon hémolysé" }],
  "sampleTypes": [
    { "id": 1, "code": "BI", "label": "Bilan Initial", "active": true, "order": 1 },
    { "id": 3, "code": "CV", "label": "Charge Virale", "active": true, "order": 3 }
  ],
  "sampleNatures": [
    { "id": 1, "code": "DBS", "label": "DBS", "active": true, "order": 1 },
    { "id": 2, "code": "SANG TOTAL", "label": "Sang total", "active": true, "order": 2 }
  ],
  "entryWindowDays": 30
}
```

## Envoi des échantillons

`POST /api_v2/sync/samples/push`, corps `{ "samples": [ … ] }`. Les champs existants ne changent pas.

### Natures

- `sample_type` : `code` d'une nature du bilan (`sampleTypes`).
- `sample_nature` : `code` d'une nature du prélèvement (`sampleNatures`).

La correspondance se fait sur le code, sans tenir compte de la casse ni des espaces en début et en fin (« Autre » envoyé par le mobile correspond au code `AUTRE`). Une valeur `sample_nature` inconnue du référentiel n'entraîne pas de refus : le texte est conservé tel quel dans l'échantillon, sans rattachement au référentiel, et signalé dans le journal du serveur.

### Refus par échantillon

Un échantillon peut être refusé individuellement sans que le reste du lot échoue. La réponse garde la liste `mapped` des échantillons enregistrés et ajoute la liste `rejected` :

```json
{
  "mapped": [{ "uuid": "5b1d…", "external_id": "1842" }],
  "rejected": [
    {
      "uuid": "9c07…",
      "code": "DATE_OUT_OF_WINDOW",
      "message": "La date de collecte (02/09/2027) est dans le futur."
    }
  ]
}
```

| `code` | Cause |
|---|---|
| `TRANSITION_NOT_ALLOWED` | Étape réservée à un autre profil : étapes de laboratoire (acceptation, rejet, analyse, analyse échouée, résultat prêt) envoyées par un compte convoyeur, étapes de convoyeur (collecte, dépôt, récupération et remise des résultats) envoyées par un profil de laboratoire, toute étape envoyée par un compte de consultation, ou modification du dépôt après la réception par le laboratoire. |
| `DATE_OUT_OF_WINDOW` | Date impossible : antérieure au 1er janvier 2024, postérieure de plus de 24 heures à l'instant de réception, ou date de prélèvement postérieure à la date de collecte. |

Le profil vient du rôle ou du type du compte. Un compte au rôle USER est convoyeur s'il est de type CONVOYEUR, profil de laboratoire s'il est de type BIOLOGISTE, et compte de consultation pure (aucune étape) sinon.

**Pas de recul.** Un envoi qui ramènerait un échantillon à une étape antérieure à celle du serveur (une copie restée à « Transmis » après l'acceptation par le laboratoire, par exemple) n'est pas refusé : le serveur garde son statut et les dates des étapes ultérieures, applique les autres champs autorisés et journalise l'écart. La récupération suivante remet le téléphone à jour.

`message` est rédigé pour être affiché tel quel à l'utilisateur. Un échantillon refusé n'est pas modifié sur le serveur ; le client le garde en attente et peut le renvoyer une fois corrigé.

## Rétrocompatibilité

- **Champs ajoutés à `meta/full`** : le mobile en service lit chaque référentiel par son nom et ignore les clés qu'il ne connaît pas. `sampleTypes`, `sampleNatures` et `entryWindowDays` sont donc sans effet sur lui ; il garde ses listes internes de natures.
- **Natures envoyées** : les valeurs que le mobile en service envoie dans `sample_type` et `sample_nature` correspondent aux codes initiaux des deux référentiels (à la casse près pour « Autre »).
- **Dates des saisies hors ligne** : une saisie ancienne reste acceptée à la synchronisation ; seules les dates impossibles sont refusées.
- **Liste `rejected`** : le mobile en service ne la lit pas. Un échantillon refusé est absent de `mapped` : le mobile le garde en attente avec le message « Non acquitté par le serveur lors du dernier push ». Rien n'est perdu et le reste du lot est enregistré.
