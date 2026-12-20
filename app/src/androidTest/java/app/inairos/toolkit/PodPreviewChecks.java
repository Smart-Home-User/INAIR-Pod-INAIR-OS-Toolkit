package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import java.io.File;
import java.io.FileOutputStream;

/** Rendering and tap checks with no USB manager, camera hardware or privileged service. */
final class PodPreviewChecks {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void run(Context app) {
        int token = 0x5700000a;
        int[] shape = {9, 1, 0, token};
        check(PodCameraWidget.tapAction(shape,208,299,208,299) == token,"Manual test button");
        check(PodCameraWidget.tapAction(shape,208,266,208,278) == 0,"Drag into button");
        check(PodCameraWidget.tapAction(shape,208,300,231,300) == 0,"Moved contact");
        check(PodCameraWidget.tapAction(shape,208,200,208,200) == 0,"No automatic tests");
        check(!PodCameraWidget.live(shape) && !PodCameraWidget.picture(shape),"No live controls");
        check(!PodCameraWidget.valid(new int[]{9,1,1,token})
                && !PodCameraWidget.valid(new int[]{9,1,0,0}),"Invalid test shape");
        check(!PodCameraTest.accepted(9,token,token-1,true,false,200), "Stale button");
        check(!PodCameraTest.accepted(9,token,token,false,false,200), "Old helper");
        check(!PodCameraTest.accepted(9,token,token,true,false,-1), "Accidental second tap");
        check(!PodCameraTest.accepted(9,token,token,true,true,5), "Busy");
        check(PodCameraTest.accepted(8,token,token,true,false,0)
                && PodCameraTest.accepted(9,token,token,true,false,0)
                && PodCameraTest.accepted(11,token,token,true,true,-90)
                && PodCameraTest.accepted(12,token,token,true,true,15),"Allow, test and stop");
        check(!PodCameraTest.accepted(10,token,token,true,true,15), "Wait");
        String failure = PodCameraTest.result("No USB data · 16 failed reads · 0 empty");
        check(failure.equals("No USB data\n16 failed reads · 0 empty"),"Fanless failure");
        String decode = PodCameraTest.result("No image decoded\n10240 bytes · 20 video headers · 20 started · 20 complete · 0 decoded");
        check(decode.split("\n").length == 4 && decode.contains("20 complete"), "Result detail");
        render(app,"allow",8,PodCameraTest.ALLOW);
        check(PodCameraTest.accepted(13,token,token,true,false,0)
                && !PodCameraTest.accepted(13,token,token-1,true,false,0)
                && !PodCameraTest.accepted(13,token,token,true,false,-1)
                && !PodCameraTest.accepted(13,token,token,false,false,1)
                && !PodCameraTest.accepted(13,token,token,true,true,1), "Distinct reset tap");
        check("Reset & test".equals(PodCameraWidget.testButton(13)), "Explicit reset label");
        render(app,"reset",13,PodCameraTest.resetNotice(DepstechTest.NO_GREETING));
        render(app,"ready",9,"USB camera ready\nTap to start live video");
        render(app,"waiting",11,"Waiting for video");
        render(app,"no-data",9,PodCameraTest.result("No USB data · 4 failed reads · 0 empty\nRead time 993 to 1002 ms"));
        render(app,"usb-reply",9,PodCameraTest.result("USB reply, no video\nType 6 · 5 bytes received"));
        render(app,"decoded",9,decode);
        render(app,"live",12,"");
        history(app);
        check("Open camera".equals(PodCameraWidget.testButton(9)), "Manual live camera");
        render(app, "scope-dual", 12, "");
        render(app, "scope-brightness", 12, "");
        render(app, "scope-paused", 12, "");
        render(app, "scope-hour", 12, "");
        render(app, "scope-close", 12, "");
        render(app, "uvc-live", PodCameraWidget.LIVE, "");
        render(app, "uvc-picture", PodCameraWidget.LIVE, "");
        render(app, "uvc-stopped", PodCameraWidget.CAMERA_OFF, "");
        render(app, "scope-live", 12, "2560 × 1440 · 15.4 fps");
        render(app, "scope-record", 12, "1920 × 1080 · 14.8 fps");
        borescope(app);
    }

