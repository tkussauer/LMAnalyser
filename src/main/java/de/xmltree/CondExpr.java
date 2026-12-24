package de.xmltree;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Eine Bedingung als logische Struktur (UND, ODER, NICHT, Vergleich), um daraus die
 * Variablenkombinationen zu berechnen, unter denen sie zutrifft.
 */
sealed interface CondExpr {

    /** Höchstzahl an Kombinationen je Bedingung, damit sehr breite ODER-Ketten nicht explodieren. */
    int MAX_COMBINATIONS = 256;

    record And(List<CondExpr> parts) implements CondExpr {
    }

    record Or(List<CondExpr> parts) implements CondExpr {
    }

    record Not(CondExpr inner) implements CondExpr {
    }

    /** Vergleich {@code left op right}; {@code right} ist ein Literal oder ein Variablenname. */
    record Compare(String left, String op, String right, boolean rightIsVariable) implements CondExpr {
    }

    /** Nicht weiter zerlegbarer Ausdruck (Funktion, unbekanntes Element) als Text. */
    record Raw(String text) implements CondExpr {
    }

    /** Wahr (z. B. eine leere Bedingung). */
    record True() implements CondExpr {
    }

    /**
     * Ein Baustein einer Kombination: eine Variable mit Operator und Wert. {@code value} ist bei
     * {@code rightIsVariable} ein Variablenname, sonst das Literal ({@code ""} = leer).
     */
    record Literal(String variable, String op, String value, boolean rightIsVariable) {

        Literal negate() {
            return new Literal(variable, NEGATED.getOrDefault(op, "NICHT " + op), value, rightIsVariable);
        }

        /** Zellinhalt für die Testdaten-Tabelle, z. B. {@code BEIVERR}, {@code ≠ 1}, {@code leer}, {@code nicht leer}. */
        String cell() {
            String shown = rightIsVariable ? "${" + value + "}" : value.isEmpty() ? "leer" : value;
            return switch (op) {
                case "=" -> shown;
                case "≠" -> value.isEmpty() && !rightIsVariable ? "nicht leer" : "≠ " + shown;
                default -> op + " " + shown;
            };
        }

        @Override
        public String toString() {
            if (op.equals("WAHR")) {
                return variable;
            }
            if (op.equals("FALSCH")) {
                return "NICHT (" + variable + ")";
            }
            return variable + " " + op + " " + (rightIsVariable ? value : "\"" + value + "\"");
        }
    }

    Map<String, String> NEGATED = Map.of("=", "≠", "≠", "=", ">", "≤", "≤", ">", "<", "≥", "≥", "<",
            "WAHR", "FALSCH", "FALSCH", "WAHR");

    // ------------------------------------------------------------------ Einlesen

    /** Bedingung eines {@code <conditions>}-Blocks (alles außer then/else). */
    static CondExpr of(Element conditions) {
        List<Element> parts = new ArrayList<>();
        for (Element child : elements(conditions)) {
            String tag = ScanOptions.localName(child.getTagName());
            if (!tag.equals("then") && !tag.equals("else")) {
                parts.add(child);
            }
        }
        return sequence(parts);
    }

    /** Folge aus Operanden und {@code <and/>}/{@code <or/>}; UND bindet stärker als ODER. */
    private static CondExpr sequence(List<Element> elements) {
        List<CondExpr> orParts = new ArrayList<>();
        List<CondExpr> andParts = new ArrayList<>();
        for (Element element : elements) {
            String tag = ScanOptions.localName(element.getTagName());
            if (tag.equals("or")) {
                orParts.add(and(andParts));
                andParts = new ArrayList<>();
            } else if (!tag.equals("and")) {
                andParts.add(operand(element));
            }
        }
        orParts.add(and(andParts));
        return orParts.size() == 1 ? orParts.get(0) : new Or(orParts);
    }

    private static CondExpr and(List<CondExpr> parts) {
        if (parts.isEmpty()) {
            return new True();
        }
        return parts.size() == 1 ? parts.get(0) : new And(parts);
    }

    private static CondExpr operand(Element element) {
        String tag = ScanOptions.localName(element.getTagName());
        CondExpr result = switch (tag) {
            case "parenthesis" -> sequence(elements(element));
            case "condition" -> compare(element);
            default -> new Raw(LogicParser.expression(element));
        };
        return "true".equalsIgnoreCase(element.getAttribute("negation")) ? new Not(result) : result;
    }

