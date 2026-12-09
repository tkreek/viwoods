ROOT := $(abspath $(dir $(lastword $(MAKEFILE_LIST))))
export VIWOODS_RE ?= $(ROOT)/local/reader
export VIWOODS_TOOLS ?= $(VIWOODS_RE)/tools
export SETTINGS_APK ?= $(ROOT)/local/launcher/original/com.wisky.setting.se01.apk

.PHONY: help home books reader reader-lab inkdraw ink-sample skin paper files settings check
help:
	@printf '%s\n' 'make home        Build Ink Home' 'make books       Build books (Calibre-Web reader)' 'make reader      Build the patched stock reader' 'make reader-lab  Build the isolated reader clone' 'make inkdraw     Build Excalidraw for e-ink' 'make ink-sample  Build the native ink SDK sample' 'make skin        Build the system skin (font, boot/sleep screens)' 'make paper       Build the TUI-skinned Paper app' 'make files       Build the TUI-skinned Viwoods Files app' 'make settings    Build Viwoods Settings with the pixel-art system wallpapers' 'make check       Check source syntax and repository layout'
home:
	bash "$(ROOT)/apps/home/scripts/build.sh"
books:
	bash "$(ROOT)/apps/books/scripts/build.sh"
reader:
	bash "$(ROOT)/apps/reader/scripts/build.sh" --stock
reader-lab:
	bash "$(ROOT)/apps/reader/scripts/build.sh"
inkdraw:
	bash "$(ROOT)/apps/inkdraw/scripts/build-app.sh"
ink-sample:
	bash "$(ROOT)/apps/inkdraw/scripts/build-ink-sample.sh"
skin:
	bash "$(ROOT)/apps/skin/scripts/build.sh"
paper:
	bash "$(ROOT)/apps/tui/lib/build.sh" paper
files:
	bash "$(ROOT)/apps/tui/lib/build.sh" files
settings:
	bash "$(ROOT)/apps/tui/lib/build.sh" settings
check:
	python3 "$(ROOT)/scripts/check.py"
