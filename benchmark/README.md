# :benchmark - macrobenchmarks

Measures the app on a real device: cold start to the first frame, cold start to a
settled Home, and the Home rail walk in frames. Nothing here ships; it exists so a
performance change can be compared with the build before it instead of argued
about from logs.

## Run it

A device must be attached (`adb devices`) - a TV box, a Fire TV stick or an
emulator. The benchmark measures the app's `benchmark` build type: a copy of
release (minified, shrunk, not debuggable) signed with the debug key, because the
benchmark rule refuses a debuggable target and a CI-signed release cannot be
installed locally:

```
./gradlew :benchmark:connectedBenchmarkAndroidTest
```

No keystore setup is needed - that variant is debug-signed on purpose. It
installs over the same applicationId as a normal build, so uninstall any release
APK first if the signatures differ.

**No PC?** Dispatch the `Benchmark` workflow (Actions > Benchmark > Run
workflow): it boots the same KVM emulator the baseline capture uses, runs this
task on it, and attaches the result XML. Those are emulator numbers on a shared
runner - use them to compare one build with the next, not to judge the box.

The rail walk is **opt-in**, because a fresh emulator has an empty Home and the
walk measures nothing there (it produced zero frames, which fails the metric
outright):

```
./gradlew :benchmark:connectedBenchmarkAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.kbstream.railWalk=1
```

Run that against a device that is signed in, with rails on screen. The CI job
reports the startup metrics and the startup's frames, which a fresh install
always draws - the `Print the numbers` step in the run log is the table, min /
median / max per metric, straight out of the `*-benchmarkData.json` the artifact
carries (with the Perfetto traces, if a frame needs looking into).

The step under it, `Print the app's side of the start`, medians the app's own
`STARTUP` lines out of the same run's logcat: `mainCreate` (the window from
`Application.onCreate` to the activity), `preComposition`, `setContent`, and
`firstFrame`, all as "since app start". **That split is what makes the headline
readable** - on the 2026-12-07 runs the app's first frame landed 187ms after
`Application.onCreate` in both, while `timeToInitialDisplayMs` read 1132ms and
963ms for the same app code: the other ~800ms is process bring-up and class
loading before any of our code runs, which no change in Home can move.
`CompilationMode.Full()` did apply on those runs
(`dex2oat ... --compiler-filter=speed --compilation-reason=cmdline`), so the
spread is the shared runner, not JIT. Compare builds on `firstFrame`, and treat
the headline as the box's mood.

Results are printed per iteration and as a summary in the Gradle output
(`timeToInitialDisplayMs`, `timeToFullDisplayMs`, and the frame metrics). Copy the
summary line into the commit message when a change is justified by it.

## What the two scenarios are for

- `HomeBenchmark.coldStartup` - `StartupTimingMetric`. The gap between
  `timeToInitialDisplay` and `timeToFullDisplay` is the rail build: the first is
  what the viewer sees, the second is what they wait for before the remote does
  anything useful. Startup work (prefs warm, work enqueue, Coil, add-on refresh)
  moves whichever of the two it touches.
- `HomeBenchmark.coldStartup` also carries `FrameTimingMetric`, so the startup's
  own frames (splash, first Home) are reported even on a fresh install - that is
  what CI compares build to build.
- `HomeBenchmark.homeRailScroll` - `FrameTimingMetric`, opt-in. DOWN off the hero,
  then six RIGHT presses across the first rail. This is the walk the TCL
  complaints were about, and the number to watch is `frameDurationCpuMs` p95
  rather than the mean: a mean hides the single dropped frame the viewer notices.

Both run with `CompilationMode.Full()`, which pre-compiles the app so the numbers
compare the app's own work rather than JIT warm-up. Use `CompilationMode.Partial()`
when the question is "does a first run after install feel worse".

## Before trusting a comparison

- Same device, same network, same starting screen; run the old build and the new
  one back to back, not an hour apart.
- At least three runs of the whole test class; the box this app targets is a 1.7
  GB TV, and its numbers move.
- The walk depends on something being in the rails: a fresh install with no
  add-ons has an empty Home and measures nothing.
