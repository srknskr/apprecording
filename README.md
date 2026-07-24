# AppRecording

> A research prototype for capturing replay-oriented Android user interaction
> traces with `AccessibilityService`.

[![Android](https://img.shields.io/badge/Android-API%2028%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![Java](https://img.shields.io/badge/Java-8%20source%20compatibility-ED8B00?logo=openjdk&logoColor=white)](https://www.java.com/)
[![Research](https://img.shields.io/badge/Research-Android%20GUI%20Testing-6f42c1)](#research-context)

AppRecording records user interactions performed in selected Android
applications and serializes them as structured JSON. In addition to action
metadata, the current research version captures the UI hierarchy before and
after each interaction so that downstream tools can replay traces, compare UI
states, and use real user behavior to guide automated test generation.

The project was developed by **Serkan Seker** as the recording component of
the master's thesis:

> **Combining Genetic Algorithms and User Interaction Recordings to Enhance
> Automated App Testing**
>
> Master's Thesis in Computer Science, University of Passau, Software
> Engineering II, February 2026

## Why this project exists

Android GUIs are event-driven and strongly state-dependent. Random test
generators can repeatedly explore easy-to-reach screens while missing flows
that require a specific sequence of clicks, text input, and navigation.
AppRecording captures those meaningful sequences so they can be reused as
guidance for search-based testing.

This repository contains the **Android recorder**. The thesis's replay,
trace-based seeding, and replay-mutation mechanisms were implemented in the
[MATE Android testing framework](https://github.com/mate-android-testing/mate)
and are outside the scope of this repository.

```mermaid
flowchart LR
    U["User interaction"] --> R["AppRecording<br/>AccessibilityService"]
    R --> J["JSON trace<br/>actions + locators + UI states"]
    J --> P["Trace-to-action conversion<br/>in MATE"]
    P --> S["Trace-based replay<br/>and population seeding"]
    P --> M["State-aware<br/>replay mutation"]
    S --> G["GA-based Android<br/>test generation"]
    M --> G
```

## Recorder capabilities

- Captures `CLICK`, `LONG_CLICK`, `TEXT_INPUT`, `SCROLL`, and
  `BACK_BUTTON` interactions.
- Stores timestamps, package names, action parameters, and target metadata:
  visible text, class, resource ID, hierarchy path, and screen coordinates.
- Records `adapter_index` when Android exposes enough list-item context.
- Serializes the active UI hierarchy before and after every recorded action.
- Recovers some missing clicks from focus events or incomplete accessibility
  events.
- Uses recently observed long-click metadata to enrich otherwise incomplete
  toolbar or icon clicks.
- Filters Home and Recents interactions from System UI while retaining Back
  navigation.
- Displays and clears the recorded JSON from the app UI.

## Trace format

Interactions are appended to `user_interactions.json` in the app's private
files directory. A typical target-based event has the following shape:

```json
{
  "timestamp": 1769335893796,
  "package": "de.rampro.activitydiary",
  "type": "CLICK",
  "adapter_index": 2,
  "element": {
    "text": "Open navigation",
    "class": "android.widget.ImageButton",
    "resource_id": "com.example:id/navigation",
    "path": "0/0/1",
    "x": 84,
    "y": 156
  },
  "ui_state_before_xml": "<?xml version='1.0' ... ?>",
  "ui_state_after_xml": "<?xml version='1.0' ... ?>"
}
```

Field availability depends on what Android exposes for a particular widget.
`TEXT_INPUT` additionally stores `value`. Vertical `SCROLL` events store
`centerX`, `centerY`, `direction`, and `distance`.

## Architecture

The implementation is intentionally compact:

| Component | Responsibility |
| --- | --- |
| `MainActivity` | Opens Accessibility settings and displays or clears saved JSON |
| `UserInteractionService` | Observes accessibility events, extracts metadata, creates UI dumps, and persists traces |
| `InteractionType` | Defines the normalized interaction vocabulary |
| `accessibility_service_config.xml` | Configures event types, flags, and the package allowlist |

## Build

### Requirements

- Android Studio or Android SDK command-line tools
- JDK 17
- Android SDK 34
- An Android device or emulator running API 28 or newer

The project uses Android Gradle Plugin 8.5.1 and Gradle 8.7.

```bash
git clone https://github.com/srknskr/apprecording.git
cd apprecording
./gradlew assembleDebug
```

The debug APK is generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Install it on a connected device or emulator:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Configure target applications

Recording is restricted by the package allowlist in:

```text
app/src/main/res/xml/accessibility_service_config.xml
```

Add the package name of each application under test to
`android:packageNames`, then rebuild and reinstall AppRecording.

## Record a scenario

1. Launch AppRecording.
2. Select **Open Accessibility Settings**.
3. Enable the **App Recording** accessibility service.
4. Open an allowlisted application and perform the scenario.
5. Return to AppRecording and select **Show Saved JSON Data**.
6. Export the trace before starting a new recording session.

For a debug installation, the trace can be copied with:

```bash
adb exec-out run-as com.mate.apprecording \
  cat files/user_interactions.json > user_interactions.json
```

`MainActivity` clears the existing JSON file when it is created, so export any
trace you want to keep before relaunching the activity.

## Research context

The complete thesis pipeline converted AppRecording's JSON events into
executable actions in MATE and evaluated two ways of integrating user traces
into genetic algorithms:

1. **Trace-based seeding:** initialize a configurable share of generated test
   cases with recorded scenarios.
2. **Replay mutation:** inject trace segments during search when the current
   UI hierarchy is sufficiently similar to a recorded state.

The evaluation used 53 scenarios across 7 open-source Android applications,
with 10 replay runs per scenario and branch coverage as the primary search
metric.

### Selected thesis results

- Scenario-level replay medians were highly concentrated near perfect cosine
  similarity, although dynamic content and timing produced occasional severe
  outliers.
- The globally selected MIO configuration used a seed fraction of `0.8`, a UI
  similarity threshold of `0.2`, and a replay probability of `0.4`.
- That trace-guided configuration achieved higher median final branch coverage
  than the baseline in 6 of 7 subject applications.
- Improvements were statistically significant for Shopping List, TSCH_BYL,
  and Activity Diary; effects and run-to-run stability remained
  application-dependent.

The central finding is deliberately nuanced: user traces are useful genetic
material for automated Android testing, but they complement rather than
replace evolutionary exploration.

## Limitations

- Accessibility events do not expose complete or stable locator information
  for every widget, custom view, dialog, or toolbar item.
- Only vertical scroll directions are retained because horizontal direction
  inference was not reliable enough in the evaluated setup.
- Coordinate-based metadata is sensitive to screen size, resolution, Android
  version, and layout changes.
- Dynamic content, asynchronous loading, and system dialogs can make replay
  nondeterministic.
- UI-state equality is a practical replay signal; it does not prove identical
  internal application state.
- This repository records traces but does not include a standalone replay
  engine.

## Privacy and responsible use

An accessibility service can observe visible UI text, entered values, and
screen structure. Recorded traces may therefore contain personal or sensitive
information.

Use AppRecording only on applications, devices, and data for which you have
explicit authorization. Review and sanitize traces before sharing them, and do
not enable the service during unrelated personal activity.

## Branch history

The repository preserves the original GitLab development lines:

| Branch | Purpose |
| --- | --- |
| `updated-app-recording` | Latest thesis recorder with UI-state snapshots; GitHub default |
| `app-recording` | Earlier standalone development history |
| `main` | Original integrated baseline |

## Academic attribution

- **Author:** Serkan Seker
- **Supervisor:** Prof. Dr. Gordon Fraser
- **Advisor:** Patric Feldmeier
- **External examiner:** Prof. Dr. Christian Hammer
- **Institution:** University of Passau, Chair of Software Engineering II

Suggested citation:

```bibtex
@mastersthesis{seker2026interactionrecordings,
  author = {Serkan Seker},
  title = {Combining Genetic Algorithms and User Interaction Recordings
           to Enhance Automated App Testing},
  school = {University of Passau},
  year = {2026},
  type = {Master's Thesis in Computer Science}
}
```

## License

No license file is currently provided. Please contact the author before
redistributing or reusing the source code.
