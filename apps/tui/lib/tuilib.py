"""Shared helpers for the TUI skins: resource edits on an `apktool d -s` tree.

The look: Omarchy-style tiled panes. Square corners, solid 2dp black frames
with gaps between panes, solid rules instead of dotted ones, monospace text
(the system font is iA Writer Mono S) and lowercase labels. The display is
black and white, so this is about shape, not colour.

Every helper fails the build if its target is missing or unchanged, so a
vendor update that moves things around cannot silently produce a half skin.
"""
import pathlib
import re
import sys

ANDROID = 'xmlns:android="http://schemas.android.com/apk/res/android"'
FRAME = '2.0dp'   # pane border
GAP_DP = 6
GAP = f'{GAP_DP}.0dp'  # space between panes, like a tiling window manager (kept tight)

res = None  # set by init()


def init(decoded_dir):
    global res
    res = pathlib.Path(decoded_dir) / 'res'
    if not res.is_dir():
        sys.exit(f'tuilib: no res/ in {decoded_dir}')
    # Shared shapes: a pane frame and a thin box.
    drawable('tui_box', f'''<shape android:shape="rectangle" {ANDROID}>
    <solid android:color="@android:color/white" />
    <stroke android:width="{FRAME}" android:color="@android:color/black" />
</shape>
''')
    drawable('tui_box_thin', f'''<shape android:shape="rectangle" {ANDROID}>
    <solid android:color="@android:color/white" />
    <stroke android:width="1.0dp" android:color="@android:color/black" />
</shape>
''')


def fail(msg):
    sys.exit(f'tui: {msg}')


def read(path):
    return (res / path).read_text(encoding='utf-8')


def write(path, text):
    (res / path).write_text(text, encoding='utf-8')


def edit(path, fn):
    s = read(path)
    t = fn(s)
    if t == s:
        fail(f'no change in {path}')
    write(path, t)


def drawable(name, body):
    write(f'drawable/{name}.xml', '<?xml version="1.0" encoding="utf-8"?>\n' + body)


def tag_with_id(s, view_id):
    """Span of the start tag carrying android:id="@id/view_id" (must be unique)."""
    spans = [m.span() for m in re.finditer(r'<[A-Za-z][^<>]*?android:id="@id/%s"[^<>]*>' % re.escape(view_id), s)]
    if len(spans) != 1:
        fail(f'expected one tag with id {view_id}, found {len(spans)}')
    return spans[0]


def root_tag(s):
    return re.search(r'<(?![?!])[A-Za-z][^<>]*>', s).span()


def set_attrs(tag, attrs):
    """Set, replace (or with None, remove) attributes in one start tag."""
    for name, value in attrs.items():
        pat = re.compile(r'\s%s="[^"]*"' % re.escape(name))
        if value is None:
            tag = pat.sub('', tag)
        elif pat.search(tag):
            tag = pat.sub(f' {name}="{value}"', tag)
        else:
            end = len(tag) - (2 if tag.endswith('/>') else 1)
            tag = f'{tag[:end]} {name}="{value}"{tag[end:]}'
    return tag


def view(path, view_id, **attrs):
    """Edit one view's attributes (view_id None = layout root); '__' stands for ':'."""
    attrs = {k.replace('__', ':'): v for k, v in attrs.items()}

    def fn(s):
        a, b = root_tag(s) if view_id is None else tag_with_id(s, view_id)
        return s[:a] + set_attrs(s[a:b], attrs) + s[b:]
    edit(path, fn)


FRAME_VIEW = ('<View android:background="@drawable/{shape}" android:layout_width="0.0dp" '
              'android:layout_height="0.0dp" app:layout_constraintStart_toStartOf="parent" '
              'app:layout_constraintEnd_toEndOf="parent" app:layout_constraintTop_toTopOf="parent" '
              'app:layout_constraintBottom_toBottomOf="parent" />')


def behind(path, shape='tui_box_thin'):
    """Frame a ConstraintLayout item whose own background the app paints in code:
    a full-size frame view inserted as the first (bottom-most) child."""
    def fn(s):
        a, b = root_tag(s)
        if 'ConstraintLayout' not in s[a:b]:
            fail(f'{path}: behind() needs a ConstraintLayout root')
        return s[:b] + '\n    ' + FRAME_VIEW.format(shape=shape) + s[b:]
    edit(path, fn)


def square_corners(prefixes):
    """Zero every <corners> radius in drawables whose names start with prefixes."""
    n = 0
    for f in sorted((res / 'drawable').glob('*.xml')):
        if not f.name.startswith(prefixes):
            continue
        s = f.read_text(encoding='utf-8')
        t = re.sub(r'(<corners\b[^>]*?android:(?:radius|topLeftRadius|topRightRadius|bottomLeftRadius|bottomRightRadius))="[^"]*"',
                   r'\1="0.0dp"', s)
        t = re.sub(r'(<corners\b[^>]*?android:(?:topLeftRadius|topRightRadius|bottomLeftRadius|bottomRightRadius))="[^"]*"',
                   r'\1="0.0dp"', t)
        if t != s:
            f.write_text(t, encoding='utf-8')
            n += 1
    return n


def square_dimens(names):
    pat = '|'.join(re.escape(n) for n in names)
    edit('values/dimens.xml', lambda s: re.sub(r'(<dimen name="(%s)">)[^<]+' % pat, r'\g<1>0.0dp', s))


def stroke(name, width=FRAME):
    edit(f'drawable/{name}.xml', lambda s: re.sub(r'(<stroke\b[^>]*?android:width=")[^"]*"', rf'\g<1>{width}"', s))


def solid(name):
    """Dashed/dotted shape line -> solid."""
    edit(f'drawable/{name}.xml', lambda s: re.sub(r'\s+android:dash(Width|Gap)="[^"]*"', '', s))


def layouts_sub(pattern, repl):
    for f in sorted((res / 'layout').glob('*.xml')):
        s = f.read_text(encoding='utf-8')
        t = re.sub(pattern, repl, s)
        if t != s:
            f.write_text(t, encoding='utf-8')


# Lowercase labels. Formats, date patterns, URLs, keys and markup are left alone.
# Each app's tui.py must check that its code only compares strings with the
# same resource read at runtime (so lowercasing keeps comparisons consistent).
UNSAFE = re.compile(r'%|\{|://|yyyy|\bMM\b|\bdd\b|\bHH\b|HH:mm|MM/dd|dd/MM|<|&')
UNSAFE_NAME = re.compile(r'format|pattern|url|key|_id$|json|regex')


def lower_strings(prefixes, folders=('values', 'values-en')):
    def fn(m):
        name, text = m.group(1), m.group(2)
        if not name.startswith(prefixes) or UNSAFE_NAME.search(name) or UNSAFE.search(text):
            return m.group(0)
        return f'<string name="{name}">{text.lower()}</string>'
    for values in folders:
        if (res / values / 'strings.xml').exists():
            edit(f'{values}/strings.xml',
                 lambda s: re.sub(r'<string name="([A-Za-z0-9_]+)">([^<]*)</string>', fn, s))


def dimens(values):
    """Set dimens in values/dimens.xml: {name: '12.0dp'}; every name must exist."""
    def fn(s):
        for name, value in values.items():
            s, n = re.subn(r'(<dimen name="%s">)[^<]+' % re.escape(name), rf'\g<1>{value}', s)
            if n != 1:
                fail(f'dimen {name} not found')
        return s
    edit('values/dimens.xml', fn)
