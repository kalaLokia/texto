//! Syntax highlighting lexers for starter languages.
//!
//! Provides fast, per-line tokenization with inter-line state tracking,
//! designed for zero-lag viewport rendering in EditorView.

#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TokenType {
    PlainText = 0,
    Keyword = 1,
    Type = 2,
    String = 3,
    Comment = 4,
    Number = 5,
    Function = 6,
    Operator = 7,
    Punctuation = 8,
    Tag = 9,
    Attribute = 10,
    Preprocessor = 11,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
#[repr(u8)]
pub enum LexerState {
    #[default]
    Normal = 0,
    InBlockComment = 1,
    InMultiLineStringDouble = 2,
    InMultiLineStringSingle = 3,
    InXmlComment = 4,
    InMarkdownCodeBlock = 5,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TokenSpan {
    pub start_utf16: u32,
    pub end_utf16: u32,
    pub token_type: TokenType,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Language {
    #[default]
    PlainText,
    Json,
    Markdown,
    XmlHtml,
    YamlIni,
    Shell,
    Python,
    JavaScript,
    KotlinJava,
    C,
    Rust,
}

impl Language {
    pub fn from_file_name_or_ext(name_or_ext: &str) -> Self {
        let ext = if let Some(idx) = name_or_ext.rfind('.') {
            &name_or_ext[idx + 1..]
        } else {
            name_or_ext
        };
        Self::from_extension(ext)
    }

    pub fn from_extension(ext: &str) -> Self {
        let ext_lower = ext.trim_start_matches('.').to_lowercase();
        match ext_lower.as_str() {
            "rs" => Language::Rust,
            "kt" | "kts" | "java" => Language::KotlinJava,
            "py" | "pyw" => Language::Python,
            "js" | "mjs" | "cjs" | "ts" | "jsx" | "tsx" => Language::JavaScript,
            "c" | "cpp" | "cc" | "cxx" | "h" | "hpp" => Language::C,
            "json" => Language::Json,
            "md" | "markdown" | "mdown" => Language::Markdown,
            "xml" | "html" | "htm" | "svg" | "xhtml" => Language::XmlHtml,
            "yaml" | "yml" | "ini" | "toml" | "conf" | "properties" => Language::YamlIni,
            "sh" | "bash" | "zsh" => Language::Shell,
            _ => Language::PlainText,
        }
    }

    pub fn from_name(name: &str) -> Self {
        match name.to_lowercase().as_str() {
            "rust" => Language::Rust,
            "kotlin" | "java" | "kotlin/java" => Language::KotlinJava,
            "python" => Language::Python,
            "javascript" | "typescript" => Language::JavaScript,
            "c" | "c++" | "c/c++" => Language::C,
            "json" => Language::Json,
            "markdown" => Language::Markdown,
            "xml" | "html" | "xml/html" => Language::XmlHtml,
            "yaml" | "ini" | "yaml/ini" => Language::YamlIni,
            "shell" | "bash" => Language::Shell,
            _ => Language::PlainText,
        }
    }

    pub fn name(&self) -> &'static str {
        match self {
            Language::PlainText => "Plain Text",
            Language::Json => "JSON",
            Language::Markdown => "Markdown",
            Language::XmlHtml => "XML / HTML",
            Language::YamlIni => "YAML / INI",
            Language::Shell => "Shell",
            Language::Python => "Python",
            Language::JavaScript => "JavaScript",
            Language::KotlinJava => "Kotlin / Java",
            Language::C => "C / C++",
            Language::Rust => "Rust",
        }
    }
}

pub struct Tokenizer;

impl Tokenizer {
    /// Tokenize a single line with an initial lexer state.
    /// Returns the vector of token spans and the resulting end state.
    pub fn tokenize_line(
        line: &str,
        language: Language,
        initial_state: LexerState,
    ) -> (Vec<TokenSpan>, LexerState) {
        if line.is_empty() {
            return (Vec::new(), initial_state);
        }

        match language {
            Language::PlainText => (Vec::new(), LexerState::Normal),
            Language::Json => Self::tokenize_json(line, initial_state),
            Language::Markdown => Self::tokenize_markdown(line, initial_state),
            Language::XmlHtml => Self::tokenize_xml_html(line, initial_state),
            Language::YamlIni => Self::tokenize_yaml_ini(line, initial_state),
            Language::Shell => Self::tokenize_shell(line, initial_state),
            Language::Python => Self::tokenize_python(line, initial_state),
            Language::JavaScript => Self::tokenize_javascript(line, initial_state),
            Language::KotlinJava => Self::tokenize_kotlin_java(line, initial_state),
            Language::C => Self::tokenize_c(line, initial_state),
            Language::Rust => Self::tokenize_rust(line, initial_state),
        }
    }

