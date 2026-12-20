package app.inairos.toolkit;

import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The USB Camera settings page's controls: which camera, its video size, how photos and videos are
 * saved, and resetting the picture settings changed on the Pod. Changes save immediately.
 */
final class CameraSettingsPanel extends LinearLayout {
    interface Listener {
        /** The chosen video size changed; the live preview starts the camera again. */
        void sizeChanged();
        void styleChanged(int style);
    }

    final TextView cameraName, cameraStatus, sizeNote;
    final PodUi.Selector size;
    final PodUi.Selector styleSelector;
    final TextView styleNote;
    final Button reset, testPreview, recentTests;
    final TextView testDetails;
    /** Hidden until the owner shows them: Switch camera with its feedback line, and Clear history with its note. */
    final Button switchLens, clearHistory;
    final TextView lensStatus, historyNote;
    /** Diagnostics and the opt-out areas; DepstechPreview owns their visibility, labels and listeners. */
    final TextView diagnosticsHeading, releaseNote, accessNote;
    final Button releaseUsb, forgetAccess;
    private final TextView pictureHeading, pictureNote;
    final TextView cameraInputHeading, cameraInput, sizeHeading;
    /** The measured camera input as plain text; empty until it has been measured. */
    private String cameraInputText = "";
    private boolean scopeShown;
    private final TextView resetNote;
    private final Listener listener;
    /** The sizes the selector lists (for the camera {@link #sizesFor}), in its order. */
    private final List<CameraInfo.Size> listed = new ArrayList<>();
    private String sizesFor = "";

