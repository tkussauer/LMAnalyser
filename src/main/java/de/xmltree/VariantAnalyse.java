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

    static int run(String[] args) {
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
                    Set<String> assigned = new LinkedHashSet<>();
                    for (XmlFile baustein : builder.reachable(template)) {
                        VariantAnalyzer.Result result = cache.computeIfAbsent(baustein, f -> analyze(analyzer, f));
                        variants.addAll(result.variants());
                        assigned.addAll(result.assigned());
                    }
                    int rows = write(target, template, variants, assigned, total);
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
            return new VariantAnalyzer.Result(List.of(), Set.of());
        }
    }

    /**
     * Schreibt die Varianten einer Vorlage: eine Zeile je Kombination, eine Spalte je Variable (in der
     * Reihenfolge des ersten Auftretens). Eine leere Zelle heißt: Variable spielt für diese Kombination
     * keine Rolle. Gibt die Zahl der Kombinationen zurück.
     */
    static int write(Path target, XmlFile template, List<VariantAnalyzer.Variant> variants, Set<String> assigned,
                     BufferedWriter total) throws IOException {
        Set<String> variables = new LinkedHashSet<>();
        for (VariantAnalyzer.Variant variant : variants) {
            variant.combinations().forEach(c -> c.forEach(l -> variables.add(l.variable())));
        }
        List<String> header = new ArrayList<>(List.of("Variante", "Kombination", "Baustein", "Anzeige",
                "Bedingung (Kombination)", "Schleife"));
        for (String variable : variables) {
            header.add(variable + (assigned.contains(variable) ? COMPUTED : ""));
        }
        int rows = 0;
        try (BufferedWriter out = VariableExport.newCsv(target)) {
            VariableExport.writeRow(out, header);
            int number = 0;
            for (VariantAnalyzer.Variant variant : variants) {
                number++;
                String variantId = "V" + number;
                String baustein = label(variant.baustein());
                String shown = String.join(" | ", variant.display());
                if (variant.combinations().isEmpty()) {
                    List<String> row = new ArrayList<>(List.of(variantId, "-", baustein, shown,
                            "nie erfüllbar (widersprüchliche Bedingung)", nz(variant.loop())));
                    variables.forEach(v -> row.add(""));
                    VariableExport.writeRow(out, row);
                    continue;
                }
                int k = 0;
                for (List<CondExpr.Literal> combination : variant.combinations()) {
                    k++;
                    rows++;
                    Map<String, List<String>> cells = new LinkedHashMap<>();
                    for (CondExpr.Literal literal : combination) {
                        cells.computeIfAbsent(literal.variable(), v -> new ArrayList<>()).add(literal.cell());
                    }
                    List<String> row = new ArrayList<>(List.of(variantId, "K" + k, baustein, shown,
                            CondExpr.describe(combination), nz(variant.loop())));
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
