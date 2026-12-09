// books: a Calibre-Web library and an e-ink EPUB reader (foliate-js), with highlights
// saved to the library. See ../README.md. Talks to the Android shell through
// window.Android (writes) and /api/* (reads, served by MainActivity).
import './foliate/view.js'
import { Overlayer } from './foliate/overlayer.js'
import * as CFI from './foliate/epubcfi.js'

const $ = s => document.querySelector(s)
const A = window.Android
// Not a top-level await: the build lowers the code for older WebViews, which lack it.
const config = fetch('config.json').then(r => r.ok ? r.json() : {}).catch(() => ({}))

// ---- small helpers ----

const pref = (k, d) => { try { return JSON.parse(localStorage.getItem(k)) ?? d } catch { return d } }
const setPref = (k, v) => { try { localStorage.setItem(k, JSON.stringify(v)) } catch {} }
const esc = s => String(s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c])
const pct = f => f == null ? '' : `${Math.round(f * 100)}%`
const el = (tag, cls, text) => { const e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e }

async function getJSON(url, ms = 30000) {
  const ctl = new AbortController()
  const timer = setTimeout(() => ctl.abort(), ms)
  try {
    const r = await fetch(url, { signal: ctl.signal })
    if (!r.ok) throw new Error((await r.text()) || `HTTP ${r.status}`)
    return await r.json()
  } finally { clearTimeout(timer) }
}

function busy(text) {
  $('#busy').textContent = text || ''
  $('#busy').hidden = !text
}

function show(id) {
  for (const s of ['signin', 'library', 'reader']) $('#' + s).hidden = s !== id
}

// ---- sign in ----

function showSignIn() {
  show('signin')
  const f = $('#signin-form')
  config.then(c => { if (!f.url.value) f.url.value = c.url || '' })
}

$('#signin-form').addEventListener('submit', e => {
  e.preventDefault()
  const f = e.target
  busy('signing in…')
  // signIn blocks while it talks to the server; let the spinner paint first.
  setTimeout(() => {
    const err = A.signIn(f.url.value, f.user.value, f.pass.value)
    busy(null)
    $('#signin-error').textContent = err
    if (!err) { f.pass.value = ''; showLibrary() }
  }, 50)
})

// ---- library ----

let tab = pref('tab', 'tablet')
let offset = 0
let query = ''

function showLibrary() {
  show('library')
  for (const b of document.querySelectorAll('.tab')) b.classList.toggle('on', b.dataset.tab === tab)
  $('#search').hidden = tab !== 'library'
  $('#grid').replaceChildren()
  $('#more').hidden = true
  if (tab === 'tablet') loadLocal()
  else loadRemote()
}

for (const b of document.querySelectorAll('.tab')) b.addEventListener('click', () => {
  tab = b.dataset.tab
  setPref('tab', tab)
  showLibrary()
})

$('#search').addEventListener('submit', e => {
  e.preventDefault()
  query = e.target.q.value.trim()
  e.target.q.blur()
  showLibrary()
})

$('#more').addEventListener('click', () => loadRemote(true))

$('#account').addEventListener('click', () => {
  if (confirm(`Signed in as ${A.account()}.\n\nSign out?`)) {
    A.signOut()
    showSignIn()
  }
})

async function loadLocal() {
  const status = $('#library-status')
  const list = await getJSON('/api/local')
  status.textContent = list.length ? '' : 'Nothing on the tablet yet. Open a book from the library.'
  $('#grid').replaceChildren(...list.map(o => card(o.book, o)))
}

async function loadRemote(more = false) {
  const status = $('#library-status')
  if (!more) offset = 0
  status.textContent = 'loading…'
  try {
    const q = new URLSearchParams({ offset, limit: 40, sort: 'timestamp', order: 'desc', search: query })
    const r = await getJSON(`/api/books?${q}`)
    $('#grid').append(...r.rows.map(b => card(b)))
    offset += r.rows.length
    $('#more').hidden = offset >= r.total
    status.textContent = query ? `${r.total} found for “${query}”` : `${r.total} books`
  } catch (e) {
    status.textContent = `Can't reach the library: ${e.message}`
  }
}

