package assignment2;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.search.similarities.Similarity;
import org.apache.lucene.store.FSDirectory;



public class SearchEngine {
    
    public static void search(Path indexPath, List<Entry> queries, boolean querySet, Analyzer analyzer, Similarity similarity, Path outputPath, float titleBoost, float bodyBoost) throws Exception{
        try (FSDirectory directory = FSDirectory.open(indexPath);
            DirectoryReader reader = DirectoryReader.open(directory);
            PrintWriter output = new PrintWriter(Files.newBufferedWriter(outputPath))) {
            IndexSearcher searcher = new IndexSearcher(reader);
            searcher.setSimilarity(similarity);
            Map<String, Float> boosts = new HashMap<>();

            boosts.put("title", titleBoost);
            boosts.put("body", bodyBoost);

            MultiFieldQueryParser parser = new MultiFieldQueryParser(
                new String[]{"title", "body"},
                analyzer,
                boosts
            );
            
            if(querySet){ 
                searchQuerySet(queries, parser, searcher, output);
            }else{
                searchQuery(queries.get(0), analyzer, parser, searcher, output);
            }
        }
    }

    public static void searchQuerySet(List<Entry> queries, MultiFieldQueryParser parser, IndexSearcher searcher, PrintWriter output) throws Exception {
        for (int i=0;i<queries.size();i++){
                searchQuery(queries.get(i), parser, searcher, output, i+1);

            }
    }

    public static void searchQuery(Entry queryObject, MultiFieldQueryParser parser, IndexSearcher searcher, PrintWriter output, int queryNumber) throws Exception {
        String queryText = queryObject.body();
        Query query = parser.parse(QueryParser.escape(queryText));
        TopDocs results = searcher.search(query, 50);
        int rank = 1;

        for(ScoreDoc hit: results.scoreDocs){
            String docId = searcher.storedFields().document(hit.doc).get("id");
            output.printf(Locale.US, "%d Q0 %s %d %.6f lucene%n", queryNumber, docId, rank++, hit.score);
        }    
    }

    public static void searchQuery(Entry queryObject, Analyzer analyzer, MultiFieldQueryParser parser, IndexSearcher searcher, PrintWriter output) throws Exception {
        String queryText = queryObject.body();
        Query query = parser.parse(QueryParser.escape(queryText));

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

        TopDocs results = searcher.search(query, 5);
        int rank = 1;

        for(ScoreDoc hit: results.scoreDocs){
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
