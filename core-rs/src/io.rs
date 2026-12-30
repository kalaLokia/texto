use encoding_rs::{Encoding, UTF_16BE, UTF_16LE, UTF_8, WINDOWS_1252};
use memmap2::Mmap;
use ropey::Rope;
use std::fs::File;
use std::io::{self, BufWriter, Write};
use std::path::Path;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LineEnding {
    LF,
    CRLF,
    CR,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq)]
pub(crate) struct FileStyle {
    pub bom: bool,
    pub mixed: bool,
}

impl LineEnding {
    pub fn as_str(&self) -> &'static str {
        match self {
            LineEnding::LF => "\n",
            LineEnding::CRLF => "\r\n",
            LineEnding::CR => "\r",
        }
    }

    pub fn name(&self) -> &'static str {
        match self {
            LineEnding::LF => "LF",
            LineEnding::CRLF => "CRLF",
            LineEnding::CR => "CR",
        }
    }

    pub fn from_name(name: &str) -> Option<Self> {
        match name.trim_matches([' ', '\t']).to_uppercase().as_str() {
            "LF" | "\n" => Some(LineEnding::LF),
            "CRLF" | "\r\n" => Some(LineEnding::CRLF),
            "CR" | "\r" => Some(LineEnding::CR),
            _ => None,
        }
    }

    pub fn detect(text: &str) -> Self {
        Endings::from_text(text).preferred
    }
}

/// Raw CR and LF counts include both halves of CRLF. An edit can also
/// join or split a pair at either edge of the affected range.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) struct Endings {
    cr: usize,
    lf: usize,
    pairs: usize,
    pub preferred: LineEnding,
}

impl Default for Endings {
    fn default() -> Self {
        Self {
            cr: 0,
            lf: 0,
            pairs: 0,
            preferred: LineEnding::LF,
        }
    }
}

impl Endings {
    fn add(&mut self, text: &str) {
        let bytes = text.as_bytes();
        self.lf += memchr::memchr_iter(b'\n', bytes).count();
        for index in memchr::memchr_iter(b'\r', bytes) {
            self.cr += 1;
            self.pairs += (bytes.get(index + 1) == Some(&b'\n')) as usize;
        }
    }

    pub fn from_text(text: &str) -> Self {
        let mut counts = Self::default();
        counts.add(text);
        counts.update_preference();
        counts
    }

    pub fn from_rope(rope: &Rope, preferred: LineEnding) -> Self {
        let mut counts = Self {
            preferred,
            ..Self::default()
        };
        // Ropey never splits CRLF across chunks.
        for chunk in rope.chunks() {
            counts.add(chunk);
        }
        counts.update_preference();
        counts
    }

    pub fn counts(self) -> [usize; 3] {
        [self.lf - self.pairs, self.pairs, self.cr - self.pairs]
    }

    pub fn mixed(self) -> bool {
        [self.lf > self.pairs, self.cr > self.pairs, self.pairs > 0]
            .into_iter()
            .filter(|x| *x)
            .count()
            > 1
    }

    pub(crate) fn update_preference(&mut self) {
        let cr = self.cr - self.pairs;
        let lf = self.lf - self.pairs;
        if self.cr + self.lf == 0 {
            return;
        }
        self.preferred = if self.pairs >= lf && self.pairs >= cr {
            LineEnding::CRLF
        } else if cr > lf {
            LineEnding::CR
        } else {
            LineEnding::LF
        };
    }

