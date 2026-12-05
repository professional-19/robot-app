#!/usr/bin/env python3
"""
Bot Factory - PEP 503 Static Repository Exporter
================================================
Exports `app/src/main/assets/native_repo/` (repo_manifest.json + wheels/*.whl)
into a self-hosted PEP 503 Simple HTML + JSON package index directory that can
be served over HTTP/HTTPS or added directly inside Bot Factory's Repositories Manager.
"""

from __future__ import annotations

import argparse
import html
import json
import re
import shutil
from pathlib import Path
from typing import Dict, List


def normalize_pep503(name: str) -> str:
    return re.sub(r"[-_.]+", "-", name).lower()


def export_pep503(source_dir: Path, out_dir: Path) -> None:
    manifest_path = source_dir / "repo_manifest.json"
    if not manifest_path.exists():
        raise FileNotFoundError(f"Manifest not found: {manifest_path}")

    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    packages: Dict[str, dict] = manifest.get("packages", {})

    simple_root = out_dir / "simple"
    files_root = out_dir / "packages"
    simple_root.mkdir(parents=True, exist_ok=True)
    files_root.mkdir(parents=True, exist_ok=True)

    shutil.copy2(manifest_path, out_dir / "repo_manifest.json")

    project_links: List[str] = []
    for pkg_key, entry in sorted(packages.items()):
        norm = normalize_pep503(entry.get("name", pkg_key))
        pkg_dir = simple_root / norm
        pkg_dir.mkdir(parents=True, exist_ok=True)

        file_links: List[str] = []
        artifacts = entry.get("artifacts", {})
        for _, art in artifacts.items():
            fname = art.get("filename")
            sha256 = art.get("sha256", "")
            if not fname:
                continue
            src_whl = source_dir / "wheels" / fname
            if not src_whl.exists():
                continue
            dst_whl = files_root / fname
            shutil.copy2(src_whl, dst_whl)
            href = f"../../packages/{html.escape(fname)}"
            if sha256:
                href += f"#sha256={html.escape(sha256)}"
            file_links.append(
                f'    <a href="{href}">{html.escape(fname)}</a><br/>'
            )

        pkg_html = (
            "<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\">"
            f"<title>Links for {html.escape(norm)}</title></head>\n"
            f"<body><h1>Links for {html.escape(norm)}</h1>\n"
            + "\n".join(file_links)
            + "\n</body></html>\n"
        )
        (pkg_dir / "index.html").write_text(pkg_html, encoding="utf-8")
        project_links.append(f'    <a href="{html.escape(norm)}/">{html.escape(norm)}</a><br/>')

    root_html = (
        "<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\">"
        "<title>Bot Factory Android PEP 503 Index</title></head>\n"
        "<body><h1>Bot Factory Android PEP 503 Index (Python 3.11)</h1>\n"
        + "\n".join(project_links)
        + "\n</body></html>\n"
    )
    (simple_root / "index.html").write_text(root_html, encoding="utf-8")
    print(f"Exported PEP 503 repository ({len(project_links)} packages) to {out_dir}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Export Android native repo to PEP 503 Simple Index")
    parser.add_argument("--source", default="app/src/main/assets/native_repo")
    parser.add_argument("--output", default="native_repo_builder/dist_pep503")
    args = parser.parse_args()
    export_pep503(Path(args.source), Path(args.output))


if __name__ == "__main__":
    main()
