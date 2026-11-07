import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import {
  CaptureUpdateAction,
  Excalidraw,
  getSceneVersion,
  restoreElements,
  serializeAsJSON,
  viewportCoordsToSceneCoords,
} from "@excalidraw/excalidraw";
import "@excalidraw/excalidraw/index.css";
import "./eink.css";
import { displayName, newDrawingName, parseDrawing, serializeDrawing } from "./obsidian.js";

// window.Android is injected by the native app (Bridge.java). In a desktop browser it is
// absent and the scene is kept in localStorage instead, which is handy for development.
const native = window.Android;
const SAVE_DELAY_MS = 800;

// ---- fast ink (native overlay draws pen strokes; we turn them into freedraw elements) ----

// Excalidraw renders freedraw with perfect-freehand at size = strokeWidth * 4.25 (thinned);
// this is the apparent line width per unit of strokeWidth, used for the native preview.
const FREEDRAW_WIDTH_FACTOR = 2.2;
const UI_SELECTORS = [
  ".layer-ui__wrapper button",
  ".layer-ui__wrapper input",
  ".layer-ui__wrapper label",
  ".layer-ui__wrapper .Island",
  ".layer-ui__wrapper .dropdown-menu",
  ".popover",
  ".Modal",
  ".excalidraw-modal-container",
].join(",");

function uiRects() {
  const out = [];
  for (const el of document.querySelectorAll(UI_SELECTORS)) {
    if (el.closest(".ink-hide-props .App-menu__left")) continue;  // hidden panel: canvas for ink
    const r = el.getBoundingClientRect();
    if (r.width > 0 && r.height > 0) out.push(r.left, r.top, r.right, r.bottom);
  }
  return out;
}

// ---- handwriting keyboard (Viwoods smart IME) ----
// The vendor IME captures pen strokes anywhere on screen while a text field is focused. But the
// same pen touches also reach the page, and Excalidraw treats a pointerdown outside its text
// editor as "click elsewhere": it ends editing, the IME closes and the handwriting is lost.
// So while a text element is being edited, every touch outside the editor and outside the UI is
// swallowed before Excalidraw sees it: the pen (handwriting goes to the IME) and also fingers,
// because the writing hand rests on the screen. To finish: tap the toolbar/a panel, or close the
// keyboard (the app then calls window.inkBridge.finishText()).
const PEN_EVENTS = ["pointerdown", "pointermove", "pointerup", "pointercancel", "mousedown", "mouseup", "click", "dblclick", "touchstart", "touchmove", "touchend"];

function editingText() {
  const el = document.activeElement;
  return !!el && el.classList.contains("excalidraw-wysiwyg");
}

function installHandwritingGuard() {
  for (const type of PEN_EVENTS) {
    window.addEventListener(
      type,
      (e) => {
        if (!editingText()) return;
        const target = e.target instanceof Element ? e.target : null;
        if (target && (target.closest(".excalidraw-wysiwyg") || target.closest(UI_SELECTORS))) return;
        e.stopPropagation();
        e.stopImmediatePropagation();
        if (e.cancelable) e.preventDefault();
      },
      { capture: true, passive: false },
    );
  }
}

// ---- double-tap -> text, context menu only from the stylus side button ----
// On the Viwoods the pen reaches the page as a *touch* pointer, and the second tap of a
// double-tap often loses its pointerup, so Excalidraw's touch long-press timer opens the
// context menu instead of text editing. Fixes:
//  - a second quick tap near the first is turned into a dblclick (Excalidraw: edit text in the
//    shape / create text) and the rest of that gesture is kept from Excalidraw;
//  - any context menu Excalidraw opens by itself is closed again (see onChange); the menu only
//    opens through inkBridge.openContextMenu(), which the app calls for the stylus side button.
const DOUBLE_TAP_MS = 450;
const DOUBLE_TAP_PX = 40;
let menuAllowedUntil = 0;
let lastTap = { t: 0, x: 0, y: 0 };
let downAt = null;
let suppressGesture = false;

// Recent input, for debugging on the device: window.__inputLog (last 200 events).
const inputLog = (window.__inputLog = []);
function logInput(e) {
  inputLog.push([Math.round(performance.now()), e.type, e.pointerType || "", e.button ?? "", e.buttons ?? "", e.target?.className?.toString().slice(0, 30) || e.target?.tagName || ""]);
  if (inputLog.length > 200) inputLog.shift();
}