    // --- JSON Lexer ---
    fn tokenize_json(line: &str, state: LexerState) -> (Vec<TokenSpan>, LexerState) {
        let chars: Vec<char> = line.chars().collect();
        let mut tokens = Vec::new();
        let mut i = 0;
        let n = chars.len();

        while i < n {
            let c = chars[i];
            if c.is_whitespace() {
                i += 1;
                continue;
            }

            if c == '"' {
                let start = i;
                i += 1;
                while i < n {
                    if chars[i] == '\\' && i + 1 < n {
                        i += 2;
                    } else if chars[i] == '"' {
                        i += 1;
                        break;
                    } else {
                        i += 1;
                    }
                }
                // Check if followed by ':' (key)
                let mut peek = i;
                while peek < n && chars[peek].is_whitespace() {
                    peek += 1;
                }
                let token_type = if peek < n && chars[peek] == ':' {
                    TokenType::Attribute
                } else {
                    TokenType::String
                };
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type,
                });
            } else if c.is_ascii_digit() || (c == '-' && i + 1 < n && chars[i + 1].is_ascii_digit())
            {
                let start = i;
                i += 1;
                while i < n
                    && (chars[i].is_ascii_digit()
                        || chars[i] == '.'
                        || chars[i] == 'e'
                        || chars[i] == 'E'
                        || chars[i] == '+'
                        || chars[i] == '-')
                {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::Number,
                });
            } else if c.is_ascii_alphabetic() {
                let start = i;
                while i < n && chars[i].is_ascii_alphabetic() {
                    i += 1;
                }
                let word: String = chars[start..i].iter().collect();
                if matches!(word.as_str(), "true" | "false" | "null") {
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, start),
                        end_utf16: char_to_utf16_col(&chars, i),
                        token_type: TokenType::Keyword,
                    });
                }
            } else if matches!(c, '{' | '}' | '[' | ']' | ':' | ',') {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, i + 1),
                    token_type: TokenType::Punctuation,
                });
                i += 1;
            } else {
                i += 1;
            }
        }

        (tokens, state)
    }

    // --- Markdown Lexer ---
    fn tokenize_markdown(line: &str, mut state: LexerState) -> (Vec<TokenSpan>, LexerState) {
        let chars: Vec<char> = line.chars().collect();
        let mut tokens = Vec::new();
        let n = chars.len();

        if line.trim_start().starts_with("```") {
            tokens.push(TokenSpan {
                start_utf16: 0,
                end_utf16: char_to_utf16_col(&chars, n),
                token_type: TokenType::Preprocessor,
            });
            state = if state == LexerState::InMarkdownCodeBlock {
                LexerState::Normal
            } else {
                LexerState::InMarkdownCodeBlock
            };
            return (tokens, state);
        }

        if state == LexerState::InMarkdownCodeBlock {
            tokens.push(TokenSpan {
                start_utf16: 0,
                end_utf16: char_to_utf16_col(&chars, n),
                token_type: TokenType::String,
            });
            return (tokens, state);
        }

        // Headers
        let trimmed = line.trim_start();
        if trimmed.starts_with('#') {
            tokens.push(TokenSpan {
                start_utf16: 0,
                end_utf16: char_to_utf16_col(&chars, n),
                token_type: TokenType::Keyword,
            });
            return (tokens, state);
        }

        // Blockquotes
        if trimmed.starts_with('>') {
            tokens.push(TokenSpan {
                start_utf16: 0,
                end_utf16: char_to_utf16_col(&chars, n),
                token_type: TokenType::Comment,
            });
            return (tokens, state);
        }

        // Inline formatting: `code`, **bold**, *italic*, [link](url)
        let mut i = 0;
        while i < n {
            if chars[i] == '`' {
                let start = i;
                i += 1;
                while i < n && chars[i] != '`' {
                    i += 1;
                }
                if i < n && chars[i] == '`' {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::String,
                });
            } else if (chars[i] == '*' || chars[i] == '_') && i + 1 < n {
                let start = i;
                let marker = chars[i];
                i += 1;
                while i < n && chars[i] != marker {
                    i += 1;
                }
                if i < n {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::Keyword,
                });
            } else if chars[i] == '[' {
                let start = i;
                while i < n && chars[i] != ']' {
                    i += 1;
                }
                if i < n && chars[i] == ']' {
                    i += 1;
                    if i < n && chars[i] == '(' {
                        while i < n && chars[i] != ')' {
                            i += 1;
                        }
                        if i < n {
                            i += 1;
                        }
                    }
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::Function,
                });
            } else {
                i += 1;
            }
        }

        (tokens, state)
    }

    // --- XML / HTML Lexer ---
    fn tokenize_xml_html(line: &str, mut state: LexerState) -> (Vec<TokenSpan>, LexerState) {
        let chars: Vec<char> = line.chars().collect();
        let mut tokens = Vec::new();
        let mut i = 0;
        let n = chars.len();

        if state == LexerState::InXmlComment {
            if let Some(pos) = line.find("-->") {
                let end_char = line[..pos + 3].chars().count();
                tokens.push(TokenSpan {
                    start_utf16: 0,
                    end_utf16: char_to_utf16_col(&chars, end_char),
                    token_type: TokenType::Comment,
                });
                state = LexerState::Normal;
                i = end_char;
            } else {
                tokens.push(TokenSpan {
                    start_utf16: 0,
                    end_utf16: char_to_utf16_col(&chars, n),
                    token_type: TokenType::Comment,
                });
                return (tokens, state);
            }
        }

        while i < n {
            if i + 3 < n && chars[i..i + 4] == ['<', '!', '-', '-'] {
                let start = i;
                if let Some(pos) = line[i..].find("-->") {
                    let end = i + line[i..i + pos + 3].chars().count();
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, start),
                        end_utf16: char_to_utf16_col(&chars, end),
                        token_type: TokenType::Comment,
                    });
                    i = end;
                } else {
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, start),
                        end_utf16: char_to_utf16_col(&chars, n),
                        token_type: TokenType::Comment,
                    });
                    state = LexerState::InXmlComment;
                    break;
                }
            } else if chars[i] == '<' {
                let start = i;
                i += 1;
                // Parse tag name
                if i < n && (chars[i] == '/' || chars[i] == '!') {
                    i += 1;
                }
                while i < n
                    && (chars[i].is_ascii_alphanumeric() || chars[i] == '-' || chars[i] == ':')
                {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::Tag,
                });

                // Tag attributes until '>'
                while i < n && chars[i] != '>' {
                    if chars[i].is_whitespace() {
                        i += 1;
                    } else if chars[i] == '"' || chars[i] == '\'' {
                        let quote = chars[i];
                        let q_start = i;
                        i += 1;
                        while i < n && chars[i] != quote {
                            i += 1;
                        }
                        if i < n {
                            i += 1;
                        }
                        tokens.push(TokenSpan {
                            start_utf16: char_to_utf16_col(&chars, q_start),
                            end_utf16: char_to_utf16_col(&chars, i),
                            token_type: TokenType::String,
                        });
                    } else if chars[i] == '=' {
                        tokens.push(TokenSpan {
                            start_utf16: char_to_utf16_col(&chars, i),
                            end_utf16: char_to_utf16_col(&chars, i + 1),
                            token_type: TokenType::Operator,
                        });
                        i += 1;
                    } else if chars[i].is_ascii_alphabetic() {
                        let a_start = i;
                        while i < n
                            && (chars[i].is_ascii_alphanumeric()
                                || chars[i] == '-'
                                || chars[i] == ':')
                        {
                            i += 1;
                        }
                        tokens.push(TokenSpan {
                            start_utf16: char_to_utf16_col(&chars, a_start),
                            end_utf16: char_to_utf16_col(&chars, i),
                            token_type: TokenType::Attribute,
                        });
                    } else {
                        i += 1;
                    }
                }

                if i < n && chars[i] == '>' {
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, i),
                        end_utf16: char_to_utf16_col(&chars, i + 1),
                        token_type: TokenType::Tag,
                    });
                    i += 1;
                }
            } else {
                i += 1;
            }
        }

        (tokens, state)
    }

    // --- YAML / INI Lexer ---
    fn tokenize_yaml_ini(line: &str, state: LexerState) -> (Vec<TokenSpan>, LexerState) {
        let chars: Vec<char> = line.chars().collect();
        let mut tokens = Vec::new();
        let mut i = 0;
        let n = chars.len();

        let trimmed = line.trim_start();
        // INI section: [Section]
        if trimmed.starts_with('[') && trimmed.ends_with(']') {
            tokens.push(TokenSpan {
                start_utf16: 0,
                end_utf16: char_to_utf16_col(&chars, n),
                token_type: TokenType::Keyword,
            });
            return (tokens, state);
        }

        while i < n {
            if chars[i] == '#' || chars[i] == ';' {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, n),
                    token_type: TokenType::Comment,
                });
                break;
            } else if chars[i] == '"' || chars[i] == '\'' {
                let quote = chars[i];
                let start = i;
                i += 1;
                while i < n && chars[i] != quote {
                    if chars[i] == '\\' && i + 1 < n {
                        i += 2;
                    } else {
                        i += 1;
                    }
                }
                if i < n {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::String,
                });
            } else if chars[i] == ':' || chars[i] == '=' {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, i + 1),
                    token_type: TokenType::Operator,
                });
                i += 1;
            } else if chars[i].is_ascii_alphanumeric() || chars[i] == '_' || chars[i] == '-' {
                let start = i;
                while i < n
                    && (chars[i].is_ascii_alphanumeric() || chars[i] == '_' || chars[i] == '-')
                {
                    i += 1;
                }
                let mut peek = i;
                while peek < n && chars[peek].is_whitespace() {
                    peek += 1;
                }
                let token_type = if peek < n && (chars[peek] == ':' || chars[peek] == '=') {
                    TokenType::Attribute
                } else {
                    let word: String = chars[start..i].iter().collect();
                    if matches!(word.as_str(), "true" | "false" | "yes" | "no" | "null") {
                        TokenType::Keyword
                    } else if word.chars().all(|c| c.is_ascii_digit()) {
                        TokenType::Number
                    } else {
                        TokenType::PlainText
                    }
                };

                if token_type != TokenType::PlainText {
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, start),
                        end_utf16: char_to_utf16_col(&chars, i),
                        token_type,
                    });
                }
            } else {
                i += 1;
            }
        }

        (tokens, state)
    }

    // --- Shell Lexer ---
    fn tokenize_shell(line: &str, state: LexerState) -> (Vec<TokenSpan>, LexerState) {
        const SHELL_KEYWORDS: &[&str] = &[
            "if", "then", "else", "elif", "fi", "case", "esac", "for", "while", "until", "do",
            "done", "in", "function", "select", "time", "echo", "exit", "export", "return",
            "source", "alias", "set", "unset", "read",
        ];

        let chars: Vec<char> = line.chars().collect();
        let mut tokens = Vec::new();
        let mut i = 0;
        let n = chars.len();

        while i < n {
            if chars[i] == '#' {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, n),
                    token_type: TokenType::Comment,
                });
                break;
            } else if chars[i] == '$' {
                let start = i;
                i += 1;
                if i < n && chars[i] == '{' {
                    while i < n && chars[i] != '}' {
                        i += 1;
                    }
                    if i < n {
                        i += 1;
                    }
                } else {
                    while i < n && (chars[i].is_ascii_alphanumeric() || chars[i] == '_') {
                        i += 1;
                    }
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::Type,
                });
            } else if chars[i] == '"' || chars[i] == '\'' {
                let quote = chars[i];
                let start = i;
                i += 1;
                while i < n && chars[i] != quote {
                    if chars[i] == '\\' && i + 1 < n {
                        i += 2;
                    } else {
                        i += 1;
                    }
                }
                if i < n {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::String,
                });
            } else if chars[i].is_ascii_alphabetic() || chars[i] == '_' {
                let start = i;
                while i < n
                    && (chars[i].is_ascii_alphanumeric() || chars[i] == '_' || chars[i] == '-')
                {
                    i += 1;
                }
                let word: String = chars[start..i].iter().collect();
                if SHELL_KEYWORDS.contains(&word.as_str()) {
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, start),
                        end_utf16: char_to_utf16_col(&chars, i),
                        token_type: TokenType::Keyword,
                    });
                }
            } else if chars[i].is_ascii_digit() {
                let start = i;
                while i < n && chars[i].is_ascii_digit() {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::Number,
                });
            } else if matches!(chars[i], '|' | '&' | ';' | '<' | '>' | '=' | '!') {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, i + 1),
                    token_type: TokenType::Operator,
                });
                i += 1;
            } else {
                i += 1;
            }
        }

        (tokens, state)
    }

    // --- Python Lexer ---
    fn tokenize_python(line: &str, mut state: LexerState) -> (Vec<TokenSpan>, LexerState) {
        const PYTHON_KEYWORDS: &[&str] = &[
            "def", "class", "import", "from", "return", "if", "elif", "else", "for", "while",
            "try", "except", "finally", "with", "as", "raise", "break", "continue", "pass",
            "lambda", "yield", "global", "nonlocal", "assert", "del", "async", "await", "in", "is",
            "not", "and", "or", "True", "False", "None",
        ];

        let chars: Vec<char> = line.chars().collect();
        let mut tokens = Vec::new();
        let mut i = 0;
        let n = chars.len();

        if state == LexerState::InMultiLineStringDouble {
            if let Some(pos) = line.find("\"\"\"") {
                let end_char = line[..pos + 3].chars().count();
                tokens.push(TokenSpan {
                    start_utf16: 0,
                    end_utf16: char_to_utf16_col(&chars, end_char),
                    token_type: TokenType::String,
                });
                state = LexerState::Normal;
                i = end_char;
            } else {
                tokens.push(TokenSpan {
                    start_utf16: 0,
                    end_utf16: char_to_utf16_col(&chars, n),
                    token_type: TokenType::String,
                });
                return (tokens, state);
            }
        }

        while i < n {
            if chars[i] == '#' {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, n),
                    token_type: TokenType::Comment,
                });
                break;
            } else if i + 2 < n && chars[i..i + 3] == ['"', '"', '"'] {
                let start = i;
                i += 3;
                if let Some(pos) = line[i..].find("\"\"\"") {
                    let end = i + line[i..i + pos + 3].chars().count();
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, start),
                        end_utf16: char_to_utf16_col(&chars, end),
                        token_type: TokenType::String,
                    });
                    i = end;
                } else {
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, start),
                        end_utf16: char_to_utf16_col(&chars, n),
                        token_type: TokenType::String,
                    });
                    state = LexerState::InMultiLineStringDouble;
                    break;
                }
            } else if chars[i] == '"' || chars[i] == '\'' {
                let quote = chars[i];
                let start = i;
                i += 1;
                while i < n && chars[i] != quote {
                    if chars[i] == '\\' && i + 1 < n {
                        i += 2;
                    } else {
                        i += 1;
                    }
                }
                if i < n {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::String,
                });
            } else if chars[i] == '@' {
                let start = i;
                i += 1;
                while i < n && (chars[i].is_ascii_alphanumeric() || chars[i] == '_') {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::Preprocessor,
                });
            } else if chars[i].is_ascii_alphabetic() || chars[i] == '_' {
                let start = i;
                while i < n && (chars[i].is_ascii_alphanumeric() || chars[i] == '_') {
                    i += 1;
                }
                let word: String = chars[start..i].iter().collect();
                if PYTHON_KEYWORDS.contains(&word.as_str()) {
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, start),
                        end_utf16: char_to_utf16_col(&chars, i),
                        token_type: TokenType::Keyword,
                    });
                } else if i < n && chars[i] == '(' {
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, start),
                        end_utf16: char_to_utf16_col(&chars, i),
                        token_type: TokenType::Function,
                    });
                }
            } else if chars[i].is_ascii_digit() {
                let start = i;
                while i < n
                    && (chars[i].is_ascii_digit()
                        || chars[i] == '.'
                        || chars[i] == 'x'
                        || chars[i] == 'o'
                        || chars[i] == 'b')
                {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::Number,
                });
            } else if matches!(
                chars[i],
                '+' | '-' | '*' | '/' | '%' | '=' | '<' | '>' | '!' | '&' | '|' | '^' | '~'
            ) {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, i + 1),
                    token_type: TokenType::Operator,
                });
                i += 1;
            } else if matches!(
                chars[i],
                '(' | ')' | '[' | ']' | '{' | '}' | ':' | ',' | '.'
            ) {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, i + 1),
                    token_type: TokenType::Punctuation,
                });
                i += 1;
            } else {
                i += 1;
            }
        }

        (tokens, state)
    }

    // --- C-Family Lexer Core (C, C++, JS, Kotlin, Java, Rust) ---
    fn tokenize_c_family(
        line: &str,
        mut state: LexerState,
        keywords: &[&str],
        types: &[&str],
        has_preprocessor: bool,
    ) -> (Vec<TokenSpan>, LexerState) {
        let chars: Vec<char> = line.chars().collect();
        let mut tokens = Vec::new();
        let mut i = 0;
        let n = chars.len();

        if state == LexerState::InBlockComment {
            if let Some(pos) = line.find("*/") {
                let end_char = line[..pos + 2].chars().count();
                tokens.push(TokenSpan {
                    start_utf16: 0,
                    end_utf16: char_to_utf16_col(&chars, end_char),
                    token_type: TokenType::Comment,
                });
                state = LexerState::Normal;
                i = end_char;
            } else {
                tokens.push(TokenSpan {
                    start_utf16: 0,
                    end_utf16: char_to_utf16_col(&chars, n),
                    token_type: TokenType::Comment,
                });
                return (tokens, state);
            }
        }

        while i < n {
            let c = chars[i];
            if c.is_whitespace() {
                i += 1;
                continue;
            }

            // Line comment or Block comment
            if c == '/' && i + 1 < n {
                if chars[i + 1] == '/' {
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, i),
                        end_utf16: char_to_utf16_col(&chars, n),
                        token_type: TokenType::Comment,
                    });
                    break;
                } else if chars[i + 1] == '*' {
                    let start = i;
                    i += 2;
                    if let Some(pos) = line[i..].find("*/") {
                        let end = i + line[i..i + pos + 2].chars().count();
                        tokens.push(TokenSpan {
                            start_utf16: char_to_utf16_col(&chars, start),
                            end_utf16: char_to_utf16_col(&chars, end),
                            token_type: TokenType::Comment,
                        });
                        i = end;
                    } else {
                        tokens.push(TokenSpan {
                            start_utf16: char_to_utf16_col(&chars, start),
                            end_utf16: char_to_utf16_col(&chars, n),
                            token_type: TokenType::Comment,
                        });
                        state = LexerState::InBlockComment;
                        break;
                    }
                    continue;
                }
            }

            // Preprocessor `#include`, `#define`, etc.
            if has_preprocessor && c == '#' && line.trim_start().starts_with('#') {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, n),
                    token_type: TokenType::Preprocessor,
                });
                break;
            }

            // Annotations `@Annotation`
            if c == '@' {
                let start = i;
                i += 1;
                while i < n && (chars[i].is_ascii_alphanumeric() || chars[i] == '_') {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::Preprocessor,
                });
                continue;
            }

            // Strings & Character Literals
            if c == '"' || c == '\'' || c == '`' {
                let quote = c;
                let start = i;
                i += 1;
                while i < n && chars[i] != quote {
                    if chars[i] == '\\' && i + 1 < n {
                        i += 2;
                    } else {
                        i += 1;
                    }
                }
                if i < n && chars[i] == quote {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::String,
                });
                continue;
            }

            // Numbers
            if c.is_ascii_digit() || (c == '.' && i + 1 < n && chars[i + 1].is_ascii_digit()) {
                let start = i;
                i += 1;
                while i < n
                    && (chars[i].is_ascii_alphanumeric() || chars[i] == '.' || chars[i] == '_')
                {
                    i += 1;
                }
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, start),
                    end_utf16: char_to_utf16_col(&chars, i),
                    token_type: TokenType::Number,
                });
                continue;
            }

            // Identifiers / Keywords / Types / Functions
            if c.is_ascii_alphabetic() || c == '_' || c == '$' {
                let start = i;
                while i < n
                    && (chars[i].is_ascii_alphanumeric()
                        || chars[i] == '_'
                        || chars[i] == '!'
                        || chars[i] == '$')
                {
                    i += 1;
                }
                let word: String = chars[start..i].iter().collect();

                let token_type = if keywords.contains(&word.as_str()) {
                    TokenType::Keyword
                } else if types.contains(&word.as_str()) {
                    TokenType::Type
                } else if word.ends_with('!') || (i < n && chars[i] == '(') {
                    TokenType::Function
                } else {
                    TokenType::PlainText
                };

                if token_type != TokenType::PlainText {
                    tokens.push(TokenSpan {
                        start_utf16: char_to_utf16_col(&chars, start),
                        end_utf16: char_to_utf16_col(&chars, i),
                        token_type,
                    });
                }
                continue;
            }

            // Operators
            if matches!(
                c,
                '+' | '-'
                    | '*'
                    | '/'
                    | '%'
                    | '='
                    | '<'
                    | '>'
                    | '!'
                    | '&'
                    | '|'
                    | '^'
                    | '~'
                    | '?'
                    | ':'
            ) {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, i + 1),
                    token_type: TokenType::Operator,
                });
                i += 1;
                continue;
            }

            // Punctuation
            if matches!(c, '(' | ')' | '[' | ']' | '{' | '}' | ';' | ',' | '.') {
                tokens.push(TokenSpan {
                    start_utf16: char_to_utf16_col(&chars, i),
                    end_utf16: char_to_utf16_col(&chars, i + 1),
                    token_type: TokenType::Punctuation,
                });
                i += 1;
                continue;
            }

            i += 1;
        }

        (tokens, state)
    }

    // --- Specific C-Family Configurations ---
    fn tokenize_rust(line: &str, state: LexerState) -> (Vec<TokenSpan>, LexerState) {
        const RUST_KEYWORDS: &[&str] = &[
            "fn", "let", "mut", "pub", "struct", "enum", "impl", "trait", "for", "in", "if",
            "else", "match", "return", "use", "mod", "crate", "self", "Self", "as", "break",
            "continue", "loop", "while", "where", "async", "await", "unsafe", "const", "static",
            "type", "true", "false", "move", "ref",
        ];
        const RUST_TYPES: &[&str] = &[
            "i8", "i16", "i32", "i64", "i128", "isize", "u8", "u16", "u32", "u64", "u128", "usize",
            "f32", "f64", "bool", "char", "str", "String", "Option", "Result", "Vec", "Box", "Rc",
            "Arc", "Some", "None", "Ok", "Err",
        ];
        Self::tokenize_c_family(line, state, RUST_KEYWORDS, RUST_TYPES, false)
    }

    fn tokenize_kotlin_java(line: &str, state: LexerState) -> (Vec<TokenSpan>, LexerState) {
        const KOTLIN_KEYWORDS: &[&str] = &[
            "package",
            "import",
            "class",
            "interface",
            "fun",
            "val",
            "var",
            "return",
            "if",
            "else",
            "when",
            "for",
            "while",
            "do",
            "break",
            "continue",
            "throw",
            "try",
            "catch",
            "finally",
            "public",
            "private",
            "protected",
            "internal",
            "open",
            "override",
            "final",
            "data",
            "sealed",
            "enum",
            "object",
            "companion",
            "abstract",
            "true",
            "false",
            "null",
            "this",
            "super",
            "is",
            "in",
            "as",
            "suspend",
            "new",
            "void",
            "static",
        ];
        const KOTLIN_TYPES: &[&str] = &[
            "Int",
            "Long",
            "Short",
            "Byte",
            "Float",
            "Double",
            "Boolean",
            "Char",
            "String",
            "Unit",
            "Any",
            "Nothing",
            "List",
            "Set",
            "Map",
            "ArrayList",
            "HashMap",
            "int",
            "long",
            "short",
            "byte",
            "float",
            "double",
            "boolean",
            "char",
        ];
        Self::tokenize_c_family(line, state, KOTLIN_KEYWORDS, KOTLIN_TYPES, false)
    }

    fn tokenize_javascript(line: &str, state: LexerState) -> (Vec<TokenSpan>, LexerState) {
        const JS_KEYWORDS: &[&str] = &[
            "const",
            "let",
            "var",
            "function",
            "class",
            "return",
            "if",
            "else",
            "for",
            "while",
            "do",
            "switch",
            "case",
            "break",
            "continue",
            "default",
            "try",
            "catch",
            "finally",
            "throw",
            "new",
            "this",
            "super",
            "import",
            "export",
            "from",
            "as",
            "default",
            "async",
            "await",
            "yield",
            "typeof",
            "instanceof",
            "in",
            "of",
            "true",
            "false",
            "null",
            "undefined",
            "NaN",
            "interface",
            "type",
        ];
        const JS_TYPES: &[&str] = &[
            "string", "number", "boolean", "any", "void", "never", "unknown", "object", "String",
            "Number", "Boolean", "Array", "Promise", "Record", "Map", "Set",
        ];
        Self::tokenize_c_family(line, state, JS_KEYWORDS, JS_TYPES, false)
    }

    fn tokenize_c(line: &str, state: LexerState) -> (Vec<TokenSpan>, LexerState) {
        const C_KEYWORDS: &[&str] = &[
            "if",
            "else",
            "for",
            "while",
            "do",
            "switch",
            "case",
            "break",
            "continue",
            "default",
            "return",
            "goto",
            "sizeof",
            "typedef",
            "struct",
            "enum",
            "union",
            "const",
            "static",
            "extern",
            "register",
            "volatile",
            "inline",
            "true",
            "false",
            "class",
            "public",
            "private",
            "protected",
            "template",
            "typename",
            "namespace",
            "using",
            "virtual",
            "override",
            "new",
            "delete",
        ];
        const C_TYPES: &[&str] = &[
            "void", "char", "short", "int", "long", "float", "double", "signed", "unsigned",
            "bool", "int8_t", "int16_t", "int32_t", "int64_t", "uint8_t", "uint16_t", "uint32_t",
            "uint64_t", "size_t", "ssize_t", "std", "string", "vector",
        ];
        Self::tokenize_c_family(line, state, C_KEYWORDS, C_TYPES, true)
    }
}

