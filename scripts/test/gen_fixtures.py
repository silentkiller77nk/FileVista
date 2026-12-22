#!/usr/bin/env python3
"""Deterministic small-fixture and manifest generator for FileVista P2.1."""

from __future__ import annotations

import json
import random
import zipfile
from pathlib import Path

import pymupdf
from PIL import Image, ImageDraw

REPO_ROOT = Path(__file__).resolve().parents[2]
SMALL_DIR = REPO_ROOT / "fixtures" / "small"
MANIFEST_PATH = REPO_ROOT / "fixtures" / "manifest.json"
FIXED_ZIP_TIME = (2026, 1, 1, 0, 0, 0)
MAX_COMMITTED_BYTES = 256 * 1024

TAMIL = "வணக்கம் FileVista — தமிழ் வரி"
EMOJI = "Emoji check: 🚀 📄 ✅ 🎉"


def write_utf8(path: Path, content: str, newline: str = "\n") -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with open(path, "w", encoding="utf-8", newline=newline) as f:
        f.write(content)


def write_zip_deterministic(path: Path, files: dict[str, str | bytes]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for name, data in files.items():
            info = zipfile.ZipInfo(filename=name, date_time=FIXED_ZIP_TIME)
            info.compress_type = zipfile.ZIP_DEFLATED
            payload = data.encode("utf-8") if isinstance(data, str) else data
            zf.writestr(info, payload)


def make_pdf(path: Path, text: str, encrypted: bool = False) -> None:
    if encrypted and path.is_file():
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    doc = pymupdf.open()
    page = doc.new_page()
    page.insert_text((72, 72), text)
    doc.set_metadata({"producer": "FileVista-FixtureGen", "creator": "FileVista"})
    if encrypted:
        doc.save(
            path,
            encryption=pymupdf.PDF_ENCRYPT_AES_128,
            owner_pw="filevista_owner",
            user_pw="filevista_user",
            no_new_id=True,
        )
    else:
        doc.save(path, no_new_id=True)
    doc.close()


def make_docx(path: Path, title: str = "FileVista Sample DOCX") -> None:
    content_types = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">\n'
        '  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>\n'
        '  <Default Extension="xml" ContentType="application/xml"/>\n'
        '  <Override PartName="/word/document.xml" '
        'ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>\n'
        "</Types>"
    )
    rels = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\n'
        '  <Relationship Id="rId1" '
        'Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" '
        'Target="word/document.xml"/>\n'
        "</Relationships>"
    )
    document = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">\n'
        "  <w:body>\n"
        f"    <w:p><w:r><w:t>{title}</w:t></w:r></w:p>\n"
        f"    <w:p><w:r><w:t>{TAMIL}</w:t></w:r></w:p>\n"
        f"    <w:p><w:r><w:t>{EMOJI}</w:t></w:r></w:p>\n"
        "  </w:body>\n"
        "</w:document>"
    )
    write_zip_deterministic(
        path,
        {
            "[Content_Types].xml": content_types,
            "_rels/.rels": rels,
            "word/document.xml": document,
        },
    )


def make_xlsx(path: Path) -> None:
    content_types = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">\n'
        '  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>\n'
        '  <Default Extension="xml" ContentType="application/xml"/>\n'
        '  <Override PartName="/xl/workbook.xml" '
        'ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>\n'
        '  <Override PartName="/xl/worksheets/sheet1.xml" '
        'ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>\n'
        '  <Override PartName="/xl/sharedStrings.xml" '
        'ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>\n'
        "</Types>"
    )
    rels = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\n'
        '  <Relationship Id="rId1" '
        'Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" '
        'Target="xl/workbook.xml"/>\n'
        "</Relationships>"
    )
    wb = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">\n'
        '  <sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets>\n'
        "</workbook>"
    )
    wb_rels = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\n'
        '  <Relationship Id="rId1" '
        'Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" '
        'Target="worksheets/sheet1.xml"/>\n'
        '  <Relationship Id="rId2" '
        'Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" '
        'Target="sharedStrings.xml"/>\n'
        "</Relationships>"
    )
    sst = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="4" uniqueCount="4">\n'
        "  <si><t>Name</t></si>\n"
        "  <si><t>Value</t></si>\n"
        f"  <si><t>{TAMIL}</t></si>\n"
        f"  <si><t>{EMOJI}</t></si>\n"
        "</sst>"
    )
    sheet1 = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">\n'
        "  <sheetData>\n"
        '    <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>\n'
        '    <row r="2"><c r="A2" t="s"><v>2</v></c><c r="B2" t="s"><v>3</v></c></row>\n'
        "  </sheetData>\n"
        "</worksheet>"
    )
    write_zip_deterministic(
        path,
        {
            "[Content_Types].xml": content_types,
            "_rels/.rels": rels,
            "xl/workbook.xml": wb,
            "xl/_rels/workbook.xml.rels": wb_rels,
            "xl/sharedStrings.xml": sst,
            "xl/worksheets/sheet1.xml": sheet1,
        },
    )


