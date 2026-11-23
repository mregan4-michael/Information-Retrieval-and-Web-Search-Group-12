package assignment2;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.KnnFloatVectorQuery;
import org.apache.lucene.search.similarities.Similarity;
import org.apache.lucene.store.FSDirectory;

public class Hybrid {

    static final String DENSE_TAG = "dense_minilm";
    static final String HYBRID_TAG = "hybrid_rrf";

    static final double RRF_K = 60;
    static final double LEXICAL_WEIGHT = 1.0;
    static final double DENSE_WEIGHT = 1.0;

static void run(Path topicsFile, Path lexicalIndex, Path denseIndex, Path embeddingsDir,
                Path denseRun, Path hybridRun, Analyzer analyzer, Similarity similarity) throws Exception {
        List<Topic> topics = Parser.parseTopic(topicsFile);
        Map<String, float[]> topicVectors = readTopicVectors(embeddingsDir);

        MultiFieldQueryParser parser = new MultiFieldQueryParser( new String[] {"title", "body"}, analyzer, Map.of("title", 1f, "body", 1f));

        if (denseRun.getParent() != null) Files.createDirectories(denseRun.getParent());
        if (hybridRun.getParent() != null) Files.createDirectories(hybridRun.getParent());

        try (IndexReader lexReader = DirectoryReader.open(FSDirectory.open(lexicalIndex));
             IndexReader denseReader = DirectoryReader.open(FSDirectory.open(denseIndex));
             BufferedWriter denseOut = Files.newBufferedWriter(denseRun);
             BufferedWriter hybridOut = Files.newBufferedWriter(hybridRun)) {

            IndexSearcher lexSearcher = new IndexSearcher(lexReader);
            lexSearcher.setSimilarity(similarity);
            IndexSearcher denseSearcher = new IndexSearcher(denseReader);

            for (Topic topic : topics) {
                float[] vector = topicVectors.get(topic.number());
                if (vector == null) {
                    throw new IOException("no embedding for topic " + topic.number()
                        + "; rerun scripts/embed.py");
                }

                List<SearchEngine.Hit> lexical = SearchEngine.hits(lexSearcher , SearchEngine.buildQuery(topic.toEntry(), parser));
                List<SearchEngine.Hit> dense = SearchEngine.hits(denseSearcher, new KnnFloatVectorQuery(DenseIndexer.VECTOR_FIELD, vector, SearchEngine.TOP_K));
                List<SearchEngine.Hit> fused = fuse(lexical, dense);

                SearchEngine.writeRun(denseOut, topic.number(), dense, DENSE_TAG);
                SearchEngine.writeRun(hybridOut, topic.number(), fused, HYBRID_TAG);
                System.out.println("topic " + topic.number() + ": bm25 " + lexical.size()
                    + ", dense " + dense.size() + ", fused " + fused.size());
            }
        }
        System.out.println("runs written to " + denseRun + " and " + hybridRun);
    }

    static List<SearchEngine.Hit> fuse(List<SearchEngine.Hit> lexical, List<SearchEngine.Hit> dense) {
        Map<String, Double> scores = new HashMap<>();
        addRanking(scores, lexical, LEXICAL_WEIGHT);
        addRanking(scores, dense, DENSE_WEIGHT);

        return scores.entrySet().stream()
            .sorted(Map.Entry.<String, Double>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey()))
            .limit(SearchEngine.TOP_K)
            .map(e -> new SearchEngine.Hit(e.getKey(), e.getValue().floatValue()))
            .toList();
    }

    private static void addRanking(Map<String, Double> scores, List<SearchEngine.Hit> ranking, double weight) {
        for (int i = 0; i < ranking.size(); i++) {
            scores.merge(ranking.get(i).docno(), weight / (RRF_K + i + 1), Double::sum);
        }
    }

    private static Map<String, float[]> readTopicVectors(Path embeddingsDir) throws IOException {
        List<String> ids = Files.readAllLines(embeddingsDir.resolve("topic_ids.txt"), StandardCharsets.UTF_8)
            .stream().filter(s -> !s.isBlank()).toList();
        byte[] bytes = Files.readAllBytes(embeddingsDir.resolve("topic_vectors.f32"));
        int dims = bytes.length / 4 / ids.size();

        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        Map<String, float[]> vectors = new LinkedHashMap<>();
        for (String id : ids) {
            float[] v = new float[dims];
            buf.asFloatBuffer().get(v);
            buf.position(buf.position() + dims * 4);
            vectors.put(id.trim(), v);
        }
        return vectors;
    }
}
