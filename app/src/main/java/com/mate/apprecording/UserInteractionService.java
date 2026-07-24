package com.mate.apprecording;

import android.accessibilityservice.AccessibilityService;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

public class UserInteractionService extends AccessibilityService {
    private static final String TAG = "UserInteractionService";

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getSource() == null) return;

        String packageName = (event.getPackageName() != null) ? event.getPackageName().toString() : "Unknown";
        Log.d(TAG, "Accessible application: " + packageName);

        String eventType = "";
        JSONObject interaction = new JSONObject();

        try {
            interaction.put("timestamp", System.currentTimeMillis());
            interaction.put("package", packageName);

            switch (event.getEventType()) {
                case AccessibilityEvent.TYPE_VIEW_CLICKED:
                    eventType = "CLICK";
                    interaction.put("type", eventType);
                    interaction.put("element", getElementDetails(event.getSource()));
                    break;

                case AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED:
                    eventType = "TEXT_INPUT";
                    interaction.put("type", eventType);
                    interaction.put("element", getElementDetails(event.getSource()));
                    interaction.put("value", event.getText().toString());
                    break;

                case AccessibilityEvent.TYPE_VIEW_SCROLLED:
                    eventType = "SCROLL";
                    interaction.put("type", eventType);
                    interaction.put("scroll_direction", event.getScrollDeltaY() > 0 ? "DOWN" : "UP");
                    interaction.put("element", getElementDetails(event.getSource()));
                    break;
                default:
                    Log.d(TAG, "Unhandled Accessibility Event: " + event.getEventType());
            }

            if (!eventType.isEmpty()) {
                saveToJSON(interaction);
                Log.d(TAG, "Recorded Interaction: " + interaction);
            }
        } catch (JSONException e) {
            Log.e(TAG, "Error while handling JSON.", e);
        }
    }

    private JSONObject getElementDetails(AccessibilityNodeInfo node) throws JSONException {
        JSONObject element = new JSONObject();
        if (node != null) {
            String text = (node.getText() != null) ? node.getText().toString() : "N/A";
            String contentDesc = (node.getContentDescription() != null) ? node.getContentDescription().toString() : "N/A";
            String className = (node.getClassName() != null) ? node.getClassName().toString() : "N/A";
            String resourceId = (node.getViewIdResourceName() != null) ? node.getViewIdResourceName() : "N/A";

            element.put("text", text.equals("N/A") ? contentDesc : text);
            element.put("class", className);
            element.put("resource_id", resourceId);
            element.put("path", getNodePath(node));
        }
        return element;
    }

    private String getNodePath(AccessibilityNodeInfo node) {
        if (node == null) return "";

        StringBuilder path = new StringBuilder();
        AccessibilityNodeInfo parent = node.getParent();
        AccessibilityNodeInfo current = node;

        while (parent != null) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                AccessibilityNodeInfo child = parent.getChild(i);
                if (child != null && child.equals(current)) {
                    path.insert(0, i + "/");
                    break;
                }
            }
            current = parent;
            parent = parent.getParent();
        }

        if (path.length() > 0) path.setLength(path.length() - 1);
        return path.toString();
    }

    private void saveToJSON(JSONObject interaction) {
        JSONArray interactions = loadExistingJSON();
        interactions.put(interaction);

        File file = new File(getFilesDir(), "user_interactions.json");
        try (FileWriter fileWriter = new FileWriter(file)) {
            fileWriter.write(interactions.toString());
        } catch (IOException e) {
            Log.e(TAG, "Failed to save recording JSON", e);
        }
    }

    private JSONArray loadExistingJSON() {
        File file = new File(getFilesDir(), "user_interactions.json");
        if (!file.exists()) return new JSONArray();

        StringBuilder jsonString = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                jsonString.append(line);
            }
            return new JSONArray(jsonString.toString());
        } catch (IOException | JSONException e) {
            Log.e(TAG, "Failed to load recording JSON", e);
        }
        return new JSONArray();
    }

    @Override
    public void onInterrupt() {
    }
}
