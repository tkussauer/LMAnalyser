# XML Template Tree Viewer

Liest eine Vielzahl von XML-Dateien (Endung `.cml`) ein, löst ausgehend von einer Referenzdatei (der Vorlage)
die Referenzen zwischen den Dateien auf und stellt den entstehenden Baum als HTML-Seite dar.
Pro Knoten werden das Root-Element, dessen **ID** und **Description** sowie die Datei angezeigt.

## Bauen

Benötigt Java 17+ und Maven. Es gibt keine Laufzeitabhängigkeiten.

```bash
mvn package
```

## Aufruf

```bash
# Startdatei angeben – eingelesen wird deren Verzeichnis (rekursiv)
java -jar target/xml-tree-viewer-1.0.0.jar --start samples/vorlagen/anamnese.cml

# Vorlage und referenzierte Dateien liegen in verschiedenen Verzeichnissen
java -jar target/xml-tree-viewer-1.0.0.jar --start vorlagen/angebot.cml --dir bausteine --dir texte

# Start über ID oder Description statt Pfad, eigene Zieldatei
java -jar target/xml-tree-viewer-1.0.0.jar --dir samples --start 200000 --out C:\temp
```

Alle Vorlagen eines Verzeichnisses auf einmal:

```bash
java -jar target/xml-tree-viewer-1.0.0.jar --start C:\vorlagen --dir C:\bausteine --out C:\ergebnis
```

Zeigt `--start` auf ein **Verzeichnis**, ist jede Datei darin (rekursiv, Endung laut `--ext`) eine
Vorlage. Für jede entsteht im `--out`-Verzeichnis eine eigene HTML-Datei (`ANGEBOT.cml` →
`ANGEBOT.html`), dazu die Übersicht `index.html` mit Links, Anzahl Knoten, Bausteinen und nicht
gefundenen Verweisen je Vorlage. Die Bausteine werden dabei nur einmal eingelesen.

| Option | Bedeutung |
|---|---|
| `--start <wert>` | Referenzdatei (Pfad), ID/Description der Startvorlage oder ein Verzeichnis mit Vorlagen (Pflicht) |
| `--dir <verz>` | Verzeichnis, in dem die referenzierten Dateien liegen (rekursiv); mehrfach angebbar. Die Startdatei darf auch außerhalb liegen. Standard: Verzeichnis der Startdatei |
| `--out <verz>` | Zielverzeichnis; die HTML-Datei heißt wie die Vorlage (`ANGEBOT.cml` → `ANGEBOT.html`). Standard: aktuelles Verzeichnis. Ein Wert mit Endung `.html` wird als Dateiname übernommen |
| `--id-names a,b` | Attribut-/Elementnamen der ID am Root-Element, Standard `id,textblockID,documentID` |
| `--desc-names a,b` | Attribut-/Elementnamen der Description, Standard `description` |
| `--ref-names a,b` | Attribute/Elemente mit Verweisen, Standard `textblockID`; `*` = alle Werte prüfen |
| `--ignore-case` | Groß-/Kleinschreibung beim Referenzvergleich ignorieren |
| `--ext a,b` | Dateiendungen der einzulesenden Dateien, Standard `cml` (z. B. `--ext cml,xml`) |

Namen werden ohne Beachtung der Groß-/Kleinschreibung und ohne Namespace-Präfix verglichen
(`ID`, `Id`, `t:id` passen alle auf `id`).

## In IntelliJ IDEA starten

1. *File → Open…* und den Projektordner (mit der `pom.xml`) öffnen – IntelliJ erkennt das Maven-Projekt.
2. Oben rechts die Startkonfiguration **XML Tree Viewer (Beispiel)** wählen (liegt in `.run/`)
   und auf ▶ klicken. Ergebnis: `target/anamnese.html`.
3. Für eigene Dateien: *Run → Edit Configurations…* → Konfiguration kopieren und unter
   *Program arguments* die eigenen Pfade eintragen, z. B.
   `--start C:\vorlagen\angebot.cml --dir C:\referenzen --out C:\temp` (ergibt `C:\temp\angebot.html`).

Alternativ `src/main/java/de/xmltree/Main.java` öffnen, auf den grünen Pfeil neben `main`
klicken und anschließend die Argumente wie in Schritt 3 ergänzen.

## So werden Referenzen aufgelöst

Bausteine verweisen über das Attribut `textblockID` auf andere Bausteine, auch innerhalb von
Gruppen:

