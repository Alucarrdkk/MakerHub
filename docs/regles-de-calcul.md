# Règles de calcul

Toutes les formules de MakerHub, avec la classe qui les calcule et un exemple chiffré pas à pas.
Les constantes sont regroupées dans deux classes **pures** (sans Spring ni base de données, donc faciles à
tester et à expliquer) :

| Classe | Constantes |
|---|---|
| `forecast/ForecastCalculator` | `CONSUMPTION_WINDOW_DAYS = 30`, `RECENT_WINDOW_DAYS = 7`, `UNUSUAL_CONSUMPTION_RATIO = 1.5`, `ORDER_MARGIN_DAYS = 7` |
| `order/OrderQuantityCalculator` | `COVERAGE_DAYS = 14` |

Le seuil d'approbation est le seul paramètre réglable : `app.orders.approval-threshold` (500,00 € par défaut,
variable `ORDER_APPROVAL_THRESHOLD`).

> **Valeurs exactes et arrondi d'affichage.** Tous les calculs et toutes les comparaisons utilisent les valeurs
> **exactes** (non arrondies). L'arrondi n'intervient qu'à l'affichage, à un seul endroit : `ForecastMapper`
> (consommations au centième le plus proche, jours avant rupture au dixième **vers le bas**). Les autres
> fonctionnalités (propositions, notifications, assistant, rapport) passent par `ForecastService.calculateAll()`
> ou `calculateFor()`, qui renvoient les valeurs exactes.

---

## 1. Consommation moyenne et consommation récente

```
consommation moyenne / jour = sorties des 30 derniers jours ÷ 30
consommation récente / jour = sorties des 7 derniers jours ÷ 7
```

- **Classe** : `ForecastCalculator.calculate` ; les totaux viennent de `ForecastService` (une requête agrégée
  pour tous les produits, `StockMovementRepository.sumOutflowsByProductSince`).
- Seules les **sorties** (`OUT`) comptent. La fenêtre est **glissante** : de « maintenant − 30 jours » à maintenant.
- On divise par 30 jours **calendaires** (week-ends compris), pas par le nombre de jours ouvrés.

**Exemple** (ordre de grandeur de la carte ESP32 dans les données de démo) : 20 sorties d'une carte sur les
30 derniers jours.

| Étape | Calcul | Résultat |
|---|---|---|
| Consommation exacte | 20 ÷ 30 | 0,666 666… carte/jour |
| Affichage | arrondi au centième | **0,67** |

---

## 2. Jours avant rupture et date de rupture estimée

```
jours avant rupture = stock actuel ÷ consommation moyenne
date de rupture     = aujourd'hui + partie entière (jours avant rupture)
```

Cas particuliers (`ForecastCalculator.daysUntilStockout`) :

| Situation | Jours avant rupture | Date de rupture |
|---|---|---|
| Stock = 0 | 0 | aujourd'hui (même sans consommation) |
| Stock > 0 et consommation = 0 | indéfini (`null`) | aucune : la rupture n'arrivera pas au rythme actuel |
| Sinon | stock ÷ consommation | aujourd'hui + jours **arrondis à l'entier inférieur** |

« Aujourd'hui » est la date dans le fuseau de l'atelier (`app.time-zone`, `Europe/Brussels` par défaut).

**Exemple** : stock 13, consommation 2 par jour, aujourd'hui le 10/12.

| Étape | Calcul | Résultat |
|---|---|---|
| Jours exacts | 13 ÷ 2 | 6,5 |
| Date de rupture | 10/12 + 6 (partie entière) | **16/12** |
| Affichage des jours | arrondi au dixième vers le bas | **6,5** |

Pourquoi « vers le bas » à l'affichage : avec 4,96 jours, un arrondi au plus proche afficherait « 5,0 jours »
alors que la date est aujourd'hui + 4. En tronquant (« 4,9 »), l'écran reste cohérent avec la date.

---

## 3. Statut d'un produit (`ForecastStatus`)

Testé **dans cet ordre**, le premier qui correspond l'emporte (`ForecastCalculator.status`) :

| Ordre | Statut | Condition | Sens |
|:-:|---|---|---|
| 1 | `OUT_OF_STOCK` (rupture) | stock = 0 | le produit manque déjà |
| 2 | `CRITICAL` (critique) | jours avant rupture **<** délai fournisseur | même commandé aujourd'hui, il arrivera trop tard |
| 3 | `TO_ORDER` (à commander) | stock **≤** seuil minimum **ou** jours avant rupture **≤** délai fournisseur + 7 | il faut commander maintenant (7 jours de marge) |
| 4 | `OK` | sinon | rien à faire |

