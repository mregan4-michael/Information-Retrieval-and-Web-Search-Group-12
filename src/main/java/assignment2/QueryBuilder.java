package assignment2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.index.Term;
import org.apache.lucene.queries.spans.SpanNearQuery;
import org.apache.lucene.queries.spans.SpanQuery;
import org.apache.lucene.queries.spans.SpanTermQuery;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.sandbox.search.CombinedFieldQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.util.BytesRef;

public class QueryBuilder {

    // Words about what a relevant doc looks like, not about the topic, so they're just noise in a query
    static final Set<String> FILLER = Set.of(
        "document", "documents", "relevant", "identify", "discuss", "describe",
        "mention", "information", "find", "report", "reports", "item", "items",
        "include", "including", "specific", "particular", "considered",
        "what", "which", "how", "also", "must", "any", "contain", "provide", "discussion",
        "discussions", "describing", "pertaining", "instances", "actual", "deemed", "interest",
        "focus", "may", "would", "should", "etc", "eg", "ie"
    );

    private static final Pattern SENTENCE = Pattern.compile("[.;]");
    private static final Pattern NEGATIVE = Pattern.compile("(?i)\\bnot\\b.*\\b(relevant|of interest)\\b|irrelevant|non-?relevant");

    // Where a negative sentence can turn positive: "X is not relevant unless Y", "X is relevant, but Y is not relevant"
    private static final Pattern CLAUSE = Pattern.compile("(?i)(?=\\bunless\\b)|(?=\\bexcept (?:when|if|where)\\b)|,\\s*but\\b|\\bhowever\\b,?");

    // Term -> weight from the title, description and the useful bits of the narrative (weights add up to 1)
    static Map<String, Float> termWeights(Topic topic, Analyzer analyzer, SearchEngine.Settings settings) throws IOException {
        Map<String, Float> weights = new LinkedHashMap<>();
        add(weights, analyzer, topic.title(), settings.titleWeight());
        add(weights, analyzer, removeFiller(topic.description()), settings.descWeight());
        add(weights, analyzer, removeFiller(relevantNarrative(topic.narrative(), settings.clauses())), settings.narrWeight());
        return normalise(weights);
    }

    // Sentences saying what's not relevant would just pull those docs up, so we drop them
    static String relevantNarrative(String narrative) {
        StringBuilder sb = new StringBuilder();
        for (String sentence : SENTENCE.split(narrative)) {
            if (!NEGATIVE.matcher(sentence).find()) sb.append(sentence).append(' ');
        }
        return sb.toString().trim();
    }

    // With clauses on, only the negative clause of a sentence is dropped, so its exception or positive half still counts
    static String relevantNarrative(String narrative, boolean clauses) {
        if (!clauses) return relevantNarrative(narrative);
        StringBuilder sb = new StringBuilder();
        for (String sentence : SENTENCE.split(narrative)) {
            String[] parts = NEGATIVE.matcher(sentence).find() ? CLAUSE.split(sentence) : new String[]{sentence};
            for (String part : parts) {
                if (!NEGATIVE.matcher(part).find()) sb.append(part).append(' ');
            }
        }
        return sb.toString().trim();
    }

    // Neighbouring words of the title and description ("peace talks", "automobile tires") for the proximity clauses
    static List<String[]> pairs(Topic topic, Analyzer analyzer, SearchEngine.Settings settings) throws IOException {
        List<String[]> pairs = new ArrayList<>();
        if (settings.proximity() <= 0) return pairs;
        for (String text : new String[]{topic.title(), removeFiller(topic.description())}) {
            List<String> words = SearchEngine.analyze(analyzer, text);
            for (int i = 0; i + 1 < words.size(); i++) {
                if (!words.get(i).equals(words.get(i + 1))) pairs.add(new String[]{words.get(i), words.get(i + 1)});
            }
        }
        return pairs;
    }

    // Term query plus a small bonus when a pair shows up as a phrase (one word gap allowed) or within 8 words,
    // like the ordered and unordered windows of the sequential dependence model (Metzler & Croft 2005)
    static Query toQuery(Map<String, Float> weights, List<String[]> pairs, SearchEngine.Settings settings) {
        Query terms = toQuery(weights, settings);
        if (pairs.isEmpty()) return terms;
        float each = settings.proximity() / pairs.size();
        BooleanQuery.Builder builder = new BooleanQuery.Builder();
        builder.add(new BoostQuery(terms, 1 - 2 * settings.proximity()), BooleanClause.Occur.SHOULD);
        for (String[] pair : pairs) {
            SpanQuery[] words = {new SpanTermQuery(new Term("body", pair[0])), new SpanTermQuery(new Term("body", pair[1]))};
            builder.add(new BoostQuery(new SpanNearQuery(words, 1, true), each), BooleanClause.Occur.SHOULD);
            builder.add(new BoostQuery(new SpanNearQuery(words, 6, false), each), BooleanClause.Occur.SHOULD);
        }
        return builder.build();
    }

    static Query toQuery(Map<String, Float> weights, SearchEngine.Settings settings) {
        BooleanQuery.Builder builder = new BooleanQuery.Builder();
        for (Map.Entry<String, Float> e : weights.entrySet()) {
            if (settings.combinedFields()) {
                // BM25F: title and body counts get merged before saturation kicks in
                Query combined = new CombinedFieldQuery.Builder()
                    .addTerm(new BytesRef(e.getKey()))
                    .addField("title", settings.titleBoost())
                    .addField("body")
                    .build();
                builder.add(new BoostQuery(combined, e.getValue()), BooleanClause.Occur.SHOULD);
            } else {
                Query title = new TermQuery(new Term("title", e.getKey()));
                Query body = new TermQuery(new Term("body", e.getKey()));
                builder.add(new BoostQuery(title, e.getValue() * settings.titleBoost()), BooleanClause.Occur.SHOULD);
                builder.add(new BoostQuery(body, e.getValue()), BooleanClause.Occur.SHOULD);
            }
        }
        return builder.build();
    }

    static Map<String, Float> normalise(Map<String, Float> weights) {
        float total = 0;
        for (float w : weights.values()) total += w;
        Map<String, Float> normalised = new LinkedHashMap<>();
        for (Map.Entry<String, Float> e : weights.entrySet()) normalised.put(e.getKey(), e.getValue() / total);
        return normalised;
    }

    private static void add(Map<String, Float> weights, Analyzer analyzer, String text, float weight) throws IOException {
        if (weight <= 0 || text.isBlank()) return;
        for (String term : SearchEngine.analyze(analyzer, text)) {
            weights.merge(term, weight, Float::sum);
        }
    }

    private static String removeFiller(String text) {
        StringBuilder sb = new StringBuilder();
        for (String word : text.split("\\s+")) {
            String bare = word.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
            if (!FILLER.contains(bare)) sb.append(word).append(' ');
        }
        return sb.toString();
    }
}
