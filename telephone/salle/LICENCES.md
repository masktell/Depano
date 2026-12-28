# Données utilisées par la salle

| Donnée | Origine | Licence |
|---|---|---|
| Forme, squelette et peau de la main | [MakeHuman](https://static.makehumancommunity.org), données de base et peau « middleage_lightskinned_male » | CC0 |

Ces données ne sont pas dans le projet. `main.py` et `animation.py` les lisent dans le dossier qui leur est indiqué.

## Refaire les images

1. `salle.py` calcule les six faces, puis `salle.py … sans_telephone` le bureau sans le smartphone. Leurs écrans viennent de `ecrans.html` : `?telephone` donne l'écran de veille du smartphone, `?logo` le logo de celui de l'ordinateur. `convertir.py` les prépare pour l'application.
2. `animation.py` calcule la main, image par image : `largeur=720 echantillons=20 images=15,16,…,81`, puis `largeur=1080 echantillons=48 images=81` pour l'image finale, et de nouveau avec `doigts=1` pour les bouts des doigts, affichés devant l'écran.
3. `ombre.py` adoucit le bord des ombres, puis `film.ps1` prépare les films.
