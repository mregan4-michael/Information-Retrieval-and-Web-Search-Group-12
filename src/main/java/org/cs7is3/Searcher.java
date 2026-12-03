package org.cs7is3;

import java.nio.file.Path;
import java.util.List;

import assignment2.Parser;
import assignment2.SearchEngine;
import assignment2.Topic;

/**
 * Runs every topic and writes a TREC run file. Each topic gets turned into a weighted query
 * (title, description minus the filler words, and the positive bits of the narrative),
 * scored with BM25F over title and body and expanded with RM3. We do this with BM25, DFR
 * and LM Jelinek-Mercer, then fuse the three rankings with CombSUM.
 */
public class Searcher {

    public void searchTopics(Path indexPath, Path topicsPath, Path outputRun, int numDocs) throws Exception {
        List<Topic> topics = Parser.parseTopic(topicsPath);
        SearchEngine.searchTopics(SearchEngine.SearchType.RM3, indexPath, topics, Indexer.ANALYZER,
            List.of(Indexer.SIMILARITY, SearchEngine.DFR, SearchEngine.LMJM), outputRun, SearchEngine.DEFAULTS.withClauses(true), numDocs);
    }
}
