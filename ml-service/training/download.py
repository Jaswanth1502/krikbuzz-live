"""Download Cricsheet ball-by-ball data (https://cricsheet.org/downloads/).

Cricsheet data is released under the Open Data Commons Attribution License (ODC-BY 1.0); credit
Cricsheet wherever results derived from it are shown.

Usage: python -m training.download [--dataset t20s_json]
"""

import argparse
import hashlib
import urllib.request
import zipfile
from pathlib import Path

RAW = Path(__file__).resolve().parent.parent / "datasets" / "raw"


def download(dataset: str) -> Path:
    RAW.mkdir(parents=True, exist_ok=True)
    zip_path = RAW / f"{dataset}.zip"
    url = f"https://cricsheet.org/downloads/{dataset}.zip"
    print(f"Downloading {url}")
    urllib.request.urlretrieve(url, zip_path)
    target = RAW / dataset
    with zipfile.ZipFile(zip_path) as z:
        z.extractall(target)
    digest = hashlib.sha256(zip_path.read_bytes()).hexdigest()
    (target / "SHA256").write_text(digest + "\n")
    print(f"Extracted {sum(1 for _ in target.glob('*.json'))} matches to {target} (sha256 {digest[:12]})")
    return target


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--dataset", default="t20s_json")
    download(p.parse_args().dataset)
