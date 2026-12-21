package xyz.kalalokia.texto.ui

internal enum class TerminalSetup(val destination: String) {
    TERMUX("\$PREFIX/bin/texto"),
    ADB("/data/local/tmp/texto");

    fun script(launcher: String): String {
        val location = when (this) {
            TERMUX -> """
                [ -n "${'$'}PREFIX" ] || { echo 'Open Termux first'; exit 1; }
                dir="${'$'}PREFIX/bin"
                [ -d "${'$'}dir" ] || dir="${'$'}PREFIX"
            """.trimIndent()
            ADB -> "dir=/data/local/tmp"
        }
        val alias = if (this == ADB) " && alias texto='$destination'" else ""
        return """
(
$location
dest="${'$'}dir/texto"
[ ! -d "${'$'}dest" ] || { echo "Directory at ${'$'}dest"; exit 1; }
tmp=$(mktemp "${'$'}dir/.texto.XXXXXX") || exit 1
trap 'rm -f "${'$'}tmp"' EXIT
cat > "${'$'}tmp" <<'TEXTO_LAUNCHER' || exit 1
${launcher.trimEnd()}
TEXTO_LAUNCHER
chmod 755 "${'$'}tmp" || exit 1
mv -f "${'$'}tmp" "${'$'}dest" || exit 1
echo "Launcher: ${'$'}dest"
)$alias
        """.trim()
    }

    companion object {
        val examples = listOf(
            "texto" to "Launch Texto",
            "texto notes.txt" to "Open or create a file",
            "texto ." to "Open up to 10 supported files in this directory",
            "texto a.txt b.txt" to "Open multiple files",
            "texto \"My Notes.txt\"" to "Open a name containing spaces"
        )
    }
}
