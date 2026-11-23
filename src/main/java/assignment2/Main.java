package assignment2;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.apache.lucene.search.Query;


import org.apache.lucene.analysis.Analyzer;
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

    private static final List<Similarity> SIMILARITIES = List.of(
        new BM25Similarity(1.2f, 0.75f)
    );

    private static final List<Analyzer> ANALYZERS = List.of(
        new EnglishAnalyzer()
    );


    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "all";

        if (mode.equals("parse")) {
            parseOnly();
        }
        if (mode.equals("index") || mode.equals("all")) {
            for (Analyzer analyzer : ANALYZERS) {
                for (Similarity similarity : SIMILARITIES) {
                    Path indexPath = indexPath(analyzer, similarity);
                    System.out.println("building " + indexPath);
                    Indexer.buildIndex(COLLECTION, indexPath, analyzer, similarity);
                    System.out.printf("%s: %.1f MB%n", indexPath, sizeOf(indexPath) / (1024.0 * 1024.0));
                }
            }
        }
        if (mode.equals("search") || mode.equals("all")) {
            List<Entry> queries = Parser.parseQueries(TOPICS);
            for (Analyzer analyzer : ANALYZERS) {
                for (Similarity similarity : SIMILARITIES) {
                    Path index = indexPath(analyzer, similarity);
                    Path run = Paths.get("runs", index.getFileName() + "_basic.run");
                    SearchEngine.search(SearchEngine.SearchType.BASIC, index, queries, true, analyzer, similarity, run, 1.0f, 1.0f);
                }
            }
        }
        if (mode.equals("search-prf") || mode.equals("all")) {
            List<Entry> queries = Parser.parseQueries(TOPICS);
            for (Analyzer analyzer : ANALYZERS) {
                for (Similarity similarity : SIMILARITIES) {
                    Path index = indexPath(analyzer, similarity);
                    Path run = Paths.get("runs", index.getFileName() + "_prf.run");
                    SearchEngine.search(SearchEngine.SearchType.PRF, index, queries, true, analyzer, similarity, run, 1.0f, 1.0f);
                }
            }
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
            Hybrid.run(TOPICS, indexPath(analyzer, similarity), DENSE_INDEX, EMBEDDINGS, DENSE_RUN, HYBRID_RUN, analyzer, similarity);
        }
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

    private static Path indexPath(Analyzer analyzer, Similarity similarity) {
        return Paths.get("index", analyzer.getClass().getSimpleName() + "_" + similarity.getClass().getSimpleName());
    }

    private static long sizeOf(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        }
    }
}