    pub fn edit(&mut self, rope: &Rope, start: usize, end: usize, text: &str) {
        let left = start > 0 && rope.char(start - 1) == '\r';
        let right = end < rope.len_chars() && rope.char(end) == '\n';
        let mut delta = Self::default();
        delta.add(text);
        delta.pairs +=
            (left && text.starts_with('\n')) as usize + (right && text.ends_with('\r')) as usize;
        let joined = (left && right) as usize;
        if start == end {
            self.cr += delta.cr;
            self.lf += delta.lf;
            self.pairs = self.pairs + delta.pairs - joined;
        } else {
            self.cr -= delta.cr;
            self.lf -= delta.lf;
            self.pairs = self.pairs + joined - delta.pairs;
        }
        self.update_preference();
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DetectedEncoding {
    Utf8,
    Utf16Le,
    Utf16Be,
    Windows1252,
}

impl DetectedEncoding {
    pub fn name(&self) -> &'static str {
        match self {
            DetectedEncoding::Utf8 => "UTF-8",
            DetectedEncoding::Utf16Le => "UTF-16LE",
            DetectedEncoding::Utf16Be => "UTF-16BE",
            DetectedEncoding::Windows1252 => "Windows-1252",
        }
    }

    pub fn from_name(name: &str) -> Option<Self> {
        match name.trim().to_uppercase().as_str() {
            "UTF-8" | "UTF8" => Some(DetectedEncoding::Utf8),
            "UTF-16LE" | "UTF-16 LE" | "UTF-16" => Some(DetectedEncoding::Utf16Le),
            "UTF-16BE" | "UTF-16 BE" => Some(DetectedEncoding::Utf16Be),
            "WINDOWS-1252" | "LATIN-1" | "ISO-8859-1" => Some(DetectedEncoding::Windows1252),
            _ => None,
        }
    }

    pub fn encoding_rs(&self) -> &'static Encoding {
        match self {
            DetectedEncoding::Utf8 => UTF_8,
            DetectedEncoding::Utf16Le => UTF_16LE,
            DetectedEncoding::Utf16Be => UTF_16BE,
            DetectedEncoding::Windows1252 => WINDOWS_1252,
        }
    }
}

pub struct FileIO;

impl FileIO {
    /// Detects text encoding from raw bytes (checking BOM first, then UTF-8 validity, then fallback).
    pub fn detect_encoding(bytes: &[u8]) -> (DetectedEncoding, usize) {
        if bytes.starts_with(&[0xEF, 0xBB, 0xBF]) {
            return (DetectedEncoding::Utf8, 3);
        }
        if bytes.starts_with(&[0xFF, 0xFE]) {
            return (DetectedEncoding::Utf16Le, 2);
        }
        if bytes.starts_with(&[0xFE, 0xFF]) {
            return (DetectedEncoding::Utf16Be, 2);
        }

        // A sample can split a code point or miss a late Windows-1252 byte.
        if std::str::from_utf8(bytes).is_ok() {
            (DetectedEncoding::Utf8, 0)
        } else {
            (DetectedEncoding::Windows1252, 0)
        }
    }

    /// Decode raw bytes into a Rust String using the specified or detected encoding.
    pub fn decode_bytes(bytes: &[u8]) -> (String, DetectedEncoding, LineEnding) {
        Self::decode_bytes_with_encoding(bytes, None)
    }

    /// Decode raw bytes into a Rust String using an optionally forced encoding.
    pub fn decode_bytes_with_encoding(
        bytes: &[u8],
        forced_encoding: Option<DetectedEncoding>,
    ) -> (String, DetectedEncoding, LineEnding) {
        let (encoding, bom_offset) = Self::format(bytes, forced_encoding);
        let content_bytes = &bytes[bom_offset..];

        let (cow, _) = encoding
            .encoding_rs()
            .decode_without_bom_handling(content_bytes);
        let text = cow.into_owned();
        let line_ending = LineEnding::detect(&text);

        (text, encoding, line_ending)
    }

    /// Load a file from a filesystem path, using memory-mapping for files >= 2 MB.
    pub fn load_file<P: AsRef<Path>>(path: P) -> io::Result<(Rope, DetectedEncoding, LineEnding)> {
        Self::load_file_with_encoding(path, None)
    }

    fn format(
        bytes: &[u8],
        forced_encoding: Option<DetectedEncoding>,
    ) -> (DetectedEncoding, usize) {
        match forced_encoding {
            Some(enc) => {
                let bom = if enc == DetectedEncoding::Utf8 && bytes.starts_with(&[0xEF, 0xBB, 0xBF])
                {
                    3
                } else if (enc == DetectedEncoding::Utf16Le && bytes.starts_with(&[0xFF, 0xFE]))
                    || (enc == DetectedEncoding::Utf16Be && bytes.starts_with(&[0xFE, 0xFF]))
                {
                    2
                } else {
                    0
                };
                (enc, bom)
            }
            None => Self::detect_encoding(bytes),
        }
    }

    pub fn load_file_with_encoding<P: AsRef<Path>>(
        path: P,
        forced_encoding: Option<&str>,
    ) -> io::Result<(Rope, DetectedEncoding, LineEnding)> {
        let (rope, encoding, ending, _) = Self::load_document(path, forced_encoding)?;
        Ok((rope, encoding, ending.preferred))
    }

