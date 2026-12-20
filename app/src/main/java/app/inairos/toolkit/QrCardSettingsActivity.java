package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class QrCardSettingsActivity extends ToolkitActivity {
    private AppPreferences.QrType selectedType;
    private EditorDraft cleanDraft;
    private PodUi.Selector typeSelector;
    private EditText labelField;
    private EditText primaryField;
    private EditText secondaryField;
    private SecretField secondaryContainer;
    private EditText extraField;
    private EditText setupUrlField;
    private TextView privacyNote;
    private PodUi.Selector securityButton;
    private PodUi.Selector enterpriseContentButton;
    private int securityOffset;
    private WifiQrSecurity wifiSecurity = WifiQrSecurity.WPA;
    private PodPagePreview podPreview;
    private EditText identityField, anonymousField, domainField;
    private PodUi.Selector eapButton, phaseButton;
    private Button deleteButton, saveButton;
    private static final AppPreferences.QrType[] TYPES = AppPreferences.QrType.values();
    private static final WifiQrSecurity[] SECURITY_VALUES = {WifiQrSecurity.OPEN,WifiQrSecurity.OWE,WifiQrSecurity.WEP,
            WifiQrSecurity.WPA,WifiQrSecurity.SAE,WifiQrSecurity.EAP,WifiQrSecurity.ENTERPRISE_MANUAL,WifiQrSecurity.ENTERPRISE_192_MANUAL};
    private static final String[] SECURITY_LABELS = {"None", "Enhanced Open · compatibility limits", "WEP",
            "WPA/WPA2-Personal", "WPA3-Personal", "WPA/WPA2-Enterprise · compatible scanners only",
            "WPA3-Enterprise · manual setup or link", "WPA3-Enterprise 192-bit · manual setup or link"};
    /** A visible label above each field or picker; it follows the control's text and visibility. */
    private static final class FieldLabel {
        final TextView label; final View control; final EditText hintSource;
        FieldLabel(TextView label, View control, EditText hintSource) {
            this.label = label; this.control = control; this.hintSource = hintSource;
        }
    }
    private final java.util.List<FieldLabel> fieldLabels = new java.util.ArrayList<>();
    private LinearLayout enterpriseFields;
    private android.widget.CheckBox hiddenNetwork, compatibilityAck;
    private String eapMethod="PEAP", phaseMethod="MSCHAPV2";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        selectedType = AppPreferences.getQrType(this);
        wifiSecurity = WifiQrSecurity.fromStored(AppPreferences.getQrExtra(this));
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        setContentView(buildContent());
        loadStoredValues();
        cleanDraft=snapshotDraft();syncSave();
        if(getLastNonConfigurationInstance() instanceof EditorDraft draft){
            if(draft.baseline!=null)cleanDraft=draft.baseline;
            restoreDraft(draft);
        }
        PodUi.immersive(getWindow().getDecorView());
    }

    // Keep an unfinished form across rotation in memory only. Never serialize an
    // unsaved password into a Bundle, preferences, or a diagnostic log.
    private static final class EditorDraft {
        AppPreferences.QrType type;
        WifiQrSecurity security;
        String[] fields;
        String eap,phase;
        boolean hidden,acknowledged;
        EditorDraft baseline; // In-memory only; never a Bundle or preference.
    }

    @Override public Object onRetainNonConfigurationInstance() {
        EditorDraft draft=snapshotDraft();draft.baseline=cleanDraft;return draft;
    }

    private EditorDraft snapshotDraft() {
        EditorDraft draft=new EditorDraft();draft.type=selectedType;draft.security=wifiSecurity;
        draft.fields=new String[]{labelField.getText().toString(),primaryField.getText().toString(),
                secondaryField.getText().toString(),extraField.getText().toString(),setupUrlField.getText().toString(),
                identityField.getText().toString(),anonymousField.getText().toString(),domainField.getText().toString()};
        draft.eap=eapMethod;draft.phase=phaseMethod;
        draft.hidden=hiddenNetwork.isChecked();draft.acknowledged=compatibilityAck.isChecked();
        return draft;
    }

    // The Unsaved changes prompt offers Save (a value that doesn't pass its checks keeps you here).
    @Override protected boolean canSaveFromPrompt() { return true; }
    @Override protected boolean saveFromPrompt() { save(null, true); return false; }

    /** Header Save is available only while the editor differs from the saved card. */
    private void syncSave() { if (saveButton != null) saveButton.setEnabled(hasUnsavedChanges()); }

    @Override protected boolean hasUnsavedChanges() {
        if(cleanDraft==null)return false;
        EditorDraft now=snapshotDraft();
        return now.type!=cleanDraft.type||now.security!=cleanDraft.security
                ||!java.util.Arrays.equals(now.fields,cleanDraft.fields)
                ||!java.util.Objects.equals(now.eap,cleanDraft.eap)||!java.util.Objects.equals(now.phase,cleanDraft.phase)
                ||now.hidden!=cleanDraft.hidden||now.acknowledged!=cleanDraft.acknowledged;
    }

    private void restoreDraft(EditorDraft draft) {
        selectedType=draft.type;wifiSecurity=draft.security;
        EditText[] fields={labelField,primaryField,secondaryField,extraField,setupUrlField,identityField,anonymousField,domainField};
        for(int i=0;i<fields.length;i++)fields[i].setText(draft.fields[i]);
        eapMethod=draft.eap;phaseMethod=draft.phase;
        hiddenNetwork.setChecked(draft.hidden);compatibilityAck.setChecked(draft.acknowledged);
        configureFields();
    }

    @Override protected void onResume() {
        super.onResume();
        if (podPreview != null) podPreview.refresh();
        PodUi.immersive(getWindow().getDecorView());
    }

    private View buildContent() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(view -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.text(this, "QR Card", 20, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(
                0, PodUi.dp(this, 44), 1f));
        saveButton = PodUi.headerSaveButton(this, "Save QR Card");
        saveButton.setOnClickListener(view -> save());
        header.addView(saveButton, PodUi.headerSaveLayout(this));
        root.addView(PodUi.pageHeader(this,header,back,title,
                "Create the QR card shown on the Pod screen"),
                new LinearLayout.LayoutParams(-1,-2));

        PodUi.addFixedSectionGap(root);
        ScrollView scroll = new ToolkitScrollView(this);
        scroll.setPadding(PodUi.dp(this,30),0,PodUi.dp(this,38),PodUi.dp(this,24));
        scroll.setClipToPadding(false);
        ((ToolkitScrollView)scroll).setPalette(PodUi.SURFACE_RAISED,PodUi.BORDER,PodUi.BLUE);
        ((ToolkitScrollView)scroll).setAdaptiveRailPadding(PodUi.dp(this,30));
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        // The form sits in a page card like other settings, not directly on the starfield.
        content.setBackground(PodUi.pageCard(18, this));
        content.setPadding(PodUi.dp(this, 18), PodUi.dp(this, 8), PodUi.dp(this, 18),
                PodUi.dp(this, 18));

        typeSelector = new PodUi.Selector(this, "QR type", index -> applyType(TYPES[index]));
        String[] typeLabels = new String[TYPES.length];
        for (int index = 0; index < TYPES.length; index++) typeLabels[index] = TYPES[index].label;
        typeSelector.setOptions(typeLabels);
        addLabeled(content, "QR type", null, typeSelector, -2, 6);

        labelField = field("One-line scan description", false);
        labelField.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(48)});
        addLabeled(content, null, labelField, labelField, 48, 14);
        primaryField = field("Value", false);
        addLabeled(content, null, primaryField, primaryField, 48, 12);
        secondaryField = field("Additional value", false);
        secondaryContainer=new SecretField(secondaryField);
        secondaryContainer.protectWith(getWindow());
        addLabeled(content, null, secondaryField, secondaryContainer, 48, 12);
        extraField = field("Additional value", true);
        addLabeled(content, null, extraField, extraField, 66, 12);
        securityButton = new PodUi.Selector(this, "Wi-Fi security", index -> {
            if (index < securityOffset) return;
            WifiQrSecurity chosen = SECURITY_VALUES[index - securityOffset];
            if(wifiSecurity!=null&&wifiSecurity.setupLink()&&chosen.manualSetup())
                chosen=chosen.enterprise192()?WifiQrSecurity.ENTERPRISE_192_LINK:WifiQrSecurity.ENTERPRISE_LINK;
            if(!sameSecurity(chosen,wifiSecurity))selectSecurity(chosen);
            else configureFields();
        });
        addLabeled(content, "Wi-Fi security", null, securityButton, -2, 12);
        enterpriseContentButton=new PodUi.Selector(this,"QR content",i->{
            boolean strong=wifiSecurity.enterprise192();
            selectSecurity(i==1?(strong?WifiQrSecurity.ENTERPRISE_192_LINK:WifiQrSecurity.ENTERPRISE_LINK)
                    :(strong?WifiQrSecurity.ENTERPRISE_192_MANUAL:WifiQrSecurity.ENTERPRISE_MANUAL));
        });
        enterpriseContentButton.setOptions("Manual setup instructions · no URL needed","Organization setup link · HTTPS");
        addLabeled(content,"QR content",null,enterpriseContentButton,-2,12);
        setupUrlField=field("Organization’s Wi-Fi setup URL (https://…)",false);
        setupUrlField.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        addLabeled(content,null,setupUrlField,setupUrlField,48,12);
        enterpriseFields=new LinearLayout(this); enterpriseFields.setOrientation(LinearLayout.VERTICAL);
        identityField=field("Enterprise identity / username",false);
        anonymousField=field("Anonymous identity (optional)",false);
        domainField=field("Authentication server domain (optional; from administrator)",false);
        addLabeled(enterpriseFields,null,identityField,identityField,48,12);
        addLabeled(enterpriseFields,null,anonymousField,anonymousField,48,12);
        addLabeled(enterpriseFields,null,domainField,domainField,48,12);
        eapButton=new PodUi.Selector(this,"EAP method",i->{
            String[] methods=eapChoices();
            if(i>=methods.length)return;
            eapMethod=methods[i]; phaseMethod=hasPhase2()?"MSCHAPV2":""; configureFields();
        });
        addLabeled(enterpriseFields,"EAP method",null,eapButton,-2,12);
        phaseButton=new PodUi.Selector(this,"Phase 2 authentication",i->{
            String[] methods=phaseChoices();
            if(i>=methods.length)return;
            phaseMethod=methods[i];configureFields();
        });
        addLabeled(enterpriseFields,"Phase 2 authentication",null,phaseButton,-2,12);
        content.addView(enterpriseFields);
        hiddenNetwork=new android.widget.CheckBox(this); hiddenNetwork.setText("Hidden network"); hiddenNetwork.setTextColor(PodUi.TEXT);
        styleCheckBox(hiddenNetwork);hiddenNetwork.setOnCheckedChangeListener((box,checked)->syncSave());
        content.addView(hiddenNetwork, wrapLp(10));
        compatibilityAck=new android.widget.CheckBox(this); compatibilityAck.setText("I understand the scanner/security limitations below");
        compatibilityAck.setTextColor(PodUi.WARNING); styleCheckBox(compatibilityAck);compatibilityAck.setOnCheckedChangeListener((box,checked)->syncSave());
        content.addView(compatibilityAck, wrapLp(6));

        privacyNote = PodUi.text(this, "", 13, PodUi.WARNING);
        privacyNote.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        privacyNote.setLineSpacing(0, 1.12f);
        content.addView(privacyNote, wrapLp(12));

        deleteButton = PodUi.button(this, "Delete saved QR Card", false);
        deleteButton.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        deleteButton.setTextColor(new android.content.res.ColorStateList(
                new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{android.graphics.Color.rgb(119, 123, 132), PodUi.ERROR}));
        deleteButton.setBackground(PodUi.interactiveRect(android.graphics.Color.rgb(58, 30, 34),
                PodUi.ERROR, 17, this));
        deleteButton.setEnabled(AppPreferences.hasQrCard(this) || AppPreferences.qrDeletionNeedsCleanup(this));
        deleteButton.setOnClickListener(view -> confirmDelete());
        content.addView(deleteButton, lp(-1, 48, 12));

        TextView offline = PodUi.text(this,
                "The QR code is generated on the Pod. Nothing is uploaded.",
                12, PodUi.SECONDARY);
        offline.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams offlineParams = new LinearLayout.LayoutParams(-1, -2);
        offlineParams.topMargin = PodUi.dp(this, 10);
        content.addView(offline, offlineParams);

        LinearLayout previewColumn=new LinearLayout(this); previewColumn.setOrientation(LinearLayout.VERTICAL);
        previewColumn.setGravity(Gravity.CENTER_HORIZONTAL);
        previewColumn.addView(PodUi.text(this,"Saved QR Card · Pod preview",16,PodUi.TEXT));
        podPreview=new PodPagePreview(this, getWindow()); previewColumn.addView(podPreview,PodSetupLayout.previewMargins(this));
        previewColumn.addView(PodUi.readingText(this,"Save to update the preview. Scan a Wi-Fi password code on the Pod if this display cannot show it securely.",13,PodUi.SECONDARY),new LinearLayout.LayoutParams(-1,-2));
        ScrollView.LayoutParams setupParams = new ScrollView.LayoutParams(-1, -2);
        setupParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        PodSetupLayout setup = new PodSetupLayout(this,previewColumn,content);
        // Landscape Pod windows (about 700 units) show the preview beside the form.
        setup.setSideBySideFrom(600);
        // Narrow windows show the form first; the saved-card preview follows it.
        setup.setControlsFirstWhenStacked(true);
        scroll.addView(setup, setupParams);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    private static boolean sameSecurity(WifiQrSecurity first, WifiQrSecurity second) {
        if(first==second)return true;
        return first!=null&&second!=null&&(first.manualSetup()||first.setupLink())
                &&(second.manualSetup()||second.setupLink())&&first.enterprise192()==second.enterprise192();
    }

    private boolean hasPhase2(){return "PEAP".equals(eapMethod)||"TTLS".equals(eapMethod);}

    private void selectSecurity(WifiQrSecurity security) {
        boolean wasSetup=wifiSecurity!=null&&(wifiSecurity.setupLink()||wifiSecurity.manualSetup());
        wifiSecurity=security;
        if(security.manualSetup()&&security.enterprise192()){eapMethod="TLS";phaseMethod="";}
        else if(security==WifiQrSecurity.EAP&&"TLS".equals(eapMethod)){eapMethod="PEAP";phaseMethod="MSCHAPV2";}
        if(security.manualSetup())labelField.setText("Scan for manual Wi-Fi setup");
        else if(security.setupLink())labelField.setText("Scan to open Wi-Fi setup website");
        else if(wasSetup)labelField.setText(QrCard.defaultLabel(selectedType));
        compatibilityAck.setChecked(false);
        configureFields();
    }

    private EditText field(String hint, boolean multiline) {
        EditText field = new EditText(this);
        field.setHint(hint);
        // The visible label above the field shows this text; the hint remains for TalkBack.
        field.setHintTextColor(android.graphics.Color.TRANSPARENT);
        field.setId(View.generateViewId());
        field.setTextColor(PodUi.TEXT);
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                14f * PodUi.scale(this));
        field.setSingleLine(!multiline);
        field.setGravity(multiline ? Gravity.TOP | Gravity.START
                : Gravity.CENTER_VERTICAL | Gravity.START);
        field.setPadding(PodUi.dp(this, 14), PodUi.dp(this, multiline ? 8 : 0),
                PodUi.dp(this, 14), 0);
        field.setSaveEnabled(false);field.setSaveFromParentEnabled(false);
        field.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable s) { syncSave(); }
        });
        // The hover edge, and the focus ring while typing.
        field.setBackground(GlassSurface.field(this, 16));  // See-through, the blue ring while typing
        return field;
    }

    private void clearEditor() {
        selectedType = AppPreferences.QrType.WEBSITE;
        wifiSecurity = WifiQrSecurity.WPA;
        for (EditText field : new EditText[]{labelField, primaryField, secondaryField, extraField,
                setupUrlField, identityField, anonymousField, domainField}) {
            field.setText("");
            field.setError(null);
        }
        eapMethod = "PEAP"; phaseMethod = "MSCHAPV2";
        hiddenNetwork.setChecked(false); compatibilityAck.setChecked(false);
        configureFields();
        cleanDraft=snapshotDraft();syncSave();
    }

    private void confirmDelete() {
        String label = AppPreferences.getQrLabel(this);
        String name = label == null || label.isBlank() ? selectedType.label + " QR Card" : "\"" + label.trim() + "\"";
        ToolkitDialog.builder(this).setTitle("Delete saved QR Card?")
                .setMessage("Delete the saved QR Card " + name + " from this Pod? Its QR content will be removed and any changes in the editor will be cleared.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    boolean complete = AppPreferences.deleteQrCard(this);
                    if (!AppPreferences.hasQrCard(this)) {
                        clearEditor();
                        ControlOverlayService.refreshWidgetDeckPolicy(this);
                        if (podPreview != null) podPreview.refresh();
                    }
                    deleteButton.setEnabled(AppPreferences.hasQrCard(this) || AppPreferences.qrDeletionNeedsCleanup(this));
                    Toast.makeText(this, complete ? "QR Card deleted"
                            : AppPreferences.qrDeletionNeedsCleanup(this)
                                ? "QR Card hidden. Tap Delete again to finish removing saved data."
                                : "Could not delete QR Card", Toast.LENGTH_LONG).show();
                }).show();
    }

    private void loadStoredValues() {
        if (!AppPreferences.hasQrCard(this)) { clearEditor(); return; }
        labelField.setText(AppPreferences.getQrLabel(this));
        primaryField.setText(AppPreferences.getQrPrimary(this));
        if(selectedType==AppPreferences.QrType.WIFI&&wifiSecurity!=null&&wifiSecurity.setupLink()){
            setupUrlField.setText(AppPreferences.getQrPrimary(this));primaryField.setText("");
        }
        secondaryField.setText(AppPreferences.getQrSecondary(this));
        extraField.setText(AppPreferences.getQrExtra(this));
        org.json.JSONObject options=WifiQrSecurity.options(AppPreferences.getQrExtra(this));
        identityField.setText(options.optString("identity")); anonymousField.setText(options.optString("anonymous"));
        domainField.setText(options.optString("domain"));
        eapMethod=options.optString("eap","PEAP"); phaseMethod=options.optString("phase","MSCHAPV2");
        if(wifiSecurity!=null&&wifiSecurity.manualSetup()&&wifiSecurity.enterprise192()){eapMethod="TLS";phaseMethod="";}
        hiddenNetwork.setChecked(options.optBoolean("hidden",false));
        configureFields();
    }

    private void applyType(AppPreferences.QrType type) {
        if (selectedType != type) {
            selectedType = type;
            labelField.setText(QrCard.defaultLabel(selectedType));
            primaryField.setText(selectedType == AppPreferences.QrType.WEBSITE
                    ? "https://xrealguide.wixsite.com/unofficial" : "");
            secondaryField.setText("");
            extraField.setText(selectedType == AppPreferences.QrType.WIFI ? "WPA" : "");
            wifiSecurity = WifiQrSecurity.WPA;
        }
        configureFields();
    }

    private String[] eapChoices() {
        return wifiSecurity!=null&&wifiSecurity.manualSetup()
                ?new String[]{"PEAP","TTLS","PWD","TLS"}:new String[]{"PEAP","TTLS","PWD"};
    }

    private String[] phaseChoices() {
        return eapMethod.equals("TTLS")?new String[]{"MSCHAPV2","PAP","GTC"}:new String[]{"MSCHAPV2","GTC"};
    }

    /** Shows a stored value even if it is not one of the current choices, rather than a wrong one. */
    private static void showChoices(PodUi.Selector selector, String[] choices, String current) {
        int index = java.util.Arrays.asList(choices).indexOf(current);
        if (index < 0 && current != null && !current.isEmpty()) {
            String[] shown = java.util.Arrays.copyOf(choices, choices.length + 1);
            shown[choices.length] = current;
            selector.setOptions(shown);
            selector.setSelectedIndex(choices.length);
        } else {
            selector.setOptions(choices);
            selector.setSelectedIndex(Math.max(0, index));
        }
    }

    private void addLabeled(LinearLayout parent, String fixedLabel, EditText hintSource,
            View control, int heightDp, int gapDp) {
        TextView label = PodUi.readingText(this, fixedLabel == null ? "" : fixedLabel, 12,
                PodUi.SECONDARY);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setPadding(PodUi.dp(this, 2), 0, PodUi.dp(this, 2), 0);
        label.setImportantForAccessibility(hintSource == null
                ? View.IMPORTANT_FOR_ACCESSIBILITY_NO : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if (hintSource != null) label.setLabelFor(hintSource.getId());
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-1, -2);
        labelParams.topMargin = PodUi.dp(this, gapDp);
        parent.addView(label, labelParams);
        LinearLayout.LayoutParams controlParams = new LinearLayout.LayoutParams(-1,
                heightDp < 0 ? -2 : PodUi.dp(this, heightDp));
        controlParams.topMargin = PodUi.dp(this, 5);
        parent.addView(control, controlParams);
        fieldLabels.add(new FieldLabel(label, control, hintSource));
    }

    private LinearLayout.LayoutParams wrapLp(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = PodUi.dp(this, topDp);
        return params;
    }

    private void styleCheckBox(android.widget.CheckBox box) {
        box.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        box.setMinHeight(PodUi.dp(this, 44));
        box.setButtonTintList(new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{PodUi.BLUE, PodUi.SECONDARY}));
        PodUi.hoverSelf(box);  // Hover
    }

    private void syncFieldLabels() {
        for (FieldLabel item : fieldLabels) {
            if (item.hintSource != null) item.label.setText(item.hintSource.getHint());
            item.label.setVisibility(item.control.getVisibility());
        }
    }

    private void showSecurity() {
        int index = -1;
        for (int i = 0; i < SECURITY_VALUES.length; i++)
            if (sameSecurity(SECURITY_VALUES[i], wifiSecurity)) { index = i; break; }
        if (index < 0) {
            // Unknown or missing stored security: say so instead of showing "None".
            securityOffset = 1;
            String[] shown = new String[SECURITY_LABELS.length + 1];
            shown[0] = "Choose a supported type";
            System.arraycopy(SECURITY_LABELS, 0, shown, 1, SECURITY_LABELS.length);
            securityButton.setOptions(shown);
            securityButton.setSelectedIndex(0);
        } else {
            securityOffset = 0;
            securityButton.setOptions(SECURITY_LABELS);
            securityButton.setSelectedIndex(index);
        }
    }

    private void configureFields() {
        syncSave();
        typeSelector.setSelectedIndex(selectedType.ordinal());
        secondaryField.setVisibility(View.VISIBLE);
        extraField.setVisibility(View.VISIBLE);
        securityButton.setVisibility(selectedType == AppPreferences.QrType.WIFI ? View.VISIBLE : View.GONE);
        secondaryField.setInputType(InputType.TYPE_CLASS_TEXT);
        extraField.setSingleLine(false);
        boolean wifi=selectedType==AppPreferences.QrType.WIFI;
        boolean setupLink=wifi&&wifiSecurity!=null&&wifiSecurity.setupLink();
        boolean manual=wifi&&wifiSecurity!=null&&wifiSecurity.manualSetup();
        enterpriseContentButton.setVisibility(manual||setupLink?View.VISIBLE:View.GONE);
        enterpriseContentButton.setSelectedIndex(setupLink?1:0);
        setupUrlField.setVisibility(setupLink?View.VISIBLE:View.GONE);
        primaryField.setVisibility(setupLink?View.GONE:View.VISIBLE);
        enterpriseFields.setVisibility(wifi&&(wifiSecurity==WifiQrSecurity.EAP||manual)?View.VISIBLE:View.GONE);
        identityField.setHint(manual?"Identity / username (optional; visible in QR)":"Enterprise identity / username");
        domainField.setVisibility(manual&&!"PWD".equals(eapMethod)?View.VISIBLE:View.GONE);
        anonymousField.setVisibility(!"TLS".equals(eapMethod)&&!"PWD".equals(eapMethod)?View.VISIBLE:View.GONE);
        hiddenNetwork.setVisibility(wifi&&!setupLink?View.VISIBLE:View.GONE);
        compatibilityAck.setVisibility(wifi&&(wifiSecurity==WifiQrSecurity.EAP||wifiSecurity==WifiQrSecurity.OWE)?View.VISIBLE:View.GONE);
        boolean fixedTls=manual&&wifiSecurity.enterprise192();
        if(fixedTls){eapButton.setOptions("TLS · required for 192-bit");eapButton.setSelectedIndex(0);}
        else showChoices(eapButton,eapChoices(),eapMethod);
        eapButton.setEnabled(!fixedTls);
        showChoices(phaseButton,phaseChoices(),phaseMethod);
        phaseButton.setVisibility(hasPhase2()?View.VISIBLE:View.GONE);
        switch (selectedType) {
            case WEBSITE -> {
                primaryField.setHint("Website URL");
                secondaryField.setVisibility(View.GONE);
                extraField.setVisibility(View.GONE);
            }
            case WIFI -> {
                primaryField.setHint("Wi-Fi network name (SSID)");
                secondaryField.setHint("Wi-Fi password");
                secondaryField.setInputType(InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                extraField.setVisibility(View.GONE);
                showSecurity();
                secondaryField.setVisibility(wifiSecurity != null && !wifiSecurity.passwordRequired() ? View.GONE : View.VISIBLE);
            }
            case TEXT -> {
                primaryField.setHint("Message or text");
                secondaryField.setVisibility(View.GONE);
                extraField.setVisibility(View.GONE);
            }
            case CONTACT -> {
                primaryField.setHint("Contact name");
                secondaryField.setHint("Phone number");
                extraField.setHint("Email address");
                extraField.setSingleLine(true);
            }
            case EMAIL -> {
                primaryField.setHint("Email address");
                secondaryField.setHint("Subject (optional)");
                extraField.setHint("Message (optional)");
            }
            case PHONE -> {
                primaryField.setHint("Phone number");
                secondaryField.setHint("SMS message (blank means call)");
                extraField.setVisibility(View.GONE);
            }
            case LOCATION -> {
                primaryField.setHint("Latitude");
                secondaryField.setHint("Longitude");
                extraField.setHint("Location label (optional)");
                extraField.setSingleLine(true);
            }
        }
        secondaryContainer.setSecret(selectedType==AppPreferences.QrType.WIFI);
        if (selectedType==AppPreferences.QrType.WIFI) CredentialDisplay.privateEntry(secondaryField);
        secondaryContainer.setVisibility(secondaryField.getVisibility());
        syncFieldLabels();
        privacyNote.setText(manual
                ? "Scanning shows text instructions, not a Join Wi-Fi action. No website is required. Enter these settings manually on the scanning phone; its camera will not fill them automatically.\n\n"
                    +(fixedTls?"192-bit requires EAP-TLS and compatible CA/client credentials. Select the user certificate and its private key on the scanning phone. "
                        :"TLS".equals(eapMethod)?"Select the user certificate and its private key on the scanning phone. "
                        :"Enter your password only on the scanning phone. ")
                    +(!"PWD".equals(eapMethod)?"Use your administrator’s trusted CA and server domain. Never disable certificate validation.\n\n":"\n\n")
                    +"Only the setup details are shared. No passwords, certificates or private keys are included. Identity and domain fields are optional, saved locally, and visible to anyone scanning this code."
                :setupLink
                ? "Optional: enter an HTTPS setup link provided by your network administrator. Scanning opens that website; it does not directly join Wi-Fi or install certificates.\n\nNo website? Choose Manual setup instructions above. Do not include passwords or private enrollment tokens in a publicly displayed link."
                : selectedType == AppPreferences.QrType.WIFI
                ? (wifiSecurity != null && !wifiSecurity.passwordRequired() ? "No password is included. "
                    : "Anyone scanning this code can read its Wi-Fi password. Stored encrypted on this Pod. ")
                    + (wifiSecurity==WifiQrSecurity.OWE ? "Enhanced Open uses the shared no-password QR format. It cannot enforce encryption; some scanners may treat it as an ordinary open network. Verify Enhanced Open on the scanning device before connecting."
                    : wifiSecurity==WifiQrSecurity.EAP ? "Enterprise QR support varies; many phone cameras cannot join from this code. It does not include CA certificates, server domain validation or client certificates. Complete trusted certificate/domain setup on the receiving device; never disable certificate validation. Identity fields are saved locally; the password is encrypted."
                    : wifiSecurity==WifiQrSecurity.SAE ? "Requires a scanner and device supporting WPA3-Personal (SAE)."
                    : wifiSecurity==WifiQrSecurity.WEP ? "WEP is legacy security. Scanner support varies." : "Scanner support varies by device.")
                : "Only show this page when you want nearby devices to scan it.");
    }

    private void save() { save(null, false); }

    private void save(EditorDraft approved, boolean close) {
        String label = labelField.getText().toString().trim();
        String primary = primaryField.getText().toString();
        if (selectedType != AppPreferences.QrType.WIFI) primary = primary.trim();
        String secondary = secondaryField.getText().toString();
        String extra = extraField.getText().toString().trim();
        if (selectedType == AppPreferences.QrType.WIFI) {
            if (wifiSecurity == null) { securityButton.requestFocus();
                Toast.makeText(this, "Choose a supported security type", Toast.LENGTH_SHORT).show(); return; }
            if((wifiSecurity==WifiQrSecurity.OWE||wifiSecurity==WifiQrSecurity.EAP)&&!compatibilityAck.isChecked()) {
                Toast.makeText(this,"Read and acknowledge the compatibility note",Toast.LENGTH_LONG).show();return;
            }
            if(wifiSecurity.setupLink()){
                primary=setupUrlField.getText().toString().trim();
                if(!WifiQrSecurity.validSetupUrl(primary)){setupUrlField.setError("Enter a valid HTTPS setup URL without embedded login credentials");return;}
                if(label.isBlank())label="Scan to open Wi-Fi setup website";
            }
            if(wifiSecurity.manualSetup()&&label.isBlank())label="Scan for manual Wi-Fi setup";
            org.json.JSONObject options=new org.json.JSONObject();
            try {
                options.put("security",wifiSecurity.token);options.put("hidden",!wifiSecurity.setupLink()&&hiddenNetwork.isChecked());
                if(wifiSecurity==WifiQrSecurity.EAP||wifiSecurity.manualSetup()){
                    if(wifiSecurity==WifiQrSecurity.EAP&&identityField.getText().toString().isBlank()){identityField.setError("Enter your enterprise identity");return;}
                    options.put("identity",identityField.getText().toString());options.put("anonymous",anonymousField.getText().toString());
                    options.put("eap",eapMethod);options.put("phase",hasPhase2()?phaseMethod:"");
                    if(wifiSecurity.manualSetup()){
                        options.put("domain","PWD".equals(eapMethod)?"":domainField.getText().toString().trim());
                        if("TLS".equals(eapMethod)||"PWD".equals(eapMethod))options.put("anonymous","");
                        String error=EnterpriseWifiSetup.validationError(primary,wifiSecurity,options);
                        if(!error.isEmpty()){Toast.makeText(this,error,Toast.LENGTH_LONG).show();return;}
                    }
                }
            } catch(org.json.JSONException failure){Toast.makeText(this,"Could not prepare Wi-Fi options",Toast.LENGTH_SHORT).show();return;}
            extra = options.toString();
            if (!wifiSecurity.passwordRequired()) secondary = "";
            else if (secondary.isEmpty()) { secondaryField.setError("Enter the network password"); return; }
            if (!wifiSecurity.setupLink() && primary.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 32) {
                primaryField.setError("Network name exceeds 32 bytes"); return;
            }
        }
        if (primary.isBlank()) {
            Toast.makeText(this, "Enter the main QR value", Toast.LENGTH_SHORT).show();
            return;
        }
        if(selectedType==AppPreferences.QrType.WIFI && QrCard.payload(selectedType,primary,secondary,extra).isEmpty()) {
            Toast.makeText(this,"Check the enterprise authentication settings",Toast.LENGTH_LONG).show();return;
        }
        if (selectedType == AppPreferences.QrType.LOCATION && secondary.trim().isBlank()) {
            Toast.makeText(this, "Enter both latitude and longitude",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (selectedType == AppPreferences.QrType.WEBSITE
                && !primary.contains(":")) primary = "https://" + primary;
        if (label.isBlank()) label = QrCard.defaultLabel(selectedType);
        if (QrCard.payload(selectedType, primary, secondary, extra)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 500) {
            (selectedType==AppPreferences.QrType.WIFI&&wifiSecurity!=null&&wifiSecurity.setupLink()?setupUrlField:primaryField)
                    .setError("Shorten the QR content for the small Pod screen (500 encoded bytes maximum)"); return;
        }
        if (selectedType == AppPreferences.QrType.WIFI && wifiSecurity.passwordRequired()
                && QrCard.savedContainsWifiPassword(this)
                && !primary.equals(AppPreferences.getQrPrimary(this))
                && secondary.equals(AppPreferences.getQrSecondary(this))
                && (approved == null || !java.util.Arrays.equals(approved.fields, snapshotDraft().fields)
                        || approved.security != wifiSecurity)) {
            EditorDraft reviewed = snapshotDraft();
            ToolkitDialog.builder(this).setTitle("Use the saved password?")
                    .setMessage("The network name changed. Anyone who scans this card can read the previous network’s password.")
                    .setNegativeButton("Edit password", (dialog, which) -> {
                        secondaryField.requestFocus();
                        secondaryField.selectAll();
                    })
                    .setPositiveButton("Use saved password", (dialog, which) -> save(reviewed, close)).show();
            return;
        }
        if (!AppPreferences.setQrCard(this, selectedType, label, primary, secondary, extra)) {
            deleteButton.setEnabled(AppPreferences.hasQrCard(this) || AppPreferences.qrDeletionNeedsCleanup(this));
            ControlOverlayService.refreshWidgetDeckPolicy(this);
            if (podPreview != null) podPreview.refresh();
            Toast.makeText(this, "Could not finish saving QR Card. Your editor is kept; try Save again.", Toast.LENGTH_LONG).show(); return;
        }
        ControlOverlayService.refreshWidgetDeckPolicy(this);
        deleteButton.setEnabled(true);
        if (selectedType == AppPreferences.QrType.WIFI && !wifiSecurity.passwordRequired()) secondaryField.setText("");
        cleanDraft=snapshotDraft();syncSave();
        Toast.makeText(this, "QR Card saved", Toast.LENGTH_SHORT).show();
        if (close) { finishToolkitNavigation(); return; }
        if(podPreview!=null) podPreview.refresh();
    }

    private LinearLayout.LayoutParams lp(int width, int heightDp, int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                width < 0 ? ViewGroup.LayoutParams.MATCH_PARENT : PodUi.dp(this, width),
                PodUi.dp(this, heightDp));
        params.topMargin = PodUi.dp(this, topDp);
        return params;
    }
}
