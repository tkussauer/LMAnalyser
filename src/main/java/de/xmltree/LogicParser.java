package de.xmltree;

import org.w3c.dom.Comment;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.w3c.dom.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Übersetzt die Regel-Elemente eines Bausteins ({@code set}, {@code conditions},
 * {@code iteration}, …) in eine lesbare Struktur aus {@link LogicNode}s.
 */
final class LogicParser {

    private static final Map<String, String> OPERATORS = Map.ofEntries(
            Map.entry("equalto", "="),
            Map.entry("notequalto", "≠"),
            Map.entry("greaterthan", ">"),
            Map.entry("greaterthanorequalto", "≥"),
            Map.entry("greaterorequal", "≥"),
            Map.entry("lessthan", "<"),
            Map.entry("lessthanorequalto", "≤"),
            Map.entry("lessorequal", "≤"),
            Map.entry("and", "UND"),
            Map.entry("or", "ODER"),
            Map.entry("not", "NICHT"),
            Map.entry("contains", "enthält"),
            Map.entry("startswith", "beginnt mit"),
            Map.entry("endswith", "endet mit"),
            Map.entry("plus", "+"),
            Map.entry("minus", "−"));

    /** {@code ＜textruleobject callId=110 description=… executionStrategy=…＞} (auch mit normalen spitzen Klammern). */
    private static final Pattern RULE_COMMENT = Pattern.compile(
            "[＜<]\\s*(text(?:multiple)?ruleobject)\\s+(.*?)[＞>]?\\s*$", Pattern.DOTALL);
    private static final Pattern RULE_ATTRIBUTE = Pattern.compile("(\\w+)=(.*?)(?=\\s+\\w+=|$)", Pattern.DOTALL);
    private static final Pattern CALL_MARKER = Pattern.compile("(?i)\\s*(END\\s+)?call\\s+\\d+\\s*");
    /** Steuerkommentare des Editors, z. B. „DOPiX logic keyword: ignore“. */
    private static final Pattern IGNORED_COMMENT = Pattern.compile(
            "(?is)\\s*(DOPiX logic keyword:.*|DCF content (START|END)\\s*|ELSE CONDITION\\s*)");

    private LogicParser() {
    }

    /** Liest die Logik unterhalb des Root-Elements. */
    static List<LogicNode> parse(Element root) {
        return children(root);
    }