def make_pptx(path: Path) -> None:
    content_types = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">\n'
        '  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>\n'
        '  <Default Extension="xml" ContentType="application/xml"/>\n'
        '  <Override PartName="/ppt/presentation.xml" '
        'ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>\n'
        '  <Override PartName="/ppt/slides/slide1.xml" '
        'ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>\n'
        "</Types>"
    )
    rels = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\n'
        '  <Relationship Id="rId1" '
        'Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" '
        'Target="ppt/presentation.xml"/>\n'
        "</Relationships>"
    )
    pres = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">\n'
        '  <p:sldIdLst><p:sldId id="256" r:id="rId1"/></p:sldIdLst>\n'
        '  <p:sldSz cx="9144000" cy="6858000"/>\n'
        '  <p:notesSz cx="6858000" cy="9144000"/>\n'
        "</p:presentation>"
    )
    pres_rels = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\n'
        '  <Relationship Id="rId1" '
        'Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" '
        'Target="slides/slide1.xml"/>\n'
        "</Relationships>"
    )
    slide1 = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n'
        '<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">\n'
        "  <p:cSld><p:spTree>\n"
        '    <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>\n'
        "    <p:grpSpPr/>\n"
        "    <p:sp>\n"
        '      <p:nvSpPr><p:cNvPr id="2" name="Title 1"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>\n'
        "      <p:spPr/><p:txBody><a:bodyPr/><a:lstStyle/>\n"
        "        <a:p><a:r><a:t>FileVista Sample PPTX</a:t></a:r></a:p>\n"
        f"        <a:p><a:r><a:t>{TAMIL}</a:t></a:r></a:p>\n"
        f"        <a:p><a:r><a:t>{EMOJI}</a:t></a:r></a:p>\n"
        "      </p:txBody>\n"
        "    </p:sp>\n"
        "  </p:spTree></p:cSld>\n"
        "</p:sld>"
    )
    write_zip_deterministic(
        path,
        {
            "[Content_Types].xml": content_types,
            "_rels/.rels": rels,
            "ppt/presentation.xml": pres,
            "ppt/_rels/presentation.xml.rels": pres_rels,
            "ppt/slides/slide1.xml": slide1,
        },
    )


