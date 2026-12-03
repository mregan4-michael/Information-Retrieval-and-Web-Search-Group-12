package org.cs7is3;

import java.nio.file.Path;
import java.util.List;

import assignment2.Parser;
import assignment2.SearchEngine;
import assignment2.Topic;

/**
 * Searches every topic and writes a TREC run file. Each topic becomes a weighted query
 * (title, description without filler words, positive narrative clauses), scored with
 * BM25F over title and body and expanded with RM3 pseudo-relevance feedback. This runs
 * under BM25, DFR and LM Jelinek-Mercer, and the three rankings are fused with CombSUM.
 */
public class Searcher {

    public void searchTopics(Path indexPath, Path topicsPath, Path outputRun, int numDocs) throws Exception {
        List<Topic> topics = Parser.parseTopic(topicsPath);
        SearchEngine.searchTopics(SearchEngine.SearchType.RM3, indexPath, topics, Indexer.ANALYZER,
            List.of(Indexer.SIMILARITY, SearchEngine.DFR, SearchEngine.LMJM), outputRun, SearchEngine.DEFAULTS.withClauses(true), numDocs);
    }
}
