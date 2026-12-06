#!/usr/bin/env python3
"""Extract a word list from vosk-model-small-en-us graph/Gr.fst for the editor OOV warning."""
import re, struct, sys
from pathlib import Path

def extract(fst: Path) -> set[str]:
    data = fst.read_bytes()
    words = set()
    i, n = 0, len(data)
    while i + 4 <= n:
        ln = struct.unpack_from("<I", data, i)[0]
        if 1 <= ln <= 32 and i + 4 + ln <= n:
            s = data[i + 4 : i + 4 + ln]
            if re.fullmatch(rb"[A-Za-z']+|<eps>|<s>|</s>|<unk>", s):
                word = s.decode().lower()
                if re.fullmatch(r"[a-z']+", word):
                    words.add(word)
                i += 4 + ln
                continue
        i += 1
    return words

def main() -> int:
    root = Path(__file__).resolve().parents[1]
    fst = root / "app/src/main/assets/vosk-model-small-en-us/graph/Gr.fst"
    out = root / "app/src/main/assets/vosk-words.txt"
    if not fst.exists():
        print("missing", fst, file=sys.stderr)
        return 1
    words = extract(fst)
    out.write_text("\n".join(sorted(words)) + "\n")
    print(f"wrote {len(words)} words to {out}")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
