package assignment2;

public record FTEntry(
    String docNo,
    String profile,
    String date,
    String headline,
    String byline,
    String dateline,
    String text,
    String pub,
    String page,
    String companies,   // CO tag
    String countries,   // CN tag
    String industries,  // IN tag
    String types,       // TP tag
    String people       // PE tag
) implements SourceEntry {
        
    @Override
    public Entry toEntry() {
        return new Entry(
            docNo,
            "ft",
            headline.replaceFirst("^FT\\s+\\d+\\s+[A-Z]+\\s+\\d+\\s*/\\s*", ""),   // drops the "FT  14 MAY 91 /" prefix
            text,
            date
        );
    }
}