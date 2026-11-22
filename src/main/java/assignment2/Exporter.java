package assignment2;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

public class Exporter {

    static final int MAX_CHARS = 1000;

    static void export(Path collectionDir, Path outDir) throws IOException {
        Files.createDirectories(outDir);
        AtomicInteger count = new AtomicInteger();

        try (BufferedWriter docs = Files.newBufferedWriter(outDir.resolve("docs.tsv"), StandardCharsets.UTF_8);
             BufferedWriter docnos = Files.newBufferedWriter(outDir.resolve("docnos.txt"), StandardCharsets.UTF_8)) {

            Parser.FileParser[] parsers = {
                Parser::parseFBIS, Parser::parseFR, Parser::parseFT, Parser::parseLATimes
            };
            String[] folders = {"fbis", "fr94", "ft", "latimes"};

            for (int i = 0; i < folders.length; i++) {
                Parser.parseFolder(collectionDir.resolve(folders[i]), parsers[i], entry -> {
                    try {
                        docnos.write(entry.id());
                        docnos.newLine();
                        docs.write(entry.id() + "\t" + text(entry));
                        docs.newLine();
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                    count.incrementAndGet();
                });
                System.out.println("exported " + folders[i] + ": " + count.get());
            }
        }
        System.out.println("wrote " + count.get() + " documents to " + outDir);
    }

    private static String text(Entry e) {
        String title = e.title() == null ? "" : e.title();
        String body = e.body() == null ? "" : e.body();
        String text = (title + ". " + body).replaceAll("\\s+", " ").trim();
        return text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) : text;
    }
}
