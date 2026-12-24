package de.xmltree;

import org.xml.sax.SAXException;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Sechste Anwendung: ermittelt je Vorlage – analog zum Condition-Script – alle Anzeige-Varianten
 * (Bedingungen mit DCF-Content oder eingebundenen Bausteinen) und die Variablenkombinationen, die
 * gesetzt sein müssen, damit die jeweilige Variante ausgegeben wird.
 */
public final class VariantAnalyse {

    /** Name der Gesamtdatei aller Vorlagen (Langformat: eine Zeile je Kombination und Variable). */
    static final String TOTAL_FILE = "Varianten_Gesamt.csv";
    static final String COMPUTED = " [berechnet]";

    private static final String USAGE = """
            Aufruf:
              java -cp xml-tree-viewer.jar de.xmltree.VariantAnalyse --start <vorlage|verz> [Optionen]

            Optionen:
              --start <wert>      Vorlage (Pfad), ID/Description einer Vorlage oder ein Verzeichnis mit
                                  Vorlagen (rekursiv) (Pflicht)
              --dir <verz>        Verzeichnis mit den Bausteinen (rekursiv); mehrfach angebbar
              --out <verz>        Zielverzeichnis (Standard: aktuelles Verzeichnis). Je Vorlage
                                  <Vorlage>_Varianten.csv (eine Zeile je Kombination, eine Spalte je
                                  Variable), dazu Varianten_Gesamt.csv für alle Vorlagen
              --ohne-aufloesung   berechnete VAR_-Variablen nicht auf Eingabedaten zurückführen
              --id-names, --desc-names, --ref-names, --ext, --ignore-case   wie beim Tree-Viewer
              -h, --help          Diese Hilfe
            """;

    private VariantAnalyse() {
    }

    public static void main(String[] args) {
        try {
            System.exit(run(args));
        } catch (IllegalArgumentException e) {
            System.err.println("Fehler: " + e.getMessage());
            System.err.println();
            System.err.println(USAGE);
            System.exit(2);
        }
    }

    /**
     * Eine Variante mit ihren (ggf. auf Eingabedaten zurückgeführten) Kombinationen.
     *
     * @param resolved   ersetzte berechnete Variablen
     * @param unresolved berechnete Variablen, die sich nicht auflösen ließen (Ausdruck, Zyklus, &lt; &gt;)
     */
    record Row(VariantAnalyzer.Variant variant, List<List<CondExpr.Literal>> combinations,
               Set<String> resolved, Set<String> unresolved) {
    }

