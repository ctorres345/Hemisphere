# Instrumented tests for `core:fs`

`SafProviderContractTest` runs the shared provider contract against `SafProvider` on a real SAF tree:
the `Documents` folder of the emulator's virtual SD card. Not its root: Android 11+ refuses an SD card
root in the tree picker ("Can't use this folder").

`LegacyRemovableProviderContractTest` runs the same contract against `LegacyRemovableProvider`
(Android 8 to 10: reads by path, changes through SAF). It needs an emulator on API 29 or lower,
skips itself on 30+, and grants the card's whole root (the picker allows it there), plus
`READ_EXTERNAL_STORAGE` through the test's UiAutomation. The set-up below is the same; run it with
`-Pandroid.testInstrumentationRunnerArguments.class=io.github.ctorres345.hemisphere.core.fs.LegacyRemovableProviderContractTest`.

These tests are not part of `./gradlew check` or CI. Run them on an emulator before a change to
`SafProvider`, `ResolverDocumentStore` or the grant code.

## Set-up (once per emulator boot)

1. Boot an emulator (agents: the `emulator-slot` skill gives you its serial, `emulator-55xx` below).
2. Make a virtual SD card and format it as portable storage:

   ```bash
   adb -s emulator-55xx shell sm set-virtual-disk true
   adb -s emulator-55xx shell sm list-disks          # prints e.g. disk:7,8
   adb -s emulator-55xx shell sm partition disk:7,8 public
   adb -s emulator-55xx shell sm list-volumes public # wait until it says "mounted"
   ```

3. Run the suite:

   ```bash
   ANDROID_SERIAL=emulator-55xx ./gradlew :core:fs:connectedDebugAndroidTest \
     -Pandroid.testInstrumentationRunnerArguments.class=io.github.ctorres345.hemisphere.core.fs.SafProviderContractTest
   ```

The first run has no grant yet: `SafTestTree` opens the tree picker on the card through the
test-only `GrantActivity`, opens `Documents` and accepts it with UiAutomator ("Use this folder", then
"Allow"). The
grant is persisted, so later runs on the same emulator skip the picker. Each test works in its own
`hemisphere-test-<uuid>` folder on the card and deletes it afterwards.

If the picker's buttons are not found (another language, another DocumentsUI), accept it by hand
when it shows; the test waits 10 seconds for each step.
