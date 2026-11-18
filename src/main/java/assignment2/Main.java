package assignment2;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

public class Main {

    private static final Path COLLECTION = Paths.get("Assignment Two");
    private static final Path INDEX = Paths.get("index");
    private static final Path DENSE_INDEX = Paths.get("index_dense");
    private static final Path EMBEDDINGS = Paths.get("embeddings");
    private static final Path TOPICS = Paths.get("topics.txt");
    private static final Path RUN = Paths.get("runs", Searcher.RUN_TAG + ".run");
    private static final Path DENSE_RUN = Paths.get("runs", Hybrid.DENSE_TAG + ".run");
    private static final Path HYBRID_RUN = Paths.get("runs", Hybrid.HYBRID_TAG + ".run");

    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "all";

        if (mode.equals("parse")) {
            parseOnly();
        }
        if (mode.equals("index") || mode.equals("all")) {
            Indexer.build(COLLECTION, INDEX);
        }
        if (mode.equals("search") || mode.equals("all")) {
            Searcher.run(TOPICS, INDEX, RUN);
        }
        if (mode.equals("export")) {
            Exporter.export(COLLECTION, EMBEDDINGS);
        }
        if (mode.equals("denseindex")) {
            DenseIndexer.build(EMBEDDINGS, DENSE_INDEX);
        }
        if (mode.equals("hybrid")) {
            Hybrid.run(TOPICS, INDEX, DENSE_INDEX, EMBEDDINGS, DENSE_RUN, HYBRID_RUN);
        }
    }

    private static void parseOnly() throws Exception {
        Path collectionDir = Paths.get("Assignment Two");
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
}
