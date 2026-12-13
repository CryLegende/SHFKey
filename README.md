<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHFKey

*Exécute des commandes quand le joueur appuie sur F, selon le monde, la région et la permission.*

<img src="https://img.shields.io/badge/Paper-26.3-f2a900?style=for-the-badge" alt="Paper 26.3"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale%20%C2%B7%20Lobby-3aa655?style=for-the-badge" alt="SkyHand Opale · Lobby">

</div>

---

## Présentation

Exécute des commandes quand le joueur appuie sur F, selon le monde, la région et la permission.

Utilisé sur : **Opale · Lobby**.

Chaque joueur choisit ce que fait la touche (mode) :

- **menu** : les commandes `menu-commands` de l'action, sur Opale le menu d'actions rapides (`shdialogs open actions-rapides`) ;
- **teleportation** : les commandes `commands` de l'action, la téléportation entre l'île et le spawn ;
- **rien** : SHFKey ne fait rien, la touche échange les objets des deux mains comme sans le serveur (joueur désactivé).

Le choix est gardé dans les données du joueur (sur ce serveur), « rien » dans la liste des joueurs désactivés. Un joueur qui n'a rien choisi a le menu s'il est arrivé sur le serveur à partir de `menu.nouveaux-depuis`, la téléportation sinon. Un client trop ancien pour les dialogues (avant 1.21.6, d'après ViaVersion) garde la téléportation.

La première fois que la touche lance une action pour un joueur, il reçoit une seule fois le message `astuce` de `messages.yml` (ce que fait la touche, et où la couper). Le fait qu'il l'a vu est gardé dans ses données de joueur ; `astuce: ""` ne l'envoie jamais.

## Dépendances

- Optionnelles : `WorldGuard`, `PlaceholderAPI`, `ViaVersion` (version du client)

## Commandes

Sans argument, `/shfkey` affiche les sous-commandes que l'expéditeur a le droit d'utiliser. Elle marche depuis la console.

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/shfkey toggle <joueur>` | — | Active ou désactive SHFKey pour un joueur. | `shfkey.admin.toggle` |
| `/shfkey mode <joueur> [menu\|teleportation\|rien\|suivant]` | — | Montre ou change le mode d'un joueur connecté à ce serveur (`suivant` : menu, puis teleportation, puis rien). Sert au menu /settings. | `shfkey.admin.mode` |
| `/shfkey list` | — | Joueurs pour qui SHFKey est désactivé : `data.yml` (au plus `list-max` lignes). | `shfkey.admin.list` |
| `/shfkey reload` | — | Relit `config.yml` (actions) et `messages.yml`. Si un fichier est invalide, l'ancienne configuration reste active ; `data.yml` et la liste des joueurs désactivés ne sont pas touchés. | `shfkey.admin.reload` |

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shfkey.admin` | Toutes les commandes d'administration. | `op` |
| `shfkey.admin.toggle` | `/shfkey toggle <joueur>`. | `op` |
| `shfkey.admin.mode` | `/shfkey mode <joueur> [menu\|teleportation\|rien\|suivant]`. | `op` |
| `shfkey.admin.list` | `/shfkey list`. | `op` |
| `shfkey.admin.reload` | `/shfkey reload`. | `op` |
## Placeholders

| Placeholder | Valeur |
|---|---|
| `%shfkey_is_enabled%` | `true`, ou `false` en mode rien |
| `%shfkey_mode%` | `menu`, `teleportation` ou `rien` |

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHFKey/
├── <a href="src/main/resources/config.yml">config.yml</a>
└── <a href="src/main/resources/messages.yml">messages.yml</a>
</pre>

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le jar est généré dans `target/`.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
