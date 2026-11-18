package assignment2;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

public class Indexer {

    static void build(Path collectionDir, Path indexDir) throws IOException {
        Analyzer analyzer = Searcher.analyzer();
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setSimilarity(Searcher.similarity());
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE);
        config.setRAMBufferSizeMB(256);

        AtomicInteger count = new AtomicInteger();
        try (Directory dir = FSDirectory.open(indexDir);
             IndexWriter writer = new IndexWriter(dir, config)) {

            Parser.FileParser[] parsers = {
                Parser::parseFBIS, Parser::parseFR, Parser::parseFT, Parser::parseLATimes
            };
            String[] folders = {"fbis", "fr94", "ft", "latimes"};

            for (int i = 0; i < folders.length; i++) {
                Parser.parseFolder(collectionDir.resolve(folders[i]), parsers[i], entry -> {
                    try {
                        writer.addDocument(toDocument(entry));
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                    int n = count.incrementAndGet();
                    if (n % 50000 == 0) System.out.println("indexed " + n);
                });
                System.out.println("finished " + folders[i] + ": " + count.get());
            }
        }
        System.out.println("index written to " + indexDir + " (" + count.get() + " docs)");
    }

    private static Document toDocument(Entry e) {
        Document doc = new Document();
        doc.add(new StringField("docno", e.id(), Field.Store.YES));
        doc.add(new StringField("source", e.source(), Field.Store.YES));
        doc.add(new TextField("title", nullToEmpty(e.title()), Field.Store.NO));
        doc.add(new TextField("body", nullToEmpty(e.body()), Field.Store.NO));
        return doc;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
