package assignment2;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public class Parser{

    private static final Set<String> FBIS_FIELDS = Set.of(
        "DOCNO", "HT", "HEADER", "DATE1", "TI", "AU", "ABS", "TEXT"
    );


    private static final Set<String> FR_FIELDS = Set.of(
        "DOCNO", "PARENT", "TEXT", "USDEPT", "USBUREAU", "CFRNO", "RINDOCK", "DOCTITLE",
        "AGENCY", "ACTION", "SUMMARY", "DATE", "ADDRESS", "FURTHER", "SUPPLEM", "SIGNER",
        "SIGNJOB", "FRFILING", "BILLING"
    );

    private static final Set<String> FT_FIELDS = Set.of(
        "DOCNO", "PROFILE", "DATE", "HEADLINE", "BYLINE", "DATELINE",
        "TEXT", "PUB", "PAGE", "CO", "CN", "IN", "TP", "PE"
    );

    private static final Set<String> LATIMES_FIELDS = Set.of(
        "DOCNO", "DOCID", "DATE", "SECTION", "LENGTH", "HEADLINE", "BYLINE", "DATELINE",
        "TEXT", "GRAPHIC", "SUBJECT", "TYPE", "CORRECTION", "CORRECTION-DATE"
    );


    static <T> List<T> parse(Path file, Set<String> fieldTags, Function<Map<String, String>, T> mapper) throws IOException {

        List<T> entries = new ArrayList<>();
        String content = Files.readString(file, StandardCharsets.ISO_8859_1);

        int from = 0;
        while (true) {
            int start = content.indexOf("<DOC>", from);
            if (start < 0) break;
            int end = content.indexOf("</DOC>", start);
            if (end < 0) break;
            String block = content.substring(start + 5, end);
            from = end + 6;

            Map<String, String> doc = new HashMap<>();
            for (String tag : fieldTags) {
                doc.put(tag, element(block, tag));
            }
            if (!doc.getOrDefault("DOCNO", "").isEmpty()) {
                entries.add(mapper.apply(doc));
            }
        }

        return entries;
    }

    static List<FBISEntry> parseFBIS(Path file) throws IOException {
    return parse(file, FBIS_FIELDS, d -> new FBISEntry(
        d.get("DOCNO"),
        d.get("HT"),
        d.get("HEADER"),
        d.get("DATE1"),
        d.get("TI"),
        d.get("AU"),
        d.get("ABS"),
        d.get("TEXT")
    ));
}

    static List<FREntry> parseFR(Path file) throws IOException {
        return parse(file, FR_FIELDS, d -> new FREntry(
            d.get("DOCNO"),
            d.get("PARENT"),
            d.get("TEXT"),
            d.get("USDEPT"),
            d.get("USBUREAU"),
            d.get("CFRNO"),
            d.get("RINDOCK"),
            d.get("DOCTITLE"),
            d.get("AGENCY"),
            d.get("ACTION"),
            d.get("SUMMARY"),
            d.get("DATE"),
            d.get("ADDRESS"),
            d.get("FURTHER"),
            d.get("SUPPLEM"),
            d.get("SIGNER"),
            d.get("SIGNJOB"),
            d.get("FRFILING"),
            d.get("BILLING")
        ));
    }

    static List<FTEntry> parseFT(Path file) throws IOException {
        return parse(file, FT_FIELDS, d -> new FTEntry(
            d.get("DOCNO"),
            d.get("PROFILE"),
            d.get("DATE"),
            d.get("HEADLINE"),
            d.get("BYLINE"),
            d.get("DATELINE"),
            d.get("TEXT"),
            d.get("PUB"),
            d.get("PAGE"),
            d.get("CO"),
            d.get("CN"),
            d.get("IN"),
            d.get("TP"),
            d.get("PE")
        ));
    }

    static List<LATimesEntry> parseLATimes(Path file) throws IOException {
        return parse(file, LATIMES_FIELDS, d -> new LATimesEntry(
            d.get("DOCNO"),
            d.get("DOCID."),
            d.get("DATE"),
            d.get("SECTION"),
            d.get("LENGTH"),
            d.get("HEADLINE"),
            d.get("BYLINE"),
            d.get("DATELINE"),
            d.get("TEXT"),
            d.get("GRAPHIC"),
            d.get("SUBJECT"),
            d.get("TYPE"),
            d.get("CORRECTION"),
            d.get("CORRECTION-DATE")
        ));
    }


    private static final Pattern TOP = Pattern.compile("<top>(.*?)</top>", Pattern.DOTALL);
    private static final Pattern NUM = Pattern.compile("Number:\\s*(\\d+)");
    private static final Pattern TITLE = Pattern.compile("<title>(.*?)<desc>", Pattern.DOTALL);
    private static final Pattern DESC = Pattern.compile("Description:(.*?)<narr>", Pattern.DOTALL);
    private static final Pattern NARR = Pattern.compile("Narrative:(.*)", Pattern.DOTALL);

    public static List<Topic> parseTopic(Path file) throws IOException {
        String content = Files.readString(file, StandardCharsets.ISO_8859_1);
        List<Topic> topics = new ArrayList<>();

        Matcher top = TOP.matcher(content);
        while (top.find()) {
            String block = top.group(1);
            Matcher num = NUM.matcher(block);
            if (!num.find()) continue;
            topics.add(new Topic(
                num.group(1).trim(),
                group(TITLE, block),
                group(DESC, block),
                group(NARR, block)
            ));
        }
        return topics;
    }

    private static String group(Pattern p, String block) {
        Matcher m = p.matcher(block);
        return m.find() ? m.group(1).replaceAll("\\s+", " ").trim() : "";
    }

    // Returns content of every <TAG>...</TAG>
    private static String element(String doc, String tag) {
        String open = "<" + tag;
        String close = "</" + tag + ">";
        StringBuilder sb = new StringBuilder();

        int from = 0;
        while (true) {
            int start = doc.indexOf(open, from);
            if (start < 0) break;

            int after = start + open.length();
            if (after >= doc.length()) break;
            char c = doc.charAt(after);
            if (c != '>' && !Character.isWhitespace(c)) {
                from = after;
                continue;
            }

            int openEnd = doc.indexOf('>', after);
            if (openEnd < 0) break;
            int end = doc.indexOf(close, openEnd);
            if (end < 0) break;

            sb.append(Cleaner.clean(doc.substring(openEnd + 1, end))).append(' ');
            from = end + close.length();
        }
        return sb.toString().trim();
    }


    @FunctionalInterface
    interface FileParser {
        List<? extends SourceEntry> parse(Path file) throws IOException;
    }


    static void parseFolder(Path folder, FileParser parser, Consumer<Entry> sink) throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.walk(folder)) {
            files = s.filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString().toLowerCase();
                        return !name.startsWith("read") && !name.startsWith(".");
                    })
                    .sorted()
                    .toList();
        }

        for (Path file : files) {
            List<? extends SourceEntry> entries;
            try {
                entries = parser.parse(file);
            } catch (IOException | RuntimeException e) {
                // One unreadable file shouldn't stop the whole index
                System.err.println("skipped " + file + ": " + e);
                continue;
            }
            for (SourceEntry entry : entries) {
                sink.accept(entry.toEntry());
            }
        }
    }

    static List<Entry> parseQueries(Path file) throws IOException {
        return parseTopic(file).stream().map(Topic::toEntry).toList();
    }

}