package app.inairos.toolkit;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/** Choose source's pages for adding a source. Row identities travel with the round image to the privileged touch host. */
final class WebOsWidgetPicker {
    static final String ENTRY="@add-source",TITLE="Add a source";
    private static final String LG="lg";
    private static final List<WebOsPairing.Row> KINDS=List.of(
            new WebOsPairing.Row(LG,"LG TV","LG webOS","Approve on your TV"),
            new WebOsPairing.Row(ManualMediaAddress.Kind.CAST.name(),"Google Cast","Cast receiver","Search or enter its IP address"),
            new WebOsPairing.Row(ManualMediaAddress.Kind.SAMSUNG.name(),"Samsung YouTube","Samsung TV","Search or enter its IP address"));
    private static final int FIRST=125000000, LAST=165000000;
    private int serial=ThreadLocalRandom.current().nextInt(FIRST,LAST-10);
    private int offset;
    /** Starts LG pairing. The choice of kinds is open while this is set. */
    private Supplier<WebOsPairing> lg;
    private WebOsPairing flow;
    private List<WebOsPairing.Row> drawn=List.of();
    private final int[] tokens=new int[3];
    static boolean token(int value){return value>=FIRST && value<LAST;}
    boolean open(){return flow!=null || lg!=null;}
    private List<WebOsPairing.Row> all(){return flow==null?KINDS:flow.rows();}
    void start(Supplier<WebOsPairing> pairing){close();lg=pairing;}
    void start(WebOsPairing session){close();flow=session;flow.start();}
    void close(){if(flow!=null)flow.close();flow=null;lg=null;offset=0;drawn=List.of();Arrays.fill(tokens,0);}
    boolean canPage(int direction){return direction<0?offset>0:offset+3<all().size();}
    int page(){return offset/3+1;}
    int pages(){return Math.max(1,(all().size()+2)/3);}
    void move(int delta){if(canPage(delta))offset+=3*delta;}
    private boolean searching(){return flow!=null && flow.searchUntil()!=0;}
    private String countdown(){return Countdown.text("Searching",flow.searchUntil(),android.os.SystemClock.elapsedRealtime());}
    /** Milliseconds until the page's countdown changes, or 0 without one. */
    long tick(){return searching()?Countdown.next(flow.searchUntil(),android.os.SystemClock.elapsedRealtime()):0;}
    private boolean canRefresh(){
        if(searching())return false;
        for(WebOsPairing.Row row:all())if(row.id().contains(":host/"))return true;
        return false;
    }
    void refresh(){if(canRefresh()){offset=0;flow.start();}}
    int[] tokens(){return tokens.clone();}
    /** The paired TV, or the kind of receiver to set up. */
    String select(int value){
        if(!token(value))return "";
        for(int i=0;i<drawn.size();i++)if(tokens[i]==value){
            WebOsPairing.Row row=drawn.get(i);
            if(!all().contains(row))return "";
            if(LG.equals(row.id())){
                start(lg.get());
                break;
            }
            if(flow==null)return row.id();
            if(row.id().endsWith(":done") && !flow.paired.isEmpty())return flow.paired;
            flow.choose(row.id());break;
        }
        return "";
    }
    record Frame(String title,String[][] rows,int[] tokens,int page,int pages,boolean refresh){}
    Frame frame(){
        String[][] visible=rows();
        boolean found=searching() && !drawn.get(0).id().endsWith(":info");
        return new Frame(flow==null?TITLE:found?countdown():"Pair LG TV",visible,tokens(),page(),pages(),canRefresh());
    }
    String[][] rows(){
        List<WebOsPairing.Row> all=all();
        if(offset>=all.size())offset=0;
        List<WebOsPairing.Row> visible=all.subList(offset,Math.min(all.size(),offset+3));
        if(!drawn.equals(visible)){
            List<WebOsPairing.Row> before=drawn;
            drawn=List.copyOf(visible);
            for(int i=0;i<tokens.length;i++){
                if(i<drawn.size() && i<before.size() && drawn.get(i).equals(before.get(i)))continue; // A new result doesn't end a tap on this row.
                if(i<drawn.size() && ++serial>=LAST)serial=FIRST;
                tokens[i]=i<drawn.size()?serial:0;
            }
        }
        String[][] result=new String[drawn.size()][];
        for(int i=0;i<drawn.size();i++){
            WebOsPairing.Row r=drawn.get(i);
            result[i]=new String[]{r.title(),searching() && r.id().endsWith(":info")?countdown():r.detail(),r.hint(),""};
        }
        return result;
    }
    static int tapped(int action,int[] down,int[] shown){
        if(action<84||action>86)return action;
        if(shown==null && down==null)return action;
        int i=action-84;
        return shown!=null && down!=null && shown[i]==down[i] && token(shown[i])?shown[i]:-1;
    }
}
