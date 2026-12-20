package app.inairos.toolkit;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Visual suggestions only. The wire format carries display text and saved shapes. */
final class DrawHintCatalog {
    static final String KEY = "draw_possible_match_catalog";
    static final int MAX_BYTES = 64 * 1024;
    static final byte[] OFF = {0};
    private static final int[] PERCENT = {35, 48, 61, 74, 87, 100};
    private static final int STEPS = 12;
    private static final float MIN_TRAVEL = 68f;
    private static final int MAX_LABEL = 64;

    record Shape(String name, int fingers, float[][] samples, float[][][] fingersBySample,
            String multiLabel, String singleLabel, String multi3d, String single3d) {
        Shape(String name, int fingers, float[][] samples, float[][][] digits, String multi, String single) {
            this(name, fingers, samples, digits, multi, single, multi, single);
        }
        String label(int windowMode) {
            return switch (windowMode) {
                case ExternalShortcutPolicy.MULTI -> multiLabel;
                case ExternalShortcutPolicy.SINGLE -> singleLabel;
                case 2 -> multi3d;
                case 3 -> single3d;
                default -> name;
            };
        }
    }
    private record Entry(Shape shape, List<float[][]> prefixes) { }
    private final List<Entry> entries;

    private record Labels(String multi, String single, String multi3d, String single3d, boolean same) { }
    record Held(Shape shape, String heading, String detail, boolean ready) { }
    private final List<Labels> holdLabels;
    private final List<DrawGestureMatcher.Template> templates;
    private final int strictness;
    final boolean early;

    private DrawHintCatalog(List<Entry> entries, List<Labels> labels, int strictness, boolean early) {
        this.entries=entries;
        this.holdLabels=labels;
        this.strictness=strictness;
        this.early=early;
        templates=new ArrayList<>(labels.size());
        for (int i=0;i<labels.size();i++) {
            Shape shape=entries.get(i).shape();
            templates.add(new DrawGestureMatcher.Template(i,shape.fingers(),shape.samples(),shape.fingersBySample()));
        }
    }

    boolean canPreviewHold() { return !templates.isEmpty(); }

    // Only display strings cross this boundary. A release is evaluated independently in the app.
    Held held(float[] path, float[][] digits, int fingers, int windowMode) {
        DrawGestureMatcher.Result match=DrawGestureMatcher.match(path,digits,fingers,templates,strictness);
        if (!match.matched()) return new Held(null,"Keep drawing",
                "too-close-to-call".equals(match.reason()) ? "Too similar" : "No match",false);
        int index=(int)match.id();
        Shape shape=entries.get(index).shape();
        Labels labels=holdLabels.get(index);
        if (!ShortcutSlots.valid(windowMode))
            return new Held(shape,shape.name(),"Mode unknown",false);
        String detail=switch (windowMode) {
            case 1 -> labels.single();
            case 2 -> labels.multi3d();
            case 3 -> labels.single3d();
            default -> labels.multi();
        };
        return detail.isEmpty() ? new Held(shape,shape.name(),"No action in this mode",false)
                : new Held(shape,"Lift to run",detail,true);
    }
    boolean empty() { return entries.isEmpty(); }

    static byte[] encode(List<DrawGestureStore.Gesture> saved) {
        return encode(saved,true,DrawGestureMatcher.NORMAL,null);
    }

    static byte[] encode(List<DrawGestureStore.Gesture> saved, boolean early, int strictness,
            java.util.function.BiFunction<DrawGestureStore.Gesture,Integer,String> label) {
        boolean held=label!=null;
        if (!early && !held) return OFF;
        try {
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();
            DataOutputStream data=new DataOutputStream(buffer);
            int count=0;
            for (var g:saved) if (g.enabled()) count++;
            if (count>DrawGestureStore.MAX_GESTURES) return OFF;
            boolean extended=false;
            for (var g:saved) if (g.enabled() && (!g.inherits(2) || !g.inherits(3))) extended=true;
            data.writeByte((held?3:2)+(extended?2:0));
            if (held) {
                data.writeByte(strictness);
                data.writeBoolean(early);
            }
            data.writeByte(count);
            for (var g:saved) {
                if (!g.enabled()) continue;
                data.writeUTF(g.name());
                data.writeUTF(DrawActions.label(g.action(ExternalShortcutPolicy.MULTI)));
                data.writeUTF(DrawActions.label(g.action(ExternalShortcutPolicy.SINGLE)));
                if (extended) for (int slot=2;slot<4;slot++) data.writeUTF(DrawActions.label(g.action(slot)));
                if (held) {
                    data.writeBoolean(g.sameInBothModes());
                    String multi=caption(label.apply(g,ExternalShortcutPolicy.MULTI));
                    data.writeUTF(multi);
                    data.writeUTF(g.sameInBothModes()?multi:caption(label.apply(g,ExternalShortcutPolicy.SINGLE)));
                    if (extended) for (int slot=2;slot<4;slot++)
                        data.writeUTF(g.sameInBothModes()?multi:caption(label.apply(g,slot)));
                }
                data.writeByte(g.fingers());
                data.writeByte(g.samples().length);
                data.writeBoolean(g.fingerSamples()!=null);
                for (int s=0;s<g.samples().length;s++) {
                    writePath(data,g.samples()[s],held);
                    if (g.fingerSamples()!=null) for (float[] path:g.fingerSamples()[s]) writePath(data,path,held);
                }
            }
            return buffer.size()<=MAX_BYTES ? buffer.toByteArray():OFF;
        } catch (IOException invalid) { return OFF; }
    }

