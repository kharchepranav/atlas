package io.atlas.search;

import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@SpringBootApplication
public class AtlasApplication {
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("evaluate")) {
            if (args.length != 3) throw new IllegalArgumentException("Usage: evaluate DATASET_DIRECTORY REPORT.json");
            var dataset = Path.of(args[1]);
            try (var encoder = new BgeEncoder();
                 var directory = FSDirectory.open(dataset.resolve(".atlas-index"));
                 var corpus = Files.newInputStream(dataset.resolve("corpus.jsonl"));
                 var engine = new SearchEngine(directory, corpus, encoder)) {
                Evaluation.run(engine, dataset, Path.of(args[2]));
            }
        } else {
            SpringApplication.run(AtlasApplication.class, args);
        }
    }

    @Bean
    BgeEncoder encoder() throws IOException {
        return new BgeEncoder();
    }

    @Bean
    Directory indexDirectory(@Value("${atlas.index:.atlas/index}") Path path) throws IOException {
        return FSDirectory.open(path);
    }

    @Bean
    SearchEngine searchEngine(Directory directory, BgeEncoder encoder,
                              @Value("${atlas.corpus:classpath:demo.jsonl}") Resource corpus) throws IOException {
        return new SearchEngine(directory, corpus.getInputStream(), encoder);
    }
}
