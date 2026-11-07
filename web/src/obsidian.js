// Read and write drawings in the Obsidian Excalidraw plugin's format (".excalidraw.md"),
// keeping everything the plugin owns (front matter, warning line, Element Links, Embedded
// Files...) and regenerating only the "## Text Elements" list and the "## Drawing" block.
// Plain ".excalidraw" (JSON) files are also supported.
import LZString from "lz-string";

const DRAWING_RE = /(%%[ \t]*\n)?## Drawing[ \t]*\n```(compressed-json|json)[ \t]*\n([\s\S]*?)\n?```[ \t]*\n?(%%)?/;
const TEXT_SECTION_RE = /## Text Elements[ \t]*\n[\s\S]*?(?=\n?## |\n?%%|$)/;

// The plugin's own template for a new drawing (plugin settings: compress = true).
const NEW_FILE_TEMPLATE = `---

excalidraw-plugin: parsed
tags: [excalidraw]

---
==⚠  Switch to EXCALIDRAW VIEW in the MORE OPTIONS menu of this document. ⚠== You can decompress Drawing data with the command palette: 'Decompress current Excalidraw file'. For more info check in plugin settings under 'Saving'


# Excalidraw Data

## Text Elements
%%
## Drawing
\`\`\`compressed-json
\`\`\`
%%`;

export function isMarkdown(name) {
  return name.toLowerCase().endsWith(".md");
}

/** Returns { scene, template, compressed } or throws if the file has no drawing block. */
export function parseDrawing(name, text) {
  if (!isMarkdown(name)) {
    return { scene: JSON.parse(text), template: null, compressed: false };
  }
  const m = text.match(DRAWING_RE);
  if (!m) throw new Error("No ## Drawing block in " + name);
  const compressed = m[2] === "compressed-json";
  const json = compressed ? LZString.decompressFromBase64(m[3].replace(/\s+/g, "")) : m[3];
  if (!json) throw new Error("Could not decompress drawing data in " + name);
  return { scene: JSON.parse(json), template: text, compressed };
}

function textElementsSection(elements) {
  const lines = ["## Text Elements"];
  for (const el of elements) {
    if (el.type !== "text" || el.isDeleted) continue;
    const t = (el.originalText ?? el.text ?? "").trim();
    if (t) lines.push(`${t} ^${el.id}`, "");
  }
  return lines.join("\n");
}

function drawingBlock(json, compressed) {
  if (!compressed) return "%%\n## Drawing\n```json\n" + json + "\n```\n%%";
  const data = LZString.compressToBase64(json).replace(/(.{256})/g, "$1\n\n").trim();
  return "%%\n## Drawing\n```compressed-json\n" + data + "\n```\n%%";
}

/** Serialize sceneJson (from serializeAsJSON) back into the file's format. */
export function serializeDrawing(name, sceneJson, elements, parsed) {
  if (!isMarkdown(name)) return sceneJson;
  const template = parsed?.template ?? NEW_FILE_TEMPLATE;
  const compressed = parsed ? parsed.compressed : true;
  let out = template;
  const hasTextSection = TEXT_SECTION_RE.test(out);
  if (hasTextSection) {
    out = out.replace(TEXT_SECTION_RE, textElementsSection(elements) + "\n");
  }
  // Older plugin files have no Text Elements section: add one just before the drawing block.
  const prefix = hasTextSection ? "" : textElementsSection(elements) + "\n";
  out = out.replace(DRAWING_RE, () => prefix + drawingBlock(sceneJson, compressed));
  return out.endsWith("\n") ? out : out + "\n";
}

/** "Drawing 2026-11-06 18.05.12.excalidraw.md", matching the plugin's naming settings. */
export function newDrawingName(ext = "excalidraw.md", now = new Date()) {
  const p = (n) => String(n).padStart(2, "0");
  const stamp = `${now.getFullYear()}-${p(now.getMonth() + 1)}-${p(now.getDate())} ${p(now.getHours())}.${p(now.getMinutes())}.${p(now.getSeconds())}`;
  return `Drawing ${stamp}.${ext}`;
}

export function displayName(name) {
  return name.replace(/\.excalidraw(\.md)?$/i, "");
}
