# Réponses aux observations du 18/11/2026 sur LSTracker 2.2.3

Ce document répond aux observations formulées le 18/11/2026 sur la version 2.2.3, côté mobile et côté web. Pour chaque point, il donne la réponse et la version qui apporte la modification : 2.2.4 (version en préparation) ou 2.3.0 (version suivante). Les deux listes de la fin récapitulent ce qui est intégré en 2.2.4 et ce qui est reporté en 2.3.0.

## 1. Le convoyeur pouvait accepter, rejeter ou modifier un échantillon

**Question posée.** S'agit-il d'une demande du cahier des charges ou d'un oubli ?

**Réponse.** Ce n'était pas une demande : c'était un défaut. Accepter, rejeter, déclarer une analyse terminée ou échouée et marquer un résultat prêt sont des actions du laboratoire. Le convoyeur collecte, dépose, récupère les résultats et les remet au site ; pour le reste, il consulte.

**Corrigé en 2.2.4.**
- Le mobile ne propose plus au convoyeur les actions « Accepter », « Rejeter », « Résultat prêt » et « Analyses échouées ». Seuls le biologiste et l'administrateur les voient. Les écrans de ces actions refusent aussi un profil non autorisé.
- Le serveur applique la même règle, quel que soit le téléphone : il refuse une étape de laboratoire envoyée par un compte de convoyeur, et une étape de convoyeur envoyée par un compte de laboratoire. Sur un téléphone pas encore mis à jour, l'action refusée reste en attente avec un message ; rien n'est enregistré à tort et les autres échantillons envoyés en même temps sont enregistrés normalement.
- Le dépôt ne se modifie plus une fois l'échantillon reçu par le laboratoire, sauf par un administrateur. L'écran « Modifier le dépôt » n'est donc plus proposé au laboratoire.

## 2. Dates erronées et dates futures

**Question posée.** Les erreurs de date peuvent-elles être corrigées avant la mise en production, ou faut-il que le super administrateur s'en charge ?

**Réponse.** Elles sont corrigées une fois pour toutes, à la migration de la production en 2.2.4, après validation par la DAP de la liste des corrections. Le super administrateur n'a pas à les reprendre une à une. La règle proposée garde le jour, le mois et l'heure saisis et remplace l'année par la plus proche de la date d'enregistrement de l'échantillon (par exemple 0024 devient 2024) ; les valeurs d'origine sont conservées. Les cas que la DAP juge douteux sont traités à part, selon sa décision. Sur la production, l'audit relève 423 échantillons sur 46 392 portant une date de collecte aberrante.

**Saisie limitée en 2.2.4.** Pour éviter que ces erreurs se reproduisent :
- une date d'étape ne peut être choisie qu'entre le jour J moins N jours et aujourd'hui. N vaut 30 par défaut et se règle sur le serveur. Une date avant le 1er janvier 2024 ou dans le futur est toujours refusée ;
- sur le mobile, les jours en dehors de cette plage sont grisés dans le calendrier ;
- sur le web, une date hors de la plage est refusée avec un message qui l'explique ;
- une date envoyée par un téléphone pas encore mis à jour est refusée si elle est impossible (avant 2024, ou plus d'un jour dans le futur). Si elle est seulement ancienne, elle est acceptée et inscrite dans une liste de dates à vérifier.

Une plage de quelques jours a été préférée à « l'année en cours seulement » : celle-ci laisserait passer un mois erroné ou une date future dans l'année, et bloquerait en janvier la saisie des collectes de fin décembre.

## 3. TAT qui continue d'augmenter après un statut final

**Corrigé en 2.2.4.** Le TAT d'un échantillon s'arrête à la date de l'étape finale : remise du résultat au site, rejet ou analyse échouée. Les échantillons en cours (en cours d'acheminement, acceptés au laboratoire, analyse terminée, résultats récupérés) continuent de compter jusqu'à aujourd'hui, comme demandé.

Le TAT augmentait pour les dossiers clos dont la date finale n'a jamais été saisie. Ces échantillons n'affichent plus de TAT : la liste montre « - », avec en infobulle la date qui manque. La DAP dispose de la liste de ces échantillons pour décider de leur correction.

Les TAT négatifs visibles sur la capture viennent des années de collecte erronées : ils disparaissent avec la correction des dates (point 2). En attendant cette correction, et pour toute date de ce genre qui resterait, la 2.2.4 écarte des délais un échantillon dont une date d'étape précède le 1er janvier 2024 : il reste compté dans les volumes, mais n'entre plus dans le TAT, les durées par étape ni les rapports, et la liste affiche « - » à la place de son TAT. Les infobulles des délais le rappellent : « dates antérieures à 2024 exclues des délais ». Le TAT de la liste ne prend plus de couleur, faute de cibles de délai définies : les couleurs reviendront en 2.3.0 avec les cibles fixées par la DAP.

## 4. Synchronisation avec OpenELIS

