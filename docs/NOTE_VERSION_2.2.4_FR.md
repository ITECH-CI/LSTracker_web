# Note de version : LSTracker 2.2.4

*Application web 2.2.4 et application mobile 2.2.4 (build 11), décembre 2026*

> Document destiné aux utilisateurs, aux responsables de laboratoire, aux
> superviseurs, aux administrateurs et aux partenaires. Il présente, en
> langage simple, ce que la version 2.2.4 change dans l'usage quotidien, sur
> le web comme sur le téléphone.

---

## Vue d'ensemble

La version 2.2.4 porte sur **quatre axes** :

1. **Des comptes plus lisibles** : un seul statut par compte et des messages de blocage clairs.
2. **Une saisie plus sûre** : la nature du prélèvement visible à chaque étape, des listes de choix tenues à jour par le serveur, des dates contrôlées.
3. **Un téléphone plus simple à utiliser et à dépanner** : un écran « À propos » et une navigation qui n'empile plus les écrans.
4. **Des durées fiables** : les dates impossibles n'entrent plus dans les délais affichés.

---

## 1. Des comptes plus lisibles

**Un seul statut par compte.** La liste des utilisateurs et la fiche d'un utilisateur affichent désormais un statut unique, au lieu de deux pastilles séparées :

| Statut | Signification |
|---|---|
| **Actif** (vert) | Le compte fonctionne normalement. |
| **Mot de passe à changer** (orange) | Le mot de passe a été réinitialisé : l'utilisateur doit en choisir un nouveau à sa prochaine connexion. |
| **Verrouillé** (rouge) | Le compte est bloqué, après 5 échecs de connexion ou par un administrateur. |
| **Désactivé** (gris) | Le compte n'est plus utilisé : connexion impossible. |

En survolant « Verrouillé », l'administrateur voit la cause et la date du blocage, et le rappel que le bouton cadenas débloque le compte. Le filtre de la liste reprend ces quatre statuts.

**Des messages de blocage clairs, aussi sur le téléphone.** À partir du troisième essai manqué, l'application mobile affiche le message du serveur : le nombre d'essais restants en orange, puis, au cinquième, le blocage du compte en rouge avec la consigne de contacter l'administration centrale.

**Des formulaires compréhensibles.** Une erreur dans la création d'un compte ou dans son profil s'affiche sous le champ concerné, en clair. L'identifiant de connexion suit une seule règle, rappelée sous le champ : de 5 à 20 caractères, lettres et chiffres uniquement.

**Bénéfice** : l'administrateur comprend d'un coup d'œil pourquoi un agent ne peut pas se connecter et sait quoi faire ; l'agent sait où il en est avant d'être bloqué.

## 2. Une saisie plus sûre

### La nature du prélèvement visible à chaque étape

La nature du prélèvement (DBS, sang total, plasma, crachat…) est un critère d'acceptation au laboratoire. Sur le téléphone, elle apparaît désormais dans toutes les listes (échantillons, résultats prêts, résultats récupérés), sur la fiche de l'échantillon et dans le rappel affiché à chaque changement d'état, avec le type de bilan.

Pour les anciens échantillons, saisis avant que ce champ existe, la mention **« Nature non renseignée »** s'affiche en gris : l'information manque, elle n'est pas perdue. L'historique est laissé tel quel ; la nature n'est pas devinée à partir du type de bilan.

Sur le web, la liste des échantillons et son export affichent la nature et permettent de filtrer dessus.

### Des listes de choix tenues à jour par le serveur

Les listes « Nature du bilan demandé » et « Nature du prélèvement » sont désormais gérées sur le web, par l'administration centrale, et envoyées aux téléphones. Les deux applications proposent donc exactement les mêmes choix. Une valeur retirée n'est plus proposée, mais reste affichée sur les échantillons qui la portent. Les listes restent disponibles sans réseau.

### Les dates d'étape dans une fenêtre de 30 jours

Pour éviter les erreurs de frappe sur l'année ou le mois, le calendrier ne propose que les 30 derniers jours pour une date d'étape (collecte, dépôt, acceptation, résultat…). Ce délai se règle sur le serveur.

- Un échantillon saisi il y a plus longtemps reste modifiable et s'envoie normalement.
- La date de prélèvement se choisit entre le 1er janvier 2024 et le jour de la collecte. Si elle date de plus de 60 jours avant la collecte, le téléphone affiche « Prélèvement ancien, vérifiez la date. », sans bloquer.
- Une date ancienne envoyée par un téléphone est acceptée et inscrite dans une liste de dates à vérifier. Seule une date impossible (avant 2024, ou dans le futur) est refusée.

### Chacun ses étapes

Accepter, rejeter, déclarer un résultat prêt ou une analyse échouée sont réservés au laboratoire. Le convoyeur ne voit plus ces actions ; il peut corriger son dépôt tant que le laboratoire n'a pas reçu l'échantillon. Le serveur applique la même règle : un envoi refusé ne bloque pas les autres échantillons, et un envoi en retard ne fait plus revenir un échantillon à une étape antérieure.

**Bénéfice** : moins d'erreurs de saisie, des informations complètes pour le laboratoire, et les mêmes listes partout.

## 3. Un téléphone plus simple à utiliser et à dépanner

### L'écran « À propos »

