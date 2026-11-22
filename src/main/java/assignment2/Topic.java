package assignment2;

public record Topic(
    String number,
    String title,
    String description,
    String narrative
) implements SourceEntry {

    @Override
    public Entry toEntry() {
        return new Entry(
            number, 
            "Topic", 
            title, 
            description, 
            ""
        );
    }
}
