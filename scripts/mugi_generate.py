"""MuGI pseudo-references (Zhang et al. 2024): n LLM-written passages per topic, generated offline.

    python scripts/mugi_generate.py --topics topics.txt --out src/main/resources/mugi/refs.tsv

Only topic text goes in, so the output holds generated passages: no document IDs, no judgements.
Reruns skip topics already in the file, so an interrupted run resumes.
"""
import argparse
import re
from pathlib import Path
import torch
from transformers import pipeline, set_seed

PROMPT = ("You are PassageGenGPT, an AI capable of generating concise, informative, and clear "
          "pseudo passages on specific topics. Generate one passage that is relevant to the "
          "following query: '{q}'. The passage should be concise, informative, and clear.")


def field(block, tag):
    m = re.search(rf"<{tag}>(.*?)(?=<\w+>|$)", block, re.S | re.I)
    if not m:
        return ""
    text = re.sub(r"^\s*(Description|Narrative)\s*:", "", m.group(1).strip(), flags=re.I)
    return " ".join(text.split())


def read_topics(path):
    text = Path(path).read_text(encoding="latin-1")
    for block in re.findall(r"<top>(.*?)</top>", text, re.S | re.I):
        num = re.search(r"<num>\s*(?:Number:)?\s*(\d+)", block, re.I).group(1)
        yield num, field(block, "title"), field(block, "desc")


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--topics", default="topics.txt")
    p.add_argument("--out", default="src/main/resources/mugi/refs.tsv")
    p.add_argument("--model", default="Qwen/Qwen2.5-1.5B-Instruct")
    p.add_argument("--n", type=int, default=5)
    p.add_argument("--max-new-tokens", type=int, default=256)
    args = p.parse_args()

    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    done = {line.split("\t")[0] for line in out.read_text(encoding="utf-8").splitlines()} if out.exists() else set()


    set_seed(7)
    device = "mps" if torch.backends.mps.is_available() else 0 if torch.cuda.is_available() else "cpu"
    gen = pipeline("text-generation", model=args.model, dtype="auto", device=device)

    with open(out, "a", encoding="utf-8") as f:
        for num, title, desc in read_topics(args.topics):
            if num in done:
                continue
            msgs = [{"role": "user", "content": PROMPT.format(q=f"{title}. {desc}")}]
            for i in range(args.n):  # sampled, so the n passages differ
                reply = gen(msgs, max_new_tokens=args.max_new_tokens, do_sample=True, temperature=0.7)
                text = " ".join(reply[0]["generated_text"][-1]["content"].split())
                f.write(f"{num}\t{i}\t{text}\n")
            f.flush()
            print(f"topic {num}: {args.n} passages", flush=True)


if __name__ == "__main__":
    main()