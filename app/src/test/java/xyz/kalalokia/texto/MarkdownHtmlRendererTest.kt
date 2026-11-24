package xyz.kalalokia.texto

import org.junit.Assert.*
import org.junit.Test
import xyz.kalalokia.texto.markdown.MarkdownHtmlRenderer
import xyz.kalalokia.texto.theme.EditorTheme

class MarkdownHtmlRendererTest {

    @Test
    fun testThemeVariablesInjectedWithoutHardcodedColors() {
        val lightHtml = MarkdownHtmlRenderer.generateHtml(
            bodyHtml = "<p>Hello</p>",
            hasMermaid = false,
            theme = EditorTheme.LIGHT,
            fontSizeSp = 16f
        )
        assertTrue(lightHtml.contains("--font-size: 16.0px;"))
        assertTrue(lightHtml.contains(MarkdownHtmlRenderer.hexColor(EditorTheme.LIGHT.editorBackground)))
        assertTrue(lightHtml.contains(MarkdownHtmlRenderer.hexColor(EditorTheme.LIGHT.textPrimary)))
        assertTrue(lightHtml.contains(MarkdownHtmlRenderer.hexColor(EditorTheme.LIGHT.accent)))

        val darkHtml = MarkdownHtmlRenderer.generateHtml(
            bodyHtml = "<p>Hello</p>",
            hasMermaid = false,
            theme = EditorTheme.DARK,
            fontSizeSp = 14f
        )
        assertTrue(darkHtml.contains(MarkdownHtmlRenderer.hexColor(EditorTheme.DARK.editorBackground)))
        assertTrue(darkHtml.contains(MarkdownHtmlRenderer.hexColor(EditorTheme.DARK.surface)))

        val amoledHtml = MarkdownHtmlRenderer.generateHtml(
            bodyHtml = "<p>Hello</p>",
            hasMermaid = false,
            theme = EditorTheme.AMOLED,
            fontSizeSp = 18f
        )
        assertTrue(amoledHtml.contains("#000000"))
    }

    @Test
    fun testMermaidScriptExcludedWhenNoDiagrams() {
        val html = MarkdownHtmlRenderer.generateHtml(
            bodyHtml = "<h1>Title</h1><p>Just text</p>",
            hasMermaid = false,
            theme = EditorTheme.DARK,
            fontSizeSp = 14f
        )
        assertFalse("Should not include mermaid.min.js", html.contains("mermaid.min.js"))
        assertFalse("Should not include mermaid.initialize", html.contains("mermaid.initialize"))
    }

    @Test
    fun testMermaidScriptAndConfigIncludedWhenDiagramPresent() {
        val darkHtml = MarkdownHtmlRenderer.generateHtml(
            bodyHtml = "<pre class=\"mermaid\">graph TD\n  A --> B</pre>",
            hasMermaid = true,
            theme = EditorTheme.DARK,
            fontSizeSp = 14f
        )
        assertTrue("Should include mermaid.min.js", darkHtml.contains("mermaid.min.js"))
        assertTrue("Should configure startOnLoad false", darkHtml.contains("startOnLoad: false"))
        assertTrue("Should configure securityLevel strict", darkHtml.contains("securityLevel: 'strict'"))
        assertTrue("Dark theme should use dark mermaid theme", darkHtml.contains("theme: 'dark'"))
        assertTrue("Flowchart should set useMaxWidth false", darkHtml.contains("flowchart: { useMaxWidth: false }"))
        assertTrue("Should contain error fallback handler", darkHtml.contains("Diagram error:"))

        val lightHtml = MarkdownHtmlRenderer.generateHtml(
            bodyHtml = "<pre class=\"mermaid\">graph TD\n  A --> B</pre>",
            hasMermaid = true,
            theme = EditorTheme.LIGHT,
            fontSizeSp = 14f
        )
        assertTrue("Light theme should use default mermaid theme", lightHtml.contains("theme: 'default'"))

        val amoledHtml = MarkdownHtmlRenderer.generateHtml(
            bodyHtml = "<pre class=\"mermaid\">graph TD\n  A --> B</pre>",
            hasMermaid = true,
            theme = EditorTheme.AMOLED,
            fontSizeSp = 14f
        )
        assertTrue("AMOLED theme should use dark mermaid theme", amoledHtml.contains("theme: 'dark'"))
    }

    @Test
    fun testHasMermaidDetection() {
        assertTrue(MarkdownHtmlRenderer.hasMermaid("<pre class=\"mermaid\">graph TD\n  A --> B</pre>"))
        assertTrue(MarkdownHtmlRenderer.hasMermaid("<div class=\"mermaid\">...</div>"))
        assertFalse(MarkdownHtmlRenderer.hasMermaid("<div class=\"code\"><pre><code>let x = 1;</code></pre></div>"))
        assertFalse(MarkdownHtmlRenderer.hasMermaid("<p>No diagrams here</p>"))
    }
}
