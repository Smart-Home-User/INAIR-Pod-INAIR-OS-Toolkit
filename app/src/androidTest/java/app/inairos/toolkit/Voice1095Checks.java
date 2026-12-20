package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.SystemClock;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Voice TV commands sent to simulated Samsung and Roku TVs: channels, the input, mute, playback, approval. */
final class Voice1095Checks {
    private final Instrumentation test;
    private final Context app;
    Voice1095Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static void same(String expected,String got,String what){check(Objects.equals(expected,got),what+": "+got);}

    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        TvRemoteDevices.init(app);
        check(RokuTv.keys(app).isEmpty() && SamsungTv.keys(app).isEmpty(),"empty test stores");
        InetAddress local=Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                .flatMap(i->Collections.list(i.getInetAddresses()).stream())
                .filter(a->YouTubeTvWire.privateV4(a.getHostAddress())).findFirst().orElseThrow();
        try(Roku1071Checks.Roku roku=new Roku1071Checks.Roku(local);SamsungFixture samsung=new SamsungFixture(local)){
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            String address=local.getHostAddress()+":"+samsung.tvPort(),tv;
            try(SamsungTv wire=new SamsungTv()){
                String token=wire.request(app,address);
                tv=SamsungTv.save(app,address,wire.pin(),token,()->true);
            }
            samsung.keys.clear();

            // Samsung: channel keys, a typed channel with its dash key, the source menu, one mute key, playback.
            same(null,VoiceTv.run(app,tv,"tv_channel_up",()->true),"channel up");key(samsung,"KEY_CHUP");
            same(null,VoiceTv.run(app,tv,"tv_channel_down",()->true),"channel down");key(samsung,"KEY_CHDOWN");
            same(null,VoiceTv.run(app,tv,"tv_channel","5-1",()->true),"channel 5-1");
            for(String key:List.of("KEY_5","KEY_PLUS100","KEY_1","KEY_ENTER"))key(samsung,key);
            same(null,VoiceTv.run(app,tv,"tv_channel","12",()->true),"channel 12");
            for(String key:List.of("KEY_1","KEY_2","KEY_ENTER"))key(samsung,key);
            same(VoiceTv.SOURCE_MENU,VoiceTv.run(app,tv,"tv_input",()->true),"input opens the source menu");key(samsung,"KEY_SOURCE");
            same(VoiceTv.MUTE_SWITCHED,VoiceTv.run(app,tv,"tv_mute",()->true),"mute switches");key(samsung,"KEY_MUTE");
            same(null,VoiceTv.run(app,tv,"tv_play",()->true),"play");key(samsung,"KEY_PLAY");
            same(null,VoiceTv.run(app,tv,"tv_pause",()->true),"pause");key(samsung,"KEY_PAUSE");
            // A cancelled press, a malformed channel and a missing one send nothing.
            same(VoiceTv.STOPPED,VoiceTv.run(app,tv,"tv_channel_up",()->false),"cancelled press");
            check(VoiceTv.run(app,tv,"tv_channel","1-2-3",()->true)!=null,"a malformed channel is refused");
            check(VoiceTv.run(app,tv,"tv_channel",()->true)!=null,"a channel command without a number is refused");
            check(samsung.keys.poll(700,TimeUnit.MILLISECONDS)==null,"and nothing was sent");
            // The TV shows its Allow prompt and never answers: the card says so instead of "didn't answer".
            samsung.approve=false;
            long start=SystemClock.elapsedRealtime();
            same(VoiceTv.APPROVAL,VoiceTv.run(app,tv,"tv_mute",()->true),"waiting for Allow");
            check(SystemClock.elapsedRealtime()-start<VoiceTv.LIMIT_MS+3000,"within the command's time");
            check(samsung.keys.poll(700,TimeUnit.MILLISECONDS)==null,"and no key went to the TV");
            // A TV that goes away while its prompt is up isn't reported as waiting for Allow.
            samsung.leave=true;
            String gone=VoiceTv.run(app,tv,"tv_mute",()->true);
            check(gone!=null && !VoiceTv.APPROVAL.equals(gone) && !VoiceTv.LATE.equals(gone),"a TV that went away: "+gone);
            samsung.leave=false;
            samsung.approve=true;
            same(null,VoiceTv.run(app,tv,"tv_volume_up",()->true),"works again once allowed");key(samsung,"KEY_VOLUP");

            // Roku TV: a channel with a period, channel keys, an input list (no next-input key), one mute and play key.
            RokuTv.save(app,local.getHostAddress(),RokuTv.Info.parse(("<device-info><udn>"+roku.udn+"</udn>"
                    +"<user-device-name>Den Roku</user-device-name></device-info>").getBytes(StandardCharsets.UTF_8)));
            String den=RokuTv.keys(app).get(0);
            roku.pressed.clear();
            same(null,VoiceTv.run(app,den,"tv_channel","5-1",()->true),"Roku channel 5-1");roku.expect("/launch/tvinput.dtv?ch=5.1");
            same(null,VoiceTv.run(app,den,"tv_channel_up",()->true),"Roku channel up");roku.expect("ChannelUp");
            same(null,VoiceTv.run(app,den,"tv_channel_down",()->true),"Roku channel down");roku.expect("ChannelDown");
            same(VoiceTv.CHOOSE_INPUT,VoiceTv.run(app,den,"tv_input",()->true),"Roku input");
            check(roku.pressed.poll(700,TimeUnit.MILLISECONDS)==null,"and nothing pressed");
            same(VoiceTv.MUTE_SWITCHED,VoiceTv.run(app,den,"tv_mute",()->true),"Roku mute switches");roku.expect("VolumeMute");
            same(VoiceTv.PLAY_SWITCHED,VoiceTv.run(app,den,"tv_pause",()->true),"Roku play switches");roku.expect("Play");
            // A Roku streaming stick has no channels or inputs.
            roku.tv=false;
            same(VoiceTv.NO_CHANNELS,VoiceTv.run(app,den,"tv_channel","7",()->true),"stick channel");
            same(VoiceTv.NO_CHANNELS,VoiceTv.run(app,den,"tv_channel_up",()->true),"stick channel up");
            same(VoiceTv.NO_INPUTS,VoiceTv.run(app,den,"tv_input",()->true),"stick input");
            check(roku.pressed.poll(700,TimeUnit.MILLISECONDS)==null,"and nothing pressed on the stick");
        }finally{
            for(String id:RokuTv.keys(app))RokuTv.forget(app,id);
            for(String id:SamsungTv.keys(app))SamsungTv.forget(app,id);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
        }
    }

    private static void key(SamsungFixture samsung,String key)throws Exception{
        String got=samsung.keys.poll(6,TimeUnit.SECONDS);
        check(key.equals(got),"expected "+key+" but the Samsung TV received "+got);
    }
}
