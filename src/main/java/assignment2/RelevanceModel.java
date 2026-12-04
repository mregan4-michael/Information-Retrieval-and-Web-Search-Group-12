package assignment2;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;

// RM3 pseudo-relevance feedback (Lavrenko & Croft 2001, Abdul-Jaleel et al. 2004)
public class RelevanceModel {

    private static final int MAX_TOKENS = 5000;     // long FR94 documents would otherwise dominate the analysis time
    private static final double MAX_DF = 0.1;      // words in more than 10% of documents carry little topical evidence

    static Map<String, Float> expand(Map<String, Float> query, Query firstPass, IndexSearcher searcher, Analyzer analyzer, SearchEngine.Settings settings) throws IOException {
        return expand(query, searcher.search(firstPass, settings.fbDocs()).scoreDocs, searcher, analyzer, settings);
    }

    // Same, but with the feedback docs already picked (the shared feedback from the fused first pass)
    static Map<String, Float> expand(Map<String, Float> query, ScoreDoc[] top, IndexSearcher searcher, Analyzer analyzer, SearchEngine.Settings settings) throws IOException {
        if (top.length == 0) return query;

        double totalScore = 0;
        for (ScoreDoc hit : top) totalScore += hit.score;

        // RM1: P(w|R) = sum over feedback docs of P(d|q) * tf(w,d) / |d|
        Map<String, Double> rm1 = new HashMap<>();
        Map<String, Integer> docCount = new HashMap<>();     // how many feedback docs each word shows up in
        double coverage = 0;
        for (ScoreDoc hit : top) {
            Document doc = searcher.storedFields().document(hit.doc);
            List<String> tokens = SearchEngine.analyze(analyzer, doc.get("title") + " " + doc.get("body"));
            if (tokens.size() > MAX_TOKENS) tokens = tokens.subList(0, MAX_TOKENS);
            if (tokens.isEmpty()) continue;

            Map<String, Integer> tf = new HashMap<>();
            for (String token : tokens) tf.merge(token, 1, Integer::sum);

            double docWeight = hit.score / totalScore;
            for (Map.Entry<String, Integer> e : tf.entrySet()) {
                rm1.merge(e.getKey(), docWeight * e.getValue() / tokens.size(), Double::sum);
                docCount.merge(e.getKey(), 1, Integer::sum);
            }

            int matched = 0;
            for (String term : query.keySet()) if (tf.containsKey(term)) matched++;
            coverage += (double) matched / query.size();
        }

        // Selective feedback from CA1: only expand when the feedback docs actually cover the query
        coverage /= top.length;
        if (coverage < settings.gate()) return query;

        int numDocs = searcher.getIndexReader().numDocs();

        // Words that show up all over the collection would otherwise fill the expansion, so weight each by its idf
        for (Map.Entry<String, Double> e : rm1.entrySet()) {
            int df = searcher.getIndexReader().docFreq(new Term("body", e.getKey()));
            e.setValue(e.getValue() * Math.log((double) numDocs / Math.max(df, 1)));
        }

        Map<String, Float> feedback = new LinkedHashMap<>();
        List<Map.Entry<String, Double>> ranked = rm1.entrySet().stream()
            .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
            .toList();
        for (Map.Entry<String, Double> e : ranked) {
            if (feedback.size() >= settings.fbTerms()) break;
            if (docCount.get(e.getKey()) < settings.minDocs()) continue;     // a word from a single doc is often that doc's own topic
            if (!useful(e.getKey(), searcher, numDocs)) continue;
            feedback.put(e.getKey(), e.getValue().floatValue());
        }
        feedback = QueryBuilder.normalise(feedback);

        // RM3: lambda * original query + (1 - lambda) * feedback model
        Map<String, Float> expanded = new LinkedHashMap<>();
        for (Map.Entry<String, Float> e : query.entrySet()) {
            expanded.merge(e.getKey(), settings.lambda() * e.getValue(), Float::sum);
        }
        for (Map.Entry<String, Float> e : feedback.entrySet()) {
            expanded.merge(e.getKey(), (1 - settings.lambda()) * e.getValue(), Float::sum);
        }
        return expanded;
    }

    private static boolean useful(String term, IndexSearcher searcher, int numDocs) throws IOException {
        if (term.length() < 2 || term.matches("[0-9.,]+")) return false;
        return searcher.getIndexReader().docFreq(new Term("body", term)) < MAX_DF * numDocs;
    }
}
