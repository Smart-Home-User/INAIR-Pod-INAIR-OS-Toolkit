package app.inairos.toolkit;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Exact hash-pinned ChannelData + Java Bundle primitive wire format; never unmarshals objects. */
final class Ai3dReplyDecoder {
    static Boolean decode(byte[] bytes, int offset, int display, String pkg) {
        if(bytes==null || bytes.length>16384 || offset<0 || offset>bytes.length) return null;
        try {
            ByteBuffer in=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            in.position(offset);
            // readTypedObject presence, ChannelData.action, ChannelData bundle presence.
            if(in.getInt()!=1 || in.getInt()!=1020 || in.getInt()!=1) return null;
            int size=in.getInt();
            if(size<4 || size!=in.remaining()-4 || in.getInt()!=0x4c444e42) return null;
            if(in.getInt()!=4) return null;
            int seen=0;
            Boolean enabled=null;
            for(int i=0;i<4;i++) {
                String key=string(in);
                int type=in.getInt(), bit;
                switch(key) {
                    case "action":
                        bit=1; if(type!=0 || !"get_ai3d_result".equals(string(in))) return null; break;
                    case "package_name":
                        bit=2; if(type!=0 || !pkg.equals(string(in))) return null; break;
                    case "display_id":
                        bit=4; if(type!=1 || in.getInt()!=display) return null; break;
                    case "is_open_ai3d":
                        bit=8; if(type!=9) return null;
                        int flag=in.getInt(); if(flag!=0 && flag!=1) return null; enabled=flag==1; break;
                    default: return null;
                }
                if((seen&bit)!=0) return null;
                seen|=bit;
            }
            return seen==15 && !in.hasRemaining() ? enabled : null;
        } catch(RuntimeException malformed) { return null; }
    }

    private static String string(ByteBuffer in) {
        int length=in.getInt();
        if(length<0 || length>255 || 2L*(length+1)>in.remaining()) throw new IllegalArgumentException();
        int start=in.position(), end=start+length*2;
        String value=new String(in.array(),start,length*2,StandardCharsets.UTF_16LE);
        in.position(end);
        if(in.getShort()!=0) throw new IllegalArgumentException();
        while((in.position()&3)!=0) if(in.get()!=0) throw new IllegalArgumentException();
        return value;
    }
    private Ai3dReplyDecoder() {}
}