    private static String caption(String text) {
        String clean=text.replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").trim();
        if (clean.length()<=MAX_LABEL) return clean;
        int end=MAX_LABEL-3;
        if (Character.isHighSurrogate(clean.charAt(end-1))) end--;
        return clean.substring(0,end)+"...";
    }

    private static void writePath(DataOutputStream out,float[] path,boolean held) throws IOException {
        for (float point:path) {
            if (!Float.isFinite(point)||Math.abs(point)>2f) throw new IOException();
            // Preserve exactly the 12-bit samples used by DrawGestureStore at release.
            out.writeShort(held ? Math.round((point+2f)/4f*4095f) : Math.round(point*16000f));
        }
    }

    private static float[] readPath(DataInputStream in,int points,boolean held) throws IOException {
        float[] path=new float[2*points];
        for (int i=0;i<path.length;i++) {
            path[i]=held ? in.readUnsignedShort()*4f/4095f-2f : in.readShort()/16000f;
            if (Math.abs(path[i])>2f) throw new IOException();
        }
        return path;
    }

    /** Null signals malformed input. One zero byte explicitly clears the catalog. */
    static DrawHintCatalog decode(byte[] bytes) {
        if (bytes==null || bytes.length==0 || bytes.length>MAX_BYTES) return null;
        if (bytes.length==1 && bytes[0]==0) return new DrawHintCatalog(List.of(),List.of(),DrawGestureMatcher.NORMAL,false);
        try {
            DataInputStream data=new DataInputStream(new ByteArrayInputStream(bytes));
            int version=data.readUnsignedByte();
            if (version<1 || version>5) return null;
            boolean extended=version>=4, held=version==3 || version==5;
            int strictness=held?data.readUnsignedByte():DrawGestureMatcher.NORMAL;
            int early=held?data.readUnsignedByte():1;
            if (strictness!=DrawGestureMatcher.clampStrictness(strictness) || early>1) return null;
            List<Labels> labels=new ArrayList<>();
            int count=data.readUnsignedByte();
            if (count>DrawGestureStore.MAX_GESTURES) return null;
            List<Entry> entries=new ArrayList<>(count);
            for (int i=0;i<count;i++) {
                String name=data.readUTF();
                String multiLabel=version>=2?data.readUTF():name;
                String singleLabel=version>=2?data.readUTF():name;
                String m3=extended?data.readUTF():multiLabel, s3=extended?data.readUTF():singleLabel;
                if (m3.isBlank() || s3.isBlank() || m3.length()>MAX_LABEL || s3.length()>MAX_LABEL) return null;
                if (held) {
                    int same=data.readUnsignedByte();
                    String a=data.readUTF(),b=data.readUTF();
                    if (same>1 || same==1 && !a.equals(b) || a.length()>MAX_LABEL || b.length()>MAX_LABEL
                            || !a.equals(caption(a)) || !b.equals(caption(b))) return null;
                    String c=extended?data.readUTF():a, d=extended?data.readUTF():b;
                    if (same==1 && (!a.equals(c) || !a.equals(d)) || !c.equals(caption(c)) || !d.equals(caption(d))) return null;
                    labels.add(new Labels(a,b,c,d,same==1));
                }
                int fingers=data.readUnsignedByte(),samples=data.readUnsignedByte(),multi=data.readUnsignedByte();
                if (name.isBlank() || name.length()>DrawGestureStore.MAX_NAME || fingers<1 || fingers>5
                        || multiLabel.isBlank() || multiLabel.length()>MAX_LABEL
                        || singleLabel.isBlank() || singleLabel.length()>MAX_LABEL
                        || samples<1 || samples>DrawGestureStore.SAMPLES || multi>1
                        || multi==1 && (fingers<2||fingers>DrawStrokeCapture.MAX_FINGERS)) return null;
                float[][] mid=new float[samples][];
                float[][][] sets=multi==0?null:new float[samples][fingers][];
                List<float[][]> prefixes=new ArrayList<>();
                for (int s=0;s<samples;s++) {
                    mid[s]=readPath(data,DrawGestureMatcher.POINTS,held);
                    if (sets!=null) for (int f=0;f<fingers;f++) sets[s][f]=readPath(data,DrawGestureMatcher.FINGER_POINTS,held);
                    if (early==1) for (int pct:PERCENT) {
                        float[][] prefix=sample(sets==null?new float[][]{mid[s]}:sets[s],pct);
                        if (prefix!=null) prefixes.add(prefix);
                    }
                }
                entries.add(new Entry(new Shape(name,fingers,mid,sets,multiLabel,singleLabel,m3,s3),prefixes));
            }
            return data.available()==0?new DrawHintCatalog(entries,labels,strictness,early==1):null;
        } catch (IOException invalid) { return null; }
    }

