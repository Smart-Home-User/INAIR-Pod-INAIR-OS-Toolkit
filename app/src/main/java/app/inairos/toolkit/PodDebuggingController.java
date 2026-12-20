package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.util.HashSet;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.json.JSONObject;

/** One visible, bounded native pairing session. No system-only app broadcasts. */
final class PodDebuggingController {
    interface Remote{void request(int action,String owner,Consumer<String> result);}
    interface PairEvents{void port(int port);void lost();void replaced();void failure();}
    interface Discovery{void checkIdle(String ip,Consumer<String> result);void start(String service,String ip,PairEvents events);void stop();}
    private final Context context;
    private final Remote remote;
    private final Runnable changed;
    private final Supplier<String> ipSource;
    private final Discovery discovery;
    private final Handler main=new Handler(Looper.getMainLooper());
    final PodDebuggingWidget.State state=new PodDebuggingWidget.State();
    private boolean visible,busy,preparing,reading,receivedSnapshot;
    private int generation,lastDiagnostic=-1;
    private int deferredAction,deferredMode,deferredEnabled;
    private String deferredDevice="";
    private String owner="",resolving="",forgetting="";
    private final HashSet<String> pairBaseline=new HashSet<>();
    private long deadline,forgetDeadline;
    private String listSession="", forgetSession="", forgetResult="";
    private final HashSet<String> expectedRemaining=new HashSet<>();
    private boolean completeList;
    private int missingReads,presentReads;
    private final Runnable forgetTimeout=this::forgetTimedOut;
    private void forgetTimedOut(){
        if(!visible || forgetting.isEmpty())return;
        finishForget(timeoutMessage());
        if(state.mode==PodDebuggingWidget.CLIENTS)state.message=forgetResult;
        changed.run();
    }

    private String timeoutMessage(){
        return presentReads>=2 ? PodDebuggingWidget.STILL_LISTED : "Forget not confirmed · refresh";
    }
    private void finishForget(String result){
        main.removeCallbacks(forgetTimeout);
        forgetting="";forgetSession="";missingReads=0;presentReads=0;expectedRemaining.clear();
        forgetResult=result;
    }

