package org.cs7is3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.search.similarities.Similarity;

import assignment2.SpellingAnalyzer;

/**
 * Builds the index with the parser and indexer in the assignment2 package:
 * one document per DOCNO with a title and a body field, EnglishAnalyzer (plus British to American
 * spellings) and BM25.
 */
public class Indexer {

    // Shared with Searcher so the topics are analysed the same way as the documents
    static final Analyzer ANALYZER = new SpellingAnalyzer();
    static final Similarity SIMILARITY = new BM25Similarity(0.9f, 0.6f);     // tuned on topics 401-425 (default 1.2, 0.75)

    public void buildIndex(Path docsPath, Path indexPath) throws IOException {
        assignment2.Indexer.buildIndex(collectionDir(docsPath), indexPath, ANALYZER, SIMILARITY);
    }

    // The dataset folder may hold fbis/, fr94/, ft/ and latimes/ directly or one level further down
    private static Path collectionDir(Path docsPath) throws IOException {
        if (Files.isDirectory(docsPath.resolve("fbis"))) return docsPath;
        try (Stream<Path> dirs = Files.walk(docsPath, 2)) {
            return dirs.filter(dir -> Files.isDirectory(dir.resolve("fbis")))
                .findFirst()
                .orElseThrow(() -> new IOException("no fbis/ folder found under " + docsPath));
        }
    }
}
