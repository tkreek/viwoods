#!/usr/bin/env python3
"""TUI skin for Paper (com.wisky.notewriter). usage: tui.py DECODED_DIR

The writing canvas, page templates, thumbnails, pen colours and the editor's
tool-column geometry (the page lays out against it) are untouched.
"""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1] / 'lib'))
from tuilib import (ANDROID, FRAME, GAP, GAP_DP, behind, drawable, init, layouts_sub, lower_strings,  # noqa: E402
                    solid, square_corners, square_dimens, stroke, view)

init(sys.argv[1])
L = 'layout/'

# Square corners: the shared radius dimensions, every own shape, rounded images.
square_dimens(['wisky_component_default_radius', 'wisky_template_radius', 'lib_note_writer_dialog_corners_radius'])
print('paper: squared', square_corners(('wisky_', 'wiksy_', 'lib_note_writer_', 'utils_toast_bg',
                                        'libbase_bg_default_toast')), 'drawables')
layouts_sub(r'app:riv_corner_radius="[^"]*"', 'app:riv_corner_radius="0.0dp"')

# Library: top bar, side rail and content as framed tiles with gaps.
view(L + 'wisky_component_include_main_toolbar2.xml', None,
     android__background='@drawable/tui_box', android__layout_margin=GAP)
view(L + 'wisky_component_include_main_toolbar2.xml', 'line', android__background='@android:color/transparent')
view(L + 'wisky_note_manager_activity_sidebar_note_manager.xml', 'fragment_container_view',
     android__layout_marginTop=f'{62 + 2 * GAP_DP}.0dp')  # toolbar2_height + 2 * GAP
S = L + 'wisky_note_manager_fragment_sidebar_note.xml'
view(S, 'sidebar', android__background='@drawable/tui_box', android__padding=FRAME,
     android__layout_height='0.0dp', app__layout_constraintBottom_toBottomOf='parent',
     android__layout_marginStart=GAP, android__layout_marginBottom=GAP)
view(S, 'line', android__background='@android:color/transparent')
view(S, 'root_refresh_container', android__background='@drawable/tui_box', android__padding='4.0dp',
     android__layout_marginStart=GAP, android__layout_marginEnd=GAP, android__layout_marginBottom=GAP,
     app__layout_goneMarginStart=GAP, app__layout_goneMarginTop='0.0dp')

# Note cards: solid square frame around the page preview; regular-weight title.
for item in ['wisky_component_item_grid_note_side.xml', 'wisky_component_item_grid_note.xml']:
    view(L + item, 'iv_preview', app__riv_border_width=FRAME)
    view(L + item, 'tv_note_name', android__textStyle='normal')

# Folders: boxed labels (the adapter paints the item background itself).
behind(L + 'wisky_component_item_folder_concise.xml')
view(L + 'wisky_component_item_folder_concise.xml', None, android__paddingEnd='6.0dp',
     android__layout_marginEnd=GAP)

# Lowercase labels. Checked: the code compares strings only with the same
# resource read at runtime; pen settings are keyed by enum names.
lower_strings(('wisky_', 'wiksy_', 'lib_note_writer_'))

# Rules: solid, not dotted.
for name in ['wisky_component_bg_dotted_line', 'wisky_api_bg_dotted_line',
             'wisky_component_bg_imagebox_border', 'wisky_component_bg_inputbox']:
    solid(name)
drawable('wisky_component_v_dotted_line', f'''<shape android:shape="rectangle" {ANDROID}>
    <solid android:color="@android:color/black" />
</shape>
''')

# Editor: the tool column is a framed pane; the page indicator a boxed status line.
T = L + 'wisky_component_include_notetaking_toolbar.xml'
view(T, 'v_toolbar', android__background='@drawable/tui_box')
view(T, 'dismiss', android__background='@drawable/tui_box')
view(T, 'll_page', android__background='@drawable/tui_box', android__paddingStart='8.0dp',
     android__paddingEnd='8.0dp', android__paddingTop='4.0dp', android__paddingBottom='4.0dp',
     android__layout_marginEnd=GAP, android__layout_marginBottom=GAP)

# Dialog and popup frames at pane weight (stroke_rect_bg is the popups' foreground).
for name in ['wisky_component_bg_dialog', 'wisky_api_dialog_bg', 'wisky_component_stroke_rect_bg']:
    stroke(name)
