use calamine::{open_workbook_auto, Data, Reader};
use serde::Serialize;

const MAX_SHEETS: usize = 24;

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SheetDto {
    pub name: String,
    pub total_rows: usize,
    pub total_cols: usize,
    pub rows: Vec<Vec<String>>,
    pub truncated: bool,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SpreadsheetResponse {
    pub ok: bool,
    pub sheets: Vec<SheetDto>,
    pub sheets_truncated: bool,
    pub error: Option<String>,
}

impl SpreadsheetResponse {
    pub fn err(msg: impl Into<String>) -> Self {
        Self {
            ok: false,
            sheets: Vec::new(),
            sheets_truncated: false,
            error: Some(msg.into()),
        }
    }
}

fn format_cell(cell: &Data) -> String {
    match cell {
        Data::Empty => String::new(),
        Data::String(s) => s.clone(),
        Data::Int(i) => i.to_string(),
        Data::Float(f) => {
            if f.is_finite() && f.fract() == 0.0 && f.abs() < 1e15 {
                (*f as i64).to_string()
            } else {
                format!("{f}")
            }
        }
        Data::Bool(b) => {
            if *b {
                "TRUE".to_string()
            } else {
                "FALSE".to_string()
            }
        }
        Data::DateTime(dt) => match dt.as_datetime() {
            Some(ndt) => {
                if ndt.time() == Default::default() {
                    ndt.date().to_string()
                } else {
                    ndt.format("%Y-%m-%d %H:%M:%S").to_string()
                }
            }
            None => dt.to_string(),
        },
        Data::DateTimeIso(s) => s.clone(),
        Data::DurationIso(s) => s.clone(),
        Data::Error(e) => format!("#{e:?}"),
    }
}

fn classify_calamine_error(msg: &str) -> String {
    let lower = msg.to_lowercase();
    if lower.contains("password") || lower.contains("encrypt") {
        "This spreadsheet is password-protected and cannot be previewed.".to_string()
    } else {
        format!("Invalid or corrupted spreadsheet: {msg}")
    }
}

pub fn parse_spreadsheet_window(
    path: &str,
    max_rows: usize,
    max_cols: usize,
) -> SpreadsheetResponse {
    let row_cap = max_rows.clamp(1, 5_000);
    let col_cap = max_cols.clamp(1, 128);

    let mut workbook = match open_workbook_auto(path) {
        Ok(wb) => wb,
        Err(e) => return SpreadsheetResponse::err(classify_calamine_error(&e.to_string())),
    };

    let all_names = workbook.sheet_names().to_vec();
    let sheets_truncated = all_names.len() > MAX_SHEETS;
    let mut sheets = Vec::with_capacity(all_names.len().min(MAX_SHEETS));

    for name in all_names.into_iter().take(MAX_SHEETS) {
        let range = match workbook.worksheet_range(&name) {
            Ok(r) => r,
            Err(_) => {
                sheets.push(SheetDto {
                    name,
                    total_rows: 0,
                    total_cols: 0,
                    rows: Vec::new(),
                    truncated: false,
                });
                continue;
            }
        };

        let (total_rows, total_cols) = range.get_size();
        let take_rows = total_rows.min(row_cap);
        let take_cols = total_cols.min(col_cap);
        let truncated = total_rows > row_cap || total_cols > col_cap;

        let mut rows = Vec::with_capacity(take_rows);
        for row in range.rows().take(take_rows) {
            let mut row_out = Vec::with_capacity(row.len().min(take_cols));
            for cell in row.iter().take(take_cols) {
                row_out.push(format_cell(cell));
            }
            // Trim trailing empty cells per row to keep JSON payload compact.
            while row_out.last().is_some_and(|s| s.is_empty()) {
                row_out.pop();
            }
            rows.push(row_out);
        }

        // Trim trailing completely-empty rows inside the preview window.
        while rows.last().is_some_and(|r| r.is_empty()) {
            rows.pop();
        }

        sheets.push(SheetDto {
            name,
            total_rows,
            total_cols,
            rows,
            truncated,
        });
    }

    if sheets.is_empty() {
        return SpreadsheetResponse::err("This spreadsheet has no readable sheets.");
    }

    SpreadsheetResponse {
        ok: true,
        sheets,
        sheets_truncated,
        error: None,
    }
}
