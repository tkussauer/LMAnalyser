package de.xmltree;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Eine eingelesene XML-Datei mit den Kennungen ihres Root-Elements und allen
 * Werten, die als Referenz auf eine andere Datei in Frage kommen, sowie ihrer Regel-Logik
 * und Meta-Angaben.
 */
public record XmlFile(Path path, String rootElement, String id, String description,
                      List<Candidate> candidates, List<LogicNode> logic, Map<String, String> meta,
                      String techName) {

    public XmlFile {
        meta = Collections.unmodifiableMap(new LinkedHashMap<>(meta));
    }

    /** Attribut am Root-Element, das den Tech-Namen eines Bausteins enthält. */
    public static final String TECH_NAME_ATTRIBUTE = "OldFragmentNumbers";

    /** Wert eines Meta-Eintrags ({@code <meta><generic><entry name="…" val="…"/>}), leer → {@code null}. */
    public String meta(String name) {
        String value = meta.get(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * Ein Wert aus der Datei (Attribut oder Elementtext), der eine Referenz sein kann.
     *
     * @param groupEntry {@code name} des umgebenden {@code <groupentry>}, sonst {@code null}
     */
    public record Candidate(String value, String source, String groupEntry) {

        public Candidate(String value, String source) {
            this(value, source, null);
        }
    }

    public String displayName() {
        return path.getFileName().toString();
    }
}
