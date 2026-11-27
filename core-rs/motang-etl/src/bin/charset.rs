//! 字体子集字符集提取。
//!
//! 用法：
//!   cargo run -p motang-etl --bin charset -- \
//!     --input data/Poetry \
//!     --source app/src/main/kotlin --source app/src/main/res \
//!     --output core-rs/out/font-chars.txt
//!
//! 输出「语料 + UI 源码 + 基础 ASCII/标点」的全部唯一字符，
//! 供 pyftsubset 生成字体子集。只读文本文件，不依赖 CSV 解析或 Python。

use std::collections::BTreeSet;
use std::fs;
use std::path::{Path, PathBuf};

fn main() {
    if let Err(err) = run() {
        eprintln!("charset 失败：{err}");
        std::process::exit(1);
    }
}

fn run() -> Result<(), String> {
    let args: Vec<String> = std::env::args().collect();
    let input = arg_value(&args, "--input").ok_or_else(usage)?;
    let output = arg_value(&args, "--output").ok_or_else(usage)?;
    let sources: Vec<PathBuf> = arg_values(&args, "--source").into_iter().map(PathBuf::from).collect();

    let mut chars = BTreeSet::new();
    add_base_chars(&mut chars);

    let mut files = 0usize;
    collect_dir(Path::new(&input), &["csv"], &mut chars, &mut files)?;
    for source in &sources {
        collect_dir(source, &["kt", "java", "xml", "json", "toml", "md", "txt"], &mut chars, &mut files)?;
    }

    let path = Path::new(&output);
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent).map_err(|e| format!("创建 {} 失败：{e}", parent.display()))?;
    }
    let text: String = chars.iter().collect();
    // 每个字符一行，pyftsubset --text-file 也可直接吃单行文本。
    fs::write(path, text.as_bytes()).map_err(|e| format!("写入 {} 失败：{e}", path.display()))?;

    println!("扫描 {files} 个文件，唯一字符 {}，输出 {}", chars.len(), path.display());
    Ok(())
}

fn add_base_chars(set: &mut BTreeSet<char>) {
    // 可打印 ASCII。
    for code in 0x20u32..=0x7E {
        if let Some(c) = char::from_u32(code) {
            set.insert(c);
        }
    }
    // 中文标点、全角字符与常见符号。
    let extra = concat!(
        "　、。〃〈〉《》「」『』【】〔〕〖〗〝〞〟〜﹏﹑﹔·",
        "…—–‘’“”•·○●★☆◆◇□■△▲※→←↑↓",
        "０１２３４５６７８９ＡＢＣＤＥＦＧＨＩＪＫＬＭＮＯＰＱＲＳＴＵＶＷＸＹＺ",
        "ａｂｃｄｅｆｇｈｉｊｋｌｍｎｏｐｑｒｓｔｕｖｗｘｙｚ",
        "！＂＃＄％＆＇（）＊＋，－．／：；＜＝＞？＠［＼］＾＿｀｛｜｝～￥",
    );
    set.extend(extra.chars());
}

fn collect_dir(
    dir: &Path,
    extensions: &[&str],
    chars: &mut BTreeSet<char>,
    files: &mut usize,
) -> Result<(), String> {
    if !dir.is_dir() {
        return Err(format!("目录不存在：{}", dir.display()));
    }
    let entries = fs::read_dir(dir).map_err(|e| format!("读取 {} 失败：{e}", dir.display()))?;
    for entry in entries {
        let entry = entry.map_err(|e| format!("遍历 {} 失败：{e}", dir.display()))?;
        let path = entry.path();
        if path.is_dir() {
            collect_dir(&path, extensions, chars, files)?;
            continue;
        }
        let ext = path.extension().and_then(|e| e.to_str()).unwrap_or_default();
        if !extensions.iter().any(|candidate| candidate.eq_ignore_ascii_case(ext)) {
            continue;
        }
        let raw = fs::read(&path).map_err(|e| format!("读取 {} 失败：{e}", path.display()))?;
        let text = String::from_utf8_lossy(&raw);
        for c in text.chars() {
            // BOM 与控制字符不参与字形选择。
            if c != '\u{FEFF}' && !c.is_control() {
                chars.insert(c);
            }
        }
        *files += 1;
    }
    Ok(())
}

fn arg_value(args: &[String], name: &str) -> Option<String> {
    args.iter()
        .position(|a| a == name)
        .and_then(|index| args.get(index + 1))
        .cloned()
}

fn arg_values(args: &[String], name: &str) -> Vec<String> {
    let mut values = Vec::new();
    for (index, arg) in args.iter().enumerate() {
        if arg == name {
            if let Some(value) = args.get(index + 1) {
                values.push(value.clone());
            }
        }
    }
    values
}

fn usage() -> String {
    "charset --input <dir> --output <file> [--source <dir> ...]".to_string()
}
