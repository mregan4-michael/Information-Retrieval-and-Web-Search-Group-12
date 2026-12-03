package assignment2;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.LowerCaseFilter;
import org.apache.lucene.analysis.StopFilter;
import org.apache.lucene.analysis.TokenFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.en.EnglishPossessiveFilter;
import org.apache.lucene.analysis.en.PorterStemFilter;
import org.apache.lucene.analysis.standard.StandardTokenizer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;

// EnglishAnalyzer with one extra step before stemming: British spellings become American ones.
// The FT is British and the topics are American, so "tyres" never matched "tires" and "labour" never matched "labor"
public class SpellingAnalyzer extends Analyzer {

    private static final Map<String, String> SPELLINGS = load("british_spellings.txt");

    @Override
    protected TokenStreamComponents createComponents(String fieldName) {
        StandardTokenizer source = new StandardTokenizer();
        TokenStream result = new EnglishPossessiveFilter(source);
        result = new LowerCaseFilter(result);
        result = new AmericanSpelling(result);
        result = new StopFilter(result, EnglishAnalyzer.ENGLISH_STOP_WORDS_SET);
        result = new PorterStemFilter(result);
        return new TokenStreamComponents(source, result);
    }

    @Override
    protected TokenStream normalize(String fieldName, TokenStream in) {
        return new LowerCaseFilter(in);
    }

    private static final class AmericanSpelling extends TokenFilter {
        private final CharTermAttribute term = addAttribute(CharTermAttribute.class);

        AmericanSpelling(TokenStream input) {
            super(input);
        }

        @Override
        public boolean incrementToken() throws IOException {
            if (!input.incrementToken()) return false;
            String american = SPELLINGS.get(term.toString());
            if (american != null) term.setEmpty().append(american);
            return true;
        }
    }

    // One "british => american" pair per line, lines starting with # are comments
    private static Map<String, String> load(String file) {
        Map<String, String> spellings = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                SpellingAnalyzer.class.getResourceAsStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] pair = line.split("=>");
                spellings.put(pair[0].trim(), pair[1].trim());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return spellings;
    }
}