    /** Resample each finger then center and uniformly scale all fingers together. Preserve direction and orientation. */
    private static float[][] sample(float[][] tracks,int percent) {
        float[][] result=new float[tracks.length][];
        float left=Float.MAX_VALUE,top=Float.MAX_VALUE,right=-Float.MAX_VALUE,bottom=-Float.MAX_VALUE;
        for (int f=0;f<tracks.length;f++) {
            float[] path=tracks[f];
            if (path==null || path.length<2) return null;
            int n=Math.max(1,Math.round(path.length/2f*percent/100f));
            if (n<path.length/2) path=Arrays.copyOf(path,n*2);
            float[] points=DrawGestureMatcher.resample(path,STEPS);
            if (points==null) {
                points=new float[STEPS*2];
                for(int i=0;i<points.length;i+=2) {points[i]=path[0];points[i+1]=path[1];}
            }
            result[f]=points;
            for (int i=0;i<points.length;i+=2) {
                left=Math.min(left,points[i]);right=Math.max(right,points[i]);
                top=Math.min(top,points[i+1]);bottom=Math.max(bottom,points[i+1]);
            }
        }
        float scale=Math.max(right-left,bottom-top);
        if (!(scale>0f)) return null;
        float cx=(right+left)*.5f,cy=(bottom+top)*.5f;
        for (float[] points:result) for (int i=0;i<points.length;i+=2) {
            points[i]=(points[i]-cx)/scale;points[i+1]=(points[i+1]-cy)/scale;
        }
        return result;
    }

    Shape possible(float[] midpoint,float[][] digits,int fingers) {
        float[][] middle=null, individual=null;
        if (substantial(midpoint)) middle=sample(new float[][]{midpoint},100);
        if (digits!=null && digits.length==fingers) {
            for (float[] digit:digits) if (substantial(digit)) {individual=sample(digits,100);break;}
        }
        Shape candidate=null;
        float best=Float.MAX_VALUE,next=Float.MAX_VALUE;
        for (Entry entry:entries) {
            Shape shape=entry.shape;
            if (shape.fingers!=fingers) continue;
            float[][] live=shape.fingersBySample==null?middle:individual;
            if (live==null) continue;
            float score=Float.MAX_VALUE;
            for (float[][] prefix:entry.prefixes) score=Math.min(score,distance(live,prefix));
            if (score<best) {next=best;best=score;candidate=shape;}
            else next=Math.min(next,score);
        }
        return best<=.09f && next>.115f && next-best>=.045f ? candidate:null;
    }

    private static boolean substantial(float[] path) {
        return path!=null && path.length>=8 && DrawGestureMatcher.pathLength(path)>=MIN_TRAVEL;
    }
    private static float distance(float[][] a,float[][] b) {
        if (a.length==1) return (float)Math.sqrt(squared(a[0],b[0])/STEPS);
        float aa=squared(a[0],b[0]),ab=squared(a[0],b[1]),ba=squared(a[1],b[0]),bb=squared(a[1],b[1]);
        if (a.length==2) return (float)Math.sqrt(Math.min(aa+bb,ab+ba)/(2*STEPS));
        // Minimize across finger assignments. Keep these nine short dot products off the per-prefix heap.
        float ac=squared(a[0],b[2]),bc=squared(a[1],b[2]),ca=squared(a[2],b[0]);
        float cb=squared(a[2],b[1]),cc=squared(a[2],b[2]);
        float first=aa+Math.min(bb+cc,bc+cb);
        float second=ab+Math.min(ba+cc,bc+ca);
        float third=ac+Math.min(ba+cb,bb+ca);
        float best=Math.min(first,Math.min(second,third));
        return (float)Math.sqrt(best/(STEPS*a.length));
    }
    private static float squared(float[] a,float[] b) {
        float sum=0;
        for(int i=0;i<a.length;i++) {float d=a[i]-b[i];sum+=d*d;}
        return sum;
    }
}