def generate_small_fixtures() -> None:
    SMALL_DIR.mkdir(parents=True, exist_ok=True)

    # Documents
    make_pdf(SMALL_DIR / "sample.pdf", "FileVista Sample PDF\nLine 2: Offline document test\nStatus: OK")
    make_docx(SMALL_DIR / "sample.docx")
    make_xlsx(SMALL_DIR / "sample.xlsx")
    make_pptx(SMALL_DIR / "sample.pptx")

    # Text, Markup, Data, Code
    text_samples = {
        "txt": f"FileVista Sample TXT\nLine 2: Plain text preview\n{TAMIL}\n{EMOJI}\n",
        "md": f"# FileVista Sample Markdown\n\n- Offline viewer\n- {TAMIL}\n- {EMOJI}\n",
        "markdown": f"# FileVista Sample (.markdown)\n\nParagraph line one.\n{TAMIL}\n{EMOJI}\n",
        "json": f'{{\n  "app": "FileVista",\n  "offline": true,\n  "tamil": "{TAMIL}",\n  "emoji": "{EMOJI}"\n}}\n',
        "csv": f"id,label,notes\n1,Sample,{TAMIL}\n2,Emoji,{EMOJI}\n",
        "html": f'<!DOCTYPE html>\n<html>\n<head><meta charset="utf-8"><title>FileVista</title></head>\n<body>\n<h1>FileVista HTML</h1>\n<p>{TAMIL}</p>\n<p>{EMOJI}</p>\n</body>\n</html>\n',
        "htm": f"<!DOCTYPE html>\n<html>\n<body>\n<p>FileVista HTM sample</p>\n<p>{TAMIL}</p>\n<p>{EMOJI}</p>\n</body>\n</html>\n",
        "xml": f'<?xml version="1.0" encoding="UTF-8"?>\n<sample>\n  <title>FileVista XML</title>\n  <tamil>{TAMIL}</tamil>\n  <emoji>{EMOJI}</emoji>\n</sample>\n',
        "log": f"2026-12-08 12:00:00 INFO  FileVista started\n2026-12-08 12:00:01 INFO  {TAMIL}\n2026-12-08 12:00:02 INFO  {EMOJI}\n",
        "text": f"FileVista Sample (.text)\nLine 2: Alternate text extension\n{TAMIL}\n{EMOJI}\n",
        "js": f'// FileVista Sample JS\nconst tamil = "{TAMIL}";\nconst emoji = "{EMOJI}";\nconsole.log(tamil, emoji);\n',
        "css": f"/* FileVista Sample CSS */\n/* {TAMIL} */\n/* {EMOJI} */\nbody {{ font-family: sans-serif; margin: 16px; }}\n",
        "py": f'# FileVista Sample Python\ntamil = "{TAMIL}"\nemoji = "{EMOJI}"\nprint(tamil, emoji)\n',
        "java": f'// FileVista Sample Java\npublic class Sample {{\n    public static void main(String[] args) {{\n        System.out.println("{TAMIL}");\n        System.out.println("{EMOJI}");\n    }}\n}}\n',
        "kt": f'// FileVista Sample Kotlin\nfun main() {{\n    println("{TAMIL}")\n    println("{EMOJI}")\n}}\n',
        "sql": f"-- FileVista Sample SQL\n-- {TAMIL}\n-- {EMOJI}\nSELECT 1 AS id, 'FileVista' AS app;\n",
        "ts": f'// FileVista Sample TypeScript\nconst tamil: string = "{TAMIL}";\nconst emoji: string = "{EMOJI}";\nconsole.log(tamil, emoji);\n',
        "cpp": f'// FileVista Sample C++\n#include <iostream>\nint main() {{\n    std::cout << "{TAMIL}\\n";\n    std::cout << "{EMOJI}\\n";\n    return 0;\n}}\n',
        "cs": f'// FileVista Sample C#\nusing System;\nclass Sample {{\n    static void Main() {{\n        Console.WriteLine("{TAMIL}");\n        Console.WriteLine("{EMOJI}");\n    }}\n}}\n',
        "svg": f'<svg xmlns="http://www.w3.org/2000/svg" width="240" height="120">\n  <!-- {TAMIL} -->\n  <!-- {EMOJI} -->\n  <rect width="240" height="120" fill="#1E88E5"/>\n  <text x="20" y="65" fill="#FFFFFF" font-size="20">FileVista SVG</text>\n</svg>\n',
    }
    for ext, content in text_samples.items():
        write_utf8(SMALL_DIR / f"sample.{ext}", content)

    # Raster images (128x128)
    img = Image.new("RGB", (128, 128), color=(30, 136, 229))
    draw = ImageDraw.Draw(img)
    draw.rectangle([16, 16, 112, 112], fill=(255, 255, 255), outline=(13, 71, 161), width=4)
    draw.text((28, 56), "FV", fill=(13, 71, 161))
    for ext, fmt in [
        ("jpg", "JPEG"),
        ("jpeg", "JPEG"),
        ("png", "PNG"),
        ("webp", "WEBP"),
        ("gif", "GIF"),
        ("bmp", "BMP"),
    ]:
        img.save(SMALL_DIR / f"sample.{ext}", format=fmt)

    # Small bad fixtures (large ones are runtime recipes only)
    bad_dir = SMALL_DIR / "bad"
    bad_dir.mkdir(parents=True, exist_ok=True)
    (bad_dir / "empty.txt").write_bytes(b"")
    make_docx(bad_dir / "corrupt_full.tmp")
    docx_bytes = (bad_dir / "corrupt_full.tmp").read_bytes()
    (bad_dir / "corrupt_full.tmp").unlink()
    (bad_dir / "corrupt.docx").write_bytes(docx_bytes[: len(docx_bytes) // 2])
    (bad_dir / "corrupt.pdf").write_bytes(random.Random(42).randbytes(512))
    make_pdf(bad_dir / "encrypted.pdf", "Encrypted PDF content", encrypted=True)
    (bad_dir / "non_utf8.txt").write_bytes(
        b"Latin-1 sample: Caf\xe9 na\xefve r\xe9sum\xe9 \xe0 la carte\nInvalid UTF-8 bytes: \xff\xfe\xfd\n"
    )
    write_utf8(bad_dir / "crlf.txt", f"Line 1 (CRLF)\nLine 2 (CRLF)\n{TAMIL}\n{EMOJI}\n", newline="\r\n")
    write_utf8(
        bad_dir / "tamil.txt",
        "தமிழ் ஒரு செம்மொழி. இது உலகின் பழமையான மொழிகளில் ஒன்றாகும்.\n"
        "FileVista செயலி இணையம் இல்லாமலேயே கோப்புகளைத் திறந்து பார்க்க உதவுகிறது.\n"
        "எழுத்துரு மற்றும் ஒருங்குறி (UTF-8) சரியாகத் தோன்ற வேண்டும்.\n",
    )
    (bad_dir / "wrong_ext.png").write_bytes((SMALL_DIR / "sample.pdf").read_bytes())

    # Edge-case names
    names_dir = SMALL_DIR / "names"
    names_dir.mkdir(parents=True, exist_ok=True)
    make_pdf(names_dir / "SAMPLE.PDF", "FileVista Uppercase PDF")
    write_utf8(names_dir / "my sample notes.txt", "Space-separated filename test\n")
    make_docx(names_dir / "my.report.final.docx", "Multi-dot DOCX test")
    write_utf8(names_dir / "no_extension", "File without extension\n")
    write_utf8(names_dir / "தமிழ்_கோப்பு.txt", f"Tamil filename test\n{TAMIL}\n")

    # Unsupported small fixtures (doc, xls, ppt, rtf, zip)
    unsup_dir = SMALL_DIR / "unsupported"
    unsup_dir.mkdir(parents=True, exist_ok=True)
    (unsup_dir / "sample.doc").write_bytes(b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1" + b"\x00" * 64)
    (unsup_dir / "sample.xls").write_bytes(b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1" + b"\x00" * 64)
    (unsup_dir / "sample.ppt").write_bytes(b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1" + b"\x00" * 64)
    write_utf8(unsup_dir / "sample.rtf", "{\\rtf1\\ansi FileVista RTF sample}")
    write_zip_deterministic(unsup_dir / "sample.zip", {"readme.txt": "Archive sample\n"})

    # Verify committed fixture size cap (<= 256 KB)
    oversized = [
        p for p in SMALL_DIR.rglob("*") if p.is_file() and p.stat().st_size > MAX_COMMITTED_BYTES
    ]
    if oversized:
        raise RuntimeError(f"Committed fixtures exceed 256 KB: {oversized}")


def build_manifest() -> dict:
    # Exact 46 TEST_MATRIX.md rows
    samples = [
        ("sample_bmp", "fixtures/small/sample.bmp", "bmp", "IMAGE", "OK", {"width": 128, "height": 128}, False, "generated", ["image", "raster"]),
        ("sample_cpp", "fixtures/small/sample.cpp", "cpp", "CODE", "OK", "FileVista Sample C++", False, "generated", ["code"]),
        ("sample_cs", "fixtures/small/sample.cs", "cs", "CODE", "OK", "FileVista Sample C#", False, "generated", ["code"]),
        ("sample_css", "fixtures/small/sample.css", "css", "CODE", "OK", "FileVista Sample CSS", False, "generated", ["code"]),
        ("sample_csv", "fixtures/small/sample.csv", "csv", "CSV", "OK", "Sample", False, "generated", ["table"]),
        ("sample_docx", "fixtures/small/sample.docx", "docx", "DOCX", "OK", "FileVista Sample DOCX", False, "synthetic", ["ooxml"]),
        ("sample_gif", "fixtures/small/sample.gif", "gif", "IMAGE", "OK", {"width": 128, "height": 128}, False, "generated", ["image", "raster"]),
        ("sample_htm", "fixtures/small/sample.htm", "htm", "HTML", "OK", "FileVista HTM sample", False, "generated", ["markup"]),
        ("sample_html", "fixtures/small/sample.html", "html", "HTML", "OK", "FileVista HTML", False, "generated", ["markup"]),
        ("sample_java", "fixtures/small/sample.java", "java", "CODE", "OK", "FileVista Sample Java", False, "generated", ["code"]),
        ("sample_jpeg", "fixtures/small/sample.jpeg", "jpeg", "IMAGE", "OK", {"width": 128, "height": 128}, False, "generated", ["image", "raster"]),
        ("sample_jpg", "fixtures/small/sample.jpg", "jpg", "IMAGE", "OK", {"width": 128, "height": 128}, False, "generated", ["image", "raster"]),
        ("sample_js", "fixtures/small/sample.js", "js", "CODE", "OK", "FileVista Sample JS", False, "generated", ["code"]),
        ("sample_json", "fixtures/small/sample.json", "json", "JSON", "OK", "\"app\": \"FileVista\"", False, "generated", ["data"]),
        ("sample_kt", "fixtures/small/sample.kt", "kt", "CODE", "OK", "FileVista Sample Kotlin", False, "generated", ["code"]),
        ("sample_log", "fixtures/small/sample.log", "log", "CODE", "OK", "FileVista started", False, "generated", ["log"]),
        ("sample_markdown", "fixtures/small/sample.markdown", "markdown", "MARKDOWN", "OK", "FileVista Sample (.markdown)", False, "generated", ["notes", "p1-04-mismatch"]),
        ("sample_md", "fixtures/small/sample.md", "md", "MARKDOWN", "OK", "FileVista Sample Markdown", True, "generated", ["notes", "editable"]),
        ("sample_pdf", "fixtures/small/sample.pdf", "pdf", "PDF", "OK", "FileVista Sample PDF", False, "generated", ["document"]),
        ("sample_png", "fixtures/small/sample.png", "png", "IMAGE", "OK", {"width": 128, "height": 128}, False, "generated", ["image", "raster"]),
        ("sample_pptx", "fixtures/small/sample.pptx", "pptx", "PPTX", "OK", "FileVista Sample PPTX", False, "synthetic", ["ooxml"]),
        ("sample_py", "fixtures/small/sample.py", "py", "CODE", "OK", "FileVista Sample Python", False, "generated", ["code"]),
        ("sample_sql", "fixtures/small/sample.sql", "sql", "CODE", "OK", "FileVista Sample SQL", False, "generated", ["code"]),
        ("sample_svg", "fixtures/small/sample.svg", "svg", "SVG", "OK", {"width": 240, "height": 120}, False, "generated", ["image", "vector"]),
        ("sample_text", "fixtures/small/sample.text", "text", "TEXT", "OK", "FileVista Sample (.text)", False, "generated", ["notes", "p1-04-mismatch"]),
        ("sample_ts", "fixtures/small/sample.ts", "ts", "CODE", "OK", "FileVista Sample TypeScript", False, "generated", ["code"]),
        ("sample_txt", "fixtures/small/sample.txt", "txt", "TEXT", "OK", "FileVista Sample TXT", True, "generated", ["notes", "editable"]),
        ("sample_webp", "fixtures/small/sample.webp", "webp", "IMAGE", "OK", {"width": 128, "height": 128}, False, "generated", ["image", "raster"]),
        ("sample_xlsx", "fixtures/small/sample.xlsx", "xlsx", "XLSX", "OK", "Sheet1", False, "synthetic", ["ooxml"]),
        ("sample_xml", "fixtures/small/sample.xml", "xml", "XML", "OK", "FileVista XML", False, "generated", ["markup"]),
    ]

    fixtures = []
    for fid, fpath, ext, kind, state, expect, editable, src, tags in samples:
        entry = {
            "id": fid,
            "file": fpath,
            "ext": ext,
            "group": "sample",
            "expectedKind": kind,
            "expectedState": state,
            "editable": editable,
            "source": src,
            "tags": tags,
        }
        if isinstance(expect, dict):
            entry["expectedDimensions"] = expect
        else:
            entry["expectSnippet"] = expect
        fixtures.append(entry)

    # 11 bad/* rows
    fixtures.extend([
        {
            "id": "bad_big_png",
            "recipe": "big_image_3160x3160_png",
            "ext": "png",
            "group": "bad",
            "expectedKind": "IMAGE",
            "expectedState": "ERROR",
            "expectedDimensions": {"width": 3160, "height": 3160},
            "editable": False,
            "source": "runtime",
            "tags": ["bad", "large", "runtime-only"],
        },
        {
            "id": "bad_big_txt",
            "recipe": "big_text_1mb_txt",
            "ext": "txt",
            "group": "bad",
            "expectedKind": "TEXT",
            "expectedState": "OK",
            "expectSnippet": "FileVista large text stress line",
            "editable": True,
            "source": "runtime",
            "tags": ["bad", "large", "runtime-only"],
        },
        {
            "id": "bad_corrupt_docx",
            "file": "fixtures/small/bad/corrupt.docx",
            "ext": "docx",
            "group": "bad",
            "expectedKind": "DOCX",
            "expectedState": "ERROR",
            "expectSnippet": "corrupted",
            "editable": False,
            "source": "synthetic",
            "tags": ["bad", "corrupt", "ooxml"],
        },
        {
            "id": "bad_corrupt_pdf",
            "file": "fixtures/small/bad/corrupt.pdf",
            "ext": "pdf",
            "group": "bad",
            "expectedKind": "PDF",
            "expectedState": "ERROR",
            "expectSnippet": "corrupted",
            "editable": False,
            "source": "generated",
            "tags": ["bad", "corrupt"],
        },
        {
            "id": "bad_crlf_txt",
            "file": "fixtures/small/bad/crlf.txt",
            "ext": "txt",
            "group": "bad",
            "expectedKind": "TEXT",
            "expectedState": "OK",
            "expectSnippet": "Line 1 (CRLF)",
            "editable": True,
            "source": "generated",
            "tags": ["bad", "crlf", "editable"],
        },
        {
            "id": "bad_empty_txt",
            "file": "fixtures/small/bad/empty.txt",
            "ext": "txt",
            "group": "bad",
            "expectedKind": "TEXT",
            "expectedState": "ERROR",
            "expectSnippet": "empty",
            "editable": True,
            "source": "generated",
            "tags": ["bad", "empty"],
        },
        {
            "id": "bad_encrypted_pdf",
            "file": "fixtures/small/bad/encrypted.pdf",
            "ext": "pdf",
            "group": "bad",
            "expectedKind": "PDF",
            "expectedState": "ERROR",
            "expectSnippet": "encrypted",
            "editable": False,
            "source": "generated",
            "tags": ["bad", "encrypted"],
        },
        {
            "id": "bad_huge_pixels_png",
            "recipe": "huge_pixel_image_png",
            "ext": "png",
            "group": "bad",
            "expectedKind": "IMAGE",
            "expectedState": "OK",
            "expectedDimensions": {"width": 16384, "height": 16384},
            "editable": False,
            "source": "runtime",
            "tags": ["bad", "oom-risk", "runtime-only"],
        },
        {
            "id": "bad_non_utf8_txt",
            "file": "fixtures/small/bad/non_utf8.txt",
            "ext": "txt",
            "group": "bad",
            "expectedKind": "TEXT",
            "expectedState": "ERROR",
            "expectSnippet": "UTF-8",
            "editable": True,
            "source": "generated",
            "tags": ["bad", "encoding"],
        },
        {
            "id": "bad_tamil_txt",
            "file": "fixtures/small/bad/tamil.txt",
            "ext": "txt",
            "group": "bad",
            "expectedKind": "TEXT",
            "expectedState": "OK",
            "expectSnippet": "தமிழ் ஒரு செம்மொழி",
            "editable": True,
            "source": "generated",
            "tags": ["bad", "unicode", "editable"],
        },
        {
            "id": "bad_wrong_ext_png",
            "file": "fixtures/small/bad/wrong_ext.png",
            "ext": "png",
            "group": "bad",
            "expectedKind": "IMAGE",
            "expectedState": "ERROR",
            "expectSnippet": "corrupted",
            "editable": False,
            "source": "generated",
            "tags": ["bad", "mismatch"],
        },
    ])

    # 5 names/* rows
    fixtures.extend([
        {
            "id": "names_uppercase_pdf",
            "file": "fixtures/small/names/SAMPLE.PDF",
            "ext": "pdf",
            "group": "names",
            "expectedKind": "PDF",
            "expectedState": "OK",
            "expectSnippet": "FileVista Uppercase PDF",
            "editable": False,
            "source": "generated",
            "tags": ["names", "uppercase"],
        },
        {
            "id": "names_spaces_txt",
            "file": "fixtures/small/names/my sample notes.txt",
            "ext": "txt",
            "group": "names",
            "expectedKind": "TEXT",
            "expectedState": "OK",
            "expectSnippet": "Space-separated filename test",
            "editable": True,
            "source": "generated",
            "tags": ["names", "spaces", "editable"],
        },
        {
            "id": "names_multidot_docx",
            "file": "fixtures/small/names/my.report.final.docx",
            "ext": "docx",
            "group": "names",
            "expectedKind": "DOCX",
            "expectedState": "OK",
            "expectSnippet": "Multi-dot DOCX test",
            "editable": False,
            "source": "synthetic",
            "tags": ["names", "multi-dot", "ooxml"],
        },
        {
            "id": "names_no_extension",
            "file": "fixtures/small/names/no_extension",
            "ext": "",
            "group": "names",
            "expectedKind": "UNSUPPORTED",
            "expectedState": "UNSUPPORTED",
            "expectSnippet": "cannot be previewed",
            "editable": False,
            "source": "generated",
            "tags": ["names", "unsupported", "no-ext"],
        },
        {
            "id": "names_tamil_txt",
            "file": "fixtures/small/names/தமிழ்_கோப்பு.txt",
            "ext": "txt",
            "group": "names",
            "expectedKind": "TEXT",
            "expectedState": "OK",
            "expectSnippet": "Tamil filename test",
            "editable": True,
            "source": "generated",
            "tags": ["names", "unicode", "editable"],
        },
    ])

    unsupported_fixtures = [
        {"id": "unsup_doc", "file": "fixtures/small/unsupported/sample.doc", "ext": "doc", "group": "unsupported", "expectedKind": "UNSUPPORTED", "expectedState": "UNSUPPORTED", "expectSnippet": "cannot be previewed", "editable": False, "source": "generated", "tags": ["unsupported"]},
        {"id": "unsup_xls", "file": "fixtures/small/unsupported/sample.xls", "ext": "xls", "group": "unsupported", "expectedKind": "UNSUPPORTED", "expectedState": "UNSUPPORTED", "expectSnippet": "cannot be previewed", "editable": False, "source": "generated", "tags": ["unsupported"]},
        {"id": "unsup_ppt", "file": "fixtures/small/unsupported/sample.ppt", "ext": "ppt", "group": "unsupported", "expectedKind": "UNSUPPORTED", "expectedState": "UNSUPPORTED", "expectSnippet": "cannot be previewed", "editable": False, "source": "generated", "tags": ["unsupported"]},
        {"id": "unsup_rtf", "file": "fixtures/small/unsupported/sample.rtf", "ext": "rtf", "group": "unsupported", "expectedKind": "UNSUPPORTED", "expectedState": "UNSUPPORTED", "expectSnippet": "cannot be previewed", "editable": False, "source": "generated", "tags": ["unsupported"]},
        {"id": "unsup_zip", "file": "fixtures/small/unsupported/sample.zip", "ext": "zip", "group": "unsupported", "expectedKind": "UNSUPPORTED", "expectedState": "UNSUPPORTED", "expectSnippet": "cannot be previewed", "editable": False, "source": "generated", "tags": ["unsupported"]},
    ]

    real_fixtures = [
        {
            "id": "real_docx",
            "file": "C:/Users/s0764/Desktop/FileVista-testkit/real/sample.docx",
            "ext": "docx",
            "group": "real",
            "expectedKind": "DOCX",
            "expectedState": "OK",
            "expectSnippet": "Real Word document",
            "editable": False,
            "source": "real",
            "status": "BLOCKED",
            "reason": "Missing directory C:/Users/s0764/Desktop/FileVista-testkit/real/",
            "tags": ["real", "ooxml", "blocked"],
        },
        {
            "id": "real_xlsx",
            "file": "C:/Users/s0764/Desktop/FileVista-testkit/real/sample.xlsx",
            "ext": "xlsx",
            "group": "real",
            "expectedKind": "XLSX",
            "expectedState": "OK",
            "expectSnippet": "Real Excel workbook",
            "editable": False,
            "source": "real",
            "status": "BLOCKED",
            "reason": "Missing directory C:/Users/s0764/Desktop/FileVista-testkit/real/",
            "tags": ["real", "ooxml", "blocked"],
        },
        {
            "id": "real_pptx",
            "file": "C:/Users/s0764/Desktop/FileVista-testkit/real/sample.pptx",
            "ext": "pptx",
            "group": "real",
            "expectedKind": "PPTX",
            "expectedState": "OK",
            "expectSnippet": "Real PowerPoint presentation",
            "editable": False,
            "source": "real",
            "status": "BLOCKED",
            "reason": "Missing directory C:/Users/s0764/Desktop/FileVista-testkit/real/",
            "tags": ["real", "ooxml", "blocked"],
        },
    ]

    runtime_recipes = [
        {"id": "recipe_big_image", "recipe": "big_image_3160x3160_png", "ext": "png", "description": "3160x3160 random RGB PNG (~30 MB)", "params": {"width": 3160, "height": 3160, "seed": 42}},
        {"id": "recipe_huge_pixel_image", "recipe": "huge_pixel_image_png", "ext": "png", "description": "16384x16384 solid-color PNG (high pixel count, small file)", "params": {"width": 16384, "height": 16384}},
        {"id": "recipe_big_text_1mb", "recipe": "big_text_1mb_txt", "ext": "txt", "description": "1 MB UTF-8 text file (> 512 KB preview/editor cap)", "params": {"targetBytes": 1048576}},
        {"id": "recipe_zip_bomb", "recipe": "zip_bomb_docx", "ext": "docx", "description": "DOCX with word/document.xml expanding > 32 MB", "params": {"uncompressedBytes": 35651584}},
        {"id": "recipe_zip_100k_entries", "recipe": "zip_100k_entries_docx", "ext": "docx", "description": "DOCX archive containing 100,000 entries (> 500 cap)", "params": {"entryCount": 100000}},
        {"id": "recipe_deep_json", "recipe": "deep_nested_json", "ext": "json", "description": "JSON nested > 64 levels deep", "params": {"depth": 128}},
        {"id": "recipe_50mb_csv", "recipe": "csv_50mb_single_line", "ext": "csv", "description": "50 MB single-line CSV (> 512 KB cap)", "params": {"targetBytes": 52428800}},
    ]

    return {
        "version": 1,
        "editableExtensionsSource": ["txt", "md"],
        "fixtures": fixtures,
        "unsupportedFixtures": unsupported_fixtures,
        "realFixtures": real_fixtures,
        "runtimeRecipes": runtime_recipes,
    }


def main() -> None:
    generate_small_fixtures()
    manifest = build_manifest()
    MANIFEST_PATH.parent.mkdir(parents=True, exist_ok=True)
    MANIFEST_PATH.write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(
        f"Generated {len(manifest['fixtures'])} matrix rows, "
        f"{len(manifest['unsupportedFixtures'])} unsupported rows, "
        f"{len(manifest['realFixtures'])} real rows (BLOCKED), "
        f"{len(manifest['runtimeRecipes'])} runtime recipes."
    )


if __name__ == "__main__":
    main()
