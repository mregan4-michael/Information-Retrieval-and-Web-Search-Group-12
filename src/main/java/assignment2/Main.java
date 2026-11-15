package assignment2;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

public class Main {

    public static void main(String[] args) throws Exception {

        Path collectionDir = Paths.get("Assignment Two", "Assignment Two");
        Path fbis = collectionDir.resolve("fbis");
        Path fr94 = collectionDir.resolve("fr94");
        Path ft = collectionDir.resolve("ft");
        Path latimes = collectionDir.resolve("latimes");

        List<Entry> docs = new ArrayList<>();

        Parser.parseFolder(fbis, Parser::parseFBIS, docs::add);
        System.out.println("after fbis:    " + docs.size());

        Parser.parseFolder(fr94, Parser::parseFR, docs::add);
        System.out.println("after fr94:    " + docs.size());

        Parser.parseFolder(ft, Parser::parseFT, docs::add);
        System.out.println("after ft:      " + docs.size());

        Parser.parseFolder(latimes, Parser::parseLATimes, docs::add);
        System.out.println("after latimes: " + docs.size());
    }
}