```xml
<textblock textblockID="200829"/>
<group description="Formular Diabetes">
  <groupentry name="HL_KO_LE_TXK_GESUNDHEIT_DIABETES" description="Fragebogen Gesundheit Kopf Schwindel">
    <textblock textblockID="199966"/>
  </groupentry>
</group>
```

1. Alle `*.cml`-Dateien (bzw. die per `--ext` angegebenen Endungen) werden eingelesen. Am
   **Root-Element** – `<document>` (Vorlage) oder `<textblock>` (Baustein) – wird die ID
   (`id`, `textblockID` oder `documentID`) und die `description` ermittelt, als Attribut oder als
   direktes Kindelement.
2. Daraus entsteht ein Index *ID → Datei* und *Description → Datei*.
3. Ab der Startdatei wird jeder `textblockID`-Wert im Index gesucht (ID vor Description). Ein
   Treffer wird zum Kindknoten und rekursiv weiter aufgelöst. Werte ohne passende Datei
   erscheinen als **nicht gefunden**.
4. Steht ein Verweis in einer Gruppe, Bedingung oder Schleife, zeigt der Knoten den Weg dorthin
   an, z. B. *über **WENN** (angebotstyp = "Triple" **UND** sbuVor202001 = "0") › group
   „Tarifauswahl …“ › Tech-Name „HL_KO_LE_RBS_…“ › textblock/@textblockID*. Bausteine, die nur unter
   einer Bedingung eingebunden werden, tragen das Kennzeichen **bedingt**.

Mit `--ref-names` lassen sich andere Verweis-Attribute angeben; `--ref-names "*"` vergleicht
jeden Attributwert und Elementtext mit allen IDs/Descriptions (für unbekannte Formate).

## Regel-Logik anzeigen

Enthält ein Baustein Regeln, erscheint unter dem Knoten ein aufklappbarer Eintrag
**Logik · 3 Zuweisungen · 4 Bedingungen · 1 Verweis**. Die Logik ist in **Blöcke** gegliedert,
die sich einzeln auf- und zuklappen lassen; verschachtelte Blöcke sind eingerückt und je Ebene
farbig markiert („Blöcke aufklappen/zuklappen“ wirkt auf alle Blöcke des Bausteins).

| Block | Kopf |
|---|---|
| `<conditions>` | **WENN** *vollständige Bedingung* **DANN** – lange Bedingungen eine Zeile je `UND`/`ODER` |
| `<conditions>` mit `<!-- ELSE CONDITION -->` | **SONST · WENN NICHT (…)** – `negation="true"` wird als `NICHT ( … )` gezeigt |
| `<extendedlogic>` | **ERWEITERTE LOGIK** *Name* |
| `<iteration>` | **FÜR JEDES ELEMENT AUS** *Liste* |
| `<group>` / `<groupentry>` | **GRUPPE** / **TECH-NAME** |

Innerhalb der Blöcke: Zuweisungen als Tabelle (`VAR = Wert`), eingebundene Bausteine als
**BAUSTEIN** *ID – Description*, DCF-Content (Tabellen, Absätze) als **INHALT** mit `${Variablen}`;
leere Formatierungselemente entfallen. Operatoren: `=`, `≠`, `UND`, `ODER`, `NICHT`, leere Werte als `leer`.

Die Suche findet auch Variablen (z. B. `VAR_CC_NAME`): Die betroffenen Bausteine werden
angezeigt, ihre Logik aufgeklappt und die passenden Zeilen markiert.

## Bedienung des Baums

- Pfeil vor dem Knoten (oder Klick auf die Zeile) klappt auf/zu; **Alt+Klick** klappt den ganzen Teilbaum
- **bis Ebene 1/2/3** öffnet den Baum genau bis zu dieser Tiefe; „Alle auf-/zuklappen“ wie gehabt
- die Zahl hinter einem Knoten nennt die Unterknoten: direkt / insgesamt
- Meta-Angaben werden nicht angezeigt; nur abgelaufene oder noch nicht gültige Bausteine
  (`validTo`/`validFrom` aus `<meta>`) tragen einen Hinweis

## Migration nach Quadient Inspire