function card(book, local) {
  const c = el('div', 'book')
  const cover = el('div', 'cover')
  const fallback = () => cover.replaceChildren(el('div', 'fallback', book.title))
  if (book.hasCover !== false) {
    const img = new Image()
    img.loading = 'lazy'
    img.src = `/api/cover/${book.id}`
    img.onerror = fallback
    cover.append(img)
  } else fallback()
  const badge = local ? pct(local.position?.fraction) : book.local ? 'on tablet' : ''
  if (badge) cover.append(el('span', 'badge', badge))
  c.append(cover, el('div', 't', book.title), el('div', 'a', book.authors))
  c.addEventListener('click', () => openBook(book))
  if (local) c.addEventListener('contextmenu', e => {
    e.preventDefault()
    if (confirm(`Remove “${book.title}” from the tablet?\n\nHighlights and position stay saved.`)) {
      A.remove(book.id)
      showLibrary()
    }
  })
  return c
}

// ---- reader ----

let view = null       // <foliate-view>
let st = null         // this book's saved state
let hls = []          // highlights: {cfi, text, note, chapter, fraction, created}
let hasColumn = null  // the server has a Highlights column (null: unknown, offline)
let saveTimer = 0
let selection = null  // {doc, index, range}: finger selection awaiting a choice
let active = null     // highlight whose bar is shown

const type = {
  size: pref('size', 100),
  font: pref('font', 'book'),
  spacing: pref('spacing', 1.5),
  // The sweep needs a fast e-ink waveform; without the vendor control (other tablets)
  // it would smear, so turns default to instant there.
  turn: pref('turn', A.fastEink() ? 'sweep' : 'instant') === 'instant' ? 'instant' : 'sweep',
}

// Page turns sweep: the shell lays a snapshot of the old page over the reader, the page
// turns underneath at once (turnNow), and once the new page is drawn the snapshot is cut
// back from the edge (Sweep.java). Text never moves, which suits e-ink.
let sweepPending = false

async function openBook(b) {
  busy('opening…')
  try {
    st = JSON.parse(A.state(b.id) || '{}')
    st.book = { id: b.id, title: b.title, authors: b.authors, hasCover: b.hasCover !== false }
    hls = st.highlights || []
    busy(b.local || st.position ? 'opening…' : 'downloading…')
    const res = await fetch(`/api/file/${b.id}.epub`)
    if (!res.ok) throw new Error(await res.text())
    const file = new File([await res.blob()], `${b.id}.epub`, { type: 'application/epub+zip' })
    const remote = await getJSON(`/api/remote/${b.id}`, 8000).catch(e => {
      console.warn('remote state unavailable: ' + e.message)
      return null
    })
    mergeRemote(remote)

    show('reader')
    closeOverlays()
    view = document.createElement('foliate-view')
    $('#book').replaceChildren(view)
    attachTouch(view, null, -1) // the page margins, outside the book's iframe
    A.reading(true)
    view.addEventListener('load', onLoad)
    view.addEventListener('relocate', onRelocate)
    view.addEventListener('create-overlay', () => { for (const h of hls) view.addAnnotation({ value: h.cfi }) })
    view.addEventListener('draw-annotation', e => e.detail.draw(Overlayer.highlight, { color: '#999' }))
    await view.open(file)
    const r = view.renderer
    r.setAttribute('flow', 'paginated')
    r.setAttribute('margin', '56px')
    r.setAttribute('gap', '6%')
    r.setAttribute('max-inline-size', '760px')
    r.setAttribute('max-column-count', '1')
    applyType()
    $('#title').textContent = b.title
    buildToc()
    st.opened = Date.now()
    persist(false, false)
    try {
      await view.init({ lastLocation: st.position?.cfi })
    } catch (e) {
      console.warn('cannot restore position: ' + e.message)
      await view.init({})
    }
  } catch (e) {
    console.error(e)
    alert(`Can't open “${b.title}”: ${e.message}`)
    closeBook(false)
  } finally {
    busy(null)
  }
}

