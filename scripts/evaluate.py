"""Scores run files with trec_eval and compares them.

    python scripts/evaluate.py runs/*.run                            table of the leaderboard metrics
    python scripts/evaluate.py runs/tune/EnglishAnalyzer/rm3 --cv    2-fold cross-validated choice of setting
    python scripts/evaluate.py runs/a.run runs/b.run --sig           paired randomisation tests against the first run
"""
import argparse
import random
import subprocess
from pathlib import Path

TREC_EVAL = "trec_eval-10.0/trec_eval"
QRELS = "data/qrels/qrels.assignment2.part1"
METRICS = ["map", "P_5", "ndcg_cut_20", "recall_1000"]
FOLDS = [[str(t) for t in range(401, 413)], [str(t) for t in range(413, 426)]]


def per_topic(run, qrels, trec_eval):
    """Returns {metric: {topic: value}} for one run."""
    out = subprocess.run([trec_eval, "-q", "-m", "map", "-m", "P.5", "-m", "ndcg_cut.20", "-m", "recall.1000", qrels, str(run)],
                         capture_output=True, text=True, check=True).stdout
    scores = {m: {} for m in METRICS}
    for line in out.splitlines():
        metric, topic, value = line.split()
        if metric in scores and topic != "all":
            scores[metric][topic] = float(value)
    return scores


def mean(values):
    return sum(values) / len(values) if values else 0.0


def randomisation_test(a, b, trials=10000, seed=7):
    """Two-sided paired randomisation test on per-topic scores."""
    rng = random.Random(seed)
    diffs = [x - y for x, y in zip(a, b)]
    observed = abs(mean(diffs))
    extreme = 0
    for _ in range(trials):
        if abs(mean([d if rng.random() < 0.5 else -d for d in diffs])) >= observed:
            extreme += 1
    return (extreme + 1) / (trials + 1)


def holm(pvalues):
    order = sorted(range(len(pvalues)), key=lambda i: pvalues[i])
    adjusted, running = [0.0] * len(pvalues), 0.0
    for rank, i in enumerate(order):
        running = max(running, min(1.0, (len(pvalues) - rank) * pvalues[i]))
        adjusted[i] = running
    return adjusted


def cross_validate(results):
    """Picks the best MAP setting on one fold and reports it on the other, then swaps."""
    held_out = {m: {} for m in METRICS}
    for train, test in [(FOLDS[0], FOLDS[1]), (FOLDS[1], FOLDS[0])]:
        best = max(results, key=lambda r: mean([results[r]["map"].get(t, 0) for t in train]))
        print(f"  fold {train[0]}-{train[-1]} picks {best.stem}")
        for m in METRICS:
            for t in test:
                held_out[m][t] = results[best][m].get(t, 0)
    print("  cross-validated: " + "  ".join(f"{m} {mean(list(held_out[m].values())):.4f}" for m in METRICS))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("runs", nargs="+", type=Path, help="run files or folders of run files")
    parser.add_argument("--qrels", default=QRELS)
    parser.add_argument("--trec-eval", default=TREC_EVAL, help="path to the trec_eval binary")
    parser.add_argument("--cv", action="store_true", help="2-fold cross-validation over the given runs")
    parser.add_argument("--sig", action="store_true", help="randomisation tests against the first run (Holm corrected)")
    parser.add_argument("--top", type=int, default=0, help="only print the best N runs by MAP")
    parser.add_argument("--topics", action="store_true", help="per-topic AP of each run")
    args = parser.parse_args()

    runs = []
    for path in args.runs:
        runs += sorted(path.glob("*.run")) if path.is_dir() else [path]
    results = {run: per_topic(run, args.qrels, args.trec_eval) for run in runs}

    shown = sorted(runs, key=lambda r: -mean(list(results[r]["map"].values()))) if args.top else runs
    shown = shown[:args.top] if args.top else shown
    width = max(len(r.stem) for r in shown)
    print(f"{'run':<{width}}  " + "  ".join(f"{m:>11}" for m in METRICS))
    for run in shown:
        print(f"{run.stem:<{width}}  " + "  ".join(f"{mean(list(results[run][m].values())):>11.4f}" for m in METRICS))

    if args.cv:
        cross_validate(results)

    if args.sig and len(runs) > 1:
        base, topics = runs[0], sorted(results[runs[0]]["map"])
        pvalues = [randomisation_test([results[r]["map"][t] for t in topics], [results[base]["map"][t] for t in topics]) for r in runs[1:]]
        print(f"MAP vs {base.stem} (paired randomisation, Holm corrected):")
        for run, p, adj in zip(runs[1:], pvalues, holm(pvalues)):
            better = sum(results[run]["map"][t] > results[base]["map"][t] for t in topics)
            worse = sum(results[run]["map"][t] < results[base]["map"][t] for t in topics)
            print(f"  {run.stem:<{width}}  p={p:.4f}  adjusted={adj:.4f}  better/worse topics {better}/{worse}")

    if args.topics:
        topics = sorted(results[runs[0]]["map"])
        print("topic  " + "  ".join(f"{r.stem[-12:]:>12}" for r in runs))
        for t in topics:
            print(f"{t:<5}  " + "  ".join(f"{results[r]['map'].get(t, 0):>12.4f}" for r in runs))


if __name__ == "__main__":
    main()
