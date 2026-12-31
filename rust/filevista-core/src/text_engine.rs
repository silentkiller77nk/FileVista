use memchr::{memchr_iter, memmem};
use memmap2::{Mmap, MmapOptions};
use serde::Serialize;
use std::fs::File;

const MAX_SNIPPET_CHARS: usize = 240;

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TextWindowResponse {
    pub ok: bool,
    pub text: String,
    pub total_lines: usize,
    pub returned_lines: usize,
    pub start_line: usize,
    pub truncated: bool,
    pub error: Option<String>,
}

impl TextWindowResponse {
    pub fn err(msg: impl Into<String>) -> Self {
        Self {
            ok: false,
            text: String::new(),
            total_lines: 0,
            returned_lines: 0,
            start_line: 0,
            truncated: false,
            error: Some(msg.into()),
        }
    }
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TextSearchMatch {
    pub line_number: usize,
    pub snippet: String,
    pub byte_offset: usize,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TextSearchResponse {
    pub ok: bool,
    pub total_lines: usize,
    pub total_matches: usize,
    pub matches: Vec<TextSearchMatch>,
    pub truncated: bool,
    pub error: Option<String>,
}

impl TextSearchResponse {
    pub fn err(msg: impl Into<String>) -> Self {
        Self {
            ok: false,
            total_lines: 0,
            total_matches: 0,
            matches: Vec::new(),
            truncated: false,
            error: Some(msg.into()),
        }
    }
}

fn open_mmap(path: &str) -> Result<Option<Mmap>, String> {
    let file = File::open(path).map_err(|e| format!("Unable to open file: {e}"))?;
    let meta = file
        .metadata()
        .map_err(|e| format!("Unable to read file metadata: {e}"))?;
    if meta.len() == 0 {
        return Ok(None);
    }
    // SAFETY: We open the staged private file read-only for the duration of this call.
    let mmap = unsafe {
        MmapOptions::new()
            .map(&file)
            .map_err(|e| format!("Unable to memory-map file: {e}"))?
    };
    Ok(Some(mmap))
}

fn clamp_utf8_floor(bytes: &[u8], mut index: usize) -> usize {
    index = index.min(bytes.len());
    while index > 0 && (bytes[index] & 0b1100_0000) == 0b1000_0000 {
        index -= 1;
    }
    index
}

fn strip_trailing_cr(slice: &[u8]) -> &[u8] {
    if slice.ends_with(b"\r") {
        &slice[..slice.len() - 1]
    } else {
        slice
    }
}

fn build_snippet(line_bytes: &[u8], match_rel_offset: usize, match_len: usize) -> String {
    let line = String::from_utf8_lossy(strip_trailing_cr(line_bytes));
    let char_count = line.chars().count();
    if char_count <= MAX_SNIPPET_CHARS {
        return line.into_owned();
    }
    // Map byte offset safely to character offset.
    let safe_byte = clamp_utf8_floor(line.as_bytes(), match_rel_offset);
    let match_char = line[..safe_byte].chars().count();
    let match_chars = line[safe_byte..clamp_utf8_floor(line.as_bytes(), safe_byte + match_len)]
        .chars()
        .count()
        .max(1);
    let half_window = (MAX_SNIPPET_CHARS.saturating_sub(match_chars)) / 2;
    let start_char = match_char.saturating_sub(half_window);
    let end_char = (start_char + MAX_SNIPPET_CHARS).min(char_count);

    let mut out = String::new();
    if start_char > 0 {
        out.push('…');
    }
    let slice: String = line
        .chars()
        .skip(start_char)
        .take(end_char - start_char)
        .collect();
    out.push_str(&slice);
    if end_char < char_count {
        out.push('…');
    }
    out
}

pub fn inspect_and_slice_text(
    path: &str,
    start_line: usize,
    max_lines: usize,
    max_bytes: usize,
) -> TextWindowResponse {
    let mmap = match open_mmap(path) {
        Ok(Some(m)) => m,
        Ok(None) => {
            return TextWindowResponse {
                ok: true,
                text: String::new(),
                total_lines: 0,
                returned_lines: 0,
                start_line: 0,
                truncated: false,
                error: None,
            }
        }
        Err(msg) => return TextWindowResponse::err(msg),
    };

    let bytes = &mmap[..];
    let safe_max_lines = max_lines.max(1);
    let safe_max_bytes = max_bytes.max(64);
    let end_line_target = start_line.saturating_add(safe_max_lines);

    let mut total_lines = 0usize;
    let mut returned_lines = 0usize;
    let mut byte_truncated = false;
    let mut out = String::new();
    let mut line_start = 0usize;

    for nl in memchr_iter(b'\n', bytes) {
        let current_line = total_lines;
        total_lines += 1;

        if current_line >= start_line && current_line < end_line_target && !byte_truncated {
            let line_slice = strip_trailing_cr(&bytes[line_start..nl]);
            let needed_sep = if returned_lines > 0 { 1 } else { 0 };
            let remaining = safe_max_bytes.saturating_sub(out.len());
            if remaining == 0 || (needed_sep > 0 && remaining <= 1) {
                byte_truncated = true;
            } else {
                if needed_sep > 0 {
                    out.push('\n');
                }
                let avail = safe_max_bytes.saturating_sub(out.len());
                if line_slice.len() > avail {
                    let cut = clamp_utf8_floor(line_slice, avail);
                    out.push_str(&String::from_utf8_lossy(&line_slice[..cut]));
                    byte_truncated = true;
                    returned_lines += 1;
                } else {
                    out.push_str(&String::from_utf8_lossy(line_slice));
                    returned_lines += 1;
                }
            }
        }
        line_start = nl + 1;
    }

    // Handle trailing non-empty final line without trailing '\n'.
    if line_start < bytes.len() {
        let current_line = total_lines;
        total_lines += 1;
        if current_line >= start_line && current_line < end_line_target && !byte_truncated {
            let line_slice = strip_trailing_cr(&bytes[line_start..]);
            let needed_sep = if returned_lines > 0 { 1 } else { 0 };
            let remaining = safe_max_bytes.saturating_sub(out.len());
            if remaining == 0 || (needed_sep > 0 && remaining <= 1) {
                byte_truncated = true;
            } else {
                if needed_sep > 0 {
                    out.push('\n');
                }
                let avail = safe_max_bytes.saturating_sub(out.len());
                if line_slice.len() > avail {
                    let cut = clamp_utf8_floor(line_slice, avail);
                    out.push_str(&String::from_utf8_lossy(&line_slice[..cut]));
                    byte_truncated = true;
                    returned_lines += 1;
                } else {
                    out.push_str(&String::from_utf8_lossy(line_slice));
                    returned_lines += 1;
                }
            }
        }
    }

    let truncated = byte_truncated || start_line.saturating_add(returned_lines) < total_lines;
    TextWindowResponse {
        ok: true,
        text: out,
        total_lines,
        returned_lines,
        start_line: start_line.min(total_lines),
        truncated,
        error: None,
    }
}

fn find_ascii_ci(haystack: &[u8], needle_lower: &[u8]) -> Option<usize> {
    if needle_lower.is_empty() || needle_lower.len() > haystack.len() {
        return None;
    }
    let first = needle_lower[0];
    let last_start = haystack.len() - needle_lower.len();
    for i in 0..=last_start {
        if haystack[i].to_ascii_lowercase() == first {
            let mut matched = true;
            for j in 1..needle_lower.len() {
                if haystack[i + j].to_ascii_lowercase() != needle_lower[j] {
                    matched = false;
                    break;
                }
            }
            if matched {
                return Some(i);
            }
        }
    }
    None
}

pub fn search_text_file(
    path: &str,
    query: &str,
    case_sensitive: bool,
    max_matches: usize,
) -> TextSearchResponse {
    if query.is_empty() {
        return TextSearchResponse {
            ok: true,
            total_lines: 0,
            total_matches: 0,
            matches: Vec::new(),
            truncated: false,
            error: None,
        };
    }

    let mmap = match open_mmap(path) {
        Ok(Some(m)) => m,
        Ok(None) => {
            return TextSearchResponse {
                ok: true,
                total_lines: 0,
                total_matches: 0,
                matches: Vec::new(),
                truncated: false,
                error: None,
            }
        }
        Err(msg) => return TextSearchResponse::err(msg),
    };

    let bytes = &mmap[..];
    let cap = max_matches.clamp(1, 2_000);
    let mut matches = Vec::new();
    let mut total_matches = 0usize;
    let mut truncated = false;

    if case_sensitive {
        let needle = query.as_bytes();
        let finder = memmem::Finder::new(needle);
        let mut cursor = 0usize;
        let mut line_number = 1usize;

        for pos in finder.find_iter(bytes) {
            line_number += memchr_iter(b'\n', &bytes[cursor..pos]).count();
            cursor = pos;
            total_matches += 1;

            if matches.len() < cap {
                let line_start = memchr::memrchr(b'\n', &bytes[..pos])
                    .map(|idx| idx + 1)
                    .unwrap_or(0);
                let line_end = memchr::memchr(b'\n', &bytes[pos..])
                    .map(|rel| pos + rel)
                    .unwrap_or(bytes.len());
                let snippet = build_snippet(&bytes[line_start..line_end], pos - line_start, needle.len());
                matches.push(TextSearchMatch {
                    line_number,
                    snippet,
                    byte_offset: pos,
                });
            } else {
                truncated = true;
            }
        }

        let total_lines = count_total_lines(bytes);
        return TextSearchResponse {
            ok: true,
            total_lines,
            total_matches,
            matches,
            truncated,
            error: None,
        };
    }

    let is_ascii = query.is_ascii();
    let query_lower_bytes = query.to_ascii_lowercase().into_bytes();
    let query_lower_str = query.to_lowercase();

    let mut line_start = 0usize;
    let mut line_index = 0usize;
    let mut scan_line = |ls: usize, le: usize, idx: usize| {
        let line_slice = strip_trailing_cr(&bytes[ls..le]);
        let found_offset = if is_ascii {
            find_ascii_ci(line_slice, &query_lower_bytes)
        } else {
            let line_lower = String::from_utf8_lossy(line_slice).to_lowercase();
            line_lower.find(&query_lower_str)
        };
        if let Some(rel) = found_offset {
            total_matches += 1;
            if matches.len() < cap {
                matches.push(TextSearchMatch {
                    line_number: idx + 1,
                    snippet: build_snippet(line_slice, rel, query.len()),
                    byte_offset: ls + rel,
                });
            } else {
                truncated = true;
            }
        }
    };

    for nl in memchr_iter(b'\n', bytes) {
        scan_line(line_start, nl, line_index);
        line_start = nl + 1;
        line_index += 1;
    }
    if line_start < bytes.len() {
        scan_line(line_start, bytes.len(), line_index);
        line_index += 1;
    }

    TextSearchResponse {
        ok: true,
        total_lines: line_index,
        total_matches,
        matches,
        truncated,
        error: None,
    }
}

fn count_total_lines(bytes: &[u8]) -> usize {
    if bytes.is_empty() {
        return 0;
    }
    let nl_count = memchr_iter(b'\n', bytes).count();
    if bytes.ends_with(b"\n") {
        nl_count
    } else {
        nl_count + 1
    }
}
