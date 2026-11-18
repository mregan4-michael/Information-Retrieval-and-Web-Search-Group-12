# CS7IS3 Assignment 2: Lucene search engine with hybrid dense retrieval

A Lucene search engine for the CS7IS3 Assignment 2 collection (FBIS, Federal Register 1994, Financial Times, LA Times; 528,155 documents) and the 50 TREC topics (401-450).

Three retrieval runs are produced, each with the top 1000 documents per topic in TREC format:

| Run    | File                     | Method                                                              |
| ------ | ------------------------ | ------------------------------------------------------------------- |
| BM25   | `runs/bm25_baseline.run` | Lucene BM25 over `title` and `body` with `EnglishAnalyzer`          |
| Dense  | `runs/dense_minilm.run`  | `all-MiniLM-L6-v2` embeddings, Lucene HNSW nearest-neighbour search |
| Hybrid | `runs/hybrid_rrf.run`    | BM25 and dense rankings fused with Reciprocal Rank Fusion (k=60)    |

## Prerequisites

- JDK 21
- Maven 3.8+
- Python 3.9+ (only for the embedding step)
- Git
- Optional but strongly recommended: an NVIDIA GPU for the embedding step

Check the installed versions:

```powershell
java --version
mvn --version
```

`java --version` must report 21 or newer, and `mvn --version` should show it is running on that same JDK (see the `Java version:` line). If Maven reports an older Java, point `JAVA_HOME` at the JDK 21 install.

## 1. Get the code

```powershell
git clone <repo-url>
cd Information-Retrieval-and-Web-Search-Group-12
git checkout <branch-name>
```

## 2. Add the dataset

The dataset is not in the repository. Download the files:

- Document collection: https://drive.google.com/file/d/17KpMCaE34eLvdiTINqj1lmxSBSu8BtDP/view
- Topics file: https://drive.google.com/file/d/1CaCtA2RHhW4DP--5HyHnKm9jjqyWvc99/view

Unzip the collection so the folders sit directly in the project root:

```
Information-Retrieval-and-Web-Search-Group-12/
├── Assignment Two/
│   ├── fbis/
│   ├── fr94/
│   ├── ft/
│   └── latimes/
├── topics.txt
├── pom.xml
├── scripts/
└── src/
```

`topics.txt` is the topics file from the link above, saved in the project root under the name `topics.txt` (the downloaded file may be called just `topics`, so rename it). It is required by the `search`, `embed.py` and `hybrid` steps.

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

## 3. Lexical baseline (BM25)

```powershell
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=index"
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=search"
```

- `index` builds the BM25 index in `index/` (a few minutes).
- `search` writes `runs/bm25_baseline.run`. It should contain 50,000 lines (50 topics x 1000).

## 4. Hybrid dense retrieval

### 4.1 Python environment

```powershell
python -m venv .venv
.venv\Scripts\Activate.ps1
```

If PowerShell blocks the activate script, run `Set-ExecutionPolicy -Scope Process RemoteSigned` first.

Install PyTorch, then `sentence-transformers`.

**With an NVIDIA GPU** (install the CUDA build first, otherwise pip may install a CPU-only PyTorch):

```powershell
nvidia-smi
pip install torch --index-url https://download.pytorch.org/whl/cu126
pip install sentence-transformers
python -c "import torch; print(torch.cuda.is_available(), torch.cuda.get_device_name(0))"
```

The last command must print `True` and the GPU name. If the CUDA version does not suit your driver, use the command from the selector on https://pytorch.org.

**CPU only:**

```powershell
pip install sentence-transformers
```

Embedding 528k documents on a CPU takes hours.

### 4.2 Export, embed, build the vector index, run

```powershell
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=export"
python scripts/embed.py
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=denseindex"
mvn compile exec:java "-Dexec.mainClass=assignment2.Main" "-Dexec.args=hybrid"
```

| Step                      | Produces                                                       | Notes                                                                           |
| ------------------------- | -------------------------------------------------------------- | ------------------------------------------------------------------------------- |
| `export`                  | `embeddings/docs.tsv`, `embeddings/docnos.txt`                 | Must finish and print `wrote 528155 documents`                                  |
| `python scripts/embed.py` | `embeddings/vectors.f32`, `topic_vectors.f32`, `topic_ids.txt` | Slow step. Prints progress. Safe to stop and rerun, it resumes. Wait for `done` |
| `denseindex`              | `index_dense/`                                                 | Needs a complete `vectors.f32`                                                  |
| `hybrid`                  | `runs/dense_minilm.run`, `runs/hybrid_rrf.run`                 | Needs both `index/` and `index_dense/`                                          |