Un produit sans consommation (jours indéfinis) ne peut être que `OUT_OF_STOCK`, `TO_ORDER` (par le seuil) ou `OK`.

**Exemples** — fournisseur à 4 jours de délai, seuil minimum 5, consommation 1 par jour :

| Stock | Jours avant rupture | Test 1 | Test 2 : jours < 4 ? | Test 3 : stock ≤ 5 ou jours ≤ 11 ? | Statut |
|---:|---:|:-:|:-:|:-:|---|
| 0 | 0 | oui | — | — | `OUT_OF_STOCK` |
| 3 | 3 | non | **oui** | (oui aussi, mais trop tard) | `CRITICAL` |
| 10 | 10 | non | non | **oui** (10 ≤ 11) | `TO_ORDER` |
| 20 | 20 | non | non | non | `OK` |

**Exemple tiré du seed** : carte ESP32 — stock 4, seuil 10, délai ElectroComposants 10 jours, ≈ 0,67 carte/jour.
4 ÷ 0,666… = 6,0 jours < 10 → **`CRITICAL`** (et non `TO_ORDER`, bien que le stock soit aussi sous le seuil).

**Pourquoi les valeurs exactes comptent** : 11,04 jours s'affichent « 11,0 » mais 11,04 ≤ 11 est faux ; le
produit n'est donc pas « à commander » par ce critère. Comparer la valeur affichée donnerait un autre statut.

---

## 4. Situation inhabituelle (hausse de consommation)

```
inhabituelle si  consommation moyenne > 0
             et  consommation récente (7 j) > 1,5 × consommation moyenne (30 j)
```

- **Classe** : `ForecastCalculator.isUnusual`. Le résultat est affiché dans les prévisions, ajouté à la
  justification des propositions, et signalé par l'assistant et le rapport hebdomadaire.

**Exemple** : 150 vis sorties sur 30 jours, dont 70 sur les 7 derniers jours.

| Étape | Calcul | Résultat |
|---|---|---|
| Moyenne 30 j | 150 ÷ 30 | 5 / jour |
| Récente 7 j | 70 ÷ 7 | 10 / jour |
| Seuil d'alerte | 1,5 × 5 | 7,5 / jour |
| Test | 10 > 7,5 | **inhabituelle** |

La justification de la proposition ajoute alors : « Attention : consommation en hausse, 10/jour sur les
7 derniers jours contre 5/jour en moyenne sur 30 jours : la quantité peut être augmentée. » La moyenne sur
30 jours sous-estime peut-être le besoin : c'est au magasinier de décider.

---

## 5. Quantité « déjà en commande »

```
déjà en commande (produit) = Σ (quantité commandée − quantité reçue)
                             sur les lignes des bons VALIDATED et PARTIALLY_RECEIVED
```

- **Classe** : `PurchaseOrderLineRepository.sumQuantityOnOrderByProduct` (une requête `GROUP BY`), statuts
  `PurchaseOrderStatus.AWAITING_DELIVERY`.
