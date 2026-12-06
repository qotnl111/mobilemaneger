# v1.27 build handoff

Source commit: 7bbb4500bacb83dfe62bc20af30594e839c3be40

UI changes: horizontal cards retained as default; persistent list/grid modes, completion filters, stamina/streak sorting, daily progress, past update dates hidden on cards. Existing completion logic reused.

## Build
- Use feature/v1.27-ui, not main.
- Follow existing README and build.sh toolchain. Preserve signing identity and package name.
- For test build set versionCode 28 and versionName 1.27 in build.sh. Do not publish version.json or replace main APK until approved.
- Compile and report errors; verify signing certificate against existing APK before installing over v1.26.

## Regression checks
- Upgrade without uninstalling; verify saved records, settings, favorites, stamina and sync.
- Test all three views, persistence after restart, filters, sorting, empty lists, edit/remove, launch, manual completion and undo.
- Check small screen and unfolded layout; verify detail selection and scrolling with 17 games.
- Check unknown stamina and expired update dates; verify widget and notifications.
- Report build/test results and provide test APK separately. Do not merge main without approval.

Status: source committed; compilation and device tests not performed. Foldable split-pane layout not implemented.