Accessible depuis le menu du compte et depuis l'écran de connexion, il indique la version de l'application, le serveur utilisé, le compte connecté, la dernière synchronisation, le nombre d'échantillons en attente d'envoi ou refusés, et le modèle du téléphone. Le bouton **« Copier les informations »** permet de tout transmettre au support en un geste, par message ou par courriel. Aucun mot de passe ni aucune donnée patient n'y figure.

### Une synchronisation sans empilement d'écrans

Appuyer plusieurs fois sur « Sync » ou sur un onglet de la barre du bas n'ouvre plus le même écran plusieurs fois : le retour arrière ramène directement à l'écran précédent. Un échantillon refusé par le serveur est signalé sur l'écran Synchronisation et sur sa fiche, avec la raison du refus ; il repart après correction ou d'un appui sur « Renvoyer ».

### Des écrans de saisie qui rappellent l'essentiel

Les écrans de dépôt et de récupération rappellent, en gris, les informations déjà saisies : kilométrage, dates de prélèvement et de collecte, date d'acceptation. Les cartes des résultats récupérés indiquent le site de collecte, et les listes ouvertes depuis un tableau de bord reprennent exactement le total de la carte.

**Bénéfice** : moins de manipulations inutiles pour les agents, et un dépannage plus rapide quand un téléphone pose problème.

## 4. Des durées fiables

Certaines dates enregistrées portent une année impossible, souvent une faute de frappe : 0024 au lieu de 2024, ou au contraire 2028, 2055, voire 2824. Elles faussaient les délais : un district affichait un délai de traitement de plus de 365 000 jours.

Désormais, un échantillon dont une date d'étape est **antérieure au 1er janvier 2024 ou dans le futur** reste compté dans les volumes, mais n'entre plus dans les durées : délai de traitement (TAT), durées par étape, délai au laboratoire, délai d'acheminement, rapports PDF et export. Dans la liste des échantillons, son délai s'affiche « - », avec une infobulle qui en donne la raison. Les rapports PDF le rappellent en pied de page.

Les dates erronées déjà présentes en production seront corrigées lors de la migration ; l'exclusion couvre la période d'ici là et tout nouveau cas.

**Bénéfice** : des délais médians qui reflètent la réalité du terrain, pour le suivi comme pour le reporting.

## 5. Autres améliorations

- **Rapports du convoyeur et du district** : un tableau du kilométrage parcouru par mois.
- **Aide** : plusieurs manuels de procédure consultables depuis le menu Aide, publiés par l'administration centrale.
- **Synchronisation avec OpenELIS** : l'écran de suivi explique pourquoi certains échantillons ne sont pas mis à jour (sans numéro de laboratoire, OpenELIS ne peut pas les retrouver) et les compte par laboratoire.
- **Suivi des échantillons** : chaque échantillon garde le même identifiant d'une synchronisation à l'autre, ce qui fiabilise sur le téléphone le suivi des envois refusés et des conflits.

---

## À faire au déploiement

Ces opérations sont faites par l'équipe d'exploitation, dans cet ordre.

1. **Contrôler les identifiants d'échantillon en double**, juste après la mise à jour du serveur. La requête suivante doit ne renvoyer aucune ligne :

   ```sql
   SELECT * FROM sample_tracker.sample_uuid_duplicates;
   ```

   Si elle renvoie des lignes, traiter les doublons comme l'indique la liste de contrôle de migration (`docs/DEPLOYMENT.md`), puis redémarrer l'application. Tant que des doublons existent, le journal de démarrage affiche un avertissement qui les cite.

2. **Mettre à jour tous les téléphones** vers l'application mobile 2.2.4, après la mise à jour du serveur. Avant l'installation, synchroniser le téléphone pour envoyer les saisies en attente.

3. **Vérifier la version sur chaque téléphone** : ouvrir « À propos » (menu du compte, ou écran de connexion) et contrôler la ligne « Version : 2.2.4 (build 11) ». Se connecter, ou ouvrir l'écran Synchronisation, pour recevoir les nouvelles listes de choix et la fenêtre de saisie.

Un téléphone resté sur une version antérieure continue de fonctionner, mais n'affiche ni les nouvelles listes, ni la fenêtre de saisie, et peut envoyer des échantillons sans nature du prélèvement.

---

## Bénéfices par profil

| Pour… | Bénéfice |
|---|---|
| **Convoyeurs** | Écrans allégés, rappels des informations déjà saisies, plus d'écrans empilés, messages de connexion clairs |
| **Laboratoires** | Nature du prélèvement visible à chaque étape, actions de laboratoire réservées au laboratoire |
| **Superviseurs et pilotage** | Délais fiables, kilométrage mensuel dans les rapports |
| **Administrateurs** | Statut des comptes lisible, listes de choix gérées en un seul endroit, écran « À propos » pour le dépannage |

---

## Repères de versions

- **LSTracker web** : **2.2.4**
- **Application mobile** : **2.2.4 (build 11)**

---

## Prochaines étapes

- Déploiement en **production** après validation en **démonstration**, avec la correction des dates erronées.
- Version 2.3.0 : version minimale du téléphone imposée à la synchronisation, avec un message clair et sans perte des saisies en attente, et suivi de la version utilisée par chaque compte.

*Pour toute question : équipe LSTracker / I-TECH Côte d'Ivoire.*