function onCanvas(e) {
  return e.target instanceof Element && e.target.classList.contains("interactive");
}

function swallow(e) {
  e.stopPropagation();
  e.stopImmediatePropagation();
  if (e.cancelable) e.preventDefault();
}

function installTapPolicy() {
  for (const t of ["pointerdown", "pointerup", "contextmenu", "dblclick", "click"]) {
    window.addEventListener(t, logInput, { capture: true });
  }
  window.addEventListener(
    "pointerdown",
    (e) => {
      if (!e.isPrimary || !onCanvas(e) || editingText()) return;
      const now = performance.now();
      const quick = now - lastTap.t < DOUBLE_TAP_MS;
      const near = Math.hypot(e.clientX - lastTap.x, e.clientY - lastTap.y) < DOUBLE_TAP_PX;
      if (quick && near) {
        lastTap.t = 0;
        suppressGesture = true;
        swallow(e);
        e.target.dispatchEvent(new MouseEvent("dblclick", {
          bubbles: true, cancelable: true, clientX: e.clientX, clientY: e.clientY, detail: 2,
        }));
        return;
      }
      downAt = { t: now, x: e.clientX, y: e.clientY };
    },
    { capture: true },
  );
  window.addEventListener(
    "pointerup",
    (e) => {
      if (!downAt) return;
      const moved = Math.hypot(e.clientX - downAt.x, e.clientY - downAt.y);
      if (performance.now() - downAt.t < 350 && moved < 12) {
        lastTap = { t: performance.now(), x: e.clientX, y: e.clientY };
      }
      downAt = null;
    },
    { capture: true },
  );
  for (const t of ["pointermove", "pointerup", "pointercancel", "touchstart", "touchmove", "touchend", "mousedown", "mouseup", "click"]) {
    window.addEventListener(
      t,
      (e) => {
        if (!suppressGesture) return;
        swallow(e);
        if (t === "pointerup" || t === "pointercancel" || t === "touchend") {
          setTimeout(() => (suppressGesture = false), 0);
        }
      },
      { capture: true },
    );
  }
  // Safety: never stay suppressed if an up event never arrives.
  setInterval(() => {
    if (suppressGesture && !downAt) suppressGesture = false;
  }, 1500);
  window.addEventListener(
    "contextmenu",
    (e) => {
      if (performance.now() < menuAllowedUntil) return;
      swallow(e);
    },
    { capture: true },
  );
}

function contextMenuAllowed() {
  return performance.now() < menuAllowedUntil;
}

/** Called by the app for a stylus side-button tap (CSS px). */
function openContextMenu(x, y) {
  menuAllowedUntil = performance.now() + 1500;
  const target = document.elementFromPoint(x, y) || document.body;
  target.dispatchEvent(new MouseEvent("contextmenu", {
    bubbles: true, cancelable: true, clientX: x, clientY: y, button: 2, buttons: 2,
  }));
}

function randomId() {
  return Math.random().toString(36).slice(2) + Date.now().toString(36);
}

function commitStroke(api, points) {
  const st = api.getAppState();
  const scene = points.map(([x, y, p]) => {
    const s = viewportCoordsToSceneCoords({ clientX: x, clientY: y }, st);
    return [s.x, s.y, p];
  });
  const [x0, y0] = scene[0];
  const xs = scene.map((p) => p[0]);
  const ys = scene.map((p) => p[1]);
  const el = {
    type: "freedraw",
    id: randomId(),
    x: x0,
    y: y0,
    width: Math.max(...xs) - Math.min(...xs),
    height: Math.max(...ys) - Math.min(...ys),
    points: scene.map(([x, y]) => [x - x0, y - y0]),
    pressures: scene.map((p) => p[2]),
    simulatePressure: false,
    lastCommittedPoint: null,
    strokeColor: st.currentItemStrokeColor,
    backgroundColor: "transparent",
    fillStyle: st.currentItemFillStyle,
    strokeWidth: st.currentItemStrokeWidth,
    strokeStyle: "solid",
    roughness: st.currentItemRoughness,
    opacity: st.currentItemOpacity,
    angle: 0,
    groupIds: [],
    frameId: null,
    roundness: null,
    seed: Math.floor(Math.random() * 2 ** 31),
    version: 1,
    versionNonce: Math.floor(Math.random() * 2 ** 31),
    isDeleted: false,
    boundElements: null,
    updated: Date.now(),
    link: null,
    locked: false,
  };
  const [restored] = restoreElements([el], null);
  api.updateScene({
    elements: [...api.getSceneElementsIncludingDeleted(), restored],
    captureUpdate: CaptureUpdateAction.IMMEDIATELY,
  });
}

