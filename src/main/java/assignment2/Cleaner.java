package assignment2;

public class Cleaner {
    // Removes SGML comments and tags 
    static String clean(String s) {
        return s.replaceAll("(?s)<!--.*?-->", " ").replaceAll("<[^>]+>", " ").trim();
    }
}