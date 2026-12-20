package app.inairos.toolkit;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.math.BigInteger;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import android.util.Base64;
import android.view.KeyEvent;

/** Bounded legacy TCP ADB client. It only sends the keys in {@link #allowed}, and exposes no other shell command. */
final class AdbMediaWire implements AutoCloseable {
    static final int CNXN=0x4e584e43,AUTH=0x48545541,OPEN=0x4e45504f,
            OKAY=0x59414b4f,WRTE=0x45545257,CLSE=0x45534c43,STLS=0x534c5453;
    private final Socket socket=new Socket(Proxy.NO_PROXY);
    private DataInputStream input;private OutputStream output;
    /** The device no longer accepts this Pod's key. */
    static final class NotAuthorized extends IOException {
        NotAuthorized(){super("Authorization required. Use Authorize again in ADB devices.");}
    }
    static final class Packet {
        final int command,a,b;final byte[] data;
        Packet(int c,int a,int b,byte[] d){command=c;this.a=a;this.b=b;data=d;}
    }
    static InetAddress address(String host,int port)throws IOException {
        if(host==null||port<1||port>65535||(!host.matches("[0-9.]+")&&!host.matches("[0-9a-fA-F:]+")))
            throw new IOException("Enter a local IP address and port (1–65535)");
        if(!android.net.InetAddresses.isNumericAddress(host) || (!host.contains(":") && host.split("\\.",-1).length!=4))
            throw new IOException("Enter a numeric local IP address");
        InetAddress a=android.net.InetAddresses.parseNumericAddress(host);
        if(!host.contains(":") && !a.getHostAddress().equals(host))throw new IOException("Enter the IPv4 address without leading zeros");
        if(host.contains(":") && a.getAddress().length!=16)throw new IOException("Use the receiver’s native local IP address");
        if(!(a.isSiteLocalAddress()||a.isLinkLocalAddress())||a.isMulticastAddress()||a.isLoopbackAddress())
            throw new IOException("Use a private local-network address");return a;
    }
    AdbMediaWire(android.net.Network network,String host,int port)throws IOException {
        try{InetAddress target=address(host,port);
            network.bindSocket(socket);
            socket.connect(new InetSocketAddress(target,port),3000);socket.setSoTimeout(4000);
            input=new DataInputStream(socket.getInputStream());output=socket.getOutputStream();
        }catch(IOException e){close();throw e;}
    }
    /** Stream seam for isolated protocol tests; normal callers use the validated endpoint constructor. */
    AdbMediaWire(InputStream in,OutputStream out){input=new DataInputStream(in);output=out;}
    void authorize(String alias,boolean allowPrompt)throws Exception {
        socket.setSoTimeout(allowPrompt?25000:4000);
        send(CNXN,0x01000000,4096,"host::INAIR Pod Toolkit\0".getBytes(StandardCharsets.UTF_8));
        boolean signed=false,offered=false;
        for(int i=0;i<5;i++){
            Packet p=read(input);
            if(p.command==CNXN){if(!signed)throw new IOException("This receiver does not require debugging authorization");
                if(p.a<0x01000000||p.b<4096)throw new IOException("Unsupported ADB version");return;}
            if(p.command==STLS)throw new IOException("Wireless-debugging TLS pairing is not supported in this version");
            if(p.command!=AUTH||p.a!=1||p.data.length!=20)throw new IOException("Not a supported network ADB endpoint");
            if(!signed){send(AUTH,2,0,sign(alias,p.data));signed=true;}
            else if(allowPrompt&&!offered){send(AUTH,3,0,publicMessage(alias));offered=true;}
            else throw new NotAuthorized();
        }throw new IOException("Authorization did not complete");
    }
    static byte[] sign(String alias,byte[] token)throws Exception {
        if(token.length!=20)throw new IOException("Invalid ADB challenge");
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        PrivateKey key=(PrivateKey)store.getKey(alias,null);if(key==null)throw new NotAuthorized();
        Signature signature=Signature.getInstance("NONEwithRSA");signature.initSign(key);
        signature.update(new byte[]{0x30,0x21,0x30,0x09,0x06,0x05,0x2b,0x0e,0x03,0x02,0x1a,0x05,0x00,0x04,0x14});
        signature.update(token);return signature.sign();
    }
    static byte[] publicMessage(String alias)throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        RSAPublicKey key=(RSAPublicKey)store.getCertificate(alias).getPublicKey();
        return (Base64.encodeToString(publicBytes(key),Base64.NO_WRAP)+" Toolkit@Pod\0").getBytes(StandardCharsets.UTF_8);
    }
    /** The key's fingerprint, as Android's debugging prompt shows it. */
    static String fingerprint(String alias)throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        StringBuilder text=new StringBuilder();
        for(byte part:MessageDigest.getInstance("MD5").digest(publicBytes((RSAPublicKey)store.getCertificate(alias).getPublicKey())))
            text.append(text.length()==0?"":":").append(String.format(java.util.Locale.ROOT,"%02X",part));
        return text.toString();
    }
    static byte[] publicBytes(RSAPublicKey key)throws IOException {
        BigInteger n=key.getModulus(),two32=BigInteger.ONE.shiftLeft(32);
        if(n.bitLength()!=2048||!key.getPublicExponent().equals(BigInteger.valueOf(65537)))throw new IOException("Unsupported ADB key");
        ByteBuffer b=ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(n.mod(two32).modInverse(two32).negate().mod(two32).intValue());
        b.put(little(n));b.put(little(BigInteger.ONE.shiftLeft(4096).mod(n)));b.putInt(65537);return b.array();
    }
    private static byte[] little(BigInteger value){byte[] out=new byte[256],big=value.toByteArray();
        for(int i=0;i<256&&i<big.length;i++)out[i]=big[big.length-1-i];return out;}
    static int mediaKey(int action){return switch(action){case 1->85;case 2->88;case 3->87;case 4->89;case 5->90;case 6->86;default->0;};}
    void media(int action)throws IOException {press(mediaKey(action));}
    /** Remote and media buttons, as Android key codes. */
    static boolean allowed(int key){
        return switch(key){
            case KeyEvent.KEYCODE_HOME,KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_MENU,KeyEvent.KEYCODE_VOLUME_UP,
                    KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_VOLUME_MUTE,KeyEvent.KEYCODE_POWER,
                    KeyEvent.KEYCODE_MEDIA_PLAY,KeyEvent.KEYCODE_MEDIA_PAUSE -> true;
            default -> key>=KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && key<=KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
        };
    }
    private int stream;
    private AdbMediaDevices.Device owner;
    /** Every button is checked against this saved device as it is sent. */
    void sendOnlyTo(AdbMediaDevices.Device device){owner=device;}
    void press(int key)throws IOException {
        if(!allowed(key))throw new IOException("Unsupported button");
        int local=++stream;
        socket.setSoTimeout(4000);
        String command="shell:input keyevent "+key+"; echo __TOOLKIT_EXIT__$?\0";
        AdbMediaDevices.Write open=()->send(OPEN,local,0,command.getBytes(StandardCharsets.UTF_8));
        if(owner==null)open.run();else AdbMediaDevices.whileSaved(owner,open);
        int remote=0,total=0;
        ByteArrayOutputStream result=new ByteArrayOutputStream();
        for(int i=0;i<64;i++){
            Packet p=read(input);
            if(p.b>0&&p.b<local)continue; // The end of an earlier button.
            if(p.b!=local)throw new IOException("Unexpected ADB stream");
            if(p.command==OKAY){if(remote!=0&&remote!=p.a)throw new IOException("ADB stream changed");remote=p.a;}
            else if(p.command==WRTE&&remote!=0&&p.a==remote){
                total+=p.data.length;if(total>16384)throw new IOException("ADB output limit exceeded");
                result.write(p.data);send(OKAY,local,remote,new byte[0]);
            }else if(p.command==CLSE){send(CLSE,local,p.a,new byte[0]);
                if(!result.toString(StandardCharsets.UTF_8.name()).trim().endsWith("__TOOLKIT_EXIT__0"))
                    throw new IOException("Device did not accept the button");return;
            }else throw new IOException("Unexpected ADB response");
        }throw new IOException("ADB response limit exceeded");
    }
    private void send(int command,int a,int b,byte[] data)throws IOException{output.write(encode(command,a,b,data));output.flush();}
    static byte[] encode(int command,int a,int b,byte[] data){int sum=0;for(byte v:data)sum+=v&255;
        ByteBuffer bytes=ByteBuffer.allocate(24+data.length).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(command).putInt(a).putInt(b).putInt(data.length).putInt(sum).putInt(~command).put(data);return bytes.array();}
    static Packet read(DataInputStream input)throws IOException {
        byte[] header=new byte[24];input.readFully(header);ByteBuffer b=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int command=b.getInt(),a=b.getInt(),other=b.getInt(),length=b.getInt(),checksum=b.getInt(),magic=b.getInt();
        if(magic!=~command||length<0||length>4096)throw new IOException("Invalid ADB frame");
        byte[] data=new byte[length];input.readFully(data);int sum=0;for(byte v:data)sum+=v&255;
        if(sum!=checksum)throw new IOException("Invalid ADB checksum");return new Packet(command,a,other,data);
    }
    @Override public void close(){try{socket.close();}catch(IOException ignored){}}
}
