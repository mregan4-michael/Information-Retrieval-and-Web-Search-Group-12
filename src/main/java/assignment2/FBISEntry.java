package assignment2;

public record FBISEntry(
    String docNo,
    String ht,
    String header,  
    String date1,
    String ti,       // title
    String au,       // author
    String abs,      // abstract
    String text
) implements SourceEntry {

    @Override
    public Entry toEntry() {
        return new Entry(
            docNo, 
            "fbis", 
            ti, 
            text, 
            date1
        );
    }
}