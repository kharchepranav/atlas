# Atlas · Local hybrid search

Atlas ranks engineering notes using three retrieval methods and shows how each note earned its rank. It runs a quantized English transformer inside a Java 21 Spring Boot service. No API key, Python process or external database is needed.

![Atlas search and rank inspector](docs/search.png)

## Run it

Install **JDK 21**. The Maven wrapper downloads Maven, libraries and model weights on the first build. Use `mvnw.cmd` in place of `./mvnw` on Windows.

```bash
./mvnw verify
java -jar target/atlas-1.0.0.jar
```

Open [localhost:3000](http://localhost:3000). If you already have the packaged JAR, skip the build and run `java -jar atlas-1.0.0.jar` in a writable directory. Use `--server.port=9090` to change the port. The JAR includes native ONNX Runtime and tokenizer libraries. This build was verified on Linux x86-64.

### A 60-second demo

1. Search for **How do I avoid charging customers twice?** Switch between Keyword, Semantic and Hybrid. The payment note moves from second in BM25 to first in hybrid search on the bundled corpus.
2. Click any result to inspect its rank contributions. Click the selected note again to read it. On phones, tap once to see the note and its scores.
3. Try **What if a customer is billed twice?** The payment note wins semantic search but has no keyword match. Other notes receive credit from both sources and push it down in the combined ranking. This is a real failure case for equal-weight fusion.
4. Open **Benchmark** for an independent comparison on scientific abstracts. Those metrics apply to the benchmark corpus, separate from the 48 original engineering notes.

## Evaluation

The [benchmark view](docs/benchmark.png) summarizes the results. The [saved report](src/main/resources/static/scifact.json) contains every query ID, relevance judgment and top-ten list for the **300 test queries and 5,183 documents** in [BEIR SciFact](https://github.com/beir-cellar/beir). Higher values are better.

| Method | nDCG@10 | Recall@10 | MRR@10 |
| --- | ---: | ---: | ---: |
| BM25 | 0.6826 | 0.8173 | 0.6464 |
| Semantic | 0.6970 | 0.8146 | 0.6660 |
| Hybrid | **0.7249** | **0.8629** | **0.6881** |

Hybrid improved mean nDCG@10 by **6.2% relative to BM25**. Of 300 queries, 69 improved, 202 tied and 29 regressed. The per-query differences are worth inspecting before choosing a ranking strategy.

- **nDCG@10** discounts hits at lower ranks, normalized against the ideal top ten for each query.
- **Recall@10** measures the share of all judged relevant documents retrieved in the first ten.
- **MRR@10** averages the reciprocal of the first hit's rank. A miss scores zero.

Every judged test query has equal weight. Unjudged documents count as nonrelevant. The evaluator passes only query text to the search engine and reads no training labels. It uses one fixed parameter set. The results do not establish performance on other domains or production workloads.

### Reproduce

Run `./scripts/benchmark.sh` from a Bash shell with curl, unzip and either sha256sum or shasum. It verifies the public archive, builds the JAR and writes `target/scifact.json`. Allow several minutes for the first CPU indexing pass. Subsequent runs reuse the Lucene snapshot. Native inference and graph search can yield slightly different rankings across machines.

With an already extracted BEIR SciFact directory, run the Java CLI directly.

```bash
java -Xmx1g -jar target/atlas-1.0.0.jar evaluate .atlas/scifact target/scifact.json
```

The directory must contain `corpus.jsonl`, `queries.jsonl` and `qrels/test.tsv`. The CLI writes its index to `.atlas-index` inside that directory. To refresh the UI report, review the new file, copy it to `src/main/resources/static/scifact.json` and rebuild.

## How a query works

1. **Index.** Atlas reads the JSONL corpus into memory. It indexes the title and body together with Lucene's English analyzer and embeds the same text with [BGE-small-en-v1.5](https://huggingface.co/BAAI/bge-small-en-v1.5). A SHA-256 fingerprint covers document content, order and a versioned index configuration. A failed rebuild does not publish a partial snapshot.
2. **Retrieve.** Lucene BM25 scores matching terms. The quantized ONNX encoder prefixes queries with the BGE retrieval instruction, takes the first token's 384-dimensional representation and normalizes it. Lucene searches normalized vectors by dot product with its HNSW index. Only the first 256 tokens, including special tokens, reach the model. BM25 sees the full text.
3. **Fuse.** Each list contributes at most 50 candidates. Reciprocal rank fusion adds `1 / (10 + rank)` for each appearance. Missing entries contribute zero. An item ranked second and first earns `1/12 + 1/11 = 0.1742`. Ties are broken by document ID. The score is useful for ordering within one query.
4. **Serve.** Caffeine coalesces identical requests and caches up to 512 rankings for ten minutes. A semaphore bounds concurrent uncached rankings to between one and four based on available CPUs. Excess work receives HTTP 503 with `Retry-After: 1`. The browser receives all three rankings in one response.

Core code lives in [SearchEngine](src/main/java/io/atlas/search/SearchEngine.java), [BgeEncoder](src/main/java/io/atlas/search/BgeEncoder.java), [AtlasIndex](src/main/java/io/atlas/search/AtlasIndex.java) and [Evaluation](src/main/java/io/atlas/search/Evaluation.java).

## API

```bash
curl -G http://localhost:3000/api/search \
  --data-urlencode 'q=How do I avoid charging customers twice?' \
  --data 'limit=5'
```

`q` accepts 1–256 UTF-16 code units including at least one letter or digit. `limit` ranges from 1 to 20 per method, default 10. Invalid requests return HTTP 400. The `hits` array is the union of the three top lists. To obtain one list, keep ranks from 1 through `limit` in the chosen field (`bm25`, `semantic` or `hybrid`) and sort ascending. A null rank means the item was absent from that candidate list.

`elapsedMs` is server-side search and result assembly time, including cache lookups. It excludes HTTP serialization, network time and browser rendering. Inspect health at `/actuator/health`. After searching, `/actuator/metrics/atlas.rank.duration` counts and times cache misses that reached the engine, and `/actuator/metrics/atlas.rank.rejected` counts capacity rejections.

## Use your own notes

Create a UTF-8 file with one JSON object per line. Provide a unique string ID, nonempty title and text, and optionally a topic.

```json
{"_id":"orders-01","title":"Order retries","text":"A retry must reuse the original order key.","topic":"Reliability"}
```

```bash
java -jar target/atlas-1.0.0.jar --atlas.corpus=file:./notes.jsonl --atlas.index=.atlas/my-notes
```

Choose a dedicated index directory. Restart after editing the corpus. The UI examples assume backend engineering notes.

## Operational limits

This is a single-node, read-only portfolio service. It keeps the original corpus in memory and builds the index before serving requests. For larger corpora, stream ingestion into versioned snapshots, store note content outside the JVM heap and swap warmed readers. Long documents would benefit from passage-level indexing. A nearest-neighbor query can return weak matches even for an unrelated question.

Use the demo on a trusted machine. It has no authentication or tenant isolation. Queries appear in URLs and in a short-lived process cache. For a public deployment, protect actuator endpoints and add authentication, request rate limiting and an explicit query retention policy.

[Source and license notes](docs/sources.md) cover third-party assets.
