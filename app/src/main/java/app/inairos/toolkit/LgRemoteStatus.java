package app.inairos.toolkit;

import org.json.*;
import java.util.*;
import static app.inairos.toolkit.WebOsWire.RemoteRequest.*;

/** Only commands and input identifiers reported by this connection may reach the selected LG TV. */
final class LgRemoteStatus {
    static final String LIVE_TV="com.webos.app.livetv", HOME="com.webos.app.home";
    record Input(String id,String label,String app,boolean disconnected){}
    final List<Input> inputs;
    final String foreground;
    final int volume;
    final Boolean muted;
    final boolean live;

    LgRemoteStatus(List<Input> inputs,String foreground,int volume,Boolean muted,boolean live){
        this.inputs=List.copyOf(inputs);this.foreground=foreground;this.volume=volume;this.muted=muted;this.live=live;
    }
    LgRemoteStatus withMute(boolean on){return new LgRemoteStatus(inputs,foreground,volume,on,live);}
    LgRemoteStatus withInput(String id){
        String app=inputs.stream().filter(input->input.id.equals(id)).map(Input::app).findFirst().orElse("");
        return new LgRemoteStatus(inputs,app.isEmpty()?"com.webos.app."+id:app,volume,muted,false);
    }
    boolean same(LgRemoteStatus other){
        return other!=null && inputs.equals(other.inputs) && foreground.equals(other.foreground)
                && volume==other.volume && Objects.equals(muted,other.muted) && live==other.live;
    }
    private static JSONObject optional(WebOsWire wire,WebOsWire.RemoteRequest op) throws Exception{
        try{return wire.request(op,null);}catch(UnsupportedOperationException ignored){return new JSONObject();}
    }
    static LgRemotePanel.PowerState power(WebOsWire wire) throws Exception {
        return switch(optional(wire, POWER_STATE).optString("state")){
            case "Active", "Screen Saver" -> LgRemotePanel.PowerState.ON;
            case "Active Standby", "Power Off", "Suspend" -> LgRemotePanel.PowerState.STANDBY;
            default -> LgRemotePanel.PowerState.UNKNOWN;
        };
    }
    static LgRemoteStatus read(WebOsWire wire) throws Exception{
        JSONObject audio=optional(wire,AUDIO);
        JSONObject nested=audio.optJSONObject("volumeStatus");
        int level=nested==null?audio.optInt("volume",-1):nested.optInt("volume",audio.optInt("volume",-1));
        Boolean mute=muteState(nested);
        if(mute==null)mute=muteState(audio);
        if(mute==null)mute=muteState(optional(wire,AUDIO_STATUS));
        if(mute==null)mute=muteState(optional(wire,MUTE_STATUS));
        String app=optional(wire,FOREGROUND).optString("appId","");
        boolean live=LIVE_TV.equalsIgnoreCase(app) && optional(wire,CHANNEL).has("channelId");
        List<Input> inputs;
        try{inputs=readInputs(wire);}catch(UnsupportedOperationException unavailable){inputs=List.of();}
        return new LgRemoteStatus(inputs,app,level>=0&&level<=100?level:-1,mute,live);
    }
    /** Only what choosing the next input needs (the app in front, Live TV and the inputs): no sound reads. */
    static LgRemoteStatus inputsOnly(WebOsWire wire) throws Exception{
        String app=optional(wire,FOREGROUND).optString("appId","");
        boolean live=LIVE_TV.equalsIgnoreCase(app) && optional(wire,CHANNEL).has("channelId");
        List<Input> inputs;
        try{inputs=readInputs(wire);}catch(UnsupportedOperationException unavailable){inputs=List.of();}
        return new LgRemoteStatus(inputs,app,-1,null,live);
    }
    private static Boolean muteState(JSONObject data){
        if(data==null)return null;
        for(String key:new String[]{"mute","muted","muteStatus"}){
            if(data.opt(key) instanceof Boolean value)return value;
        }
        return null;
    }
    static List<Input> readInputs(WebOsWire wire) throws Exception{
        List<Input> inputs=new ArrayList<>();Set<String> ids=new HashSet<>();
        JSONArray list=wire.request(INPUTS,null).optJSONArray("devices");
        if(list!=null)for(int i=0;i<Math.min(32,list.length());i++){
            JSONObject input=list.optJSONObject(i);if(input==null)continue;
            String id=input.optString("id","");
            if(!id.matches("[A-Za-z0-9_.-]{1,64}")||!ids.add(id))continue;
            String label=input.optString("label",id).replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").trim();
            if(label.isEmpty())label=id;
            inputs.add(new Input(id,label.substring(0,Math.min(48,label.length())),input.optString("appId",""),
                    Boolean.FALSE.equals(input.opt("connected"))));
        }
        return inputs;
    }
    int current(){
        for(int i=0;i<inputs.size();i++){
            Input item=inputs.get(i);
            if(!foreground.isEmpty() && (foreground.equals(item.app)||foreground.equalsIgnoreCase("com.webos.app."+item.id)))return i;
        }
        return -1;
    }
    String label(){int index=current();return index>=0?inputs.get(index).label:live?"Live TV":inputs.isEmpty()?"Unavailable":"Choose input";}
    Input next(){
        int current=current();
        if(current<0&&!live)return null;
        for(int offset=1;offset<=inputs.size();offset++){
            int index=(current+offset)%inputs.size();
            if(index!=current&&!inputs.get(index).disconnected())return inputs.get(index);
        }
        return null;
    }
}
