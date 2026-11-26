package assignment2;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.store.FSDirectory;

public class Exporter {

    static final int MAX_CHARS = 1000;

    static void export(Path collectionDir, Path outDir) throws IOException {
        Files.createDirectories(outDir);
        AtomicInteger count = new AtomicInteger();

        try (BufferedWriter docs = Files.newBufferedWriter(outDir.resolve("docs.tsv"), StandardCharsets.UTF_8);
             BufferedWriter docnos = Files.newBufferedWriter(outDir.resolve("docnos.txt"), StandardCharsets.UTF_8)) {

            Parser.FileParser[] parsers = {
                Parser::parseFBIS, Parser::parseFR, Parser::parseFT, Parser::parseLATimes
            };
            String[] folders = {"fbis", "fr94", "ft", "latimes"};

            for (int i = 0; i < folders.length; i++) {
                Parser.parseFolder(collectionDir.resolve(folders[i]), parsers[i], entry -> {
                    try {
                        docnos.write(entry.id());
                        docnos.newLine();
                        docs.write(entry.id() + "\t" + text(entry));
                        docs.newLine();
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                    count.incrementAndGet();
                });
                System.out.println("exported " + folders[i] + ": " + count.get());
            }
        }
        System.out.println("wrote " + count.get() + " documents to " + outDir);
    }

    // Writes the full stored text of the top documents of a run, plus the topics, for scripts/rerank.py
    static void exportCandidates(Path indexPath, Path run, int depth, Path topicsFile, Path outDir) throws IOException {
        Files.createDirectories(outDir);
        int count = 0;

        try (DirectoryReader reader = DirectoryReader.open(FSDirectory.open(indexPath));
             BufferedWriter out = Files.newBufferedWriter(outDir.resolve("candidates.tsv"), StandardCharsets.UTF_8)) {
            IndexSearcher searcher = new IndexSearcher(reader);
            for (String line : Files.readAllLines(run)) {
                String[] cols = line.trim().split("\\s+");     // topic Q0 docno rank score tag
                if (Integer.parseInt(cols[3]) > depth) continue;

                ScoreDoc[] match = searcher.search(new TermQuery(new Term(SearchEngine.ID_FIELD, cols[2])), 1).scoreDocs;
                if (match.length == 0) throw new IOException(cols[2] + " is not in " + indexPath);
                Document doc = searcher.storedFields().document(match[0].doc);

                out.write(String.join("\t", cols[0], cols[2], cols[3], cols[4], oneLine(doc.get("title")), oneLine(doc.get("body"))));
                out.newLine();
                count++;
            }
        }

        try (BufferedWriter out = Files.newBufferedWriter(outDir.resolve("topics.tsv"), StandardCharsets.UTF_8)) {
            for (Topic topic : Parser.parseTopic(topicsFile)) {
                out.write(String.join("\t", topic.number(), oneLine(topic.title()), oneLine(topic.description()),
                    oneLine(QueryBuilder.relevantNarrative(topic.narrative()))));
                out.newLine();
            }
        }
        System.out.println("wrote " + count + " candidates from " + run + " to " + outDir);
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    private static String text(Entry e) {
        String title = e.title() == null ? "" : e.title();
        String body = e.body() == null ? "" : e.body();
        String text = (title + ". " + body).replaceAll("\\s+", " ").trim();
        return text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) : text;
    }
}
