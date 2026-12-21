#!/usr/bin/env python3
import hashlib
import json
import sys
import urllib.request
from pathlib import Path

MODELS = [
    {
        "id": "lfm3-1.7b",
        "name": "LFM3-1.7B",
        "repo": "LiquidAI/LFM3-1.7B",
        "revision": "f382538cba9c99c6706a608e91c567c7b530b751",
        "license": "LFM Open License v1.0",
    },
    {
        "id": "minicpm5-2b",
        "name": "MiniCPM5-2B",
        "repo": "openbmb/MiniCPM5-2B",
        "revision": "42433e90dad95123ab87729fd7011e7110629556",
        "license": "Apache 2.0",
    },
    {
        "id": "minicpm5-15b",
        "name": "MiniCPM5-15B-A2.5B",
        "repo": "ThinkOff/MiniCPM5-15B-A2.5B-NVFP4-experts",
        "revision": "957bde59a6bcebacba1c597597d8c6dffd5dc9d1",
        "license": "Apache 2.0",
    },
]

ENGINE_FILES = {
    "config.json",
    "generation_config.json",
    "hf_quant_config.json",
    "tokenizer.json",
    "tokenizer_config.json",
    "special_tokens_map.json",
    "chat_template.jinja",
    "model.safetensors.index.json",
    "LICENSE",
}


def get(url):
    with urllib.request.urlopen(url) as r:
        return r.read()


def files(model):
    tree = json.loads(get(f"https://huggingface.co/api/models/{model['repo']}/tree/{model['revision']}?recursive=true"))
    out = []
    for e in tree:
        path = e["path"]
        if e["type"] != "file" or not (path in ENGINE_FILES or path.endswith(".safetensors")):
            continue
        lfs = e.get("lfs")
        if lfs:
            sha = lfs["oid"]
        else:
            body = get(f"https://huggingface.co/{model['repo']}/resolve/{model['revision']}/{path}")
            if len(body) != e["size"]:
                sys.exit(f"{model['repo']} {path}: {len(body)} bytes, the API says {e['size']}")
            sha = hashlib.sha256(body).hexdigest()
        out.append({"path": path, "size": e["size"], "sha256": sha})
    return sorted(out, key=lambda f: (f["path"].endswith(".safetensors"), f["path"]))


def main():
    catalog = {"version": 1, "models": []}
    for m in MODELS:
        fs = files(m)
        catalog["models"].append({**m, "bytes": sum(f["size"] for f in fs), "files": fs})
    target = Path(__file__).resolve().parent.parent / "app/src/main/assets/local-models.json"
    target.write_text(json.dumps(catalog, indent=2) + "\n")
    print(f"wrote {target}")


if __name__ == "__main__":
    main()
