package assignment2;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.queries.mlt.MoreLikeThis;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.search.similarities.AfterEffectL;
import org.apache.lucene.search.similarities.BasicModelIn;
import org.apache.lucene.search.similarities.DFRSimilarity;
import org.apache.lucene.search.similarities.LMJelinekMercerSimilarity;
import org.apache.lucene.search.similarities.NormalizationH2;
import org.apache.lucene.search.similarities.Similarity;
import org.apache.lucene.store.FSDirectory;



public class SearchEngine {
    private static final int PRF_K = 5;
    private static final int PRF_M = 10;
    private static final float PRF_EXPANSION_BOOST = 0.3f;

    /**
     * Search Type
     */
    public enum SearchType {
        BASIC,
        PRF,
        WEIGHTED,
        RM3
    }

    // All the knobs for the topic searches: query weights, field weighting, the RM3 settings, shared feedback
    // from the fused first pass, word-pair proximity and the FR94 prior
    public record Settings(float titleWeight, float descWeight, float narrWeight, float titleBoost, boolean combinedFields,
                    int fbDocs, int fbTerms, float lambda, float gate, boolean clauses,
                    int minDocs, boolean sharedFeedback, float proximity, float frPrior) {

        Settings withQuery(float titleWeight, float narrWeight, float titleBoost, boolean combinedFields) {
            return new Settings(titleWeight, descWeight, narrWeight, titleBoost, combinedFields, fbDocs, fbTerms, lambda, gate, clauses, minDocs, sharedFeedback, proximity, frPrior);
        }

        Settings withFeedback(int fbDocs, int fbTerms, float lambda) {
            return new Settings(titleWeight, descWeight, narrWeight, titleBoost, combinedFields, fbDocs, fbTerms, lambda, gate, clauses, minDocs, sharedFeedback, proximity, frPrior);
        }

        // Drop just the negative clauses of the narrative instead of whole sentences
        public Settings withClauses(boolean clauses) {
            return new Settings(titleWeight, descWeight, narrWeight, titleBoost, combinedFields, fbDocs, fbTerms, lambda, gate, clauses, minDocs, sharedFeedback, proximity, frPrior);
        }

        Settings withGate(float gate) {
            return new Settings(titleWeight, descWeight, narrWeight, titleBoost, combinedFields, fbDocs, fbTerms, lambda, gate, clauses, minDocs, sharedFeedback, proximity, frPrior);
        }
    }

    // Picked on 401-425 from flat regions rather than the single best run: clause-level narrative, 80 feedback terms
    // seen in at least 2 of the 10 feedback docs, lambda 0.4, word pairs at 0.05 each and FR94 scores x0.7
    public static final Settings DEFAULTS = new Settings(2f, 1f, 0.5f, 2f, true, 10, 80, 0.4f, 0f, true, 2, true, 0.05f, 0.7f);

    // The two other models we fuse with BM25 for the final run
    public static final Similarity DFR = new DFRSimilarity(new BasicModelIn(), new AfterEffectL(), new NormalizationH2());
    public static final Similarity LMJM = new LMJelinekMercerSimilarity(0.7f);

    public static void search(SearchType searchType ,Path indexPath, List<Entry> queries, boolean querySet, Analyzer analyzer, Similarity similarity, Path outputPath, float titleBoost, float bodyBoost) throws Exception{
        if (outputPath.getParent() != null) Files.createDirectories(outputPath.getParent());
        try (FSDirectory directory = FSDirectory.open(indexPath);
            DirectoryReader reader = DirectoryReader.open(directory);
            PrintWriter output = new PrintWriter(Files.newBufferedWriter(outputPath))) {
            IndexSearcher searcher = new IndexSearcher(reader);
            searcher.setSimilarity(similarity);
            Map<String, Float> boosts = new HashMap<>();

            boosts.put("title", titleBoost);
            boosts.put("body", bodyBoost);
            
            MultiFieldQueryParser parser = new MultiFieldQueryParser(
                new String[]{"title", "body"},
                analyzer,
                boosts
            );
            
            if (querySet) {
                switch (searchType) {
                    case BASIC -> searchEntryQuerySet(queries, parser, searcher, output, runTag(outputPath));
                    case PRF -> {
                        List<Query> expanded = getPseudoRelevanceFeedbackQueries(PRF_K, PRF_M, queries, analyzer, reader, parser, searcher, PRF_EXPANSION_BOOST);
                            searchQuerySet(expanded, queries, searcher, output, runTag(outputPath));
                    }
                    default -> throw new IllegalArgumentException(searchType + " needs searchTopics");
                }
            } else {
                searchQuery(queries.get(0), analyzer, parser, searcher, output);
            }
        }
    }

