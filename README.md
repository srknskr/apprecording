# AppRecording

**AppRecording** is an Android application that records user interactions on a device and allows
these interactions to be replayed later. Operating through an AccessibilityService, this app
captures actions such as taps, scrolls, and text inputs performed on a target application and stores
them in JSON format. These recordings can then be replayed within the same app environment.

# ✨ Features

- Records user interactions for a specified app (Click, Scroll, Text Input)
- Stores recorded user interactions in JSON format

## 📱 Accessibility Configuration

By default, the app only records interactions with
the [BMI App](https://f-droid.org/packages/com.zola.bmi/)
If you want to record user interactions in another app, please adjust the `android:packageName`
attribute in the `accessibility_service_config.xml` file with the package name of your desired app.

```xml

<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:accessibilityEventTypes="typeViewClicked|typeViewTextChanged|typeViewScrolled"
    android:accessibilityFeedbackType="feedbackGeneric" android:accessibilityFlags="flagDefault"
    android:canRetrieveWindowContent="true"
    android:description="@string/accessibility_service_description"
    android:notificationTimeout="100" android:packageNames="com.zola.bmi" />
```

## ⚙️ Usage

1. Adjust the Accessibility Configuration with your target app if necessary.
2. Run the `MainActivity`.
3. Grant Accessibility Service permission to the app using the `Open Accessibility Settings` button.
4. Switch to the app for which user sequences should be recorded and start interacting with it.
5. You can display the recorded user interactions by switching back to the recording app and
   clicking on the `Show Saved JSON Data` button.


