package xyz.kalalokia.texto.markdown

import xyz.kalalokia.texto.theme.EditorTheme

object MarkdownHtmlRenderer {

    fun hexColor(color: Int): String = String.format("#%06X", 0xFFFFFF and color)

    // Native Markdown output escapes literal HTML and emits bare heading tags.
    private val heading = Regex("<h[1-6]>")
    fun hasHeadings(bodyHtml: String) = heading.containsMatchIn(bodyHtml)

    fun hasMermaid(bodyHtml: String): Boolean =
        bodyHtml.contains("class=\"mermaid\"") || bodyHtml.contains("pre class=\"mermaid\"")

    // Match only the native renderer's block prefix. The language is already HTML-escaped.
    private val block = Regex("""<div class="code"><pre><code(?: class="language-([^"]*)")?>""")

    private fun codeControls(body: String): String {
        if (!body.contains("<div class=\"code\">")) return body
        var index = 0
        return block.replace(body) { match ->
            val label = match.groupValues[1]
            val prefix = match.value.substringAfter("<pre>")
            val id = index++
            """<div class="code"><div class="block-tools"><span>$label</span><a href="texto-copy://block/$id" aria-label="Copy code">Copy</a></div><pre id="code-$id">$prefix"""
        }
    }

    fun generateHtml(
        bodyHtml: String,
        hasMermaid: Boolean,
        theme: EditorTheme,
        fontSizeSp: Float,
        spacing: Float = 1.6f,
        wrap: Boolean = false
    ): String {
        val cssVars = """
            :root {
                --background: ${hexColor(theme.editorBackground)};
                --text: ${hexColor(theme.textPrimary)};
                --text-secondary: ${hexColor(theme.textSecondary)};
                --text-muted: ${hexColor(theme.textMuted)};
                --accent: ${hexColor(theme.accent)};
                --outline: ${hexColor(theme.outline)};
                --surface: ${hexColor(theme.surface)};
                --line-spacing: ${spacing};
                --code-space: ${if (wrap) "pre-wrap" else "pre"};
                --font-size: ${fontSizeSp}px;
            }
        """.trimIndent()

        val isDarkTheme = theme.id == "dark" || theme.id == "amoled"
        val mermaidTheme = if (isDarkTheme) "dark" else "default"

        val mermaidScriptTag = if (hasMermaid) {
            """<script src="file:///android_asset/markdown/mermaid.min.js"></script>"""
        } else ""

        val mermaidInitScript = if (hasMermaid) {
            """
            <script>
                (function() {
                    try {
                        if (typeof mermaid === 'undefined') throw new Error('Diagram renderer unavailable');
                        mermaid.initialize({
                            startOnLoad: false,
                            securityLevel: 'strict',
                            theme: '$mermaidTheme',
                            themeVariables: {
                                primaryColor: '${hexColor(theme.accent)}',
                                primaryTextColor: '${hexColor(theme.textPrimary)}',
                                primaryBorderColor: '${hexColor(theme.outline)}',
                                lineColor: '${hexColor(theme.textSecondary)}',
                                secondaryColor: '${hexColor(theme.surface)}',
                                tertiaryColor: '${hexColor(theme.editorBackground)}'
                            },
                            flowchart: { useMaxWidth: false },
                            sequence: { useMaxWidth: false },
                            gantt: { useMaxWidth: false },
                            journey: { useMaxWidth: false },
                            class: { useMaxWidth: false },
                            state: { useMaxWidth: false },
                            er: { useMaxWidth: false },
                            pie: { useMaxWidth: false },
                            quadrantChart: { useMaxWidth: false },
                            xyChart: { useMaxWidth: false },
                            mindmap: { useMaxWidth: false },
                            timeline: { useMaxWidth: false }
                        });
                        var blocks = document.querySelectorAll('.mermaid');
                        blocks.forEach(function(el, idx) {
                            var code = el.textContent || el.innerText;
                            var id = 'mermaid_diag_' + idx;
                            try {
                                // Keep Mermaid's temporary SVG inside this block. On
                                // failure the fallback replaces it along with the source.
                                mermaid.render(id, code, el).then(function(res) {
                                    el.innerHTML = res.svg;
                                    addDiagramZoom(el);
                                }).catch(function(err) {
                                    handleDiagramError(el, code, err);
                                });
                            } catch(err) {
                                handleDiagramError(el, code, err);
                            }
                        });
                    } catch (e) {
                        document.querySelectorAll('pre.mermaid').forEach(function(el) {
                            handleDiagramError(el, el.textContent, e);
                        });
                    }
                })();

                function handleDiagramError(el, code, err) {
                    var msg = 'Diagram syntax error';
                    if (err) {
                        if (typeof err === 'string') {
                            msg = err;
                        } else if (err.message) {
                            msg = err.message;
                        } else if (err.str) {
                            msg = err.str;
                        }
                    }
                    const box = document.createElement('div');
                    box.className = 'diagram-error';
                    const message = document.createElement('div');
                    message.className = 'diagram-error-msg';
                    message.textContent = 'Diagram error: ' + String(msg).slice(0, 240);
                    const details = document.createElement('details');
                    const summary = document.createElement('summary');
                    summary.textContent = 'Diagram source';
                    const source = document.createElement('pre');
                    source.textContent = code;
                    details.append(summary, source);
                    box.append(message, details);
                    el.replaceWith(box);
                }

                function addDiagramZoom(el) {
                    const svg = el.querySelector('svg');
                    if (!svg) throw new Error('No diagram produced');
                    const frame = document.createElement('div');
                    frame.className = 'diagram';
                    const tools = document.createElement('div');
                    tools.className = 'block-tools';
                    el.replaceWith(frame);
                    frame.append(tools, el);
                    const width = svg.viewBox.baseVal.width || svg.getBoundingClientRect().width;
                    const height = svg.viewBox.baseVal.height || svg.getBoundingClientRect().height;
                    const levels = [0.25, 0.5, 0.75, 1, 1.25, 1.5, 2, 3, 4];
                    let index = 3;
                    function button(label, title, action) {
                        const b = document.createElement('button');
                        b.type = 'button';
                        b.textContent = label;
                        b.setAttribute('aria-label', title);
                        b.onclick = action;
                        tools.appendChild(b);
                        return b;
                    }
                    const minus = button('−', 'Zoom out', () => zoom(index - 1));
                    const reset = button('100%', 'Reset diagram zoom', () => zoom(3));
                    const plus = button('+', 'Zoom in', () => zoom(index + 1));
                    function zoom(next) {
                        index = next;
                        const scale = levels[index];
                        svg.style.width = width * scale + 'px';
                        svg.style.height = height * scale + 'px';
                        reset.textContent = Math.round(scale * 100) + '%';
                        minus.disabled = index === 0;
                        plus.disabled = index === levels.length - 1;
                    }
                    zoom(index);
                }
            </script>
            """.trimIndent()
        } else ""

        val header = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
              <link rel="stylesheet" href="file:///android_asset/markdown/md.css">
              <style id="theme-vars">
                $cssVars
              </style>
              $mermaidScriptTag
            </head>
            <body>
        """.trimIndent()
        val footer = """
              $mermaidInitScript
            </body>
            </html>
        """.trimIndent()
        val content = codeControls(bodyHtml)
        return buildString(header.length + content.length + footer.length) {
            append(header)
            append(content)
            append(footer)
        }
    }
}
