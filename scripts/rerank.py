"""Reranks the top of a Lucene run with a cross-encoder.

Each document is cut into overlapping passages and scored by its best passage (MaxP, Dai & Callan 2019).
The final score mixes the normalised Lucene and cross-encoder scores (Birch, Yilmaz et al. 2019).

    mvn exec:java -Dexec.mainClass=assignment2.Main -Dexec.args="candidates runs/<run>.run 1000"
    python scripts/rerank.py --model BAAI/bge-reranker-v2-m3 --depth 500 --alpha 0.4 --out runs/final.run
"""
import argparse
import re
from collections import defaultdict
from pathlib import Path

# Model snapshot the submitted run was scored with, so a later upload of the model can't change the scores
REVISIONS = {"BAAI/bge-reranker-v2-m3": "953dc6f6f85a1b2dbfca4c34a2796e7dde08d41e"}


def read_topics(path):
    topics = {}
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        number, title, desc, narr = (line.split("\t") + ["", "", ""])[:4]
        topics[number] = {"title": title, "desc": desc, "narr": narr}
    return topics


def query_text(topic, fields):
    parts = {"t": topic["title"], "d": topic["desc"], "n": topic["narr"]}
    return " ".join(parts[f] for f in fields if parts[f])


def read_candidates(path, depth):
    """topic -> [(docno, lucene score, title, body)] in Lucene rank order."""
    candidates = defaultdict(list)
    with open(path, encoding="utf-8") as f:
        for line in f:
            topic, docno, rank, score, title, body = (line.rstrip("\n").split("\t") + ["", ""])[:6]
            if int(rank) <= depth:
                candidates[topic].append((docno, float(score), title, body))
    return candidates


def passages(title, body, size, stride, limit):
    words = body.split()
    if not words:
        return [title]
    out = []
    for start in range(0, max(len(words) - size + stride, 1), stride):
        out.append(title + " " + " ".join(words[start:start + size]))
        if len(out) >= limit:
            break
    return out


def minmax(values):
    low, high = min(values), max(values)
    return [(v - low) / (high - low) if high > low else 0.0 for v in values]


def score_topic(model, query, docs, args):
    """Max passage score for each document of one topic."""
    pairs, owner = [], []
    for i, (_, _, title, body) in enumerate(docs):
        for p in passages(title, body, args.passage_words, args.stride, args.max_passages):
            pairs.append((query, p))
            owner.append(i)
    scores = model.predict(pairs, batch_size=args.batch_size, show_progress_bar=False)
    best = [float("-inf")] * len(docs)
    for i, s in zip(owner, scores):
        best[i] = max(best[i], float(s))
    return best


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--candidates", default="rerank/candidates.tsv")
    parser.add_argument("--topics", default="rerank/topics.tsv")
    parser.add_argument("--model", default="BAAI/bge-reranker-v2-m3")
    parser.add_argument("--query", default="td", help="topic fields used as the query: t, d, n")
    parser.add_argument("--depth", type=int, default=500, help="how many Lucene results to rerank")
    parser.add_argument("--alpha", type=float, nargs="+", default=[0.4], help="weight of the Lucene score")
    parser.add_argument("--passage-words", type=int, default=150)
    parser.add_argument("--stride", type=int, default=75)
    parser.add_argument("--max-passages", type=int, default=20)
    parser.add_argument("--batch-size", type=int, default=32)
    parser.add_argument("--max-length", type=int, default=512)
    parser.add_argument("--out", default="runs/final.run")
    parser.add_argument("--tag", default="group12", help="prefix of the run tag, so our runs are easy to tell apart")
    args = parser.parse_args()

    topics = read_topics(args.topics)
    lucene = read_candidates(args.candidates, 10**9)
    depth = read_candidates(args.candidates, args.depth)

    # Passage scores are cached so a different alpha or an interrupted run doesn't need the model again
    name = re.sub(r"[^A-Za-z0-9]+", "-", args.model.split("/")[-1])
    cache = Path("rerank") / f"scores_{name}_{args.query}_p{args.passage_words}s{args.stride}m{args.max_passages}.tsv"
    neural = defaultdict(dict)
    if cache.exists():
        for line in cache.read_text().splitlines():
            topic, docno, s = line.split("\t")
            neural[topic][docno] = float(s)

    model = None
    with open(cache, "a") as out:
        for topic in sorted(depth):
            todo = [d for d in depth[topic] if d[0] not in neural[topic]]
            if not todo:
                continue
            if model is None:
                # Imported here so a rerun from cached scores doesn't need torch at all
                import torch
                from sentence_transformers import CrossEncoder
                device = "mps" if torch.backends.mps.is_available() else "cuda" if torch.cuda.is_available() else "cpu"
                dtype = torch.float32 if device == "cpu" else torch.float16
                model = CrossEncoder(args.model, revision=REVISIONS.get(args.model), device=device, max_length=args.max_length,
                                     model_kwargs={"torch_dtype": dtype})
            for (docno, *_), s in zip(todo, score_topic(model, query_text(topics[topic], args.query), todo, args)):
                neural[topic][docno] = s
                out.write(f"{topic}\t{docno}\t{s}\n")
            out.flush()
            print(f"topic {topic}: scored {len(todo)} documents", flush=True)

    tag = Path(args.out).stem
    for alpha in args.alpha:
        path = Path(args.out) if len(args.alpha) == 1 else Path(args.out).with_name(f"{tag}_a{alpha}.run")
        path.parent.mkdir(parents=True, exist_ok=True)
        with open(path, "w") as out:
            for topic in sorted(lucene):
                top = depth[topic]
                mixed = [alpha * l + (1 - alpha) * n for l, n in
                         zip(minmax([d[1] for d in top]), minmax([neural[topic][d[0]] for d in top]))]
                ranked = sorted(zip([d[0] for d in top], mixed), key=lambda x: -x[1])
                # Documents below the rerank depth keep their Lucene order underneath the reranked ones
                ranked += [(d[0], -1.0 - i) for i, d in enumerate(lucene[topic][len(top):])]
                for rank, (docno, s) in enumerate(ranked, 1):
                    out.write(f"{topic} Q0 {docno} {rank} {s:.6f} {args.tag}_{path.stem}\n")
        print(f"wrote {path}")


if __name__ == "__main__":
    main()
