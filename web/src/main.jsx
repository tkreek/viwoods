import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import { Excalidraw, serializeAsJSON } from "@excalidraw/excalidraw";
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

  const save = useCallback((elements, appState, files) => {
    clearTimeout(timer.current);
    timer.current = setTimeout(() => {
      const json = serializeAsJSON(elements, appState, files, "local");
      if (native) native.save(json);
      else localStorage.setItem("scene", json);
    }, SAVE_DELAY_MS);
  }, []);

  useEffect(() => {
    if (!ready) return;
    window.inkBridge = { api: api.current };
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

createRoot(document.getElementById("root")).render(<App />);
