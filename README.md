# LeafPodcast

Bibliothèque podcast locale et suivi d'émissions par flux RSS officiel — tout visible dès l'entrée.

## Version 0.3.0
- 40 émissions de départ (+16), catégories Humour/Économie/Environnement.
- File d'écoute, repères (bookmarks) par épisode, progression %, compteur d'écoutes, tris.
- Abonnements RSS gardés : actualiser en un toucher, import/export OPML ; flux lus en arrière-plan, bornés (2 Mo, 200 épisodes).
- Lecteur : -15 s/+1 min, vitesses 0,5× à 2,5×, sommeil « fin de l'épisode », curseur qui ne cherche qu'au relâcher.
- Fluidité : listes paginées (mode calme), position sauvegardée toutes les 10 s.

## Version 0.2.0
- Épisodes audio du téléphone (ajout multiple) et épisodes reçus des flux RSS officiels collés par l'utilisateur, lus depuis la source.
- 24 émissions de départ par catégories avec page officielle (Radio France, Arte Radio, science, info…).
- Lecteur complet : arrière-plan avec notification, reprise de position, vitesse 0.75× à 2×, -30 s/+30 s, épisode suivant automatique, minuteur de sommeil.
- Recherche, catégories, favoris, récents, à écouter/terminés, au hasard.
- Export/import JSON (ancien format tableau 0.1.0 toujours relu), journal de crash, thème et couleur au choix.
- Ancienne bibliothèque `leafpodcast_local`/`episodes` [{title, uri}] conservée exactement, champs supplémentaires ignorés par l'ancienne version.

Installation : par-dessus l'ancienne version, sans désinstaller.