    public static List<Query> getPseudoRelevanceFeedbackQueries(int prf_k, int prf_m, List<Entry> queries, Analyzer analyzer, DirectoryReader reader, MultiFieldQueryParser parser, IndexSearcher searcher, float expansionBoost) throws Exception {
        MoreLikeThis mlt = new MoreLikeThis(reader);
        mlt.setAnalyzer(analyzer);
        mlt.setFieldNames(new String[]{"body"});
        mlt.setMinTermFreq(1);
        mlt.setMinDocFreq(1);
        mlt.setMinWordLen(3);
        mlt.setMaxQueryTerms(prf_m);

        List<Query> expandedQueries = new ArrayList<>();

        for (int i = 0; i < queries.size(); i++) {
            Entry topic = queries.get(i);
            Query originalQuery = buildQuery(topic, parser);
            Query expandedQuery = expandQuery(originalQuery, queryText(topic), searcher, analyzer, mlt, prf_k, prf_m, expansionBoost);

            expandedQueries.add(expandedQuery);
        }


        return expandedQueries;
    }

    public static void searchQuerySet(List<Query> queries, List<Entry> topics, IndexSearcher searcher, PrintWriter output, String tag) throws Exception {
        for (int i=0;i<queries.size();i++){
                searchQuery(queries.get(i), searcher, output, topics.get(i).id(), tag);
            }
    }

    public static void searchEntryQuerySet(List<Entry> queries, MultiFieldQueryParser parser, IndexSearcher searcher, PrintWriter output, String tag) throws Exception {
        for (int i=0;i<queries.size();i++){
            Query query = buildQuery(queries.get(i), parser);
            searchQuery(query, searcher, output, queries.get(i).id(), tag);
        }
    }

    // Uses the real topic number (401, 402...) and keeps 1000 hits, otherwise trec_eval can't match it to the qrels
    public static void searchQuery(Query query, IndexSearcher searcher, PrintWriter output, String topicNumber, String tag) throws Exception {
        writeRun(output, topicNumber, hits(searcher, query), tag);
    }

    public static void searchTopics(SearchType searchType, Path indexPath, List<Topic> topics, Analyzer analyzer, Similarity similarity, Path outputPath, Settings settings, int numDocs) throws Exception {
        searchTopics(searchType, indexPath, topics, analyzer, List.of(similarity), outputPath, settings, numDocs);
    }

    // Searches every topic with the weighted query (plus RM3 if asked).
    // Give it a few similarities and each one ranks on its own, then CombSUM merges the lists.
    // Topics run in parallel, the run file keeps their order

    public static void searchTopics(SearchType searchType, Path indexPath, List<Topic> topics, Analyzer analyzer, List<Similarity> similarities, Path outputPath, Settings settings, int numDocs) throws Exception {
        searchTopics(searchType, indexPath, topics, analyzer, similarities, outputPath, settings, numDocs, Map.of(), 0f);
    }

    // Topic searches using the weighted title/description/narrative query, optionally mixed with MuGI passages
    // and expanded with RM3. Several similarities give one ranking each (with its own feedback documents), fused with CombSUM
    public static void searchTopics(SearchType searchType, Path indexPath, List<Topic> topics, Analyzer analyzer, List<Similarity> similarities, Path outputPath, Settings settings, int numDocs,
                                    Map<String, List<String>> mugiRefs, float mugiBeta) throws Exception {
        if (outputPath.getParent() != null) Files.createDirectories(outputPath.getParent());
        try (FSDirectory directory = FSDirectory.open(indexPath);
            DirectoryReader reader = DirectoryReader.open(directory);
            PrintWriter output = new PrintWriter(Files.newBufferedWriter(outputPath))) {
            List<IndexSearcher> searchers = new ArrayList<>();
            for (Similarity similarity : similarities) {
                IndexSearcher searcher = new IndexSearcher(reader);
                searcher.setSimilarity(similarity);
                searchers.add(searcher);
            }
            List<List<Hit>> results = IntStream.range(0, topics.size()).parallel()
                .mapToObj(i -> searchTopic(searchType, topics.get(i), searchers, analyzer, settings, numDocs, mugiRefs.get(topics.get(i).number()), mugiBeta))
                .toList();
            for (int i = 0; i < topics.size(); i++) writeRun(output, topics.get(i).number(), results.get(i), runTag(outputPath));
        }
        
    }

