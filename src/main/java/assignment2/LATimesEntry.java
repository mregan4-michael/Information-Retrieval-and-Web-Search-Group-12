package assignment2;

public record LATimesEntry(
    String docNo,
    String docId,
    String date,
    String section,
    String length,
    String headline,
    String byline,
    String dateline,
    String text,
    String graphic,
    String subject,
    String type,
    String correction,
    String correctionDate
) implements SourceEntry {
        
    @Override
    public Entry toEntry() {
        return new Entry(
            docNo,
            "latimes",
            headline,
            text + " " + subject + " " + graphic,   // subject index terms and photo captions are useful text too
            date
        );
    }
}

