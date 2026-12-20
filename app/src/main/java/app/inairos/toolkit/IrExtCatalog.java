package app.inairos.toolkit;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Parse only the two table leaf runs in the pinned IRext SQLite release. No SQL or native code. */
final class IrExtCatalog {
    private IrExtCatalog() {}
    private record Row(int id, int category, String brand, String model, boolean hex) {}
    private interface Visitor { void row(int id, String[] fields); }

    private static int number(ByteBuffer b) throws IOException {
        int value = 0;
        for (int i=0;i<5;i++) {
            int part = b.get() & 255;
            value = (value << 7) | (part & 127);
            if (part < 128) return value;
        }
        throw new IOException();
    }

    private static void rows(byte[] data, int start, int end, int columns, Visitor visitor) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data);
        int[] types = new int[columns];
        String[] fields = new String[columns];
        for (int page=start; page<end; page+=4096) {
            if (data[page] != 13) throw new IOException();
            int count = b.getShort(page+3) & 65535;
            for (int i=0; i<count; i++) {
                b.position(page+(b.getShort(page+8+2*i) & 65535));
                int bytes = number(b), id = number(b), last = b.position()+bytes;
                int headerEnd = b.position()+number(b);
                if (last > page+4096) throw new IOException();
                for (int k=0;k<columns;k++) types[k] = number(b);
                if (b.position()!=headerEnd) throw new IOException();
                for (int k=0;k<columns;k++) {
                    int t = types[k];
                    fields[k] = switch (t) {
                        case 0 -> "";
                        case 1 -> Integer.toString(b.get());
                        case 2 -> Integer.toString(b.getShort());
                        case 3 -> Integer.toString(b.get()<<16 | (b.getShort() & 65535));
                        case 4 -> Integer.toString(b.getInt());
                        case 8 -> "0";
                        case 9 -> "1";
                        default -> {
                            if (t < 13 || (t & 1)==0) throw new IOException();
                            int n = (t-13)/2;
                            String value = new String(data,b.position(),n,StandardCharsets.UTF_8);
                            b.position(b.position()+n);
                            yield value;
                        }
                    };
                }
                if (b.position() != last) throw new IOException();
                visitor.row(id,fields);
            }
        }
    }

    static final String[] TYPES = {"","AC","TV","Cable box","TV box","IPTV","DVD","Fan","Projector",
            "Stereo","Light","Set-top box","Robot vacuum","Air purifier","Dyson"};
    static int category(IrRemotes.Kind k) {
        return switch (k) {
            case TV -> 2;
            case SET_TOP -> 3;
            case PROJECTOR -> 8;
            case SOUNDBAR -> 9;
            case AC -> 1;
            case LIGHT -> 10;
            case FAN -> 7;
            case CUSTOM -> 0;
        };
    }
    private static boolean accepts(int type, int cat, boolean custom) {
        return type == cat || !custom && (type == 3 && (cat == 4 || cat == 5 || cat == 11) || type == 7 && cat == 14);
    }

    // Key positions are per IRext category. @ commands require explicit destination selection.
    private static final String[] LAYOUTS = {
        "", "",
        "power mute up down left right ok vol_up vol_down back input menu home @Settings digit0 digit1 digit2 digit3 digit4 digit5 digit6 digit7 digit8 digit9",
        "power mute up down left right ok vol_up vol_down back input menu @Page_up @Page_down digit0 digit1 digit2 digit3 digit4 digit5 digit6 digit7 digit8 digit9",
        "power up down left right ok vol_up vol_down back menu home",
        "", "power up down left right ok vol_up vol_down play_pause play_pause.hold @Eject rewind forward menu",
        "power up down left right ok speed_up speed_down oscillate @Fan_speed mode back home menu",
        "power up down left right ok vol_up vol_down @Zoom_out menu @Zoom_in back home menu",
        "power up down left right ok vol_up vol_down mute menu power back home menu",
        "power @Color_1 @Color_2 @Color_3 @Color_4 @Color_0 brighter dimmer on @Flow off back home menu",
        "", "power forward @Reverse left right @Start @Plus @Minus @Auto @Hold @Speed timer @Charge @Reserve",
        "power up down left right @Ion @Plus @Minus @Automatic @Wind_speed mode timer @Night @Force @Anion",
        "power speed_up speed_down @Timer_down @Timer_up @Automatic @Temp_up @Temp_down oscillate @Diffusion @Favorite timer @Sleep @Cool"
    };
    private static final String[][] KEYS = new String[LAYOUTS.length][];
    static {
        for (int i=0;i<KEYS.length;i++) KEYS[i]=LAYOUTS[i==5 || i==11 ? 3 : i].split(" ");
    }

    static String label(IrRemotes.Remote remote, String key) {
        if (key.startsWith("@")) return key.substring(1).replace('_',' ');
        if (remote != null && remote.kind == IrRemotes.Kind.AC && key.startsWith("power"))
            return key.endsWith(IrRemotes.HOLD) ? "Power off (hold)" : "Power on";
        return IrRemotes.label(remote,key);
    }

    private static String clean(String name) {
        return name.replaceAll("[\\p{Cntrl}\\p{Cf}/]"," ").replaceAll("\\s+", " ").trim();
    }

    // The small Pod font has no Han glyphs. Transliterate only labels without Latin names.
    private static final class Names {
        private android.icu.text.Transliterator latin;
        private boolean unavailable;
        String forPod(String name, String id) {
            boolean nonLatin = false;
            for (int i=0;i<name.length();i++) if(name.charAt(i)>255){nonLatin=true;break;}
            if (!nonLatin) return name;
            try {
                if (!unavailable && latin==null)
                    latin=android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII");
                if (latin!=null) {
                    String label=clean(latin.transliterate(name)).replaceAll("[^ -~]", "").trim();
                    if (!label.isEmpty()) return label;
                }
            } catch (RuntimeException unsupported) { unavailable=true; }
            return "Brand " + id;
        }
    }

    static List<IrTvMatches.Profile> read(byte[] data, int type, IrRemotes.Remote r, BooleanSupplier live)
            throws IOException {
        IrExtStore.verify(data);
        IrExtStore.check(live);
        Map<String,String> brands = new HashMap<>();
        rows(data,0,IrExtStore.BRANDS,10,(id,f)->{
            if (!"1".equals(f[4])) return;
            String name=clean(f[7]);
            if (name.isEmpty()) name=clean(f[1]);
            if (!name.isEmpty()) brands.put(Integer.toString(id),name);
        });
        boolean custom = r.kind==IrRemotes.Kind.CUSTOM;
        var labels=new HashMap<String,String>();
        var names=new Names();
        Map<String,List<Row>> wanted=new HashMap<>();
        int zip=IrExtStore.BRANDS+IrExtStore.INDEX;
        rows(data,IrExtStore.BRANDS,zip,23,(id,f)->{
            if (!"1".equals(f[12]) || "00000000000000000000000000000000".equals(f[20])) return;
            int cat = Integer.parseInt(f[1]);
            if (!accepts(type,cat,custom)) return;
            String brand = brands.getOrDefault(f[3],"");
            if (brand.isEmpty()) brand=clean(f[8].isEmpty()?f[4]:f[8]);
            if (brand.isEmpty()) return;
            String original=brand;
            brand=labels.computeIfAbsent(original,k->names.forPod(k,f[3].isEmpty()||"0".equals(f[3])?String.valueOf(id):f[3]));
            if (brand.length()>4 && brand.equals(brand.toUpperCase(Locale.ROOT)))
                brand=brand.substring(0,1)+brand.substring(1).toLowerCase(Locale.ROOT);
            String model = cat == 14 ? clean(f[4]) : "";
            if (model.isEmpty()) model = "Profile " + id;
            wanted.computeIfAbsent("irext-binaries_20260929/irda_"+f[11]+".bin",k->new ArrayList<>())
                    .add(new Row(id,cat,brand,model,"2".equals(f[13])));
        });
        IrExtStore.check(live);
        var profiles = new ArrayList<IrTvMatches.Profile>();
        var pool = new HashMap<IrTvMatches.Signal,IrTvMatches.Signal>();
        var allowed = new HashSet<>(IrRemotes.buttons(r.kind));
        if (r.kind==IrRemotes.Kind.FAN || r.kind==IrRemotes.Kind.LIGHT) {
            allowed.clear();
            int mode=r.kind==IrRemotes.Kind.FAN ? LgRemotePanel.IR_FAN : IrPanels.lightMain(r);
            for (var spot:IrPanels.spots(mode,r)) allowed.add(spot.key());
            if (r.kind==IrRemotes.Kind.FAN && (r.fanMask() & IrRemotes.F_SPEEDS)!=0) allowed.remove("power");
        }
        // Never extract paths. Process only a selected category and discard the downloaded
        // bytes after the search. A size bound also applies to every selected ZIP member.
        try (var in = new ZipInputStream(new ByteArrayInputStream(data,zip,data.length-zip))) {
            byte[] buffer = new byte[2048];
            int seen = 0;
            for (ZipEntry entry; (entry=in.getNextEntry()) != null; ) {
                if (++seen>5700) throw new IOException();
                if ((seen & 31)==0) IrExtStore.check(live);
                var entries = wanted.remove(entry.getName());
                if (entries == null) continue;
                int used=0;
                while (used < buffer.length) {
                    int n=in.read(buffer,used,buffer.length-used);
                    if (n<0) break;
                    used+=n;
                }
                if (used==buffer.length) throw new IOException();
                byte[] code=Arrays.copyOf(buffer,used);
                for (Row row:entries) {
                    Map<String,IrTvMatches.Signal> keys;
                    try { keys = decode(code,row.category,row.hex,allowed,pool); }
                    catch (IllegalArgumentException | IndexOutOfBoundsException unsupported) { continue; }
                    if (keys.isEmpty()) continue;
                    var source=new IrTvMatches.Source(row.brand+" "+row.model,row.brand+"/"+row.id,IrExtStore.REV);
                    profiles.add(new IrTvMatches.Profile(source,keys));
                }
            }
        }
        IrExtStore.check(live);
        return profiles;
    }

    static Map<String,IrTvMatches.Signal> decode(byte[] code,int category,boolean hex,Set<String> allowed,
                Map<IrTvMatches.Signal,IrTvMatches.Signal> pool) {
        var out=new LinkedHashMap<String,IrTvMatches.Signal>();
        if (category==1) {
            int[][] pair=IrExtDecoder.acPower(code);
            if (pair!=null) {
                out.put("power",IrTvMatches.Signal.from(pair[0]));
                out.put("power.hold",IrTvMatches.Signal.from(pair[1]));
            }
            return out;
        }
        var decoder = new IrExtDecoder(code,hex);
        String[] keys = KEYS[category];
        for (int i=0;i<keys.length;i++) {
            String key=keys[i];
            int[] d=decoder.button(i);
            if (d==null) continue;
            if (!allowed.contains(key) && !key.startsWith("@") && !key.endsWith(IrRemotes.HOLD))
                key="@"+IrRemotes.label(null,key).replace(' ','_');
            var signal=IrTvMatches.Signal.from(d);
            var existing=pool.putIfAbsent(signal,signal);
            if (existing!=null && Arrays.equals(existing.pulses(),d)) signal=existing;
            if (out.containsKey(key) && !signal.equals(out.get(key))) key="@"+label(null,key).replace(' ','_')+"_2";
            out.put(key,signal);
        }
        return out;
    }
}
