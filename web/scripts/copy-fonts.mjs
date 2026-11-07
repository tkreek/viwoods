// Excalidraw fetches its fonts from a CDN unless EXCALIDRAW_ASSET_PATH points at a local copy.
import { cpSync, existsSync } from "node:fs";
const candidates = [
  "node_modules/@excalidraw/excalidraw/dist/prod/fonts",
  "node_modules/@excalidraw/excalidraw/dist/fonts",
];
const src = candidates.find((p) => existsSync(p));
if (!src) throw new Error("Excalidraw fonts not found in " + candidates.join(", "));
cpSync(src, "dist/fonts", { recursive: true });
console.log("copied fonts from", src);
