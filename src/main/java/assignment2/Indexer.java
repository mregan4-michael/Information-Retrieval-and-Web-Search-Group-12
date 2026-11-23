package assignment2;  

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.similarities.Similarity;
import org.apache.lucene.store.FSDirectory;

public class Indexer {

    private static final String[] FOLDERS = { "fbis", "fr94", "ft", "latimes" };
    private static final Parser.FileParser[] PARSERS = {
        Parser::parseFBIS, Parser::parseFR, Parser::parseFT, Parser::parseLATimes
    };


    //Build Index from memory
    public static void buildIndex(List<Entry> docs, Path indexPath, Analyzer analyzer, Similarity similarity) throws IOException {
        try (IndexWriter writer = openWriter(indexPath, analyzer, similarity)) {
            for (Entry entry : docs) {
                writer.addDocument(toDocument(entry));
            }
        }
    }

    // Build Index as we Parse to save memory
    public static void buildIndex(Path collectionDir, Path indexPath, Analyzer analyzer, Similarity similarity) throws IOException {
        AtomicInteger count = new AtomicInteger();
        try (IndexWriter writer = openWriter(indexPath, analyzer, similarity)) {
            for (int i = 0; i < FOLDERS.length; i++) {
                Parser.parseFolder(collectionDir.resolve(FOLDERS[i]), PARSERS[i], entry -> {
                    try {
                        writer.addDocument(toDocument(entry));
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    if (count.incrementAndGet() % 50000 == 0) System.out.println("indexed " + count.get());
                });
                System.out.println("finished " + FOLDERS[i] + ": " + count.get());
            }
        }
        System.out.println("index written to " + indexPath + " (" + count.get() + " docs)");
    }

    private static IndexWriter openWriter(Path indexPath, Analyzer analyzer, Similarity similarity) throws IOException {
        Files.createDirectories(indexPath);                       
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setSimilarity(similarity);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE);
        config.setRAMBufferSizeMB(256);                         
        return new IndexWriter(FSDirectory.open(indexPath), config);
    }

    private static Document toDocument(Entry entry) {
        Document doc = new Document();
        doc.add(new StringField("id", entry.id(), Field.Store.YES));
        doc.add(new TextField("title", nullToEmpty(entry.title()), Field.Store.YES));
        doc.add(new TextField("body", nullToEmpty(entry.body()), Field.Store.YES));
        return doc;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    

}
