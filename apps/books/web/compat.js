// Polyfills for older Android System WebViews (tablets without Play Store updates; the
// build lowers the syntax to Chrome 69, see scripts/build.sh). A classic script, loaded
// before the modules: zip.js checks for DecompressionStream when it loads.
// Each one is installed only if missing.
(() => {
  const def = (obj, name, value) => {
    if (obj && !(name in obj)) Object.defineProperty(obj, name, { value, writable: true, configurable: true })
  }
  def(self, 'globalThis', self)

  // Object.groupBy (epub.js metadata), Object.fromEntries
  def(Object, 'groupBy', (items, key) => {
    const out = Object.create(null)
    let i = 0
    for (const x of items) {
      const k = key(x, i++)
      ;(out[k] || (out[k] = [])).push(x)
    }
    return out
  })
  def(Object, 'fromEntries', entries => {
    const out = {}
    for (const [k, v] of entries) out[k] = v
    return out
  })

  // Array, String and typed-array methods
  function at(n) {
    n = Math.trunc(n) || 0
    if (n < 0) n += this.length
    return n < 0 || n >= this.length ? undefined : this[n]
  }
  def(Array.prototype, 'at', at)
  def(String.prototype, 'at', at)
  def(Object.getPrototypeOf(Uint8Array.prototype), 'at', at)
  def(Array.prototype, 'findLastIndex', function (f, t) {
    for (let i = this.length - 1; i >= 0; i--) if (f.call(t, this[i], i, this)) return i
    return -1
  })
  def(Array.prototype, 'findLast', function (f, t) {
    const i = this.findLastIndex(f, t)
    return i < 0 ? undefined : this[i]
  })
  def(Array.prototype, 'flat', function (depth = 1) {
    return depth < 1 ? this.slice()
      : this.reduce((a, x) => a.concat(Array.isArray(x) ? x.flat(depth - 1) : [x]), [])
  })
  def(Array.prototype, 'flatMap', function (f, t) { return this.map(f, t).flat() })
  def(String.prototype, 'replaceAll', function (find, rep) {
    if (find instanceof RegExp) return this.replace(find, rep)
    return this.split(String(find)).join(typeof rep === 'function' ? rep(find) : rep)
  })
  def(String.prototype, 'matchAll', function* (re) {
    const r = new RegExp(re, re.flags.includes('g') ? re.flags : re.flags + 'g')
    for (let m; (m = r.exec(this));) { yield m; if (m[0] === '') r.lastIndex++ }
  })

  // DOM
  function replaceChildren(...nodes) {
    while (this.lastChild) this.removeChild(this.lastChild)
    this.append(...nodes)
  }
  for (const c of [Element, Document, DocumentFragment]) def(c.prototype, 'replaceChildren', replaceChildren)

  // WeakRef (view.js keeps the last tapped link): a strong reference is good enough here.
  if (!self.WeakRef) self.WeakRef = class { constructor(x) { this.x = x } deref() { return this.x } }

  // DecompressionStream('deflate-raw') reads EPUB (zip) entries; Chrome only has it from
  // 103. The fallback buffers an entry and inflates it with foliate's fflate, which only
  // exports zlib inflate: a raw stream becomes a zlib one with a 2-byte header and a
  // 4-byte trailer (unzlibSync skips the trailer and doesn't check the Adler-32 sum).
  let native = false
  try { new DecompressionStream('deflate-raw'); native = true } catch {}
  if (!native && self.TransformStream) {
    const Native = self.DecompressionStream
    let fflate
    self.DecompressionStream = class {
      constructor(format) {
        if (format !== 'deflate-raw') {
          if (Native) return new Native(format)
          throw new TypeError(`unsupported format: ${format}`)
        }
        const chunks = []
        const t = new TransformStream({
          transform(chunk) { chunks.push(new Uint8Array(chunk)) },
          async flush(ctl) {
            fflate = fflate || await import('./foliate/vendor/fflate.js')
            let n = 6
            for (const c of chunks) n += c.length
            const z = new Uint8Array(n)
            z[0] = 0x78; z[1] = 0x9c
            let o = 2
            for (const c of chunks) { z.set(c, o); o += c.length }
            ctl.enqueue(fflate.unzlibSync(z))
          },
        })
        this.readable = t.readable
        this.writable = t.writable
      }
    }
  }

  // If the app can't start (a WebView too old even for this), say so instead of a blank
  // page. app.js sets window.app once it has run.
  const fail = why => {
    if (window.app || document.getElementById('compat-error')) return
    const p = document.createElement('pre')
    p.id = 'compat-error'
    p.style.cssText = 'white-space:pre-wrap;padding:32px;font:16px monospace'
    p.textContent = `books couldn't start in this tablet's WebView.\n\n${why}\n\n${navigator.userAgent}`
    document.body.prepend(p)
  }
  addEventListener('error', e => setTimeout(() => fail(`${e.message} (${e.filename}:${e.lineno})`)))
  addEventListener('load', () => setTimeout(() => fail('the page script did not run'), 8000))
})()
