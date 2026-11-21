package assignment2;

import java.io.*;
import java.nio.file.*;
import java.util.*;

import javax.swing.plaf.multi.MultiInternalFrameUI;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;

import org.apache.lucene.search.*;
import org.apache.lucene.search.similarities.Similarity;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.queryparser.flexible.standard.processors.MultiFieldQueryNodeProcessor;
import org.apache.lucene.search.similarities.Independence;



public class SearchEngine {
    
    public static void search(Path indexPath, List<Map.Entry> queries, Analyzer analyzer, Similarity similarity, Path outputPath, float titleBoost, float bodyBoost) throws Exception{
        try (FSDirectory directory = FSDirectory.open(indexPath);
            DirectoryReader reader = DirectoryReader.open(directory);
            PrintWriter output = new PrintWriter(Files.newBufferedWriter(outputPath))) {
            IndexSearcher searcher = IndexSearcher(reader);
            searcher.setSimilarity(similarity);
            Map<String, Float> boosts = new HashMap<>();

            boosts.put("title", titleBoost);
            boosts.put("body", bodyBoost);

            MultiFieldQueryParser parser = new MultiFieldQueryParser(
                new String[]{"title, body"},
                analyzer,
                boosts
            );

            for (int i=0;i<queries.size();i++){
                String queryText = queries.get(i).body();
                Query query = parser.parse(QueryParser.escape(queryText));
                TopDocs results = searcher.search(query, 50);
                int rank = 1;

                for(ScoreDoc hit: results.scoreDocs){
                    String docId = searcher.storedFields().document(hit.doc).get("id");
                    output.printf(Locale.US, "%d Q0 %s %d %.6f lucene%n", i+1, docId, rank++, hit.score);

                }
            }
        }
    }

    public static void searchingSingleQuery(Path indexPath, String queryText, Analyzer analyzer, Similarity similarity, float titleBoost, float bodyBoost) throws Exception {
            try (FSDirectory directory = FSDirectory.open(indexPath);
                DirectoryReader reader = DirectoryReader.open(directory)) {

            IndexSearcher searcher = new IndexSearcher(reader);
            searcher.setSimilarity(similarity);
 
            Map<String, Float> boosts = new HashMap<>();
            boosts.put("title", titleBoost);
            boosts.put("body", bodyBoost);

            MultiFieldQueryParser parser = new MultiFieldQueryParser(
                new String[]{"title", "body", "author", "bibliography"}, 
                analyzer, 
                boosts
            );

            Query query = parser.parse(QueryParser.escape(queryText));
            TopDocs results = searcher.search(query, 3);

            System.out.println("\nSearch query: " + queryText);
            System.out.print("Cleaned query: ");
            try (var stream = analyzer.tokenStream("body", queryText)) {
                var terms = stream.addAttribute(CharTermAttribute.class);
                List<String> cleaned = new ArrayList<>();
                stream.reset();
                while (stream.incrementToken()) cleaned.add(terms.toString());
                stream.end();
                System.out.println(String.join(", ", cleaned));
            }

            System.out.println("Total matching documents: " + results.totalHits.value());
    
            int rank = 1; //track rank

            // Print the top 3 results
            for (ScoreDoc hit: results.scoreDocs){
                var doc = searcher.storedFields().document(hit.doc);
                System.out.println("\n============================================================");
                System.out.println("Rank: " + rank++);
                System.out.printf(Locale.US, "Relevance Score: %.6f%n", hit.score);
                System.out.println("Document ID: " + doc.get("id"));
                System.out.println("Title: " + doc.get("title"));
                System.out.println("\nContent:\n" + doc.get("body"));
                System.out.println("============================================================");
            }

            if (results.scoreDocs.length == 0) {
                System.out.println("No matching documents found.");
            }
        }
    }
}