    pub(crate) fn load_document<P: AsRef<Path>>(
        path: P,
        forced_encoding: Option<&str>,
    ) -> io::Result<(Rope, DetectedEncoding, Endings, FileStyle)> {
        let forced = forced_encoding
            .map(|name| {
                DetectedEncoding::from_name(name).ok_or_else(|| {
                    io::Error::new(io::ErrorKind::InvalidInput, "Unsupported encoding")
                })
            })
            .transpose()?;
        let file = File::open(path)?;
        let len = file.metadata()?.len();
        let mmap;
        let mut buf;
        let bytes: &[u8] = if len >= 2 * 1024 * 1024 {
            mmap = unsafe { Mmap::map(&file)? };
            &mmap
        } else {
            use std::io::Read;
            buf = Vec::with_capacity(len as usize);
            io::BufReader::new(file).read_to_end(&mut buf)?;
            &buf
        };
        // Reuse the validated slice directly. In the common UTF-8 case the
        // mapped bytes need neither a second validation nor an owned String.
        if forced.is_none() || forced == Some(DetectedEncoding::Utf8) {
            let payload = bytes.strip_prefix(b"\xef\xbb\xbf").unwrap_or(bytes);
            if let Ok(text) = std::str::from_utf8(payload) {
                let ending = Endings::from_text(text);
                let style = FileStyle {
                    bom: payload.len() != bytes.len(),
                    mixed: ending.mixed(),
                };
                return Ok((Rope::from_str(text), DetectedEncoding::Utf8, ending, style));
            }
        }
        let (encoding, offset) = Self::format(bytes, forced);
        let (text, errors) = encoding
            .encoding_rs()
            .decode_without_bom_handling(&bytes[offset..]);
        if errors {
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "Invalid text for selected encoding",
            ));
        }
        let ending = Endings::from_text(&text);
        Ok((
            Rope::from_str(&text),
            encoding,
            ending,
            FileStyle {
                bom: offset != 0,
                mixed: ending.mixed(),
            },
        ))
    }

    pub fn save_file<P: AsRef<Path>>(
        path: P,
        rope: &Rope,
        encoding: DetectedEncoding,
        ending: LineEnding,
    ) -> io::Result<()> {
        Self::write_encoded(path.as_ref(), rope, encoding, ending, FileStyle::default())
    }

    pub(crate) fn write_encoded(
        path: &Path,
        rope: &Rope,
        encoding: DetectedEncoding,
        ending: LineEnding,
        style: FileStyle,
    ) -> io::Result<()> {
        let mut writer = BufWriter::with_capacity(65536, File::create(path)?);
        if style.bom {
            writer.write_all(match encoding {
                DetectedEncoding::Utf8 => b"\xef\xbb\xbf",
                DetectedEncoding::Utf16Le => b"\xff\xfe",
                DetectedEncoding::Utf16Be => b"\xfe\xff",
                DetectedEncoding::Windows1252 => b"",
            })?;
        }
        // Ropey never splits a CRLF pair across chunks. Process bounded chunks
        // even for single-line files, without allocating a String per line.
        for chunk in rope.chunks() {
            let converted;
            let text = if !style.mixed && ending != LineEnding::LF && chunk.contains('\n') {
                converted = chunk.replace("\r\n", "\n").replace('\n', ending.as_str());
                &converted
            } else {
                chunk
            };
            match encoding {
                DetectedEncoding::Utf8 => writer.write_all(text.as_bytes())?,
                DetectedEncoding::Windows1252 => {
                    let (encoded, _, errors) = WINDOWS_1252.encode(text);
                    if errors {
                        return Err(io::Error::new(
                            io::ErrorKind::InvalidData,
                            "Text cannot be saved as Windows-1252",
                        ));
                    }
                    writer.write_all(&encoded)?;
                }
                DetectedEncoding::Utf16Le | DetectedEncoding::Utf16Be => {
                    for unit in text.encode_utf16() {
                        let bytes = if encoding == DetectedEncoding::Utf16Le {
                            unit.to_le_bytes()
                        } else {
                            unit.to_be_bytes()
                        };
                        writer.write_all(&bytes)?;
                    }
                }
            }
        }
        writer.flush()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    #[test]
    fn mixed_round_trips_and_unsupported_decoders_fail() {
        let path = std::env::temp_dir().join(format!("texto-mixed-{}", std::process::id()));
        for encoding in [
            DetectedEncoding::Utf8,
            DetectedEncoding::Utf16Le,
            DetectedEncoding::Utf16Be,
        ] {
            let text = "a\rb\nc\r\n😀".repeat(500);
            let style = FileStyle {
                bom: true,
                mixed: true,
            };
            FileIO::write_encoded(
                &path,
                &Rope::from_str(&text),
                encoding,
                LineEnding::CRLF,
                style,
            )
            .unwrap();
            let bytes = std::fs::read(&path).unwrap();
            let (rope, enc, ends, loaded) = FileIO::load_document(&path, None).unwrap();
            assert_eq!(rope, text);
            assert_eq!(encoding, enc);
            assert_eq!(style, loaded);
            FileIO::write_encoded(&path, &rope, enc, ends.preferred, loaded).unwrap();
            assert_eq!(std::fs::read(&path).unwrap(), bytes);
        }
        assert!(FileIO::load_document(&path, Some("unsupported")).is_err());
        std::fs::remove_file(path).unwrap();
    }

    #[test]
    fn test_line_ending_detection() {
        assert_eq!(LineEnding::detect("a\nb\nc\n"), LineEnding::LF);
        assert_eq!(LineEnding::detect("a\r\nb\r\nc\r\n"), LineEnding::CRLF);
        assert_eq!(LineEnding::detect("a\rb\rc\r"), LineEnding::CR);
    }

    #[test]
    fn test_encoding_detection_utf8_bom() {
        let data = [0xEF, 0xBB, 0xBF, b'H', b'e', b'l', b'l', b'o'];
        let (text, enc, _) = FileIO::decode_bytes(&data);
        assert_eq!(enc, DetectedEncoding::Utf8);
        assert_eq!(text, "Hello");
    }

    #[test]
    fn test_encoding_detection_utf16le() {
        // "AB" in UTF-16LE with BOM: FF FE 41 00 42 00
        let data = [0xFF, 0xFE, 0x41, 0x00, 0x42, 0x00];
        let (text, enc, _) = FileIO::decode_bytes(&data);
        assert_eq!(enc, DetectedEncoding::Utf16Le);
        assert_eq!(text, "AB");
    }

    #[test]
    fn test_save_and_load_roundtrip() {
        let temp_dir = std::env::temp_dir();
        let test_file = temp_dir.join("texto_test_roundtrip.txt");

        let initial_text = "Line 1\nLine 2 with special chars: café, emoji 🚀\n";
        let rope = Rope::from_str(initial_text);

        FileIO::save_file(&test_file, &rope, DetectedEncoding::Utf8, LineEnding::LF).unwrap();

        let (loaded_rope, enc, le) = FileIO::load_file(&test_file).unwrap();
        assert_eq!(enc, DetectedEncoding::Utf8);
        assert_eq!(le, LineEnding::LF);
        assert_eq!(loaded_rope.to_string(), initial_text);

        let _ = std::fs::remove_file(test_file);
    }

    #[test]
    fn test_100mb_file_load_performance() {
        let temp_dir = std::env::temp_dir();
        let test_file = temp_dir.join("texto_test_100mb.txt");

        // Generate ~100MB file (1,000,000 lines of 100 bytes each)
        let line = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ-------[Texto Fast Editor Core]-------\n";
        assert_eq!(line.len(), 101);
        let repeat_count = 1_000_000; // ~101 MB

        {
            let file = File::create(&test_file).unwrap();
            let mut writer = BufWriter::with_capacity(1024 * 1024, file);
            for _ in 0..repeat_count {
                writer.write_all(line.as_bytes()).unwrap();
            }
            writer.flush().unwrap();
        }

        let start_time = std::time::Instant::now();
        let (rope, enc, le) = FileIO::load_file(&test_file).unwrap();
        let duration = start_time.elapsed();

        let _ = std::fs::remove_file(test_file);
        assert_eq!(enc, DetectedEncoding::Utf8);
        assert_eq!(le, LineEnding::LF);
        assert_eq!(rope.len_lines(), repeat_count + 1);
        check_load_time(duration);
    }

    fn check_load_time(duration: std::time::Duration) {
        if cfg!(debug_assertions) && std::env::var("GITHUB_ACTIONS").as_deref() == Ok("true") {
            println!("Loaded 100MB file in {duration:?} (GitHub Actions debug, advisory)");
            if duration > std::time::Duration::from_secs(2) {
                println!("::warning::100 MB debug load took {duration:?}, above the 2 s target");
            }
            return;
        }

        let (profile, limit_ms) = if cfg!(debug_assertions) {
            ("local debug", 1500)
        } else {
            ("release", 1000)
        };
        println!("Loaded 100MB file in {duration:?} ({profile}, limit {limit_ms} ms)");
        assert!(
            duration < std::time::Duration::from_millis(limit_ms),
            "{profile} 100 MB load took {duration:?}, expected under {limit_ms} ms"
        );
    }
}
