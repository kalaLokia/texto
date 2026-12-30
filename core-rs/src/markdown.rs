use pulldown_cmark::{
    CodeBlockKind, Event, HeadingLevel, MetadataBlockKind, Options, Parser, Tag, TagEnd,
};
use ropey::Rope;

pub const MAX_MARKDOWN_BYTES: usize = 5 * 1024 * 1024;

fn escape_html_into(out: &mut String, s: &str) {
    for c in s.chars() {
        match c {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&#39;"),
            _ => out.push(c),
        }
    }
}

fn escape_html(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    escape_html_into(&mut out, s);
    out
}

fn is_allowed_link(url: &str) -> bool {
    let trimmed = url.trim();
    if trimmed.starts_with('#') {
        return true;
    }
    let lower = trimmed.to_ascii_lowercase();
    lower.starts_with("http://") || lower.starts_with("https://") || lower.starts_with("mailto:")
}

fn heading_tag(level: HeadingLevel) -> &'static str {
    match level {
        HeadingLevel::H1 => "h1",
        HeadingLevel::H2 => "h2",
        HeadingLevel::H3 => "h3",
        HeadingLevel::H4 => "h4",
        HeadingLevel::H5 => "h5",
        HeadingLevel::H6 => "h6",
    }
}

pub fn markdown_to_html(rope: &Rope) -> String {
    if rope.len_bytes() > MAX_MARKDOWN_BYTES {
        return String::new();
    }
    let text = rope.to_string();
    markdown_str_to_html(&text)
}