    private static List<Hit> searchTopic(SearchType searchType, Topic topic, List<IndexSearcher> searchers, Analyzer analyzer, Settings settings, int numDocs,
                                         List<String> mugiPassages, float mugiBeta) {
        try {
            Map<String, Float> weights = QueryBuilder.termWeights(topic, analyzer, settings);
            weights = Mugi.expand(weights, mugiPassages, analyzer, mugiBeta);
            List<String[]> pairs = QueryBuilder.pairs(topic, analyzer, settings);
            Map<String, Float> shared = null;
            if (searchType == SearchType.RM3 && settings.sharedFeedback()) {
                shared = RelevanceModel.expand(weights, feedbackDocs(searchers, QueryBuilder.toQuery(weights, pairs, settings), settings.fbDocs()), searchers.get(0), analyzer, settings);
            }

            List<List<Hit>> rankings = new ArrayList<>();
            for (IndexSearcher searcher : searchers) {
                Map<String, Float> query = weights;
                if (shared != null) {
                    query = shared;
                } else if (searchType == SearchType.RM3) {
                    query = RelevanceModel.expand(weights, QueryBuilder.toQuery(weights, pairs, settings), searcher, analyzer, settings);
                }
                rankings.add(hits(searcher, QueryBuilder.toQuery(query, pairs, settings), numDocs));
            }
            List<Hit> fused = rankings.size() == 1 ? rankings.get(0) : combSum(rankings, numDocs);
            return settings.frPrior() == 1 ? fused : sourcePrior(fused, settings.frPrior());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Feedback docs for one shared RM3 model: the top of the first-pass rankings fused, which beats any one model's top 10
    private static ScoreDoc[] feedbackDocs(List<IndexSearcher> searchers, Query firstPass, int fbDocs) throws IOException {
        List<List<Hit>> rankings = new ArrayList<>();
        for (IndexSearcher searcher : searchers) rankings.add(hits(searcher, firstPass, FIRST_PASS_DEPTH));
        List<Hit> fused = combSum(rankings, fbDocs);
        ScoreDoc[] top = new ScoreDoc[fused.size()];
        for (int i = 0; i < fused.size(); i++) {
            int doc = searchers.get(0).search(new TermQuery(new Term(ID_FIELD, fused.get(i).docno())), 1).scoreDocs[0].doc;
            top[i] = new ScoreDoc(doc, fused.get(i).score());
        }
        return top;
    }

    // FR94 is ~10% of the collection but only ~3% of the relevant docs, and its legal wording matches
    // topics like "industrial waste disposal" very well, so its scores get scaled down
    static List<Hit> sourcePrior(List<Hit> hits, float frPrior) {
        return hits.stream()
            .map(hit -> hit.docno().startsWith("FR94") ? new Hit(hit.docno(), hit.score() * frPrior) : hit)
            .sorted(Comparator.comparingDouble(Hit::score).reversed())
            .toList();
    }

    private static String runTag(Path outputPath) {
        return outputPath.getFileName().toString().replace(".run", "");
    }

    public static void searchQuery(Entry queryObject, Analyzer analyzer, MultiFieldQueryParser parser, IndexSearcher searcher, PrintWriter output) throws Exception {
        String queryText = queryText(queryObject);
        Query query = buildQuery(queryObject, parser);

        System.out.println("\nSearch query: " + queryText);
        System.out.print("Cleaned query: ");
        try (var stream = analyzer.tokenStream("body", queryText)) {
            var terms = stream.addAttribute(CharTermAttribute.class);
            List<String> cleaned = new ArrayList<>();
            stream.reset();
            while (stream.incrementToken()) cleaned.add(terms.toString());
            stream.end();
            System.out.println(String.join(", ", cleaned));
        }

        TopDocs results = searcher.search(query, 5);
        int rank = 1;

        for(ScoreDoc hit: results.scoreDocs){
            var doc = searcher.storedFields().document(hit.doc);
            System.out.println("\n============================================================");
            System.out.println("Rank: " + rank++);
            System.out.printf(Locale.US, "Relevance Score: %.6f%n", hit.score);
            System.out.println("Document ID: " + doc.get("id"));
            System.out.println("Title: " + doc.get("title"));
            System.out.println("\nContent:\n" + doc.get("body"));
            System.out.println("============================================================");
        }
        
        if (results.scoreDocs.length == 0) {
            System.out.println("No matching documents found.");
        }
    }


    private static Query expandQuery(Query originalQuery, String queryText, IndexSearcher searcher, Analyzer analyzer, MoreLikeThis mlt, int k, int m, float expansionBoost) throws Exception {

        TopDocs initialResults = searcher.search(originalQuery, k);

        StringBuilder feedbackText = new StringBuilder();

        for(ScoreDoc hit : initialResults.scoreDocs){
            String body = searcher.storedFields().document(hit.doc).get("body");
            if (body != null) feedbackText.append(body).append(' '); 
        }

        if (feedbackText.length() == 0) return originalQuery;

        String[] interestingTerms = mlt.retrieveInterestingTerms(new StringReader(feedbackText.toString()), "body");
        Set<String> originalTerms = new HashSet<>(analyze(analyzer, queryText));
        List<String> selectedTerms = new ArrayList<>();

        for (String term : interestingTerms) {
            if (originalTerms.contains(term)) continue;
            selectedTerms.add(term);
            if (selectedTerms.size() >= m) break;
        }

        if (selectedTerms.isEmpty()) return originalQuery;

        // Combine original query and expansion terms
        BooleanQuery.Builder expanded = new BooleanQuery.Builder(); // empty builder query
        expanded.add(originalQuery, BooleanClause.Occur.MUST); // add original query as a MUST

        for (String term : selectedTerms) {
            Query expansion = new BoostQuery(new TermQuery(new Term("body", term)), expansionBoost);
            expanded.add(expansion, BooleanClause.Occur.SHOULD);
        }

        return expanded.build();

        
    }


    static List<String> analyze(Analyzer analyzer, String text) throws IOException {
        List<String> tokens = new ArrayList<>();
        try (TokenStream stream = analyzer.tokenStream("body", new StringReader(text))) { // Token stream with analyser
            CharTermAttribute attribute = stream.addAttribute(CharTermAttribute.class); // Text of token
            stream.reset();
            while (stream.incrementToken()) tokens.add(attribute.toString());  // Add processed token to list
            stream.end();
        }
        return tokens;
    }

    static Query buildQuery(Entry topic, MultiFieldQueryParser parser) throws Exception {
        String text = topic.title() + " " + topic.body();
        return parser.parse(QueryParser.escape(text));
    }

    private static String queryText(Entry topic) {
        return topic.title() + " " + topic.body();
    }

    static final int TOP_K = 1000;
    static final int FIRST_PASS_DEPTH = 100;     // enough for min-max normalising before picking the feedback docs
    static final String ID_FIELD = "id";    

    record Hit(String docno, float score) {}

    static List<Hit> hits(IndexSearcher searcher, Query query) throws IOException {
        return hits(searcher, query, TOP_K);
    }

    static List<Hit> hits(IndexSearcher searcher, Query query, int numDocs) throws IOException {
        ScoreDoc[] scoreDocs = searcher.search(query, numDocs).scoreDocs;
        List<Hit> hits = new ArrayList<>(scoreDocs.length);
        for (ScoreDoc sd : scoreDocs) {
            hits.add(new Hit(searcher.storedFields().document(sd.doc).get(ID_FIELD), sd.score));
        }
        return hits;
}

    // CombSUM (Fox & Shaw 1994): squash each list's scores to 0-1, then add them up per doc
    static List<Hit> combSum(List<List<Hit>> rankings, int numDocs) {
        Map<String, Double> scores = new HashMap<>();
        for (List<Hit> ranking : rankings) {
            if (ranking.isEmpty()) continue;
            double high = ranking.get(0).score();
            double low = ranking.get(ranking.size() - 1).score();
            for (Hit hit : ranking) {
                scores.merge(hit.docno(), high > low ? (hit.score() - low) / (high - low) : 1.0, Double::sum);
            }
        }
        return scores.entrySet().stream()
            .sorted(Map.Entry.<String, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
            .limit(numDocs)
            .map(e -> new Hit(e.getKey(), e.getValue().floatValue()))
            .toList();
    }

    static void writeRun(Writer out, String topic, List<Hit> hits, String tag) throws IOException {
        for (int rank = 0; rank < hits.size(); rank++) {
          out.write(String.format(Locale.ROOT, "%s Q0 %s %d %.6f %s%n",
                topic, hits.get(rank).docno(), rank + 1, hits.get(rank).score(), tag));
        }
    }

}
