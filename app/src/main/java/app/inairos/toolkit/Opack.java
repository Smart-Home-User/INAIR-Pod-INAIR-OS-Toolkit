package app.inairos.toolkit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The object format an Apple TV remote connection uses. Whole numbers are read as Long. */
final class Opack {
    private Opack(){}

    static Map<String,Object> map(Object... pairs){
        Map<String,Object> map=new LinkedHashMap<>();
        for(int i=0;i<pairs.length;i+=2)map.put((String)pairs[i],pairs[i+1]);
        return map;
    }
    static byte[] pack(Object value){
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        write(out,value);
        return out.toByteArray();
    }
    private static void write(ByteArrayOutputStream out,Object value){
        if(value instanceof Boolean yes)out.write(yes?1:2);
        else if(value instanceof Double real){out.write(0x36);number(out,Double.doubleToLongBits(real),8);}
        else if(value instanceof Number whole){
            long n=whole.longValue();
            int size=n<0||n>0xffffffffL?3:n>0xffff?2:n>0xff?1:0;
            if(n>=0 && n<0x28)out.write(8+(int)n);else{out.write(0x30+size);number(out,n,1<<size);}
        }else if(value instanceof String text)bytes(out,text.getBytes(StandardCharsets.UTF_8),0x40,0x61);
        else if(value instanceof byte[] data)bytes(out,data,0x70,0x91);
        else if(value instanceof List<?> list && list.size()<15){
            out.write(0xd0+list.size());
            for(Object item:list)write(out,item);
        }else if(value instanceof Map<?,?> map && map.size()<15){
            out.write(0xe0+map.size());
            for(Map.Entry<?,?> entry:map.entrySet()){write(out,entry.getKey());write(out,entry.getValue());}
        }else throw new IllegalArgumentException();
    }
    private static void bytes(ByteArrayOutputStream out,byte[] data,int small,int sized){
        if(data.length<=0x20)out.write(small+data.length);
        else if(data.length<=0xff){out.write(sized);out.write(data.length);}
        else{out.write(sized+1);number(out,data.length,2);}
        out.write(data,0,data.length);
    }
    private static void number(ByteArrayOutputStream out,long value,int size){
        for(int i=0;i<size;i++)out.write((int)(value>>>8*i));
    }

    static Map<?,?> unpack(byte[] data)throws IOException{
        try{
            if(new Reader(data).next(0) instanceof Map<?,?> map)return map;
        }catch(BufferUnderflowException | IllegalArgumentException damaged){ /* Reported below. */ }
        throw new IOException("Unexpected reply");
    }
    private static final class Reader {
        private final ByteBuffer in;
        /** Values that a later one can refer to by number. */
        private final List<Object> seen=new ArrayList<>();
        private final Set<Object> known=new HashSet<>();
        Reader(byte[] data){in=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);}
        private byte[] take(long size){
            if(size<0||size>in.remaining())throw new BufferUnderflowException();
            byte[] data=new byte[(int)size];in.get(data);return data;
        }
        private long number(int size){
            byte[] data=take(size);long value=0;
            for(int i=0;i<size;i++)value|=(data[i]&0xffL)<<8*i;
            return value;
        }
        Object next(int depth){
            int tag=in.get()&0xff;
            if(depth>12)throw new IllegalArgumentException();
            if(tag==1||tag==2)return tag==1;
            if(tag==4)return null;
            if(tag>=0x08 && tag<=0x2f)return (long)tag-8;
            if(tag>=0xd0 && tag<=0xdf){
                List<Object> list=new ArrayList<>();
                for(int i=0;more(tag,i);i++)list.add(next(depth+1));
                return list;
            }
            if(tag>=0xe0){
                Map<Object,Object> map=new LinkedHashMap<>();
                for(int i=0;more(tag,i);i++)map.put(next(depth+1),next(depth+1));
                return map;
            }
            if(tag>=0xa0){
                long index=tag<=0xc0?tag-0xa0:tag<=0xc4?number(tag-0xc0):-1;
                if(index<0||index>=seen.size())throw new IllegalArgumentException();
                return seen.get((int)index);
            }
            int start=in.position();
            Object value=scalar(tag);
            if(in.position()>start && known.add(value instanceof byte[] data?ByteBuffer.wrap(data):value))seen.add(value);
            return value;
        }
        /** Longer lists end with a marker instead of a count. */
        private boolean more(int tag,int read){
            if((tag&15)<15)return read<(tag&15);
            if(in.get(in.position())!=3)return true;
            in.get();return false;
        }
        private Object scalar(int tag){
            if(tag==0x05)return take(16);
            if(tag==0x06)return number(8);
            if(tag==0x35)return (double)Float.intBitsToFloat((int)number(4));
            if(tag==0x36)return Double.longBitsToDouble(number(8));
            if(tag>=0x30 && tag<=0x33)return number(1<<(tag&15));
            if(tag>=0x40 && tag<=0x64)return new String(take(tag<=0x60?tag-0x40:number(tag&15)),StandardCharsets.UTF_8);
            if(tag>=0x70 && tag<=0x94)return take(tag<=0x90?tag-0x70:number(1<<(tag&15)-1));
            throw new IllegalArgumentException();
        }
    }
}