    CameraSettingsPanel(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setOrientation(VERTICAL);

        addView(heading("Camera"), lp(0));
        cameraName = PodUi.readingText(context, "", 15f, PodUi.TEXT);
        cameraName.setTag("camera-details-name");
        addView(cameraName, lp(6));
        cameraStatus = body("");
        cameraStatus.setTag("camera-details-status");
        addView(cameraStatus, lp(2));
        testPreview = PodUi.pageButton(context, "Open preview", false);
        testPreview.setVisibility(GONE);
        testPreview.setTag("camera-test-preview");
        LayoutParams testParams = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        testParams.topMargin = dp(10);
        addView(testPreview, testParams);
        // Own compact row: the button keeps its size, the status wraps in what is left, so narrow panels still fit.
        // Margins sit on the children, so the row takes no height while both are GONE.
        LinearLayout lensRow = new LinearLayout(context);
        lensRow.setOrientation(HORIZONTAL);
        lensRow.setGravity(Gravity.CENTER_VERTICAL);
        lensRow.setBaselineAligned(false);
        switchLens = PodUi.pageButton(context, "Switch camera", false);
        switchLens.setVisibility(GONE);
        switchLens.setTag("camera-switch-lens");
        LayoutParams lensParams = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        lensParams.topMargin = lensParams.bottomMargin = dp(6);
        lensRow.addView(switchLens, lensParams);
        // No lens name is assumed here: the owner writes only what it has verified.
        lensStatus = note("");
        lensStatus.setVisibility(GONE);
        lensStatus.setTag("camera-switch-status");
        LayoutParams statusParams = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        statusParams.topMargin = statusParams.bottomMargin = dp(6);
        statusParams.setMarginStart(dp(10));
        lensRow.addView(lensStatus, statusParams);
        addView(lensRow, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cameraInputHeading = heading("Camera input");
        cameraInputHeading.setVisibility(GONE);
        addView(cameraInputHeading, lp(18));
        cameraInput = PodUi.readingText(context, "", 15f, PodUi.TEXT);
        cameraInput.setTag("camera-input-value");
        cameraInput.setVisibility(GONE);
        addView(cameraInput, lp(6));

        sizeHeading = heading("Video size");
        addView(sizeHeading, lp(18));
        size = new PodUi.Selector(context, "Video size", index -> chooseSize(index));
        size.setTag("camera-video-size");
        addView(size, lp(8));
        sizeNote = body("");
        sizeNote.setTag("camera-video-size-note");
        addView(sizeNote, lp(6));

        addView(heading(CaptureStylesDialog.CAMERA_STYLE_TITLE), lp(18));
        int style = CameraStyle.get(context);
        styleSelector = new PodUi.Selector(context, CaptureStylesDialog.CAMERA_STYLE_TITLE, null);
        styleSelector.setOpenAction(() -> CaptureStylesDialog.showCamera(context, this::refreshStyle));
        styleSelector.setTag("camera-photo-video-style");
        styleSelector.setOptions(CameraStyle.LABELS);
        styleSelector.setSelectedIndex(style);
        addView(styleSelector, lp(8));
        styleNote = body(CameraStyle.description(style));
        styleNote.setTag("camera-style-description");
        addView(styleNote, lp(6));

        pictureHeading = heading("USB camera picture settings");
        addView(pictureHeading, lp(18));
        pictureNote = body("Brightness, contrast and the other hardware controls changed on the Pod are kept for each standard USB camera.");
        addView(pictureNote, lp(4));
        reset = PodUi.pageButton(context, "Reset picture settings", false);
        reset.setTag("camera-picture-reset");
        reset.setMinimumWidth(dp(168));
        LayoutParams resetParams = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        resetParams.topMargin = dp(10);
        addView(reset, resetParams);
        resetNote = note("");
        resetNote.setVisibility(GONE);
        addView(resetNote, lp(6));
        reset.setEnabled(PodCameraController.hasSavedPicture(context));
        reset.setOnClickListener(view -> {
            PodCameraController.resetPictureSettings(getContext());
            reset.setEnabled(false);
            resetNote.setText("Reset. The camera goes back to its own settings the next time it starts.");
            resetNote.setVisibility(VISIBLE);
        });

        addView(body("Photos and videos are saved in Pictures/INAIR Toolkit."), lp(18));

        // Opt-out area, just before Diagnostics. Hidden until DepstechPreview shows it.
        forgetAccess = PodUi.pageButton(context, "Forget borescope access", false);
        forgetAccess.setVisibility(GONE);
        forgetAccess.setTag("camera-forget-access");
        LayoutParams forgetParams = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        forgetParams.topMargin = dp(18);
        addView(forgetAccess, forgetParams);
        accessNote = note("Opening USB Camera on the Pod can reconnect this borescope model. Forgetting applies after you unplug it.");
        accessNote.setVisibility(GONE);
        accessNote.setTag("camera-access-note");
        addView(accessNote, lp(6));

        // Diagnostics: understated and last. Hidden until DepstechPreview shows it.
        diagnosticsHeading = PodUi.readingText(context, "Diagnostics", 13f, PodUi.SECONDARY);
        diagnosticsHeading.setVisibility(GONE);
        diagnosticsHeading.setTag("camera-diagnostics-heading");
        addView(diagnosticsHeading, lp(24));
        recentTests = PodUi.pageButton(context, "Recent tests", false);
        recentTests.setVisibility(GONE);
        recentTests.setTag("camera-test-recent");
        LayoutParams recentParams = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        recentParams.topMargin = dp(8);
        addView(recentTests, recentParams);
        testDetails = body("");
        testDetails.setVisibility(GONE);
        testDetails.setTag("camera-test-details");
        addView(testDetails, lp(8));
        clearHistory = PodUi.pageButton(context, "Clear history", false);
        clearHistory.setVisibility(GONE);
        clearHistory.setTag("camera-clear-history");
        LayoutParams clearParams = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        clearParams.topMargin = dp(8);
        addView(clearHistory, clearParams);
        historyNote = note("Last 5 borescope previews on the Pod and external display, including the last switch in each. Stored locally until cleared or replaced.");
        historyNote.setVisibility(GONE);
        historyNote.setTag("camera-history-note");
        addView(historyNote, lp(6));
        releaseUsb = PodUi.pageButton(context, "Release USB", false);
        releaseUsb.setVisibility(GONE);
        releaseUsb.setTag("camera-release-usb");
        LayoutParams releaseParams = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        releaseParams.topMargin = dp(12);
        addView(releaseUsb, releaseParams);
        releaseNote = note("Only release USB to use another app. You may need to unplug the camera.");
        releaseNote.setVisibility(GONE);
        releaseNote.setTag("camera-release-note");
        addView(releaseNote, lp(6));
        refresh(false);
    }

    /** Camera details and sizes from what Toolkit last learned; {@code connected}: a camera is plugged in now. */
    void refresh(boolean connected) { refresh(connected, false); }

    void refresh(boolean connected, boolean supercamera) { refresh(connected, supercamera, false); }

    void refresh(boolean connected, boolean supercamera, boolean scope) {
        refreshStyle();
        Context context = getContext();
        scopeShown = scope;
        showCameraInput();
        showPictureSection(scope);
        String title = scope ? "Save resolution" : "Video size";
        if (!title.contentEquals(sizeHeading.getText())) {
            sizeHeading.setText(title);
            size.setSubject(title);
        }
        CameraInfo.Camera camera = supercamera ? null : CameraInfo.last(context);
        String name, status;
        if (scope) {
            name = "DEPSTECH borescope";
            status = "Connected · Open the camera on the Pod for photos and video.";
        } else if (supercamera) {
            name = "DEPSTECH camera connected";
            status = "Use DEPSTECHCAM for this camera. Toolkit needs a USB Video Class (UVC) camera with YUY2 video.";
        } else if (camera == null) {
            name = connected ? "USB camera connected" : "No camera used yet";
            status = connected ? "Its details appear once it starts in the preview or on the Pod."
                    : "Plug a USB camera into the Pod's USB port.";
        } else {
            name = camera.name().isEmpty() ? "USB camera" : camera.name();
            status = (connected ? "Connected" : "Not connected · last used") + " · " + camera.id().toUpperCase(java.util.Locale.ROOT)
                    + " · uncompressed video";
        }
        if (!name.contentEquals(cameraName.getText())) cameraName.setText(name);
        if ((!supercamera || testPreview.getVisibility() != VISIBLE)
                && !status.contentEquals(cameraStatus.getText())) cameraStatus.setText(status);

        List<CameraInfo.Size> sizes = camera == null ? new ArrayList<>() : camera.sizes();
        if (scope) sizes = CameraInfo.SCOPE_SIZES;
        String key = scope ? CameraInfo.SCOPE_OUTPUT : camera == null ? "" : camera.id() + sizes;
        if (!key.equals(sizesFor)) {
            sizesFor = key;
            listed.clear();
            listed.addAll(sizes);
            CameraInfo.Size standard = scope ? CameraInfo.QHD : CameraInfo.defaultSize(sizes);
            String[] labels = new String[listed.size()];
            for (int i = 0; i < labels.length; i++)
                labels[i] = (scope ? listed.get(i).width() + " × " + listed.get(i).height() : listed.get(i).label())
                        + (listed.get(i).equals(standard) ? " (default)" : "");
            size.setOptions(labels);
        }
        boolean known = !listed.isEmpty();
        size.setVisibility(known ? VISIBLE : GONE);
        if (scope) {
            int index = listed.indexOf(CameraInfo.scopeSize(context));
            if (size.selectedIndex() != index) size.setSelectedIndex(index);
        } else if (known) {
            int[] chosen = CameraInfo.videoSize(context, camera.id());
            CameraInfo.Size standard = CameraInfo.defaultSize(listed);
            int index = listed.indexOf(standard);
            for (int i = 0; chosen != null && i < listed.size(); i++) if (listed.get(i).same(chosen[0], chosen[1])) index = i;
            if (index >= 0 && size.selectedIndex() != index) size.setSelectedIndex(index);
        }
        String note = scope ? "Full camera view saves at this size. Sizes above the camera input upscale the image without adding detail."
                : supercamera ? "No compatible video sizes available."
                : known ? "For the live picture, photos and videos. Larger sizes are slower."
                : "Sizes appear once the camera has started in the preview or on the Pod.";
        if (!note.contentEquals(sizeNote.getText())) sizeNote.setText(note);
    }

    /** The borescope's measured camera input, such as "1280 × 720 · 15.6 fps", as plain text; null or blank if not measured yet. */
    void setCameraInput(String text) {
        cameraInputText = text == null ? "" : text.trim();
        showCameraInput();
    }

    private void showCameraInput() {
        cameraInputHeading.setVisibility(scopeShown ? VISIBLE : GONE);
        cameraInput.setVisibility(scopeShown ? VISIBLE : GONE);
        boolean measured = !cameraInputText.isEmpty();
        String shown = measured ? cameraInputText : "Measured once the preview starts";
        if (!shown.contentEquals(cameraInput.getText())) cameraInput.setText(shown);
        cameraInput.setTextColor(measured ? PodUi.TEXT : PodUi.SECONDARY);
    }

    /** Standard USB cameras keep hardware picture controls; the borescope only has a software adjustment. */
    private void showPictureSection(boolean scope) {
        String title = scope ? "Brightness" : "USB camera picture settings";
        String text = scope
                ? "Brightness is adjusted in software and only while the camera is in use. It is not saved as a camera setting."
                : "Brightness, contrast and the other hardware controls changed on the Pod are kept for each standard USB camera.";
        if (!title.contentEquals(pictureHeading.getText())) pictureHeading.setText(title);
        if (!text.contentEquals(pictureNote.getText())) pictureNote.setText(text);
        reset.setVisibility(scope ? GONE : VISIBLE);
        resetNote.setVisibility(!scope && resetNote.getText().length() > 0 ? VISIBLE : GONE);
    }

    private void chooseSize(int index) {
        if (CameraInfo.SCOPE_OUTPUT.equals(sizesFor)) {
            if (index < 0 || index >= listed.size()) return;
            CameraInfo.Size picked = listed.get(index);
            if (picked.equals(CameraInfo.QHD)) CameraInfo.clearVideoSize(getContext(), CameraInfo.SCOPE_OUTPUT);
            else CameraInfo.setVideoSize(getContext(), CameraInfo.SCOPE_OUTPUT, picked.width(), picked.height());
            return;
        }
        CameraInfo.Camera camera = CameraInfo.last(getContext());
        if (camera == null || !sizesFor.equals(camera.id() + camera.sizes()) || index < 0 || index >= listed.size()) return;
        CameraInfo.Size picked = listed.get(index);
        if (picked.equals(CameraInfo.defaultSize(listed))) CameraInfo.clearVideoSize(getContext(), camera.id());
        else CameraInfo.setVideoSize(getContext(), camera.id(), picked.width(), picked.height());
        listener.sizeChanged();
    }

    private void refreshStyle() {
        int style = CameraStyle.get(getContext());
        if (styleSelector.selectedIndex() == style) return;
        styleSelector.setSelectedIndex(style);
        String description = CameraStyle.description(style);
        if (!description.contentEquals(styleNote.getText())) styleNote.setText(description);
        listener.styleChanged(style);
    }

    private TextView heading(String text) { return PodUi.readingText(getContext(), text, 14f, PodUi.TEXT); }

    void showTestDetails(String[] entries) {
        android.text.SpannableStringBuilder details = new android.text.SpannableStringBuilder();
        for (String entry : entries) {
            if (details.length() != 0) details.append("\n\n");
            int offset = details.length();
            details.append(entry);
            int resultStart = offset + entry.indexOf('\n') + 1;
            int resultEnd = android.text.TextUtils.indexOf(details, '\n', resultStart);
            if (resultEnd <= resultStart) continue;
            details.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    resultStart, resultEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            details.setSpan(new android.text.style.ForegroundColorSpan(PodUi.TEXT),
                    resultStart, resultEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        testDetails.setText(details);
    }

    private TextView body(String text) {
        TextView view = PodUi.text(getContext(), text, 13f, PodUi.SECONDARY);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setLineSpacing(0, 1.12f);
        return view;
    }

    /** Muted supporting copy, sized to its content. */
    private TextView note(String text) {
        TextView view = PodUi.text(getContext(), text, 12f, PodUi.SECONDARY);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setLineSpacing(0, 1.12f);
        return view;
    }

    private LayoutParams lp(int top) {
        LayoutParams params = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(top);
        return params;
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }
}
