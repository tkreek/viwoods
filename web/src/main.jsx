import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import {
  CaptureUpdateAction,
  Excalidraw,
  restoreElements,
  serializeAsJSON,
  viewportCoordsToSceneCoords,
} from "@excalidraw/excalidraw";
import "@excalidraw/excalidraw/index.css";
import "./eink.css";

// window.Android is injected by the native app (Bridge.java). In a desktop browser it is
// absent and the scene is kept in localStorage instead, which is handy for development.
const native = window.Android;
const SAVE_DELAY_MS = 800;

function loadScene() {
  try {
    const json = native ? native.load() : localStorage.getItem("scene");
    return json ? JSON.parse(json) : null;
  } catch (e) {
    console.warn("could not load scene", e);
    return null;
  }
}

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

function App() {
  const initial = useMemo(() => {
    const scene = loadScene();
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
      },
      scrollToContent: true,
    };
  }, []);

  const api = useRef(null);
  const timer = useRef(null);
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

  const save = useCallback((elements, appState, files) => {
    if (appState.contextMenu && !contextMenuAllowed()) {
      setTimeout(() => api.current?.updateScene({ appState: { contextMenu: null } }), 0);
    }
    syncNative(elements, appState);
    clearTimeout(timer.current);
    timer.current = setTimeout(() => {
      const json = serializeAsJSON(elements, appState, files, "local");
      if (native) native.save(json);
      else localStorage.setItem("scene", json);
    }, SAVE_DELAY_MS);
  }, []);

  useEffect(() => {
    if (!ready) return;
    window.inkBridge = {
      api: api.current,
      // Called by the app when the handwriting keyboard closes: commit the text being edited.
      openContextMenu,
      finishText: () => {
        if (editingText()) document.activeElement.blur();
      },
      commitStroke: (points) => commitStroke(api.current, points),
    };
    window.addEventListener("resize", () =>
      syncNative(api.current.getSceneElements(), api.current.getAppState()),
    );
    if (native) native.ready();
  }, [ready]);

  return (
    <Excalidraw
      excalidrawAPI={(a) => {
        api.current = a;
        setReady(true);
      }}
      initialData={initial}
      onChange={save}
      theme="light"
      handleKeyboardGlobally={false}
      UIOptions={{
        canvasActions: { toggleTheme: false, changeViewBackgroundColor: false },
      }}
    />
  );
}

installHandwritingGuard();
installTapPolicy();
createRoot(document.getElementById("root")).render(<App />);
