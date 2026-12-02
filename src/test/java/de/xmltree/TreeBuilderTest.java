package de.xmltree;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TreeBuilderTest {

    @TempDir
    Path dir;

    private Path write(String name, String xml) throws IOException {
        Path file = dir.resolve(name);
        Files.writeString(file, xml);
        return file;
    }

    private TreeNode buildFrom(String startName, ScanOptions options) {
        XmlScanner scanner = new XmlScanner(options);
        List<XmlFile> files = scanner.scanDirectories(List.of(dir));
        XmlFile start = files.stream()
                .filter(f -> f.displayName().equals(startName))
                .findFirst().orElseThrow();
        return new TreeBuilder(files, options).build(start);
    }

    @Test
    void readsIdAndDescriptionFromAttributesOrChildElements() throws Exception {
        XmlScanner scanner = new XmlScanner(ScanOptions.defaults());
        XmlFile attr = scanner.scanFile(write("a.cml", "<R ID='1' Description='Eins'/>"));
        XmlFile elem = scanner.scanFile(write("b.cml", "<R><id>2</id><description>Zwei</description></R>"));
        XmlFile descOnly = scanner.scanFile(write("c.cml", "<R description='Drei'/>"));

        assertEquals("1", attr.id());
        assertEquals("Eins", attr.description());
        assertEquals("2", elem.id());
        assertEquals("Zwei", elem.description());
        assertNull(descOnly.id());
        assertEquals("Drei", descOnly.description());
        // eigene Kennungen sind keine Referenzkandidaten
        assertTrue(attr.candidates().isEmpty());
        assertTrue(elem.candidates().isEmpty());
    }

    @Test
    void resolvesReferencesByIdAndDescription() throws Exception {
        write("root.cml", "<Vorlage id='V'><a ref='X'/><b>Beschreibung Y</b></Vorlage>");
        write("x.cml", "<Teil id='X'><c ref='Z'/></Teil>");
        write("y.cml", "<Teil description='Beschreibung Y'/>");
        write("z.cml", "<Teil id='Z'/>");
        write("unused.cml", "<Teil id='U'/>");

        TreeNode root = buildFrom("root.cml", ScanOptions.anyValueAsReference());

        assertEquals(2, root.children().size());
        TreeNode x = root.children().get(0);
        assertEquals("X", x.file().id());
        assertEquals("a/@ref", x.via().source());
        assertEquals("Z", x.children().get(0).file().id());
        assertEquals("Beschreibung Y", root.children().get(1).file().description());
        assertEquals(4, root.size());
    }

    @Test
    void stopsAtCycles() throws Exception {
        write("a.cml", "<R id='A'><x ref='B'/></R>");
        write("b.cml", "<R id='B'><x ref='A'/></R>");

        TreeNode root = buildFrom("a.cml", ScanOptions.anyValueAsReference());

        TreeNode b = root.children().get(0);
        TreeNode backToA = b.children().get(0);
        assertEquals(TreeNode.Status.CYCLE, backToA.status());
        assertTrue(backToA.children().isEmpty());
    }

    @Test
    void reportsUnresolvedOnlyForConfiguredReferenceNames() throws Exception {
        write("a.cml", "<R id='A'><x ref='B'/><x ref='FEHLT'/><note>Freitext</note></R>");
        write("b.cml", "<R id='B'/>");

        TreeNode generic = buildFrom("a.cml", ScanOptions.anyValueAsReference());
        assertEquals(1, generic.children().size());

        ScanOptions restricted = new ScanOptions(Set.of("id"), Set.of("description"), Set.of("ref"), false);
        TreeNode root = buildFrom("a.cml", restricted);
        assertEquals(2, root.children().size());
        assertEquals(TreeNode.Status.UNRESOLVED, root.children().get(1).status());
        assertEquals("FEHLT", root.children().get(1).via().value());
    }

    @Test
    void ignoreCaseMatchesDifferentSpelling() throws Exception {
        write("a.cml", "<R id='A'><x ref='teil b'/></R>");
        write("b.cml", "<R description='Teil B'/>");

        assertEquals(0, buildFrom("a.cml", ScanOptions.anyValueAsReference()).children().size());
        ScanOptions ignoreCase = new ScanOptions(Set.of("id"), Set.of("description"), Set.of(), true);
        assertEquals(1, buildFrom("a.cml", ignoreCase).children().size());
    }

    @Test
    void readsOnlyConfiguredExtensions() throws Exception {
        write("a.cml", "<R id='A'><x ref='B'/><x ref='C'/></R>");
        write("b.cml", "<R id='B'/>");
        write("c.xml", "<R id='C'/>");

        assertEquals(1, buildFrom("a.cml", ScanOptions.anyValueAsReference()).children().size());
        ScanOptions both = new ScanOptions(Set.of("id"), Set.of("description"), Set.of(), false, Set.of("cml", ".XML"));
        assertEquals(2, buildFrom("a.cml", both).children().size());
    }

    @Test
    void resolvesTextblockReferencesInsideGroups() throws Exception {
        write("vorlage.cml", "<textblock id='100' description='Vorlage'>"
                + "<textblock textblockID='200829'/>"
                + "<group description='Formular Diabetes'>"
                + "<groupentry name='HL_KO_LE_TXK_GESUNDHEIT_DIABETES' description='Fragebogen Gesundheit'"
                + " selected='true' optional='true'><textblock textblockID='199966'/></groupentry>"
                + "</group>"
                + "<textblock textblockID='198156'/>"
                + "</textblock>");
        write("a.cml", "<textblock id='200829' description='Kopf'/>");
        write("b.cml", "<textblock id='199966' description='Formular Diabetes'/>");
        write("c.cml", "<textblock id='198156' description='Fuß'/>");

        TreeNode root = buildFrom("vorlage.cml", ScanOptions.defaults());

        // Gruppen-Beschreibungen sind keine Verweise, auch wenn sie einer Description entsprechen
        assertEquals(List.of("200829", "199966", "198156"),
                root.children().stream().map(n -> n.file().id()).toList());
        assertEquals("group „Formular Diabetes“ › Tech-Name „HL_KO_LE_TXK_GESUNDHEIT_DIABETES“ › textblock/@textblockID",
                root.children().get(1).via().source());
    }

    @Test
    void acceptsDocumentAndTextblockAsRootElement() throws Exception {
        write("vorlage.cml", "<document id='1' description='Vorlage'><textblock textblockID='2'/></document>");
        write("baustein.cml", "<textblock id='2' description='Baustein'><textblock textblockID='3'/></textblock>");
        write("unterdokument.cml", "<document documentID='3' description='Unterdokument'/>");

        TreeNode root = buildFrom("vorlage.cml", ScanOptions.defaults());

        assertEquals("document", root.file().rootElement());
        TreeNode baustein = root.children().get(0);
        assertEquals("textblock", baustein.file().rootElement());
        assertEquals("2", baustein.file().id());
        assertEquals("3", baustein.children().get(0).file().id());
        assertEquals("document", baustein.children().get(0).file().rootElement());
    }

    @Test
    void referencePathContainsConditions() throws Exception {
        write("v.cml", "<textblock ID='1' Description='Tarifauswahl'><meta><generic>"
                + "<entry name='description' val='x'/></generic></meta><!--DOPiX logic keyword: ignore-->"
                + "<conditions><parenthesis><condition><variable name='Doku.angebotstyp'/><equalTo/>"
                + "<conditionValue>Triple</conditionValue></condition><and/><condition>"
                + "<variable name='Doku.sbuVor202001'/><equalTo/><conditionValue>0</conditionValue></condition>"
                + "</parenthesis><then><group description='Tarifauswahl SBU'><groupentry name='HL_X' description='Hinweis'>"
                + "<textblock textblockID='2'/></groupentry></group></then>"
                + "<else><textblock textblockID='3'/></else></conditions>"
                + "<textblock textblockID='4'/></textblock>");
        write("a.cml", "<textblock ID='2'/>");
        write("b.cml", "<textblock ID='3'/>");
        write("c.cml", "<textblock ID='4'/>");

        TreeNode root = buildFrom("v.cml", ScanOptions.defaults());

        assertEquals("WENN (Doku.angebotstyp = \"Triple\" UND Doku.sbuVor202001 = \"0\") › group „Tarifauswahl SBU“"
                + " › Tech-Name „HL_X“ › textblock/@textblockID", root.children().get(0).via().source());
        assertEquals("WENN NICHT ((Doku.angebotstyp = \"Triple\" UND Doku.sbuVor202001 = \"0\")) › textblock/@textblockID",
                root.children().get(1).via().source());
        assertEquals("textblock/@textblockID", root.children().get(2).via().source());
        // <meta> und der DOPiX-Steuerkommentar sind keine Logik
        assertEquals(List.of(LogicNode.Kind.IF, LogicNode.Kind.REF),
                root.file().logic().stream().map(LogicNode::kind).toList());
    }

    @Test
    void readsMetaAndMarksExpiredBausteine() throws Exception {
        write("v.cml", "<textblock ID='1' Description='Vorlage'><meta><generic>"
                + "<entry name='owner' val='LEBEN'/><entry name='releaseName' val='#LEBEN-P2-SBU'/>"
                + "<entry name='validFrom' val='14-02-2018'/><entry name='validTo' val='31-12-2099'/>"
                + "<entry name='modificationUser' val='A10812'/><entry name='modificationDate' val='23-08-2024 10:42:43'/>"
                + "</generic></meta><textblock textblockID='2'/></textblock>");
        write("alt.cml", "<textblock ID='2'><meta><generic><entry name='validFrom' val='01-01-2010'/>"
                + "<entry name='validTo' val='31-12-2019'/></generic></meta></textblock>");

        TreeNode root = buildFrom("v.cml", ScanOptions.defaults());
        assertEquals("LEBEN", root.file().meta("owner"));
        assertEquals("31-12-2099", root.file().meta("validTo"));

        String html = new HtmlRenderer(dir).today(java.time.LocalDate.of(2026, 10, 8)).render(root, 2, List.of());
        // Die Meta-Zeile wird nicht mehr angezeigt, nur noch der Gültigkeits-Hinweis
        assertTrue(!html.contains("Eigentümer LEBEN") && !html.contains("geändert 23-08-2024"), "keine Meta-Zeile");
        assertEquals(1, html.split(">abgelaufen</span>", -1).length - 1, "nur der Baustein bis 2019 ist abgelaufen");
    }

    @Test
    void marksReachableBausteineForMigration() throws Exception {
        write("v.cml", "<document ID='1'><textblock textblockID='2'/><textblock textblockID='404'/>"
                + "<conditions><condition><variable name='x'/><equalTo/><conditionValue>1</conditionValue></condition>"
                + "<then><textblock textblockID='3'/></then></conditions></document>");
        write("a.cml", "<textblock ID='2'><textblock textblockID='1'/></textblock>");
        write("b.cml", "<textblock ID='3'/>");
        write("unbenutzt.cml", "<textblock ID='9'/>");

        TreeNode root = buildFrom("v.cml", ScanOptions.defaults());
        String html = new HtmlRenderer(dir).render(root, 4, List.of());

        // Vorlage, 2 und der bedingte Baustein 3 – nicht der fehlende 404 und nicht der unbenutzte 9
        assertEquals(List.of("1", "2", "3"),
                HtmlRenderer.migrationFiles(root).stream().map(XmlFile::id).toList());
        assertTrue(html.contains("<span class=\"badge mig\">Migration</span> 3 Bausteine"));
        // Knoten: Vorlage, 2, Zyklus zurück auf 1, 3 → 4 Kennzeichen im Baum (+ Kopfzeile + Legende)
        assertEquals(4, html.split("class=\"badge mig\" title=", -1).length - 1);
    }

    @Test
    void showsGroupentryNameAfterId() throws Exception {
        write("v.cml", "<document ID='1'><group description='Tarifauswahl'>"
                + "<groupentry name='HL_KO_LE_RBS_INFO_PRODUEBERSICHT' description='Hinweis'>"
                + "<textblock textblockID='2'/></groupentry></group><textblock textblockID='3'/></document>");
        write("a.cml", "<textblock ID='2'/>");
        write("b.cml", "<textblock ID='3'/>");

        TreeNode root = buildFrom("v.cml", ScanOptions.defaults());
        assertEquals("HL_KO_LE_RBS_INFO_PRODUEBERSICHT", root.children().get(0).via().groupEntry());
        assertNull(root.children().get(1).via().groupEntry());

        String html = new HtmlRenderer(dir).render(root, 3, List.of());
        assertTrue(html.contains("<span class=\"lbl\">ID</span> <span class=\"val\">2</span></span>"
                + "<span><span class=\"lbl\">Tech-Name</span> <span class=\"val code\">HL_KO_LE_RBS_INFO_PRODUEBERSICHT</span>"));
        assertEquals(1, html.split("lbl\">Tech-Name", -1).length - 1, "nur beim Baustein aus dem groupentry");
    }

    @Test
    void techNameFromOldFragmentNumbersWhenNoGroupentry() throws Exception {
        write("v.cml", "<document ID='1'><textblock textblockID='200802' selectable='2'/>"
                + "<groupentry name='HL_GE'><textblock textblockID='200803'/></groupentry></document>");
        write("a.cml", "<textblock ID='200802' OldFragmentNumbers='HL_KO_LE_TXK_SBU_WUNSCHSCHUTZ_TRIPLE'/>");
        write("b.cml", "<textblock ID='200803' oldfragmentnumbers='HL_ALT'/>");

        TreeNode root = buildFrom("v.cml", ScanOptions.defaults());
        assertEquals("HL_KO_LE_TXK_SBU_WUNSCHSCHUTZ_TRIPLE", root.children().get(0).file().techName());
        assertEquals("HL_KO_LE_TXK_SBU_WUNSCHSCHUTZ_TRIPLE", HtmlRenderer.techName(root.children().get(0)));
        // mit groupentry gilt dessen Name, nicht OldFragmentNumbers
        assertEquals("HL_GE", HtmlRenderer.techName(root.children().get(1)));

        String html = new HtmlRenderer(dir).render(root, 3, List.of());
        assertTrue(html.contains("<span class=\"lbl\">Tech-Name</span> <span class=\"val code\" title=\"aus OldFragmentNumbers\">"
                + "HL_KO_LE_TXK_SBU_WUNSCHSCHUTZ_TRIPLE</span>"), html);
        assertTrue(!html.contains("Groupentry"), "Bezeichnung überall Tech-Name");
    }

    @Test
    void reportsMissingTextblock() throws Exception {
        write("vorlage.cml", "<textblock id='1'><textblock textblockID='404'/></textblock>");

        TreeNode root = buildFrom("vorlage.cml", ScanOptions.defaults());

        assertEquals(TreeNode.Status.UNRESOLVED, root.children().get(0).status());
        assertEquals("404", root.children().get(0).via().value());
    }

    @Test
    void rendersEscapedHtml() throws Exception {
        write("a.cml", "<R id='A' description='&lt;script&gt;'/>");
        TreeNode root = buildFrom("a.cml", ScanOptions.anyValueAsReference());

        String html = new HtmlRenderer(dir).render(root, 1, List.of());
        assertTrue(html.contains("&lt;script&gt;"));
        assertTrue(!html.contains("<script>alert"));
        assertTrue(html.contains("a.cml"));
    }
}
