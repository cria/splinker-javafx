package br.org.cria.splinkerapp.parsers;

import br.org.cria.splinkerapp.utils.StringStandards;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

public final class SourceNames {
    private SourceNames() {}

    // Reserve every source name before assigning suffixes, including names like "id_1".
    public static List<String> unique(List<String> normalized) {
        var reserved = new HashSet<>(normalized);
        var counts = new HashMap<String, Integer>();
        var nextSuffix = new HashMap<String, Integer>();
        normalized.forEach(name -> counts.merge(name, 1, Integer::sum));
        var result = new ArrayList<String>(normalized.size());
        for (var name : normalized) {
            if (counts.get(name) == 1) {
                result.add(name);
                continue;
            }
            int suffix = nextSuffix.getOrDefault(name, 1);
            String candidate;
            do {
                candidate = name + "_" + suffix++;
            } while (!reserved.add(candidate));
            nextSuffix.put(name, suffix);
            result.add(candidate);
        }
        return result;
    }

    record Column(int index, String sqlName) {}

    static List<Column> columns(List<String> headers) {
        var indexes = new ArrayList<Integer>();
        var names = new ArrayList<String>();
        for (int i = 0; i < headers.size(); i++) {
            String header = headers.get(i);
            if (header != null && !header.isBlank()) {
                indexes.add(i);
                names.add(StringStandards.normalizeString(header));
            }
        }
        var resolved = unique(names);
        var columns = new ArrayList<Column>();
        for (int i = 0; i < resolved.size(); i++) {
            columns.add(new Column(indexes.get(i), "`" + resolved.get(i) + "`"));
        }
        return columns;
    }
}
