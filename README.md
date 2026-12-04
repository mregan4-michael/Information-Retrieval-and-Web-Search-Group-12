# CS7IS3 Assignment 2: Lucene search engine with neural reranking

A Lucene search engine for the CS7IS3 Assignment 2 collection (FBIS, Federal Register 1994, Financial Times, LA Times; 528,155 documents) and the 50 TREC topics (401-450).

The final system has two stages:

1. **Lucene first stage (Java).** Each topic becomes a weighted query: title, description (filler words removed) and the positive sentences of the narrative. It is scored with BM25F over `title` and `body` (`CombinedFieldQuery`) and expanded with RM3 pseudo-relevance feedback. This produces the top 1000 documents per topic.
2. **Cross-encoder reranking (Python).** The top 500 documents are split into overlapping passages and scored by `BAAI/bge-reranker-v2-m3`, taking the best passage per document (MaxP). The final score mixes the normalised Lucene and reranker scores.

The course leaderboard only runs Java, so the system graded there is the Lucene stage on its own, in its strongest form (see "Leaderboard build"):

- British spellings in the FT are mapped to the American ones of the topics before stemming ("tyres" to "tires", "labour" to "labor").
- The same weighted query, with clause-level narrative filtering and small bonuses for title/description word pairs that appear as a phrase or within 8 words (as in the sequential dependence model).
- One RM3 expansion from the top 10 of the fused first pass, keeping only words seen in at least 2 of those documents and weighting each word by its idf.
- The expanded query is run under BM25, DFR and LM Jelinek-Mercer and fused with CombSUM, and Federal Register (FR94) scores are scaled by 0.7.

Every run file holds the top 1000 documents per topic in TREC format.

| Run                   | File                                                 | Method                                                |
| --------------------- | ---------------------------------------------------- | ----------------------------------------------------- |
| Baseline              | `runs/EnglishAnalyzer_BM25Similarity_basic.run`    | `MultiFieldQueryParser` over title + description    |
| MoreLikeThis feedback | `runs/EnglishAnalyzer_BM25Similarity_prf.run`      | Baseline expanded with terms from the top 5 documents |
| Weighted              | `runs/EnglishAnalyzer_BM25Similarity_weighted.run` | Weighted title/description/narrative query, BM25F     |
| RM3                   | `runs/EnglishAnalyzer_BM25Similarity_rm3.run`      | Weighted query expanded with RM3 (first stage)        |
| Fusion                | `runs/EnglishAnalyzer_Fusion_rm3.run`              | RM3 under BM25, DFR and LM-JM, fused with CombSUM     |
| Leaderboard           | `runs/SpellingAnalyzer_Fusion_rm3.run`             | Fusion on the spelling-normalised index (same as the graded run) |
| **Final**       | `runs/final.run`                                   | RM3 run reranked by the cross-encoder                 |

The same runs are also written for the `SpellingAnalyzer` index (EnglishAnalyzer plus British to American spellings) and the `CustomAnalyzer` index (Krovetz stemmer, Snowball stop words).

## Reproducing the submitted run

With the prerequisites and the dataset in place (sections 1-2), these four commands rebuild `runs/final.run`:

```powershell
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=index"
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=search-rm3"
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=candidates runs/EnglishAnalyzer_BM25Similarity_rm3.run 1000"
python scripts/rerank.py --model BAAI/bge-reranker-v2-m3 --depth 500 --alpha 0.4 --out runs/final.run
```

`runs/final.run` was made with the earlier search settings (shared feedback, word pairs and the FR94 prior came later), so for an exact rebuild check out commit `239ea47` first. `index` also builds the `SpellingAnalyzer` and `CustomAnalyzer` indexes; the final run only needs `index/EnglishAnalyzer`. The cross-encoder scores of the submitted run are kept in `rerank/scores_bge-reranker-v2-m3_td_p150s75m20.tsv`, so the last step only mixes cached scores: it takes seconds and needs no GPU, torch or other Python packages. Without that file `rerank.py` scores every candidate again (section 4). Sections 3-5 explain each step.

## Leaderboard build

The course grader builds a single jar and runs two commands, with no network and no Python:

```bash
mvn clean package
java -jar target/cs7is3-search-1.0.0.jar index  --docs "Assignment Two" --index index/leaderboard
java -jar target/cs7is3-search-1.0.0.jar search --index index/leaderboard --topics topics.txt --output runs/student.run --numDocs 1000
```

`org.cs7is3.App` is the course's entry point. `org.cs7is3.Indexer` builds the `SpellingAnalyzer` index (BM25, k1 0.9, b 0.6), finding `fbis/`, `fr94/`, `ft/` and `latimes/` anywhere up to two levels under `--docs`. `org.cs7is3.Searcher` runs the fused first stage and writes the same run as `search-fusion` does for `SpellingAnalyzer`. On an M1 Max indexing takes about 2 minutes and searching about 12 seconds (the topics run in parallel). The reranker is not part of it: the grader has no GPU, network or Python, and the model is far over its 50 MB repository limit.