    /** {@code <condition>}: Variable, Operator, Wert/Variable. */
    private static CondExpr compare(Element condition) {
        List<Element> parts = elements(condition);
        if (parts.size() == 3 && ScanOptions.localName(parts.get(0).getTagName()).equals("variable")) {
            String op = OPERATORS.get(ScanOptions.localName(parts.get(1).getTagName()));
            Element right = parts.get(2);
            String rightTag = ScanOptions.localName(right.getTagName());
            if (op != null && (rightTag.equals("conditionvalue") || rightTag.equals("const"))) {
                return new Compare(variable(parts.get(0)), op, right.getTextContent().replaceAll("\\s+", " ").trim(), false);
            }
            if (op != null && rightTag.equals("variable")) {
                return new Compare(variable(parts.get(0)), op, variable(right), true);
            }
        }
        // verschachtelte Strukturen in einer condition wie eine Folge behandeln
        if (parts.stream().anyMatch(e -> Set.of("and", "or", "parenthesis", "condition")
                .contains(ScanOptions.localName(e.getTagName())))) {
            return sequence(parts);
        }
        return new Raw(LogicParser.expression(condition));
    }

    Map<String, String> OPERATORS = Map.of("equalto", "=", "notequalto", "≠", "greaterthan", ">",
            "greaterthanorequalto", "≥", "lessthan", "<", "lessthanorequalto", "≤");

    private static String variable(Element variable) {
        String name = variable.getAttribute("name").trim();
        return name.isEmpty() ? variable.getAttribute("uname").trim() : name;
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

    // ------------------------------------------------------------------ Kombinationen (DNF)

    /**
     * Alle Kombinationen, unter denen der Ausdruck zutrifft (disjunktive Normalform). Widersprüchliche
     * Kombinationen (z. B. {@code a = 1} und {@code a ≠ 1}) entfallen; leere Liste = nie erfüllbar.
     */
    static List<List<Literal>> combinations(CondExpr expr) {
        List<List<Literal>> result = new ArrayList<>();
        for (List<Literal> combination : dnf(expr, false)) {
            List<Literal> cleaned = new ArrayList<>(new LinkedHashSet<>(combination));
            if (!contradictory(cleaned) && !result.contains(cleaned)) {
                result.add(cleaned);
            }
        }
        // Kombinationen, die eine andere enthalten, sind überflüssig (a=1 ODER (a=1 UND b=2) → a=1)
        result.removeIf(c -> result.stream().anyMatch(o -> o != c && o.size() < c.size() && c.containsAll(o)));
        return result;
    }

    private static List<List<Literal>> dnf(CondExpr expr, boolean negated) {
        if (expr instanceof Not not) {
            return dnf(not.inner(), !negated);
        }
        if (expr instanceof True) {
            return negated ? List.of() : List.of(List.of());
        }
        if (expr instanceof Compare c) {
            Literal literal = new Literal(c.left(), c.op(), c.right(), c.rightIsVariable());
            return List.of(List.of(negated ? literal.negate() : literal));
        }
        if (expr instanceof Raw raw) {
            return List.of(List.of(new Literal(raw.text(), negated ? "FALSCH" : "WAHR", "", false)));
        }
        // NICHT (a UND b) = NICHT a ODER NICHT b, NICHT (a ODER b) = NICHT a UND NICHT b
        boolean conjunction = (expr instanceof And) != negated;
        List<CondExpr> parts = expr instanceof And and ? and.parts() : ((Or) expr).parts();
        if (!conjunction) {
            List<List<Literal>> result = new ArrayList<>();
            for (CondExpr part : parts) {
                result.addAll(dnf(part, negated));
                if (result.size() > MAX_COMBINATIONS) {
                    return result.subList(0, MAX_COMBINATIONS);
                }
            }
            return result;
        }
        List<List<Literal>> result = List.of(List.of());
        for (CondExpr part : parts) {
            List<List<Literal>> next = new ArrayList<>();
            for (List<Literal> left : result) {
                for (List<Literal> right : dnf(part, negated)) {
                    List<Literal> merged = new ArrayList<>(left);
                    merged.addAll(right);
                    if (!contradictory(merged)) {
                        next.add(merged);
                    }
                    if (next.size() >= MAX_COMBINATIONS) {
                        break;
                    }
                }
            }
            result = next;
        }
        return result;
    }

    /** Widerspruch: gleiche Variable mit {@code = x} und {@code ≠ x}, oder mit zwei verschiedenen {@code =}-Werten. */
    private static boolean contradictory(List<Literal> literals) {
        for (Literal a : literals) {
            for (Literal b : literals) {
                if (a == b || !a.variable().equals(b.variable()) || a.rightIsVariable() || b.rightIsVariable()) {
                    continue;
                }
                if (a.op().equals("=") && b.op().equals("≠") && a.value().equals(b.value())) {
                    return true;
                }
                if (a.op().equals("=") && b.op().equals("=") && !a.value().equals(b.value())) {
                    return true;
                }
                if (a.op().equals("WAHR") && b.op().equals("FALSCH")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Lesbare Darstellung einer Kombination, z. B. {@code a = "1" UND b ≠ ""}. */
    static String describe(List<Literal> combination) {
        if (combination.isEmpty()) {
            return "immer";
        }
        return String.join(" UND ", combination.stream().map(Literal::toString).toList());
    }
}
