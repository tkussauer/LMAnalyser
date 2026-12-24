package de.xmltree;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Führt Bedingungen über berechnete Variablen auf die Eingabedaten zurück. Aus
 * {@code VAR = "*"} wird „eine der Zuweisungen, die {@code *} setzt, greift“, aus {@code VAR ≠ "*"}
 * deren Verneinung; {@code VAR = ""} (leer) gilt zusätzlich, wenn keine Zuweisung mit einem nicht
 * leeren Wert greift. Rekursiv, mit Schutz vor Zyklen.
 */
final class VariableResolver {

    /** Ergebnis: aufgelöste Bedingung und welche Variablen ersetzt bzw. nicht auflösbar waren. */
    record Resolution(CondExpr condition, Set<String> resolved, Set<String> unresolved) {
    }

    private static final CondExpr FALSE = new CondExpr.Not(new CondExpr.True());

    private final Map<String, List<VariantAnalyzer.Assignment>> assignments;

    VariableResolver(Map<String, List<VariantAnalyzer.Assignment>> assignments) {
        this.assignments = assignments;
    }

    Resolution resolve(CondExpr condition) {
        Set<String> resolved = new LinkedHashSet<>();
        Set<String> unresolved = new LinkedHashSet<>();
        CondExpr result = resolve(condition, new HashSet<>(), resolved, unresolved);
        return new Resolution(result, resolved, unresolved);
    }

    private CondExpr resolve(CondExpr expr, Set<String> visiting, Set<String> resolved, Set<String> unresolved) {
        if (expr instanceof CondExpr.And and) {
            return new CondExpr.And(each(and.parts(), visiting, resolved, unresolved));
        }
        if (expr instanceof CondExpr.Or or) {
            return new CondExpr.Or(each(or.parts(), visiting, resolved, unresolved));
        }
        if (expr instanceof CondExpr.Not not) {
            return new CondExpr.Not(resolve(not.inner(), visiting, resolved, unresolved));
        }
        if (!(expr instanceof CondExpr.Compare compare) || compare.rightIsVariable()) {
            return expr;
        }
        String variable = compare.left();
        List<VariantAnalyzer.Assignment> list = assignments.get(variable);
        if (list == null) {
            return expr;
        }
        boolean equality = compare.op().equals("=") || compare.op().equals("≠");
        if (!equality || visiting.contains(variable) || list.stream().anyMatch(a -> a.value() == null)) {
            // Ausdruck zugewiesen (LOOKUP, andere Variable …), Vergleich mit < >, oder Zyklus
            unresolved.add(variable);
            return expr;
        }
        Set<String> nested = new HashSet<>(visiting);
        nested.add(variable);
        CondExpr equals = equalsValue(list, compare.right());
        CondExpr replaced = compare.op().equals("=") ? equals : new CondExpr.Not(equals);
        resolved.add(variable);
        return resolve(replaced, nested, resolved, unresolved);
    }

    /** Bedingung dafür, dass die Variable den Wert {@code value} hat. */
    private static CondExpr equalsValue(List<VariantAnalyzer.Assignment> list, String value) {
        List<CondExpr> setsValue = new ArrayList<>();
        List<CondExpr> setsOther = new ArrayList<>();
        for (VariantAnalyzer.Assignment assignment : list) {
            (assignment.value().equals(value) ? setsValue : setsOther).add(assignment.condition());
        }
        CondExpr any = or(setsValue);
        if (!value.isEmpty()) {
            return any;
        }
        // leer: eine Zuweisung setzt leer, oder keine Zuweisung mit nicht leerem Wert greift
        List<CondExpr> none = new ArrayList<>();
        setsOther.forEach(c -> none.add(new CondExpr.Not(c)));
        CondExpr noneApplies = none.isEmpty() ? new CondExpr.True() : none.size() == 1 ? none.get(0) : new CondExpr.And(none);
        return setsValue.isEmpty() ? noneApplies : new CondExpr.Or(List.of(any, noneApplies));
    }

    private static CondExpr or(List<CondExpr> parts) {
        if (parts.isEmpty()) {
            return FALSE;
        }
        return parts.size() == 1 ? parts.get(0) : new CondExpr.Or(parts);
    }

    private List<CondExpr> each(List<CondExpr> parts, Set<String> visiting, Set<String> resolved, Set<String> unresolved) {
        List<CondExpr> result = new ArrayList<>();
        for (CondExpr part : parts) {
            result.add(resolve(part, visiting, resolved, unresolved));
        }
        return result;
    }
}
