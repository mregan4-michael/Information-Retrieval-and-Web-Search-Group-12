package assignment2;

public record FREntry(
    String docNo,
    String parent,
    String text,       
    String usDept,
    String usBureau,
    String cfrNo,
    String rinDock,
    String docTitle,
    String agency,
    String action,
    String summary,
    String date,      
    String address,
    String further,
    String supplem,
    String signer,
    String signJob,
    String frFiling,
    String billing 
) implements SourceEntry {

    @Override
    public Entry toEntry() {
        return new Entry(
            docNo, 
            "fr94", 
            docTitle, 
            text, 
            ""
        );
    }
}