    private static void history(Context app) {
        int recent = 0x5700000a | PodCameraWidget.RECENT;
        int secondary = recent | PodCameraWidget.SECONDARY;
        int[] shape = {13,1,0,recent};
        check(PodCameraWidget.tapAction(shape,208,120,208,120)==secondary,"History opens without reset");
        check(PodCameraWidget.tapAction(shape,208,145,208,140)==0,"Must begin inside");
        check(PodCameraWidget.tapAction(shape,208,142,208,148)==0,"Must end inside");
        check(PodCameraWidget.tapAction(shape,208,285,208,285)==recent,"Separate action");
        check(!PodCameraTest.accepted(13,recent,secondary,true,false,3000),"Never a reset token");
        shape[0] = 14;
        check(PodCameraWidget.tapAction(shape,125,300,125,300)==secondary,"Next result");
        check(PodCameraWidget.tapAction(shape,265,300,265,300)==recent,"Done");
        check(!PodCameraTest.accepted(14,recent,recent,true,false,3000),"Done cannot test");
        shape[3] = 0x5700000a;
        check(PodCameraWidget.tapAction(shape,125,300,125,300)==0,"No phantom Next");
        check(PreviewHistory.revision()==0,"No persisted attempts");
        PreviewHistory.Trial trial = new PreviewHistory.Trial(true,false);
        trial.stage = "USB configured";
        trial.ended();
        trial.save("No camera greeting",0,0);
        trial.save("Duplicate",0,0);
        String[] first = PreviewHistory.snapshot();
        check(first.length==1 && first[0].contains("No camera greeting"),"Single summary");
        render(app,"one",14,first[0]);
        for (int i=0; i<5; i++) {
            trial = new PreviewHistory.Trial(i<4,true);
            trial.stage = "Video started";
            trial.resetState = "Reset OK";
            trial.videoBytes = 12345678;
            trial.headers = trial.starts = 192;
            trial.ended();
            trial.save("Incomplete JPEG\n12345678 bytes · 0 complete",0,0);
        }
        String[] results = PreviewHistory.snapshot();
        check(results.length==5 && results[0].startsWith("#6 · 1/5 · Settings · Reset & test")
                && results[4].startsWith("#2") && first[0].startsWith("#1"),"Five stable entries");
        render(app,"history",14,results[0].replaceFirst("[0-9]+ ms","4012 ms"));
        results[0] = "Changed";
        check(PreviewHistory.snapshot()[0].startsWith("#6"),"Return a copy");
        render(app,"recent",13,PodCameraTest.resetNotice(DepstechTest.NO_GREETING));
        render(app,"timeout",14,"#9 · 1/5 · Pod · Reset & test\nNo greeting after reset\nReset OK · USB configured"
                + "\n4003 ms · 0 video bytes\n0 headers · 0 JPEG starts\n0 complete · 0 decoded · 0 shown");
        render(app,"restart-warning",13,PodCameraTest.resetNotice(DepstechTest.RESTART_TIMEOUT));
        trial = new PreviewHistory.Trial(true,false);
        trial.stage = "Restart info sent at 3150 ms";
        trial.infoBudget = trial.infoWait = 1850;
        trial.ended();
        trial.save(DepstechTest.RESTART_TIMEOUT,0,0);
        String timed = PreviewHistory.snapshot()[0].replaceFirst("\\n[0-9]+ ms","\n5018 ms");
        String[] lines = timed.split("\n");
        check(lines.length == 6 && lines[1].equals("Restart reply timed out")
                && lines[2].equals("No reset · Restart info sent at 3150 ms")
                && lines[3].equals("5018 ms · 0 B · Info 1850/1850 ms"),"Restart timing");
        SafeBitmapText font = SafeBitmapText.get(app);
        check(font.width(lines[1],19f,true) <= 319f && font.width(lines[2],15f,false) <= 344f
                && font.width("20027 ms · 12345678 B · Info 2000/2000 ms",14f,false) <= 344f,
                "Restart timing fits");
        render(app,"restart-timeout",14,timed);
        PreviewHistory.Trial end = new PreviewHistory.Trial(true,false);
        end.stage = "Video stop sent";
        end.headers = end.starts = end.complete = 312;
        end.videoBytes = 7098478;
        end.stopReads = 2;
        end.lastStopBytes = 6;
        String label = "#1 · 1/2 · Pod · Test preview\n";
        String tail = label + end.lines(DepstechTest.COMPLETE,156,156).replaceFirst("\\n0 ms","\n20100 ms");
        check(tail.contains("312 JPEG starts · 2 reads · 6 B") && tail.endsWith("156 shown")
                && font.width("999 headers · 999 JPEG starts · 3 reads · 66048 B",14f,false) <= 344f,
                "Stop read counts fit");
        render(app,"stop-tail",14,tail);
        PreviewHistory.Trial shortRead = new PreviewHistory.Trial(true,false);
        shortRead.stage = "Video probe · 2 reads";
        shortRead.videoBytes = 6;
        String small = label + shortRead.lines("Short camera reply",0,0).replaceFirst("\\n0 ms","\n4015 ms");
        check(small.contains("6 video bytes") && small.endsWith("0 shown"),"Short response details");
        render(app,"short-reply",14,small);
        end.stage = "Direct stop sent · 08";
        end.stopReads = 1;
        end.lastStopBytes = 3590;
        String connected = label + end.lines(DepstechTest.COMPLETE,156,156).replaceFirst("\\n0 ms","\n20112 ms");
        check(connected.contains("Direct stop sent · 08") && connected.contains("1 read · 3590 B")
                && font.width("No reset · Restarted, stop sent · 08",15f,false) <= 344f,
                "Direct restart history");
        render(app,"direct-stop",14,connected);
        end.stopReads = end.lastStopBytes = 0;
        for (String observation : new String[]{"Quiet","No wait","Brief","Other","Cancel","Late"}) {
            end.stage = "Video stop sent · " + observation;
            String result = label + end.lines(DepstechTest.COMPLETE,156,156).replaceFirst("\\n0 ms","\n20404 ms");
            check(result.contains("No reset · Video stop sent · " + observation)
                    && !result.contains(" read") && result.endsWith("156 shown")
                    && font.width("No reset · Restarted, stop sent · " + observation,15f,false) <= 344f,
                    "Stop observation fits " + observation);
            if ("Quiet".equals(observation)) render(app,"quiet-stop",14,result);
        }
        end.stage = "Direct stop sent · Quiet";
        String quiet = label + end.lines(DepstechTest.COMPLETE,156,156).replaceFirst("\\n0 ms","\n20112 ms");
        check(quiet.contains("Direct stop sent · Quiet") && !quiet.contains(" · 08"),"Direct repeat without marker");
        render(app,"quiet-direct",14,quiet);
        end.stage = "Video stop sent · Settled";
        end.lateBytes = 3590;
        end.stopCancelled = true;
        end.quietWait = 100;
        String settled = label + end.lines(DepstechTest.COMPLETE,156,156).replaceFirst("\\n0 ms","\n20421 ms");
        check(settled.contains("3590 B late") && settled.contains("Cancelled · 100 ms")
                && settled.endsWith("156 shown") && !settled.contains(" · 08")
                && font.width("No reset · Restarted, stop sent · Settled",15f,false) <= 344f
                && font.width("999 headers · 999 starts · Cancelled · 100 ms",14f,false) <= 360f,
                "Late bytes and settled wait fit");
        render(app,"settled-stop",14,settled);
        end.stopCancelled = false;
        end.stage = "Video stop sent · Late";
        end.lateBytes = 66048;
        String raced = label + end.lines(DepstechTest.COMPLETE,156,156).replaceFirst("\\n0 ms","\n20421 ms");
        check(raced.contains("66048 B late") && raced.contains("Returned · 100 ms")
                && !raced.contains("Settled") && !raced.contains("Cancelled"),"Returned before cancellation");
        render(app,"late-return",14,raced);
        end.stage = "Stop sent · Held · 08";
        end.lateBytes = 0;
        end.stopReads = 1;
        end.lastStopBytes = 16390;
        String held = label + end.lines("Preview finished",156,156);
        check(held.contains("Held · 08") && held.contains("1 read · 16390 B")
                && font.width("No reset · Stop sent · Held · Settled",15f,false) <= 344f,"Held status fits");
        render(app,"held-stop",14,held);
        PreviewHistory.Trial lapse = new PreviewHistory.Trial(true,false);
        lapse.stage = "Held start sent";
        lapse.writeMs = 3;
        lapse.replyMs = 2004;
        lapse.replyBudget = 2000;
        String heldTimeout = label + lapse.lines("Direct start timed out",0,0).replaceFirst("\\n0 ms","\n2260 ms");
        check(heldTimeout.contains("Write 3 ms") && heldTimeout.contains("Wait 2004/2000 ms")
                && font.width("4999 ms · 0 B · Write 250 ms · Wait 2004/2000 ms",14f,false) <= 360f,
                "Separate write and reply timing");
        render(app,"held-timeout",14,heldTimeout);
        int heldToken = 0x5700000a | PodCameraWidget.RECENT | PodCameraWidget.HELD;
        int[] parked = {PodCameraWidget.TEST_READY,1,0,heldToken};
        check(PodCameraWidget.tapAction(parked,136,122,137,123) == (heldToken | PodCameraWidget.SECONDARY),
                "Held history stays separate");
        check(PodCameraWidget.tapAction(parked,278,124,279,123) == (heldToken | PodCameraWidget.RELEASE),
                "USB options");
        check(PodCameraWidget.tapAction(parked,208,122,208,122) == 0
                && PodCameraWidget.tapAction(parked,218,122,221,122) == 0
                && PodCameraWidget.tapAction(parked,279,145,278,143) == 0, "No gap or drag actions");
        check(!PodCameraWidget.valid(new int[]{13,1,0,heldToken})
                && !PodCameraWidget.valid(new int[]{9,1,0,heldToken | PodCameraWidget.RELEASE}),
                "Reject release action as published state");
        check(font.width("USB options",15f,false) <= 112f && font.width("Release USB",15f,false) <= 112f && font.width("Recent tests",15f,false) <= 112f,
                "Held labels fit");
        int armed = heldToken | PodCameraWidget.CONFIRM_RELEASE;
        int[] confirm = {PodCameraWidget.TEST_READY,1,0,armed};
        check(PodCameraWidget.valid(confirm)
                && !PodCameraWidget.valid(new int[]{9,1,0,armed ^ PodCameraWidget.HELD})
                && !PodCameraWidget.valid(new int[]{14,1,0,armed}), "Confirmation needs held ready state");
        check(PodCameraWidget.tapAction(confirm,278,124,279,123) == 0
                && PodCameraWidget.tapAction(confirm,140,124,140,124) == 0
                && PodCameraWidget.tapAction(confirm,208,295,208,295) == armed, "Options ignore old targets, Back only");
        check(PodCameraWidget.tapAction(confirm,208,238,208,238) == (armed | PodCameraWidget.RELEASE)
                && PodCameraWidget.tapAction(parked,208,238,208,238) == 0
                && PodCameraWidget.tapAction(confirm,208,215,208,216) == 0
                && PodCameraWidget.tapAction(confirm,208,260,208,261) == 0
                && PodCameraWidget.tapAction(confirm,147,232,149,232) == 0
                && PodCameraWidget.tapAction(confirm,267,232,269,232) == 0, "Separate USB release target");
        render(app,"confirm-release",9,"Use in another app?\nYou may need to replug the camera");
        PreviewHistory.Trial split = new PreviewHistory.Trial(true,false);
        split.openInfoAt = 2881;
        split.repeatedInfo = split.infoQueued = true;
        split.infoBudget = 4000;
        split.prefixMs = 3987;
        split.infoWait = 4004;
        split.infoBytes = 512;
        split.stage = "Model 512 · Need 6 B";
        String missing = label + split.lines("Model tail timed out",0,0).replaceFirst("\\n0 ms","\n6910 ms");
        check(missing.contains("No reset · Info ×2 · Model 512 · Need 6 B")
                && missing.contains("512 at 3987 ms · Tail 17/13 ms · Queued")
                && font.width("512 at 1234 ms · Tail 2770/2766 ms · Not queued",14f,false) <= 344f,
                "Failed release separates prefix and tail timing");
        render(app,"missing-tail",14,missing);
        render(app,"recovery-stop",14,label+"Preview finished\nNo reset · Recover stop · Held · Settled\n"
                + "20113 ms · 9042173 B · Info 102/2000 ms\n294 headers · 294 JPEG starts\n282 complete · 148 decoded · 148 shown");
        render(app,"confirmed-release",14,label+"No camera greeting\nNo reset · USB configured · Confirmed\n"
                + "4014 ms · 0 video bytes\n0 headers · 0 JPEG starts\n0 complete · 0 decoded · 0 shown");
        render(app,"held-ready",9,"USB held · Video off\nReady for preview");
        render(app,"held-release",9,"USB release requested\nReplug if needed");
        render(app,"fresh-released",14,label+"No camera greeting\nNo reset · USB configured · Released\n"
                +"4015 ms · 0 video bytes\n0 headers · 0 JPEG starts\n0 complete · 0 decoded · 0 shown");
        PreviewHistory.Trial noAck = new PreviewHistory.Trial(true,false);
        noAck.stage = "Direct start sent";
        String failed = label + noAck.lines("Direct start timed out",0,0).replaceFirst("\\n0 ms","\n4904 ms");
        check(failed.contains("Direct start sent") && failed.endsWith("0 shown")
                && font.width("Direct start timed out",19f,true) <= 319f
                && font.width("Direct reply late",19f,true) <= 319f
                && font.width("Direct cancel pending",19f,true) <= 319f,"Direct timeout details");
        render(app,"direct-timeout",14,failed);
    }

