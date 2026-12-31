"""Check the self-contained project pages and optionally bundle them with the apps."""
import argparse
import hashlib
from html.parser import HTMLParser
from pathlib import Path
import re
from urllib.parse import urlsplit
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[1]
SITE = ROOT / "site"
VERSION = (ROOT / "desktop/version.txt").read_text(encoding="utf-8").strip()
REPO = "https://github.com/apasserbyx/potato"
DOWNLOAD = f"{REPO}/releases/download/v{VERSION}/"
APPS = [f"Potato-{VERSION}-Android.apk", f"Potato-{VERSION}-Setup.exe"]


class Page(HTMLParser):
    def __init__(self, path):
        super().__init__()
        self.path = path
        self.h1 = 0
        self.ids = set()
        self.links = []
        html = path.read_text(encoding="utf-8")
        self.feed(html)
        self.close()
        if self.h1 != 1 or f"v{VERSION}".lower() not in html.lower():
            raise ValueError(f"{path.name}: expected one heading and version {VERSION}")

    def handle_starttag(self, tag, attrs):
        attr = dict(attrs)
        if tag == "h1":
            self.h1 += 1
        if "id" in attr:
            if attr["id"] in self.ids:
                raise ValueError(f"{self.path.name}: duplicate id {attr['id']}")
            self.ids.add(attr["id"])
        if tag == "img" and "alt" not in attr:
            raise ValueError(f"{self.path.name}: image without alt")
        for name in ("href", "src"):
            if name in attr:
                self.links.append((tag, attr[name]))


def check():
    if not re.fullmatch(r"\d+\.\d+\.\d+", VERSION):
        raise ValueError("Invalid desktop/version.txt")
    pages = {p.name: Page(p) for p in SITE.glob("*.html")}
    files = {p.relative_to(SITE).as_posix() for p in SITE.rglob("*") if p.is_file()}
    included = {"index.html", "android.html", "windows.html", "sync.html"}
    if set(pages) != included:
        raise ValueError("Expected overview, Android, Windows and sync pages")
    downloads = set()
    for page in pages.values():
        for tag, ref in page.links:
            url = urlsplit(ref)
            if url.scheme or url.netloc:
                if tag != "a" or not (ref == REPO or ref.startswith(
                    (REPO + "/", "https://apasserbyx.github.io/")
                )):
                    raise ValueError(f"External dependency or unexpected URL: {ref}")
                if ref.startswith(DOWNLOAD):
                    downloads.add(ref[len(DOWNLOAD):])
                elif ref.startswith(REPO + "/releases/") and ref != f"{REPO}/releases/tag/v{VERSION}":
                    raise ValueError(f"Unexpected release: {ref}")
                continue
            target = url.path or page.path.name
            if target not in files:
                raise ValueError(f"{page.path.name}: missing file {target}")
            if url.fragment and (target not in pages or url.fragment not in pages[target].ids):
                raise ValueError(f"{page.path.name}: broken anchor {ref}")
            included.add(target)
    if downloads != {f"Potato-{VERSION}-Setup.exe"} or not {
        f"downloads/Potato-{VERSION}-Android-local.apk", "downloads/SHA256SUMS.txt"
    }.issubset(included):
        raise ValueError(f"Unexpected downloads: {downloads}")
    if files != included:
        raise ValueError(f"Unreferenced site files: {files - included}")
    print(f"Potato {VERSION}: checked {len(pages)} pages, {len(files)} files")
    return sorted(files)


def bundle(destination, files):
    assets = [destination / name for name in APPS]
    if not all(asset.is_file() and asset.stat().st_size for asset in assets):
        raise ValueError("Build both apps before bundling the site")
    site_zip = destination / f"Potato-{VERSION}-Site.zip"
    with ZipFile(site_zip, "x") as archive:
        for name in files:
            data = (SITE / name).read_bytes()
            if name.endswith((".html", ".css", ".js", ".svg", ".txt")):
                data = data.replace(b"\r\n", b"\n")
            entry = ZipInfo(name)
            entry.create_system = 3
            entry.external_attr = 0o100644 << 16
            archive.writestr(entry, data, compress_type=ZIP_DEFLATED, compresslevel=9)
    with ZipFile(site_zip) as archive:
        if archive.namelist() != files or archive.testzip() is not None:
            raise ValueError(f"Damaged archive: {site_zip}")
    with (destination / "SHA256SUMS.txt").open("w", encoding="ascii", newline="\n") as sums:
        for asset in [*assets, site_zip]:
            with asset.open("rb") as stream:
                digest = hashlib.file_digest(stream, "sha256").hexdigest().upper()
            sums.write(f"{digest}  {asset.name}\n")
    print(f"Created {site_zip} and SHA256SUMS.txt")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bundle", type=Path, metavar="APP_DIR")
    args = parser.parse_args()
    paths = check()
    if args.bundle:
        bundle(args.bundle, paths)
