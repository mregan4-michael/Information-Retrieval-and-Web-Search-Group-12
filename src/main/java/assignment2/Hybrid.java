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

import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.KnnFloatVectorQuery;
import org.apache.lucene.store.FSDirectory;

public class Hybrid {

    static final String DENSE_TAG = "dense_minilm";
    static final String HYBRID_TAG = "hybrid_rrf";

    static final double RRF_K = 60;
    static final double LEXICAL_WEIGHT = 1.0;
    static final double DENSE_WEIGHT = 1.0;

    static void run(Path topicsFile, Path lexicalIndex, Path denseIndex, Path embeddingsDir,
                    Path denseRun, Path hybridRun) throws IOException, ParseException {
        List<Topic> topics = TopicParser.parse(topicsFile);
        Map<Integer, float[]> topicVectors = readTopicVectors(embeddingsDir);

        MultiFieldQueryParser parser = new MultiFieldQueryParser(
            new String[] {"title", "body"}, Searcher.analyzer(), Map.of("title", 1f, "body", 1f));

        if (denseRun.getParent() != null) Files.createDirectories(denseRun.getParent());
        if (hybridRun.getParent() != null) Files.createDirectories(hybridRun.getParent());

        try (IndexReader lexReader = DirectoryReader.open(FSDirectory.open(lexicalIndex));
             IndexReader denseReader = DirectoryReader.open(FSDirectory.open(denseIndex));
             BufferedWriter denseOut = Files.newBufferedWriter(denseRun);
             BufferedWriter hybridOut = Files.newBufferedWriter(hybridRun)) {

            IndexSearcher lexSearcher = new IndexSearcher(lexReader);
            lexSearcher.setSimilarity(Searcher.similarity());
            IndexSearcher denseSearcher = new IndexSearcher(denseReader);

            for (Topic topic : topics) {
                float[] vector = topicVectors.get(topic.number());
                if (vector == null) {
                    throw new IOException("no embedding for topic " + topic.number()
                        + "; rerun scripts/embed.py");
                }

                List<Searcher.Hit> lexical = Searcher.search(lexSearcher, parser, topic);
                List<Searcher.Hit> dense = Searcher.hits(denseSearcher,
                    new KnnFloatVectorQuery(DenseIndexer.VECTOR_FIELD, vector, Searcher.TOP_K));
                List<Searcher.Hit> fused = fuse(lexical, dense);

                Searcher.writeRun(denseOut, topic.number(), dense, DENSE_TAG);
                Searcher.writeRun(hybridOut, topic.number(), fused, HYBRID_TAG);
                System.out.println("topic " + topic.number() + ": bm25 " + lexical.size()
                    + ", dense " + dense.size() + ", fused " + fused.size());
            }
        }
        System.out.println("runs written to " + denseRun + " and " + hybridRun);
    }

    static List<Searcher.Hit> fuse(List<Searcher.Hit> lexical, List<Searcher.Hit> dense) {
        Map<String, Double> scores = new HashMap<>();
        addRanking(scores, lexical, LEXICAL_WEIGHT);
        addRanking(scores, dense, DENSE_WEIGHT);

        return scores.entrySet().stream()
            .sorted(Map.Entry.<String, Double>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey()))
            .limit(Searcher.TOP_K)
            .map(e -> new Searcher.Hit(e.getKey(), e.getValue().floatValue()))
            .toList();
    }

    private static void addRanking(Map<String, Double> scores, List<Searcher.Hit> ranking, double weight) {
        for (int i = 0; i < ranking.size(); i++) {
            scores.merge(ranking.get(i).docno(), weight / (RRF_K + i + 1), Double::sum);
        }
    }

    private static Map<Integer, float[]> readTopicVectors(Path embeddingsDir) throws IOException {
        List<String> ids = Files.readAllLines(embeddingsDir.resolve("topic_ids.txt"), StandardCharsets.UTF_8)
            .stream().filter(s -> !s.isBlank()).toList();
        byte[] bytes = Files.readAllBytes(embeddingsDir.resolve("topic_vectors.f32"));
        int dims = bytes.length / 4 / ids.size();

        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        Map<Integer, float[]> vectors = new LinkedHashMap<>();
        for (String id : ids) {
            float[] v = new float[dims];
            buf.asFloatBuffer().get(v);
            buf.position(buf.position() + dims * 4);
            vectors.put(Integer.parseInt(id.trim()), v);
        }
        return vectors;
    }
}