    private void updateForget(JSONObject data,int action,boolean accepted){
        String incoming=data.optString("listSession");
        boolean valid=WirelessDebuggingBackend.validToken(incoming);
        boolean replaced=valid&&!listSession.isEmpty()&&!listSession.equals(incoming);
        if(valid)listSession=incoming;
        HashSet<String> ids=new HashSet<>();
        completeList=valid&&!data.optBoolean("listDeferred")&&state.clientsKnown&&state.available&&data.optBoolean("completeList",false)
                &&data.optJSONArray("clients")!=null&&data.optJSONArray("clients").length()==state.clients.size();
        for(PodDebuggingWidget.Client client:state.clients)
            if(client.id.isEmpty()||!ids.add(client.id))completeList=false;
        if(replaced || (PodDebuggingWidget.STILL_LISTED.equals(forgetResult)
                &&completeList&&!ids.contains(state.detailId)))forgetResult="";
        if(replaced&&(state.mode==PodDebuggingWidget.DETAIL||state.mode==PodDebuggingWidget.CONFIRM_FORGET)){
            clearDeferred();state.mode=PodDebuggingWidget.CLIENTS;state.detailId="";
            forgetResult="Forget cancelled · select again";
        }
        if(!forgetting.isEmpty()){
            if((action==WirelessDebuggingBackend.FORGET&&!accepted)||replaced
                    ||(valid&&!incoming.equals(forgetSession))){
                finishForget("Forget not confirmed · refresh");
            }else if(SystemClock.elapsedRealtime()>=forgetDeadline){
                finishForget(timeoutMessage());
            }else if(action==WirelessDebuggingBackend.READ && accepted && completeList){
                presentReads=ids.contains(forgetting)?presentReads+1:0;
                missingReads=ids.equals(expectedRemaining)?missingReads+1:0;
                if(missingReads>=2)finishForget(PodDebuggingWidget.NO_LONGER_LISTED);
            }else{missingReads=0;presentReads=0;}
        }
        if(state.mode==PodDebuggingWidget.CLIENTS){
            if(!forgetting.isEmpty())state.message="Forgetting device…";
            else if(!forgetResult.isEmpty())state.message=forgetResult;
        }
    }
    private final Runnable refresh=()->query();
    private final Runnable timeout=()->endPairing("Pairing expired",true);
    private final Runnable resolveTimeout=()->endPairing("Pairing port unavailable · try again",true);
    PodDebuggingController(Context context,Remote remote,Runnable changed){this(context,remote,changed,()->WirelessDebuggingNetwork.ip(context));}
    PodDebuggingController(Context context,Remote remote,Runnable changed,Supplier<String> ipSource){this(context,remote,changed,ipSource,new WirelessPairingDiscovery(context));}
    PodDebuggingController(Context context,Remote remote,Runnable changed,Supplier<String> ipSource,Discovery discovery){this.context=context;this.remote=remote;this.changed=changed;this.ipSource=ipSource;this.discovery=discovery;state.keepAwake=WidgetScreenAwakeSettings.enabled(context);}
    void visible(boolean value){if(visible==value)return;visible=value;
        if(!value){generation++;main.removeCallbacks(refresh);endPairing("",true);finishForget("");listSession="";completeList=false;state.mode=0;state.clearPrivate();busy=false;reading=false;state.busy=false;clearDeferred();return;}
        receivedSnapshot=false;
        query();
    }
    void action(int action){
        if(!visible)return;
        if(action==PodDebuggingWidget.KEEP_AWAKE&&state.mode==0){state.keepAwake=!state.keepAwake;WidgetScreenAwakeSettings.set(context,state.keepAwake);changed.run();ControlOverlayService.refreshWidgetDeckPolicy(context);return;}
        if(action==PodDebuggingWidget.BACK){
            clearDeferred();
            if(state.mode==PodDebuggingWidget.CONFIRM_FORGET){state.mode=PodDebuggingWidget.DETAIL;changed.run();return;}
            if(state.mode==PodDebuggingWidget.DETAIL){state.mode=PodDebuggingWidget.CLIENTS;changed.run();return;}
            endPairing("",true);state.mode=0;changed.run();return;
        }
        if(action>=PodDebuggingWidget.CLIENT_BASE&&action<PodDebuggingWidget.CLIENT_BASE+PodDebuggingWidget.CLIENT_ROWS&&state.mode==PodDebuggingWidget.CLIENTS){
            if(!forgetting.isEmpty())return;
            forgetResult="";int index=state.first+action-PodDebuggingWidget.CLIENT_BASE;if(index>=state.clients.size())return;
            PodDebuggingWidget.Client client=state.clients.get(index);state.detailName=client.name;state.detailId=client.id;
            state.detailConnected=client.connected;state.detailKnown=client.known;state.detailScroll=0;state.mode=PodDebuggingWidget.DETAIL;changed.run();return;
        }
        if(action==PodDebuggingWidget.DEVICES){state.mode=PodDebuggingWidget.CLIENTS;state.first=0;query();changed.run();return;}
        if(action==PodDebuggingWidget.NEXT||action==PodDebuggingWidget.PREVIOUS){
            if(state.mode==PodDebuggingWidget.DETAIL){int lines=PodDebuggingWidget.wrap(SafeBitmapText.get(context),state.detailName,14,246).size();state.detailScroll=Math.max(0,Math.min(Math.max(0,lines-PodDebuggingWidget.DETAIL_LINES),state.detailScroll+(action==PodDebuggingWidget.NEXT?PodDebuggingWidget.DETAIL_LINES:-PodDebuggingWidget.DETAIL_LINES)));}
            else state.first=Math.max(0,Math.min(Math.max(0,state.clients.size()-PodDebuggingWidget.CLIENT_ROWS),state.first+(action==PodDebuggingWidget.NEXT?PodDebuggingWidget.CLIENT_ROWS:-PodDebuggingWidget.CLIENT_ROWS)));changed.run();return;}
        if(action==PodDebuggingWidget.REFRESH){
            if(state.mode==PodDebuggingWidget.CLIENTS)forgetResult="";
            if(busy&&reading){state.busy=true;changed.run();}else query(true);return;
        }
        if(busy){
            // A quiet READ must not eat a deliberate tap. Keep one intent until it completes.
            if(reading&&!state.busy&&deferredAction==0&&action>=PodDebuggingWidget.TOGGLE&&action<=PodDebuggingWidget.FORGET){
                deferredAction=action;deferredMode=state.mode;deferredEnabled=state.enabled;deferredDevice=state.detailId;
                state.busy=true;changed.run();
            }
            return;
        }
        if(action==PodDebuggingWidget.ASK_FORGET&&state.mode==PodDebuggingWidget.DETAIL&&state.canForget()){
            state.mode=PodDebuggingWidget.CONFIRM_FORGET;changed.run();return;
        }
        if(action==PodDebuggingWidget.FORGET&&state.mode==PodDebuggingWidget.CONFIRM_FORGET&&state.canForget()){
            if(!forgetting.isEmpty())return;
            state.mode=PodDebuggingWidget.CLIENTS;
            if(!completeList||listSession.isEmpty()){
                forgetResult="Forget unavailable · refresh";state.message=forgetResult;changed.run();return;
            }
            forgetResult="";forgetting=state.detailId;forgetSession=listSession;missingReads=0;presentReads=0;
            expectedRemaining.clear();
            for(PodDebuggingWidget.Client client:state.clients)
                if(!forgetting.equals(client.id))expectedRemaining.add(client.id);
            forgetDeadline=SystemClock.elapsedRealtime()+10_000;
            main.postDelayed(forgetTimeout,10_000);
            request(WirelessDebuggingBackend.FORGET,forgetting);return;
        }
        if(action==PodDebuggingWidget.TOGGLE){if(!state.available)return;
            if(state.enabled==1){state.mode=PodDebuggingWidget.CONFIRM_OFF;changed.run();}
            else request(WirelessDebuggingBackend.ENABLE,"");return;}
        if(action==PodDebuggingWidget.DISABLE&&state.mode==PodDebuggingWidget.CONFIRM_OFF){state.mode=0;request(WirelessDebuggingBackend.DISABLE,"");return;}
        if(action==PodDebuggingWidget.START_PAIR&&state.mode==0&&state.enabled==1&&state.available){
            owner=UUID.randomUUID().toString();state.clearPrivate();state.mode=PodDebuggingWidget.PAIRING;
            pairBaseline.clear();for(PodDebuggingWidget.Client client:state.clients)if(!client.id.isEmpty())pairBaseline.add(client.id);
            deadline=SystemClock.elapsedRealtime()+120_000;state.seconds=120;
            main.removeCallbacks(timeout);main.postDelayed(timeout,120_000);
            String token=owner;int epoch=generation;preparing=true;busy=true;state.busy=true;changed.run();
            discovery.checkIdle(state.ip,issue->{
                if(!visible||epoch!=generation||!token.equals(owner)||state.mode!=PodDebuggingWidget.PAIRING)return;
                preparing=false;busy=false;state.busy=false;
                if(!issue.isEmpty()){endPairing(issue,false);changed.run();return;}
                request(WirelessDebuggingBackend.PAIR,token);
            });
        }
    }
    void query(){query(false);}
    private void query(boolean manual){if(visible&&!busy)request(WirelessDebuggingBackend.READ,owner,manual||!receivedSnapshot);}
    private void request(int action,String token){
        request(action,token,true);
    }
    private void request(int action,String token,boolean announce){
        if(!visible||busy)return;busy=true;reading=action==WirelessDebuggingBackend.READ;state.busy=announce;int epoch=generation;
        if(announce)changed.run();
        remote.request(action,token,result->{if(!visible||generation!=epoch)return;
            busy=false;reading=false;state.busy=false;if(action==WirelessDebuggingBackend.READ)receivedSnapshot=true;
            boolean accepted=true;JSONObject data;
            try{data=new JSONObject(result==null?"{}":result);accepted=data.optBoolean("actionOk",!data.has("error"));
                // Preserve the last list while Android saves. A deferred response is
                // never evidence that any device has disappeared.
                boolean pending=accepted&&!forgetting.isEmpty()&&data.optBoolean("listDeferred")
                        &&forgetSession.equals(data.optString("listSession"))&&data.optBoolean("available");
                String ip;
                try{ip=ipSource.get();}catch(RuntimeException unavailable){ip="";}
                data.put("ip",ip==null?"":ip);
                state.parse(data.toString(),pending);
            }catch(Exception invalid){data=new JSONObject();state.parse("{\"error\":\"Debugging status unavailable\"}");accepted=false;}
            updateForget(data,action,accepted);
            if(state.mode==PodDebuggingWidget.PAIRING){
                if(!accepted||state.enabled!=1||!state.available)endPairing(!accepted?state.message:"Pairing connection unavailable",true);
                else{
                    String code=data.optString("pairingCode"),service=data.optString("pairingService");
                    if(code.matches("[0-9]{6}")&&WirelessDebuggingBackend.serviceName(owner).equals(service)){
                        state.code=code;if(resolving.isEmpty())resolve(service);
                    }else endPairing("Pairing session ended · try again",false);
                }
            }
            int diagnostic=(state.available?1:0)|((state.enabled+1)<<1)|(state.ip.isEmpty()?0:8)|(state.port>0?16:0)|(state.clientsKnown?32:0);
            if(diagnostic!=lastDiagnostic){lastDiagnostic=diagnostic;
                Log.i("INAIRDebugging","Visible status: access="+(state.available?"ready":"unavailable")
                        +" switch="+(state.enabled==1?"on":state.enabled==0?"off":"unknown")
                        +" ip="+(!state.ip.isEmpty())+" connectionPort="+(state.port>0)+" deviceList="+state.clientsKnown);
            }
            state.seconds=(int)Math.max(0,(deadline-SystemClock.elapsedRealtime()+999)/1000);
            changed.run();main.removeCallbacks(refresh);
            // Allow consecutive complete reads after a slow or missing reply,
            // without extending the deadline or sending another removal.
            long delay=forgetting.isEmpty()?3000:action==WirelessDebuggingBackend.FORGET
                    ? WirelessDebuggingBackend.SAVE_GRACE_MS : 1500;
            main.postDelayed(refresh,delay);
            if(deferredAction!=0){
                int pending=deferredAction;boolean current=state.mode==deferredMode&&state.enabled==deferredEnabled&&state.detailId.equals(deferredDevice);
                clearDeferred();
                if(current)action(pending);else{state.message="Status changed · try again";changed.run();}
            }
        });
    }
    private void clearDeferred(){deferredAction=0;deferredDevice="";}
    private void resolve(String service){
        resolving=service;String token=owner;int epoch=generation;
        main.removeCallbacks(resolveTimeout);main.postDelayed(resolveTimeout,12_000);
        discovery.start(service,state.ip,new PairEvents(){
            private boolean current(){return visible&&epoch==generation&&token.equals(owner)&&state.mode==PodDebuggingWidget.PAIRING;}
            public void port(int port){if(!current()||port<1||port>65535)return;state.pairPort=port;main.removeCallbacks(resolveTimeout);changed.run();}
            public void lost(){if(!current())return;
                boolean added=false;for(PodDebuggingWidget.Client client:state.clients)if(!client.id.isEmpty()&&!pairBaseline.contains(client.id))added=true;
                endPairing(added?"Device paired":"Pairing ended · check Devices",false);
            }
            public void replaced(){if(current())endPairing("Pairing changed · use Android settings",false);}
            public void failure(){if(current())endPairing("Pairing port unavailable · try again",true);}
        });
    }
    private void endPairing(String message,boolean cancel){
        main.removeCallbacks(timeout);main.removeCallbacks(resolveTimeout);discovery.stop();resolving="";
        if(preparing){preparing=false;busy=false;state.busy=false;}
        String token=owner;owner="";state.clearPrivate();pairBaseline.clear();
        if(!token.isEmpty())remote.request(cancel?WirelessDebuggingBackend.CANCEL:WirelessDebuggingBackend.RELEASE,token,ignored->{});
        if(state.mode==PodDebuggingWidget.PAIRING)state.mode=0;
        state.message=message;if(visible){changed.run();main.removeCallbacks(refresh);main.postDelayed(refresh,3000);}
    }
    void close(){visible(false);}
}
