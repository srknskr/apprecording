package com.mate.apprecording;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.SparseIntArray;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.*;
import java.util.concurrent.ConcurrentHashMap;

public class UserInteractionService extends AccessibilityService {
    private JSONObject lastLongClickElement = null;
    private long lastLongClickTimestamp = 0;

    private static final String TAG = "UserInteractionService";
    private static final int GESTURE_END_TIMEOUT = 120;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ConcurrentHashMap<String, Float> rowHeights = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Float> lastGlobalPos = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> lastFirstIndex = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> lastVisibleItemMap = new ConcurrentHashMap<>();
    private final SparseIntArray lastEventTime = new SparseIntArray();

    @Override
    protected void onServiceConnected() {
        AccessibilityServiceInfo info = getServiceInfo();
        info.eventTypes |= AccessibilityEvent.TYPES_ALL_MASK;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
                | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        setServiceInfo(info);
        Log.i(TAG, "AccessibilityService connected and configured");
    }

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
            try {
                JSONObject interaction = new JSONObject();
                interaction.put("timestamp", System.currentTimeMillis());
                AccessibilityNodeInfo root = getRootInActiveWindow();
                interaction.put("package", root != null && root.getPackageName() != null ? root.getPackageName().toString() : "system");
                interaction.put("type", "BACK_BUTTON");
                interaction.put("element", new JSONObject());
                saveToJSON(interaction);
                Log.v(TAG, "Recorded " + interaction.toString());
            } catch (JSONException e) {
                Log.e(TAG, "Back button record error", e);
            }
        }
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;

        Log.d(TAG, "Event " + AccessibilityEvent.eventTypeToString(event.getEventType())
                + " Class " + event.getClassName()
                + " Text " + event.getText()
                + " Package " + event.getPackageName());

        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED &&
                "com.android.systemui".equals(String.valueOf(event.getPackageName()))) {

            AccessibilityNodeInfo src = event.getSource();
            if (src != null) {
                String resId = src.getViewIdResourceName();
                if (resId != null) {
                    if (resId.contains("home") || resId.contains("recent") || resId.contains("recents")) {
                        Log.d(TAG, "Skipping Home and Recent button click " + resId);
                        return;
                    }
                    // allow it if it is back button
                    if (resId.contains("back")) {
                        Log.d(TAG, "SystemUI back button will be recorded " + resId);
                    }
                }
            }
        }

        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED && event.getSource() == null) {
            fallbackClickEvent(event);
            return;
        }

        AccessibilityNodeInfo src = event.getSource();
        if (src == null) return;

        try {
            JSONObject interaction = new JSONObject();
            interaction.put("timestamp", System.currentTimeMillis());
            interaction.put("package", String.valueOf(event.getPackageName()));

            saveAdapterIndex(event, src, interaction);

            switch (event.getEventType()) {
                case AccessibilityEvent.TYPE_VIEW_CLICKED:
                case AccessibilityEvent.TYPE_VIEW_CONTEXT_CLICKED:
                    interaction.put("type", "CLICK");
                    interaction.put("element", getElementDetails(src));
                    break;

                case AccessibilityEvent.TYPE_VIEW_LONG_CLICKED:
                    JSONObject longClickEl = getElementDetails(src);
                    lastLongClickElement = longClickEl;
                    lastLongClickTimestamp = System.currentTimeMillis();
                    interaction.put("type", "LONG_CLICK");
                    interaction.put("element", longClickEl);
                    break;

                case AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED:
                    interaction.put("type", "TEXT_INPUT");
                    interaction.put("element", getElementDetails(src));
                    interaction.put("value", event.getText().toString());
                    break;

                case AccessibilityEvent.TYPE_VIEW_SCROLLED:
                    handleScroll(event, interaction);
                    break;

                case AccessibilityEvent.TYPE_VIEW_FOCUSED:
                case AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED:
                    if (src.isClickable()) {
                        interaction.put("type", "CLICK");
                        interaction.put("element", getElementDetails(src));
                    }
                    break;

                default:
                    return;
            }

            if (interaction.has("type")) {
                saveToJSON(interaction);
                Log.v(TAG, "Recorded " + interaction.toString());
            }
        } catch (Exception e) {
            Log.e(TAG, "Event processing error", e);
        }
    }

    private void handleScroll(AccessibilityEvent e, JSONObject interaction) throws JSONException {
        AccessibilityNodeInfo src = e.getSource();
        if (src == null) return;

        String viewId = src.getViewIdResourceName() != null ? src.getViewIdResourceName() : src.getClassName().toString();
        String key = e.getWindowId() + "|" + viewId;

        int nativeDy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? e.getScrollDeltaY() : 0;
        if (nativeDy != 0) {
            recordScrollEvent(interaction, src, nativeDy);
            updateScrollState(e, key, nativeDy);
        }

        int firstIndex = e.getFromIndex();
        if (firstIndex >= 0) {
            Integer prevIndex = lastFirstIndex.get(key);
            if (prevIndex != null && prevIndex != firstIndex) {
                float rowHeight = updateRowHeightAverage(key, calculateRowHeight(src));
                int pixelDy = Math.round((firstIndex - prevIndex) * rowHeight);
                recordScrollEvent(interaction, src, pixelDy);
                updateScrollState(e, key, pixelDy);
            }
            lastFirstIndex.put(key, firstIndex);
            updateRowHeightAverage(key, calculateRowHeight(src));

            for (int i = 0; i < src.getChildCount(); i++) {
                AccessibilityNodeInfo child = src.getChild(i);
                if (child == null) continue;
                AccessibilityNodeInfo.CollectionItemInfo ci = child.getCollectionItemInfo();
                if (ci != null) {
                    String cacheKey = getNodeSignature(child);
                    lastVisibleItemMap.put(cacheKey, ci.getRowIndex());
                }
                child.recycle();
            }
        }

        float globalPos = computeCenterBasedGlobalPos(src);
        Float prev = lastGlobalPos.get(key);
        if (prev != null) {
            int pixelDy = Math.round(globalPos - prev);
            recordScrollEvent(interaction, src, pixelDy);
            updateScrollState(e, key, pixelDy);
        }
        lastGlobalPos.put(key, globalPos);
    }

    private void recordScrollEvent(JSONObject interaction, AccessibilityNodeInfo src, int dy) throws JSONException {
        if (dy == 0) return;  // if scroll distance 0 don't record

        Rect r = new Rect();
        src.getBoundsInScreen(r);
        interaction.put("type", "SCROLL");
        interaction.put("centerX", r.centerX());
        interaction.put("centerY", r.centerY());
        interaction.put("direction", dy < 0 ? "UP" : "DOWN");
        interaction.put("distance", Math.abs(dy));
    }

    private void fallbackClickEvent(AccessibilityEvent event) {
        try {
            JSONObject interaction = new JSONObject();
            interaction.put("timestamp", System.currentTimeMillis());
            interaction.put("package", String.valueOf(event.getPackageName()));
            interaction.put("type", "CLICK");

            JSONObject jsonObject;

            // If the last LONG_CLICK is older than 2 seconds, use empty fallback, if new, use it
            if (lastLongClickElement != null && (System.currentTimeMillis() - lastLongClickTimestamp < 2000)) {
                jsonObject = new JSONObject(lastLongClickElement.toString());
                Log.w(TAG, "Used cached LONG_CLICK element for fallback CLICK");
            }
            else {
                jsonObject = new JSONObject();
                jsonObject.put("text", event.getText().toString());
                jsonObject.put("class", event.getClassName() != null ? event.getClassName().toString() : "");
                jsonObject.put("resource_id", "");
                jsonObject.put("path", "");
                jsonObject.put("x", -1);
                jsonObject.put("y", -1);
                Log.w(TAG, "Used empty fallback CLICK element");
            }

            interaction.put("element", jsonObject);
            saveToJSON(interaction);
            Log.w(TAG, "Fallback Recorded " + interaction.toString());
        } catch (JSONException e) {
            Log.e(TAG, "Fallback click record error", e);
        }
    }

    private void saveAdapterIndex(AccessibilityEvent e, AccessibilityNodeInfo node, JSONObject interaction) {
        if (node == null) return;
        try {
            String key = getNodeSignature(node);
            Integer cached = lastVisibleItemMap.get(key);
            if (cached != null) {
                interaction.put("adapter_index", cached);
                return;
            }
            AccessibilityNodeInfo currrent = node;
            for (int i = 0; currrent != null && i < 10; i++) {
                AccessibilityNodeInfo.CollectionItemInfo ci = currrent.getCollectionItemInfo();
                if (ci != null) {
                    interaction.put("adapter_index", ci.getRowIndex());
                    return;
                }
                currrent = currrent.getParent();
            }
        } catch (Exception ignored) {
        }
    }

    private String getNodeSignature(AccessibilityNodeInfo node) {
        Rect rect = new Rect();
        node.getBoundsInScreen(rect);
        return node.getClassName() + "@" + rect.left + "," + rect.top + "," + rect.right + "," + rect.bottom;
    }

    private float computeCenterBasedGlobalPos(AccessibilityNodeInfo src) {
        Rect rect = new Rect();
        src.getBoundsInScreen(rect);
        return rect.centerY();
    }

    private float calculateRowHeight(AccessibilityNodeInfo src) {
        if (src.getChildCount() == 0) return 0;
        AccessibilityNodeInfo child = src.getChild(0);
        if (child == null) return 0;
        Rect rect = new Rect();
        child.getBoundsInScreen(rect);
        child.recycle();
        return rect.height();
    }

    private float updateRowHeightAverage(String key, float sample) {
        if (sample == 0) return rowHeights.getOrDefault(key, 0f);
        float prev = rowHeights.getOrDefault(key, sample);
        float avg = (prev + sample) / 2f;
        rowHeights.put(key, avg);
        return avg;
    }

    // Updates time and position of scroll action
    // Prevents the same scroll event from being recorded
    private void updateScrollState(AccessibilityEvent e, String key, int dy) {
        int now = (int) (System.currentTimeMillis() & 0x7FFFFFFF);
        lastEventTime.put(key.hashCode(), now);
        ui.postDelayed(() -> lastEventTime.delete(key.hashCode()), GESTURE_END_TIMEOUT);
        Float previous = lastGlobalPos.get(key);
        lastGlobalPos.put(key, previous == null ? dy : previous + dy);
    }

    private JSONObject getElementDetails(AccessibilityNodeInfo node) throws JSONException {
        JSONObject el = new JSONObject();
        if (node == null) return el;

        Rect rect = new Rect();
        node.getBoundsInScreen(rect);

        // Firstly, get the direct text
        CharSequence text = node.getText();

        // If text is empty try contentDescription
        if (text == null || text.toString().trim().isEmpty()) {
            text = node.getContentDescription();
        }

        // If still empty search for texts from children
        if ((text == null || text.toString().trim().isEmpty()) && node.getChildCount() > 0) {
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child == null) continue;

                CharSequence childText = child.getText();
                if (childText != null && !childText.toString().trim().isEmpty()) {
                    text = childText;
                    child.recycle();
                    break;
                }

                CharSequence childDesc = child.getContentDescription();
                if (childDesc != null && !childDesc.toString().trim().isEmpty()) {
                    text = childDesc;
                    child.recycle();
                    break;
                }

                child.recycle();
            }
        }

        el.put("text", text != null ? text : "");
        el.put("class", node.getClassName() != null ? node.getClassName() : "");
        el.put("resource_id", node.getViewIdResourceName() != null ? node.getViewIdResourceName() : "");
        el.put("path", getNodePath(node));
        el.put("x", rect.centerX());
        el.put("y", rect.centerY());
        return el;
    }

    private String getNodePath(AccessibilityNodeInfo node) {
        if (node == null) return "";
        StringBuilder path = new StringBuilder();
        AccessibilityNodeInfo cur = node, parent;
        while ((parent = cur.getParent()) != null) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                AccessibilityNodeInfo child = parent.getChild(i);
                if (child != null && child.equals(cur)) {
                    path.insert(0, i + "/");
                    break;
                }
            }
            cur = parent;
        }
        if (path.length() > 0) path.setLength(path.length() - 1);
        return path.toString();
    }

    private void saveToJSON(JSONObject interaction) {
        JSONArray arr = loadExistingJSON();
        arr.put(interaction);
        File file = new File(getFilesDir(), "user_interactions.json");
        try (FileWriter w = new FileWriter(file)) {
            w.write(arr.toString());
        } catch (IOException e) {
            Log.e(TAG, "JSON save error", e);
        }
    }

    private JSONArray loadExistingJSON() {
        File file = new File(getFilesDir(), "user_interactions.json");
        if (!file.exists()) return new JSONArray();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return new JSONArray(sb.toString());
        } catch (IOException | JSONException e) {
            Log.e(TAG, "JSON load error", e);
            return new JSONArray();
        }
    }

    @Override
    public void onInterrupt() {
    }
}
