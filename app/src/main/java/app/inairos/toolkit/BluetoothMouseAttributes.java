package app.inairos.toolkit;

import java.util.Arrays;

/** Pure HOGP attributes adapted from the approved 2026-11-08 motion-tail diagnostic. No I/O. */
public final class BluetoothMouseAttributes {
    public static final int HID_SERVICE=0x1812, BATTERY_SERVICE=0x180F, DEVICE_INFO_SERVICE=0x180A;
    public static final int REPORT_ID=1, REPORT_PROTOCOL=1, BOOT_PROTOCOL=0;
    public static final int SUCCESS=0, READ_NOT_PERMITTED=2, WRITE_NOT_PERMITTED=3,
            INSUFFICIENT_AUTHENTICATION=5, REQUEST_NOT_SUPPORTED=6, INVALID_OFFSET=7,
            INSUFFICIENT_AUTHORIZATION=8, INVALID_LENGTH=13, UNLIKELY_ERROR=14,
            INSUFFICIENT_ENCRYPTION=15, VALUE_NOT_ALLOWED=19;
    private static final byte[] REPORT_MAP={
            0x05,0x01,0x09,0x02,(byte)0xA1,0x01,(byte)0x85,0x01,0x09,0x01,(byte)0xA1,0x00,
            0x05,0x09,0x19,0x01,0x29,0x03,0x15,0x00,0x25,0x01,(byte)0x95,0x03,0x75,0x01,(byte)0x81,0x02,
            (byte)0x95,0x01,0x75,0x05,(byte)0x81,0x01,
            0x05,0x01,0x09,0x30,0x09,0x31,0x09,0x38,0x15,(byte)0x81,0x25,0x7F,
            0x75,0x08,(byte)0x95,0x03,(byte)0x81,0x06,(byte)0xC0,(byte)0xC0};
    /**
     * With D-pad and media keys on, the mouse (report 1) plus a keyboard (report 2: modifiers, reserved, six keys,
     * usages 0..0x65) and consumer keys (report 3: one 16-bit usage). Each has its own input report characteristic.
     * Hosts cache the map, so a device paired without the keys needs one re-pair.
     */
    public static final int KEYBOARD_REPORT_ID=2, CONSUMER_REPORT_ID=3, KEYBOARD_REPORT_SIZE=8, CONSUMER_REPORT_SIZE=2;
    /** Navigation modes send Enter through Application. Voice has its own text queue. */
    public static final int KEYBOARD_MIN_USAGE=0x28, KEYBOARD_MAX_USAGE=0x65, CONSUMER_MAX_USAGE=0x3FF;
    private static final byte[] KEYS_PART={
            0x05,0x01,0x09,0x06,(byte)0xA1,0x01,(byte)0x85,0x02,
            0x05,0x07,0x19,(byte)0xE0,0x29,(byte)0xE7,0x15,0x00,0x25,0x01,0x75,0x01,(byte)0x95,0x08,(byte)0x81,0x02,
            0x75,0x08,(byte)0x95,0x01,(byte)0x81,0x01,
            0x75,0x08,(byte)0x95,0x06,0x15,0x00,0x25,0x65,0x05,0x07,0x19,0x00,0x29,0x65,(byte)0x81,0x00,(byte)0xC0,
            0x05,0x0C,0x09,0x01,(byte)0xA1,0x01,(byte)0x85,0x03,
            0x15,0x00,0x26,(byte)0xFF,0x03,0x19,0x00,0x2A,(byte)0xFF,0x03,0x75,0x10,(byte)0x95,0x01,(byte)0x81,0x00,(byte)0xC0};
    private static final byte[] KEYS_REPORT_MAP=concat(REPORT_MAP,KEYS_PART);
    private static byte[] concat(byte[] a,byte[] b){byte[] out=Arrays.copyOf(a,a.length+b.length);System.arraycopy(b,0,out,a.length,b.length);return out;}

