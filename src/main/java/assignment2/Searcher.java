package assignment2;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.search.similarities.Similarity;
import org.apache.lucene.store.FSDirectory;

public class Searcher {

    static final int TOP_K = 1000;
    static final String RUN_TAG = "bm25_baseline";

    static final float TITLE_WEIGHT = 3f;
    static final float DESC_WEIGHT = 1f;

    private static final Set<String> FILLER = Set.of(
        "document", "documents", "relevant", "identify", "discuss", "describe",
        "mention", "information", "find", "report", "reports", "item", "items",
        "include", "including", "specific", "particular", "considered"
    );

    static Analyzer analyzer() {
        return new EnglishAnalyzer();
    }

    static Similarity similarity() {
        return new BM25Similarity(1.2f, 0.75f);
    }

    static void run(Path topicsFile, Path indexDir, Path runFile) throws IOException, ParseException {
        List<Topic> topics = TopicParser.parse(topicsFile);
        MultiFieldQueryParser parser = new MultiFieldQueryParser(
            new String[] {"title", "body"}, analyzer(), Map.of("title", 1f, "body", 1f));

        if (runFile.getParent() != null) Files.createDirectories(runFile.getParent());

        try (IndexReader reader = DirectoryReader.open(FSDirectory.open(indexDir));
             BufferedWriter out = Files.newBufferedWriter(runFile)) {

            IndexSearcher searcher = new IndexSearcher(reader);
            searcher.setSimilarity(similarity());

            for (Topic topic : topics) {
                List<Hit> hits = search(searcher, parser, topic);
                writeRun(out, topic.number(), hits, RUN_TAG);
                System.out.println("topic " + topic.number() + ": " + hits.size() + " results");
            }
        }
        System.out.println("run written to " + runFile);
    }

    record Hit(String docno, float score) {}

    static List<Hit> search(IndexSearcher searcher, MultiFieldQueryParser parser, Topic topic)
            throws IOException, ParseException {
        return hits(searcher, buildQuery(parser, topic));
    }

    static List<Hit> hits(IndexSearcher searcher, Query query) throws IOException {
        ScoreDoc[] scoreDocs = searcher.search(query, TOP_K).scoreDocs;
        List<Hit> hits = new ArrayList<>(scoreDocs.length);
        for (ScoreDoc sd : scoreDocs) {
            hits.add(new Hit(searcher.storedFields().document(sd.doc).get("docno"), sd.score));
        }
        return hits;
    }

    static void writeRun(BufferedWriter out, int topic, List<Hit> hits, String tag) throws IOException {
        for (int rank = 0; rank < hits.size(); rank++) {
            out.write(String.format(Locale.ROOT, "%d Q0 %s %d %.6f %s%n",
                topic, hits.get(rank).docno(), rank + 1, hits.get(rank).score(), tag));
        }
    }

    static Query buildQuery(MultiFieldQueryParser parser, Topic topic) throws ParseException {
        BooleanQuery.Builder builder = new BooleanQuery.Builder();

        String title = clean(topic.title());
        if (!title.isEmpty()) {
            builder.add(new BoostQuery(parser.parse(title), TITLE_WEIGHT), BooleanClause.Occur.SHOULD);
        }
        String desc = clean(removeFiller(topic.description()));
        if (!desc.isEmpty()) {
            builder.add(new BoostQuery(parser.parse(desc), DESC_WEIGHT), BooleanClause.Occur.SHOULD);
        }
        return builder.build();
    }

    private static String clean(String text) {
        return MultiFieldQueryParser.escape(text.toLowerCase(Locale.ROOT)).trim();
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
