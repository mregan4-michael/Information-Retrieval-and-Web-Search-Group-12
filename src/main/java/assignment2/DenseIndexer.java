package assignment2;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.KnnFloatVectorField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.VectorSimilarityFunction;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

public class DenseIndexer {

    static final String VECTOR_FIELD = "vec";

    static void build(Path embeddingsDir, Path indexDir) throws IOException {
        Path docnosFile = embeddingsDir.resolve("docnos.txt");
        Path vectorsFile = embeddingsDir.resolve("vectors.f32");

        long numDocs;
        try (var lines = Files.lines(docnosFile, StandardCharsets.UTF_8)) {
            numDocs = lines.count();
        }
        int dims = (int) (Files.size(vectorsFile) / 4 / numDocs);
        if ((long) dims * 4 * numDocs != Files.size(vectorsFile)) {
            throw new IOException("vectors.f32 has " + Files.size(vectorsFile) + " bytes, which is not "
                + numDocs + " rows of whole float vectors; has embed.py finished?");
        }
        System.out.println("indexing " + numDocs + " vectors of " + dims + " dimensions");

        IndexWriterConfig config = new IndexWriterConfig();
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE);
        config.setRAMBufferSizeMB(512);

        try (Directory dir = FSDirectory.open(indexDir);
             IndexWriter writer = new IndexWriter(dir, config);
             BufferedReader docnos = Files.newBufferedReader(docnosFile, StandardCharsets.UTF_8);
             DataInputStream vectors = new DataInputStream(new BufferedInputStream(Files.newInputStream(vectorsFile), 1 << 20))) {

            byte[] row = new byte[dims * 4];
            String docno;
            int n = 0;
            while ((docno = docnos.readLine()) != null) {
                vectors.readFully(row);
                float[] vec = new float[dims];
                ByteBuffer.wrap(row).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(vec);

                Document doc = new Document();
                doc.add(new StringField(SearchEngine.ID_FIELD, docno, Field.Store.YES));
                doc.add(new KnnFloatVectorField(VECTOR_FIELD, vec, VectorSimilarityFunction.DOT_PRODUCT));
                writer.addDocument(doc);

                if (++n % 50000 == 0) System.out.println("indexed " + n);
            }
            System.out.println("merging segments...");
        }
        System.out.println("dense index written to " + indexDir);
    }
}
