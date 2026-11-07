#!/usr/bin/env python3
"""TUI skin for Viwoods Files (com.wisky.viwoods.files). usage: tui.py DECODED_DIR

Modelled on Flea, Omarchy's file manager: no boxes. A slim one-line bar with
a hairline under it, the breadcrumb path in regular weight, dense list rows
with hairline separators, borderless grid tiles with the name underneath,
small monospace text, thin square popups. The grid keeps the app's five
columns (fixed in code).

Strings: only the app's own `viwoods_files_*` UI strings are lowercased.
`transfer_*` and cloud-drive strings are left alone: app-type names such as
"Paper" and default directory names travel in transfer records and may name
export or cloud folders.
"""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1] / 'lib'))
from tuilib import dimens, edit, init, layouts_sub, lower_strings, square_corners, stroke, view  # noqa: E402

init(sys.argv[1])
L = 'layout/'
M = L + 'activity_viwoodsfiles_main.xml'
HAIRLINE = '1.0dp'

dimens({
    # Slim chrome: tab bar and the refresh / sort / breadcrumb row.
    'viwoods_files_indicator_height': '42.0dp',
    'viwoods_files_line_width_08': HAIRLINE,                 # the rule under the tab bar
    'viwoods_files_fragment_title_height': '36.0dp',
    'viwoods_files_fragment_title_margin_bottom': '0.0dp',
    # Grid: borderless tiles, no empty height. Five columns of ~175dp.
    'viwoods_files_fragment_grid_folder_item_height': '100.0dp',
    'viwoods_files_fragment_grid_folder_item_img_content_height': '64.0dp',
    'viwoods_files_fragment_grid_folder_item_img_content_width': '150.0dp',
    'viwoods_files_fragment_grid_folder_item_name_height': '36.0dp',
    'viwoods_files_fragment_grid_folder_item_name_margin_top': '2.0dp',
    # List: dense rows, small icon, small type.
    'viwoods_files_fragment_list_file_item_folder_img_width': '24.0dp',   # also the grid icon
    'viwoods_files_fragment_list_file_item_folder_img_height': '28.0dp',
    'viwoods_files_fragment_list_file_item_folder_margin_start': '6.0dp',
    'viwoods_files_fragment_list_file_item_file_img_margin_start': '6.0dp',
    'viwoods_files_fragment_list_file_item_folder_name_margin': '8.0dp',
    'viwoods_files_fragment_list_file_item_file_name_margin': '8.0dp',
    'viwoods_files_fragment_list_file_item_file_name_margin_top': '2.0dp',
    'viwoods_files_fragment_list_file_item_file_size_margin_top': '0.0dp',
    'viwoods_files_fragment_list_file_item_file_update_time_margin_top': '4.0dp',
    'viwoods_files_fragment_list_file_item_file_update_time_margin_end': '10.0dp',
    'viwoods_files_fragment_list_file_item_folder_file_num_margin_end': '10.0dp',
    'viwoods_files_fragment_list_file_item_folder_name_txt_size': '13.0sp',
    'viwoods_files_fragment_list_file_item_folder_file_num_txt_size': '11.0sp',
})
view(L + 'item_viwoodsfiles_file_list.xml', None, android__layout_height='38.0dp')
# Folder rows (all lists use this for folders): one dense line with a small icon.
view(L + 'item_viwoodsfiles_folder_list.xml', None, android__layout_height='34.0dp')
edit(L + 'item_viwoodsfiles_folder_list.xml', lambda s: s.replace('"@dimen/gwm_dp_28"', '"20.0dp"'))

# Breadcrumb path in regular weight, like Flea's path bar.
F = L + 'fragment_viwoodsfiles_local.xml'
for crumb in ['breadcrumbText_root', 'breadcrumbText']:
    view(F, crumb, android__textStyle='normal', android__textSize='13.0sp')

# Borderless grid tiles: the icon and name float, as in Flea's grid.
for name in ['viwoodsfiles_shape_grid_folder_stroke_bg_normal']:
    stroke(name, '0.0dp')

# Popups and dialogs: thin, square.
print('files: squared', square_corners(('viwoodsfiles_', 'base_background_corner2')), 'drawables')
for name in ['viwoodsfiles_shape_pop_rank_stroke_bg', 'viwoodsfiles_shape_pop_select_format_stroke_bg',
             'viwoodsfiles_shape_loading_stroke_bg']:  # _stroke_bg_1 is already 1dp
    stroke(name, HAIRLINE)
layouts_sub(r'app:dashGap="[^"]*"', 'app:dashGap="0.0dp"')   # dotted rules -> solid

lower_strings(('viwoods_files_',), folders=('values', 'values-en-rUS', 'values-en-rGB'))
