package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.*;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Bluetooth Input's Voice page with a simulated recognizer, and how its pages look. */
final class Voice1079Checks {
    private final Instrumentation test;
    private final Context app;
    Voice1079Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    // ---- Pictures ----

    private static final String HOST="Desk PC";
    static BluetoothMouseUiState connected(int mode){
        return new BluetoothMouseUiState(HOST,"Connected","","Disconnect",true,false,false,true,false,
                new String[0],-1,false,false,0,-1,false,0,true,"",-1,BluetoothMouseUiState.RADIO_ON,false,
                false,BluetoothMainButtonPolicy.Kind.NONE,mode,false,false);
    }
    private static BluetoothMouseUiState grid(int current,boolean typing){
        return new BluetoothMouseUiState(HOST,"Connected","","Disconnect",true,false,true,true,false,
                BluetoothInputMode.labels(),-1,false,false,0,-1,false,0,false,"",-1,BluetoothMouseUiState.RADIO_ON,false,false,
                BluetoothMainButtonPolicy.Kind.NONE,current,true,false).withVoice(typing,BluetoothMouseUiState.Voice.IDLE);
    }
    private Bitmap save(String name,BluetoothMouseUiState state)throws Exception{
        Bitmap image=Bitmap.createBitmap(832,832,Bitmap.Config.ARGB_8888);
        test.runOnMainSync(()->{
            Canvas c=new Canvas(image);c.drawColor(Color.BLACK);c.scale(2,2);
            BluetoothMouseArtwork.draw(app,c,state);
        });
        File dir=new File(app.getExternalFilesDir(null),"audit/voice1079");
        check(dir.isDirectory()||dir.mkdirs(),"preview folder");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"PNG");}
        return image;
    }
    private static BluetoothMouseUiState voice(boolean live,String status,String text,boolean undo){
        return connected(BluetoothInputMode.VOICE).withVoice(true,new BluetoothMouseUiState.Voice(live,status,text,undo));
    }

    // ---- Listening ----

    private static final class Recognizer implements VoiceSearch.Engine {
        boolean here=true;int started,stopped,cancelled;VoiceSearch.Callback to;
        @Override public boolean available(Context c){return here;}
        @Override public void start(Context c,VoiceSearch.Callback callback){throw new AssertionError("Voice dictates");}
        @Override public void dictate(Context c,VoiceSearch.Callback callback){started++;to=callback;}
        @Override public void stop(){stopped++;}
        @Override public void cancel(){cancelled++;}
    }
    private static final class Page implements BluetoothVoice.Host {
        final List<int[]> typed=new ArrayList<>();
        final List<String> microphone=new ArrayList<>();
        boolean allowed=true,connected=true;int awake,changes;long id=1;
        Consumer<Boolean> waiting;boolean hold;
        @Override public long target(){return connected?id:-1;}
        @Override public boolean type(long target,int[] strokes){boolean ok=connected && target==id;if(ok)typed.add(strokes);return ok;}
        @Override public void microphone(boolean on,boolean ask,Consumer<Boolean> ready){
            microphone.add((on?"on":"off")+(ask?" ask":""));
            if(hold)waiting=ready;else ready.accept(on && allowed);
        }
        @Override public void awake(){awake++;}
        @Override public void changed(){changes++;}
        @Override public void haptic(int type){}
        String text(){
            StringBuilder out=new StringBuilder();
            for(int[] strokes:typed)for(int s:strokes){
                int key=s&0xff;
                if(key>=4 && key<=29)out.append((char)((s&0xff00)!=0?'A'+key-4:'a'+key-4));
                else out.append(key==BluetoothTyping.SPACE?' ':key==BluetoothTyping.ENTER?'\n':key==BluetoothTyping.BACKSPACE?'<':'?');
            }
            return out.toString();
        }
    }
    private void main(Runnable step){
        Throwable[] failed={null};
        test.runOnMainSync(()->{try{step.run();}catch(Throwable error){failed[0]=error;}});
        if(failed[0]!=null)throw new AssertionError(failed[0]);
    }
    private static void await(BooleanSupplier ready,String what)throws Exception{
        long end=android.os.SystemClock.elapsedRealtime()+6000;
        while(!ready.getAsBoolean() && android.os.SystemClock.elapsedRealtime()<end)Thread.sleep(20);
        check(ready.getAsBoolean(),what);
    }
    void listening()throws Exception{
        java.util.function.Supplier<VoiceSearch.Engine> engines=VoiceSearch.engines;
        Recognizer ear=new Recognizer();Page page=new Page();
        VoiceSearch.engines=()->ear;
        BluetoothVoice[] v={null};
        try{
            main(()->{v[0]=new BluetoothVoice(app,page);v[0].press();});
            check(ear.started==0,"a closed page doesn't listen");
            main(()->v[0].open(true));
            check(page.microphone.equals(List.of("on")),"the microphone gets ready without asking");
            // A tap: listens until a pause.
            main(()->{v[0].press();v[0].lift();ear.to.ready();ear.to.partial("hello");});
            check(v[0].face().listening() && v[0].face().status().equals("Listening") && v[0].face().text().equals("hello"),"what it hears shows "+v[0].face());
            check(ear.stopped==0 && page.typed.isEmpty() && page.awake>0,"a tap goes on listening, with the screen awake");
            main(()->ear.to.done("Hello there"));
            check(page.text().equals("Hello there ") && !v[0].face().listening() && v[0].face().undo(),"a pause types it: "+page.text());
            // Talking again goes on after the last words. A Delete tap deletes one letter (as a keyboard's does).
            main(()->{v[0].press();v[0].lift();ear.to.done("again");v[0].key(BluetoothMouseLayout.VOICE_DELETE_KEY);});
            check(page.text().equals("Hello there again <"),"Delete deletes one letter: "+page.text());
            main(()->{v[0].key(BluetoothMouseLayout.VOICE_DELETE_KEY);v[0].key(BluetoothMouseLayout.VOICE_ENTER_KEY);});
            check(page.text().equals("Hello there again <<\n"),"another letter, then Enter: "+page.text());
            // A hold: goes on after each pause until the finger lifts.
            page.typed.clear();int before=ear.started;
            main(()->{v[0].press();ear.to.ready();ear.to.done("one");});
            await(()->ear.started==before+2,"a hold listens on after a pause");
            check(page.typed.isEmpty(),"a hold types when the finger lifts");
            main(()->ear.to.partial("two"));Thread.sleep(BluetoothVoice.HOLD_MS);
            main(()->v[0].lift());check(ear.stopped==1,"lifting stops it");
            main(()->ear.to.done("two"));
            check(page.text().equals("one two "),"both parts are typed: "+page.text());
            // Lifting between two phrases still types what was said.
            page.typed.clear();
            main(()->{v[0].press();ear.to.done("half");});Thread.sleep(BluetoothVoice.HOLD_MS+50);
            main(()->{v[0].lift();ear.to.failed(true);});
            check(page.text().equals("half "),"a silent end keeps the words: "+page.text());
            // A second tap stops early.
            page.typed.clear();int stops=ear.stopped;
            main(()->{v[0].press();v[0].lift();ear.to.partial("early");v[0].press();v[0].lift();});
            check(ear.stopped==stops+1,"a second tap stops it");
            main(()->{ear.to.done("early");ear.to.done("twice");});
            check(page.text().equals("early "),"one result counts: "+page.text());
            // Nothing heard, an error, and no answer at all after stopping.
            page.typed.clear();
            main(()->{v[0].press();v[0].lift();ear.to.failed(true);});
            check(v[0].face().status().equals("Didn\u2019t catch that") && v[0].face().undo() && page.typed.isEmpty(),"nothing heard "+v[0].face());
            main(()->{v[0].press();v[0].lift();ear.to.error(5);ear.to.failed(false);});
            check(v[0].face().status().equals("Speech recognition stopped"),"an error "+v[0].face());
            main(()->{v[0].press();v[0].lift();ear.to.partial("late");v[0].press();});
            await(()->!v[0].face().listening(),"a recognizer that never answers ends by itself");
            check(page.text().equals("late "),"with the words it had shown: "+page.text());
            main(()->v[0].lift());
            // The device is gone, the permission is off, or there is no recognizer.
            main(()->{v[0].press();v[0].lift();});page.connected=false;main(()->ear.to.done("lost"));
            check(v[0].face().status().startsWith("Couldn") && v[0].face().text().equals("lost"),"a lost device "+v[0].face());
            int asked=ear.started;main(()->v[0].press());
            check(ear.started==asked && v[0].face().status().startsWith("Couldn") && !v[0].face().listening(),"no device, no listening "+v[0].face());
            page.connected=true;
            // A connection that replaced the one it was heard for gets nothing.
            page.typed.clear();main(()->{v[0].press();v[0].lift();});page.id=2;main(()->ear.to.done("swapped"));
            check(page.typed.isEmpty() && v[0].face().status().startsWith("Couldn"),"a new connection doesn't get old words "+v[0].face());
            main(()->{v[0].press();v[0].lift();ear.to.done("mine");});page.id=3;
            main(()->v[0].key(BluetoothMouseLayout.VOICE_DELETE_KEY));
            check(page.text().equals("mine <"),"Delete deletes a letter on the connection it's on now: "+page.text());
            page.id=1;
            // A lost touch types nothing.
            page.typed.clear();int dropped=ear.cancelled;
            main(()->{v[0].press();ear.to.ready();ear.to.partial("half");v[0].cancelTouch();ear.to.done("half");});
            check(page.typed.isEmpty() && ear.cancelled==dropped+1 && !v[0].face().listening(),"a lost touch drops it");
            // Quick partial results redraw at most once per short while, with the latest words.
            main(()->{v[0].press();v[0].lift();ear.to.ready();});int drawn=page.changes;
            main(()->{for(int i=0;i<20;i++)ear.to.partial("word"+i);});
            check(page.changes-drawn<=1,"twenty partials in a row draw at most once now: "+(page.changes-drawn));
            Thread.sleep(BluetoothVoice.PARTIAL_MS+150);
            check(page.changes-drawn<=2 && v[0].face().text().equals("word19"),"then once with the latest words "+v[0].face());
            main(()->ear.to.done("word19"));
            // A problem goes away after a while.
            main(()->{v[0].press();v[0].lift();ear.to.failed(true);});
            check(v[0].face().status().equals("Didn\u2019t catch that"),"a problem shows "+v[0].face());
            Thread.sleep(BluetoothVoice.NOTICE_MS+300);
            check(v[0].face().status().isEmpty(),"and clears by itself "+v[0].face());
            page.connected=true;page.allowed=false;main(()->{v[0].press();v[0].lift();});
            check(v[0].face().status().equals("Allow Microphone in Permissions") && page.microphone.contains("on ask"),"no permission "+v[0].face());
            page.allowed=true;ear.here=false;main(()->{v[0].press();v[0].lift();});
            check(v[0].face().status().equals("No speech recognition on this Pod"),"no recognizer "+v[0].face());
            ear.here=true;
            // Leaving the page ends it, and a late answer does nothing.
            page.typed.clear();main(()->{v[0].press();v[0].lift();ear.to.partial("secret");v[0].open(false);ear.to.done("secret");});
            check(page.typed.isEmpty() && ear.cancelled>0 && page.microphone.get(page.microphone.size()-1).equals("off"),"leaving the page drops it");
            page.hold=true;int count=ear.started;
            main(()->{v[0].open(true);v[0].press();v[0].open(false);page.waiting.accept(true);});
            check(ear.started==count,"a microphone that is ready after leaving isn't used");
            page.hold=false;
            // Text only an English keyboard can't type.
            main(()->{v[0].open(true);v[0].press();v[0].lift();ear.to.done("\u3053\u3093\u306b\u3061\u306f");});
            check(v[0].face().status().equals("Only English letters can be typed"),"other scripts "+v[0].face());
        }finally{
            VoiceSearch.engines=engines;
            main(()->{if(v[0]!=null)v[0].open(false);});
        }
    }
    static void typing(){
        check(Arrays.equals(BluetoothTyping.strokes("Hi, caf\u00e9!"),new int[]{0x20b,0x0c,0x36,0x2c,0x06,0x04,0x09,0x08,0x21e}),"capitals, punctuation and accents "+Arrays.toString(BluetoothTyping.strokes("Hi, caf\u00e9!")));
        check(Arrays.equals(BluetoothTyping.strokes("it\u2019s  5\n"),BluetoothTyping.strokes("it's 5 ")),"curly quotes, double spaces and line breaks");
        check(BluetoothTyping.strokes("a".repeat(9000)).length==BluetoothTyping.MAX_TEXT,"long text is limited");
        for(char c=32;c<127;c++)for(int stroke:BluetoothTyping.strokes("x"+c))check(BluetoothTyping.valid(stroke),"key for "+c);
    }
    /** Six saved modes from an older version, both settings searches and the texts that name the microphone. */
    static void settings(Context app){
        check(Arrays.equals(BluetoothInputMode.order("5,0,3,1,2,4"),new int[]{5,0,3,1,2,4,6}),"Voice joins an older order at the end");
        check(!BluetoothInputMode.hidden("1,4")[BluetoothInputMode.VOICE],"and is shown");
        check(BluetoothInputMode.validList("5,0,3,1,2,4",BluetoothInputMode.COUNT) && BluetoothInputMode.validList("6,5,0,3,1,2,4",BluetoothInputMode.COUNT),"older and new backups");
        for(String[] query:new String[][]{{"voice typing","Bluetooth Input"},{"dictate","Bluetooth Input"},{"voice typing","Microphone access"},{"speech recognition",SecurityPrivacyActivity.TITLE}}){
            check(SettingsSearch.search(query[0]).stream().anyMatch(found->found.title().equals(query[1])),query[0]+" finds "+query[1]);
            check(!AllSettingsCatalog.DESCRIPTIONS.getOrDefault(query[1],"").isEmpty(),query[1]+" is described in All settings");
        }
        check(app.getString(R.string.security_storage_answer).contains("speech recognition"),"the privacy guide says who hears it");
    }
    static void touch(){
        check(BluetoothMouseLayout.voiceKey(208,238)==BluetoothMouseLayout.VOICE_MIC_KEY && BluetoothMouseLayout.voiceKey(96,238)==BluetoothMouseLayout.VOICE_DELETE_KEY
                && BluetoothMouseLayout.voiceKey(320,283)==BluetoothMouseLayout.VOICE_ENTER_KEY && BluetoothMouseLayout.voiceKey(208,140)==0,"keys are where they are drawn");
        for(int x=0;x<416;x+=4)for(int y=0;y<416;y+=4)if(BluetoothMouseLayout.voiceKey(x,y)!=0)
            check(y>=BluetoothMouseLayout.MODE_Y+20 && y<364,"keys stay clear of the mode list and page arrows");
        for(int tiles=1;tiles<=BluetoothInputMode.COUNT;tiles++)for(int i=0;i<tiles;i++){
            float[] t=BluetoothMouseLayout.modeTile(i,tiles);
            check(BluetoothMouseLayout.actionAt(false,true,BluetoothMouseLayout.modeGridRows(tiles),(t[0]+t[2])/2,(t[1]+t[3])/2)==BluetoothMouseLayout.ROW_BASE+i,"tile "+i+" of "+tiles);
        }
    }
    void pictures()throws Exception{
        save("voice-ready",connected(BluetoothInputMode.VOICE));
        save("voice-listening",voice(true,"Listening","what time does the game start",false));
        save("voice-typed",voice(false,"","what time does the game start tonight",true));
        save("voice-long",voice(true,"Listening","I will be a little late tonight, so please start dinner without me and I will warm mine up when I get home",false));
        save("voice-missed",voice(false,"Didn\u2019t catch that","",true));
        save("voice-repair",connected(BluetoothInputMode.VOICE).withVoice(false,BluetoothMouseUiState.Voice.IDLE));
        save("voice-modes",grid(BluetoothInputMode.VOICE,true));
        save("voice-modes-repair",grid(BluetoothInputMode.TRACKPAD,false));
        for(int mode=BluetoothInputMode.TRACKPAD;mode<=BluetoothInputMode.READER;mode++)
            save("mode-"+mode,connected(mode));
    }
}