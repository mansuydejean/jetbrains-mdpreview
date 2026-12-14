# Maintenance de Markdown Preview Window

Aide-mémoire : publier une nouvelle version, commandes utiles, pièges déjà rencontrés.

## Références

| Quoi | Où |
|---|---|
| Code source | <https://github.com/mansuydejean/jetbrains-mdpreview> |
| Page publique du plugin | <https://plugins.jetbrains.com/plugin/37344-markdown-preview-window> |
| Administration (versions, revue, statistiques) | <https://plugins.jetbrains.com/plugin/37344-markdown-preview-window/edit> |
| Jetons de publication | Profil Marketplace → *My Tokens* |
| Identifiant du plugin | `net.mansuydejean.mdpreview` — **définitif, ne jamais le changer** |
| Identifiant numérique Marketplace | `37344` (utilisé par les badges du README) |
| Fournisseur | Mansuy Dejean `<mansuy.dejean@gmail.com>` |
| Licence | MIT |
| Compatibilité | IDE JetBrains 2024.2+ (`sinceBuild = 242`, sans borne haute) |
| Documentation JetBrains | <https://plugins.jetbrains.com/docs/intellij/> |

## Publier une nouvelle version

### 1. Choisir le numéro

- **1.0.x** (correctif) : bug corrigé, aucun changement visible
- **1.x.0** (évolution) : nouvelle fonctionnalité
- **x.0.0** (rupture) : changement important, par exemple monter `sinceBuild` et abandonner des versions d'IDE