Jeder Baustein, der ab der Startvorlage erreichbar ist – auch wenn er nur unter einer Bedingung
eingebunden wird –, trägt das grüne Kennzeichen **Migration**. Die Kopfzeile nennt die Anzahl
dieser Bausteine (jede Datei einmal gezählt). Verweist eine ID auf mehrere Dateien, steht dort
**Migration prüfen**; nicht gefundene Verweise werden nicht markiert.

**Tech-Name:** Wird ein Baustein über einen `<groupentry>` eingebunden, steht dessen `name` (z. B.
`HL_KO_LE_RBS_INFO_PRODUEBERSICHT`) als **Tech-Name** direkt hinter der ID. Ist ein Baustein ohne
`groupentry` eingebunden (nur `<textblock textblockID="200802"/>`), wird stattdessen das Attribut
`OldFragmentNumbers` am Root-Element des eingebundenen Bausteins als Tech-Name angezeigt – im
Tree-Viewer, im Condition-Script und in der Blöcke-Liste. Die Suche findet Bausteine auch über den Tech-Namen.

Besonderheiten im Baum:

- **Zyklus** – die Datei liegt bereits auf dem Pfad zur Wurzel und wird nicht erneut aufgelöst.
- **mehrdeutig** – der Wert passt auf mehrere Dateien; alle werden angezeigt.
- Dateien, die an mehreren Stellen referenziert werden, erscheinen an jeder dieser Stellen.
- Dateien mit ungültigem XML, Dateien ohne ID/Description und doppelte IDs stehen unter *Hinweise*.

Die HTML-Seite ist eigenständig (keine externen Ressourcen), mit Suchfeld sowie Auf-/Zuklappen.
DTDs und externe Entities werden beim Parsen nicht aufgelöst.

## Zweite Anwendung: Variablen-Export (CSV)

`de.xmltree.VariableExport` durchläuft **alle Vorlagen** eines Verzeichnisses, ermittelt je
Vorlage wie der Tree-Viewer alle erreichbaren Bausteine (jeden nur einmal) und schreibt deren
Variablen in eine CSV-Datei (Trennzeichen `;`, UTF-8 mit BOM – öffnet direkt in Excel).

```bash
java -cp target/xml-tree-viewer-1.0.0.jar de.xmltree.VariableExport \
     --vorlagen C:\vorlagen --dir C:\bausteine --out C:\temp\variablen.csv
```

In IntelliJ: Startkonfiguration **Variablen-Export (Beispiel)**. Optionen wie beim Tree-Viewer
(`--dir` mehrfach, `--ext`, `--id-names`, `--ref-names`, …); `--vorlagen` ist Pflicht.

| Spalte | Inhalt |
|---|---|
| Vorlage | ID der Vorlage |
| Baustein | ID des Bausteins (auch die Vorlage selbst, falls sie Variablen enthält) |
| Variable | Variablenname |
| uname, iterkey, datatype, automatic | Attribute des `<variable>`-Elements (bei Zuordnungen: uname) |
| Fundart | wie die Variable erkannt wurde (siehe unten) |
| Fundstelle | Element/Attribut, z. B. `<variable>`, `cmd/@orig`, `iteration/@name` |
| Vorlage/Baustein Description, Datei | zur Orientierung |

Erkannte Muster (**Fundart**):

| Fundart | Beispiel |
|---|---|
| variable-Element | `<variable name="…" uname="…" iterkey="…" datatype="string" automatic="true"/>` |
| Zuordnung name,uname | `dokument.fachdaten.berufBezug,Data.BusinessData.berufBezug` (auch mit `"`) |
| Pfad | `system_BFSLeben.dokumentDaten.Doku.Dynamik`, auch in `orig="…"`, `iteration name`, Kommentaren |
| VAR-Name | `VAR_LE_FONDSNAME_LANG`, `&VAR_CC_NAME`, Listen `VAR_A, VAR_B` |
| Namensliste | `varLeBerater, varLeBeratungsdatum`, `Anzahl_Fonds` |

Nicht ausgewertet werden `<conditionValue>` und `<const>` (Literale, z. B. Lookup-Tabellen),
`<meta>`, die Attribute des Root-Elements, `description`/`name` von Gruppen und Einträgen sowie
normaler Text. Einzelne Wörter ohne Punkt, Unterstrich oder Binnengroßbuchstaben (z. B. `DOPDATE`,
`TAB`) werden allein nicht erkannt, als Teil einer Zuordnung (`DOPDATE,Data.…`) aber schon.

## Vierte Anwendung: Bedingungen als Skript