    private static List<LogicNode> children(Node parent) {
        List<LogicNode> result = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element element) {
                LogicNode parsed = element(element);
                if (parsed != null) {
                    result.add(parsed);
                }
            } else if (node instanceof Comment comment) {
                LogicNode label = comment(comment.getData());
                if (label != null) {
                    result.add(label);
                }
            } else if (node instanceof Text text && !text.getData().isBlank()) {
                result.add(LogicNode.leaf(LogicNode.Kind.TEXT, normalize(text.getData()), null));
            }
        }
        return result;
    }

    private static LogicNode element(Element element) {
        String tag = local(element.getTagName());
        switch (tag) {
            case "set": {
                List<Element> parts = elements(element);
                if (parts.size() >= 2 && OPERATORS.containsKey(local(parts.get(1).getTagName()))) {
                    String target = expression(parts.get(0));
                    String value = sequence(parts.subList(2, parts.size()));
                    return LogicNode.leaf(LogicNode.Kind.SET, target, value.isEmpty() ? "\"\"" : value);
                }
                return LogicNode.leaf(LogicNode.Kind.SET, sequence(parts), null);
            }
            case "conditions": {
                List<LogicNode> body = new ArrayList<>();
                for (Element child : elements(element)) {
                    String childTag = local(child.getTagName());
                    if (childTag.equals("then")) {
                        body.addAll(children(child));
                    } else if (childTag.equals("else")) {
                        body.add(new LogicNode(LogicNode.Kind.ELSE, "SONST", null, children(child)));
                    }
                }
                // detail "SONST" kennzeichnet den Else-Zweig (<!-- ELSE CONDITION -->)
                return new LogicNode(LogicNode.Kind.IF, condition(element), isElseBlock(element) ? "SONST" : null, body);
            }
            case "extendedlogic": {
                List<String> info = new ArrayList<>();
                for (String attribute : List.of("name", "description", "type")) {
                    String value = element.getAttribute(attribute).trim();
                    if (!value.isEmpty()) {
                        info.add(value);
                    }
                }
                // weitere Attribute (ohne die schon im Titel stehenden) als Zusatz
                StringBuilder other = new StringBuilder();
                NamedNodeMap attrs = element.getAttributes();
                for (int i = 0; i < attrs.getLength(); i++) {
                    Node attr = attrs.item(i);
                    if (!Set.of("name", "description", "type").contains(local(attr.getNodeName()))) {
                        other.append(' ').append(attr.getNodeName()).append("=\"").append(attr.getNodeValue()).append('"');
                    }
                }
                return new LogicNode(LogicNode.Kind.EXTENDED, String.join(" · ", info),
                        other.length() == 0 ? null : other.toString().trim(), children(element));
            }
            case "meta":
                // Verwaltungsdaten (Autor, Version, Gültigkeit …) gehören nicht zur Logik
                return null;
            case "iteration": {
                String description = element.getAttribute("description");
                return new LogicNode(LogicNode.Kind.ITERATION, element.getAttribute("name"),
                        description.isBlank() || description.equalsIgnoreCase("repeat") ? null : description,
                        children(element));
            }
            case "textblock": {
                String id = element.getAttribute("textblockID");
                if (!id.isBlank()) {
                    return LogicNode.leaf(LogicNode.Kind.REF, id.trim(), null);
                }
                break;
            }
            case "group":
                return new LogicNode(LogicNode.Kind.GROUP, element.getAttribute("description"), null, children(element));
            case "groupentry": {
                List<String> flags = new ArrayList<>();
                if ("true".equalsIgnoreCase(element.getAttribute("selected"))) {
                    flags.add("vorausgewählt");
                }
                if ("true".equalsIgnoreCase(element.getAttribute("optional"))) {
                    flags.add("optional");
                }
                String description = element.getAttribute("description");
                String detail = description + (flags.isEmpty() ? "" : " (" + String.join(", ", flags) + ")");
                return new LogicNode(LogicNode.Kind.ENTRY, element.getAttribute("name"),
                        detail.isBlank() ? null : detail.trim(), children(element));
            }
            default:
                break;
        }
        // Reiner Inhalt (DCF-Content wie Tabellen und Absätze) → eine Textzeile mit ${Variablen};
        // leere Elemente (z. B. <p/>, <colgroup>) entfallen
        if (!containsLogic(element)) {
            String text = normalize(contentText(element));
            return text.isEmpty() ? null : LogicNode.leaf(LogicNode.Kind.CONTENT, text, element.getTagName());
        }
        List<LogicNode> children = children(element);
        String title = "<" + element.getTagName() + ">";
        if (children.size() == 1 && children.get(0).kind() == LogicNode.Kind.TEXT) {
            return LogicNode.leaf(LogicNode.Kind.ELEMENT, title, children.get(0).title());
        }
        return new LogicNode(LogicNode.Kind.ELEMENT, title, null, children);
    }

    private static final java.util.Set<String> LOGIC_TAGS = java.util.Set.of(
            "conditions", "set", "iteration", "extendedlogic", "group", "groupentry", "textblock");

    /** Enthält das Element (oder ein Nachfahre) Logik oder Bausteinverweise? */
    private static boolean containsLogic(Element element) {
        for (Element child : elements(element)) {
            if (LOGIC_TAGS.contains(local(child.getTagName())) || containsLogic(child)) {
                return true;
            }
        }
        return false;
    }

    /** Text eines Inhaltselements; Variablen erscheinen als ${name}. */
    private static String contentText(Node node) {
        StringBuilder out = new StringBuilder();
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Text text) {
                out.append(text.getData());
            } else if (child instanceof Element e) {
                String tag = local(e.getTagName());
                if (tag.equals("variable")) {
                    String name = e.getAttribute("name");
                    out.append("${").append(name.isBlank() ? e.getAttribute("uname") : name).append('}');
                } else if (!tag.equals("meta")) {
                    boolean block = Set.of("p", "tr", "li", "br", "div", "table").contains(tag);
                    out.append(block ? " " : "").append(contentText(e)).append(block ? " " : "");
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

    /** Regel-Kommentare werden zu Überschriften, „call 110“/„END call 110“ entfallen. */
    static LogicNode comment(String data) {
        if (CALL_MARKER.matcher(data).matches() || IGNORED_COMMENT.matcher(data).matches()) {
            return null;
        }
        Matcher rule = RULE_COMMENT.matcher(data.trim());
        if (rule.matches()) {
            String callId = null;
            String description = null;
            String reference = null;
            Matcher attribute = RULE_ATTRIBUTE.matcher(rule.group(2).trim());
            while (attribute.find()) {
                String value = attribute.group(2).trim();
                switch (attribute.group(1).toLowerCase(Locale.ROOT)) {
                    case "callid" -> callId = value;
                    case "description" -> description = value;
                    case "tforeference" -> reference = value;
                    default -> { }
                }
            }
            String kind = rule.group(1).toLowerCase(Locale.ROOT).contains("multiple") ? "Regelgruppe" : "Regel";
            String title = kind + (callId != null ? " " + callId : "") + (description != null ? " · " + description : "");
            return LogicNode.leaf(LogicNode.Kind.LABEL, title, reference != null ? "für " + reference : null);
        }
        String text = normalize(data);
        return text.isEmpty() ? null : LogicNode.leaf(LogicNode.Kind.LABEL, text, null);
    }

    /** Die Bedingung eines {@code <conditions>}-Elements, also alles außer {@code <then>}/{@code <else>}. */
    static String condition(Element conditions) {
        List<Element> parts = new ArrayList<>();
        for (Element child : elements(conditions)) {
            String tag = local(child.getTagName());
            if (!tag.equals("then") && !tag.equals("else")) {
                parts.add(child);
            }
        }
        return sequence(parts);
    }

    /** Formatiert ein Ausdruckselement, z. B. eine Variable, einen Wert oder eine Funktion. */
    static String expression(Element element) {
        String result = plainExpression(element);
        // negation="true" (z. B. bei der ELSE CONDITION) gehört zur Bedingung und muss sichtbar sein
        return "true".equalsIgnoreCase(element.getAttribute("negation")) ? "NICHT (" + result + ")" : result;
    }

    private static String plainExpression(Element element) {
        String tag = local(element.getTagName());
        String operator = OPERATORS.get(tag);
        if (operator != null && elements(element).isEmpty()) {
            return operator;
        }
        switch (tag) {
            case "variable": {
                String name = element.getAttribute("name");
                return name.isBlank() ? element.getAttribute("uname") : name;
            }
            case "conditionvalue":
                return "\"" + normalize(element.getTextContent()) + "\"";
            case "const":
                return normalize(element.getTextContent());
            case "function":
                return element.getAttribute("name") + "(" + String.join(", ",
                        elements(element).stream().map(LogicParser::expression).toList()) + ")";
            case "cmd": {
                String orig = element.getAttribute("orig");
                String body = orig.isBlank() ? sequence(elements(element)) : orig.replace("&", "");
                return element.getAttribute("name") + "(" + normalize(body) + ")";
            }
            case "parenthesis":
                return "(" + sequence(elements(element)) + ")";
            case "condition":
                return sequence(elements(element));
            default: {
                List<Element> children = elements(element);
                if (children.isEmpty()) {
                    String text = normalize(element.getTextContent());
                    return text.isEmpty() ? element.getTagName() : element.getTagName() + "(" + text + ")";
                }
                return element.getTagName() + "(" + sequence(children) + ")";
            }
        }
    }

    private static String sequence(List<Element> elements) {
        return String.join(" ", elements.stream().map(LogicParser::expression).toList());
    }

    private static List<Element> elements(Element parent) {
        List<Element> result = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            if (nodes.item(i) instanceof Element child) {
                result.add(child);
            }
        }
        return result;
    }

    private static String attributes(Element element) {
        StringBuilder out = new StringBuilder();
        NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Node attr = attributes.item(i);
            out.append(' ').append(attr.getNodeName()).append("=\"").append(attr.getNodeValue()).append('"');
        }
        return out.toString();
    }

    private static String local(String name) {
        int colon = name.indexOf(':');
        return (colon >= 0 ? name.substring(colon + 1) : name).toLowerCase(Locale.ROOT);
    }

    private static String normalize(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }
}
