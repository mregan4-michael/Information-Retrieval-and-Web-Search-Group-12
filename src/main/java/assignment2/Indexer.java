package assignment2;  

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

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

    public static void buildIndex(List<Entry> docs,Path indexPath, Analyzer analyzer, Similarity similarity) throws IOException {
        try (FSDirectory directory = FSDirectory.open(indexPath)) {
            IndexWriterConfig config = new IndexWriterConfig(analyzer);
            config.setSimilarity(similarity);
            config.setOpenMode(IndexWriterConfig.OpenMode.CREATE);
            try (IndexWriter writer = new IndexWriter(directory, config)) {
                for (Entry entry : docs) {
                    Document doc = new Document();
                    doc.add(new StringField(
                        "id", entry.id(), Field.Store.YES
                    ));
                    doc.add(new TextField(
                        "title", entry.title(), Field.Store.YES
                    ));

                    doc.add(new TextField(
                        "body", entry.body(), Field.Store.YES
                    ));
                    writer.addDocument(doc);

                }
            }
        }
    }
}
