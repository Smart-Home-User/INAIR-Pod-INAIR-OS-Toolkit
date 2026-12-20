package app.inairos.toolkit;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Exact English commands. Only the operation, a bounded integer and an optional package ID cross IPC. */
enum VoiceWindow {
    TWO(1,"Switch to 2D"), THREE(2,"Switch to 3D"),
    FIXED(3,"Switch to 0DoF","Turn off head tracking / Switch to 0DoF / Disable 3DoF / Switch to zero degrees of freedom"),
    TRACK(4,"Switch to 3DoF","Turn on head tracking / Switch to 3DoF / Enable 3DoF / Switch to three degrees of freedom"),
    SINGLE(5,"Switch to single window"), MULTI(6,"Switch to multi-window"),
    HD(7,"Set resolution to 1080p"), UHD(8,"Set resolution to 4K"),
    SELECT_ON(9,"Enable Display Mode Selection"), SELECT_OFF(10,"Disable Display Mode Selection"),
    DETECTED(11,"Show detected resolutions"), HIDDEN(12,"Open Hidden display settings"),
    H2_HD(13,"Set hidden 2D resolution to 1080p"), H2_WIDE(14,"Set hidden 2D resolution to 3840 by 1080"),
    H2_4K(15,"Set hidden 2D resolution to 4K"), H3_HD(16,"Set hidden 3D resolution to 1080p"),
    H3_WIDE(17,"Set hidden 3D resolution to 3840 by 1080"), H3_4K(18,"Set hidden 3D resolution to 4K"),
    PORTRAIT(20,"Make this window portrait"), LANDSCAPE(21,"Make this window landscape"),
    WIDE(22,"Make this window widescreen"), ULTRA(23,"Switch to ultrawide"),
    APP_PORTRAIT(24,"Make an app portrait","Make YouTube portrait"),
    APP_LANDSCAPE(25,"Make an app landscape","Make YouTube landscape"),
    APP_WIDE(26,"Make an app widescreen","Make YouTube widescreen"),
    APP_ULTRA(27,"Make an app ultrawide","Make INAIR Space ultrawide"),
    CLOSER(30,"Move windows closer","Move windows closer / Bring windows closer five times"),
    FARTHER(31,"Move windows farther","Move windows farther / Move windows farther ten steps"),
    NEAREST(32,"Move windows all the way closer"), FARTHEST(33,"Move windows as far away as possible"),
    DISTANCE(34,"Set window distance","Set window distance to 6.5"),
    PREFERRED(35,"Use my preferred window distance"),
    SAVE(36,"Save current distance as preferred","Save this as my preferred distance / Save current distance as preferred");

    final int code;
    final String title, examples;
    VoiceWindow(int code,String title) { this(code,title,title); }
    VoiceWindow(int code,String title,String examples) { this.code=code;this.title=title;this.examples=examples; }
    String id(){return "wc_"+name().toLowerCase(Locale.ROOT);}
    boolean shape(){return code>=20&&code<=27;}
    boolean named(){return code>=24&&code<=27;}
    boolean distance(){return code>=30;}
    boolean number(){return this==DISTANCE||this==CLOSER||this==FARTHER;}
    boolean asks(){return this==SAVE||(!distance()&&this!=DETECTED&&this!=HIDDEN);}
    int layout(){return (code-20)%4;}
    static VoiceWindow from(String id){
        if(id!=null&&id.startsWith("wc_"))for(VoiceWindow op:values())if(op.id().equals(id))return op;
        return null;
    }
    static VoiceWindow from(int code){
        for(VoiceWindow op:values())if(op.code==code)return op;
        return null;
    }

