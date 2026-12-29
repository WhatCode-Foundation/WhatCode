## Summary

<!-- Briefly describe what this PR changes and why. -->

## Related issue

<!-- Link any related issue or discussion, e.g. Fixes #123 (or remove if none). -->

## Type of change

- [ ] Bug fix
- [ ] New feature
- [ ] Refactor / cleanup
- [ ] Documentation
- [ ] Plugin API / SDK
- [ ] Build / CI

## How was this tested?

<!-- Describe how you tested your changes (unit tests, device/emulator, Android version, etc.). -->

- [ ] `./gradlew test` passes
- [ ] `./gradlew assembleDebug` succeeds (if app code changed)
- [ ] Tested on a device or emulator (for UI or behavior changes)

## Screenshots / recordings

<!-- If this changes the UI, attach before/after screenshots or a short recording. Otherwise remove this section. -->

## Checklist

- [ ] This pull request targets `nightly`, not `main`
- [ ] My changes stay focused on a single topic
- [ ] New code follows the existing package layout and conventions in `CONTRIBUTING.md`
- [ ] If the plugin API changed, `plugin-sdk/whatcode.d.ts` and `docs/06-plugins/` are updated in the same commit
- [ ] If `js-engine/` changed, `scripts/build-js-engine.sh` was run (its output in `js-engine/prebuilt/` is not committed)