/** Takes the server's bookmark and highlights where the tablet has nothing newer. */
function mergeRemote(remote) {
  hasColumn = remote ? remote.column : null
  if (!remote) return
  const id = st.book.id
  const cfi = remote.bookmark
  if (cfi && CFI.isCFI.test(cfi) && cfi !== st.position?.cfi && !A.pending(id, 'position')) {
    st.position = { ...(st.position || {}), cfi }
  }
  if (!hls.length && remote.highlightsHtml && !A.pending(id, 'highlights')) {
    hls = parseColumn(remote.highlightsHtml)
    if (hls.length) persist(false, false)
  }
}

function closeBook(save = true) {
  if (save && view && st) persist(true, false)
  clearTimeout(saveTimer)
  view?.close?.()
  view?.remove()
  A.reading(false)
  view = null
  st = null
  hls = []
  closeOverlays()
  showLibrary()
}

/** Saves state on the tablet; queues the position and/or highlights for upload. */
function persist(position, highlights) {
  if (!st) return
  st.highlights = hls
  st.highlightsHtml = renderColumn(hls)
  A.save(st.book.id, JSON.stringify(st), position, highlights)
}

function onRelocate({ detail: d }) {
  st.position = { cfi: d.cfi, fraction: d.fraction, chapter: d.tocItem?.label || '', at: Date.now() }
  $('#chapter').textContent = d.tocItem?.label || ''
  const loc = d.location ? `${d.location.current + 1} / ${d.location.total}` : ''
  $('#progress').textContent = [loc, pct(d.fraction)].filter(Boolean).join(' · ')
  hideBar()
  // A sweep can start as soon as the new page is laid out; no need to wait for the turn's
  // own settle delay.
  if (sweepPending) { sweepPending = false; afterPaint(() => A.sweepGo()) }
  clearTimeout(saveTimer)
  saveTimer = setTimeout(() => persist(false, false), 1500)
}

function page(dir) {
  if (!view) return
  closeOverlays()
  if (type.turn === 'sweep') A.sweep(dir) // calls app.turnNow(dir)
  else turnNow(dir, false)
}

async function turnNow(dir, sweeping = true) {
  if (!view) return
  const before = view.lastLocation?.cfi
  sweepPending = sweeping
  try {
    await (dir > 0 ? view.next() : view.prev())
  } finally {
    if (sweepPending) {
      sweepPending = false
      if (view?.lastLocation?.cfi === before) A.sweepCancel() // first or last page
      else afterPaint(() => A.sweepGo())
    }
  }
}

/** Runs f once the WebView has painted the current state (two animation frames). */
const afterPaint = f => requestAnimationFrame(() => requestAnimationFrame(f))

// ---- type ----

function applyType() {
  const family = { serif: '"Noto Serif", serif', sans: 'sans-serif' }[type.font]
  view?.renderer.setStyles?.(`
    html { color-scheme: light; font-size: ${type.size}% !important; }
    body { color: #000; background: #fff; }
    ${family ? `body, p, li, div, span, blockquote, dd, h1, h2, h3, h4 { font-family: ${family} !important; }` : ''}
    p, li, blockquote, dd { line-height: ${type.spacing} !important; }
    a:link, a:visited { color: inherit; }
    img { filter: grayscale(1); }
  `)
  $('#size').textContent = `${type.size}%`
  for (const b of document.querySelectorAll('[data-turn]')) b.classList.toggle('on', b.dataset.turn === type.turn)
  for (const b of document.querySelectorAll('[data-font]')) b.classList.toggle('on', b.dataset.font === type.font)
  for (const b of document.querySelectorAll('[data-spacing]')) b.classList.toggle('on', +b.dataset.spacing === type.spacing)
}

