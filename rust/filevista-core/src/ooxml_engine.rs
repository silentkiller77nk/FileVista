use quick_xml::events::Event;
use quick_xml::Reader;
use serde::Serialize;
use std::fs::File;
use std::io::Read;
use zip::ZipArchive;

const MAX_ZIP_ENTRIES: usize = 1_500;
const MAX_ENTRY_BYTES: usize = 12 * 1024 * 1024;
const MAX_TOTAL_UNCOMPRESSED_BYTES: u64 = 40 * 1024 * 1024;
const MAX_COMPRESSION_RATIO: u64 = 100;

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DocxBlockDto {
    pub text: String,
    pub heading_level: Option<u8>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DocxResponse {
    pub ok: bool,
    pub blocks: Vec<DocxBlockDto>,
    pub truncated: bool,
    pub error: Option<String>,
}

impl DocxResponse {
    pub fn err(msg: impl Into<String>) -> Self {
        Self {
            ok: false,
            blocks: Vec::new(),
            truncated: false,
            error: Some(msg.into()),
        }
    }
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PptxGroupDto {
    pub text: String,
    pub is_title: bool,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PptxSlideDto {
    pub slide_number: usize,
    pub groups: Vec<PptxGroupDto>,
    pub notes: Option<String>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PptxResponse {
    pub ok: bool,
    pub slides: Vec<PptxSlideDto>,
    pub truncated: bool,
    pub error: Option<String>,
}

impl PptxResponse {
    pub fn err(msg: impl Into<String>) -> Self {
        Self {
            ok: false,
            slides: Vec::new(),
            truncated: false,
            error: Some(msg.into()),
        }
    }
}

pub(crate) fn contains_unsafe_dtd(xml: &str) -> bool {
    let lower = xml.to_ascii_lowercase();
    lower.contains("<!doctype") || lower.contains("<!entity")
}

/// Safely resolves a relative OOXML `.rels` target against `base_dir` (e.g., `"ppt/slides"`),
/// returning `None` if it attempts path traversal outside `required_root` (e.g., `"ppt/"`).
pub(crate) fn resolve_rel_target(base_dir: &str, target: &str, required_root: &str) -> Option<String> {
    let normalized_target = target.trim().replace('\\', "/");
    if normalized_target.is_empty()
        || normalized_target.starts_with('/')
        || normalized_target.contains("://")
        || normalized_target.contains(':')
    {
        return None;
    }

    let mut stack: Vec<&str> = base_dir
        .split('/')
        .filter(|s| !s.is_empty() && *s != ".")
        .collect();

    for seg in normalized_target.split('/') {
        match seg {
            "" | "." => continue,
            ".." => {
                if stack.is_empty() {
                    return None;
                }
                stack.pop();
            }
            other => stack.push(other),
        }
    }

    let joined = stack.join("/");
    if joined.starts_with(required_root) && !joined.split('/').any(|s| s == "..") {
        Some(joined)
    } else {
        None
    }
}

fn read_bounded_entry(
    archive: &mut ZipArchive<File>,
    entry_name: &str,
    total_read: &mut u64,
) -> Result<String, String> {
    let entry = archive
        .by_name(entry_name)
        .map_err(|_| format!("Missing OOXML entry: {entry_name}"))?;

    let compressed = entry.compressed_size();
    let declared = entry.size();
    if compressed > 0 && declared > 128 * 1024 && declared / compressed > MAX_COMPRESSION_RATIO {
        return Err("Archive compression ratio exceeds safe limits.".to_string());
    }

    let mut buf = Vec::with_capacity(declared.min(64 * 1024) as usize);
    let mut limited = entry.take((MAX_ENTRY_BYTES + 1) as u64);
    limited
        .read_to_end(&mut buf)
        .map_err(|e| format!("Failed reading OOXML entry: {e}"))?;

    if buf.len() > MAX_ENTRY_BYTES {
        return Err("OOXML entry exceeds maximum safe preview size.".to_string());
    }

    *total_read = total_read.saturating_add(buf.len() as u64);
    if *total_read > MAX_TOTAL_UNCOMPRESSED_BYTES {
        return Err("OOXML total uncompressed size exceeds safe limits.".to_string());
    }

    let xml = String::from_utf8(buf).map_err(|e| format!("Invalid UTF-8 in XML: {e}"))?;
    if contains_unsafe_dtd(&xml) {
        return Err("Unsafe XML DTD/ENTITY declaration rejected.".to_string());
    }
    Ok(xml)
}

fn open_safe_zip(path: &str) -> Result<ZipArchive<File>, String> {
    let file = File::open(path).map_err(|e| format!("Unable to open file: {e}"))?;
    let archive = ZipArchive::new(file).map_err(|e| format!("Invalid ZIP container: {e}"))?;
    if archive.len() > MAX_ZIP_ENTRIES {
        return Err("Archive contains too many entries to preview safely.".to_string());
    }
    Ok(archive)
}

fn heading_level_from_style(style_val: &str) -> Option<u8> {
    let lower = style_val.trim().to_ascii_lowercase();
    if lower == "title" {
        return Some(1);
    }
    if lower == "subtitle" {
        return Some(2);
    }
    if let Some(rest) = lower.strip_prefix("heading") {
        let digits: String = rest.trim().chars().take_while(|c| c.is_ascii_digit()).collect();
        if let Ok(n) = digits.parse::<u8>() {
            if (1..=6).contains(&n) {
                return Some(n);
            }
        }
    }
    None
}

fn local_name(raw: &[u8]) -> &[u8] {
    match raw.iter().rposition(|&b| b == b':') {
        Some(idx) => &raw[idx + 1..],
        None => raw,
    }
}

pub(crate) fn extract_docx_blocks_from_xml(
    xml: &str,
    max_blocks: usize,
) -> Result<(Vec<DocxBlockDto>, bool), String> {
    if contains_unsafe_dtd(xml) {
        return Err("Unsafe XML DTD/ENTITY declaration rejected.".to_string());
    }

    let cap = max_blocks.clamp(1, 5_000);
    let mut reader = Reader::from_str(xml);
    reader.config_mut().trim_text(false);

    let mut blocks = Vec::new();
    let mut truncated = false;

    let mut in_paragraph = false;
    let mut in_text = false;
    let mut in_table_row = false;
    let mut in_table_cell = false;

    let mut para_text = String::new();
    let mut para_heading: Option<u8> = None;
    let mut row_cells: Vec<String> = Vec::new();
    let mut cell_text = String::new();

    loop {
        match reader.read_event() {
            Ok(Event::Start(ref e)) => {
                let name_bytes = e.name().as_ref().to_vec();
                let ln = local_name(&name_bytes);
                match ln {
                    b"tr" => {
                        in_table_row = true;
                        row_cells.clear();
                    }
                    b"tc" if in_table_row => {
                        in_table_cell = true;
                        cell_text.clear();
                    }
                    b"p" => {
                        in_paragraph = true;
                        para_text.clear();
                        para_heading = None;
                    }
                    b"t" if in_paragraph => in_text = true,
                    b"pStyle" if in_paragraph => {
                        for attr in e.attributes().flatten() {
                            if local_name(attr.key.as_ref()) == b"val" {
                                if let Ok(v) = attr.unescape_value() {
                                    para_heading = heading_level_from_style(&v);
                                }
                            }
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Empty(ref e)) => {
                let name_bytes = e.name().as_ref().to_vec();
                let ln = local_name(&name_bytes);
                match ln {
                    b"pStyle" if in_paragraph => {
                        for attr in e.attributes().flatten() {
                            if local_name(attr.key.as_ref()) == b"val" {
                                if let Ok(v) = attr.unescape_value() {
                                    para_heading = heading_level_from_style(&v);
                                }
                            }
                        }
                    }
                    b"tab" if in_paragraph => para_text.push('\t'),
                    b"br" if in_paragraph => para_text.push('\n'),
                    _ => {}
                }
            }
            Ok(Event::Text(ref e)) if in_text => {
                if let Ok(unescaped) = e.unescape() {
                    para_text.push_str(&unescaped);
                }
            }
            Ok(Event::End(ref e)) => {
                let name_bytes = e.name().as_ref().to_vec();
                let ln = local_name(&name_bytes);
                match ln {
                    b"t" => in_text = false,
                    b"p" if in_paragraph => {
                        in_paragraph = false;
                        in_text = false;
                        let trimmed = para_text.trim();
                        if !trimmed.is_empty() {
                            if in_table_cell {
                                if !cell_text.is_empty() {
                                    cell_text.push(' ');
                                }
                                cell_text.push_str(trimmed);
                            } else if blocks.len() < cap {
                                blocks.push(DocxBlockDto {
                                    text: trimmed.to_string(),
                                    heading_level: para_heading,
                                });
                            } else {
                                truncated = true;
                                break;
                            }
                        }
                    }
                    b"tc" if in_table_cell => {
                        in_table_cell = false;
                        row_cells.push(cell_text.trim().to_string());
                        cell_text.clear();
                    }
                    b"tr" if in_table_row => {
                        in_table_row = false;
                        let line = row_cells.join(" | ");
                        let trimmed = line.trim();
                        if !trimmed.is_empty() {
                            if blocks.len() < cap {
                                blocks.push(DocxBlockDto {
                                    text: trimmed.to_string(),
                                    heading_level: None,
                                });
                            } else {
                                truncated = true;
                                break;
                            }
                        }
                    }
                    _ => {}
                }
            }
            Ok(Event::Eof) => break,
            Err(e) => return Err(format!("Invalid DOCX XML: {e}")),
            _ => {}
        }
    }

    Ok((blocks, truncated))
}

pub fn parse_docx(path: &str, max_blocks: usize) -> DocxResponse {
    let mut archive = match open_safe_zip(path) {
        Ok(a) => a,
        Err(msg) => return DocxResponse::err(msg),
    };
    let mut total_read = 0u64;
    let xml = match read_bounded_entry(&mut archive, "word/document.xml", &mut total_read) {
        Ok(x) => x,
        Err(msg) => return DocxResponse::err(msg),
    };

    match extract_docx_blocks_from_xml(&xml, max_blocks) {
        Ok((blocks, truncated)) => DocxResponse {
            ok: true,
            blocks,
            truncated,
            error: None,
        },
        Err(msg) => DocxResponse::err(msg),
    }
}

fn parse_slide_number(entry_name: &str) -> Option<usize> {
    let file = entry_name.strip_prefix("ppt/slides/slide")?;
    let num = file.strip_suffix(".xml")?;
    num.parse::<usize>().ok()
}

pub(crate) fn extract_pptx_groups_from_xml(xml: &str) -> Result<Vec<PptxGroupDto>, String> {
    if contains_unsafe_dtd(xml) {
        return Err("Unsafe XML DTD/ENTITY declaration rejected.".to_string());
    }

    let mut reader = Reader::from_str(xml);
    reader.config_mut().trim_text(false);

    let mut groups = Vec::new();
    let mut in_shape = false;
    let mut is_title = false;
    let mut in_para = false;
    let mut in_text = false;
    let mut shape_lines: Vec<String> = Vec::new();
    let mut para_buf = String::new();

    loop {
        match reader.read_event() {
            Ok(Event::Start(ref e)) => {
                let name_bytes = e.name().as_ref().to_vec();
                match local_name(&name_bytes) {
                    b"sp" => {
                        in_shape = true;
                        is_title = false;
                        shape_lines.clear();
                    }
                    b"ph" if in_shape => {
                        for attr in e.attributes().flatten() {
                            if local_name(attr.key.as_ref()) == b"type" {
                                if let Ok(v) = attr.unescape_value() {
                                    let lower = v.to_ascii_lowercase();
                                    if lower == "title" || lower == "ctrtitle" {
                                        is_title = true;
                                    }
                                }
                            }
                        }
                    }
                    b"p" if in_shape => {
                        in_para = true;
                        para_buf.clear();
                    }
                    b"t" if in_para => in_text = true,
                    _ => {}
                }
            }
            Ok(Event::Empty(ref e)) => {
                let name_bytes = e.name().as_ref().to_vec();
                match local_name(&name_bytes) {
                    b"ph" if in_shape => {
                        for attr in e.attributes().flatten() {
                            if local_name(attr.key.as_ref()) == b"type" {
                                if let Ok(v) = attr.unescape_value() {
                                    let lower = v.to_ascii_lowercase();
                                    if lower == "title" || lower == "ctrtitle" {
                                        is_title = true;
                                    }
                                }
                            }
                        }
                    }
                    b"br" if in_para => para_buf.push('\n'),
                    _ => {}
                }
            }
            Ok(Event::Text(ref e)) if in_text => {
                if let Ok(unescaped) = e.unescape() {
                    para_buf.push_str(&unescaped);
                }
            }
            Ok(Event::End(ref e)) => {
                let name_bytes = e.name().as_ref().to_vec();
                match local_name(&name_bytes) {
                    b"t" => in_text = false,
                    b"p" if in_para => {
                        in_para = false;
                        in_text = false;
                        let trimmed = para_buf.trim();
                        if !trimmed.is_empty() {
                            shape_lines.push(trimmed.to_string());
                        }
                    }
                    b"sp" if in_shape => {
                        in_shape = false;
                        let joined = shape_lines.join("\n");
                        let trimmed = joined.trim();
                        if !trimmed.is_empty() {
                            groups.push(PptxGroupDto {
                                text: trimmed.to_string(),
                                is_title,
                            });
                        }
                        shape_lines.clear();
                    }
                    _ => {}
                }
            }
            Ok(Event::Eof) => break,
            Err(e) => return Err(format!("Invalid PPTX slide XML: {e}")),
            _ => {}
        }
    }

    Ok(groups)
}

pub(crate) fn extract_notes_target_from_rels(rels_xml: &str) -> Option<String> {
    if contains_unsafe_dtd(rels_xml) {
        return None;
    }
    let mut reader = Reader::from_str(rels_xml);
    loop {
        match reader.read_event() {
            Ok(Event::Empty(ref e)) | Ok(Event::Start(ref e)) => {
                if local_name(e.name().as_ref()) == b"Relationship" {
                    let mut rel_type = None;
                    let mut target = None;
                    for attr in e.attributes().flatten() {
                        match local_name(attr.key.as_ref()) {
                            b"Type" => rel_type = attr.unescape_value().ok().map(|v| v.into_owned()),
                            b"Target" => target = attr.unescape_value().ok().map(|v| v.into_owned()),
                            _ => {}
                        }
                    }
                    if let (Some(rt), Some(tgt)) = (rel_type, target) {
                        if rt.to_ascii_lowercase().contains("notesslide") {
                            return resolve_rel_target("ppt/slides", &tgt, "ppt/");
                        }
                    }
                }
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
    }
    None
}

pub fn parse_pptx(path: &str, max_slides: usize) -> PptxResponse {
    let cap = max_slides.clamp(1, 500);
    let mut archive = match open_safe_zip(path) {
        Ok(a) => a,
        Err(msg) => return PptxResponse::err(msg),
    };

    let mut slide_entries: Vec<(usize, String)> = Vec::new();
    for i in 0..archive.len() {
        if let Ok(entry) = archive.by_index(i) {
            let name = entry.name().to_string();
            if let Some(num) = parse_slide_number(&name) {
                slide_entries.push((num, name));
            }
        }
    }
    slide_entries.sort_by_key(|(num, _)| *num);

    if slide_entries.is_empty() {
        return PptxResponse::err("This presentation has no readable slides.");
    }

    let truncated = slide_entries.len() > cap;
    let mut total_read = 0u64;
    let mut slides = Vec::with_capacity(slide_entries.len().min(cap));

    for (slide_number, entry_name) in slide_entries.into_iter().take(cap) {
        let slide_xml = match read_bounded_entry(&mut archive, &entry_name, &mut total_read) {
            Ok(x) => x,
            Err(msg) => return PptxResponse::err(msg),
        };
        let groups = match extract_pptx_groups_from_xml(&slide_xml) {
            Ok(g) => g,
            Err(msg) => return PptxResponse::err(msg),
        };

        let rels_name = format!("ppt/slides/_rels/slide{slide_number}.xml.rels");
        let notes = read_bounded_entry(&mut archive, &rels_name, &mut total_read)
            .ok()
            .and_then(|rels_xml| extract_notes_target_from_rels(&rels_xml))
            .and_then(|target_path| {
                read_bounded_entry(&mut archive, &target_path, &mut total_read).ok()
            })
            .and_then(|notes_xml| extract_pptx_groups_from_xml(&notes_xml).ok())
            .map(|note_groups| {
                note_groups
                    .into_iter()
                    .filter(|g| !g.text.trim().is_empty())
                    .map(|g| g.text)
                    .collect::<Vec<_>>()
                    .join("\n")
            })
            .filter(|s| !s.trim().is_empty());

        slides.push(PptxSlideDto {
            slide_number,
            groups,
            notes,
        });
    }

    PptxResponse {
        ok: true,
        slides,
        truncated,
        error: None,
    }
}
