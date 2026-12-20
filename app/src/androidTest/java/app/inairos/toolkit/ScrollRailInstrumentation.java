package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Bundle;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.MotionEvent;
import android.widget.ScrollView;

/** Isolated view checks: no activity, dialog or system input injection. */
public final class ScrollRailInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        final Throwable[] failure = new Throwable[1];
        runOnMainSync(() -> {
            try {
                if(!"1".equals(Class.forName("android.os.SystemProperties").getMethod("get",String.class)
                        .invoke(null,"ro.kernel.qemu")))throw new AssertionError("Isolated emulator required");
                long nowMillis = System.currentTimeMillis();
                TvRemoteDevices.init(getTargetContext());
                for(boolean saved:new boolean[]{true,false})for(int width:new int[]{260,340,500}){
                    PairedDeviceRow row=new PairedDeviceRow(getTargetContext(),"A longer streaming device name for wrapping",saved);
                    row.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),width),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                    row.layout(0,0,row.getMeasuredWidth(),row.getMeasuredHeight());
                    if(row.getHeight()<PodUi.dp(getTargetContext(),80)||!row.isFocusable()||!row.isClickable())
                        throw new AssertionError("Device row must be a generous accessible target");
                    if(row.getChildAt(0).getRight()>row.getChildAt(1).getLeft()
                            ||row.getChildAt(1).getRight()>row.getWidth()-row.getPaddingRight())
                        throw new AssertionError("Device action overlaps name or edge");
                    android.graphics.drawable.Drawable normal=row.getBackground().getCurrent();
                    row.setHovered(true);row.refreshDrawableState();
                    if(row.getBackground().getCurrent()==normal)throw new AssertionError("Device row has no hover feedback");
                    final boolean[] clicked={false};row.setOnClickListener(v->clicked[0]=true);row.performClick();
                    if(!clicked[0])throw new AssertionError("Device row action not clickable");
                }
                byte[] remoteMessage=TvRemoteWire.message(10,TvRemoteWire.message(1,85,2,3));
                if(TvRemoteWire.decode(remoteMessage).child(10).number(1)!=85
                        ||TvRemoteWire.decode(remoteMessage).child(10).number(2)!=3
                        ||TvRemoteWire.mediaKey(0)!=0||TvRemoteWire.mediaKey(1)!=85||TvRemoteWire.mediaKey(6)!=86)
                    throw new AssertionError("TV media-key encoding");
                for(byte[] invalid:new byte[][]{new byte[]{10,9,1},new byte[]{0},new byte[]{(byte)128}}){
                    boolean rejected=false;try{TvRemoteWire.decode(invalid);}catch(java.io.IOException expected){rejected=true;}
                    if(!rejected)throw new AssertionError("Invalid TV protocol frame accepted");
                }
                if(TvRemoteDevices.control("tv:missing",1))throw new AssertionError("Missing TV accepted command");
                if(!TvRemoteDevices.pairingFailure(new java.io.IOException("wrapper",new java.security.cert.CertificateException("identity")))
                        ||TvRemoteDevices.pairingFailure(new java.net.SocketTimeoutException())
                        ||!TvRemoteDevices.connectionFailure(new java.net.SocketTimeoutException()).contains("Retrying"))
                    throw new AssertionError("Offline and identity failures must remain distinct");
                if(NetworkCastMedia.pollInterval("tv:device","receiver",false)!=Long.MAX_VALUE
                        ||NetworkCastMedia.pollInterval("tv:device","receiver",true)!=3000
                        ||NetworkCastMedia.pollInterval("net:receiver|transport|1","receiver",false)!=3000
                        ||NetworkCastMedia.pollInterval("net:other|transport|1","receiver",false)!=30000
                        ||NetworkCastMedia.pollInterval("","receiver",false)!=3000)
                    throw new AssertionError("Active-source Cast query policy");
                int pairedBefore=TvRemoteDevices.devices().size();
                String testId="test-"+java.util.UUID.randomUUID();
                TvRemoteDevices.Device testTv=new TvRemoteDevices.Device(testId,"Test TV","192.168.1.1",6466,"test-only-missing-alias","AA==","");
                try{
                    TvRemoteDevices.save(testTv);TvRemoteDevices.rename(testTv.key(),"Renamed TV");
                    if(TvRemoteDevices.devices().size()!=pairedBefore+1||!"Renamed TV".equals(TvRemoteDevices.device(testTv.key()).name))
                        throw new AssertionError("TV storage changed other devices");
                    if(TvRemoteDevices.control(testTv.key(),1))throw new AssertionError("Unselected TV accepted control");
                    TvRemoteDevices.replacePairing(testTv,new TvRemoteDevices.Device(testId,"Should not replace saved name",
                            "192.168.1.2",6466,"test-only-replacement-alias","BB==","test-service"));
                    if(!"Renamed TV".equals(TvRemoteDevices.device(testTv.key()).name)
                            ||!"test-only-replacement-alias".equals(TvRemoteDevices.device(testTv.key()).alias)
                            ||TvRemoteDevices.devices().size()!=pairedBefore+1)
                        throw new AssertionError("Re-pair must preserve saved name and ID without duplicates");
                    boolean staleRejected=false;
                    try{TvRemoteDevices.replacePairing(testTv,testTv);}catch(java.io.IOException expected){staleRejected=true;}
                    if(!staleRejected||!"test-only-replacement-alias".equals(TvRemoteDevices.device(testTv.key()).alias))
                        throw new AssertionError("Stale pairing overwrote the newer identity");
                }finally{TvRemoteDevices.forget(testTv.key());}
                if(TvRemoteDevices.devices().size()!=pairedBefore)throw new AssertionError("Forget removed wrong TV");
                java.io.ByteArrayOutputStream frame=new java.io.ByteArrayOutputStream();
                CastWire.field(frame,2,"receiver-0");CastWire.field(frame,6,"{}");
                if(!"receiver-0".equals(CastWire.decode(frame.toByteArray())[2]))throw new AssertionError("Cast frame decode");
                for(byte[] malformed:new byte[][]{new byte[]{18,10,1},new byte[]{(byte)128},new byte[]{0}}){
                    boolean rejected=false;try{CastWire.decode(malformed);}catch(java.io.IOException expected){rejected=true;}
                    if(!rejected)throw new AssertionError("Malformed Cast frame accepted");
                }
                org.json.JSONObject cast=new org.json.JSONObject().put("mediaSessionId",7).put("playerState","PLAYING").put("currentTime",5).put("supportedMediaCommands",3);
                if(!"PAUSE".equals(NetworkCastMedia.controlMessage(cast,1).getString("type"))
                        ||NetworkCastMedia.controlMessage(cast,4).getDouble("currentTime")!=0
                        ||!"STOP".equals(NetworkCastMedia.controlMessage(cast,6).getString("type"))
                        ||NetworkCastMedia.controlMessage(cast,6).getLong("mediaSessionId")!=7
                        ||NetworkCastMedia.controlMessage(cast,2)!=null)throw new AssertionError("Cast control guards");
                cast.put("supportedMediaCommands",0);
                if(NetworkCastMedia.controlMessage(cast,1)!=null||NetworkCastMedia.actions(cast)!=(android.media.session.PlaybackState.ACTION_STOP|MediaWidgetLayout.NO_TRACKS))
                    throw new AssertionError("Cast Stop must not require the Pause flag");
                for(String state:new String[]{"PLAYING","PAUSED","BUFFERING"}){
                    cast.put("playerState",state);
                    if(NetworkCastMedia.controlMessage(cast,6)==null)throw new AssertionError("Loaded Cast Stop unavailable");
                }
                for(String state:new String[]{"IDLE","UNKNOWN",""}){
                    cast.put("playerState",state);
                    if(NetworkCastMedia.controlMessage(cast,6)!=null)throw new AssertionError("Idle/unknown Cast Stop allowed");
                }
                cast.put("playerState","PLAYING").put("mediaSessionId",-1);
                if(NetworkCastMedia.controlMessage(cast,6)!=null)throw new AssertionError("Invalid-session Cast Stop allowed");
                if(MediaSourcePicker.actionAt(false,208,100,0,0)!=80
                        // Back moved into the shared header. The old spot must be inert.
                        ||MediaSourcePicker.actionAt(true,100,90,0,0)!=-1
                        ||MediaSourcePicker.actionAt(true,266.5f,95,0,0)!=87
                        ||MediaSourcePicker.actionAt(true,266.5f,95,30,0)!=-1
                        ||MediaSourcePicker.actionAt(true,266.5f,95,0,-23)!=-1
                        ||MediaSourcePicker.actionAt(false,326,95,0,0)!=87
                        ||MediaSourcePicker.actionAt(true,208,130,0,0)!=84
                        ||MediaSourcePicker.actionAt(true,208,210,0,0)!=85
                        ||MediaSourcePicker.actionAt(true,208,270,0,0)!=86
                        ||MediaSourcePicker.actionAt(true,208,200,0,-60)!=83
                        ||MediaSourcePicker.actionAt(true,127,335,0,0)!=82
                        ||MediaSourcePicker.actionAt(true,289,335,0,0)!=83
                        ||MediaSourcePicker.actionAt(true,208,335,0,0)!=-1
                        ||MediaSourcePicker.actionAt(false,208,230,0,0)!=-1)
                    throw new AssertionError("Media picker hit zones overlap controls or miss rows");
                java.lang.reflect.Method consider=RemoteCastNotificationService.class.getDeclaredMethod("consider",android.service.notification.StatusBarNotification.class);
                consider.setAccessible(true);
                java.lang.reflect.Method clearSources=RemoteCastNotificationService.class.getDeclaredMethod("clearCandidate",String.class);
                clearSources.setAccessible(true);
                RemoteCastNotificationService fakeListener=new RemoteCastNotificationService();
                // A real listener receives a base context before loading its saved source.
                var attach=android.content.ContextWrapper.class.getDeclaredMethod("attachBaseContext",android.content.Context.class);
                attach.setAccessible(true);
                attach.invoke(fakeListener,getTargetContext());
                String previousChoice=AppPreferences.getMediaSourceChoice(getTargetContext());
                android.app.Notification notice=new android.app.Notification.Builder(getTargetContext(),"test")
                        .setContentTitle("Test media").setCategory(android.app.Notification.CATEGORY_TRANSPORT).build();
                android.service.notification.StatusBarNotification firstSource=new android.service.notification.StatusBarNotification(
                        "com.google.android.gms","com.google.android.gms",1,"test-a",1000,0,0,notice,android.os.Process.myUserHandle(),1);
                android.service.notification.StatusBarNotification secondSource=new android.service.notification.StatusBarNotification(
                        "com.google.android.gms","com.google.android.gms",2,"test-b",1000,0,0,notice,android.os.Process.myUserHandle(),2);
                try{
                    AppPreferences.setMediaSourceChoice(getTargetContext(),"@auto-playing");
                    int otherSources=RemoteCastNotificationService.sourceCount();
                    consider.invoke(fakeListener,firstSource);
                    RemoteCastNotificationService.pickerAction(80);
                    String[][] rows=RemoteCastNotificationService.pickerRows(getTargetContext());
                    if(rows.length<2||!"Auto (playing)".equals(rows[0][0])||!"selected".equals(rows[0][3])
                            ||!"Cast notification".equals(rows[1][1])||!rows[1][3].isEmpty())
                        throw new AssertionError("Auto row or first source incorrect");
                    RemoteCastNotificationService.pickerAction(85);
                    consider.invoke(fakeListener,secondSource);
                    if(RemoteCastNotificationService.sourceCount()!=2+otherSources
                            ||!firstSource.getKey().equals(RemoteCastNotificationService.selectedSourceKey()))
                        throw new AssertionError("New source changed selected player");
                    RemoteCastNotificationService.pickerAction(80);
                    rows=RemoteCastNotificationService.pickerRows(getTargetContext());
                    if(rows.length!=3||rows[1].length!=4||!"Cast notification".equals(rows[1][1])
                            ||!"Cast notification".equals(rows[2][1])||!rows[0][3].isEmpty()
                            ||!"selected".equals(rows[1][3])||!rows[2][3].isEmpty())
                        throw new AssertionError("Source labels or selected-row state incorrect");
                    RemoteCastNotificationService.pickerAction(86);
                    if(!secondSource.getKey().equals(RemoteCastNotificationService.selectedSourceKey()))
                        throw new AssertionError("Picker chose wrong player");
                    clearSources.invoke(null,secondSource.getKey());
                    if(!secondSource.getKey().equals(RemoteCastNotificationService.selectedSourceKey()))throw new AssertionError("Disconnect silently switched player");
                    RemoteCastNotificationService.pickerAction(80);
                    boolean foundLost=false;
                    for(int page=0;page<RemoteCastNotificationService.pickerPageCount();page++){
                        for(String[] row:RemoteCastNotificationService.pickerRows(getTargetContext())){
                            if("selected".equals(row[3])){
                                foundLost=true;
                                if(!row[2].startsWith("Disconnected")||!"Cast notification".equals(row[1]))
                                    throw new AssertionError("Disconnected selection lost its connection label");
                            }
                        }
                        RemoteCastNotificationService.pickerAction(83);
                    }
                    if(!foundLost)throw new AssertionError("Disconnected source missing after reopening picker");
                    for(int i=10;i<15;i++)consider.invoke(fakeListener,new android.service.notification.StatusBarNotification(
                            "com.google.android.gms","com.google.android.gms",i,"page-"+i,1000,0,0,notice,android.os.Process.myUserHandle(),i));
                    RemoteCastNotificationService.pickerAction(80);
                    if(RemoteCastNotificationService.pickerCanPage(-1)||!RemoteCastNotificationService.pickerCanPage(1))
                        throw new AssertionError("Incorrect first-page navigation");
                    for(int i=0;i<20;i++)RemoteCastNotificationService.pickerAction(83);
                    if(RemoteCastNotificationService.pickerPage()!=RemoteCastNotificationService.pickerPageCount()
                            ||RemoteCastNotificationService.pickerCanPage(1))throw new AssertionError("Paging exceeded final page");
                    for(int i=0;i<20;i++)RemoteCastNotificationService.pickerAction(82);
                    if(RemoteCastNotificationService.pickerPage()!=1)throw new AssertionError("Paging exceeded first page");
                    RemoteCastNotificationService.pickerAction(81);
                    if(RemoteCastNotificationService.pickerOpen)throw new AssertionError("Header Back did not close picker");
                }finally{
                    AppPreferences.setMediaSourceChoice(getTargetContext(),previousChoice);
                    clearSources.invoke(null,(Object)null);
                    RemoteCastNotificationService.pickerAction(81);
                }
                if(AppPreferences.areStandaloneGesturesAllowed(getTargetContext()))
                    throw new AssertionError("Standalone custom gestures must remain unavailable");
                android.widget.LinearLayout cardSource=new android.widget.LinearLayout(getTargetContext());
                View[] sampleCards=new View[5];
                for(int i=0;i<5;i++){sampleCards[i]=new View(getTargetContext());sampleCards[i].setMinimumHeight(60+i*20);cardSource.addView(sampleCards[i]);}
                SettingsCardsLayout cardGrid=new SettingsCardsLayout(getTargetContext(),cardSource);
                for(int width:new int[]{500,800,1500,500}){
                    cardGrid.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),width),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                    cardGrid.layout(0,0,cardGrid.getMeasuredWidth(),cardGrid.getMeasuredHeight());
                    int columns=width>=720?2:1;
                    if(cardGrid.getChildCount()!=columns||cardGrid.getMeasuredWidth()>PodUi.dp(getTargetContext(),SettingsCardsLayout.MAX_CARD_GRID_WIDTH_DP))
                        throw new AssertionError("Settings cards must reflow and cap width");
                    for(int i=0;i<5;i++){
                        android.view.ViewGroup stack=(android.view.ViewGroup)cardGrid.getChildAt(i%columns);
                        View card=stack.getChildAt(i/columns);
                        if(card!=sampleCards[i]||card.getHeight()!=60+i*20)
                            throw new AssertionError("Cards must keep natural height and stable order");
                        if(i>=columns&&card.getTop()-stack.getChildAt(i/columns-1).getBottom()!=PodUi.dp(getTargetContext(),11))
                            throw new AssertionError("Independent card gap must stay consistent");
                    }
                }
                android.widget.TextView reading=PodUi.readingText(getTargetContext(),"Instructions wrap from the leading edge",13,PodUi.SECONDARY);
                if(reading.getGravity()!=(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL))
                    throw new AssertionError("Reading text must use start alignment");
                if(PodUi.text(getTargetContext(),"42",18,PodUi.TEXT).getGravity()!=android.view.Gravity.CENTER)
                    throw new AssertionError("Centered captions must remain centered");
                android.widget.LinearLayout fixedPage=new android.widget.LinearLayout(getTargetContext());
                fixedPage.setOrientation(android.widget.LinearLayout.VERTICAL);
                PodUi.addFixedSectionGap(fixedPage);
                View gap=fixedPage.getChildAt(0);
                if(gap.getLayoutParams().height!=PodUi.dp(getTargetContext(),11)
                        ||gap.isClickable()||gap.isFocusable()
                        ||gap.getImportantForAccessibility()!=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        ||gap.getBackground()!=null)
                    throw new AssertionError("Fixed separator must be transparent, compact and non-interactive");
                for(WifiQrSecurity link:new WifiQrSecurity[]{WifiQrSecurity.ENTERPRISE_LINK,WifiQrSecurity.ENTERPRISE_192_LINK}){
                    String url="https://example.org/wifi/setup?network=staff";
                    String config=new org.json.JSONObject().put("security",link.token).toString();
                    if(!QrCard.payload(AppPreferences.QrType.WIFI,url,"must-not-leak",config).equals(url))
                        throw new AssertionError("Enterprise setup must encode only its URL");
                    if(WifiQrSecurity.fromStored(config)!=link||link.passwordRequired())throw new AssertionError("Setup-link state mismatch");
                    for(String invalid:new String[]{"http://example.org","javascript:alert(1)","https://user:password@example.org","https://","not a url"})
                        if(!QrCard.payload(AppPreferences.QrType.WIFI,invalid,"",config).isEmpty())throw new AssertionError("Invalid setup URL accepted");
                }
                WidgetHelpIcon helpIcon=new WidgetHelpIcon(getTargetContext());
                if(helpIcon.getBackground()!=null||!helpIcon.isClickable()||!helpIcon.isFocusable()
                        ||!"Widget help & troubleshooting".contentEquals(helpIcon.getTooltipText()))
                    throw new AssertionError("Help icon must be borderless and accessible");
                android.widget.LinearLayout editorPreview=new android.widget.LinearLayout(getTargetContext());
                android.widget.LinearLayout editorControls=new android.widget.LinearLayout(getTargetContext());
                android.widget.LinearLayout editorHead=new android.widget.LinearLayout(getTargetContext());
                android.widget.LinearLayout editorTail=new android.widget.LinearLayout(getTargetContext());
                editorPreview.setMinimumHeight(PodUi.dp(getTargetContext(),500));editorControls.setMinimumHeight(PodUi.dp(getTargetContext(),900));
                WidgetEditorLayout editor=new WidgetEditorLayout(getTargetContext(),editorHead,editorPreview,editorTail,editorControls,true);
                for(int width:new int[]{500,900,1400,500}){
                    editor.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),width),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),650),View.MeasureSpec.EXACTLY));
                    editor.layout(0,0,editor.getMeasuredWidth(),editor.getMeasuredHeight());
                    if(editor.getChildCount()!=(width>=720?2:1))throw new AssertionError("Widget editor did not reflow");
                    // The cap applies to content; the editor adds its 24-unit side margins outside it.
                    if(editor.getMeasuredWidth()-editor.getPaddingLeft()-editor.getPaddingRight()>PodUi.dp(getTargetContext(),1224))throw new AssertionError("Wide editor exceeds width cap");
                    if(editorPreview.getParent()==null||editorControls.getParent()==null
                            ||editorHead.getParent()==null||editorTail.getParent()==null)throw new AssertionError("Reflow lost editor content");
                    editor.restoreScroll(width>=720?new int[]{0,100}:new int[]{100,0});
                    editor.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),width),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),650),View.MeasureSpec.EXACTLY));
                    editor.layout(0,0,editor.getMeasuredWidth(),editor.getMeasuredHeight());
                    if(editor.scrollPositions()[width>=720?1:0]!=100)throw new AssertionError("Widget editor lost restored scroll position");
                }
                // Since 608 a wide Interact editor puts the circle in its own column beside the controls.
                WidgetEditorLayout interactEditor=new WidgetEditorLayout(getTargetContext(),
                        new android.widget.LinearLayout(getTargetContext()),
                        new android.widget.FrameLayout(getTargetContext()),
                        new android.widget.LinearLayout(getTargetContext()),
                        new android.widget.LinearLayout(getTargetContext()),false);
                interactEditor.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),1400),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),650),View.MeasureSpec.EXACTLY));
                if(interactEditor.getMeasuredWidth()-interactEditor.getPaddingLeft()-interactEditor.getPaddingRight()
                        >PodUi.dp(getTargetContext(),WidgetEditorLayout.MAX_WIDTH_DP)
                        ||interactEditor.getChildCount()!=2)
                    throw new AssertionError("Wide Interact editor should put the circle beside the controls");
                WidgetEditorLayout noPreview=new WidgetEditorLayout(getTargetContext(),
                        new android.widget.LinearLayout(getTargetContext()),null,
                        new android.widget.LinearLayout(getTargetContext()),
                        new android.widget.LinearLayout(getTargetContext()),false);
                noPreview.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),1400),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),650),View.MeasureSpec.EXACTLY));
                if(noPreview.getMeasuredWidth()-noPreview.getPaddingLeft()-noPreview.getPaddingRight()
                        !=PodUi.dp(getTargetContext(),600)||noPreview.getChildCount()!=1)
                    throw new AssertionError("Editor without a preview keeps one bounded column");
                android.widget.LinearLayout setupPreview=new android.widget.LinearLayout(getTargetContext());
                android.widget.LinearLayout setupControls=new android.widget.LinearLayout(getTargetContext());
                PodSetupLayout setup=new PodSetupLayout(getTargetContext(),setupPreview,setupControls);
                for(int available:new int[]{500,900,1400,500}){
                    setup.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),available),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),800),View.MeasureSpec.AT_MOST));
                    if(setup.getMeasuredWidth()>PodUi.dp(getTargetContext(),PodSetupLayout.MAX_WIDTH_DP))
                        throw new AssertionError("Setup canvas exceeds bounded width");
                    if(setup.getOrientation()!=(available<720?android.widget.LinearLayout.VERTICAL:android.widget.LinearLayout.HORIZONTAL))
                        throw new AssertionError("Setup columns do not reflow at actual width");
                    if(available>=1100&&setupPreview.getLayoutParams().width!=PodUi.dp(getTargetContext(),PodSetupLayout.WIDE_PREVIEW_DP))
                        throw new AssertionError("Wide setup preview column did not grow");
                }
                android.widget.EditText secretText=new android.widget.EditText(getTargetContext());
                secretText.setText("test-secret");secretText.setSelection(3);
                SecretField secretControl=new SecretField(secretText);
                if(!(secretText.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod))
                    throw new AssertionError("Secret starts revealed");
                secretControl.getChildAt(1).performClick();
                if(secretText.getTransformationMethod()!=CredentialDisplay.MASK||secretText.getSelectionStart()!=3||!"test-secret".contentEquals(secretText.getText()))
                    throw new AssertionError("A field without a protected window must stay masked and retain the cursor");
                secretControl.getChildAt(1).performClick();
                if(!(secretText.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod))
                    throw new AssertionError("Hide did not mask secret");
                secretControl.setSecret(false);
                if(secretControl.getChildAt(1).getVisibility()!=View.GONE||secretText.getTransformationMethod()!=null)
                    throw new AssertionError("Non-secret field retains password controls");
                for(String method:new String[]{"PEAP","TTLS","PWD"}) {
                    org.json.JSONObject config=new org.json.JSONObject();
                    config.put("security","WPA2-EAP"); config.put("eap",method);
                    config.put("phase",method.equals("TTLS")?"PAP":"MSCHAPV2");
                    config.put("identity","test;user");config.put("anonymous","anon@example.invalid");config.put("hidden",true);
                    String payload=QrCard.payload(AppPreferences.QrType.WIFI,"Lab;Network","test;password",config.toString());
                    com.google.zxing.client.result.ParsedResult parsed=com.google.zxing.client.result.ResultParser.parseResult(
                        new com.google.zxing.Result(payload,null,null,com.google.zxing.BarcodeFormat.QR_CODE));
                    if(!(parsed instanceof com.google.zxing.client.result.WifiParsedResult))throw new AssertionError("Enterprise QR parse failed");
                    com.google.zxing.client.result.WifiParsedResult network=(com.google.zxing.client.result.WifiParsedResult)parsed;
                    if(!"test;user".equals(network.getIdentity())||!method.equals(network.getEapMethod())
                        ||!"test;password".equals(network.getPassword())||!network.isHidden())throw new AssertionError("Enterprise fields did not round-trip");
                }
                String sae=QrCard.payload(AppPreferences.QrType.WIFI,"Lab","password","SAE");
                if(!sae.startsWith("WIFI:T:SAE;"))throw new AssertionError("SAE must not downgrade to WPA");
                String owe=QrCard.payload(AppPreferences.QrType.WIFI,"Lab","must-not-leak","OWE");
                if(!owe.equals("WIFI:T:nopass;S:Lab;;"))throw new AssertionError("OWE compatibility encoding or password omission failed");
                if(!QrCard.payload(AppPreferences.QrType.WIFI,"Lab","pw","WPA3-EAP").isEmpty())throw new AssertionError("Unknown enterprise mode silently converted");
                if(WifiQrSecurity.fromStored("WPA")!=WifiQrSecurity.WPA||WifiQrSecurity.fromStored("nopass")!=WifiQrSecurity.OPEN)
                    throw new AssertionError("Legacy Wi-Fi saved card migration failed");
                android.widget.LinearLayout.LayoutParams previewMargins=PodSetupLayout.previewMargins(getTargetContext());
                if(previewMargins.topMargin!=PodUi.dp(getTargetContext(),20)
                        ||previewMargins.bottomMargin!=previewMargins.topMargin)
                    throw new AssertionError("Pod previews need equal outer spacing");
                Bitmap qrPreview=PodWidgetDeckActivity.renderPageBitmap(getTargetContext(),null,"",PodWidgetDeckActivity.DeckState.empty(),4);
                if(qrPreview.getWidth()!=416)
                    throw new AssertionError("QR preview not a circular Pod frame");
                qrPreview.recycle();
                Bitmap chrome=PodWidgetDeckActivity.renderAndroidPreviewChrome(getTargetContext());
                if(chrome.getWidth()!=416)
                    throw new AssertionError("Widget preview chrome outside Pod circle");
                chrome.recycle();
                PodPagePreview circular=new PodPagePreview(getTargetContext());
                int previewSpec=View.MeasureSpec.makeMeasureSpec(PodUi.dp(getTargetContext(),600),View.MeasureSpec.EXACTLY);
                circular.measure(previewSpec,previewSpec);
                if(circular.getMeasuredWidth()!=PodUi.dp(getTargetContext(),480))
                    throw new AssertionError("Wide QR preview did not grow app-side");
                circular.layout(0,0,circular.getMeasuredWidth(),circular.getMeasuredHeight());
                Bitmap circularImage=Bitmap.createBitmap(circular.getWidth(),circular.getHeight(),Bitmap.Config.ARGB_8888);
                circular.draw(new Canvas(circularImage));
                if(android.graphics.Color.alpha(circularImage.getPixel(0,0))!=0)
                    throw new AssertionError("QR preview extends beyond circle");
                circular.refresh(); circularImage.recycle();
                PodWidgetDeckWindowView sketch = new PodWidgetDeckWindowView(getTargetContext(), new PodWidgetDeckWindowView.Host() {
                    public void onExit() {} public void onMediaAction(String token,int a) {} public void onVolume(int d) {}
                    public void onWidgetAction(int a) {} public void onHaptic() {} public void onPageChanged() {}
                    public void onVisualChanged() {}
                    public void onSketchSettingsChanged(int b,int e,int c,int bg,int m,boolean eraser) {}
                });
                try {
                    sketch.setEnabledPages(new int[]{0,5,6}); sketch.showPage(5);
                    // Only the strip under the canvas changes pages, so drawing near the rim never does.
                    sketch.handleRawPointer(MotionEvent.ACTION_DOWN,20,208);
                    sketch.handleRawPointer(MotionEvent.ACTION_MOVE,170,208);
                    sketch.handleRawPointer(MotionEvent.ACTION_UP,170,208);
                    if (sketch.getPage()!=5) throw new AssertionError("Side rim swipe switched page");
                    sketch.handleRawPointer(MotionEvent.ACTION_DOWN,140,SketchNavigation.Y);
                    sketch.handleRawPointer(MotionEvent.ACTION_MOVE,210,SketchNavigation.Y);
                    sketch.handleRawPointer(MotionEvent.ACTION_UP,280,SketchNavigation.Y);
                    sketch.handleRawGesture(140,SketchNavigation.Y,280,SketchNavigation.Y,160);
                    if (sketch.getPage()!=0) throw new AssertionError("Bottom strip swipe did not navigate");
                    sketch.showPage(5);
                    sketch.handleRawPointer(MotionEvent.ACTION_DOWN,180,208);
                    sketch.handleRawPointer(MotionEvent.ACTION_MOVE,280,208);
                    sketch.handleRawPointer(MotionEvent.ACTION_UP,280,208);
                    if (sketch.getPage()!=5) throw new AssertionError("Drawing switched page");
                } finally { sketch.release(); }
                for (int[] dimensions : new int[][]{{60,60},{260,220},{600,120},{120,600},{1024,1024},{1024,220}}) {
                    for (int percent : new int[]{25,50,100}) {
                        float factor = AndroidWidgetStore.fitScale(dimensions[0],dimensions[1],percent);
                        if (dimensions[0]*factor > 260.01f || dimensions[1]*factor > 220.01f || factor<=0 || factor>1)
                            throw new AssertionError("Fitted widget leaves safe area");
                    }
                }
                if (Math.abs(AndroidWidgetStore.fitScale(600,120,50)*2-AndroidWidgetStore.fitScale(600,120,100))>0.0001f)
                    throw new AssertionError("Visual scaling is not proportional");
                android.appwidget.AppWidgetProviderInfo large = new android.appwidget.AppWidgetProviderInfo();
                large.minWidth=600; large.minHeight=400; large.resizeMode=0;
                if (!AndroidWidgetStore.fits(large)) throw new AssertionError("Scalable widget rejected");
                large.minWidth=2048;
                if (AndroidWidgetStore.fits(large)) throw new AssertionError("Oversized layout accepted");
                String rejection = (nowMillis/1000.0)+" 1827 1827 W ActivityManager: locked startProcess:org.example.widget hostingType:service process not running";
                if (!WidgetProviderCheck.rejected(rejection,"org.example.widget",nowMillis-1000)
                        || WidgetProviderCheck.rejected(rejection,"org.example",nowMillis-1000)
                        || WidgetProviderCheck.rejected(rejection,"org.example.widget",nowMillis+1000)
                        || WidgetProviderCheck.rejected("Loading", "org.example.widget",nowMillis-1000))
                    throw new AssertionError("Provider rejection filtering incorrect");
                ToolkitScrollView scroll = new ToolkitScrollView(getTargetContext());
                View content = new View(getTargetContext());
                content.setMinimumHeight(1800);
                scroll.addView(content, new ScrollView.LayoutParams(-1, 1800));
                scroll.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY));
                scroll.layout(0, 0, 600, 600);
                Bitmap image = Bitmap.createBitmap(600,600,Bitmap.Config.ARGB_8888);
                scroll.draw(new Canvas(image));
                if (!scroll.canScrollVertically(1) || scroll.isVerticalScrollBarEnabled())
                    throw new AssertionError("Overflow or native scrollbar incorrect child="+content.getHeight()+" viewport="+scroll.getHeight()+" native="+scroll.isVerticalScrollBarEnabled());
                scroll.scrollTo(0, 400);
                scroll.draw(new Canvas(image));
                if (scroll.getScrollY() != 400) throw new AssertionError("Cannot scroll");
                // The slim rail is centred in its gutter; sample its centre line.
                int x=600-PodUi.dp(getTargetContext(),ScrollRailMetrics.CENTER);
                if (android.graphics.Color.alpha(image.getPixel(x,300))==0)
                    throw new AssertionError("Rail missing after scrolling");
                long now=android.os.SystemClock.uptimeMillis();
                for (int action : new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}) {
                    MotionEvent event=MotionEvent.obtain(now,now,action,x, action==MotionEvent.ACTION_DOWN?300:450,0);
                    scroll.dispatchTouchEvent(event); event.recycle();
                }
                if (scroll.getScrollY() <=400) throw new AssertionError("Rail drag did not advance");
                image.recycle();
            } catch (Throwable error) { failure[0]=error; }
        });
        result.putString("result", failure[0]==null ? "PASS: widget fit bounds/proportions, rejection filtering and scroll rail" : failure[0].toString());
        finish(failure[0]==null ? -1 : 0,result);
    }
}
