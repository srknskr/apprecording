package com.mate.apprecording;

import static com.mate.apprecording.InteractionType.BACK_BUTTON;
import static com.mate.apprecording.InteractionType.CLICK;
import static com.mate.apprecording.InteractionType.LONG_CLICK;
import static com.mate.apprecording.InteractionType.SCROLL;
import static com.mate.apprecording.InteractionType.TEXT_INPUT;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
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

    /**
     * These maps store dynamic layout and scroll tracking information per element.
     * <p>
     * ConcurrentHashMap is used for all of them because the data is accessed and modified
     * from multiple concurrent contexts—not only inside {@code onAccessibilityEvent()},
     * but also via asynchronous operations such as {@code Handler.postDelayed()} callbacks.
     * <p>
     * To avoid race conditions, data corruption, or {@link java.util.ConcurrentModificationException},
     * we use ConcurrentHashMap for thread-safe, lock-free access. This is a common and recommended pattern
     * in Android when dealing with concurrent state updates from the UI and background threads.
     */
    private final ConcurrentHashMap<String, Float> rowHeights = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Float> lastGlobalPos = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> lastFirstIndex = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> lastVisibleItemMap = new ConcurrentHashMap<>();
    private final SparseIntArray lastEventTime = new SparseIntArray();

    private String lastAfterXml = null;
    private String lastAfterPackageName = null;

    /**
     * This method is called when the AccessibilityService is first connected.
     * We override it to configure the service to capture all types of accessibility events,
     * report view IDs, include not important views, and allow filtering key events.
     * These settings are required to record all user interactions in detail.
     */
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

        AccessibilityNodeInfo initRoot = getRootInActiveWindow();
        if (initRoot != null) {
            lastAfterXml = dumpXmlTree(initRoot);
            CharSequence initPkg = initRoot.getPackageName();
            lastAfterPackageName = initPkg != null ? initPkg.toString() : null;
        }
    }

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
            try {
                JSONObject interaction = new JSONObject();
                interaction.put("timestamp", System.currentTimeMillis());
                AccessibilityNodeInfo root = getRootInActiveWindow();
                String packageName = root != null && root.getPackageName() != null ? root.getPackageName().toString() : "system";
                interaction.put("package", packageName);
                interaction.put("type", BACK_BUTTON.name());
                interaction.put("element", new JSONObject());

                String beforeXml = (lastAfterXml != null && packageName.equals(lastAfterPackageName)) ? lastAfterXml : dumpXmlTree(getRootInActiveWindow());
                interaction.put("ui_state_before_xml", beforeXml);
                String afterXml = dumpXmlTree(getRootInActiveWindow());
                interaction.put("ui_state_after_xml", afterXml);
                lastAfterXml = afterXml;
                lastAfterPackageName = packageName;

                saveToJSON(interaction);
                Log.v(TAG, "Recorded " + interaction);
            } catch (JSONException exception) {
                Log.e(TAG, "Back button record error", exception);
            }
        }
        return false;
    }

    /**
     * Ignore clicks from system UI like Home and Recent buttons,
     * since they are not relevant for app interaction recordings.
     * However, allow Back button clicks to be recorded.
     */
    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;

        Log.d(TAG, "Event " + AccessibilityEvent.eventTypeToString(event.getEventType())
                + " Class " + event.getClassName()
                + " Text " + event.getText()
                + " Package " + event.getPackageName());

        // Record back button system event.
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED &&
                "com.android.systemui".equals(String.valueOf(event.getPackageName()))) {

            AccessibilityNodeInfo src = event.getSource();

            if (src == null) {
                return;
            }

            String resId = src.getViewIdResourceName();
            if (resId == null) {
                return;
            }

            if (resId.contains("home") || resId.contains("recent") || resId.contains("recents")) {
                Log.d(TAG, "Skipping Home and Recent button click " + resId);
                return;
            }

            if (resId.contains("back")) {
                Log.d(TAG, "SystemUI back button will be recorded " + resId);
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

            saveAdapterIndex(src, interaction);

            switch (event.getEventType()) {
                case AccessibilityEvent.TYPE_VIEW_CLICKED:
                case AccessibilityEvent.TYPE_VIEW_CONTEXT_CLICKED:
                    interaction.put("type", CLICK.name());
                    interaction.put("element", getElementDetails(src));
                    break;

                case AccessibilityEvent.TYPE_VIEW_LONG_CLICKED:
                    JSONObject longClickEl = getElementDetails(src);
                    lastLongClickElement = longClickEl;
                    lastLongClickTimestamp = System.currentTimeMillis();
                    interaction.put("type", LONG_CLICK.name());
                    interaction.put("element", longClickEl);
                    break;

                case AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED:
                    interaction.put("type", TEXT_INPUT.name());
                    interaction.put("element", getElementDetails(src));
                    interaction.put("value", event.getText().toString());
                    break;

                case AccessibilityEvent.TYPE_VIEW_SCROLLED:
                    handleScroll(event, interaction);
                    break;

                case AccessibilityEvent.TYPE_VIEW_FOCUSED:
                case AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED:
                    if (src.isClickable()) {
                        interaction.put("type", CLICK.name());
                        interaction.put("element", getElementDetails(src));
                    }
                    break;

                default:
                    return;
            }

            if (interaction.has("type")) {
                String packageName = String.valueOf(event.getPackageName());
                String beforeXml = (lastAfterXml != null && packageName.equals(lastAfterPackageName)) ? lastAfterXml : dumpXmlTree(getRootInActiveWindow());
                interaction.put("ui_state_before_xml", beforeXml);
                String afterXml = dumpXmlTree(getRootInActiveWindow());
                interaction.put("ui_state_after_xml", afterXml);
                lastAfterXml = afterXml;
                lastAfterPackageName = packageName;

                saveToJSON(interaction);
                Log.v(TAG, "Recorded " + interaction);
            }
        } catch (Exception exception) {
            Log.e(TAG, "Event processing error", exception);
        }
    }

    private void handleScroll(AccessibilityEvent event, JSONObject interaction) throws JSONException {
        AccessibilityNodeInfo src = event.getSource();
        if (src == null) return;

        String viewId = src.getViewIdResourceName() != null ? src.getViewIdResourceName() : src.getClassName().toString();
        String key = event.getWindowId() + "|" + viewId;

        int nativeDy = event.getScrollDeltaY();
        if (nativeDy != 0) {
            recordScrollEvent(interaction, src, nativeDy);
            updateScrollState(key, nativeDy);
        }

        int firstIndex = event.getFromIndex();
        if (firstIndex >= 0) {
            Integer prevIndex = lastFirstIndex.get(key);
            if (prevIndex != null && prevIndex != firstIndex) {
                float rowHeight = updateRowHeightAverage(key, calculateRowHeight(src));
                int pixelDy = Math.round((firstIndex - prevIndex) * rowHeight);
                recordScrollEvent(interaction, src, pixelDy);
                updateScrollState(key, pixelDy);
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
            updateScrollState(key, pixelDy);
        }
        lastGlobalPos.put(key, globalPos);
    }

    private void recordScrollEvent(JSONObject interaction, AccessibilityNodeInfo src, int dy) throws JSONException {
        if (dy == 0) return;

        Rect r = new Rect();
        src.getBoundsInScreen(r);
        interaction.put("type", SCROLL.name());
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
            interaction.put("type", CLICK.name());

            JSONObject jsonObject;

            if (lastLongClickElement != null && (System.currentTimeMillis() - lastLongClickTimestamp < 2000)) {
                jsonObject = new JSONObject(lastLongClickElement.toString());
                Log.w(TAG, "Used cached LONG_CLICK element for fallback CLICK");
            } else {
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

            String packageName = String.valueOf(event.getPackageName());
            String beforeXml = (lastAfterXml != null && packageName.equals(lastAfterPackageName)) ? lastAfterXml : dumpXmlTree(getRootInActiveWindow());
            interaction.put("ui_state_before_xml", beforeXml);
            String afterXml = dumpXmlTree(getRootInActiveWindow());
            interaction.put("ui_state_after_xml", afterXml);
            lastAfterXml = afterXml;
            lastAfterPackageName = packageName;

            saveToJSON(interaction);
            Log.w(TAG, "Fallback Recorded " + interaction);
        } catch (JSONException exception) {
            Log.e(TAG, "Fallback click record error", exception);
        }
    }

    private void saveAdapterIndex(AccessibilityNodeInfo node, JSONObject interaction) {
        if (node == null) return;
        try {
            String key = getNodeSignature(node);
            Integer cached = lastVisibleItemMap.get(key);
            if (cached != null) {
                interaction.put("adapter_index", cached);
                return;
            }
            AccessibilityNodeInfo current = node;
            for (int i = 0; current != null && i < 10; i++) {
                AccessibilityNodeInfo.CollectionItemInfo ci = current.getCollectionItemInfo();
                if (ci != null) {
                    interaction.put("adapter_index", ci.getRowIndex());
                    return;
                }
                current = current.getParent();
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
    private void updateScrollState(String key, int dy) {
        int now = (int) (System.currentTimeMillis() & 0x7FFFFFFF);
        lastEventTime.put(key.hashCode(), now);
        ui.postDelayed(() -> lastEventTime.delete(key.hashCode()), GESTURE_END_TIMEOUT);
        lastGlobalPos.compute(key, (k, previous) -> previous == null ? dy : previous + dy);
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
        } catch (IOException exception) {
            Log.e(TAG, "JSON save error", exception);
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
        } catch (IOException | JSONException exception) {
            Log.e(TAG, "JSON load error", exception);
            return new JSONArray();
        }
    }

    @Override
    public void onInterrupt() {
    }

    private String dumpXmlTree(AccessibilityNodeInfo root) {
        if (root == null) return "";
        StringBuilder sb = new StringBuilder(64 * 1024);
        sb.append("<?xml version='1.0' encoding='UTF-8' standalone='yes'?>");
        sb.append("<hierarchy>");
        dumpNode(sb, root);
        sb.append("</hierarchy>");
        return sb.toString();
    }

    private void dumpNode(StringBuilder sb, AccessibilityNodeInfo nodeInfo) {
        if (nodeInfo == null) return;
        Rect rect = new Rect();
        nodeInfo.getBoundsInScreen(rect);
        sb.append("<node")
                .append(attr("text", nullToEmpty(nodeInfo.getText())))
                .append(attr("resource-id", nodeInfo.getViewIdResourceName()))
                .append(attr("class", nodeInfo.getClassName()))
                .append(attr("package", nodeInfo.getPackageName()))
                .append(attr("content-desc", nullToEmpty(nodeInfo.getContentDescription())))
                .append(attr("checkable", nodeInfo.isCheckable()))
                .append(attr("checked", nodeInfo.isChecked()))
                .append(attr("clickable", nodeInfo.isClickable()))
                .append(attr("enabled", nodeInfo.isEnabled()))
                .append(attr("focusable", nodeInfo.isFocusable()))
                .append(attr("focused", nodeInfo.isFocused()))
                .append(attr("scrollable", nodeInfo.isScrollable()))
                .append(attr("long-clickable", nodeInfo.isLongClickable()))
                .append(attr("password", nodeInfo.isPassword()))
                .append(attr("selected", nodeInfo.isSelected()))
                .append(attr("bounds", "[" + rect.left + "," + rect.top + "][" + rect.right + "," + rect.bottom + "]"))
                .append(">");
        final int childCount = nodeInfo.getChildCount();
        for (int i = 0; i < childCount; i++) {
            AccessibilityNodeInfo childNodeInfo = nodeInfo.getChild(i);
            if (childNodeInfo != null) {
                dumpNode(sb, childNodeInfo);
                childNodeInfo.recycle();
            }
        }
        sb.append("</node>");
    }

    private String attr(String key, Object value) {
        String escaped = (value == null) ? "" : value.toString();
        escaped = escaped.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
        return " " + key + "=\"" + escaped + "\"";
    }

    private String nullToEmpty(CharSequence charSequence) { return charSequence == null ? "" : charSequence.toString(); }
}
