package assignment2;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.lucene.analysis.Analyzer;

// MuGI sparse expansion (Zhang et al. 2024): BM25 over concat(q x lambda, r1..rn), lambda = sum|r| / (|q| * beta).
// Repeating the query lambda times leaves it 1/(beta+1) of the term mass, so it is mixed in like RM3's interpolation.
public class Mugi {

    public static final float BETA = 4f;              // paper default; tune with "tune mugi"
    static final int MAX_REF_TERMS = 150;             // keeps the query well under Lucene's 1024-clause limit
    private static final String RESOURCE = "/mugi/refs.tsv";

    // topic number -> generated passages; empty if the file isn't on the classpath, so search falls back to the plain query
    public static Map<String, List<String>> load() throws IOException {
        Map<String, List<String>> refs = new HashMap<>();
        try (InputStream in = Mugi.class.getResourceAsStream(RESOURCE)) {
            if (in == null) return refs;
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                String[] cols = line.split("\t", 3);
                if (cols.length == 3 && !cols[2].isBlank()) {
                    refs.computeIfAbsent(cols[0].trim(), k -> new ArrayList<>()).add(cols[2]);
                }
            }
        }
        return refs;
    }

    static Map<String, Float> expand(Map<String, Float> query, List<String> refs, Analyzer analyzer, float beta) throws IOException {
        if (refs == null || refs.isEmpty() || beta <= 0) return query;

        Map<String, Float> counts = new HashMap<>();
        for (String ref : refs) {
            for (String term : SearchEngine.analyze(analyzer, ref)) counts.merge(term, 1f, Float::sum);
        }
        if (counts.isEmpty()) return query;

        Map<String, Float> top = new LinkedHashMap<>();
        counts.entrySet().stream()
            .sorted(Map.Entry.<String, Float>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
            .limit(MAX_REF_TERMS)
            .forEach(e -> top.put(e.getKey(), e.getValue()));
        Map<String, Float> refModel = QueryBuilder.normalise(top);

        float queryShare = 1f / (beta + 1f);
        Map<String, Float> expanded = new LinkedHashMap<>();
        query.forEach((t, w) -> expanded.merge(t, queryShare * w, Float::sum));
        refModel.forEach((t, w) -> expanded.merge(t, (1 - queryShare) * w, Float::sum));
        return expanded;
    }
}