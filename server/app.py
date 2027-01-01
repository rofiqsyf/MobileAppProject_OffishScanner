"""
Offish Self-Hosted "Mode Ultra-Akurat" Companion API
- Word (.doc/.docx/.odt) -> PDF : Proxies to Gotenberg 8 (LibreOffice, ~98-99% fidelity, charts, SmartArt, RTL)
- PDF -> Word (.docx)           : IBM Docling (MIT, CPU-friendly) + python-docx structured exporter
"""
import hmac
import math
import os
import re
import tempfile
from typing import Optional

import httpx
from docx import Document
from docx.shared import Pt
from fastapi import FastAPI, File, Header, HTTPException, UploadFile
from fastapi.responses import FileResponse, JSONResponse
from starlette.background import BackgroundTask
from starlette.concurrency import run_in_threadpool

GOTENBERG_URL = os.environ.get("GOTENBERG_URL", "http://gotenberg:3000").rstrip("/")
API_TOKEN = os.environ.get("OFFISH_API_TOKEN", "").strip()
MAX_UPLOAD_BYTES = int(os.environ.get("OFFISH_MAX_UPLOAD_BYTES", str(100 * 1024 * 1024)))
XML_ILLEGAL_RE = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f]")

app = FastAPI(title="Offish Ultra-Accurate Companion Server", version="1.0.0")

_docling_converter = None


def get_docling_converter():
    global _docling_converter
    if _docling_converter is None:
        from docling.document_converter import DocumentConverter
        _docling_converter = DocumentConverter()
    return _docling_converter


def verify_auth(authorization: Optional[str]):
    if not API_TOKEN:
        return
    expected = f"Bearer {API_TOKEN}"
    if not authorization or not hmac.compare_digest(authorization, expected):
        raise HTTPException(status_code=401, detail="Unauthorized")


def sanitize_stem(raw_name: Optional[str], fallback: str = "document") -> str:
    base = (raw_name or fallback).replace("\\", "/").split("/")[-1]
    stem = os.path.splitext(base)[0]
    stem = re.sub(r"[^A-Za-z0-9._ -]+", "_", stem).strip(" ._")
    return (stem[:80] if stem else fallback)


def clean_xml_text(value) -> str:
    if value is None:
        return ""
    if isinstance(value, float) and math.isnan(value):
        return ""
    return XML_ILLEGAL_RE.sub("", str(value))


def cleanup_files(*paths: str):
    for p in paths:
        try:
            if p and os.path.exists(p):
                os.remove(p)
        except OSError:
            pass


def _run_docling_to_docx(input_pdf_path: str, output_docx_path: str):
    converter = get_docling_converter()
    result = converter.convert(input_pdf_path)
    doc_model = result.document

    docx = Document()
    style = docx.styles["Normal"]
    style.font.name = "Calibri"
    style.font.size = Pt(11)

    for item, _level in doc_model.iterate_items():
        label = str(getattr(item, "label", "")).lower()
        if hasattr(item, "export_to_dataframe"):
            try:
                df = item.export_to_dataframe()
                if len(df.columns) > 0:
                    tbl = docx.add_table(rows=1 + len(df), cols=len(df.columns))
                    tbl.style = "Table Grid"
                    for ci, col_name in enumerate(df.columns):
                        run = tbl.rows[0].cells[ci].paragraphs[0].add_run(clean_xml_text(col_name))
                        run.bold = True
                    for ri, row in enumerate(df.itertuples(index=False), start=1):
                        for ci, val in enumerate(row):
                            tbl.rows[ri].cells[ci].text = clean_xml_text(val)
                    continue
            except Exception:
                pass
        if hasattr(item, "text") and item.text:
            text = clean_xml_text(item.text).strip()
            if not text:
                continue
            if "title" in label or "section_header" in label:
                lvl = 1 if "doc_title" in label else 2
                docx.add_heading(text, level=lvl)
            else:
                docx.add_paragraph(text)

    docx.save(output_docx_path)


@app.get("/health")
async def health():
    return {"status": "ok", "gotenberg": GOTENBERG_URL, "auth_enabled": bool(API_TOKEN)}


@app.post("/forms/libreoffice/convert")
async def convert_word_to_pdf(
    files: UploadFile = File(...),
    authorization: Optional[str] = Header(default=None),
):
    verify_auth(authorization)
    raw = await files.read(MAX_UPLOAD_BYTES + 1)
    if not raw:
        raise HTTPException(status_code=400, detail="Empty file")
    if len(raw) > MAX_UPLOAD_BYTES:
        raise HTTPException(status_code=413, detail="File too large")

    filename = os.path.basename((files.filename or "document.docx").replace("\\", "/"))
    async with httpx.AsyncClient(timeout=120.0) as client:
        resp = await client.post(
            f"{GOTENBERG_URL}/forms/libreoffice/convert",
            files={"files": (filename, raw, files.content_type or "application/octet-stream")},
        )
    if resp.status_code != 200 or not resp.content.startswith(b"%PDF"):
        return JSONResponse(status_code=502, content={"error": "Gotenberg conversion failed"})

    tmp_pdf = tempfile.NamedTemporaryFile(delete=False, suffix=".pdf")
    try:
        tmp_pdf.write(resp.content)
        tmp_pdf.close()
        stem = sanitize_stem(filename, "document")
        return FileResponse(
            tmp_pdf.name,
            media_type="application/pdf",
            filename=f"{stem}.pdf",
            background=BackgroundTask(cleanup_files, tmp_pdf.name),
        )
    except BaseException:
        try:
            tmp_pdf.close()
        except Exception:
            pass
        cleanup_files(tmp_pdf.name)
        raise


@app.post("/v1/convert/pdf-to-docx")
async def convert_pdf_to_docx(
    file: UploadFile = File(...),
    authorization: Optional[str] = Header(default=None),
):
    verify_auth(authorization)
    raw = await file.read(MAX_UPLOAD_BYTES + 1)
    if not raw or b"%PDF" not in raw[:1024]:
        raise HTTPException(status_code=400, detail="Invalid PDF file")
    if len(raw) > MAX_UPLOAD_BYTES:
        raise HTTPException(status_code=413, detail="File too large")

    tmp_in = tempfile.NamedTemporaryFile(delete=False, suffix=".pdf")
    tmp_out = tempfile.NamedTemporaryFile(delete=False, suffix=".docx")
    tmp_in.write(raw)
    tmp_in.close()
    tmp_out.close()

    try:
        await run_in_threadpool(_run_docling_to_docx, tmp_in.name, tmp_out.name)
        stem = sanitize_stem(file.filename, "document")
        return FileResponse(
            tmp_out.name,
            media_type="application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            filename=f"{stem}.docx",
            background=BackgroundTask(cleanup_files, tmp_in.name, tmp_out.name),
        )
    except HTTPException:
        cleanup_files(tmp_in.name, tmp_out.name)
        raise
    except Exception as exc:
        cleanup_files(tmp_in.name, tmp_out.name)
        raise HTTPException(status_code=500, detail=f"Docling conversion error: {exc}")
    except BaseException:
        cleanup_files(tmp_in.name, tmp_out.name)
        raise
