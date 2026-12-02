package de.xmltree;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Erzeugt eine eigenständige HTML-Seite (ohne externe Ressourcen) mit dem Vorlagenbaum. */
public class HtmlRenderer {

    private static final Pattern QUOTED = Pattern.compile("&quot;(.*?)&quot;");
    private static final DateTimeFormatter META_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final Pattern KEYWORD = Pattern.compile("\\b(UND|ODER|NICHT)\\b");

    private final Path baseDir;
    private final Function<String, List<XmlFile>> lookup;
    /** Dateien mit Regel-Logik und die Nummer ihres Templates in der Seite. */
    private final Map<XmlFile, Integer> logicIds = new LinkedHashMap<>();
    /** Stichtag für die Prüfung von validFrom/validTo. */
    private LocalDate today = LocalDate.now();

    /** @param baseDir Pfade werden relativ hierzu angezeigt; {@code null} für absolute Pfade. */
    public HtmlRenderer(Path baseDir) {
        this(baseDir, value -> List.of());
    }

    /**
     * @param lookup findet zu einer ID die Datei(en), um Verweise in der Logik mit ihrer
     *               Description anzuzeigen
     */
    public HtmlRenderer(Path baseDir, Function<String, List<XmlFile>> lookup) {
        this.baseDir = baseDir == null ? null : baseDir.toAbsolutePath().normalize();
        this.lookup = lookup;
    }

    /** Stichtag für die Gültigkeitsprüfung festlegen (Standard: heute). */
    public HtmlRenderer today(LocalDate date) {
        this.today = date;
        return this;
    }