pub fn markdown_str_to_html(markdown: &str) -> String {
    if markdown.len() > MAX_MARKDOWN_BYTES {
        return String::new();
    }

    let mut options = Options::empty();
    options.insert(Options::ENABLE_TABLES);
    options.insert(Options::ENABLE_STRIKETHROUGH);
    options.insert(Options::ENABLE_TASKLISTS);
    options.insert(Options::ENABLE_FOOTNOTES);
    options.insert(Options::ENABLE_YAML_STYLE_METADATA_BLOCKS);

    let parser = Parser::new_ext(markdown, options);

    let mut out = String::with_capacity(markdown.len() * 3 / 2);

    let mut link_allowed_stack: Vec<bool> = Vec::new();
    let mut image_depth: usize = 0;
    let mut image_alt = String::new();

    let mut in_code_block = false;
    let mut in_mermaid = false;

    let mut in_table_head = false;
    let mut has_tbody = false;
    let mut table_alignments: Vec<pulldown_cmark::Alignment> = Vec::new();
    let mut table_cell_idx: usize = 0;

    let mut in_footnotes = false;

    for event in parser {
        match event {
            Event::Start(tag) => match tag {
                Tag::Paragraph => {
                    out.push_str("<p>");
                }
                Tag::Heading { level, .. } => {
                    out.push_str(&format!("<{}>", heading_tag(level)));
                }
                Tag::BlockQuote(_) => {
                    out.push_str("<blockquote>\n");
                }
                Tag::CodeBlock(kind) => match kind {
                    CodeBlockKind::Fenced(info) => {
                        let lang = info.split_whitespace().next().unwrap_or("");
                        if lang.eq_ignore_ascii_case("mermaid") {
                            in_mermaid = true;
                            out.push_str("<pre class=\"mermaid\">");
                        } else {
                            in_code_block = true;
                            out.push_str("<div class=\"code\"><pre>");
                            if !lang.is_empty() {
                                out.push_str("<code class=\"language-");
                                escape_html_into(&mut out, lang);
                                out.push_str("\">");
                            } else {
                                out.push_str("<code>");
                            }
                        }
                    }
                    CodeBlockKind::Indented => {
                        in_code_block = true;
                        out.push_str("<div class=\"code\"><pre><code>");
                    }
                },
                Tag::List(Some(start)) => {
                    out.push_str(&format!("<ol start=\"{}\">\n", start));
                }
                Tag::List(None) => {
                    out.push_str("<ul>\n");
                }
                Tag::Item => {
                    out.push_str("<li>");
                }
                Tag::FootnoteDefinition(name) => {
                    if !in_footnotes {
                        in_footnotes = true;
                        out.push_str("<section class=\"footnotes\">\n<hr/>\n");
                    }
                    let escaped_name = escape_html(&name);
                    out.push_str(&format!(
                        "<div class=\"footnote-def\" id=\"fn-{}\"><span class=\"footnote-label\">[{}]</span> ",
                        escaped_name, escaped_name
                    ));
                }
                Tag::Table(aligns) => {
                    table_alignments = aligns;
                    table_cell_idx = 0;
                    has_tbody = false;
                    out.push_str("<div class=\"tbl\"><table>\n");
                }
                Tag::TableHead => {
                    in_table_head = true;
                    table_cell_idx = 0;
                    out.push_str("<thead><tr>");
                }
                Tag::TableRow => {
                    if !in_table_head && !has_tbody {
                        has_tbody = true;
                        out.push_str("<tbody>\n");
                    }
                    table_cell_idx = 0;
                    out.push_str("<tr>");
                }
                Tag::TableCell => {
                    let tag_name = if in_table_head { "th" } else { "td" };
                    let align_attr = match table_alignments.get(table_cell_idx) {
                        Some(pulldown_cmark::Alignment::Left) => " align=\"left\"",
                        Some(pulldown_cmark::Alignment::Center) => " align=\"center\"",
                        Some(pulldown_cmark::Alignment::Right) => " align=\"right\"",
                        _ => "",
                    };
                    out.push_str(&format!("<{}{}>", tag_name, align_attr));
                    table_cell_idx += 1;
                }
                Tag::Emphasis => {
                    out.push_str("<em>");
                }
                Tag::Strong => {
                    out.push_str("<strong>");
                }
                Tag::Strikethrough => {
                    out.push_str("<del>");
                }
                Tag::Link {
                    dest_url, title, ..
                } => {
                    let allowed = is_allowed_link(&dest_url);
                    link_allowed_stack.push(allowed);
                    if allowed {
                        out.push_str("<a href=\"");
                        escape_html_into(&mut out, &dest_url);
                        out.push('"');
                        if !title.is_empty() {
                            out.push_str(" title=\"");
                            escape_html_into(&mut out, &title);
                            out.push('"');
                        }
                        out.push('>');
                    }
                }
                Tag::Image { .. } => {
                    image_depth += 1;
                    if image_depth == 1 {
                        image_alt.clear();
                    }
                }
                Tag::MetadataBlock(MetadataBlockKind::YamlStyle) => {
                    out.push_str("<div class=\"frontmatter\"><pre><code>");
                }
                Tag::HtmlBlock => {}
                _ => {}
            },
            Event::End(tag_end) => match tag_end {
                TagEnd::Paragraph => {
                    out.push_str("</p>\n");
                }
                TagEnd::Heading(level) => {
                    out.push_str(&format!("</{}>\n", heading_tag(level)));
                }
                TagEnd::BlockQuote(_) => {
                    out.push_str("</blockquote>\n");
                }
                TagEnd::CodeBlock => {
                    if in_mermaid {
                        out.push_str("</pre>\n");
                        in_mermaid = false;
                    } else if in_code_block {
                        out.push_str("</code></pre></div>\n");
                        in_code_block = false;
                    }
                }
                TagEnd::List(is_ordered) => {
                    if is_ordered {
                        out.push_str("</ol>\n");
                    } else {
                        out.push_str("</ul>\n");
                    }
                }
                TagEnd::Item => {
                    out.push_str("</li>\n");
                }
                TagEnd::FootnoteDefinition => {
                    out.push_str("</div>\n");
                }
                TagEnd::Table => {
                    if has_tbody {
                        out.push_str("</tbody>\n");
                        has_tbody = false;
                    }
                    out.push_str("</table></div>\n");
                    table_alignments.clear();
                }
                TagEnd::TableHead => {
                    in_table_head = false;
                    out.push_str("</tr></thead>\n");
                }
                TagEnd::TableRow => {
                    out.push_str("</tr>\n");
                }
                TagEnd::TableCell => {
                    let tag_name = if in_table_head { "th" } else { "td" };
                    out.push_str(&format!("</{}>", tag_name));
                }
                TagEnd::Emphasis => {
                    out.push_str("</em>");
                }
                TagEnd::Strong => {
                    out.push_str("</strong>");
                }
                TagEnd::Strikethrough => {
                    out.push_str("</del>");
                }
                TagEnd::Link => {
                    if let Some(true) = link_allowed_stack.pop() {
                        out.push_str("</a>");
                    }
                }
                TagEnd::Image => {
                    if image_depth > 0 {
                        image_depth -= 1;
                        if image_depth == 0 {
                            let alt = image_alt.trim();
                            if alt.is_empty() {
                                out.push_str("<span class=\"img-placeholder\">[Image]</span>");
                            } else {
                                out.push_str("<span class=\"img-placeholder\">[Image: ");
                                escape_html_into(&mut out, alt);
                                out.push_str("]</span>");
                            }
                            image_alt.clear();
                        }
                    }
                }
                TagEnd::MetadataBlock(MetadataBlockKind::YamlStyle) => {
                    out.push_str("</code></pre></div>\n");
                }
                TagEnd::HtmlBlock => {}
                _ => {}
            },
            Event::Text(t) => {
                if image_depth > 0 {
                    image_alt.push_str(&t);
                } else {
                    escape_html_into(&mut out, &t);
                }
            }
            Event::Code(c) => {
                if image_depth > 0 {
                    image_alt.push_str(&c);
                } else {
                    out.push_str("<code>");
                    escape_html_into(&mut out, &c);
                    out.push_str("</code>");
                }
            }
            Event::Html(h) | Event::InlineHtml(h) => {
                if image_depth > 0 {
                    image_alt.push_str(&h);
                } else {
                    escape_html_into(&mut out, &h);
                }
            }
            Event::FootnoteReference(name) => {
                let escaped_name = escape_html(&name);
                out.push_str(&format!(
                    "<sup class=\"footnote-ref\"><a href=\"#fn-{}\" id=\"fnref-{}\">[{}]</a></sup>",
                    escaped_name, escaped_name, escaped_name
                ));
            }
            Event::SoftBreak => {
                out.push('\n');
            }
            Event::HardBreak => {
                out.push_str("<br/>\n");
            }
            Event::Rule => {
                out.push_str("<hr/>\n");
            }
            Event::TaskListMarker(checked) => {
                if checked {
                    out.push_str("<input type=\"checkbox\" checked disabled> ");
                } else {
                    out.push_str("<input type=\"checkbox\" disabled> ");
                }
            }
            _ => {}
        }
    }

    if in_footnotes {
        out.push_str("</section>\n");
    }

    if out.trim().is_empty() {
        return "<div class=\"empty-doc\">Nothing to preview</div>".to_string();
    }

    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_table_wrapped_in_tbl_and_script_escaped() {
        let md = "| Header 1 | Header 2 |\n| --- | --- |\n| Cell 1 | <script>alert(1)</script> |";
        let html = markdown_str_to_html(md);

        assert!(html.contains("<div class=\"tbl\"><table>"));
        assert!(html.contains("</table></div>"));
        assert!(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assert!(!html.contains("<script>"));
    }

    #[test]
    fn test_javascript_link_produces_no_link() {
        let md = "[x](javascript:alert(1))";
        let html = markdown_str_to_html(md);

        assert!(!html.contains("<a"));
        assert!(!html.contains("javascript"));
        assert!(html.contains("x"));

        // Allowed links should still work
        let md_allowed = "[safe link](https://example.com)";
        let html_allowed = markdown_str_to_html(md_allowed);
        assert!(html_allowed.contains("<a href=\"https://example.com\">safe link</a>"));

        let md_fragment = "[jump](#section-1)";
        let html_fragment = markdown_str_to_html(md_fragment);
        assert!(html_fragment.contains("<a href=\"#section-1\">jump</a>"));

        let md_mail = "[email](mailto:test@example.com)";
        let html_mail = markdown_str_to_html(md_mail);
        assert!(html_mail.contains("<a href=\"mailto:test@example.com\">email</a>"));

        // Other forbidden links
        let md_file = "[file](file:///etc/passwd)";
        let html_file = markdown_str_to_html(md_file);
        assert!(!html_file.contains("<a"));
        assert!(html_file.contains("file"));

        let md_data = "[data](data:text/html,bad)";
        let html_data = markdown_str_to_html(md_data);
        assert!(!html_data.contains("<a"));
        assert!(html_data.contains("data"));
    }

    #[test]
    fn test_mermaid_fence_becomes_pre_mermaid_with_escaped_source() {
        let md = "```mermaid\ngraph TD\n  A[A < B & C] --> D\n```";
        let html = markdown_str_to_html(md);

        assert!(html.contains("<pre class=\"mermaid\">"));
        assert!(html.contains("</pre>"));
        assert!(html.contains("A[A &lt; B &amp; C] --&gt; D"));
        assert!(!html.contains("<div class=\"code\">"));
    }

    #[test]
    fn test_task_list_strikethrough_and_footnote() {
        let md = "- [ ] Unfinished\n- [x] Finished\n\n~~crossed out~~\n\nReference[^note]\n\n[^note]: A footnote.";
        let html = markdown_str_to_html(md);

        assert!(html.contains("<input type=\"checkbox\" disabled>"));
        assert!(html.contains("<input type=\"checkbox\" checked disabled>"));
        assert!(html.contains("<del>crossed out</del>"));
        assert!(html.contains(
            "<sup class=\"footnote-ref\"><a href=\"#fn-note\" id=\"fnref-note\">[note]</a></sup>"
        ));
        assert!(html.contains("<section class=\"footnotes\">"));
        assert!(html.contains("A footnote."));
    }

    #[test]
    fn test_code_fence_escapes_angles_and_ampersand() {
        let md = "```rust\nif a < b && b > c {\n    foo();\n}\n```";
        let html = markdown_str_to_html(md);

        assert!(html.contains("<div class=\"code\"><pre><code class=\"language-rust\">"));
        assert!(html.contains("if a &lt; b &amp;&amp; b &gt; c {"));
        assert!(html.contains("</code></pre></div>"));
    }

    #[test]
    fn test_front_matter_and_images() {
        let md = "---\ntitle: Document\nauthor: Texto\n---\n\n![Profile Photo](https://example.com/pic.png)";
        let html = markdown_str_to_html(md);

        assert!(html.contains("<div class=\"frontmatter\"><pre><code>"));
        assert!(html.contains("title: Document"));
        assert!(html.contains("<span class=\"img-placeholder\">[Image: Profile Photo]</span>"));
        assert!(!html.contains("<img"));
    }

    #[test]
    fn test_empty_document() {
        let html = markdown_str_to_html("   \n\n  ");
        assert!(html.contains("Nothing to preview"));
    }
}