**Question posée.** Comment fonctionne la synchronisation, que signifie « 2 examinés, 0 mis à jour », et comment lire le tableau ?

**Fonctionnement.** À intervalle régulier, LSTracker demande à OpenELIS où en sont les échantillons attendus au laboratoire. Quand OpenELIS indique que l'analyse est terminée ou que le résultat est validé, LSTracker reporte ces dates et fait avancer le statut de l'échantillon. La synchronisation ne modifie rien dans OpenELIS.

**Le numéro labo est indispensable.** C'est le seul lien entre les deux applications. Il est attribué par OpenELIS quand l'échantillon y est enregistré au laboratoire, et doit être saisi dans LSTracker au moment de l'acceptation. Sans ce numéro, l'échantillon ne peut pas être retrouvé dans OpenELIS : il n'est pas interrogé et ne peut pas être mis à jour.

**Lecture de « 2 examinés, 0 mis à jour ».**
- « Examinés » : échantillons pour lesquels OpenELIS a été interrogé pendant ce passage.
- « 0 mis à jour » : pour ces deux échantillons, OpenELIS n'avait rien de nouveau (analyse pas encore terminée, ou numéro labo inconnu d'OpenELIS).
- Les autres échantillons de la liste n'ont pas été interrogés : après 5 passages où leur numéro est resté inconnu d'OpenELIS, un échantillon n'est plus interrogé (« épuisé »). Le bouton de remise à zéro de la ligne le remet dans la file, une fois le numéro corrigé dans LSTracker ou l'échantillon enregistré dans OpenELIS.

**Les colonnes du tableau.**

| Colonne | Signification |
|---|---|
| N° labo | Numéro attribué par OpenELIS, saisi dans LSTracker à l'acceptation |
| Statut actuel | Statut de l'échantillon dans LSTracker |
| Analyse terminée | Date de fin d'analyse reportée depuis OpenELIS ; vide tant qu'OpenELIS ne l'a pas transmise |
| Résultat validé | Date de validation biologique reportée depuis OpenELIS ; vide tant que le résultat n'est pas validé |
| Essais | Nombre de passages consécutifs où le numéro labo est resté inconnu d'OpenELIS |
| Dernier résultat | Réponse au dernier passage : mis à jour, en cours, introuvable, erreur (OpenELIS injoignable, nouvel essai au passage suivant) |

**Ce qui change à l'écran en 2.2.4.** En tête de l'écran, une explication de ce fonctionnement ; le nombre d'échantillons reçus au laboratoire sans numéro labo, par laboratoire ; une infobulle sur chaque colonne du tableau ; et, après un lancement, un message qui dit pourquoi des échantillons n'ont pas été mis à jour (en cours dans OpenELIS, introuvables, épuisés, sans numéro labo).

**Interopérabilité.** L'interopérabilité entre LSTracker et OpenELIS ne fait pas partie du contrat financé par le Fonds mondial. La 2.2.4 rend l'écran plus explicite sans changer le mécanisme. Pour que les résultats remontent, le point décisif reste la saisie du numéro labo à l'acceptation : sur la base de test, un laboratoire compte plus de 1 000 échantillons déposés, jamais acceptés dans LSTracker et sans numéro labo, que la synchronisation ne peut donc pas mettre à jour.

## 5. Kilométrage parcouru par mois dans les rapports

**Intégré en 2.2.4.** Les rapports PDF du convoyeur et du district comportent un tableau « Kilométrage parcouru par mois » : pour chaque mois de la période, la distance totale et le nombre de trajets exploitables. La règle est celle du tableau de bord, rappelée sous le tableau : un trajet partagé par plusieurs échantillons est compté une fois, et les relevés aberrants (départ nul, arrivée inférieure ou égale au départ, plus de 1 000 km) sont écartés. Pour une même période et un même périmètre, le total du rapport est égal à la distance affichée au tableau de bord ; le contrôle de cohérence le vérifie.

## 6. Plusieurs manuels de procédure

**Intégré en 2.2.4.** L'aide publie autant de documents de procédure que nécessaire, chacun avec un titre, une description, un fichier PDF, un ordre d'affichage et un état actif ou inactif. Ils sont listés dans le menu Aide › Manuels de procédure. Le manuel utilisateur reste unique. Seuls les administrateurs nationaux ajoutent, modifient ou retirent ces documents.

## 7. Nature du bilan et nature du prélèvement

**Intégré en 2.2.4, côté web.** La gestion des types d'échantillon se fait désormais en deux volets : l'écran « Nature du bilan » (BI, BS, CV, EID…) et un nouvel écran « Nature du prélèvement » (DBS, sang total, plasma, PSC, crachat, LCR, selles, PV, autre). La liste des échantillons propose un filtre et une colonne « Nature du prélèvement », repris dans l'export. Le serveur met les deux listes à la disposition du mobile.

