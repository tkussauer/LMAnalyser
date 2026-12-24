package de.xmltree;

import org.w3c.dom.Comment;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.Text;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilder;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/**
 * Ermittelt die Anzeige-Varianten eines Bausteins: jeden Zweig einer Bedingung, der Inhalt anzeigt
 * (DCF-Content, eingebundene Bausteine), mit der vollständigen Bedingung inklusive umschließender
 * Bedingungen und Else-Zweige – daraus ergeben sich die Variablenkombinationen, die gesetzt werden müssen.
 */
final class VariantAnalyzer {

    /**
     * Eine Anzeige-Variante.
     *
     * @param baustein     Baustein, in dem die Regel steht
     * @param display      was angezeigt wird (Text mit ${Variablen}, eingebundene Bausteine)
     * @param condition    vollständige Bedingung
     * @param loop         umschließende Schleife oder {@code null}
     * @param combinations Variablenkombinationen, unter denen die Variante erscheint
     */
    record Variant(XmlFile baustein, List<String> display, CondExpr condition, String loop,
                   List<List<CondExpr.Literal>> combinations) {
    }

    private static final Set<String> LOGIC_ONLY = Set.of("set", "conditions", "meta", "variable");

    private final DocumentBuilder builder = XmlScanner.newSecureBuilder();
    private final Function<String, List<XmlFile>> lookup;

    VariantAnalyzer(Function<String, List<XmlFile>> lookup) {
        this.lookup = lookup;
    }

    /**
     * @param variants Anzeige-Varianten des Bausteins
     * @param assigned Variablen, die der Baustein per {@code <set>} berechnet
     */
    record Result(List<Variant> variants, Set<String> assigned) {
    }

    Result analyze(XmlFile file) throws IOException, SAXException {
        Element root = builder.parse(file.path().toFile()).getDocumentElement();
        builder.reset();
        List<Variant> out = new ArrayList<>();
        process(root, List.of(), null, file, out);
        Set<String> assigned = new java.util.LinkedHashSet<>();
        collectAssigned(root, assigned);
        return new Result(out, assigned);
    }

    private static void collectAssigned(Element element, Set<String> out) {
        if (local(element).equals("set")) {
            List<Element> parts = elements(element);
            if (!parts.isEmpty() && local(parts.get(0)).equals("variable")) {
                String name = parts.get(0).getAttribute("name").trim();
                out.add(name.isEmpty() ? parts.get(0).getAttribute("uname").trim() : name);
            }
            return;
        }
        for (Element child : elements(element)) {
            collectAssigned(child, out);
        }
    }

    private void process(Element parent, List<CondExpr> context, String loop, XmlFile file, List<Variant> out) {
        List<Element> chain = new ArrayList<>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element element)) {
                continue;
            }
            String tag = local(element);
            if (tag.equals("conditions")) {
                chain.add(element);
                continue;
            }
            flush(chain, context, loop, file, out);
            switch (tag) {
                case "meta", "set", "variable" -> { }
                case "iteration" -> process(element, context, element.getAttribute("name"), file, out);
                default -> process(element, context, loop, file, out);
            }
        }
        flush(chain, context, loop, file, out);
    }

    /**
     * Jeder conditions-Block gilt mit seiner eigenen Bedingung, so wie sie im XML steht – der Block
     * „ELSE CONDITION“ bringt seine verneinte Bedingung selbst mit ({@code negation="true"}). Nur ein
     * {@code <else>}-Element ohne eigene Bedingung gilt als Verneinung der Bedingung seines Blocks.
     */
    private void flush(List<Element> chain, List<CondExpr> context, String loop, XmlFile file, List<Variant> out) {
        for (Element conditions : chain) {
            CondExpr own = CondExpr.of(conditions);
            handle(own, child(conditions, "then"), context, loop, file, out);
            Element otherwise = child(conditions, "else");
            if (otherwise != null) {
                handle(new CondExpr.Not(own), otherwise, context, loop, file, out);
            }
        }
        chain.clear();
    }

    private void handle(CondExpr own, Element body, List<CondExpr> context, String loop, XmlFile file, List<Variant> out) {
        if (body == null) {
            return;
        }
        List<CondExpr> parts = new ArrayList<>(context);
        parts.add(own);
        CondExpr full = parts.size() == 1 ? parts.get(0) : new CondExpr.And(parts);
        List<String> shown = new ArrayList<>();
        for (Element element : elements(body)) {
            if (!LOGIC_ONLY.contains(local(element))) {
                shown.addAll(display(element, false));
            }
        }
        if (!shown.isEmpty()) {
            out.add(new Variant(file, shown, full, loop, CondExpr.combinations(full)));
        }
        process(body, List.of(full), loop, file, out);
    }

    /** Anzeige-Inhalt eines Elements als lesbare Zeilen. */
    private List<String> display(Element element, boolean inEntry) {
        List<String> lines = new ArrayList<>();
        String tag = local(element);
        switch (tag) {
            case "textblock" -> {
                String id = element.getAttribute("textblockID").trim();
                if (!id.isEmpty()) {
                    lines.add("Baustein " + id + describe(id, inEntry));
                    return lines;
                }
            }
            case "group" -> {
                for (Element child : elements(element)) {
                    lines.addAll(display(child, false));
                }
                return lines;
            }
            case "groupentry" -> {
                String name = element.getAttribute("name").trim();
                for (Element child : elements(element)) {
                    for (String line : display(child, true)) {
                        lines.add(line.startsWith("Baustein ") && !name.isEmpty() ? line + " · Tech-Name " + name : line);
                    }
                }
                return lines;
            }
            default -> { }
        }
        String text = contentText(element).replaceAll("\\s+", " ").trim();
        if (!text.isEmpty()) {
            lines.add(text);
        }
        return lines;
    }

    private String describe(String id, boolean inEntry) {
        List<XmlFile> targets = lookup.apply(id);
        if (targets.isEmpty()) {
            return " (nicht gefunden)";
        }
        XmlFile target = targets.get(0);
        String result = target.description() != null ? " – " + target.description() : "";
        if (!inEntry && targets.size() == 1 && target.techName() != null) {
            result += " · Tech-Name " + target.techName();
        }
        return result;
    }

    private static String contentText(Node node) {
        StringBuilder out = new StringBuilder();
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Text text) {
                out.append(text.getData());
            } else if (child instanceof Element element) {
                String tag = local(element);
                if (tag.equals("variable")) {
                    String name = element.getAttribute("name").trim();
                    out.append("${").append(name.isEmpty() ? element.getAttribute("uname").trim() : name).append('}');
                } else if (!LOGIC_ONLY.contains(tag)) {
                    boolean block = Set.of("p", "tr", "li", "br", "div", "table").contains(tag);
                    out.append(block ? " " : "").append(contentText(element)).append(block ? " " : "");
                }
            }
        }
        return out.toString();
    }

    private static boolean isElseBlock(Element conditions) {
        for (Node child = conditions.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Comment comment && comment.getData().toUpperCase(Locale.ROOT).contains("ELSE")) {
                return true;
            }
            if (child instanceof Element) {
                return false;
            }
        }
        return false;
    }

    private static Element child(Element parent, String tag) {
        for (Element child : elements(parent)) {
            if (local(child).equals(tag)) {
                return child;
            }
        }
        return null;
    }

    private static List<Element> elements(Element parent) {
        List<Element> result = new ArrayList<>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element) {
                result.add(element);
            }
        }
        return result;
    }

    private static String local(Element element) {
        return ScanOptions.localName(element.getTagName());
    }
}
