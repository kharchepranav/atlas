package io.atlas.search;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.stream.Stream;

@RestController
final class SearchController {
    private final SearchEngine engine;
    private final SearchService service;

    SearchController(SearchEngine engine, SearchService service) {
        this.engine = engine;
        this.service = service;
    }

    record Hit(String id, String title, String text, String topic, Integer bm25,
               Integer semantic, Integer hybrid, double fusionScore) {}
    record Results(String query, int corpusSize, String model, int rrfK, int limit,
                   double elapsedMs, List<Hit> hits) {}

    @GetMapping("/api/search")
    Results search(@RequestParam String q, @RequestParam(defaultValue = "10") int limit) {
        long start = System.nanoTime();
        if (q.isBlank() || q.length() > 256 || q.codePoints().noneMatch(Character::isLetterOrDigit)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Enter a query up to 256 characters containing a letter or number.");
        }
        if (limit < 1 || limit > 20) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Limit must be between 1 and 20.");
        }
        String query = q.strip().replaceAll("\\s+", " ");
        var rankings = service.rankings(query);

        // Send the union once. Switching modes requires no extra round trip or inference.
        var hits = Stream.of(rankings.hybrid(), rankings.bm25(), rankings.semantic())
                .flatMap(ids -> ids.stream().limit(limit)).distinct()
                .map(id -> hit(engine.note(id), rankings)).toList();
        return new Results(query, engine.size(), BgeEncoder.MODEL, SearchEngine.RRF_K, limit,
                (System.nanoTime() - start) / 1_000_000.0, hits);
    }

    private static Hit hit(Note note, SearchEngine.Rankings ranks) {
        int keyword = ranks.bm25().indexOf(note.id()) + 1;
        int semantic = ranks.semantic().indexOf(note.id()) + 1;
        int hybrid = ranks.hybrid().indexOf(note.id()) + 1;
        return new Hit(note.id(), note.title(), note.text(), note.topic(),
                keyword == 0 ? null : keyword, semantic == 0 ? null : semantic, hybrid,
                SearchEngine.contribution(keyword) + SearchEngine.contribution(semantic));
    }

    @ExceptionHandler(SearchService.Busy.class)
    ResponseEntity<ProblemDetail> busy() {
        var body = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The model is busy. Try again in one second.");
        return ResponseEntity.status(body.getStatus()).header(HttpHeaders.RETRY_AFTER, "1").body(body);
    }
}
