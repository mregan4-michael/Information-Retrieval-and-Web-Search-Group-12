package assignment2;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.custom.CustomAnalyzer;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.search.similarities.Similarity;


public class Main {

    private static final Path COLLECTION = Paths.get("Assignment Two", "Assignment Two");
    private static final Path INDEX = Paths.get("index");
    private static final Path DENSE_INDEX = Paths.get("index_dense");
    private static final Path EMBEDDINGS = Paths.get("embeddings");
    private static final Path TOPICS = Paths.get("topics.txt");
    private static final Path DENSE_RUN = Paths.get("runs", Hybrid.DENSE_TAG + ".run");
    private static final Path HYBRID_RUN = Paths.get("runs", Hybrid.HYBRID_TAG + ".run");
    private static final Path RERANK = Paths.get("rerank");

    private static final List<String> MODES = List.of("parse", "index", "search", "search-prf", "search-weighted", "search-rm3", "search-fusion", "search-mugi", "all",
        "tune", "candidates", "export", "denseindex", "hybrid");

    private static final List<Similarity> SIMILARITIES = List.of(
        new BM25Similarity(0.9f, 0.6f)     // tuned on 401-425, Lucene's default is 1.2, 0.75
    );

    private static final Similarity DFR = SearchEngine.DFR;
    private static final Similarity LMJM = SearchEngine.LMJM;

    private static final List<Analyzer> ANALYZERS = List.of(
        new SpellingAnalyzer(),     // same as the leaderboard build
        new EnglishAnalyzer(),
        kstemAnalyzer()
    );

    record Trial(String name, SearchEngine.SearchType type, List<Similarity> similarities, SearchEngine.Settings settings) {}


    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "all";
        if (!MODES.contains(mode)) {
            throw new IllegalArgumentException("unknown mode " + mode + ", expected one of " + String.join(", ", MODES));
        }

        if (mode.equals("parse")) {
            parseOnly();
        }
        if (mode.equals("index") || mode.equals("all")) {
            for (Analyzer analyzer : ANALYZERS) {
                Path indexPath = indexPath(analyzer);
                System.out.println("building " + indexPath);
                Indexer.buildIndex(COLLECTION, indexPath, analyzer, SIMILARITIES.get(0));
                System.out.printf("%s: %.1f MB%n", indexPath, sizeOf(indexPath) / (1024.0 * 1024.0));
            }
        }
        if (mode.equals("search") || mode.equals("all")) {
            List<Entry> queries = Parser.parseQueries(TOPICS);
            for (Analyzer analyzer : ANALYZERS) {
                for (Similarity similarity : SIMILARITIES) {
                    Path run = runPath(analyzer, similarity, "basic");
                    SearchEngine.search(SearchEngine.SearchType.BASIC, indexPath(analyzer), queries, true, analyzer, similarity, run, 1.0f, 1.0f);
                }
            }
        }
        if (mode.equals("search-prf") || mode.equals("all")) {
            List<Entry> queries = Parser.parseQueries(TOPICS);
            for (Analyzer analyzer : ANALYZERS) {
                for (Similarity similarity : SIMILARITIES) {
                    Path run = runPath(analyzer, similarity, "prf");
                    SearchEngine.search(SearchEngine.SearchType.PRF, indexPath(analyzer), queries, true, analyzer, similarity, run, 1.0f, 1.0f);
                }
            }
        }
        if (mode.equals("search-weighted") || mode.equals("all")) {
            searchTopics(SearchEngine.SearchType.WEIGHTED, "weighted");
        }
        if (mode.equals("search-rm3") || mode.equals("all")) {
            searchTopics(SearchEngine.SearchType.RM3, "rm3");
        }
        if (mode.equals("search-fusion")) {
            // Our fusion run: BM25, DFR and LM-JM each search with the shared RM3 query, then CombSUM merges them
            List<Topic> topics = Parser.parseTopic(TOPICS);
            for (Analyzer analyzer : ANALYZERS) {
                Path run = Paths.get("runs", analyzer.getClass().getSimpleName() + "_Fusion_rm3.run");
                SearchEngine.searchTopics(SearchEngine.SearchType.RM3, indexPath(analyzer), topics, analyzer,
                    List.of(SIMILARITIES.get(0), DFR, LMJM), run, SearchEngine.DEFAULTS, SearchEngine.TOP_K);
                System.out.println("wrote " + run);
            }
        }

