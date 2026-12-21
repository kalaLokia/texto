"""Rebuild the offline Mermaid asset from the pinned 10.9.1 distribution."""
import hashlib
import pathlib
import subprocess
import sys

source, esbuild = sys.argv[1:]
original = pathlib.Path(source).read_bytes()
if hashlib.sha256(original).hexdigest() != "61b335a46df05a7ce1c98378f60e5f3e77a7fb608a1056997e8a649304a936d6":
    sys.exit("Expected Mermaid 10.9.1 dist/mermaid.min.js")
if subprocess.check_output([esbuild, "--version"]).strip() != b"0.25.12":
    sys.exit("Expected esbuild 0.25.12")

# esbuild lowers unsupported regexp literals to constructors. Rewrite the
# front matter dotAll and Gantt named captures before that happens.
js = original.decode().replace(r'(.*?)[\n\r]-{3}\s*[\n\r]+/s',
                               r'([\s\S]*?)[\n\r]-{3}\s*[\n\r]+/')
js = js.replace('(?<ids>', '(').replace('.groups.ids', '[1]')
js = js.replace(".trimStart(", ".trimLeft(").replace(".trimEnd(", ".trimRight(")
# The bundle clones plain configuration and point objects, flattens one
# level of arrays and replaces literal strings or global regexes.
compat = r"""
if (!Object.hasOwn) Object.hasOwn = function(obj, key) { return Object.prototype.hasOwnProperty.call(obj, key); };
if (!Object.fromEntries) Object.fromEntries = function(entries) {
    var result = {};
    for (var pair of entries) Object.defineProperty(result, pair[0], {value: pair[1], enumerable: true, configurable: true, writable: true});
    return result;
};
if (!Promise.allSettled) Promise.allSettled = function(values) {
    return Promise.all(Array.from(values, value => Promise.resolve(value).then(
        value => ({status: "fulfilled", value}), reason => ({status: "rejected", reason}))));
};
if (!window.structuredClone) window.structuredClone = function(value) {
    return value == null ? value : JSON.parse(JSON.stringify(value));
};
if (!Array.prototype.flat) Object.defineProperty(Array.prototype, "flat", {
    value: function() { return [].concat.apply([], this); }
});
if (!String.prototype.replaceAll) Object.defineProperty(String.prototype, "replaceAll", {
    value: function(pattern, replacement) {
        return this.replace(pattern instanceof RegExp ? pattern :
            new RegExp(pattern.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'g'), replacement);
    }
});
"""
output = subprocess.check_output([esbuild, "--target=chrome58", "--minify"],
                                 input=(compat + js).encode())
# Normalize indentation on the closing line of a retained license comment.
output = output.replace(b"\n    \t  */", b"\n          */")
assets = pathlib.Path(__file__).resolve().parents[1] / "app/src/main/assets"
(assets / "markdown/mermaid.min.js").write_bytes(output)
print("mermaidSha256", hashlib.sha256(output).hexdigest())