for (const b of document.querySelectorAll('[data-size]')) b.addEventListener('click', () => {
  type.size = Math.min(220, Math.max(60, type.size + 10 * +b.dataset.size))
  setPref('size', type.size); applyType()
})
for (const b of document.querySelectorAll('[data-font]')) b.addEventListener('click', () => {
  type.font = b.dataset.font; setPref('font', type.font); applyType()
})
for (const b of document.querySelectorAll('[data-turn]')) b.addEventListener('click', () => {
  type.turn = b.dataset.turn; setPref('turn', type.turn); applyType()
})
for (const b of document.querySelectorAll('[data-spacing]')) b.addEventListener('click', () => {
  type.spacing = +b.dataset.spacing; setPref('spacing', type.spacing); applyType()
})

// ---- menu and panels ----

const panels = ['#menu', '#type', '#contents', '#highlights', '#note-dialog']

function closeOverlays() {
  for (const p of panels) $(p).hidden = true
  hideBar()
}

function anyOverlay() {
  return panels.some(p => !$(p).hidden) || !$('#selbar').hidden
}

function openPanel(id) {
  const wasOpen = !$(id).hidden
  for (const p of panels.slice(1)) $(p).hidden = true
  $(id).hidden = wasOpen
}

$('#close').addEventListener('click', () => closeBook())
$('#type-btn').addEventListener('click', () => openPanel('#type'))
$('#contents-btn').addEventListener('click', () => { openPanel('#contents'); markToc() })
$('#highlights-btn').addEventListener('click', () => { renderHighlights(); openPanel('#highlights') })

function buildToc() {
  const list = $('#toc')
  list.replaceChildren()
  const walk = (items, depth) => {
    for (const item of items || []) {
      const li = el('li', depth ? 'sub' : '', item.label?.trim())
      li.dataset.href = item.href
      li.addEventListener('click', () => { closeOverlays(); view.goTo(item.href).catch(e => console.error(e)) })
      list.append(li)
      if (depth < 2) walk(item.subitems, depth + 1)
    }
  }
  walk(view.book.toc, 0)
}

function markToc() {
  const href = view?.lastLocation?.tocItem?.href
  for (const li of $('#toc').children) li.classList.toggle('current', li.dataset.href === href)
}

function renderHighlights() {
  const id = st.book.id
  const waiting = A.pending(id, 'highlights')
  $('#sync-note').textContent = !hls.length ? 'Highlight with the pen, or long-press text with a finger.'
    : hasColumn === false ? 'Saved on the tablet. Add a “Highlights” column (long text) to the Calibre library and they upload automatically.'
    : waiting ? 'Saved on the tablet; uploading when the library is reachable.'
    : 'Saved to the library.'
  $('#hl-list').replaceChildren(...hls.map(h => {
    const li = el('li')
    li.append(el('div', 'hl-text', `“${h.text}”`))
    if (h.note) li.append(el('div', 'hl-note', h.note))
    const meta = el('div', 'hl-meta')
    meta.append(el('span', '', [h.chapter, pct(h.fraction)].filter(Boolean).join(' · ')))
    const note = el('button', '', h.note ? 'edit note' : 'add note')
    note.addEventListener('click', e => { e.stopPropagation(); editNote(h) })
    const del = el('button', '', 'delete')
    del.addEventListener('click', e => { e.stopPropagation(); deleteHighlight(h); renderHighlights() })
    meta.append(note, del)
    li.append(meta)
    li.addEventListener('click', () => { closeOverlays(); view.goTo(h.cfi).catch(e => console.error(e)) })
    return li
  }))
}

