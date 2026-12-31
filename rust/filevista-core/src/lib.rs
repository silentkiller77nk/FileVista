pub mod ooxml_engine;
pub mod sheet_engine;
pub mod text_engine;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring, JNI_TRUE};
use jni::JNIEnv;
use serde::Serialize;
use std::panic::{catch_unwind, AssertUnwindSafe};

pub const CORE_ENGINE_VERSION: &str = "filevista-core-0.1.0";

#[derive(Serialize)]
struct ErrorEnvelope<'a> {
    ok: bool,
    error: &'a str,
}

fn error_json(message: &str) -> String {
    serde_json::to_string(&ErrorEnvelope {
        ok: false,
        error: message,
    })
    .unwrap_or_else(|_| r#"{"ok":false,"error":"Serialization failure"}"#.to_string())
}

fn to_jstring(env: &mut JNIEnv, json: String) -> jstring {
    match env.new_string(json) {
        Ok(js) => js.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn read_jstring(env: &mut JNIEnv, input: &JString) -> Result<String, String> {
    env.get_string(input)
        .map(|s| s.into())
        .map_err(|_| "Invalid string argument".to_string())
}

fn run_guarded<F>(f: F) -> String
where
    F: FnOnce() -> String,
{
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(out) => out,
        Err(_) => error_json("Native core internal error."),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_filevista_app_engine_nativecore_NativeCoreBridge_nativeVersion(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    to_jstring(&mut env, CORE_ENGINE_VERSION.to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_filevista_app_engine_nativecore_NativeCoreBridge_nativeParseSpreadsheet(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    max_rows: jint,
    max_cols: jint,
) -> jstring {
    let path_str = match read_jstring(&mut env, &path) {
        Ok(p) => p,
        Err(msg) => return to_jstring(&mut env, error_json(&msg)),
    };
    let out = run_guarded(|| {
        let resp = sheet_engine::parse_spreadsheet_window(
            &path_str,
            max_rows.max(1) as usize,
            max_cols.max(1) as usize,
        );
        serde_json::to_string(&resp).unwrap_or_else(|_| error_json("Failed encoding spreadsheet JSON"))
    });
    to_jstring(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_filevista_app_engine_nativecore_NativeCoreBridge_nativeParseDocx(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    max_blocks: jint,
) -> jstring {
    let path_str = match read_jstring(&mut env, &path) {
        Ok(p) => p,
        Err(msg) => return to_jstring(&mut env, error_json(&msg)),
    };
    let out = run_guarded(|| {
        let resp = ooxml_engine::parse_docx(&path_str, max_blocks.max(1) as usize);
        serde_json::to_string(&resp).unwrap_or_else(|_| error_json("Failed encoding DOCX JSON"))
    });
    to_jstring(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_filevista_app_engine_nativecore_NativeCoreBridge_nativeParsePptx(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    max_slides: jint,
) -> jstring {
    let path_str = match read_jstring(&mut env, &path) {
        Ok(p) => p,
        Err(msg) => return to_jstring(&mut env, error_json(&msg)),
    };
    let out = run_guarded(|| {
        let resp = ooxml_engine::parse_pptx(&path_str, max_slides.max(1) as usize);
        serde_json::to_string(&resp).unwrap_or_else(|_| error_json("Failed encoding PPTX JSON"))
    });
    to_jstring(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_filevista_app_engine_nativecore_NativeCoreBridge_nativeReadTextWindow(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    start_line: jint,
    line_count: jint,
    max_bytes: jint,
) -> jstring {
    let path_str = match read_jstring(&mut env, &path) {
        Ok(p) => p,
        Err(msg) => return to_jstring(&mut env, error_json(&msg)),
    };
    let out = run_guarded(|| {
        let resp = text_engine::inspect_and_slice_text(
            &path_str,
            start_line.max(0) as usize,
            line_count.max(1) as usize,
            max_bytes.max(64) as usize,
        );
        serde_json::to_string(&resp).unwrap_or_else(|_| error_json("Failed encoding text window JSON"))
    });
    to_jstring(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_filevista_app_engine_nativecore_NativeCoreBridge_nativeSearchTextFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    query: JString,
    case_sensitive: jboolean,
    max_matches: jint,
) -> jstring {
    let path_str = match read_jstring(&mut env, &path) {
        Ok(p) => p,
        Err(msg) => return to_jstring(&mut env, error_json(&msg)),
    };
    let query_str = match read_jstring(&mut env, &query) {
        Ok(q) => q,
        Err(msg) => return to_jstring(&mut env, error_json(&msg)),
    };
    let out = run_guarded(|| {
        let resp = text_engine::search_text_file(
            &path_str,
            &query_str,
            case_sensitive == JNI_TRUE,
            max_matches.max(1) as usize,
        );
        serde_json::to_string(&resp).unwrap_or_else(|_| error_json("Failed encoding search JSON"))
    });
    to_jstring(&mut env, out)
}

#[cfg(test)]
mod tests {
    use super::ooxml_engine::{
        contains_unsafe_dtd, extract_docx_blocks_from_xml, extract_notes_target_from_rels,
        extract_pptx_groups_from_xml, parse_docx, parse_pptx, resolve_rel_target,
    };
    use super::sheet_engine::parse_spreadsheet_window;
    use super::text_engine::{inspect_and_slice_text, search_text_file};
    use std::fs::{self, File};
    use std::io::Write;
    use std::path::PathBuf;
    use std::sync::atomic::{AtomicUsize, Ordering};
    use zip::write::SimpleFileOptions;
    use zip::ZipWriter;

    static TEMP_SEQ: AtomicUsize = AtomicUsize::new(0);

    fn temp_path(ext: &str) -> PathBuf {
        let id = TEMP_SEQ.fetch_add(1, Ordering::Relaxed);
        let pid = std::process::id();
        std::env::temp_dir().join(format!("fv_core_test_{pid}_{id}.{ext}"))
    }

    #[test]
    fn text_window_handles_empty_file() {
        let p = temp_path("log");
        File::create(&p).unwrap();
        let resp = inspect_and_slice_text(p.to_str().unwrap(), 0, 100, 4096);
        let _ = fs::remove_file(&p);
        assert!(resp.ok);
        assert_eq!(resp.total_lines, 0);
        assert_eq!(resp.returned_lines, 0);
        assert!(resp.text.is_empty());
        assert!(!resp.truncated);
    }

    #[test]
    fn text_search_handles_empty_file() {
        let p = temp_path("log");
        File::create(&p).unwrap();
        let resp = search_text_file(p.to_str().unwrap(), "ERROR", true, 50);
        let _ = fs::remove_file(&p);
        assert!(resp.ok);
        assert_eq!(resp.total_matches, 0);
        assert!(resp.matches.is_empty());
    }

    #[test]
    fn text_window_slices_and_preserves_utf8_boundary() {
        let p = temp_path("txt");
        {
            let mut f = File::create(&p).unwrap();
            writeln!(f, "line0 வணக்கம் உலகம்").unwrap();
            writeln!(f, "line1 தமிழ் சோதனை").unwrap();
            writeln!(f, "line2 alpha beta").unwrap();
            write!(f, "line3 final").unwrap();
        }
        let slice = inspect_and_slice_text(p.to_str().unwrap(), 1, 2, 4096);
        assert!(slice.ok);
        assert_eq!(slice.total_lines, 4);
        assert_eq!(slice.returned_lines, 2);
        assert!(slice.truncated);
        assert_eq!(slice.text, "line1 தமிழ் சோதனை\nline2 alpha beta");

        // Tight byte limit must not panic or emit invalid UTF-8.
        let tight = inspect_and_slice_text(p.to_str().unwrap(), 0, 4, 64);
        let _ = fs::remove_file(&p);
        assert!(tight.ok);
        assert!(tight.truncated);
        assert!(tight.text.len() <= 64);
        assert!(!tight.text.contains('\u{FFFD}'));
    }

    #[test]
    fn text_search_finds_tamil_and_ascii_matches() {
        let p = temp_path("log");
        {
            let mut f = File::create(&p).unwrap();
            writeln!(f, "INFO boot ok").unwrap();
            writeln!(f, "ERROR தமிழ் பிழை code=42").unwrap();
            writeln!(f, "warn retry queued").unwrap();
            writeln!(f, "INFO done").unwrap();
        }
        let tamil = search_text_file(p.to_str().unwrap(), "தமிழ்", true, 20);
        assert!(tamil.ok);
        assert_eq!(tamil.total_lines, 4);
        assert_eq!(tamil.total_matches, 1);
        assert_eq!(tamil.matches[0].line_number, 2);
        assert!(tamil.matches[0].snippet.contains("தமிழ் பிழை"));

        let ci = search_text_file(p.to_str().unwrap(), "WARN", false, 20);
        let _ = fs::remove_file(&p);
        assert!(ci.ok);
        assert_eq!(ci.total_matches, 1);
        assert_eq!(ci.matches[0].line_number, 3);
    }

    #[test]
    fn ooxml_rejects_xxe_doctype_and_entity() {
        let malicious = r#"<?xml version="1.0"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><w:document/>"#;
        assert!(contains_unsafe_dtd(malicious));
        assert!(extract_docx_blocks_from_xml(malicious, 100).is_err());
        assert!(extract_pptx_groups_from_xml(malicious).is_err());
    }

    #[test]
    fn ooxml_rejects_path_traversal_and_normalizes_backslashes() {
        assert_eq!(
            resolve_rel_target("ppt/slides", "../../META-INF/secret.xml", "ppt/"),
            None
        );
        assert_eq!(
            resolve_rel_target("ppt/slides", "/etc/passwd", "ppt/"),
            None
        );
        assert_eq!(
            resolve_rel_target("ppt/slides", r"..\notesSlides\notesSlide1.xml", "ppt/"),
            Some("ppt/notesSlides/notesSlide1.xml".to_string())
        );

        let traversal_rels = r#"<Relationships><Relationship Id="r1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="../../secret.xml"/></Relationships>"#;
        assert_eq!(extract_notes_target_from_rels(traversal_rels), None);
    }

    #[test]
    fn ooxml_parses_valid_docx_with_heading_paragraph_and_table() {
        let p = temp_path("docx");
        {
            let file = File::create(&p).unwrap();
            let mut zip = ZipWriter::new(file);
            let opts = SimpleFileOptions::default();
            zip.start_file("word/document.xml", opts).unwrap();
            zip.write_all(
                br#"<?xml version="1.0" encoding="UTF-8"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Quarterly Report</w:t></w:r></w:p>
                    <w:p><w:r><w:t>Revenue &amp; margin summary.</w:t></w:r></w:p>
                    <w:tbl><w:tr>
                      <w:tc><w:p><w:r><w:t>Item</w:t></w:r></w:p></w:tc>
                      <w:tc><w:p><w:r><w:t>Total</w:t></w:r></w:p></w:tc>
                    </w:tr></w:tbl>
                  </w:body>
                </w:document>"#,
            )
            .unwrap();
            zip.finish().unwrap();
        }
        let resp = parse_docx(p.to_str().unwrap(), 50);
        let _ = fs::remove_file(&p);
        assert!(resp.ok);
        assert_eq!(resp.blocks.len(), 3);
        assert_eq!(resp.blocks[0].text, "Quarterly Report");
        assert_eq!(resp.blocks[0].heading_level, Some(1));
        assert_eq!(resp.blocks[1].text, "Revenue & margin summary.");
        assert_eq!(resp.blocks[2].text, "Item | Total");
    }

    #[test]
    fn ooxml_parses_valid_pptx_with_title_body_and_notes() {
        let p = temp_path("pptx");
        {
            let file = File::create(&p).unwrap();
            let mut zip = ZipWriter::new(file);
            let opts = SimpleFileOptions::default();
            zip.start_file("ppt/slides/slide1.xml", opts).unwrap();
            zip.write_all(
                br#"<?xml version="1.0" encoding="UTF-8"?>
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld><p:spTree>
                    <p:sp><p:nvSpPr><p:nvPr><p:ph type="ctrTitle"/></p:nvPr></p:nvSpPr><p:txBody><a:p><a:r><a:t>Pitch Deck</a:t></a:r></a:p></p:txBody></p:sp>
                    <p:sp><p:nvSpPr><p:nvPr/></p:nvSpPr><p:txBody><a:p><a:r><a:t>Offline First</a:t></a:r></a:p></p:txBody></p:sp>
                  </p:spTree></p:cSld>
                </p:sld>"#,
            )
            .unwrap();
            zip.start_file("ppt/slides/_rels/slide1.xml.rels", opts).unwrap();
            zip.write_all(
                br#"<?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="..\notesSlides\notesSlide1.xml"/>
                </Relationships>"#,
            )
            .unwrap();
            zip.start_file("ppt/notesSlides/notesSlide1.xml", opts).unwrap();
            zip.write_all(
                br#"<?xml version="1.0" encoding="UTF-8"?>
                <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld><p:spTree>
                    <p:sp><p:nvSpPr><p:nvPr/></p:nvSpPr><p:txBody><a:p><a:r><a:t>Speaker note here</a:t></a:r></a:p></p:txBody></p:sp>
                  </p:spTree></p:cSld>
                </p:notes>"#,
            )
            .unwrap();
            zip.finish().unwrap();
        }
        let resp = parse_pptx(p.to_str().unwrap(), 20);
        let _ = fs::remove_file(&p);
        assert!(resp.ok);
        assert_eq!(resp.slides.len(), 1);
        assert_eq!(resp.slides[0].slide_number, 1);
        assert_eq!(resp.slides[0].groups[0].text, "Pitch Deck");
        assert!(resp.slides[0].groups[0].is_title);
        assert_eq!(resp.slides[0].groups[1].text, "Offline First");
        assert_eq!(resp.slides[0].notes.as_deref(), Some("Speaker note here"));
    }

    #[test]
    fn ooxml_rejects_corrupt_docx_zip() {
        let p = temp_path("docx");
        fs::write(&p, b"not a zip archive").unwrap();
        let resp = parse_docx(p.to_str().unwrap(), 50);
        let _ = fs::remove_file(&p);
        assert!(!resp.ok);
        assert!(resp.error.is_some());
    }

    #[test]
    fn sheet_engine_parses_minimal_valid_xlsx() {
        let p = temp_path("xlsx");
        {
            let file = File::create(&p).unwrap();
            let mut zip = ZipWriter::new(file);
            let opts = SimpleFileOptions::default();

            zip.start_file("[Content_Types].xml", opts).unwrap();
            zip.write_all(
                br#"<?xml version="1.0" encoding="UTF-8"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                </Types>"#,
            )
            .unwrap();
            zip.start_file("_rels/.rels", opts).unwrap();
            zip.write_all(
                br#"<?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>"#,
            )
            .unwrap();
            zip.start_file("xl/workbook.xml", opts).unwrap();
            zip.write_all(
                br#"<?xml version="1.0" encoding="UTF-8"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets><sheet name="Sales" sheetId="1" r:id="rId1"/></sheets>
                </workbook>"#,
            )
            .unwrap();
            zip.start_file("xl/_rels/workbook.xml.rels", opts).unwrap();
            zip.write_all(
                br#"<?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                </Relationships>"#,
            )
            .unwrap();
            zip.start_file("xl/worksheets/sheet1.xml", opts).unwrap();
            zip.write_all(
                br#"<?xml version="1.0" encoding="UTF-8"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1">
                      <c r="A1" t="inlineStr"><is><t>Product</t></is></c>
                      <c r="B1" t="inlineStr"><is><t>Amount</t></is></c>
                    </row>
                    <row r="2">
                      <c r="A2" t="inlineStr"><is><t>Plan</t></is></c>
                      <c r="B2"><v>1490</v></c>
                    </row>
                  </sheetData>
                </worksheet>"#,
            )
            .unwrap();
            zip.finish().unwrap();
        }

        let resp = parse_spreadsheet_window(p.to_str().unwrap(), 100, 16);
        let _ = fs::remove_file(&p);
        assert!(resp.ok, "unexpected error: {:?}", resp.error);
        assert_eq!(resp.sheets.len(), 1);
        assert_eq!(resp.sheets[0].name, "Sales");
        assert_eq!(resp.sheets[0].total_rows, 2);
        assert_eq!(resp.sheets[0].rows[0], vec!["Product", "Amount"]);
        assert_eq!(resp.sheets[0].rows[1], vec!["Plan", "1490"]);
    }
}