## Prerequisites

- JDK 17 or newer
- Maven 3.8+
- Python 3.11+ (only for the reranking step)
- Git
- Optional but recommended: a GPU for the reranking step (Apple Silicon (MPS) and NVIDIA (CUDA) are both picked up automatically)

Check the installed versions:

```powershell
java --version
mvn --version
```

`java --version` must report 17 or newer, and `mvn --version` should show it is running on that same JDK (see the `Java version:` line). If Maven reports an older Java, point `JAVA_HOME` at a newer JDK.

## 1. Get the code

```powershell
git clone https://github.com/mregan4-michael/Information-Retrieval-and-Web-Search-Group-12
cd Information-Retrieval-and-Web-Search-Group-12
```

## 2. Add the dataset

The dataset is not in the repository. Download the files:

- Document collection: https://drive.google.com/file/d/17KpMCaE34eLvdiTINqj1lmxSBSu8BtDP/view
- Topics file: https://drive.google.com/file/d/1CaCtA2RHhW4DP--5HyHnKm9jjqyWvc99/view

Unzip the collection so the four source folders sit in `Assignment Two/Assignment Two/` in the project root, and save the topics file as `topics.txt`:

```
Information-Retrieval-and-Web-Search-Group-12/
├── Assignment Two/
│   └── Assignment Two/
│       ├── fbis/
│       ├── fr94/
│       ├── ft/
│       └── latimes/
├── topics.txt
├── pom.xml
├── scripts/
└── src/
```

If the data already lives somewhere else, symbolic links work too, for example on macOS/Linux:

```bash
mkdir "Assignment Two" && ln -s ../data/docs_collection "Assignment Two/Assignment Two"
ln -s data/topics/topics topics.txt
```

Check the layout is right:

```powershell
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=parse"
```

Expected output:

```
after fbis:    130471
after fr94:    186101
after ft:      396259
after latimes: 528155
```

## 3. Lucene first stage

```powershell
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=index"
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=search-rm3"
```

- `index` builds one index per analyzer in `index/SpellingAnalyzer`, `index/EnglishAnalyzer` and `index/CustomAnalyzer` (about 2 minutes each).
- `search-rm3` writes the RM3 runs. `search`, `search-prf` and `search-weighted` write the other runs from the table above, and `all` does everything.
- `search-fusion` writes the fused runs; the `SpellingAnalyzer` one is what the leaderboard build writes (about 12 seconds per analyzer).
- Each run has 50,000 lines (50 topics x 1000).

## 4. Neural reranking

### 4.1 Python environment

```powershell
python -m venv .venv
.venv\Scripts\Activate.ps1
pip install -r scripts/requirements.txt
```