**Intégré en 2.2.4, côté mobile.** Le mobile ne garde plus ses propres listes fixes : il reprend les deux listes du serveur quand il récupère ses référentiels. Un type créé sur le web, comme « ROUGEOLE », est ainsi proposé à la saisie sans nouvelle version du mobile.

## 8. Résultats récupérés au laboratoire absents de la liste

**Corrigé en 2.2.4.** La carte « Résultats récupérés au laboratoire » comptait des échantillons que la liste n'affichait pas, faute de nom de site ou de laboratoire. Deux corrections :
- le serveur renvoie au mobile le site de collecte de chaque échantillon, qui arrivait vide dans certains cas ;
- le mobile affiche les échantillons sans site ou sans laboratoire sur une ligne « Site non renseigné » ou « Labo non renseigné ». Chaque liste ouverte depuis une carte reprend le nombre de la carte.

## 9. Informations rappelées en lecture seule sur les écrans du mobile

**Intégré en 2.2.4.** Les écrans du mobile sont enrichis comme demandé :
- dépôt au laboratoire et récupération des résultats (convoyeur) : rappel, grisé et non modifiable, du site, du kilométrage d'arrivée au site, de la date de prélèvement et de la date de collecte ; consigne de kilométrage (« Doit être > … km ») mise en évidence par une couleur ;
- cartes des échantillons : date de collecte dans les listes du laboratoire ; site de collecte dans les cartes « Résultats prêts » ;
- acceptation et rejet (laboratoire) : rappel, grisé, des dates de prélèvement et de collecte ;
- résultats prêts en lot : libellés « date et heure de réalisation » et « date et heure de validation », comme sur le bulletin de résultat d'OpenELIS, avec la date d'acceptation rappelée en grisé.

## 10. Historique

Le journal d'activité reste réservé aux administrateurs nationaux et au pilotage national, en consultation pour ce dernier. Merci pour ce retour.

## Évolutions intégrées en 2.2.4

| Évolution | Où |
|---|---|
| Actions de laboratoire retirées au convoyeur ; contrôle des étapes par profil sur le serveur ; dépôt non modifiable après réception | mobile et serveur |
| Fenêtre de saisie des dates d'étape (30 jours par défaut, jamais dans le futur ni avant 2024) ; dates anciennes reçues d'un téléphone listées pour vérification | mobile et web |
| Correction des années de collecte erronées à la migration, après validation par la DAP | base de production |
| TAT arrêté à la date finale ; pas de TAT pour un dossier clos sans sa date finale ; TAT de la liste sans couleur | web |
| Dates d'étape antérieures à 2024 exclues de tous les délais (TAT, durées par étape, rapports), l'échantillon restant compté dans les volumes | web |
| Natures du bilan et du prélèvement : deux écrans d'administration, filtre, colonne et export | web |
| Natures du bilan et du prélèvement lues dans les listes du serveur : un type créé sur le web est proposé à la saisie (point 7) | mobile |
| Informations rappelées en lecture seule (site, kilométrage d'arrivée, dates de prélèvement et de collecte), consigne de kilométrage en couleur, site dans les cartes « Résultats prêts », libellés de la validation en lot (point 9) | mobile |
| Site de collecte et date d'enlèvement renvoyés correctement au mobile | serveur |
| Listes du mobile alignées sur les nombres des cartes (« Résultats récupérés au laboratoire », « Résultats prêts ») | mobile |
| Kilométrage parcouru par mois dans les rapports du convoyeur et du district | web |
| Plusieurs manuels de procédure dans l'aide | web |
| Écran de synchronisation OpenELIS expliqué | web |
| Export CSV de la liste des échantillons avec une recherche sur l'identifiant patient | web |
| Dossier de données à trancher par la DAP complété : dates d'étape manquantes, échantillons sans site de collecte, zones au délai anormal, type « Autre » | documentation |

## Évolutions reportées en 2.3.0

| Évolution | Où |
|---|---|
| Cibles de délai paramétrables, avec retour des couleurs sur le TAT | web |
| Trois indicateurs du cadre de performance de la DAP : taux de rendu des résultats, taux de résultats rendus dans le délai, taux de rejet | web |
| Rapports selon les modèles de la DAP, à l'écran, en Excel et en PDF | web |
| Transfert d'échantillons entre laboratoires | web et mobile |
| Fiche échantillon en lecture seule pour les profils de consultation | web |
| Laboratoires proposés à un superviseur, selon la règle que la DAP retiendra | web |
| Circuit enregistré par le mobile au moment de la collecte | mobile |
| Changement de mot de passe imposé sur le mobile après une réinitialisation | mobile |
| Carte « Circuits » : nombre total de circuits actifs et liste complète | web |
| Écart de 2 échantillons entre la liste et la répartition pour un superviseur | web |
| Corrections de données décidées par la DAP (échantillons sans collecte, dates d'étape manquantes, échantillons restés sans numéro labo, type « Autre ») | base de production |
| Poste laboratoire sur le web, si retenu pour cette version | web |