`embed.py` options:

```powershell
python scripts/embed.py --batch-size 256
python scripts/embed.py --max-seq-len 128 --model sentence-transformers/all-MiniLM-L6-v2
```

Lower `--batch-size` (e.g. 128) if the GPU runs out of memory. If you change the model or sequence length, delete `embeddings/vectors.f32` first so it is not resumed with vectors from a different setup.

### Sanity checks

- `embeddings/docnos.txt` has 528,155 lines.
- `embeddings/vectors.f32` is 811,246,080 bytes (528,155 x 384 x 4).
- Each file in `runs/` has 50,000 lines.

## 5. Evaluation

Install [trec_eval](https://github.com/usnistgov/trec_eval) and run it against the qrels file released by the module team:

```
trec_eval -m map -m ndcg_cut.10 -m recall.1000 <qrels> runs/bm25_baseline.run
trec_eval -m map -m ndcg_cut.10 -m recall.1000 <qrels> runs/dense_minilm.run
trec_eval -m map -m ndcg_cut.10 -m recall.1000 <qrels> runs/hybrid_rrf.run
```

Results match on DOCNO. Qrels cover only some of the topics, so evaluate on those and keep the others as held-out topics when tuning.

## Main modes

Run with `-Dexec.args=<mode>`:

| Mode            | What it does                                              |
| --------------- | --------------------------------------------------------- |
| `parse`         | Parses all collections and prints running document counts |
| `index`         | Builds the BM25 index                                     |
| `search`        | Writes the BM25 run                                       |
| `all` (default) | `index` then `search`                                     |
| `export`        | Writes the text to embed                                  |
| `denseindex`    | Builds the HNSW vector index                              |
| `hybrid`        | Writes the dense-only and hybrid runs                     |

## Tunable settings

| Setting                           | Where                                            | Default            |
| --------------------------------- | ------------------------------------------------ | ------------------ |
| Title / description query weights | `Searcher.TITLE_WEIGHT`, `DESC_WEIGHT`           | 3 / 1              |
| BM25 parameters                   | `Searcher.similarity()`                          | k1 = 1.2, b = 0.75 |
| RRF constant and weights          | `Hybrid.RRF_K`, `LEXICAL_WEIGHT`, `DENSE_WEIGHT` | 60, 1.0, 1.0       |
| Characters embedded per document  | `Exporter.MAX_CHARS`                             | 1000               |

Changing `Exporter.MAX_CHARS` means re-running `export`, `embed.py` (after deleting `embeddings/vectors.f32`) and `denseindex`.

## Troubleshooting

- **`NoSuchFileException: Assignment Two\fbis`**: the dataset folder is in the wrong place. Run `parse` from the project root and see section 2.
- **`vectors.f32 has ... bytes, which is not ... rows`**: `embed.py` has not finished, or `docnos.txt` and `vectors.f32` come from different exports. Delete `embeddings/` and redo the export and embedding.
- **`no embedding for topic ...`**: rerun `python scripts/embed.py`, which also embeds the topics.
- **`embed.py` is using the CPU**: `torch.cuda.is_available()` printed `False`. Reinstall PyTorch with the CUDA index URL from section 4.1.
- **Out of memory in Java**: run Maven with more heap, e.g. `$env:MAVEN_OPTS="-Xmx8g"` before the command.

## Files not to commit

`target/`, `index/`, `index_dense/`, `runs/`, `embeddings/`, `.venv/` and `Assignment Two/` are generated or large and belong in `.gitignore`.

## Project layout

```
src/main/java/assignment2/
  Main.java          entry point and modes
  Parser.java        SGML parsing for the four collections
  *Entry.java        per-collection records mapped to Entry
  Cleaner.java       tag stripping
  Topic*.java        topic records and parser
  Indexer.java       BM25 Lucene index
  Searcher.java      BM25 query building and run writer
  Exporter.java      text export for embedding
  DenseIndexer.java  Lucene HNSW vector index
  Hybrid.java        dense search and Reciprocal Rank Fusion
scripts/embed.py     sentence-transformers embedding script
```