    public String render(TreeNode root, int scannedFiles, List<String> warnings) {
        StringBuilder html = new StringBuilder(16_384);
        html.append("""
                <!doctype html>
                <html lang="de">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Vorlagenbaum</title>
                <style>
                :root {
                  --bg: #fafaf9; --fg: #1c1917; --muted: #78716c; --line: #d6d3d1;
                  --card: #ffffff; --accent: #2563eb; --hl: #fef08a;
                  --ok: #15803d; --cycle: #b45309; --amb: #7c3aed; --unres: #b91c1c;
                  --kw: #9333ea; --str: #b45309; --var: #0f766e; --soft: #f5f5f4;
                }
                @media (prefers-color-scheme: dark) {
                  :root {
                    --bg: #1c1917; --fg: #f5f5f4; --muted: #a8a29e; --line: #44403c;
                    --card: #292524; --accent: #60a5fa; --hl: #854d0e;
                    --ok: #4ade80; --cycle: #fbbf24; --amb: #c4b5fd; --unres: #f87171;
                    --kw: #d8b4fe; --str: #fcd34d; --var: #5eead4; --soft: #1c1917;
                  }
                }
                * { box-sizing: border-box; }
                body { margin: 0; padding: 24px 16px; background: var(--bg); color: var(--fg);
                       font: 14px/1.45 system-ui, -apple-system, "Segoe UI", sans-serif; }
                main { max-width: 1200px; margin: 0 auto; }
                h1 { font-size: 22px; margin: 0 0 4px; }
                .meta { color: var(--muted); margin-bottom: 16px; }
                .toolbar { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 16px; position: sticky;
                           top: 0; background: var(--bg); padding: 8px 0; z-index: 1; }
                .toolbar input { flex: 1 1 240px; padding: 6px 10px; border: 1px solid var(--line);
                                 border-radius: 6px; background: var(--card); color: var(--fg); font: inherit; }
                .toolbar button { padding: 6px 12px; border: 1px solid var(--line); border-radius: 6px;
                                  background: var(--card); color: var(--fg); font: inherit; cursor: pointer; }
                .toolbar button:hover { border-color: var(--accent); }
                ul.tree, ul.tree ul { list-style: none; margin: 0; padding-left: 22px; }
                ul.tree { padding-left: 0; }
                ul.tree ul { border-left: 1px dashed var(--line); margin-left: 10px; padding-left: 18px; }
                li { margin: 3px 0; }
                summary { cursor: pointer; list-style: none; }
                summary::-webkit-details-marker { display: none; }
                summary::before { content: "▸"; display: inline-block; width: 14px; color: var(--muted); }
                details[open] > summary::before { content: "▾"; }
                .leaf::before { content: "•"; display: inline-block; width: 26px; text-align: center; color: var(--muted); }
                /* Baum: großer, klar klickbarer Pfeil, der sich beim Aufklappen dreht */
                details.t > summary { display: flex; align-items: flex-start; gap: 0; border-radius: 6px; }
                details.t > summary::before, details.t[open] > summary::before {
                  content: "▶"; flex: 0 0 auto; display: inline-flex; align-items: center; justify-content: center;
                  width: 20px; height: 20px; margin: 3px 6px 0 0; font-size: 9px; color: var(--accent);
                  border: 1px solid var(--line); border-radius: 5px; background: var(--card); transition: transform .15s; }
                details.t[open] > summary::before { transform: rotate(90deg); }
                details.t > summary:hover::before { border-color: var(--accent); background: var(--soft); }
                details.t > summary:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
                .cnt { flex: 0 0 auto; margin: 5px 0 0 6px; font-size: 11px; color: var(--muted); border: 1px solid var(--line);
                       border-radius: 999px; padding: 0 7px; background: var(--card); }
                .levels { display: inline-flex; align-items: center; gap: 4px; color: var(--muted); font-size: 12px; }
                .levels button { padding: 4px 9px; }
                .node { display: inline-flex; flex-wrap: wrap; align-items: baseline; gap: 4px 10px;
                        padding: 3px 8px; border: 1px solid var(--line); border-radius: 6px; background: var(--card);
                        max-width: calc(100% - 32px); vertical-align: top; }
                .root-el { font-family: ui-monospace, Consolas, monospace; color: var(--accent); }
                .lbl { color: var(--muted); font-size: 12px; }
                .val { font-weight: 600; }
                .none { color: var(--muted); font-style: italic; font-weight: normal; }
                .file { color: var(--muted); font-family: ui-monospace, Consolas, monospace; font-size: 12px; }
                .via { color: var(--muted); font-size: 12px; }
                .badge { font-size: 11px; padding: 0 6px; border-radius: 999px; border: 1px solid currentColor; }
                .s-CYCLE .badge { color: var(--cycle); }
                .badge.cond { color: var(--kw); }
                .badge.mig { color: var(--ok); }
                .badge.mig-check { color: var(--amb); }
                .badge.expired { color: var(--unres); }
                .node .fmeta { flex-basis: 100%; color: var(--muted); font-size: 12px; cursor: help; }
                .node .fmeta + .via { flex-basis: 100%; }
                .s-AMBIGUOUS .badge { color: var(--amb); }
                .s-UNRESOLVED .badge { color: var(--unres); }
                .s-UNRESOLVED .node { border-style: dashed; }
                .hit > .node, .hit > summary > .node { background: var(--hl); }
                .hidden { display: none; }
                .legend { display: flex; flex-wrap: wrap; gap: 12px; color: var(--muted); font-size: 12px; margin-bottom: 12px; }
                .logic { margin: 2px 0 6px 18px; }
                li > .logic { margin-left: 32px; }
                .logic > summary { color: var(--accent); font-size: 12px; }
                .logic > summary::before { width: 12px; }
                .logic-body { margin: 4px 0 0 4px; padding: 8px 10px; border: 1px solid var(--line);
                              border-radius: 6px; background: var(--card); overflow-x: auto; }
                ul.lt { list-style: none; margin: 0; padding-left: 16px; border-left: 1px solid var(--line); }
                .logic-body > ul.lt { padding-left: 0; border-left: none; }
                ul.lt li { margin: 2px 0; }
                .code { font-family: ui-monospace, Consolas, monospace; font-size: 12px; }
                .kw { color: var(--kw); font-weight: 700; font-size: 11px; letter-spacing: .04em; margin-right: 4px; }
                .str { color: var(--str); }
                .vr { color: var(--var); }
                .lb-tools { display: flex; gap: 6px; margin-bottom: 6px; }
                .lb-tools button { font: inherit; font-size: 12px; padding: 2px 8px; border: 1px solid var(--line);
                                   border-radius: 5px; background: var(--card); color: var(--fg); cursor: pointer; }
                details.blk { --c: var(--accent); border: 1px solid var(--line); border-left: 4px solid var(--c);
                              border-radius: 6px; margin: 6px 0; background: var(--card); }
                details.blk.d1 { --c: var(--kw); } details.blk.d2 { --c: var(--var); } details.blk.d3 { --c: var(--str); }
                details.blk.b-ext { border-style: dashed; border-left-style: solid; }
                details.blk > summary.bh { display: flex; flex-wrap: wrap; align-items: baseline; gap: 4px 8px;
                                           padding: 5px 8px; background: var(--soft); border-radius: 0 5px 5px 0; }
                details.blk:not([open]) > summary.bh { border-radius: 0 5px 5px 0; }
                details.blk > .bb { padding: 4px 8px 6px 12px; }
                .cond { white-space: normal; }
                .cond.multi { display: inline-flex; flex-direction: column; gap: 1px; }
                .kw.then { margin-left: 2px; }
                .steps { margin-left: auto; font-size: 11px; color: var(--muted); }
                .content { font-size: 13px; }
                .tag { color: var(--muted); font-size: 11px; font-family: ui-monospace, Consolas, monospace; }
                .lbl-row { margin-top: 8px; font-weight: 600; }
                .lbl-row .sub { font-weight: normal; color: var(--muted); font-size: 12px; margin-left: 6px; }
                .txt { color: var(--muted); font-style: italic; }
                table.sets { border-collapse: collapse; margin: 2px 0; }
                table.sets td { padding: 1px 8px 1px 0; vertical-align: top;
                                font-family: ui-monospace, Consolas, monospace; font-size: 12px; }
                table.sets td.eq { color: var(--muted); }
                table.sets tr:hover td { background: var(--soft); }
                .lhit { background: var(--hl); }
                .warnings { margin-top: 24px; border: 1px solid var(--line); border-radius: 6px; padding: 8px 12px;
                            background: var(--card); }
                .warnings li { color: var(--cycle); }
                </style>
                </head>
                <body>
                <main>
                <h1>Vorlagenbaum</h1>
                """);
        html.append("<div class=\"meta\">Start: <strong>").append(esc(label(root.file())))
                .append("</strong> · ").append(scannedFiles).append(" Dateien eingelesen · ")
                .append(root.size()).append(" Knoten · ")
                .append("<span class=\"badge mig\">Migration</span> ").append(migrationFiles(root).size())
                .append(" Bausteine · erzeugt ")
                .append(esc(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))))
                .append("</div>\n");
        html.append("""
                <div class="toolbar">
                  <input id="filter" type="search" placeholder="Suchen nach ID, Description, Datei oder Variable …">
                  <button type="button" id="expand">Alle aufklappen</button>
                  <button type="button" id="collapse">Alle zuklappen</button>
                  <span class="levels">bis Ebene
                    <button type="button" data-level="1">1</button><button type="button" data-level="2">2</button>
                    <button type="button" data-level="3">3</button></span>
                </div>
                <div class="legend">
                  <span class="s-CYCLE"><span class="badge">Zyklus</span> bereits auf dem Pfad, nicht weiter aufgelöst</span>
                  <span class="s-AMBIGUOUS"><span class="badge">mehrdeutig</span> Wert passt auf mehrere Dateien</span>
                  <span class="s-UNRESOLVED"><span class="badge">nicht gefunden</span> Referenz ohne passende Datei</span>
                  <span><span class="badge cond">bedingt</span> nur unter einer WENN-Bedingung eingebunden</span>
                  <span><span class="badge mig">Migration</span> ab der Vorlage erreichbar – für Quadient Inspire berücksichtigen</span>
                  <span><span class="cnt">3 / 12</span> Unterknoten direkt / insgesamt · Alt+Klick auf einen Pfeil klappt den ganzen Teilbaum</span>
                </div>
                <ul class="tree">
                """);
        renderNode(root, 0, html);
        html.append("</ul>\n");
        for (Map.Entry<XmlFile, Integer> entry : logicIds.entrySet()) {
            StringBuilder text = new StringBuilder();
            entry.getKey().logic().forEach(n -> n.collectText(text));
            html.append("<template class=\"logic-tpl\" id=\"logic-").append(entry.getValue())
                    .append("\" data-text=\"").append(esc(text.toString().toLowerCase())).append("\">");
            renderLogic(entry.getKey().logic(), html);
            html.append("</template>\n");
        }

        if (!warnings.isEmpty()) {
            html.append("<details class=\"warnings\"><summary>Hinweise (").append(warnings.size())
                    .append(")</summary><ul>\n");
            for (String warning : warnings) {
                html.append("<li>").append(esc(warning)).append("</li>\n");
            }
            html.append("</ul></details>\n");
        }

        html.append("""
                </main>
                <script>
                (function () {
                  var all = function (sel) { return Array.prototype.slice.call(document.querySelectorAll(sel)); };
                  document.getElementById('expand').onclick = function () {
                    all('details.t').forEach(function (d) { d.open = true; });
                  };
                  document.getElementById('collapse').onclick = function () {
                    all('details.t').forEach(function (d) { d.open = false; });
                  };
                  // bis Ebene n aufklappen: Knoten mit Tiefe < n offen, tiefere zu
                  all('.levels button').forEach(function (b) {
                    b.onclick = function () {
                      var n = +b.getAttribute('data-level');
                      all('details.t').forEach(function (d) { d.open = +d.getAttribute('data-d') < n; });
                    };
                  });
                  document.addEventListener('click', function (e) {
                    // Alt+Klick auf einen Baumpfeil: ganzen Teilbaum gleich setzen
                    var s = e.target.closest('details.t > summary');
                    if (s && e.altKey) {
                      e.preventDefault();
                      var open = !s.parentElement.open;
                      s.parentElement.open = open;
                      s.parentElement.querySelectorAll('details.t').forEach(function (d) { d.open = open; });
                    }
                    // Logik-Blöcke innerhalb eines Bausteins auf-/zuklappen
                    var t = e.target.closest('.lb-open, .lb-close');
                    if (t) {
                      var on = t.classList.contains('lb-open');
                      t.closest('.logic-body').querySelectorAll('details.blk').forEach(function (d) { d.open = on; });
                    }
                  });
                  // Logik wird erst beim Aufklappen aus dem Template eingefügt
                  var fill = function (d) {
                    var body = d.querySelector('.logic-body');
                    if (body.childElementCount) return;
                    var tpl = document.getElementById('logic-' + d.getAttribute('data-logic'));
                    if (tpl) body.appendChild(tpl.content.cloneNode(true));
                  };
                  all('details.logic').forEach(function (d) {
                    d.addEventListener('toggle', function () { if (d.open) fill(d); });
                  });
                  var logicText = {};
                  all('template.logic-tpl').forEach(function (t) {
                    logicText[t.id.substring(6)] = t.getAttribute('data-text') || '';
                  });
                  var input = document.getElementById('filter');
                  input.addEventListener('input', function () {
                    var q = input.value.trim().toLowerCase();
                    var items = all('ul.tree li');
                    items.forEach(function (li) { li.classList.remove('hit', 'hidden'); });
                    all('.lhit').forEach(function (e) { e.classList.remove('lhit'); });
                    if (!q) return;
                    items.forEach(function (li) { li.classList.add('hidden'); });
                    items.forEach(function (li) {
                      var inNode = (li.getAttribute('data-search') || '').indexOf(q) >= 0;
                      var inLogic = (logicText[li.getAttribute('data-logic')] || '').indexOf(q) >= 0;
                      if (!inNode && !inLogic) return;
                      li.classList.add('hit');
                      if (inLogic) {
                        // Logik aufklappen und passende Zeilen markieren
                        var d = li.querySelector(':scope > .logic, :scope > details.t > .logic');
                        if (d) {
                          fill(d);
                          d.open = true;
                          d.querySelectorAll('.lr').forEach(function (r) {
                            if (r.textContent.toLowerCase().indexOf(q) >= 0) r.classList.add('lhit');
                          });
                        }
                      }
                      // Treffer und alle Vorfahren sichtbar machen und aufklappen
                      for (var el = li; el && !el.classList.contains('tree'); el = el.parentElement) {
                        if (el.tagName === 'LI') el.classList.remove('hidden');
                        if (el.tagName === 'DETAILS' && el !== li.firstElementChild) el.open = true;
                      }
                      // Unterbaum eines Treffers ebenfalls anzeigen
                      li.querySelectorAll('li').forEach(function (c) { c.classList.remove('hidden'); });
                    });
                  });
                })();
                </script>
                </body>
                </html>
                """);
        return html.toString();
    }

    private void renderNode(TreeNode node, int depth, StringBuilder html) {
        XmlFile file = node.file();
        String search = file == null
                ? node.via().value() + " " + nz(techName(node))
                : String.join(" ", nz(file.id()), nz(file.description()), file.rootElement(), relative(file.path()),
                        nz(techName(node)),
                        String.join(" ", file.meta().values()));
        Integer logicId = null;
        if (file != null && hasRules(file)) {
            logicId = logicIds.computeIfAbsent(file, f -> logicIds.size());
        }
        html.append("<li class=\"s-").append(node.status()).append("\" data-search=\"")
                .append(esc(search.toLowerCase())).append('"');
        if (logicId != null) {
            html.append(" data-logic=\"").append(logicId).append('"');
        }
        html.append('>');

        boolean hasChildren = !node.children().isEmpty();
        if (hasChildren) {
            html.append("<details class=\"t\" data-d=\"").append(depth).append("\" open><summary title=\"Alt+Klick: ganzen Teilbaum auf-/zuklappen\">");
        } else {
            html.append("<span class=\"leaf\"></span>");
        }

        html.append("<span class=\"node\">");
        if (file == null) {
            html.append("<span class=\"lbl\">Referenz</span><span class=\"val\">")
                    .append(esc(node.via().value())).append("</span>");
            appendGroupEntry(node, html);
        } else {
            html.append("<span class=\"root-el\">&lt;").append(esc(file.rootElement())).append("&gt;</span>");
            html.append("<span><span class=\"lbl\">ID</span> ").append(value(file.id())).append("</span>");
            appendGroupEntry(node, html);
            html.append("<span><span class=\"lbl\">Description</span> ").append(value(file.description())).append("</span>");
            html.append("<span class=\"file\" title=\"").append(esc(file.path().toAbsolutePath().toString()))
                    .append("\">").append(esc(relative(file.path()))).append("</span>");
            renderMeta(file, html);
        }
        if (node.via() != null) {
            html.append("<span class=\"via\">über ").append(via(node.via().source())).append("</span>");
            if (node.via().source().contains(XmlScanner.CONDITION_PREFIX)) {
                html.append("<span class=\"badge cond\" title=\"Wird nur unter einer Bedingung eingebunden\">bedingt</span>");
            }
        }
        if (file != null) {
            // Alles, was ab der Vorlage erreichbar ist, muss nach Quadient Inspire migriert werden
            html.append(node.status() == TreeNode.Status.AMBIGUOUS
                    ? "<span class=\"badge mig-check\" title=\"Verweis passt auf mehrere Dateien – klären, welche migriert wird\">Migration prüfen</span>"
                    : "<span class=\"badge mig\" title=\"Ab der Vorlage erreichbar – bei der Migration nach Quadient Inspire berücksichtigen\">Migration</span>");
        }
        switch (node.status()) {
            case CYCLE -> html.append("<span class=\"badge\">Zyklus</span>");
            case AMBIGUOUS -> html.append("<span class=\"badge\">mehrdeutig</span>");
            case UNRESOLVED -> html.append("<span class=\"badge\">nicht gefunden</span>");
            default -> { }
        }
        html.append("</span>");

        if (hasChildren) {
            int below = node.size() - 1;
            html.append("<span class=\"cnt\" title=\"").append(node.children().size()).append(" direkt, ")
                    .append(below).append(" insgesamt\">").append(node.children().size())
                    .append(below > node.children().size() ? " / " + below : "").append("</span></summary>");
        }
        if (logicId != null) {
            renderLogicToggle(file, logicId, html);
        }
        if (hasChildren) {
            html.append("<ul>\n");
            for (TreeNode child : node.children()) {
                renderNode(child, depth + 1, html);
            }
            html.append("</ul></details>");
        }
        html.append("</li>\n");
    }

    /**
     * Nur ein Hinweis, wenn der Baustein laut {@code <meta>} abgelaufen oder noch nicht gültig ist; die
     * übrigen Meta-Angaben werden nicht angezeigt (stehen aber im Tooltip und in der Suche).
     */
    private void renderMeta(XmlFile file, StringBuilder html) {
        String from = file.meta("validFrom");
        String to = file.meta("validTo");
        LocalDate validFrom = parseDate(from);
        LocalDate validTo = parseDate(to);
        String text = null;
        if (validTo != null && validTo.isBefore(today)) {
            text = "abgelaufen";
        } else if (validFrom != null && validFrom.isAfter(today)) {
            text = "noch nicht gültig";
        }
        if (text != null) {
            html.append("<span class=\"badge expired\" title=\"gültig ").append(esc(from == null ? "…" : from))
                    .append(" bis ").append(esc(to == null ? "…" : to)).append("\">").append(text).append("</span>");
        }
    }

    private static LocalDate parseDate(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value.length() > 10 ? value.substring(0, 10) : value, META_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Alle Dateien, die ab der Vorlage erreichbar sind – jede nur einmal gezählt. */
    static java.util.Set<XmlFile> migrationFiles(TreeNode root) {
        return root.files();
    }

    /** Eine Zeile der Übersichtsseite bei {@code --start <verzeichnis>}. */
    public record IndexRow(XmlFile template, String htmlFile, int nodes, int bausteine, int unresolved) {
    }

    /** Übersichtsseite mit Links zu allen erzeugten Vorlagen-Seiten. */
    static String renderIndex(List<IndexRow> rows, Path templateDir) {
        StringBuilder html = new StringBuilder(4096);
        html.append("""
                <!doctype html>
                <html lang="de">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Vorlagen-Übersicht</title>
                <style>
                :root { --bg: #fafaf9; --fg: #1c1917; --muted: #78716c; --line: #d6d3d1; --card: #ffffff;
                        --accent: #2563eb; --ok: #15803d; --unres: #b91c1c; }
                @media (prefers-color-scheme: dark) {
                  :root { --bg: #1c1917; --fg: #f5f5f4; --muted: #a8a29e; --line: #44403c; --card: #292524;
                          --accent: #60a5fa; --ok: #4ade80; --unres: #f87171; }
                }
                body { margin: 0; padding: 24px 16px; background: var(--bg); color: var(--fg);
                       font: 14px/1.45 system-ui, -apple-system, "Segoe UI", sans-serif; }
                main { max-width: 1200px; margin: 0 auto; }
                h1 { font-size: 22px; margin: 0 0 4px; }
                .meta { color: var(--muted); margin-bottom: 16px; }
                input { width: 100%; box-sizing: border-box; padding: 6px 10px; margin-bottom: 12px; border: 1px solid var(--line);
                        border-radius: 6px; background: var(--card); color: var(--fg); font: inherit; }
                .wrap { overflow-x: auto; }
                table { border-collapse: collapse; width: 100%; background: var(--card); border: 1px solid var(--line); }
                th, td { text-align: left; padding: 6px 10px; border-bottom: 1px solid var(--line); vertical-align: top; }
                th { color: var(--muted); font-weight: 600; font-size: 12px; }
                .num { text-align: right; font-variant-numeric: tabular-nums; }
                a { color: var(--accent); }
                .unres { color: var(--unres); font-weight: 600; }
                .mig { color: var(--ok); }
                </style>
                </head>
                <body>
                <main>
                <h1>Vorlagen-Übersicht</h1>
                """);
        html.append("<div class=\"meta\">").append(rows.size()).append(" Vorlagen aus ")
                .append(esc(templateDir.toAbsolutePath().normalize().toString())).append(" · erzeugt ")
                .append(esc(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))))
                .append("</div>\n");
        html.append("<input id=\"filter\" type=\"search\" placeholder=\"Vorlagen filtern …\">\n");
        html.append("<div class=\"wrap\"><table><thead><tr><th>Vorlage</th><th>ID</th><th>Description</th>"
                + "<th class=\"num\">Knoten</th><th class=\"num\">Bausteine (Migration)</th><th class=\"num\">nicht gefunden</th></tr></thead><tbody>\n");
        for (IndexRow row : rows) {
            XmlFile t = row.template();
            html.append("<tr><td><a href=\"").append(esc(row.htmlFile())).append("\">")
                    .append(esc(t.displayName())).append("</a></td><td>").append(esc(nz(t.id())))
                    .append("</td><td>").append(esc(nz(t.description())))
                    .append("</td><td class=\"num\">").append(row.nodes())
                    .append("</td><td class=\"num mig\">").append(row.bausteine())
                    .append("</td><td class=\"num").append(row.unresolved() > 0 ? " unres" : "").append("\">")
                    .append(row.unresolved()).append("</td></tr>\n");
        }
        html.append("""
                </tbody></table></div>
                </main>
                <script>
                (function () {
                  var input = document.getElementById('filter');
                  input.addEventListener('input', function () {
                    var q = input.value.trim().toLowerCase();
                    document.querySelectorAll('tbody tr').forEach(function (tr) {
                      tr.style.display = !q || tr.textContent.toLowerCase().indexOf(q) >= 0 ? '' : 'none';
                    });
                  });
                })();
                </script>
                </body>
                </html>
                """);
        return html.toString();
    }

    /** Nur Verweise und Gruppen zeigt schon der Baum – Logik lohnt sich erst bei Regeln, Text o. Ä. */
    private static boolean hasRules(XmlFile file) {
        return file.logic().stream().anyMatch(HtmlRenderer::hasRules);
    }

    private static boolean hasRules(LogicNode node) {
        return switch (node.kind()) {
            case REF, GROUP, ENTRY -> node.children().stream().anyMatch(HtmlRenderer::hasRules);
            default -> true;
        };
    }

    private static void renderLogicToggle(XmlFile file, int logicId, StringBuilder html) {
        int sets = 0;
        int conditions = 0;
        int loops = 0;
        int refs = 0;
        for (LogicNode node : file.logic()) {
            sets += node.count(LogicNode.Kind.SET);
            conditions += node.count(LogicNode.Kind.IF);
            loops += node.count(LogicNode.Kind.ITERATION);
            refs += node.count(LogicNode.Kind.REF);
        }
        StringBuilder summary = new StringBuilder("Logik");
        appendCount(summary, sets, "Zuweisung", "Zuweisungen");
        appendCount(summary, conditions, "Bedingung", "Bedingungen");
        appendCount(summary, loops, "Schleife", "Schleifen");
        appendCount(summary, refs, "Verweis", "Verweise");
        html.append("<details class=\"logic\" data-logic=\"").append(logicId).append("\"><summary>")
                .append(esc(summary.toString())).append("</summary><div class=\"logic-body\"></div></details>");
    }

    private static void appendCount(StringBuilder out, int count, String one, String many) {
        if (count > 0) {
            out.append(" · ").append(count).append(' ').append(count == 1 ? one : many);
        }
    }

    /** Schreibt die Regel-Logik als verschachtelte Blöcke; aufeinanderfolgende Zuweisungen als Tabelle. */
    private void renderLogic(List<LogicNode> nodes, StringBuilder html) {
        html.append("<div class=\"lb-tools\"><button type=\"button\" class=\"lb-open\">Blöcke aufklappen</button>"
                + "<button type=\"button\" class=\"lb-close\">Blöcke zuklappen</button></div>");
        renderLogic(nodes, 0, false, html);
    }

    /** @param inEntry ob die Knoten in einem groupentry stehen (dann zeigt der Eintrag den Tech-Namen) */
    private void renderLogic(List<LogicNode> nodes, int depth, boolean inEntry, StringBuilder html) {
        int i = 0;
        while (i < nodes.size()) {
            if (nodes.get(i).kind() == LogicNode.Kind.SET) {
                html.append("<table class=\"sets\">");
                while (i < nodes.size() && nodes.get(i).kind() == LogicNode.Kind.SET) {
                    LogicNode set = nodes.get(i++);
                    html.append("<tr class=\"lr\"><td class=\"vr\">").append(esc(set.title())).append("</td>");
                    if (set.detail() != null) {
                        html.append("<td class=\"eq\">=</td><td>").append(expression(set.detail())).append("</td>");
                    }
                    html.append("</tr>");
                }
                html.append("</table>");
                continue;
            }
            renderLogicNode(nodes.get(i++), depth, inEntry, html);
        }
    }

    private void renderLogicNode(LogicNode node, int depth, boolean inEntry, StringBuilder html) {
        String head;
        String kind;
        switch (node.kind()) {
            case LABEL -> {
                html.append("<div class=\"lr lbl-row\">").append(esc(node.title()));
                if (node.detail() != null) {
                    html.append("<span class=\"sub\">").append(esc(node.detail())).append("</span>");
                }
                html.append("</div>");
                return;
            }
            case TEXT -> {
                html.append("<div class=\"lr txt\">").append(esc(node.title())).append("</div>");
                return;
            }
            case CONTENT -> {
                html.append("<div class=\"lr content\"><span class=\"kw\">INHALT</span>")
                        .append(contentHtml(node.title()));
                if (node.detail() != null) {
                    html.append(" <span class=\"tag\">&lt;").append(esc(node.detail())).append("&gt;</span>");
                }
                html.append("</div>");
                return;
            }
            case REF -> {
                List<XmlFile> targets = lookup.apply(node.title());
                html.append("<div class=\"lr\"><span class=\"kw\">BAUSTEIN</span><b>").append(esc(node.title())).append("</b>");
                if (targets.size() == 1 && targets.get(0).description() != null) {
                    html.append(" – ").append(esc(targets.get(0).description()));
                } else if (targets.isEmpty()) {
                    html.append(" <span class=\"s-UNRESOLVED\"><span class=\"badge\">nicht gefunden</span></span>");
                }
                if (!inEntry && targets.size() == 1 && targets.get(0).techName() != null) {
                    html.append(" <span class=\"lbl\">Tech-Name</span> <span class=\"code\" title=\"aus ")
                            .append(XmlFile.TECH_NAME_ATTRIBUTE).append("\">").append(esc(targets.get(0).techName())).append("</span>");
                }
                html.append("</div>");
                return;
            }
            case IF -> {
                kind = "b-if";
                boolean otherwise = "SONST".equals(node.detail());
                head = "<span class=\"kw\">" + (otherwise ? "SONST · WENN" : "WENN") + "</span>"
                        + condition(node.title()) + "<span class=\"kw then\">DANN</span>";
            }
            case ELSE -> {
                kind = "b-if";
                head = "<span class=\"kw\">SONST</span>";
            }
            case EXTENDED -> {
                kind = "b-ext";
                head = "<span class=\"kw\">ERWEITERTE LOGIK</span>" + (node.title().isEmpty() ? "" : "<b>" + esc(node.title()) + "</b>")
                        + (node.detail() != null ? " <span class=\"tag\">" + esc(node.detail()) + "</span>" : "");
            }
            case ITERATION -> {
                kind = "b-loop";
                head = "<span class=\"kw\">FÜR JEDES ELEMENT AUS</span><span class=\"code vr\">"
                        + esc(node.title()) + "</span>" + (node.detail() != null ? " – " + esc(node.detail()) : "");
            }
            case GROUP -> {
                kind = "b-group";
                head = "<span class=\"kw\">GRUPPE</span><b>" + esc(node.title()) + "</b>";
            }
            case ENTRY -> {
                kind = "b-group";
                head = "<span class=\"kw\">TECH-NAME</span><span class=\"code\">" + esc(node.title())
                        + "</span>" + (node.detail() == null ? ""
                        : (node.detail().startsWith("(") ? " " : " – ") + esc(node.detail()));
            }
            default -> {
                kind = "b-el";
                head = "<span class=\"code\">" + esc(node.title()) + "</span>"
                        + (node.detail() != null ? " " + esc(node.detail()) : "");
            }
        }
        int steps = node.children().size();
        html.append("<details class=\"blk ").append(kind).append(" d").append(depth % 4).append("\" open>")
                .append("<summary class=\"lr bh\">").append(head);
        if (steps > 0) {
            html.append("<span class=\"steps\">").append(steps).append(steps == 1 ? " Schritt" : " Schritte").append("</span>");
        }
        html.append("</summary><div class=\"bb\">");
        if (steps == 0) {
            html.append("<div class=\"lr txt\">(leer)</div>");
        } else {
            renderLogic(node.children(), depth + 1, inEntry || node.kind() == LogicNode.Kind.ENTRY, html);
        }
        html.append("</div></details>");
    }

    /**
     * Bedingung vollständig, bei UND/ODER auf oberster Ebene eine Zeile je Teilbedingung, damit auch
     * lange Bedingungen lesbar bleiben.
     */
    private static String condition(String text) {
        List<String> parts = splitTopLevel(text);
        if (parts.size() == 1) {
            return "<span class=\"code cond\">" + expression(text) + "</span>";
        }
        StringBuilder out = new StringBuilder("<span class=\"code cond multi\">");
        for (String part : parts) {
            out.append("<span class=\"cl\">").append(expression(part)).append("</span>");
        }
        return out.append("</span>").toString();
    }

    /** Zerlegt an „ UND “/„ ODER “ außerhalb von Klammern und Anführungszeichen; der Operator beginnt die Folgezeile. */
    static List<String> splitTopLevel(String text) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        boolean quoted = false;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (!quoted && c == '(') {
                depth++;
            } else if (!quoted && c == ')') {
                depth--;
            } else if (!quoted && depth == 0 && c == ' '
                    && (text.startsWith(" UND ", i) || text.startsWith(" ODER ", i))) {
                parts.add(text.substring(start, i).trim());
                start = i + 1;
            }
        }
        parts.add(text.substring(start).trim());
        parts.removeIf(String::isEmpty);
        return parts;
    }

    /** Inhaltstext mit hervorgehobenen ${Variablen}. */
    private static String contentHtml(String text) {
        return esc(text).replaceAll("\\$\\{([^}]*)}", "<span class=\"vr\">\\${$1}</span>");
    }

    /** Verweisweg mit hervorgehobenen Bedingungen, z. B. „WENN a = "1" › group „X“ › textblock/@textblockID“. */
    private static String via(String source) {
        StringBuilder out = new StringBuilder();
        for (String part : source.split(" › ")) {
            if (out.length() > 0) {
                out.append(" › ");
            }
            if (part.startsWith(XmlScanner.CONDITION_PREFIX)) {
                out.append("<span class=\"kw\">WENN</span><span class=\"code\">")
                        .append(expression(part.substring(XmlScanner.CONDITION_PREFIX.length()))).append("</span>");
            } else if (part.startsWith("FÜR JEDES ")) {
                out.append("<span class=\"kw\">FÜR JEDES</span><span class=\"code vr\">")
                        .append(esc(part.substring("FÜR JEDES ".length()))).append("</span>");
            } else {
                out.append(esc(part));
            }
        }
        return out.toString();
    }

    /** Hebt in einem Ausdruck Werte und UND/ODER/NICHT hervor; leere Werte werden als „leer“ angezeigt. */
    private static String expression(String text) {
        String escaped = esc(text);
        Matcher quoted = QUOTED.matcher(escaped);
        StringBuilder out = new StringBuilder();
        while (quoted.find()) {
            String value = quoted.group(1);
            quoted.appendReplacement(out, Matcher.quoteReplacement(value.isEmpty()
                    ? "<span class=\"str\">leer</span>"
                    : "<span class=\"str\">&quot;" + value + "&quot;</span>"));
        }
        quoted.appendTail(out);
        return KEYWORD.matcher(out.toString()).replaceAll("<span class=\"kw\">$1</span>");
    }

    /**
     * Tech-Name direkt hinter der ID: der {@code name} des {@code <groupentry>}, über den der Knoten
     * eingebunden ist; ohne groupentry das Root-Attribut {@code OldFragmentNumbers} des Bausteins.
     */
    private static void appendGroupEntry(TreeNode node, StringBuilder html) {
        String techName = techName(node);
        if (techName != null) {
            boolean fromFile = node.via() == null || node.via().groupEntry() == null;
            html.append("<span><span class=\"lbl\">Tech-Name</span> <span class=\"val code\"")
                    .append(fromFile ? " title=\"aus " + XmlFile.TECH_NAME_ATTRIBUTE + "\"" : "").append('>')
                    .append(esc(techName)).append("</span></span>");
        }
    }

    static String techName(TreeNode node) {
        if (node.via() != null && node.via().groupEntry() != null) {
            return node.via().groupEntry();
        }
        return node.file() != null ? node.file().techName() : null;
    }

    private String relative(Path path) {
        Path abs = path.toAbsolutePath().normalize();
        if (baseDir != null && abs.startsWith(baseDir)) {
            return baseDir.relativize(abs).toString().replace('\\', '/');
        }
        // Außerhalb des Basisverzeichnisses nur den Dateinamen zeigen, der volle Pfad steht im Tooltip
        return abs.getFileName().toString();
    }

    private static String label(XmlFile file) {
        if (file.id() != null) {
            return file.id() + (file.description() != null ? " – " + file.description() : "");
        }
        return file.description() != null ? file.description() : file.displayName();
    }

    private static String value(String s) {
        return s == null ? "<span class=\"none\">–</span>" : "<span class=\"val\">" + esc(s) + "</span>";
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    static String esc(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '&' -> out.append("&amp;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