    // Distance values are integer tenths. Steps always mean one D-pad adjustment.
    static final int MIN=13,MAX=90;
    static final int OPENING=1, STALE=-1, MULTI_ONLY=-2, NO_APP=-3, DUPLICATE=-4,
            UNSUPPORTED=-5, BUSY=-6, UNKNOWN=-7, NO_PREFERENCE=-8;
    static String problem(int result){
        return switch(result){
            case MULTI_ONLY -> "Window distance requires Multi-window mode";
            case NO_APP -> "No matching window is open";
            case DUPLICATE -> "Multiple windows · Choose one in Window Controls";
            case UNSUPPORTED -> "Unavailable on this display or window";
            case BUSY -> "Finish using Window Controls first";
            case UNKNOWN -> "Change not confirmed · Check Window Controls";
            case NO_PREFERENCE -> "Preferred distance unavailable";
            default -> "Window, display or connection changed · Try again";
        };
    }
    boolean valid(int amount,String pkg){
        if(pkg==null)return false;
        if(named())return amount==0&&pkg.length()<=200&&pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z][a-zA-Z0-9_]*)*");
        if(!pkg.isEmpty())return false;
        if(this==DISTANCE)return amount>=MIN&&amount<=MAX;
        if(number())return amount>=1&&amount<=999;
        return amount==0;
    }
    int parseAmount(String value){
        if(value==null||!number())return -1;
        if(this==DISTANCE){
            if(!value.matches("[1-9](?:\\.[0-9])?"))return -1;
            int amount=10*(value.charAt(0)-'0')+(value.length()==3?value.charAt(2)-'0':0);
            return valid(amount,"")?amount:-1;
        }
        return value.matches("[1-9][0-9]{0,2}")?Integer.parseInt(value):-1;
    }
    static String decimal(int n){return n/10+"."+n%10;}
    int destination(int current,int amount,int preferred){
        if(!valid(amount,"")||current<MIN||current>MAX)return -1;
        return switch(this){
            case CLOSER -> Math.max(MIN,current-amount);
            case FARTHER -> Math.min(MAX,current+amount);
            case NEAREST -> MIN;
            case FARTHEST -> MAX;
            case DISTANCE -> amount;
            case PREFERRED -> preferred>=MIN&&preferred<=MAX?preferred:-1;
            case SAVE -> current;
            default -> -1;
        };
    }
    String label(String value){
        if(named())return "Make "+value+" "+title.substring(title.lastIndexOf(' ')+1);
        if(this==DISTANCE)return title+" to "+value;
        if(number())return title+" "+value+("1".equals(value)?" step":" steps");
        return title;
    }
    String feedback(int tenths){
        if(this==SAVE)return "Preferred distance saved ("+decimal(tenths)+")";
        if(tenths==MIN)return "Closest distance reached (1.3)";
        if(tenths==MAX)return "Farthest distance reached (9.0)";
        return "Window distance · "+decimal(tenths);
    }

    private static final Pattern SHAPE=Pattern.compile("(?:make|set|change|switch|resize) (.+?) (?:to )?(portrait|landscape|widescreen|ultrawide)(?: mode)?");
    private static final Pattern MOVE=Pattern.compile("(?:move|bring|push) (?:app )?windows? (closer|nearer|farther|further)(?: away)?(?: (\\d{1,3}) (?:times?|steps?))?");
    private static final Pattern ABS=Pattern.compile("(?:set|change) (?:window )?distance (?:to |at )?([1-9](?:\\.[0-9])?)");
    private static final Pattern PROFILE=Pattern.compile("(?:set |change )?hidden (2d|3d) (?:resolution )?(?:to )?(1080p|3840 by 1080|4k)");
    private static VoiceCommands.Match exact(VoiceWindow op,String target,String name){
        return new VoiceCommands.Match(VoiceCommands.byId(op.id()),target,name,1.0,true,false);
    }
    private static VoiceCommands.Match plain(VoiceWindow op){return op==null?null:exact(op,"","");}
    static VoiceCommands.Match parse(String raw, VoiceCommands.Names names){
        if(raw==null||raw.length()>256||raw.matches(".*[0-9]\\s*[/,]\\s*[0-9].*")||raw.matches(".*[-−]\\s*\\d.*"))return null;
        String x=VoiceText.normalize(raw.replace('×','x')).replaceFirst("^(?:can you |could you |would you )?(?:please )?","")
                .replaceFirst(" please$","").replace(" the "," ").replace("multiwindow","multi window")
                .replace("wide screen","widescreen").replace("ultra wide","ultrawide")
                .replaceAll("\\b([03])\\s*d\\s*o\\s*f\\b","$1dof")
                .replaceAll("\\b4 k\\b","4k").replace("1080 p","1080p").replace("3840x1080","3840 by 1080")
                .replace("1920 by 1080","1080p").replace("3840 by 2160","4k")
                .replaceAll("(\\d) point (\\d)\\b","$1.$2");
        if(x.matches(".*\\b(?:no|not|never|cancel|dont|stop)\\b.*"))return null;
        x=x.replaceFirst("^(move|bring|push) ((?:app )?windows?) (\\d{1,3}) (times?|steps?) (closer|nearer|farther|further)(?: away)?$","$1 $2 $5 $3 $4");
        Matcher m=MOVE.matcher(x);
        if(m.matches()){
            VoiceWindow op=m.group(1).startsWith("f")?FARTHER:CLOSER;
            String steps=m.group(2)==null?"1":m.group(2);
            return op.parseAmount(steps)>0?exact(op,steps,steps):null;
        }
        m=ABS.matcher(x);
        if(m.matches()){
            int value=DISTANCE.parseAmount(m.group(1));
            return value<0?null:exact(DISTANCE,decimal(value),decimal(value));
        }
        m=PROFILE.matcher(x);
        if(m.matches())return plain(from((m.group(1).equals("2d")?13:16)
                +(m.group(2).equals("1080p")?0:m.group(2).equals("4k")?2:1)));
        if(x.matches("(?:move|bring) windows? (?:all (?:the )?way closer|as close as possible|to minimum distance)"))return plain(NEAREST);
        if(x.matches("(?:move|push) windows? (?:all (?:the )?way (?:farther|away)|as far (?:away )?as possible|to maximum distance)"))return plain(FARTHEST);
        if(x.matches("use (?:my )?preferred (?:window )?distance"))return plain(PREFERRED);
        if(x.matches("save (?:this|current|this window|current window)(?: distance)? as (?:my )?preferred(?: window)?(?: distance)?"))return plain(SAVE);
        if(x.matches("(?:show|open|list) detected resolutions"))return plain(DETECTED);
        if(x.matches("(?:show|open) hidden(?: display settings| tab| settings)"))return plain(HIDDEN);
        if(x.matches("(?:turn on|enable) display mode selection|display mode selection on"))return plain(SELECT_ON);
        if(x.matches("(?:turn off|disable) display mode selection|display mode selection off"))return plain(SELECT_OFF);
        // Keep tracking phrases distinct from stereoscopic video and from named app targets.
        if(x.matches("(?:enable|turn on) head tracking|head tracking on"))return plain(TRACK);
        if(x.matches("(?:disable|turn off) head tracking|head tracking off"))return plain(FIXED);
        if(x.endsWith(" degrees of freedom"))
            x=x.replaceFirst("\\b([03]) degrees of freedom$", "$1dof");
        if(x.matches("(?:disable|turn off) 3dof"))return plain(FIXED);
        if(x.matches("(?:disable|turn off) 3d"))return plain(TWO);
        if(x.matches("(?:switch to|change to|set|set display to|set display mode to|set window mode to|set resolution to|change resolution to|turn on|enable|use) (?:2d|3d|0dof|3dof|single window|multi window|1080p|4k|ultrawide)(?: mode)?")){
            String ending=x.replaceFirst(" mode$","");
            if(ending.endsWith("single window"))return plain(SINGLE);
            if(ending.endsWith("multi window"))return plain(MULTI);
            return plain(switch(ending.substring(ending.lastIndexOf(' ')+1)){
                case "2d" -> TWO; case "3d" -> THREE; case "0dof" -> FIXED; case "3dof" -> TRACK;
                case "1080p" -> HD; case "4k" -> UHD; case "ultrawide" -> ULTRA; default -> null;
            });
        }
        m=SHAPE.matcher(x);
        if(!m.matches())return null;
        int shape=switch(m.group(2)){case "portrait"->0;case "landscape"->1;case "widescreen"->2;default->3;};
        String app=m.group(1);
        if(app.matches("(?:this |current |active |my )?(?:window|app)|it"))return plain(from(20+shape));
        if(names==null)return null;
        String label=null, id=null;
        String spoken=app.replaceFirst("^(?:app |window )","").replaceFirst(" (?:app|window)$","");
        for(Map.Entry<String,String> entry:names.apps().entrySet()){
            String candidate=VoiceText.normalize(entry.getKey());
            if(!candidate.replace(" ","").equals(spoken.replace(" ","")))continue;
            if(id==null){label=entry.getKey(); id=entry.getValue();}
            else if(!id.equals(entry.getValue()))id+="|"+entry.getValue();
        }
        return id==null?null:exact(from(24+shape),id,label);
    }
}