/// Convert char index to UTF-16 column offset
fn char_to_utf16_col(chars: &[char], char_idx: usize) -> u32 {
    let limit = char_idx.min(chars.len());
    chars[..limit].iter().map(|c| c.len_utf16() as u32).sum()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_language_detection_from_extension() {
        assert_eq!(Language::from_extension("rs"), Language::Rust);
        assert_eq!(Language::from_extension(".rs"), Language::Rust);
        assert_eq!(Language::from_extension("kt"), Language::KotlinJava);
        assert_eq!(Language::from_extension("java"), Language::KotlinJava);
        assert_eq!(Language::from_extension("py"), Language::Python);
        assert_eq!(Language::from_extension("ts"), Language::JavaScript);
        assert_eq!(Language::from_extension("js"), Language::JavaScript);
        assert_eq!(Language::from_extension("c"), Language::C);
        assert_eq!(Language::from_extension("cpp"), Language::C);
        assert_eq!(Language::from_extension("json"), Language::Json);
        assert_eq!(Language::from_extension("md"), Language::Markdown);
        assert_eq!(Language::from_extension("html"), Language::XmlHtml);
        assert_eq!(Language::from_extension("xml"), Language::XmlHtml);
        assert_eq!(Language::from_extension("yaml"), Language::YamlIni);
        assert_eq!(Language::from_extension("ini"), Language::YamlIni);
        assert_eq!(Language::from_extension("sh"), Language::Shell);
        assert_eq!(Language::from_extension("txt"), Language::PlainText);
    }

    #[test]
    fn test_rust_tokenization() {
        let line = "fn main() { let x = 42; }";
        let (tokens, state) = Tokenizer::tokenize_line(line, Language::Rust, LexerState::Normal);
        assert_eq!(state, LexerState::Normal);

        // Verify key tokens exist
        assert!(tokens
            .iter()
            .any(|t| t.token_type == TokenType::Keyword && t.start_utf16 == 0 && t.end_utf16 == 2)); // fn
        assert!(tokens.iter().any(|t| t.token_type == TokenType::Function
            && t.start_utf16 == 3
            && t.end_utf16 == 7)); // main
        assert!(tokens.iter().any(|t| t.token_type == TokenType::Keyword
            && t.start_utf16 == 12
            && t.end_utf16 == 15)); // let
        assert!(tokens.iter().any(|t| t.token_type == TokenType::Number
            && t.start_utf16 == 20
            && t.end_utf16 == 22)); // 42
    }

    #[test]
    fn test_block_comment_multiline_state() {
        let line1 = "/* start of comment";
        let (tokens1, state1) = Tokenizer::tokenize_line(line1, Language::Rust, LexerState::Normal);
        assert_eq!(state1, LexerState::InBlockComment);
        assert_eq!(tokens1.len(), 1);
        assert_eq!(tokens1[0].token_type, TokenType::Comment);

        let line2 = "   still comment */ code";
        let (tokens2, state2) = Tokenizer::tokenize_line(line2, Language::Rust, state1);
        assert_eq!(state2, LexerState::Normal);
        assert_eq!(tokens2[0].token_type, TokenType::Comment);
    }

    #[test]
    fn test_json_tokenization() {
        let line = r#"{"name": "Texto", "count": 100, "active": true}"#;
        let (tokens, _) = Tokenizer::tokenize_line(line, Language::Json, LexerState::Normal);

        // "name" is Attribute/Key
        assert!(tokens.iter().any(|t| t.token_type == TokenType::Attribute));
        // "Texto" is String value
        assert!(tokens.iter().any(|t| t.token_type == TokenType::String));
        // 100 is Number
        assert!(tokens.iter().any(|t| t.token_type == TokenType::Number));
        // true is Keyword
        assert!(tokens.iter().any(|t| t.token_type == TokenType::Keyword));
    }

    #[test]
    fn test_python_tokenization() {
        let line = "def hello(name):\n";
        let (tokens, _) = Tokenizer::tokenize_line(line, Language::Python, LexerState::Normal);
        assert!(tokens.iter().any(|t| t.token_type == TokenType::Keyword)); // def
        assert!(tokens.iter().any(|t| t.token_type == TokenType::Function)); // hello
    }

    #[test]
    fn test_xml_html_tokenization() {
        let line = r#"<div class="header">Title</div>"#;
        let (tokens, _) = Tokenizer::tokenize_line(line, Language::XmlHtml, LexerState::Normal);
        assert!(tokens.iter().any(|t| t.token_type == TokenType::Tag)); // <div
        assert!(tokens.iter().any(|t| t.token_type == TokenType::Attribute)); // class
        assert!(tokens.iter().any(|t| t.token_type == TokenType::String)); // "header"
    }

    #[test]
    fn test_markdown_tokenization() {
        let line = "# Heading 1";
        let (tokens, _) = Tokenizer::tokenize_line(line, Language::Markdown, LexerState::Normal);
        assert_eq!(tokens[0].token_type, TokenType::Keyword);
    }
}