If PowerShell blocks the activate script, run `Set-ExecutionPolicy -Scope Process RemoteSigned` first. On macOS/Linux use `source .venv/bin/activate`. For an NVIDIA GPU, install the CUDA build of PyTorch first (selector on https://pytorch.org).

### 4.2 Export the candidates and rerank

```powershell
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=candidates runs/EnglishAnalyzer_BM25Similarity_rm3.run 1000"
python scripts/rerank.py --model BAAI/bge-reranker-v2-m3 --depth 500 --alpha 0.4 --out runs/final.run
```

| Step           | Produces                                         | Notes                                                                                                                             |
| -------------- | ------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------- |
| `candidates` | `rerank/candidates.tsv`, `rerank/topics.tsv` | Full stored text of the top documents of a run, and the topics                                                                    |
| `rerank.py`  | `runs/final.run`, `rerank/scores_*.tsv`      | The model is downloaded on first use (~2.3 GB). About 85 minutes on an Apple M1 Max GPU. Scores are cached, so reruns are instant |

`rerank.py` options:

| Option                                                | Default                     | Meaning                                                        |
| ----------------------------------------------------- | --------------------------- | -------------------------------------------------------------- |
| `--model`                                           | `BAAI/bge-reranker-v2-m3` | Any sentence-transformers cross-encoder                        |
| `--depth`                                           | 500                         | How many Lucene results are reranked                           |
| `--alpha`                                           | 0.4                         | Weight of the Lucene score (several values write one run each) |
| `--query`                                           | `td`                      | Topic fields used as the query (`t`, `d`, `n`)           |
| `--passage-words`, `--stride`, `--max-passages` | 150, 75, 20                 | Passage windows (MaxP)                                         |
| `--tag`                                             | `group12`                 | Prefix of the run tag, e.g. `group12_final`                  |

Interrupted runs resume from the cached scores, and a new `--alpha` needs no model at all (torch is only imported when something still has to be scored). Delete `rerank/scores_*.tsv` to score again from scratch.

`bge-reranker-v2-m3` is downloaded at the revision the submitted run was scored with (`REVISIONS` in `rerank.py`), and `scripts/requirements.txt` pins the library versions used.

## 5. Evaluation

trec_eval 10.0 (the latest release) is expected in `trec_eval-10.0/` in the project root. To build it (needs `make` and a C compiler, so macOS/Linux or WSL):

```bash
git clone --depth 1 --branch v10.0 https://github.com/usnistgov/trec_eval trec_eval-10.0
make -C trec_eval-10.0
```

`scripts/evaluate.py` wraps it and prints the leaderboard metrics. By default it reads the qrels from `data/qrels/qrels.assignment2.part1`; use `--qrels <file>` for another qrels file (e.g. the full judgements) and `--trec-eval <path>` for a trec_eval binary somewhere else:

```powershell
python scripts/evaluate.py runs/*.run
python scripts/evaluate.py runs/tune/EnglishAnalyzer/rm3 --cv --top 10
python scripts/evaluate.py runs/EnglishAnalyzer_BM25Similarity_basic.run runs/final.run --sig
```

- `--cv` picks the best setting on topics 401-412 and scores it on 413-425 (and the other way round), so tuning is checked on topics it did not see.
- `--sig` runs paired randomisation tests on per-topic AP against the first run, with Holm correction.
- `--topics` prints per-topic AP.

Or call trec_eval directly:

```
trec_eval-10.0/trec_eval -m map -m P.5 -m ndcg_cut.20 -m recall.1000 <qrels> runs/final.run
```

The released qrels cover topics 401-425; topics 426-450 are held out.

## Results (topics 401-425, qrels part 1)

| Run                             | MAP    | P@5   | NDCG@20 | R@1000 |
| ------------------------------- | ------ | ----- | ------- | ------ |
| Baseline (`basic`)            | 0.2362 | 0.544 | 0.468   | 0.677  |
| MoreLikeThis feedback (`prf`) | 0.2581 | 0.544 | 0.485   | 0.718  |
| Weighted + BM25F                | 0.3424 | 0.680 | 0.587   | 0.780  |
| + RM3 (first stage)             | 0.3745 | 0.696 | 0.607   | 0.819  |
| + clause narrative, fusion      | 0.3847 | 0.720 | 0.611   | 0.836  |
| + British to American spellings | 0.3995 | 0.736 | 0.621   | 0.845  |
| + shared feedback from the fused first pass, 80 terms, lambda 0.4 | 0.4057 | 0.688 | 0.625 | 0.851 |
| + FR94 scores x0.7              | 0.4093 | 0.696 | 0.633   | 0.851  |
| + expansion words in at least 2 feedback docs | 0.4121 | 0.712 | 0.634 | 0.854 |
| + word-pair proximity           | 0.4165 | 0.696 | 0.635   | 0.854  |
| + idf-weighted expansion words (leaderboard) | 0.4206 | 0.704 | 0.629 | 0.865 |
| RM3 + reranking (`final`)       | 0.4068 | 0.760 | 0.652   | 0.819  |

All settings were tuned on these 25 topics (cross-validated MAP of the reranked setting: 0.4045), so the held-out topics 426-450 will likely score lower; they include more of the TREC "hard" topics. The leaderboard settings sit in flat regions (lambda 0.3-0.5, 50-120 terms, FR94 weight 0.6-0.85 and pair weights 0.03-0.08 all score within about 0.005) rather than on the single best run. Against the 0.3847 fusion run the leaderboard run is significantly better (paired randomisation p = 0.002, 19 topics better, 6 worse). The idf weighting on its own is not significant (11 topics better, 14 worse; most of its gain is topics 413 and 415), but it helped at 24 of 27 nearby RM3 settings and on both halves of the topics. The fusion gain over RM3 alone is not significant either (16 better, 9 worse). The rows before the spelling map were run with the settings of their time (commit `239ea47`); the search modes now use the leaderboard settings.

## Main modes

Run with `-Dexec.args=<mode>`:

| Mode                                   | What it does                                                                                                                                              |
| -------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `parse`                              | Parses all collections and prints running document counts                                                                                                 |
| `index`                              | Builds one index per analyzer (Spelling, English, Custom)                                                                                                 |
| `search`                             | Writes the baseline runs                                                                                                                                  |
| `search-prf`                         | Writes the MoreLikeThis feedback runs                                                                                                                     |
| `search-weighted`                    | Writes the weighted-query BM25F runs                                                                                                                      |
| `search-rm3`                         | Writes the RM3 runs                                                                                                                                       |
| `search-fusion`                      | Writes the fused BM25 + DFR + LM-JM runs (the leaderboard search)                                                                                        |
| `all` (default)                      | `index` then all four searches                                                                                                                          |
| `tune <stage> [analyzer]`            | Writes one run per setting to `runs/tune/<analyzer>/<stage>/`. Stages: `query`, `bm25`, `rm3`, `gate`, `fusion`. Analyzer `0` = Spelling, `1` = English, `2` = Custom |
| `candidates <run> <depth>`           | Writes the reranking input                                                                                                                                |
| `export`, `denseindex`, `hybrid` | Dense retrieval experiment (see below)                                                                                                                    |

## Tunable settings

| Setting                                           | Where                           | Value (tuned on 401-425)     |
| ------------------------------------------------- | ------------------------------- | ---------------------------- |
| Title / description / narrative weights           | `SearchEngine.DEFAULTS`       | 2 / 1 / 0.5                  |
| Title field weight in BM25F, BM25F on/off         | `SearchEngine.DEFAULTS`       | 2, on                        |
| RM3 feedback docs / terms / lambda, coverage gate | `SearchEngine.DEFAULTS`       | 10 / 80 / 0.4, gate off (0)  |
| Feedback docs a word must appear in, shared feedback from the fused first pass | `SearchEngine.DEFAULTS` | 2, on |
| Expansion word weighting                          | `RelevanceModel.expand`       | RM1 weight x log(N / df)     |
| Word-pair proximity weight (ordered and unordered each) | `SearchEngine.DEFAULTS`  | 0.05                         |
| FR94 score weight                                 | `SearchEngine.DEFAULTS`       | 0.7                          |
| British to American spellings                     | `src/main/resources/assignment2/british_spellings.txt` | about 1,300 word forms |
| BM25 parameters                                   | `Main.SIMILARITIES`, `org.cs7is3.Indexer` | k1 = 0.9, b = 0.6 |
| Models fused in the leaderboard search            | `SearchEngine.DFR`, `SearchEngine.LMJM` | DFR In-L-H2, LM-JM lambda 0.7 |
| Clause-level narrative filtering                  | `SearchEngine.DEFAULTS`       | on                           |
| Filler words                                      | `QueryBuilder.FILLER`         |                              |
| Reranker model, depth, Lucene weight alpha        | `scripts/rerank.py` arguments | bge-reranker-v2-m3, 500, 0.4 |

## Dense retrieval (experimental, not part of the final run)

`export`, `denseindex` and `hybrid` build an `all-MiniLM-L6-v2` HNSW index and fuse it with BM25 using Reciprocal Rank Fusion. They need `scripts/embed.py`, which is not in the repository yet, to turn `embeddings/docs.tsv` into `embeddings/vectors.f32`, `topic_vectors.f32` and `topic_ids.txt` (little-endian float32, unit-normalised).

## Troubleshooting

- **`NoSuchFileException: Assignment Two\Assignment Two\fbis`**: the dataset folder is in the wrong place. Run `parse` from the project root and see section 2.
- **`IndexNotFoundException`**: run `index` first; every search mode reads `index/<Analyzer>`. Indexes built before the spelling map was added need `index/SpellingAnalyzer` built.
- **`indexCreatedVersionMajor is in the future: 10`**: the index was built before the switch to Lucene 9.9.2. Delete `index/` and run `index` again.
- **`rerank.py` is slow**: it prints one line per topic. On CPU only, use `--depth 50` or a smaller model such as `cross-encoder/ms-marco-MiniLM-L12-v2`.
- **Out of memory in Java**: run Maven with more heap, e.g. `$env:MAVEN_OPTS="-Xmx8g"` before the command.

## Project layout

```
src/main/java/org/cs7is3/
  App.java            course entry point for the leaderboard jar (index, search)
  Indexer.java        builds the leaderboard index with the classes below
  Searcher.java       fused first stage for the leaderboard run
src/main/java/assignment2/
  Main.java           modes and tuning grids
  Parser.java         SGML parsing for the four collections and the topics
  *Entry.java         per-collection records mapped to Entry
  Topic.java          topic record
  Cleaner.java        tag and SGML entity stripping
  Indexer.java        Lucene index (title, body)
  SearchEngine.java   searches, CombSUM fusion and run writing
  QueryBuilder.java   weighted topic queries, sentence/clause narrative filtering, BM25F, word-pair proximity
  SpellingAnalyzer.java  EnglishAnalyzer with British to American spellings
  RelevanceModel.java RM3 pseudo-relevance feedback
src/main/resources/assignment2/british_spellings.txt   spelling map used by SpellingAnalyzer
  Exporter.java       text export for reranking (and embedding)
  DenseIndexer.java   Lucene HNSW vector index (experimental)
  Hybrid.java         dense search and Reciprocal Rank Fusion (experimental)
scripts/rerank.py     cross-encoder MaxP reranking
scripts/evaluate.py   trec_eval wrapper, cross-validation and significance tests
```
