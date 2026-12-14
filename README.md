# Markdown Preview Window

[![Version](https://img.shields.io/jetbrains/plugin/v/37344.svg)](https://plugins.jetbrains.com/plugin/37344-markdown-preview-window)
[![Téléchargements](https://img.shields.io/jetbrains/plugin/d/37344.svg)](https://plugins.jetbrains.com/plugin/37344-markdown-preview-window)
[![Note](https://img.shields.io/jetbrains/plugin/r/rating/37344.svg)](https://plugins.jetbrains.com/plugin/37344-markdown-preview-window/reviews)
[![Licence](https://img.shields.io/github/license/mansuydejean/jetbrains-mdpreview.svg)](LICENSE)

Plugin pour les IDE JetBrains (IntelliJ, PhpStorm, WebStorm…, 2024.2+) qui affiche les fichiers
Markdown dans un **tool window dédié**, en **aperçu uniquement**, avec un **sommaire** cliquable.

**Installation** : dans l'IDE, *Settings → Plugins → Marketplace* → rechercher « Markdown Preview Window »,
ou depuis la [page du plugin](https://plugins.jetbrains.com/plugin/37344-markdown-preview-window).

Identifiant Marketplace : `net.mansuydejean.mdpreview` (définitif, ne plus le changer).
Procédure de version et aide-mémoire : [MAINTENANCE.md](MAINTENANCE.md).

## Fonctionnalités

- Tool window « MD Preview » (côté droit par défaut)
- Plusieurs fichiers : un onglet par fichier ouvert explicitement (épinglé) + un onglet « aperçu » qui suit l'éditeur
- Barre d'outils :
  - **Sommaire** : affiche/masque l'arbre des titres à gauche de l'aperçu (clic → défilement vers la section)
  - **Suivre l'éditeur** : affiche automatiquement le `.md` actif dans l'éditeur (onglet d'aperçu)
  - **Garder l'onglet** : épingle l'onglet d'aperçu
  - **Ouvrir un fichier Markdown…** : ouvre un fichier dans un nouvel onglet
  - **Ouvrir dans l'éditeur**, **Afficher dans la vue Projet** (cible), **Rafraîchir**
- **Recherche** (loupe ou raccourci Rechercher de l'IDE, Ctrl+F / ⌘F) : barre comme celle de l'éditeur,
  avec compteur d'occurrences (« 3/12 »), précédent / suivant (Entrée, Maj+Entrée, F3 / ⌘G),
  Respecter la casse, Mots entiers, Expression régulière, filtre (partout, titres, code, hors code, tableaux, liens),
  historique ; préremplie avec le texte sélectionné, Échap pour fermer
- Croix sur l'onglet : ferme l'onglet (le dernier est seulement vidé)
- Mise à jour en direct pendant la frappe (y compris modifications non sauvegardées)
- GFM : tableaux, ~~barré~~, listes de tâches, liens automatiques ; front matter YAML masqué
- Liens : `http(s)` → navigateur ; `autre.md#section` → ouvert dans l'aperçu ; autre fichier → éditeur
- Images relatives, couleurs et polices alignées sur le thème/schéma de l'IDE (clair/sombre)
- Clic droit sur un `.md` (vue projet, onglet, éditeur) → « Ouvrir dans MD Preview »
- Interface en anglais et en français
- Rendu Chromium (JCEF) ; repli Swing basique si JCEF indisponible

## Construire

Prérequis : un JDK 17+ pour lancer Gradle. Le JDK 21 de compilation est téléchargé automatiquement
(toolchain + foojay) s'il n'est pas installé.

```bash
./gradlew buildPlugin      # → build/distributions/md-preview-window-1.0.0.zip
./gradlew runIde           # lance un IDE de test avec le plugin
./gradlew verifyPlugin     # compatibilité binaire (IntelliJ 2024.2.4, IntelliJ IDEA et PhpStorm récents)
```

Installation manuelle : *Settings → Plugins → ⚙ → Install Plugin from Disk…* → choisir le zip.

## Traductions (i18n)

Les textes de l'interface sont dans `src/main/resources/messages/` :

- `MdPreviewBundle.properties` : anglais (langue par défaut)
- `MdPreviewBundle_fr.properties` : français

Langue choisie (`MdPreviewBundle.kt`) : celle du pack de langue de l'IDE s'il y en a un, sinon celle du système.
JetBrains ne publie pas de pack de langue français : sans ce repli, l'interface serait toujours en anglais.

Pour ajouter une langue : copier le fichier anglais en `MdPreviewBundle_<code>.properties` et traduire.
Dans un message **avec paramètres** (`{0}`), une apostrophe s'écrit `''`.

## Mettre à jour les outils de build

| Quoi | Où | Comment |
|---|---|---|
| Gradle | `gradle/wrapper/gradle-wrapper.properties` | `./gradlew wrapper --gradle-version X.Y.Z`, **deux fois** (la 2e installe le jar du nouveau wrapper) |
| IntelliJ Platform Gradle Plugin | `build.gradle.kts`, bloc `plugins` | changer la version ; la tâche `initializeIntellijPlatformPlugin` signale quand elle est dépassée |
| Kotlin | `build.gradle.kts`, bloc `plugins` | rester en **2.1.x** tant que `sinceBuild = 242` : Kotlin 2.2+ ne sait plus cibler l'API Kotlin 1.9 des IDE 2024.2 (`apiVersion` dans `kotlin { compilerOptions }`) |
| commonmark | `build.gradle.kts`, `commonmarkVersion` | changer la version (toutes les extensions suivent) |
| IDE cibles de `verifyPlugin` | `build.gradle.kts`, `pluginVerification` | ajouter les nouvelles versions d'IDE |

Versions disponibles : [Gradle](https://gradle.org/releases/),
[IntelliJ Platform Gradle Plugin](https://plugins.gradle.org/plugin/org.jetbrains.intellij.platform),
[commonmark-java](https://github.com/commonmark/commonmark-java/releases).

## Publier sur le JetBrains Marketplace

### Première fois (manuelle)

1. Se connecter sur <https://plugins.jetbrains.com> avec un compte JetBrains, accepter le contrat développeur.
2. `./gradlew buildPlugin verifyPlugin`
3. *Upload plugin* → envoyer `build/distributions/md-preview-window-1.0.0.zip`, choisir licence et catégorie.
4. Attendre la modération de JetBrains (en général 1 à 3 jours ouvrés).

### Versions suivantes

1. Incrémenter `version` dans `build.gradle.kts` et ajouter une section dans `<change-notes>` de `plugin.xml`.
2. Créer un jeton : profil Marketplace → *My Tokens*.
3. Publier :

   ```bash
   export PUBLISH_TOKEN=...           # ne jamais le commiter
   ./gradlew publishPlugin
   ```

Signature (recommandée, facultative) : générer une clé et un certificat
(voir <https://plugins.jetbrains.com/docs/intellij/plugin-signing.html>), puis définir
`CERTIFICATE_CHAIN`, `PRIVATE_KEY` et `PRIVATE_KEY_PASSWORD` avant `./gradlew signPlugin publishPlugin`.

## Structure

| Fichier | Rôle |
|---|---|
| `MdPreviewToolWindowFactory.kt` | Factory du tool window ; `MdPreviewService` (onglets, suivi de l'éditeur) ; action de menu contextuel |
| `MdPreviewPanel.kt` | Panneau d'un onglet : barre d'outils, splitter sommaire/aperçu, écoute document/VFS/thème |
| `PreviewFindBar.kt`, `PreviewFind.kt` | Barre de recherche (composants publics de la plateforme) ; options et résultat de recherche |
| `MdPreviewBundle.kt` | Textes traduits (`messages/MdPreviewBundle*.properties`) |
| `MarkdownRenderer.kt` | Markdown → HTML (commonmark-java) + extraction du sommaire avec ancres uniques |
| `JcefPreviewView.kt` | Aperçu Chromium ; mises à jour via JS (préserve le défilement) ; liens et recherche via `JBCefJSQuery` |
| `SwingPreviewView.kt` | Repli `JEditorPane` |
| `PreviewTheme.kt`, `preview.css` | Style |
| `META-INF/pluginIcon*.svg` | Icône du plugin (Marketplace, liste des plugins de l'IDE) |

## Licence

[MIT](LICENSE) © 2026 Mansuy Dejean.

Le plugin embarque [commonmark-java](https://github.com/commonmark/commonmark-java) (licence BSD 2-Clause,
fichier de licence inclus dans ses jars).