    public enum Attribute {
        REPORT_MAP(HID_SERVICE,0x2A4B,0), INPUT_REPORT(HID_SERVICE,0x2A4D,0),
        REPORT_REFERENCE(HID_SERVICE,0x2A4D,0x2908), INPUT_CCCD(HID_SERVICE,0x2A4D,0x2902),
        HID_INFORMATION(HID_SERVICE,0x2A4A,0), CONTROL_POINT(HID_SERVICE,0x2A4C,0),
        PROTOCOL_MODE(HID_SERVICE,0x2A4E,0), BOOT_INPUT(HID_SERVICE,0x2A33,0),
        BOOT_CCCD(HID_SERVICE,0x2A33,0x2902), BATTERY_LEVEL(BATTERY_SERVICE,0x2A19,0),
        PNP_ID(DEVICE_INFO_SERVICE,0x2A50,0),
        // The keyboard and consumer reports.
        KEY_REPORT(HID_SERVICE,0x2A4D,0), KEY_REFERENCE(HID_SERVICE,0x2A4D,0x2908), KEY_CCCD(HID_SERVICE,0x2A4D,0x2902),
        MEDIA_REPORT(HID_SERVICE,0x2A4D,0), MEDIA_REFERENCE(HID_SERVICE,0x2A4D,0x2908), MEDIA_CCCD(HID_SERVICE,0x2A4D,0x2902);
        public final int serviceUuid,characteristicUuid,descriptorUuid;
        Attribute(int service,int characteristic,int descriptor){serviceUuid=service;characteristicUuid=characteristic;descriptorUuid=descriptor;}
    }
    /** ENCRYPTED_REQUEST means only this callback passed encrypted attribute permissions. */
    public enum Security { UNKNOWN, UNENCRYPTED, ENCRYPTED_REQUEST }
    public static final class Owner {
        private final String peer;
        public final long generation;
        private Owner(String peer,long generation){this.peer=peer;this.generation=generation;}
        public boolean matchesPeer(String value){return peer.equals(value);}
    }
    public static final class Reply {
        public final int status;
        private final byte[] bytes;
        private Reply(int status,byte[] value){this.status=status;bytes=value.clone();}
        public byte[] value(){return bytes.clone();}
    }
    /** Decoded report fields for offline validation only; not a report producer. */
    public static final class Input {
        public final int buttons,x,y,wheel;
        private Input(int buttons,int x,int y,int wheel){this.buttons=buttons;this.x=x;this.y=y;this.wheel=wheel;}
    }
    private int battery;
    private final byte[] pnpId;
    private Owner current;
    private long nextGeneration;
    private boolean stopped,suspended,inputSubscribed,bootSubscribed;
    private int protocol=REPORT_PROTOCOL;
    /** This session's services include the keyboard and consumer reports; their subscriptions. */
    private final boolean keys;
    private boolean keySubscribed,mediaSubscribed;