Chaque envoi doit avoir un numéro nouveau : pour corriger une version en revue, envoyer la suivante
(c'est ce qui a été fait avec 1.0.0 → 1.0.1).

### 2. Modifier le projet

1. `build.gradle.kts` : `version = "X.Y.Z"`
2. `src/main/resources/META-INF/plugin.xml` : ajouter une section **en anglais** en haut de `<change-notes>`

   ```html
   <h3>X.Y.Z</h3>
   <ul>
     <li>Added: …</li>
     <li>Fixed: …</li>
   </ul>
   ```

3. Si des textes de l'interface ont changé : mettre à jour **les deux** fichiers
   `messages/MdPreviewBundle.properties` (anglais) et `messages/MdPreviewBundle_fr.properties`.

### 3. Tester

```bash
./gradlew verifyPlugin   # compatibilité : IntelliJ 2024.2.4, IntelliJ IDEA et PhpStorm 2026.3.1
./gradlew runIde         # test manuel dans IntelliJ 2024.2.4 (plus ancienne version supportée)
./gradlew runPhpStorm    # test manuel dans PhpStorm 2026.3.1 (version récente)
```

**Les tests manuels sont indispensables.** `verifyPlugin` a déclaré la 1.0.0 compatible alors qu'elle plantait
dans les IDE 2026.3 (voir « Pièges » plus bas).

Points à vérifier à chaque fois :
- l'aperçu s'affiche en rendu complet (tableaux stylés, thème de l'IDE) et pas en Markdown brut
- le sommaire : un clic fait défiler jusqu'à la section
- les onglets : onglet d'aperçu qui suit l'éditeur, onglets épinglés, croix
- les boutons : cible (vue Projet), ouvrir dans l'éditeur, rafraîchir
- la recherche : loupe et Ctrl+F / ⌘F (focus dans l'aperçu), compteur, Entrée / Maj+Entrée / F3, options,
  filtre, Échap ; le surlignage suit la frappe dans l'éditeur
- l'interface est en français (et en anglais si la langue du système est l'anglais)

### 4. Commiter, taguer, pousser

```bash
git add -A
git commit -m "Version X.Y.Z : …"
git tag -a vX.Y.Z -m "Version X.Y.Z"
git push origin main --follow-tags
```

### 5. Envoyer sur le Marketplace

**Manuellement** : page d'administration → *Upload Update* → `build/distributions/md-preview-window-X.Y.Z.zip`.

**Ou avec Gradle** (le jeton n'est jamais écrit dans le projet) :

```bash
export PUBLISH_TOKEN=…        # jeton créé dans « My Tokens »
./gradlew publishPlugin
```

Astuce : ranger le jeton une fois pour toutes dans le trousseau macOS, puis le relire au moment de publier :

```bash
security add-generic-password -a "$USER" -s jetbrains-publish-token -w   # demande le jeton
export PUBLISH_TOKEN=$(security find-generic-password -s jetbrains-publish-token -w)
./gradlew publishPlugin
```

Chaque version passe par la revue de JetBrains (en général 1 à 3 jours ouvrés). Le résultat de la revue
et du Plugin Verifier de JetBrains est visible dans la page d'administration, onglet *Versions*.

### 6. Facultatif : release GitHub

Publie le zip et les notes de version sur la page GitHub du dépôt :

```bash
gh release create vX.Y.Z build/distributions/md-preview-window-X.Y.Z.zip \
  --title "X.Y.Z" --notes "Fixed: …"
```

### Facultatif : signer le plugin

Recommandé mais pas obligatoire (le Marketplace signe aussi les plugins de son côté).
Procédure : <https://plugins.jetbrains.com/docs/intellij/plugin-signing.html>, puis définir
`CERTIFICATE_CHAIN`, `PRIVATE_KEY` et `PRIVATE_KEY_PASSWORD` avant `./gradlew signPlugin publishPlugin`.
Ne jamais commiter la clé privée.

## Commandes utiles

| Commande | Effet |
|---|---|
| `./gradlew buildPlugin` | Construit le zip dans `build/distributions/` |
| `./gradlew runIde` | IntelliJ 2024.2.4 de test avec le plugin |
| `./gradlew runPhpStorm` | PhpStorm 2026.3.1 de test avec le plugin |
| `./gradlew verifyPlugin` | Plugin Verifier de JetBrains sur les IDE listés dans `pluginVerification` |
| `./gradlew verifyPluginStructure verifyPluginProjectConfiguration` | Contrôles rapides de `plugin.xml` et de la configuration Gradle/Kotlin |
| `./gradlew publishPlugin` | Envoi sur le Marketplace (`PUBLISH_TOKEN`) |
| `./gradlew wrapper --gradle-version X.Y.Z` | Mise à jour de Gradle — **à lancer deux fois** |

Les IDE de test ont leur propre configuration (thème, projets récents…) dans `.intellijPlatform/sandbox/`.
Supprimer ce dossier repart d'un IDE de test vierge. Les IDE téléchargés sont en cache dans `~/.gradle/caches/`
(plusieurs Go : on peut supprimer les anciennes versions qui ne servent plus).

## Pièges rencontrés (à ne pas refaire)

**Plugin Verifier ≠ test réel.** Il vérifie que les classes utilisées existent dans l'IDE, pas qu'elles sont
visibles depuis le plugin. Dans les IDE 2026.3, JCEF (le navigateur Chromium de l'aperçu) est devenu un module
à part, `com.intellij.modules.jcef` : la 1.0.0 plantait (`NoClassDefFoundError: JBCefApp`). Corrigé en 1.0.1 par
une dépendance **optionnelle** dans `plugin.xml` (le module n'existe pas en 2024.2) et un repli sur l'aperçu Swing.
Si JetBrains sort d'autres morceaux de la plateforme en modules, le même symptôme réapparaîtra : vérifier dans
`product-info.json` de l'IDE quel module contient la classe, et déclarer une dépendance (optionnelle si le module
n'existe pas dans les anciennes versions).

**Kotlin reste en 2.1.x** tant que `sinceBuild = 242`. Les IDE fournissent eux-mêmes la bibliothèque Kotlin ;
celle de 2024.2 correspond à l'API Kotlin 1.9 (`apiVersion = KOTLIN_1_9` dans `build.gradle.kts`), et
Kotlin 2.2+ ne sait plus produire de code pour elle. Pour passer à un Kotlin récent, il faut monter `sinceBuild`
(et donc abandonner les IDE plus anciens) : `./gradlew verifyPluginProjectConfiguration` indique alors
l'`apiVersion` correspondante.

**Monter `sinceBuild`** abandonne les utilisateurs des IDE plus anciens : ils restent bloqués sur la dernière
version compatible. À faire seulement avec une raison (API nécessaire, Kotlin récent), et en version majeure.
Penser alors à mettre à jour `intellijIdeaCommunity(...)` (IDE de compilation) et la liste de `pluginVerification`.

**Traductions.** Dans un message **avec paramètres** (`{0}`), une apostrophe s'écrit `''` (format MessageFormat) ;
sans paramètre, `'` simple. JetBrains ne publie pas de pack de langue français : `MdPreviewBundle` prend la langue
du système quand l'IDE n'a pas de pack de langue. Le libellé du menu contextuel est traduit dans
`OpenInMdPreviewAction.update()`, pas dans `plugin.xml`.

**Aperçu JCEF.** Ne pas passer l'URL du fichier `.md` à `browser.loadHTML(html, url)` : si l'interception de
JCEF échoue, Chromium charge le vrai fichier et affiche le Markdown brut. Les liens et images relatifs passent
par le `<base href>` de la page.

**Tool window.** Le composant d'un onglet doit exister **avant** `contentManager.addContent()` (sinon erreur
`getComponent must not return null`). La croix du dernier onglet est interceptée (`contentRemoveQuery`) pour
vider l'aperçu au lieu de supprimer le panneau.

**Wrapper Gradle.** Ne jamais accepter un `gradle-wrapper.jar` d'origine inconnue : le générer avec
`./gradlew wrapper` et comparer sa somme SHA-256 avec celle publiée par Gradle
(`https://services.gradle.org/distributions/gradle-X.Y.Z-wrapper.jar.sha256`).

## Idées pour la suite

- Mémoriser les onglets ouverts entre deux redémarrages de l'IDE
- Coloration syntaxique des blocs de code
- Diagrammes Mermaid
- Recherche dans l'aperçu (Cmd+F)
- Défilement synchronisé avec l'éditeur
- Page de réglages (langue de l'interface, taille de police, position du sommaire)
- Mettre en surbrillance, dans le sommaire, la section visible à l'écran