        if (mode.equals("search-mugi")) {
            List<Topic> topics = Parser.parseTopic(TOPICS);
            Map<String, List<String>> refs = Mugi.load();
            System.out.println("MuGI passages for " + refs.size() + " topics");
            for (Analyzer analyzer : ANALYZERS) {
                Path run = Paths.get("runs", analyzer.getClass().getSimpleName() + "_Fusion_mugi_rm3.run");
                SearchEngine.searchTopics(SearchEngine.SearchType.RM3, indexPath(analyzer), topics, analyzer,
                    List.of(SIMILARITIES.get(0), DFR, LMJM), run, SearchEngine.DEFAULTS.withClauses(true), SearchEngine.TOP_K, refs, Mugi.BETA);
                System.out.println("wrote " + run);
            }
        }

        if (mode.equals("tune")) {
            tune(args.length > 1 ? args[1] : "query", ANALYZERS.get(args.length > 2 ? Integer.parseInt(args[2]) : 0));
        }
        if (mode.equals("candidates")) {
            // Dumps the text of a run's top docs so the Python reranker can score them
            Path run = Paths.get(args.length > 1 ? args[1] : "runs/EnglishAnalyzer_BM25Similarity_rm3.run");
            int depth = args.length > 2 ? Integer.parseInt(args[2]) : 1000;
            Exporter.exportCandidates(indexPath(ANALYZERS.get(0)), run, depth, TOPICS, RERANK);
        }
        if (mode.equals("export")) {
            Exporter.export(COLLECTION, EMBEDDINGS);
        }
        if (mode.equals("denseindex")) {
            DenseIndexer.build(EMBEDDINGS, DENSE_INDEX);
        }
        if (mode.equals("hybrid")) {
            Analyzer analyzer = ANALYZERS.get(0);
            Similarity similarity = SIMILARITIES.get(0);
            Hybrid.run(TOPICS, indexPath(analyzer), DENSE_INDEX, EMBEDDINGS, DENSE_RUN, HYBRID_RUN, analyzer, similarity);
        }
    }

    private static void searchTopics(SearchEngine.SearchType type, String suffix) throws Exception {
        List<Topic> topics = Parser.parseTopic(TOPICS);
        for (Analyzer analyzer : ANALYZERS) {
            for (Similarity similarity : SIMILARITIES) {
                Path run = runPath(analyzer, similarity, suffix);
                SearchEngine.searchTopics(type, indexPath(analyzer), topics, analyzer, similarity, run, SearchEngine.DEFAULTS, SearchEngine.TOP_K);
                System.out.println("wrote " + run);
            }
        }
    }

    // Writes one run per setting to runs/tune/<analyzer>/<stage>/, then scripts/evaluate.py scores them
    private static void tune(String stage, Analyzer analyzer) throws Exception {
        List<Topic> topics = Parser.parseTopic(TOPICS);
        SearchEngine.Settings d = SearchEngine.DEFAULTS;
        Similarity bm25 = SIMILARITIES.get(0);
        List<Trial> trials = new ArrayList<>();
              if (stage.equals("mugi")) {
            Map<String, List<String>> refs = Mugi.load();
            List<Similarity> fused = List.of(SIMILARITIES.get(0), DFR, LMJM);
            record MugiTrial(String name, SearchEngine.SearchType type, float beta) {}
            List<MugiTrial> mugiTrials = new ArrayList<>();
            for (float beta : new float[]{0, 0.1f, 0.25f, 0.5f, 1})
                for (SearchEngine.SearchType type : new SearchEngine.SearchType[]{SearchEngine.SearchType.RM3})
                    mugiTrials.add(new MugiTrial("b" + beta + "_" + type.name().toLowerCase(), type, beta));
            mugiTrials.parallelStream().forEach(t -> {
                try {
                    Path run = Paths.get("runs", "tune", analyzer.getClass().getSimpleName(), "mugi", t.name() + ".run");
                    SearchEngine.searchTopics(t.type(), indexPath(analyzer), topics, analyzer, fused, run,
                        SearchEngine.DEFAULTS.withClauses(true), SearchEngine.TOP_K, refs, t.beta());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            System.out.println("wrote " + mugiTrials.size() + " runs to runs/tune/" + analyzer.getClass().getSimpleName() + "/mugi");
            return;
        }
        switch (stage) {
            case "query" -> {
                for (float title : new float[]{1, 2, 3, 4})
                    for (float narr : new float[]{0, 0.25f, 0.5f, 1})
                        for (float titleBoost : new float[]{1, 2})
                            for (boolean bm25f : new boolean[]{false, true})
                                trials.add(new Trial("t" + title + "_n" + narr + "_tb" + titleBoost + (bm25f ? "_bm25f" : "_fields"),
                                    SearchEngine.SearchType.WEIGHTED, List.of(bm25), d.withQuery(title, narr, titleBoost, bm25f)));
            }
            case "bm25" -> {
                for (float k1 : new float[]{0.6f, 0.9f, 1.2f, 1.5f, 1.8f})
                    for (float b : new float[]{0.3f, 0.4f, 0.5f, 0.6f, 0.75f})
                        trials.add(new Trial("k1_" + k1 + "_b_" + b, SearchEngine.SearchType.WEIGHTED, List.of(new BM25Similarity(k1, b)), d));
            }
            case "rm3" -> {
                for (int docs : new int[]{5, 10, 20})
                    for (int terms : new int[]{10, 20, 30, 50})
                        for (float lambda : new float[]{0.3f, 0.5f, 0.7f})
                            trials.add(new Trial("d" + docs + "_t" + terms + "_l" + lambda,
                                SearchEngine.SearchType.RM3, List.of(bm25), d.withFeedback(docs, terms, lambda)));
            }
            case "gate" -> {
                for (float gate : new float[]{0, 0.3f, 0.4f, 0.5f, 0.6f, 0.7f, 0.8f})
                    trials.add(new Trial("g" + gate, SearchEngine.SearchType.RM3, List.of(bm25), d.withGate(gate)));
            }
            case "fusion" -> {
                Map<String, List<Similarity>> models = new LinkedHashMap<>();
                models.put("bm25", List.of(bm25));
                models.put("dfr", List.of(DFR));
                models.put("lmjm", List.of(LMJM));
                models.put("bm25+dfr", List.of(bm25, DFR));
                models.put("bm25+lmjm", List.of(bm25, LMJM));
                models.put("dfr+lmjm", List.of(DFR, LMJM));
                models.put("bm25+dfr+lmjm", List.of(bm25, DFR, LMJM));
                for (Map.Entry<String, List<Similarity>> m : models.entrySet())
                    for (boolean clauses : new boolean[]{false, true})
                        trials.add(new Trial(m.getKey() + (clauses ? "_clause" : "_sentence"),
                            SearchEngine.SearchType.RM3, m.getValue(), d.withClauses(clauses)));
            }
            default -> throw new IllegalArgumentException("unknown tuning stage " + stage);
        }

        trials.parallelStream().forEach(trial -> {
            try {
                Path run = Paths.get("runs", "tune", analyzer.getClass().getSimpleName(), stage, trial.name() + ".run");
                SearchEngine.searchTopics(trial.type(), indexPath(analyzer), topics, analyzer, trial.similarities(), run, trial.settings(), SearchEngine.TOP_K);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        System.out.println("wrote " + trials.size() + " runs to runs/tune/" + analyzer.getClass().getSimpleName() + "/" + stage);
    }

    private static void parseOnly() throws Exception {
        Path collectionDir = COLLECTION;
        Path fbis = collectionDir.resolve("fbis");
        Path fr94 = collectionDir.resolve("fr94");
        Path ft = collectionDir.resolve("ft");
        Path latimes = collectionDir.resolve("latimes");

        List<Entry> docs = new ArrayList<>();

        Parser.parseFolder(fbis, Parser::parseFBIS, docs::add);
        System.out.println("after fbis:    " + docs.size());

        Parser.parseFolder(fr94, Parser::parseFR, docs::add);
        System.out.println("after fr94:    " + docs.size());

        Parser.parseFolder(ft, Parser::parseFT, docs::add);
        System.out.println("after ft:      " + docs.size());

        Parser.parseFolder(latimes, Parser::parseLATimes, docs::add);
        System.out.println("after latimes: " + docs.size());
    }

    // Like EnglishAnalyzer, but with the Snowball stop list and the gentler Krovetz stemmer instead of Porter
    private static Analyzer kstemAnalyzer() {
        try {
            return CustomAnalyzer.builder()
                .withTokenizer("standard")
                .addTokenFilter("englishPossessive")
                .addTokenFilter("lowercase")
                .addTokenFilter("stop", "words", "org/apache/lucene/analysis/snowball/english_stop.txt", "format", "snowball")
                .addTokenFilter("kStem")
                .build();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // The similarity only matters at search time (BM25 and the others store the same length norms), so one index per analyzer is enough
    private static Path indexPath(Analyzer analyzer) {
        return INDEX.resolve(analyzer.getClass().getSimpleName());
    }

    private static Path runPath(Analyzer analyzer, Similarity similarity, String suffix) {
        return Paths.get("runs", analyzer.getClass().getSimpleName() + "_" + similarity.getClass().getSimpleName() + "_" + suffix + ".run");
    }

    private static long sizeOf(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        }
    }
}