// ---- drawings: one Excalidraw editor per file in the Obsidian vault ----

function Editor({ file, onSaved, onChangeFile }) {
  // file: { name, parsed (null for a brand-new file) }
  const initial = useMemo(() => {
    const scene = file.parsed?.scene;
    return {
      elements: scene?.elements ?? [],
      files: scene?.files ?? {},
      appState: {
        ...(scene?.appState ?? {}),
        // E-ink: dark strokes, no fills, pen-first.
        currentItemStrokeColor: scene?.appState?.currentItemStrokeColor ?? "#1e1e1e",
        currentItemBackgroundColor: "transparent",
        viewBackgroundColor: "#ffffff",
        theme: "light",
        collaborators: new Map(),
      },
      scrollToContent: true,
    };
  }, [file]);

  const api = useRef(null);
  const timer = useRef(null);
  const savedVersion = useRef(getSceneVersion(initial.elements));
  const nameRef = useRef(file.name);
  const [ready, setReady] = useState(false);
  const last = useRef({ pen: null, width: null, view: "", rects: "" });
  const rectTimer = useRef(null);

  const syncNative = useCallback((elements, appState) => {
    if (!native) return;
    const dpr = window.devicePixelRatio || 1;
    const pen = appState.activeTool?.type === "freedraw";
    if (pen !== last.current.pen) {
      last.current.pen = pen;
      native.setPenMode(pen);
    }
    const width = appState.currentItemStrokeWidth * FREEDRAW_WIDTH_FACTOR * appState.zoom.value;
    if (width !== last.current.width) {
      last.current.width = width;
      native.setPenWidth(width, dpr);
    }
    const view = `${appState.scrollX},${appState.scrollY},${appState.zoom.value},${elements.length},${appState.openPopup},${appState.openMenu}`;
    if (view !== last.current.view) {
      last.current.view = view;
      native.sceneChanged();
    }
    clearTimeout(rectTimer.current);
    rectTimer.current = setTimeout(() => {
      const rects = JSON.stringify(uiRects());
      if (rects !== last.current.rects) {
        last.current.rects = rects;
        native.setUiRects(rects, dpr);
      }
    }, 150);
  }, []);

  // Write now if the drawing changed since the last save (also used before switching files).
  const flush = useCallback(() => {
    clearTimeout(timer.current);
    const a = api.current;
    if (!a) return;
    const elements = a.getSceneElementsIncludingDeleted();
    const version = getSceneVersion(elements);
    if (version === savedVersion.current) return;
    // Never write an empty scene over a drawing that had content. (Deleting everything by hand
    // still leaves deleted elements in the scene; an empty one means the editor was torn down.)
    if (elements.length === 0 && initial.elements.length > 0) {
      console.warn("refusing to save an empty scene over " + nameRef.current);
      return;
    }
    const json = serializeAsJSON(elements, a.getAppState(), a.getFiles(), "local");
    const text = serializeDrawing(nameRef.current, json, elements, file.parsed);
    if (!native) {
      localStorage.setItem("scene:" + nameRef.current, text);
      savedVersion.current = version;
      return;
    }
    const written = native.writeDrawing(nameRef.current, text);
    if (!written) {
      console.warn("save failed for " + nameRef.current);
      return;
    }
    savedVersion.current = version;
    if (written !== nameRef.current) {
      // The file changed on disk (sync from another device): we saved a conflict copy.
      nameRef.current = written;
      onChangeFile(written);
    }
    onSaved();
  }, [file, initial, onSaved, onChangeFile]);

  const onChange = useCallback((elements, appState) => {
    if (appState.contextMenu && !contextMenuAllowed()) {
      setTimeout(() => api.current?.updateScene({ appState: { contextMenu: null } }), 0);
    }
    syncNative(elements, appState);
    if (getSceneVersion(elements) === savedVersion.current) return;  // opening is not an edit
    clearTimeout(timer.current);
    timer.current = setTimeout(flush, SAVE_DELAY_MS);
  }, [syncNative, flush]);

  useEffect(() => {
    if (!ready) return;
    document.documentElement.classList.toggle("ink-hide-props", localStorage.getItem("ink-hide-props") === "1");
    window.inkBridge = {
      api: api.current,
      flush,
      openContextMenu,
      // Pen side-button click while hovering (from the app): show/hide the properties panel
      // on the left. Remembered across launches; UI rects are re-sent so fast ink covers
      // the area the panel used.
      togglePanel: () => {
        const hidden = document.documentElement.classList.toggle("ink-hide-props");
        localStorage.setItem("ink-hide-props", hidden ? "1" : "");
        requestAnimationFrame(() => syncNative(api.current.getSceneElements(), api.current.getAppState()));
        return hidden;
      },
      // Called by the app when the handwriting keyboard closes: commit the text being edited.
      finishText: () => {
        if (!editingText()) return false;
        document.activeElement.blur();
        return true;
      },
      // A finger tap while writing (from the app, CSS px): finish only if it landed outside
      // the text box, so taps inside it still move the cursor.
      finishTextAt: (x, y) => {
        if (!editingText()) return false;
        const hit = document.elementFromPoint(x, y);
        if (hit && hit.closest(".excalidraw-wysiwyg")) return false;
        document.activeElement.blur();
        return true;
      },
      commitStroke: (points) => commitStroke(api.current, points),
    };
    const onResize = () => syncNative(api.current.getSceneElements(), api.current.getAppState());
    window.addEventListener("resize", onResize);
    const onHide = () => document.visibilityState === "hidden" && flush();
    document.addEventListener("visibilitychange", onHide);
    if (native) native.ready();
    // No save here: by the time this cleanup runs Excalidraw has already cleared its scene.
    // Switching drawings saves first (App.open/createNew call inkBridge.flush()).
    return () => {
      window.removeEventListener("resize", onResize);
      document.removeEventListener("visibilitychange", onHide);
    };
  }, [ready, flush, syncNative]);

  return (
    <Excalidraw
      excalidrawAPI={(a) => {
        api.current = a;
        setReady(true);
      }}
      initialData={initial}
      onChange={onChange}
      theme="light"
      handleKeyboardGlobally={false}
      UIOptions={{
        canvasActions: { toggleTheme: false, changeViewBackgroundColor: false },
      }}
    />
  );
}