    /** Null PnP explicitly means unresolved identity. Syntax validation does not establish vendor ownership. */
    public BluetoothMouseAttributes(int batteryPercent,byte[] externallyAssignedPnpId){
        this(batteryPercent,externallyAssignedPnpId,false);
    }
    public BluetoothMouseAttributes(int batteryPercent,byte[] externallyAssignedPnpId,boolean keys){
        if(batteryPercent < -1 || batteryPercent > 100)throw new IllegalArgumentException("battery range");
        if(externallyAssignedPnpId!=null)validatePnp(externallyAssignedPnpId);
        battery=batteryPercent;pnpId=externallyAssignedPnpId==null?null:externallyAssignedPnpId.clone();
        this.keys=keys;
    }
    public boolean keys(){return keys;}
    public boolean hasPnpIdentity(){return pnpId!=null;}
    public synchronized void updateBattery(int batteryPercent){
        if(batteryPercent < -1 || batteryPercent > 100)throw new IllegalArgumentException("battery range");
        battery=batteryPercent;
    }
    public static byte[] reportMap(){return REPORT_MAP.clone();}
    public static byte[] reportMap(boolean keys){return (keys?KEYS_REPORT_MAP:REPORT_MAP).clone();}
    private static void validatePnp(byte[] value){
        if(value.length!=7||!(value[0]==1||value[0]==2))throw new IllegalArgumentException("PnP shape/source");
        int version=(value[5]&255)|((value[6]&255)<<8);
        for(int shift=0;shift<16;shift+=4)if(((version>>>shift)&15)>9)throw new IllegalArgumentException("PnP version BCD");
    }
    /** Transport must admit the intended connected peer first. Never replaces an active peer. */
    public synchronized Owner begin(String peer){
        if(peer==null||peer.isEmpty()||peer.length()>128)throw new IllegalArgumentException("peer identity");
        for(int i=0;i<peer.length();i++)if(Character.isISOControl(peer.charAt(i)))throw new IllegalArgumentException("peer identity");
        if(stopped||current!=null)return null;
        if(nextGeneration==Long.MAX_VALUE){stopped=true;return null;}
        reset();current=new Owner(peer,++nextGeneration);return current;
    }
    public synchronized boolean disconnect(Owner owner){
        if(!owns(owner))return false;current=null;reset();return true;
    }
    public synchronized void stop(){stopped=true;current=null;reset();}
    public synchronized boolean owns(Owner owner){return !stopped&&owner!=null&&owner==current;}
    private void reset(){protocol=REPORT_PROTOCOL;suspended=false;inputSubscribed=bootSubscribed=keySubscribed=mediaSubscribed=false;}
    /** A security-loss callback revokes observations; a bond alone never grants subscription. */
    public synchronized void securityLost(Owner owner){if(owns(owner))inputSubscribed=bootSubscribed=keySubscribed=mediaSubscribed=false;}
    /** A bonded receiver's remembered key subscriptions, restored with its mouse subscription (report mode only). */
    public synchronized boolean restoreKeySubscriptions(Owner owner,boolean keyboard,boolean media){
        if(!owns(owner)||!keys||suspended||protocol!=REPORT_PROTOCOL)return false;
        keySubscribed|=keyboard;mediaSubscribed|=media;return true;
    }
    /** Whether key reports may be sent now (diagnostic-grade, like {@link #subscriptionObserved}). */
    public synchronized boolean keyboardSubscribed(Owner owner){return owns(owner)&&keys&&!suspended&&protocol==REPORT_PROTOCOL&&keySubscribed;}
    public synchronized boolean mediaSubscribed(Owner owner){return owns(owner)&&keys&&!suspended&&protocol==REPORT_PROTOCOL&&mediaSubscribed;}
    /** A bonded receiver's remembered input subscription, restored for its new session in report mode only. */
    public synchronized boolean restoreInputSubscription(Owner owner){
        if(!owns(owner)||suspended||protocol!=REPORT_PROTOCOL)return false;
        inputSubscribed=true;return true;
    }
    public synchronized int protocolMode(Owner owner){return owns(owner)?protocol:-1;}
    public synchronized boolean suspended(Owner owner){return !owns(owner)||suspended;}
    /** Diagnostic state only. This is NOT authorization for a later notification. */
    public synchronized boolean subscriptionObserved(Owner owner){return owns(owner)&&!suspended&&(protocol==REPORT_PROTOCOL?inputSubscribed:bootSubscribed);}
    private int access(Owner owner,Security security,boolean bonded){
        if(!owns(owner))return INSUFFICIENT_AUTHORIZATION;
        if(security!=Security.ENCRYPTED_REQUEST||!bonded){
            inputSubscribed=bootSubscribed=keySubscribed=mediaSubscribed=false;
            return security==Security.UNENCRYPTED?INSUFFICIENT_ENCRYPTION:INSUFFICIENT_AUTHENTICATION;
        }
        return SUCCESS;
    }
    private static Reply reply(int status){return new Reply(status,new byte[0]);}
    public synchronized Reply read(Owner owner,Attribute attribute,int offset,int maxBytes,Security security,boolean bonded){
        int status=access(owner,security,bonded);if(status!=SUCCESS)return reply(status);
        if(attribute==null)return reply(REQUEST_NOT_SUPPORTED);
        if(maxBytes<1||maxBytes>512)return reply(INVALID_LENGTH);
        byte[] value;
        boolean keyAttribute=attribute==Attribute.KEY_REPORT||attribute==Attribute.KEY_REFERENCE||attribute==Attribute.KEY_CCCD
                ||attribute==Attribute.MEDIA_REPORT||attribute==Attribute.MEDIA_REFERENCE||attribute==Attribute.MEDIA_CCCD;
        if(keyAttribute&&!keys)return reply(REQUEST_NOT_SUPPORTED);
        switch(attribute){
            case REPORT_MAP:value=keys?KEYS_REPORT_MAP:REPORT_MAP;break;
            case KEY_REPORT:value=new byte[KEYBOARD_REPORT_SIZE];break; // Neutral, never a notification.
            case MEDIA_REPORT:value=new byte[CONSUMER_REPORT_SIZE];break;
            case KEY_REFERENCE:value=new byte[]{KEYBOARD_REPORT_ID,1};break;
            case MEDIA_REFERENCE:value=new byte[]{CONSUMER_REPORT_ID,1};break;
            case KEY_CCCD:value=new byte[]{(byte)(keySubscribed?1:0),0};break;
            case MEDIA_CCCD:value=new byte[]{(byte)(mediaSubscribed?1:0),0};break;
            case INPUT_REPORT:value=new byte[4];break; // Host-requested neutral read; never a notification.
            case BOOT_INPUT:value=new byte[3];break;
            case REPORT_REFERENCE:value=new byte[]{REPORT_ID,1};break; // Input report, ID outside payload.
            case INPUT_CCCD:value=new byte[]{(byte)(inputSubscribed?1:0),0};break;
            case BOOT_CCCD:value=new byte[]{(byte)(bootSubscribed?1:0),0};break;
            case HID_INFORMATION:value=new byte[]{0x11,0x01,0,0};break;
            case PROTOCOL_MODE:value=new byte[]{(byte)protocol};break;
            case BATTERY_LEVEL:if(battery<0)return reply(UNLIKELY_ERROR);value=new byte[]{(byte)battery};break;
            case PNP_ID:if(pnpId==null)return reply(REQUEST_NOT_SUPPORTED);value=pnpId;break;
            default:return reply(READ_NOT_PERMITTED);
        }
        if(offset<0||offset>value.length)return reply(INVALID_OFFSET);
        return new Reply(SUCCESS,Arrays.copyOfRange(value,offset,offset+Math.min(maxBytes,value.length-offset)));
    }
    public synchronized Reply write(Owner owner,Attribute attribute,int offset,byte[] value,boolean prepared,Security security,boolean bonded){
        int status=access(owner,security,bonded);if(status!=SUCCESS)return reply(status);
        if(prepared)return reply(REQUEST_NOT_SUPPORTED); // No queue, partial apply or later replay.
        if(offset!=0)return reply(INVALID_OFFSET);
        if(attribute==null)return reply(REQUEST_NOT_SUPPORTED);
        boolean keyCcc=attribute==Attribute.KEY_CCCD||attribute==Attribute.MEDIA_CCCD;
        if(keyCcc&&!keys)return reply(REQUEST_NOT_SUPPORTED);
        if(attribute!=Attribute.INPUT_CCCD&&attribute!=Attribute.BOOT_CCCD&&attribute!=Attribute.PROTOCOL_MODE&&attribute!=Attribute.CONTROL_POINT&&!keyCcc)return reply(WRITE_NOT_PERMITTED);
        int size=attribute==Attribute.INPUT_CCCD||attribute==Attribute.BOOT_CCCD||keyCcc?2:1;
        if(value==null||value.length!=size)return reply(INVALID_LENGTH);
        if(value[0]!=0&&value[0]!=1||size==2&&value[1]!=0)return reply(VALUE_NOT_ALLOWED);
        switch(attribute){
            case INPUT_CCCD:inputSubscribed=value[0]==1;break;
            case BOOT_CCCD:bootSubscribed=value[0]==1;break;
            case KEY_CCCD:keySubscribed=value[0]==1;break;
            case MEDIA_CCCD:mediaSubscribed=value[0]==1;break;
            case PROTOCOL_MODE:protocol=value[0];break;
            case CONTROL_POINT:suspended=value[0]==0;break;
            default:throw new AssertionError();
        }
        return reply(SUCCESS);
    }
    public synchronized Reply executeWrite(Owner owner,boolean execute,Security security,boolean bonded){
        int status=access(owner,security,bonded);return reply(status==SUCCESS?REQUEST_NOT_SUPPORTED:status);
    }
    public static Input parseInputReport(byte[] value,boolean boot){
        if(value==null||value.length!=(boot?3:4))throw new IllegalArgumentException("report payload length");
        if((value[0]&0xF8)!=0)throw new IllegalArgumentException("report button padding");
        for(int i=1;i<value.length;i++)if(value[i]==(byte)0x80)throw new IllegalArgumentException("report signed range");
        return new Input(value[0]&7,value[1],value[2],boot?0:value[3]);
    }
}
