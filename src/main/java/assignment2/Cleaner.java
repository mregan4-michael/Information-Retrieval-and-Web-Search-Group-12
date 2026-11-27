package assignment2;

public class Cleaner {
    // Removes SGML comments and tags 
    static String clean(String s) {
        return entities(s.replaceAll("(?s)<!--.*?-->", " ").replaceAll("<[^>]+>", " ")).trim();
    }

    // FR94 writes characters as SGML entities (&hyph;, &blank;, &sect;), which would otherwise be indexed as words
    static String entities(String s) {
        return s.replace("&hyph;", "-").replace("&amp;", "&").replaceAll("&\\w+;", " ");
    }
}