let openPicker = () => {};

function DrawingsButton({ name }) {
  return (
    <button className="ink-drawings-button" onClick={() => openPicker()}>
      {displayName(name)} ▾
    </button>
  );
}

function Picker({ current, onOpen, onNew, onClose, onChangeFolder }) {
  const drawings = useMemo(() => (native ? JSON.parse(native.listDrawings()) : []), []);
  return (
    <div className="ink-picker" onClick={onClose}>
      <div className="ink-picker-panel" onClick={(e) => e.stopPropagation()}>
        <div className="ink-picker-title">drawings</div>
        <div className="ink-picker-folder">
          <span>{native ? native.folder() : "browser storage"}</span>
          {native && <button onClick={onChangeFolder}>change folder</button>}
        </div>
        <button className="ink-picker-item ink-picker-new" onClick={onNew}>+ new drawing</button>
        {drawings.map((d) => (
          <button
            key={d.name}
            className={"ink-picker-item" + (d.name === current ? " current" : "")}
            onClick={() => onOpen(d.name)}
          >
            {displayName(d.name)}
          </button>
        ))}
      </div>
    </div>
  );
}

function FolderChooser({ onChosen, onCancel }) {
  const suggestions = useMemo(() => JSON.parse(native.folderSuggestions()), []);
  const [view, setView] = useState(() => JSON.parse(native.browse(native.folder() || "")));
  const go = (path) => setView(JSON.parse(native.browse(path)));
  const choose = (path) => {
    if (native.chooseFolder(path)) onChosen();
    else alert("Can't save drawings in " + path);
  };
  const newFolder = () => {
    const name = prompt("New folder name", "Excalidraw");
    if (name && native.makeFolder(view.path, name)) go(view.path + "/" + name);
  };
  return (
    <div className="ink-message ink-folders">
      <h2>Where should drawings be saved?</h2>
      {suggestions.length > 0 && (
        <>
          <p>Found in your Obsidian vaults (drawings are saved in the Obsidian Excalidraw plugin's format):</p>
          {suggestions.map((s) => (
            <button key={s.path} className="ink-folder-suggestion" onClick={() => choose(s.path)}>
              {s.label}
            </button>
          ))}
          <p>Or pick any folder:</p>
        </>
      )}
      <div className="ink-folder-actions">
        <button onClick={() => choose(view.path)}>use this folder</button>
        <button onClick={newFolder}>+ new folder here</button>
        {onCancel && <button onClick={onCancel}>cancel</button>}
      </div>
      <div className="ink-browser">
        <div className="ink-path">{view.path}</div>
        {view.parent && <button className="ink-folder" onClick={() => go(view.parent)}>‹ up</button>}
        {view.dirs.map((d) => (
          <button key={d} className="ink-folder" onClick={() => go(view.path + "/" + d)}>{d} ›</button>
        ))}
      </div>
    </div>
  );
}

function App() {
  const [access, setAccess] = useState(!native || native.hasVaultAccess());
  const [file, setFile] = useState(null);
  const [picker, setPicker] = useState(false);
  const [error, setError] = useState(null);
  const [hasFolder, setHasFolder] = useState(!native || !!native.folder());
  const [choosingFolder, setChoosingFolder] = useState(false);

  const open = useCallback((name) => {
    window.inkBridge?.flush?.();
    if (!native) {
      const text = localStorage.getItem("scene:" + name);
      setFile({ name, parsed: text ? parseDrawing(name, text) : null, key: name + Date.now() });
      return;
    }
    const text = native.readDrawing(name);
    if (text == null) {
      setError("Could not read " + name);
      return;
    }
    try {
      setFile({ name, parsed: parseDrawing(name, text), key: name + Date.now() });
      setError(null);
    } catch (e) {
      setError(String(e.message || e));
    }
  }, []);

  const createNew = useCallback(() => {
    window.inkBridge?.flush?.();
    const name = newDrawingName(native ? native.newFileExtension() : "excalidraw.md");
    setFile({ name, parsed: null, key: name + Date.now() });
  }, []);

  useEffect(() => {
    openPicker = () => setPicker(true);
  }, []);

  // Pick the starting drawing once we can reach the vault.
  useEffect(() => {
    if (!access || !hasFolder || file) return;
    if (!native) {
      createNew();
      return;
    }
    const last = native.lastDrawing();
    const list = JSON.parse(native.listDrawings());
    if (last) open(last);
    else if (list.length) open(list[0].name);
    else createNew();
  }, [access, hasFolder, file, open, createNew]);

  // After granting "All files access" in Settings, we come back here.
  useEffect(() => {
    if (access) return;
    const check = () => native.hasVaultAccess() && setAccess(true);
    document.addEventListener("visibilitychange", check);
    const t = setInterval(check, 1500);
    return () => {
      document.removeEventListener("visibilitychange", check);
      clearInterval(t);
    };
  }, [access]);

  if (!access) {
    return (
      <div className="ink-message">
        <p>Excalidraw saves drawings as files in a folder you choose, for example your Obsidian vault.</p>
        <p>Android needs to allow this app "All files access" to reach that folder.</p>
        <button onClick={() => native.requestVaultAccess()}>allow access</button>
      </div>
    );
  }
  if (!hasFolder || choosingFolder) {
    return (
      <FolderChooser
        onChosen={() => {
          setChoosingFolder(false);
          setHasFolder(true);
          setFile(null);  // reopen from the new folder
        }}
        onCancel={hasFolder ? () => setChoosingFolder(false) : null}
      />
    );
  }
  if (error) {
    return (
      <div className="ink-message">
        <p>{error}</p>
        <button onClick={() => { setError(null); setPicker(true); }}>choose another drawing</button>
        {picker && <Picker current={null} onOpen={(n) => { setPicker(false); open(n); }} onNew={() => { setPicker(false); createNew(); }} onClose={() => setPicker(false)} />}
      </div>
    );
  }
  if (!file) return null;
  return (
    <>
      <DrawingsButton name={file.name} />
      <Editor
        key={file.key}
        file={file}
        onSaved={() => {}}
        onChangeFile={(name) => setFile((f) => ({ ...f, name }))}
      />
      {picker && (
        <Picker
          current={file.name}
          onOpen={(n) => { setPicker(false); if (n !== file.name) open(n); }}
          onNew={() => { setPicker(false); createNew(); }}
          onClose={() => setPicker(false)}
          onChangeFolder={() => { window.inkBridge?.flush?.(); setPicker(false); setChoosingFolder(true); }}
        />
      )}
    </>
  );
}

installHandwritingGuard();
installTapPolicy();
createRoot(document.getElementById("root")).render(<App />);