`de.xmltree.ConditionScript` liest – mit denselben Optionen wie der Tree-Viewer – ab einer Vorlage
(oder für alle Vorlagen eines Verzeichnisses) alle `<conditions>` der erreichbaren Bausteine aus
und schreibt sie je Vorlage als `<Vorlage>_Script.js` ins `--out`-Verzeichnis.

```bash
java -cp target/xml-tree-viewer-1.0.0.jar de.xmltree.ConditionScript \
     --start C:\vorlagen --dir C:\bausteine --out C:\ergebnis
```

**Variablen-Regeln** – Bedingungen, deren `<then>` Variablen per `<set>` setzt, je Variable:

```js
// Variable VAR_LE_INT_STERNCHEN – Sternchenandruck
if (Data.BusinessData.VT.gewinnverwendungKey_BUZ == "BEIVERR") {
    return "*";
} else {
    return "";
}
```

**Anzeige-Regeln** (gesonderter Abschnitt) – Bedingungen mit Inhalt (DCF-Content wie Tabellen und
Absätze, eingebundene Bausteine):

```js
// Anzeige-Regel
if (Data.BusinessData.sofortBeginnend != "1" && Data.BusinessData.VT.gewinnverwendungKey_BUZ == "BEIVERR") {
    display(`( ${Data.BusinessData.Doku.textAnfaenglZw} Tarifbeitrag) (${Data.BusinessData.Doku.tarifbeitragGesamt} EUR)`); // <table>
}
```

Regeln der Übersetzung:

- `<equalTo/>`, `<notEqualTo/>`, `<and/>`, `<or/>`, `<parenthesis>` → `==`, `!=`, `&&`, `||`, `( … )`;
  `negation="true"` → `!( … )`; `<function name="LOOKUP">` → `LOOKUP(…)`; `<cmd>` → Verkettung mit `+`
- Aufeinanderfolgende `<conditions>` bilden eine `if … else if`-Kette; ein Block mit dem Kommentar
  `ELSE CONDITION` (oder ein `<else>`) wird zum `else`
- Verschachtelte Bedingungen erscheinen als umschließendes `if`, Schleifen als Kommentar
  `// für jedes Element aus …`
- Eingebundene Bausteine erscheinen als `include("ID"); // Description, Tech-Name NAME`
- Jeder Baustein wird je Vorlage nur einmal ausgegeben, gruppiert unter `// --- Baustein ID – Description`

Zum Schluss entsteht zusätzlich die Gesamtdatei **`Variablen_Gesamt_Script.txt`**: alle
Variablen-Regeln aller verarbeiteten Vorlagen, **ohne Anzeige-Regeln** und **ohne Dubletten**,
sortiert nach Variable. Eine Dublette ist dieselbe Variable mit derselben Bedingungslogik (gleicher
Code); die Beschreibung zählt nicht mit. Unterscheidet sich die Bedingung, bleiben beide Regeln
erhalten. Jede Regel nennt die Bausteine und Vorlagen, in denen sie vorkommt:

```js
// Variable VAR_LE_INT_STERNCHEN – Sternchenandruck
// Bausteine: 300001 – Beitragsdarstellung
// Vorlagen (2): HL_KO_LE_SBU, HL_KO_LE_SEU
if (Data.BusinessData.VT.gewinnverwendungKey_BUZ == "BEIVERR") { … }
```

In IntelliJ: Startkonfiguration **Condition-Script (Beispiel)**.

## Fünfte Anwendung: Blöcke (Tech-Namen) als Liste

`de.xmltree.GroupEntryList` listet – mit denselben Optionen wie der Tree-Viewer – alle Blöcke
(`<groupentry>` sowie Bausteine, die ohne groupentry eingebunden sind; deren Tech-Name kommt aus
`OldFragmentNumbers`, markiert mit `*`) der ab einer Vorlage erreichbaren Bausteine in einer HTML-Seite
`<Vorlage>_Bloecke.html`.

```bash
java -cp target/xml-tree-viewer-1.0.0.jar de.xmltree.GroupEntryList \
     --start C:\vorlagen --dir C:\bausteine --out C:\ergebnis
```

Die Seite zeigt je Block Gruppe, Tech-Name, Description, eingebundene Baustein-ID(s),
vorausgewählt/optional und den Baustein, in dem er steht. Mit Filterfeld und Häkchen wählt man
Blöcke aus; **„Als Liste ausgeben“** erzeugt daraus eine kommaseparierte Liste (Tech-Namen
oder Baustein-IDs, Trennzeichen einstellbar, jeder Wert nur einmal) mit Kopieren-Button.

