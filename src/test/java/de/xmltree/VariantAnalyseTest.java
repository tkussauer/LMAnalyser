package de.xmltree;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VariantAnalyseTest {

    @TempDir
    Path dir;

    private static String cond(String variable, String op, String value) {
        return "<condition><variable name='" + variable + "'/><" + op + "/>"
                + (value == null ? "<conditionValue/>" : "<conditionValue>" + value + "</conditionValue>") + "</condition>";
    }

    private List<VariantAnalyzer.Variant> variants(String xml) throws Exception {
        Path file = dir.resolve("b.cml");
        Files.writeString(file, xml);
        XmlFile xmlFile = new XmlScanner(ScanOptions.defaults()).scanFile(file);
        return new VariantAnalyzer(id -> List.of()).analyze(xmlFile).variants();
    }

    private static List<String> combos(VariantAnalyzer.Variant variant) {
        return variant.combinations().stream().map(CondExpr::describe).toList();
    }

    @Test
    void orGivesOneCombinationPerAlternativeAndNegationIsPushedDown() throws Exception {
        List<VariantAnalyzer.Variant> v = variants("<textblock ID='1'>"
                + "<conditions><parenthesis>" + cond("a", "equalTo", "1") + "<or/>" + cond("a", "equalTo", "2")
                + "</parenthesis><and/>" + cond("b", "notEqualTo", null) + "<then><p>Text A</p></then></conditions>"
                // NICHT (x = 1 ODER y = 2) → x ≠ 1 UND y ≠ 2
                + "<conditions><parenthesis negation='true'>" + cond("x", "equalTo", "1") + "<or/>" + cond("y", "equalTo", "2")
                + "</parenthesis><then><p>Text B</p></then></conditions></textblock>");

        assertEquals(2, v.size());
        assertEquals(List.of("a = \"1\" UND b ≠ \"\"", "a = \"2\" UND b ≠ \"\""), combos(v.get(0)));
        assertEquals(List.of("x ≠ \"1\" UND y ≠ \"2\""), combos(v.get(1)));
        assertEquals("nicht leer", v.get(0).combinations().get(0).get(1).cell());
    }

    @Test
    void elseConditionAndNestingCombineWithTheOuterCondition() throws Exception {
        List<VariantAnalyzer.Variant> v = variants("<textblock ID='1'>"
                + "<conditions>" + cond("key", "equalTo", "BEIVERR") + "<then><set><variable name='VAR_S'/><equalTo/>"
                + "<conditionValue>*</conditionValue></set></then></conditions>"
                + "<conditions><!-- ELSE CONDITION --><condition negation='true'><variable name='key'/><equalTo/>"
                + "<conditionValue>BEIVERR</conditionValue></condition><then><table><tr><td><p>(<variable name='Data.x'/> EUR)</p></td></tr></table>"
                + "<conditions>" + cond("VAR_S", "notEqualTo", null) + "<then><p>*</p></then></conditions>"
                + "</then></conditions></textblock>");

        // Der Block mit set ist keine Anzeige-Variante
        assertEquals(2, v.size());
        assertEquals(List.of("(${Data.x} EUR)"), v.get(0).display());
        assertEquals(List.of("key ≠ \"BEIVERR\""), combos(v.get(0)));
        assertEquals(List.of("key ≠ \"BEIVERR\" UND VAR_S ≠ \"\""), combos(v.get(1)));
    }

    @Test
    void contradictionsAndRedundantCombinationsAreRemoved() throws Exception {
        List<VariantAnalyzer.Variant> v = variants("<textblock ID='1'>"
                + "<conditions>" + cond("a", "equalTo", "1") + "<then>"
                + "<conditions>" + cond("a", "equalTo", "2") + "<then><p>nie</p></then></conditions>"
                + "<conditions>" + cond("b", "equalTo", "1") + "<or/>" + cond("a", "equalTo", "1")
                + "<then><p>immer wenn a=1</p></then></conditions></then></conditions></textblock>");

        assertEquals(2, v.size());
        assertTrue(v.get(0).combinations().isEmpty(), "a = 1 UND a = 2 ist nie erfüllbar");
        // (a=1 UND b=1) ODER (a=1 UND a=1) → a=1 genügt
        assertEquals(List.of("a = \"1\""), combos(v.get(1)));
    }

    @Test
    void includesShowTechNameAndLoopsAreRecorded() throws Exception {
        Files.writeString(dir.resolve("t.cml"), "<textblock ID='200802' Description='Wunschschutz' OldFragmentNumbers='HL_ALT'/>");
        Path file = dir.resolve("b.cml");
        Files.writeString(file, "<textblock ID='1'><iteration name='rollen.rolle'>"
                + "<conditions>" + cond("typ", "equalTo", "A") + "<then><textblock textblockID='200802'/>"
                + "<groupentry name='HL_GE'><textblock textblockID='200802'/></groupentry></then></conditions>"
                + "</iteration></textblock>");
        ScanOptions options = ScanOptions.defaults();
        List<XmlFile> files = new XmlScanner(options).scanDirectories(List.of(dir));
        TreeBuilder builder = new TreeBuilder(files, options);
        XmlFile b = files.stream().filter(f -> f.displayName().equals("b.cml")).findFirst().orElseThrow();

        VariantAnalyzer.Variant variant = new VariantAnalyzer(builder::lookup).analyze(b).variants().get(0);

        assertEquals("rollen.rolle", variant.loop());
        assertEquals(List.of("Baustein 200802 – Wunschschutz · Tech-Name HL_ALT",
                "Baustein 200802 – Wunschschutz · Tech-Name HL_GE"), variant.display());
    }

    @Test
    void writesOneCsvPerTemplateWithOneColumnPerVariableAndATotalFile() throws Exception {
        Path vorlagen = Files.createDirectories(dir.resolve("Vorlagen"));
        Path bausteine = Files.createDirectories(dir.resolve("Bausteine"));
        Files.writeString(vorlagen.resolve("HL_SBU.cml"), "<document ID='V'><textblock textblockID='B'/></document>");
        Files.writeString(bausteine.resolve("b.cml"), "<textblock ID='B' Description='Baustein'>"
                + "<conditions>" + cond("key", "equalTo", "X") + "<then><set><variable name='VAR_S'/><equalTo/>"
                + "<conditionValue>*</conditionValue></set></then></conditions>"
                + "<conditions>" + cond("typ", "equalTo", "Triple") + "<or/>" + cond("typ", "equalTo", "Duo")
                + "<then><p>Tarif</p></then></conditions>"
                + "<conditions>" + cond("VAR_S", "notEqualTo", null) + "<then><p>*</p></then></conditions></textblock>");
        Path out = dir.resolve("out");

        assertEquals(0, VariantAnalyse.run(new String[]{"--start", vorlagen.toString(), "--dir", bausteine.toString(),
                "--out", out.toString()}));

        List<String> lines = Files.readAllLines(out.resolve("HL_SBU_Varianten.csv"));
        // VAR_S wird auf key zurückgeführt: VAR_S ≠ leer ⇔ key = X
        assertEquals("\uFEFFVariante;Kombination;Baustein;Anzeige;Bedingung (Kombination);aufgelöst;Schleife;typ;key",
                lines.get(0));
        assertEquals("V1;K1;B – Baustein;Tarif;\"typ = \"\"Triple\"\"\";;;Triple;", lines.get(1));
        assertEquals("V1;K2;B – Baustein;Tarif;\"typ = \"\"Duo\"\"\";;;Duo;", lines.get(2));
        assertEquals("V2;K1;B – Baustein;*;\"key = \"\"X\"\"\";VAR_S;;;X", lines.get(3));
        List<String> total = Files.readAllLines(out.resolve(VariantAnalyse.TOTAL_FILE));
        assertTrue(total.contains("HL_SBU;V2;K1;B – Baustein;*;key;X;"), total.toString());

        // ohne Auflösung bleibt VAR_S als berechnete Spalte
        assertEquals(0, VariantAnalyse.run(new String[]{"--start", vorlagen.toString(), "--dir", bausteine.toString(),
                "--out", out.toString(), "--ohne-aufloesung"}));
        lines = Files.readAllLines(out.resolve("HL_SBU_Varianten.csv"));
        assertTrue(lines.get(0).endsWith(";typ;VAR_S [berechnet]"), lines.get(0));
        assertEquals("V2;K1;B – Baustein;*;\"VAR_S ≠ \"\"\"\"\";;;;nicht leer", lines.get(3));
    }

    private List<String> resolved(String xml) throws Exception {
        Path file = dir.resolve("r.cml");
        Files.writeString(file, xml);
        XmlFile xmlFile = new XmlScanner(ScanOptions.defaults()).scanFile(file);
        VariantAnalyzer.Result result = new VariantAnalyzer(id -> List.of()).analyze(xmlFile);
        VariableResolver resolver = new VariableResolver(result.assignments());
        return VariantAnalyse.rows(result.variants(), resolver).stream()
                .map(r -> String.join(" ODER ", r.combinations().stream().map(CondExpr::describe).toList())
                        + (r.unresolved().isEmpty() ? "" : " | offen: " + r.unresolved()))
                .toList();
    }

    private static String set(String variable, String value) {
        return "<set><variable name='" + variable + "'/><equalTo/>"
                + (value == null ? "<conditionValue/>" : "<conditionValue>" + value + "</conditionValue>") + "</set>";
    }

    @Test
    void computedVariablesAreTracedBackRecursively() throws Exception {
        List<String> r = resolved("<textblock ID='1'>"
                + "<conditions>" + cond("typ", "equalTo", "A") + "<then>" + set("VAR_1", "J") + "</then></conditions>"
                + "<conditions>" + cond("typ", "equalTo", "B") + "<then>" + set("VAR_1", "J") + "</then></conditions>"
                // VAR_2 hängt von VAR_1 ab
                + "<conditions>" + cond("VAR_1", "equalTo", "J") + "<and/>" + cond("land", "equalTo", "DE")
                + "<then>" + set("VAR_2", "X") + "</then></conditions>"
                + "<conditions>" + cond("VAR_2", "equalTo", "X") + "<then><p>Variante X</p></then></conditions>"
                + "<conditions>" + cond("VAR_1", "equalTo", null) + "<then><p>ohne J</p></then></conditions>"
                + "</textblock>");

        assertEquals("typ = \"A\" UND land = \"DE\" ODER typ = \"B\" UND land = \"DE\"", r.get(0));
        // VAR_1 leer: keine Zuweisung mit nicht leerem Wert greift
        assertEquals("typ ≠ \"A\" UND typ ≠ \"B\"", r.get(1));
    }

    @Test
    void expressionsCannotBeResolvedAndStayAsTheyAre() throws Exception {
        List<String> r = resolved("<textblock ID='1'>"
                + "<set><variable name='VAR_K'/><equalTo/><function name='LOOKUP'><const>TAB</const>"
                + "<variable name='x'/></function></set>"
                + "<conditions>" + cond("VAR_K", "equalTo", "1") + "<then><p>Kosten</p></then></conditions></textblock>");

        assertEquals("VAR_K = \"1\" | offen: [VAR_K]", r.get(0));
    }
}