    static int run(String[] args) {
        boolean resolve = true;
        List<String> rest = new ArrayList<>();
        for (String arg : args) {
            if (arg.equals("--ohne-aufloesung")) {
                resolve = false;
            } else {
                rest.add(arg);
            }
        }
        args = rest.toArray(new String[0]);
        TemplateSelection selection = TemplateSelection.parse(args, USAGE);
        if (selection == null) {
            return 0;
        }
        TreeBuilder builder = selection.builder();
        VariantAnalyzer analyzer = new VariantAnalyzer(builder::lookup);
        Map<XmlFile, VariantAnalyzer.Result> cache = new HashMap<>();
        Set<String> usedNames = new HashSet<>(Set.of(TOTAL_FILE.toLowerCase(Locale.ROOT)));
        Path totalFile = selection.out().resolve(TOTAL_FILE);
        int failed = 0;
        try (BufferedWriter total = VariableExport.newCsv(totalFile)) {
            VariableExport.writeRow(total, List.of("Vorlage", "Variante", "Kombination", "Baustein", "Anzeige",
                    "Variable", "Wert", "berechnet"));
            for (XmlFile template : selection.templates()) {
                Path target = uniqueName(selection.out().resolve(baseName(template) + "_Varianten.csv"), usedNames);
                try {
                    List<VariantAnalyzer.Variant> variants = new ArrayList<>();
                    Map<String, List<VariantAnalyzer.Assignment>> assignments = new LinkedHashMap<>();
                    for (XmlFile baustein : builder.reachable(template)) {
                        VariantAnalyzer.Result result = cache.computeIfAbsent(baustein, f -> analyze(analyzer, f));
                        variants.addAll(result.variants());
                        result.assignments().forEach((v, list) -> assignments.computeIfAbsent(v, k -> new ArrayList<>()).addAll(list));
                    }
                    List<Row> rowsOfVariants = rows(variants, resolve ? new VariableResolver(assignments) : null);
                    int rows = write(target, template, rowsOfVariants, assignments.keySet(), total);
                    System.out.println("  " + template.displayName() + " -> " + target.toAbsolutePath() + " ("
                            + variants.size() + " Varianten, " + rows + " Kombinationen)");
                } catch (IOException | RuntimeException e) {
                    failed++;
                    System.err.println("  Fehler bei " + template.path() + ": " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("Fehler beim Schreiben von " + totalFile + ": " + e.getMessage());
            return 1;
        }
        System.out.printf("%d Vorlagen verarbeitet (%d fehlgeschlagen).%n", selection.templates().size() - failed, failed);
        System.out.println("Gesamtdatei: " + totalFile.toAbsolutePath());
        return failed == 0 ? 0 : 1;
    }

    private static VariantAnalyzer.Result analyze(VariantAnalyzer analyzer, XmlFile file) {
        try {
            return analyzer.analyze(file);
        } catch (IOException | SAXException e) {
            System.err.println("  Datei nicht lesbar (" + file.path() + "): " + e.getMessage());
            return new VariantAnalyzer.Result(List.of(), Map.of());
        }
    }

    /** Kombinationen je Variante, mit berechneten Variablen auf Eingabedaten zurückgeführt (resolver ≠ null). */
    static List<Row> rows(List<VariantAnalyzer.Variant> variants, VariableResolver resolver) {
        List<Row> rows = new ArrayList<>();
        for (VariantAnalyzer.Variant variant : variants) {
            if (resolver == null) {
                rows.add(new Row(variant, variant.combinations(), Set.of(), Set.of()));
            } else {
                VariableResolver.Resolution resolution = resolver.resolve(variant.condition());
                rows.add(new Row(variant, CondExpr.combinations(resolution.condition()), resolution.resolved(),
                        resolution.unresolved()));
            }
        }
        return rows;
    }

    /**
     * Schreibt die Varianten einer Vorlage: eine Zeile je Kombination, eine Spalte je Variable (in der
     * Reihenfolge des ersten Auftretens). Eine leere Zelle heißt: Variable spielt für diese Kombination
     * keine Rolle. Gibt die Zahl der Kombinationen zurück.
     */
    static int write(Path target, XmlFile template, List<Row> variants, Set<String> assigned,
                     BufferedWriter total) throws IOException {
        Set<String> variables = new LinkedHashSet<>();
        for (Row row : variants) {
            row.combinations().forEach(c -> c.forEach(l -> variables.add(l.variable())));
        }
        List<String> header = new ArrayList<>(List.of("Variante", "Kombination", "Baustein", "Anzeige",
                "Bedingung (Kombination)", "aufgelöst", "Schleife"));
        for (String variable : variables) {
            header.add(variable + (assigned.contains(variable) ? COMPUTED : ""));
        }
        int rows = 0;
        try (BufferedWriter out = VariableExport.newCsv(target)) {
            VariableExport.writeRow(out, header);
            int number = 0;
            for (Row entry : variants) {
                VariantAnalyzer.Variant variant = entry.variant();
                String resolvedText = resolvedText(entry);
                number++;
                String variantId = "V" + number;
                String baustein = label(variant.baustein());
                String shown = String.join(" | ", variant.display());
                if (entry.combinations().isEmpty()) {
                    List<String> row = new ArrayList<>(List.of(variantId, "-", baustein, shown,
                            "nie erfüllbar (widersprüchliche Bedingung)", resolvedText, nz(variant.loop())));
                    variables.forEach(v -> row.add(""));
                    VariableExport.writeRow(out, row);
                    continue;
                }
                int k = 0;
                for (List<CondExpr.Literal> combination : entry.combinations()) {
                    k++;
                    rows++;
                    Map<String, List<String>> cells = new LinkedHashMap<>();
                    for (CondExpr.Literal literal : combination) {
                        cells.computeIfAbsent(literal.variable(), v -> new ArrayList<>()).add(literal.cell());
                    }
                    List<String> row = new ArrayList<>(List.of(variantId, "K" + k, baustein, shown,
                            CondExpr.describe(combination), resolvedText, nz(variant.loop())));
                    for (String variable : variables) {
                        List<String> values = cells.get(variable);
                        row.add(values == null ? "" : String.join(" und ", values));
                    }
                    VariableExport.writeRow(out, row);
                    for (Map.Entry<String, List<String>> cell : cells.entrySet()) {
                        VariableExport.writeRow(total, List.of(baseName(template), variantId, "K" + k, baustein, shown,
                                cell.getKey(), String.join(" und ", cell.getValue()),
                                assigned.contains(cell.getKey()) ? "ja" : ""));
                    }
                }
            }
        }
        return rows;
    }

    /** z. B. „VAR_LE_INT_STERNCHEN; VAR_X (nicht auflösbar)“ */
    private static String resolvedText(Row row) {
        List<String> parts = new ArrayList<>(row.resolved());
        row.unresolved().forEach(v -> parts.add(v + " (nicht auflösbar)"));
        return String.join("; ", parts);
    }

    private static String label(XmlFile file) {
        String id = file.id() != null ? file.id() : file.displayName();
        return file.description() != null ? id + " – " + file.description() : id;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String baseName(XmlFile file) {
        String name = file.path().getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static Path uniqueName(Path target, Set<String> used) {
        String name = target.getFileName().toString();
        String base = name.substring(0, name.length() - ".csv".length());
        String candidate = name;
        for (int n = 2; !used.add(candidate.toLowerCase(Locale.ROOT)); n++) {
            candidate = base + "_" + n + ".csv";
        }
        return target.resolveSibling(candidate);
    }
}