In IntelliJ: Startkonfiguration **Bloecke (Beispiel)**.

## Sechste Anwendung: Varianten-Analyse (Testdaten-Kombinationen)

`de.xmltree.VariantAnalyse` ermittelt – mit denselben Optionen wie Tree-Viewer und Condition-Script –
je Vorlage alle **Anzeige-Varianten** (Bedingungen mit DCF-Content oder eingebundenen Bausteinen) und
die **Variablenkombinationen**, die gesetzt sein müssen, damit die jeweilige Variante ausgegeben wird.

```bash
java -cp target/xml-tree-viewer-1.0.0.jar de.xmltree.VariantAnalyse \
     --start C:\vorlagen --dir C:\bausteine --out C:\ergebnis
```

Ergebnis (CSV mit `;`, UTF-8 mit BOM):

- **`<Vorlage>_Varianten.csv`** – eine Zeile je Kombination, eine Spalte je Variable (Testdaten-Matrix):

  | Variante | Kombination | Baustein | Anzeige | Bedingung | Schleife | …sofortBeginnend | …gewinnverwendungKey_BUZ | VAR_LE_INT_STERNCHEN [berechnet] |
  |---|---|---|---|---|---|---|---|---|
  | V1 | K1 | 300001 – … | (${…textAnfaenglZw} Tarifbeitrag) … | … | | ≠ 1 | BEIVERR | |
  | V2 | K1 | 300001 – … | * Sternchentext | … | | ≠ 1 | BEIVERR | nicht leer |

  Zellen: `BEIVERR` (muss gleich sein), `≠ 1`, `leer`, `nicht leer`, `≠ Triple und ≠ Duo`; leer = spielt
  keine Rolle.

  **Berechnete Variablen werden auf die Eingabedaten zurückgeführt:** Prüft eine Bedingung eine
  Variable, die selbst per `<set>` gesetzt wird (z. B. `VAR_LE_INT_STERNCHEN ≠ leer`), wird sie durch
  die Bedingungen ihrer Zuweisungen ersetzt (hier `gewinnverwendungKey_BUZ = BEIVERR`) – rekursiv, auch
  über mehrere Stufen. `= Wert` heißt „eine Zuweisung mit diesem Wert greift“, `leer` zusätzlich
  „keine Zuweisung mit nicht leerem Wert greift“. Die Spalte **aufgelöst** nennt die ersetzten
  Variablen. Wird eine Variable aus einem Ausdruck berechnet (`LOOKUP(…)`, andere Variable) oder mit
  `<`/`>` verglichen, bleibt sie stehen, als `(nicht auflösbar)` vermerkt und mit `[berechnet]` im
  Spaltenkopf. `--ohne-aufloesung` schaltet die Rückführung ab.
- **`Varianten_Gesamt.csv`** – alle Vorlagen im Langformat (eine Zeile je Kombination und Variable), z. B. für Pivot-Tabellen.

So wird gerechnet:

- Jede Bedingung gilt so, wie sie im XML steht, verknüpft mit allen umschließenden Bedingungen
  (UND). Der Block `<!-- ELSE CONDITION -->` bringt seine verneinte Bedingung selbst mit; ein
  `<else>` gilt als Verneinung seines Blocks.
- `ODER` ergibt je Alternative eine Kombination (K1, K2, …); `NICHT` wird aufgelöst
  (`NICHT (a = 1 ODER b = 2)` → `a ≠ 1` und `b ≠ 2`).
- Widersprüchliche Kombinationen (`a = 1` und `a = 2`) entfallen – ist keine übrig, steht die
  Variante als „nie erfüllbar“ in der Datei; Kombinationen, die eine kürzere enthalten, entfallen.
- Eingebundene Bausteine erscheinen als `Baustein ID – Description · Tech-Name …`.

In IntelliJ: Startkonfiguration **Varianten-Analyse (Beispiel)**.

## Beispiel

Unter `samples/` liegt eine Vorlage im echten Format mit Gruppe, Zyklus und fehlendem Baustein:

```bash
java -jar target/xml-tree-viewer-1.0.0.jar --start samples/vorlagen/anamnese.cml --dir samples/bausteine
```
