# AppRecording

**AppRecording** is an Android application that records user interactions on a device and allows these interactions to be replayed later. Operating through an AccessibilityService, this app captures actions such as taps, scrolls, and text inputs performed on a target application and stores them in JSON format. These recordings can then be replayed within the same app environment.

<p align="center"> <img src="screenshots/Screenshot_20250407_173426.png" alt="Recording App" width="300"/> </p>

---

## ✨ Features

- Records user interactions (Click, Scroll, Text Input)
- Stores data in JSON format
- Replays recorded interactions
- Filters and records interactions for a specific app via package name
- Observes system-wide events using AccessibilityService

---

## 🚀 Setup

### Requirements
- Android Studio
- Android SDK 24+
- Gradle

### Steps

```bash
git clone https://gitlab.infosun.fim.uni-passau.de/se2/mate/apprecording.git
cd apprecording
```

1. Open the project with Android Studio.
2. Run the app on an emulator or physical device via `Run > Run 'app'`.
3. Grant Accessibility Service permission to the app.
4. Enter the package name of the app you want to record.

---

### 📱 Accessibility Configuration

This app uses an `AccessibilityService` to capture user interactions from a **specific app**, defined in the `android:packageNames` attribute in `accessibility_service_config.xml`:

```xml
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:accessibilityEventTypes="typeViewClicked|typeViewTextChanged|typeViewScrolled"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:accessibilityFlags="flagDefault"
    android:canRetrieveWindowContent="true"
    android:description="@string/accessibility_service_description"
    android:notificationTimeout="100"
    android:packageNames="com.zola.bmi" />
```

By default, the app records interactions only from:

📦 **`com.zola.bmi`** — [Download from F-Droid](https://f-droid.org/packages/com.zola.bmi/)

> ✅ To record another app, change the `android:packageNames` value in the manifest to match your desired target app's package name.

---

## ⚙️ Usage

### Recording

1. Launch **AppRecording**.
2. Tap **"Open Accessibility Settings"** and give permissions.
3. Switch to the target app and perform any interactions.
4. Switch to the recording app and perform any tap **"Show Saved JSON Data"**.
5. When finished, a JSON file containing all interactions will be generated and saved.
6. Tap **"Replay Recorded Interactions"**

### Replay

1. Load the previously recorded JSON file into the app.
2. Tap **"Replay Recorded Interactions"**.
3. The app will simulate the recorded interactions in sequence:
   - **Click**: Taps on coordinates or UI elements
   - **Scroll**: Performs scroll gestures
   - **Text Input**: Inputs text into fields
4. Replay ends once all interactions have been executed and it will come back to recording app.

> Note: Replay actions are executed through the AccessibilityService, allowing the app to simulate behavior within other applications.

---

## 👨‍💻 Contributing

Contributions are welcome!  
If you would like to contribute, feel free to fork the repository, open an issue, or submit a pull request.

---

## 📄 License

This project is developed by the SE2 team at the University of Passau.  
For licensing or usage inquiries, please contact the project maintainers.