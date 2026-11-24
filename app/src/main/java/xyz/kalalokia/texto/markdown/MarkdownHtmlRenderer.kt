package xyz.kalalokia.texto.markdown

import xyz.kalalokia.texto.theme.EditorTheme

object MarkdownHtmlRenderer {

    fun hexColor(color: Int): String = String.format("#%06X", 0xFFFFFF and color)

    fun hasMermaid(bodyHtml: String): Boolean =
        bodyHtml.contains("class=\"mermaid\"") || bodyHtml.contains("pre class=\"mermaid\"")

    fun generateHtml(
        bodyHtml: String,
        hasMermaid: Boolean,
        theme: EditorTheme,
        fontSizeSp: Float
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
                document.addEventListener("DOMContentLoaded", function() {
                    try {
                        if (typeof mermaid !== 'undefined') {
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
                                    mermaid.render(id, code).then(function(res) {
                                        el.innerHTML = res.svg;
                                    }).catch(function(err) {
                                        handleDiagramError(el, code, err);
                                    });
                                } catch(err) {
                                    handleDiagramError(el, code, err);
                                }
                            });
                        }
                    } catch (e) {
                        console.error('Mermaid initialization failed', e);
                    }
                });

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
                    var cleanMsg = msg.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
                    var cleanCode = code.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
                    el.className = 'diagram-error';
                    el.innerHTML = '<div class="diagram-error-msg">Diagram error: ' + cleanMsg + '</div><pre><code>' + cleanCode + '</code></pre>';
                    var badSvg = document.getElementById(el.id || '');
                    if (badSvg && badSvg.tagName && badSvg.tagName.toLowerCase() === 'svg') {
                        badSvg.parentNode.removeChild(badSvg);
                    }
                }
            </script>
            """.trimIndent()
        } else ""

        return """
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
              $bodyHtml
              $mermaidInitScript
            </body>
            </html>
        """.trimIndent()
    }
}