// ---- touch: page turns, menu, highlighting ----
//
// foliate's paginator follows the finger while swiping; on e-ink that redraws on every
// move, so its touch handling is replaced (capture-phase listeners stop the events before
// they reach it): a swipe or a tap on the left/right of the page turns it, a tap in the
// middle opens the menu. A pen drag highlights the text under it, like a highlighter; a
// finger long-press selects text natively, with the page's bar (highlight, note) instead
// of the system's copy/share menu.

function onLoad({ detail: { doc, index } }) {
  attachTouch(doc, doc, index)
  let timer = 0
  doc.addEventListener('selectionchange', () => {
    clearTimeout(timer)
    timer = setTimeout(() => onSelection(doc, index), 350)
  })
}

const touchOpts = { capture: true, passive: false }

function attachTouch(target, doc, index) {
  let start = null
  // The WebView leaves Touch.touchType unset for the stylus; the pointer event that
  // precedes each touchstart says what it is.
  let pointer = ''
  target.addEventListener('pointerdown', e => { pointer = e.pointerType }, true)
  target.addEventListener('touchstart', e => {
    e.stopPropagation()
    const t = e.changedTouches[0]
    const pen = t.touchType === 'stylus' || (pointer === 'pen' && e.touches.length === 1)
    start = { x: t.screenX, y: t.screenY, time: e.timeStamp, multi: e.touches.length > 1, pen }
    if (start.pen && doc) { e.preventDefault(); penStart(doc, t) }
  }, touchOpts)
  target.addEventListener('touchmove', e => {
    e.stopPropagation()
    if (e.touches.length > 1) return
    e.preventDefault() // no native panning of the paginated columns
    if (start?.pen && doc) penMove(doc, e.changedTouches[0])
  }, touchOpts)
  target.addEventListener('touchend', e => {
    e.stopPropagation()
    const s = start
    start = null
    if (!s) return
    const t = e.changedTouches[0]
    if (s.pen && doc && penEnd(doc, index)) return
    const dx = t.screenX - s.x, dy = t.screenY - s.y
    if (!s.multi && Math.abs(dx) > 60 && Math.abs(dx) > 1.5 * Math.abs(dy)) {
      if (doc?.getSelection().type !== 'Range') page(dx < 0 ? 1 : -1)
    } else if (!s.multi && Math.hypot(dx, dy) < 20 && e.timeStamp - s.time < 450) {
      tap(t, doc, index)
    }
  }, touchOpts)
}

function tap(t, doc, index) {
  if (doc) {
    if (doc.elementFromPoint(t.clientX, t.clientY)?.closest('a[href]')) return // foliate follows links
    const sel = doc.getSelection()
    if (sel.type === 'Range') { sel.removeAllRanges(); hideBar(); return }
    const h = hitHighlight(index, t.clientX, t.clientY)
    if (h) { showBar('highlight', h, rectOnScreen(doc, rangeOf(index, h))); return }
  }
  if (anyOverlay()) { closeOverlays(); return }
  const fx = t.screenX / window.screen.width
  if (fx < 0.3) page(-1)
  else if (fx > 0.7) page(1)
  else $('#menu').hidden = false
}

function hitHighlight(index, x, y) {
  const c = view.renderer.getContents().find(c => c.index === index)
  const [value] = c?.overlayer?.hitTest({ x, y }) ?? []
  return value ? hls.find(h => h.cfi === value) : null
}

function rangeOf(index, h) {
  const c = view.renderer.getContents().find(c => c.index === index)
  try { return view.resolveCFI(h.cfi).anchor(c.doc) } catch { return null }
}

// pen highlighter

let pen = null

function penStart(doc, t) {
  const r = doc.caretRangeFromPoint?.(t.clientX, t.clientY)
  pen = r ? { anchor: r, range: null, last: 0 } : null
  doc.getSelection().removeAllRanges()
  hideBar()
}