- Ne comptent **pas** : les brouillons et bons à approuver (pas encore envoyés au fournisseur ; leurs produits
  sont simplement ignorés par les propositions), les bons reçus, annulés et **soldés** (`CLOSED` : le reliquat
  n'arrivera plus).

**Exemple** pour un produit :

| Bon | Statut | Commandé | Reçu | Compté |
|---|---|---:|---:|---:|
| A | `VALIDATED` | 200 | 0 | 200 |
| B | `PARTIALLY_RECEIVED` | 100 | 60 | 40 |
| C | `CLOSED` | 50 | 20 | 0 (soldé) |
| D | `DRAFT` | 80 | 0 | 0 (pas envoyé) |
| **Total** | | | | **240** |

---

## 6. Quantité proposée

```
besoin = consommation moyenne × (délai fournisseur + 14 jours de couverture)
         + seuil minimum − stock actuel − déjà en commande

si besoin ≤ 0 : rien à proposer
sinon         : quantité = besoin arrondi au multiple SUPÉRIEUR du conditionnement
```

- **Classe** : `OrderQuantityCalculator.calculate` ; texte explicatif : `ProposalJustification.build` ;
  orchestration : `OrderProposalService`.
- Candidats : produits dont le statut n'est **pas** `OK`. Un produit déjà présent dans un brouillon ou un bon à
  approuver est ignoré. Les lignes sont regroupées **par fournisseur** : le brouillon existant du fournisseur
  est complété, sinon un nouveau brouillon est créé.
- 14 jours de couverture : la commande doit tenir deux semaines après la livraison, pour ne pas recommander
  chaque semaine les mêmes produits.
- Le besoin est d'abord nettoyé à 6 décimales (`cleanNeed`) : en virgule flottante, 20 ÷ 30 × 24 donne
  15,999 999 999 999 998 au lieu de 16 ; sans cette précaution, un besoin de 31 avec des colis de 31 deviendrait 62.

**Exemple tiré du seed** : carte ESP32 — consommation 20 ÷ 30 par jour, délai 10 j, seuil 10, stock 4,
10 cartes déjà en commande (bon ElectroComposants validé, en retard), conditionnement 5.

| Étape | Calcul | Résultat |
|---|---|---|
| Couverture | 0,666… × (10 + 14) | 16 |
| + seuil minimum | 16 + 10 | 26 |
| − stock | 26 − 4 | 22 |
| − déjà en commande | 22 − 10 | **besoin 12** |
| Arrondi au conditionnement | 12 ÷ 5 = 2,4 → 3 colis | **15 cartes** |

Justification enregistrée avec la ligne (texte de `ProposalJustification`) :

> Consommation moyenne 0,67/jour × (délai 10 j + couverture 14 j) = 16 ; + seuil minimum 10 ; − stock 4 ;
> − déjà en commande 10 ; besoin 12 → 15 (conditionnement de 5).

Le besoin affiché est arrondi au **dixième supérieur** : un besoin de 0,01 s'affiche « 0,1 », jamais « 0 »
(ce qui contredirait « besoin ≤ 0 → pas de proposition »).

**Contre-exemple** (vis M4 du seed) : stock 150, seuil 200, 200 déjà en commande, délai 2 j. Avec une
consommation d'environ 5,3 par jour : 5,3 × 16 + 200 − 150 − 200 ≈ −65 → besoin négatif, **aucune proposition** :
la commande en cours couvre déjà le besoin.

---

## 7. Seuil d'approbation d'un bon

```
total du bon = Σ (quantité commandée × prix unitaire figé de la ligne)
approbation requise si  total > seuil   (strictement)
```

- **Classe** : `PurchaseOrder.requiresApproval` et `PurchaseOrder.validate` ; seuil fourni par
  `PurchaseOrderService.approvalThreshold()`, lu dans `app.orders.approval-threshold`.
- Total ≤ seuil : le magasinier valide. Total > seuil : le magasinier **soumet** (valider lui renvoie 403) ;
  un responsable approuve ou refuse. Un responsable peut valider directement. Détails :
  [approbation-des-bons.md](architecture/approbation-des-bons.md).

**Exemple tiré du seed** : bon « à approuver » de Matériaux Laser Wallonie.

| Ligne | Calcul | Montant |
|---|---|---:|
| Panneau peuplier 3 mm | 150 × 3,20 € | 480,00 € |
| Feuille acrylique 3 mm | 10 × 8,90 € | 89,00 € |
| **Total** | | **569,00 €** > 500,00 € → approbation requise |
| Après correction à 100 panneaux | 100 × 3,20 + 89,00 | **409,00 €** ≤ 500,00 € → le magasinier valide |

Cas limite : un bon de 500,00 € pile, avec un seuil de 500,00 €, se valide directement.

---

## 8. Dates d'un bon et retard

```
livraison prévue = date de validation (ou d'approbation) + délai du fournisseur
en retard        = statut VALIDATED ou PARTIALLY_RECEIVED  et  livraison prévue < aujourd'hui
```

- **Classes** : `PurchaseOrderApprovalService.expectedDeliveryDate`, `PurchaseOrder.isLate`.

**Exemple tiré du seed** : bon ElectroComposants (10 cartes ESP32) validé il y a 12 jours, délai 10 jours →
livraison prévue il y a 2 jours → **en retard** (notification `LATE_DELIVERY` au démarrage).

---

## 9. Alerte « seuil atteint »

```
alerte THRESHOLD_REACHED si  stock avant > seuil  et  stock après ≤ seuil
```

- **Classe** : `NotificationService.notifyIfThresholdReached`, appelée par `StockMovementService.recordMovement`
  dans la même transaction que le mouvement.
- Seul le **franchissement** déclenche l'alerte : un produit déjà sous le seuil ne réalerte pas à chaque sortie,
  et une entrée ne peut jamais la déclencher.

**Exemple** (filament PLA noir du seed, seuil 5) :

| Mouvement | Stock avant → après | Alerte ? |
|---|---|:-:|
| Sortie de 7 | 12 → 5 | **oui** (12 > 5 et 5 ≤ 5) |
| Sortie de 1 | 5 → 4 | non (déjà au seuil) |
| Entrée de 8 | 4 → 12 | non |
| Sortie de 7 | 12 → 5 | oui si l'alerte précédente a été lue (sinon anti-doublon) |