    private static void render(Context context, String name, int mode, String text) {
        PodCameraWidget.State state = new PodCameraWidget.State();
        state.mode = mode;
        state.previewToken = 0x57001357;
        if (name.equals("recent") || name.equals("restart-warning") || mode == 14 && !name.equals("one")) state.previewToken |= PodCameraWidget.RECENT;
        if (name.equals("confirm-release")) state.previewToken |= PodCameraWidget.RECENT
                | PodCameraWidget.HELD | PodCameraWidget.CONFIRM_RELEASE;
        if (name.equals("held-ready")) check(!PodCameraWidget.hasHistory(state.previewToken), "No diagnostics on live widget");
        if (name.equals("held-release")) state.previewToken |= PodCameraWidget.RECENT;
        state.detail = text;
        if (name.equals("uvc-stopped")) {
            state.previewToken = PodCameraWidget.OPEN_UVC | 75;
        } else if (name.startsWith("uvc-") || name.startsWith("scope-")) {
            state.pictureAvailable = true;
            state.pictureLabel = "Brightness";
            state.pictureValue = "+20";
            state.pictureFraction = .7f;
            state.captureStyle = name.equals("scope-brightness") ? CameraStyle.POD : CameraStyle.ROUND;
            state.picture = name.equals("scope-brightness") || name.equals("uvc-picture");
        }
        if (name.startsWith("scope-")) {
            state.borescope = true;
            state.switchLens = name.equals("scope-dual") || name.equals("scope-record");
            state.recording = name.equals("scope-record") ? PodCameraWidget.REC_ON : PodCameraWidget.REC_OFF;
            state.timer = "00:07";
            if (name.equals("scope-paused") || name.equals("scope-hour")) {
                state.recording = name.equals("scope-paused") ? PodCameraWidget.REC_PAUSED : PodCameraWidget.REC_ON;
                state.timer = "01:23:45";
            }
        }
        int[] shape = state.shape();
        if (state.live()) {
            check(PodCameraWidget.PICTURE_X == 116f && PodCameraWidget.STOP_X == 361f
                    && PodCameraWidget.PICTURE_Y == 73f && PodCameraWidget.STOP_Y == 112f, "Stop below Close");
            check(PodCameraWidget.tapAction(shape,282,73,282,73) != PodCameraWidget.STOP_UVC
                    && !PodCameraWidget.reserveStop(282,73), "Old power position cleared");
            int stop = state.borescope ? state.previewToken : PodCameraWidget.STOP_UVC;
            check(PodCameraWidget.tapAction(shape,361,112,361,112) == stop, "Stop camera");
            check(PodCameraWidget.tapAction(shape,361,84,361,88) == 0, "Stop needs down and up");
            check(PodCameraWidget.tapAction(shape,320,54,320,54) == 0, "Close reserved");
            check(PodCameraWidget.tapAction(shape,116,73,116,73) == PodCameraWidget.PICTURE, "Sliders");
            if (state.picture) {
                for (int i=0; i<3; i++) {
                    int x=104+i*104;
                    check(PodCameraWidget.tapAction(shape,x,184,x,184)==PodCameraWidget.STYLE_FULL+i, "Choose style");
                }
                check(PodCameraWidget.tapAction(shape,154,184,160,184)==0
                        && PodCameraWidget.panelGuards(shape,208,165), "No style crossover or page swipe");
                int[] busy = shape.clone();
                busy[2]=PodCameraWidget.REC_ON;
                check(!PodCameraWidget.styleShown(busy) && PodCameraWidget.tapAction(busy,208,184,208,184)
                        !=PodCameraWidget.STYLE_ROUND, "No mid-recording style change");
                check(PodCameraWidget.picture(shape) && PodCameraWidget.onBar(shape,208,290), "Adjust picture");
                check(PodCameraWidget.tapAction(shape,208,323,208,323) == PodCameraWidget.PICTURE_RESET, "Reset picture");
                check(PodCameraWidget.tapAction(shape,110,245,110,245)
                        == (state.borescope ? 0 : PodCameraWidget.PICTURE_PREV), "Panel matches source");
                check(PodCameraWidget.tapAction(shape,128,298,128,298) == 0, "No lens under panel");
            }
            int[] hidden = state.shape();
            hidden[1] = 0;
            if (!state.picture && !state.switchLens)
                check(PodCameraWidget.tapAction(hidden,361,112,361,112) == PodCameraWidget.TOGGLE, "Reveal first");
        }
        if (state.borescope && !state.picture) {
            check(PodCameraWidget.live(shape) && state.live() && !PodCameraWidget.picture(shape), "Real camera controls");
            check(PodCameraWidget.tapAction(shape,208,298,208,298) == PodCameraWidget.PHOTO, "Photo");
            check(PodCameraWidget.tapAction(shape,288,298,288,298) == PodCameraWidget.RECORD, "Video");
            if (state.recording != 0)
                check(PodCameraWidget.tapAction(shape,128,298,128,298) == PodCameraWidget.PAUSE, "Pause");
            if (name.equals("scope-dual")) {
                check(PodCameraWidget.tapAction(shape,128,298,128,298)
                        == (state.previewToken | PodCameraWidget.LENS), "Distinct lens tap");
                check(PodCameraWidget.tapAction(shape,93,298,97,298) == 0, "Lens needs down and up");
                state.controls = false;
                shape = state.shape();
                check(PodCameraWidget.tapAction(shape,128,298,128,298) == PodCameraWidget.TOGGLE, "Reveal, no switch");
                state.controls = true;
            }
            shape[1] = 0;
            check(PodCameraWidget.tapAction(shape,116,73,116,73) == PodCameraWidget.TOGGLE, "Reveal only");
            shape[3] |= PodCameraWidget.RELEASE;
            check(!PodCameraWidget.valid(shape), "No live release");
        } else if (mode == PodCameraWidget.CAMERA_OFF) {
            check(!PodCameraWidget.live(shape) && PodCameraWidget.valid(shape), "Stopped shape");
            check(PodCameraWidget.tapAction(shape,208,300,208,300) == state.previewToken, "Explicit reopen");
            check(PodCameraWidget.tapAction(shape,208,270,208,280) == 0, "Open needs down and up");
            check(PodCameraWidget.tapAction(shape,361,112,361,112) == 0, "Power cannot restart");
            shape[3] = PodCameraWidget.STOP_UVC;
            check(!PodCameraWidget.valid(shape), "Wrong stopped token");
        } else if (!state.live()) {
            check(PodCameraWidget.valid(shape) && !state.live() && !PodCameraWidget.live(shape),name);
            int xButton = mode == 14 ? 266 : 208;
            check(PodCameraWidget.tapAction(shape,xButton,300,xButton,300) == state.previewToken,"Test action");
        }
        Bitmap target = Bitmap.createBitmap(416,416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(target);
        canvas.clipPath(circle());
        canvas.drawColor(mode == 12 || state.live() ? Color.rgb(131,155,178) : Color.rgb(10,16,29));
        if (mode == 12 || state.live()) PodCameraWidget.drawScrim(canvas, state);
        PodCameraWidget.draw(context,canvas,state);
        if (name.equals("scope-close") || name.equals("scope-paused") || name.equals("scope-hour")) {
            android.graphics.Paint close = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            close.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            close.setColor(PodUi.SECONDARY);
            close.setStrokeWidth(3f);
            canvas.drawLine(314f,48f,326f,60f,close);
            canvas.drawLine(326f,48f,314f,60f,close);
        }
        if (mode == PodCameraWidget.TEST_VIDEO && !state.borescope) {
            // Keep live video below the title clear of a second overlapping caption.
            for (int y = 82; y < 96; y++) for (int x = 130; x < 286; x++)
                check(Color.red(target.getPixel(x, y)) < 190, "Overlapping live title");
        }
        File dir = new File(context.getExternalFilesDir(null),"audit/1157");
        check(dir.isDirectory() || dir.mkdirs(),"Fixture storage");
        try (FileOutputStream out = new FileOutputStream(new File(dir,name+".png"))) {
            check(target.compress(Bitmap.CompressFormat.PNG,100,out), "Fixture output");
        } catch (java.io.IOException e) { throw new AssertionError(e); }
        finally { target.recycle(); }
    }

    private static android.graphics.Path circle() {
        android.graphics.Path path = new android.graphics.Path();
        path.addCircle(208,208,208,android.graphics.Path.Direction.CW);
        return path;
    }

    private static void borescope(Context app) {
        BorescopeStream stream = new BorescopeStream();
        Bitmap fixture = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888);
        fixture.eraseColor(Color.RED);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        check(fixture.compress(Bitmap.CompressFormat.JPEG, 96, out), "Generated input");
        fixture.recycle();
        byte[] bytes = out.toByteArray();
        for (int i = 0; i <= 20; i++) stream.offer(bytes, bytes.length, 2000L + 50L * i);
        check(stream.input.label().equals("1280 × 720 · 20.0 fps"), "Input before display sampling");
        check(!PodCameraWidget.valid(new int[]{9,1,0,PodCameraWidget.ENTER_CAMERA}), "Navigation cannot be a button");
        PreviewHistory.Trial measured = new PreviewHistory.Trial(true, false);
        measured.input = stream.input.measured();
        measured.complete = measured.starts = 21;
        measured.stage = "Reuse stop · Held · Settled";
        String sample = measured.lines("Preview stopped", 21, 21);
        check(sample.endsWith("\nInput 1280 × 720 · 20.0 fps"), "Input from JPEG, independent of save size");
        render(app, "input-history", 14, "#9 · 1/5 · Pod · Test preview\n" + sample);
        check(new BorescopeStream.Input().measured().isEmpty(), "No inferred measurement");
        Bitmap image = stream.next(0,0).decode();
        Bitmap photo = Bitmap.createBitmap(40,40,Bitmap.Config.ARGB_8888);
        android.graphics.Paint preview = new android.graphics.Paint();
        stream.applyPicture(preview);
        check(preview.getColorFilter() == null, "New stream is neutral");
        stream.brightness(50);
        stream.draw(image, photo, CameraZoom.View.NONE);
        int bright = photo.getPixel(20,20);
        check(Color.green(bright) >= 62 && Color.green(bright) <= 67, "Photo brightened once");
        stream.applyPicture(preview);
        new Canvas(photo).drawBitmap(image,0,0,preview);
        check(photo.getPixel(20,20) == bright, "Preview and capture agree");
        stream.brightness(-65);
        stream.draw(image, photo, CameraZoom.View.NONE);
        check(Math.abs(Color.red(photo.getPixel(20,20))-190) <= 3, "Bounded darkening");
        stream.brightness(0);
        stream.applyPicture(preview);
        check(preview.getColorFilter() == null && Color.green(image.getPixel(20,20)) < 3, "Reset leaves raw input intact");
        image.recycle();
        photo.recycle();
        bytes[0] = 0;
        stream.offer(bytes, bytes.length, 3100);
        check(stream.next(0, 0).sequence() == 21, "Reject malformed and isolate assembly storage");
        for (CameraInfo.Size size : new CameraInfo.Size[]{CameraInfo.QHD, CameraInfo.FHD, new CameraInfo.Size(400,400,25)}) {
            int w = size.width(), h = size.height(), stride = w + 8;
            boolean round = w == h;
            var frames = new BorescopeVideoFrames(stream, w, h, round, () -> CameraZoom.View.NONE);
            java.nio.ByteBuffer y = java.nio.ByteBuffer.allocate(stride * h);
            java.nio.ByteBuffer uv = java.nio.ByteBuffer.allocate(stride * h / 2);
            java.nio.ByteBuffer v = uv.duplicate();
            v.position(1);
            int center = h / 2 * stride + w / 2;
            check(frames.copy(0,0,y,w-1,uv,v,stride,2) == -2, "Refuse short stride");
            check(frames.copy(0,0,y,stride,uv,v,stride,2) == 21, "Encoder input");
            check(Math.abs((y.get(center) & 255) - 82) <= 3 && (uv.get(center / 2) & 255) < 100
                    && (uv.get(center / 2 + 1) & 255) > 225, "YUV color and padded strides");
            check((y.get(0) == 16) == round && y.get(w) == 0, "Round mask and padding");
            stream.brightness(50);
            check(frames.copy(0,0,y,stride,uv,v,stride,2) == 21 && (y.get(center) & 255) > 115
                    && (!round || y.get(0) == 16), "Bright video with unchanged mask");
            stream.brightness(0);
            check(frames.copy(21,0,y,stride,uv,v,stride,2) == 0, "No duplicates");
            frames.release();
            check(frames.copy(0,0,y,stride,uv,v,stride,2) == -1, "Encoder ended");
        }
        stream.close();
        check(stream.next(0,0) == null, "Stop drops live image");
    }

    private PodPreviewChecks() {}
}