function penMove(doc, t) {
  if (!pen) return
  const now = performance.now()
  if (now - pen.last < 40) return
  pen.last = now
  const r = doc.caretRangeFromPoint?.(t.clientX, t.clientY)
  if (!r) return
  const a = pen.anchor
  const range = doc.createRange()
  if (a.compareBoundaryPoints(Range.START_TO_START, r) <= 0) {
    range.setStart(a.startContainer, a.startOffset); range.setEnd(r.startContainer, r.startOffset)
  } else {
    range.setStart(r.startContainer, r.startOffset); range.setEnd(a.startContainer, a.startOffset)
  }
  pen.range = range
  const sel = doc.getSelection()
  sel.removeAllRanges()
  sel.addRange(range)
}

/** Returns true if the pen stroke made a highlight (false: treat it as a tap). */
function penEnd(doc, index) {
  const p = pen
  pen = null
  doc.getSelection().removeAllRanges()
  if (!p?.range || p.range.collapsed || !p.range.toString().trim()) return false
  snapToWords(p.range)
  addHighlight(index, p.range)
  return true
}

const WORD = /[\p{L}\p{N}'’\-]/u

function snapToWords(range) {
  const s = range.startContainer, e = range.endContainer
  if (s.nodeType === Node.TEXT_NODE) {
    let o = range.startOffset
    while (o > 0 && WORD.test(s.data[o - 1])) o--
    range.setStart(s, o)
  }
  if (e.nodeType === Node.TEXT_NODE) {
    let o = range.endOffset
    while (o < e.data.length && WORD.test(e.data[o])) o++
    range.setEnd(e, o)
  }
}

// finger selection

function onSelection(doc, index) {
  const sel = doc.getSelection()
  if (pen) return
  if (sel.type !== 'Range' || !sel.toString().trim()) {
    if (selection) { selection = null; hideBar() }
    return
  }
  selection = { doc, index, range: sel.getRangeAt(0).cloneRange() }
  showBar('selection', null, rectOnScreen(doc, selection.range))
}

// ---- highlight bar ----

function showBar(mode, h, rect) {
  active = h
  const bar = $('#selbar')
  bar.querySelector('[data-act="highlight"]').hidden = mode !== 'selection'
  bar.querySelector('[data-act="delete"]').hidden = mode !== 'highlight'
  bar.hidden = false
  const box = $('#reader').getBoundingClientRect()
  const w = bar.offsetWidth, hgt = bar.offsetHeight
  let top = rect ? rect.top - box.top - hgt - 16 : 100
  if (top < 12) top = (rect ? rect.bottom - box.top : 100) + 16
  let left = rect ? rect.left - box.left + rect.width / 2 - w / 2 : (box.width - w) / 2
  bar.style.top = `${Math.round(top)}px`
  bar.style.left = `${Math.round(Math.max(12, Math.min(box.width - w - 12, left)))}px`
}

function hideBar() {
  $('#selbar').hidden = true
  active = null
}

$('#selbar').addEventListener('click', async e => {
  const act = e.target.dataset.act
  if (!act) return
  const h = active
  const sel = selection
  hideBar()
  if (act === 'cancel') {
    sel?.doc.getSelection().removeAllRanges()
    selection = null
  } else if (act === 'highlight' || (act === 'note' && sel && !h)) {
    if (!sel) return
    selection = null
    sel.doc.getSelection().removeAllRanges()
    const made = await addHighlight(sel.index, sel.range)
    if (act === 'note') editNote(made)
  } else if (act === 'note' && h) {
    editNote(h)
  } else if (act === 'delete' && h) {
    deleteHighlight(h)
  }
})

/** Screen rectangle (relative to the page) of a range inside a section's iframe. */
function rectOnScreen(doc, range) {
  if (!range) return null
  const r = range.getBoundingClientRect()
  const f = doc.defaultView.frameElement?.getBoundingClientRect() ?? { left: 0, top: 0 }
  return { left: r.left + f.left, top: r.top + f.top, bottom: r.bottom + f.top, width: r.width }
}

// ---- highlights ----

async function addHighlight(index, range) {
  const cfi = view.getCFI(index, range)
  const h = {
    cfi,
    text: range.toString().replace(/\s+/g, ' ').trim(),
    note: '',
    chapter: '',
    fraction: view.lastLocation?.fraction ?? null,
    created: new Date().toISOString(),
  }
  hls.push(h)
  hls.sort((a, b) => CFI.compare(a.cfi, b.cfi))
  const r = await view.addAnnotation({ value: cfi })
  h.chapter = r?.label?.trim() || view.lastLocation?.tocItem?.label?.trim() || ''
  persist(false, true)
  return h
}

function deleteHighlight(h) {
  view.deleteAnnotation({ value: h.cfi })
  hls = hls.filter(x => x !== h)
  persist(false, true)
}

function editNote(h) {
  closeOverlays()
  $('#note-quote').textContent = `“${h.text}”`
  $('#note-text').value = h.note || ''
  $('#note-dialog').hidden = false
  $('#note-dialog').dataset.cfi = h.cfi
  $('#note-text').focus()
}

$('#note-cancel').addEventListener('click', () => { $('#note-text').blur(); closeOverlays() })
$('#note-save').addEventListener('click', () => {
  const h = hls.find(x => x.cfi === $('#note-dialog').dataset.cfi)
  if (h) {
    h.note = $('#note-text').value.trim()
    persist(false, true)
  }
  $('#note-text').blur()
  closeOverlays()
})

// The Highlights column: readable on the book's page in Calibre-Web and in calibre, and
// parseable back (the CFI rides in each heading's <abbr title>, which the server's HTML
// sanitiser keeps).
function renderColumn(list) {
  return list.map(h => {
    const where = [h.chapter, pct(h.fraction)].filter(Boolean).join(' · ') || '¶'
    return `<p><abbr title="${esc(h.cfi)}">${esc(where)}</abbr></p>\n<blockquote>${esc(h.text)}</blockquote>`
      + (h.note ? `\n<p><em>${esc(h.note)}</em></p>` : '')
  }).join('\n')
}

function parseColumn(html) {
  const doc = new DOMParser().parseFromString(`<body>${html}</body>`, 'text/html')
  const out = []
  for (const abbr of doc.querySelectorAll('abbr[title^="epubcfi("]')) {
    const where = abbr.textContent.trim()
    const m = where.match(/^(.*?)(?: · )?(\d+)%$/)
    const h = { cfi: abbr.title, text: '', note: '', chapter: m ? m[1] : where === '¶' ? '' : where,
      fraction: m ? +m[2] / 100 : null, created: '' }
    let n = abbr.closest('p')?.nextElementSibling
    if (n?.tagName === 'BLOCKQUOTE') { h.text = n.textContent.trim(); n = n.nextElementSibling }
    if (n?.tagName === 'P' && n.firstElementChild?.tagName === 'EM' && !n.querySelector('abbr')) h.note = n.textContent.trim()
    out.push(h)
  }
  return out
}

// ---- called by the Android shell ----

window.app = {
  back() {
    if (!$('#reader').hidden) {
      if (anyOverlay()) closeOverlays()
      else closeBook()
      return true
    }
    return false
  },
  page,
  turnNow,
  /** Opens a downloaded book by id (from Ink Home's list). */
  openId(id) {
    if (st?.book?.id === id) { closeOverlays(); return }
    const saved = JSON.parse(A.state(id) || '{}')
    if (!saved.book) return
    if (view) closeBook()
    openBook({ ...saved.book, local: true })
  },
  pause() {
    if (view && st) persist(true, false)
  },
}

if (A.signedIn()) {
  showLibrary()
  const launch = A.takeLaunchBook()
  if (launch) window.app.openId(launch)
} else showSignIn()
