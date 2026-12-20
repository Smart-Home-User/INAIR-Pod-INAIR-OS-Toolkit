package app.inairos.toolkit;

import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import java.security.interfaces.RSAPublicKey;
import java.util.*;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;
import android.security.keystore.*;

/** Independent encoder for the TV Remote v2 pairing and media-key wire formats. */
final class TvRemoteWire implements AutoCloseable {
    private static final java.util.concurrent.ExecutorService CLOSER=java.util.concurrent.Executors.newCachedThreadPool();
    private volatile boolean closed;
    static final class Message {
        final Map<Integer,byte[]> bytes=new HashMap<>();
        final Map<Integer,Long> numbers=new HashMap<>();
        Message child(int field)throws IOException{return decode(bytes.getOrDefault(field,new byte[0]));}
        long number(int field){return numbers.getOrDefault(field,0L);}
        boolean has(int field){return bytes.containsKey(field);}
    }
    static byte[] message(Object... pairs){
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int i=0;i<pairs.length;i+=2){int field=(Integer)pairs[i];Object value=pairs[i+1];
            if(value instanceof Number){varint(out,field*8);varint(out,((Number)value).longValue());}
            else{byte[] b=value instanceof byte[]?(byte[])value:value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                varint(out,field*8+2);varint(out,b.length);out.write(b,0,b.length);}
        }return out.toByteArray();
    }
    static void varint(OutputStream out,long value){
        try{while((value&~127L)!=0){out.write((int)(value&127)|128);value>>>=7;}out.write((int)value);}catch(IOException e){throw new java.io.UncheckedIOException(e);}
    }
    static long integer(InputStream in)throws IOException{
        return integer(in,in.read());
    }
    private static long integer(InputStream in,int first)throws IOException{
        long result=0;for(int shift=0;shift<64;shift+=7){int b=shift==0?first:in.read();if(b<0)throw new EOFException();
            if(shift==63&&(b&254)!=0)throw new IOException("Invalid integer");
            result|=(long)(b&127)<<shift;if((b&128)==0)return result;}
        throw new IOException("Invalid integer");
    }
    static Message decode(byte[] data)throws IOException{
        if(data.length>65536)throw new IOException("Oversize message");
        Message m=new Message();ByteArrayInputStream in=new ByteArrayInputStream(data);
        while(in.available()>0){long tag=integer(in);int field=(int)(tag>>>3),type=(int)(tag&7);if(field<=0)throw new IOException("Invalid field");
            if(type==0)m.numbers.put(field,integer(in));
            else if(type==2){long n=integer(in);if(n<0||n>in.available())throw new IOException("Invalid field size");
                byte[] b=new byte[(int)n];new DataInputStream(in).readFully(b);m.bytes.put(field,b);}
            else if(type==1||type==5){int n=type==1?8:4;if(in.skip(n)!=n)throw new EOFException();}
            else throw new IOException("Invalid wire type");
        }return m;
    }
    static String newIdentity()throws Exception{
        return newIdentity("toolkit-tv-");
    }
    static String newIdentity(String prefix)throws Exception{
        String alias=prefix+UUID.randomUUID();
        KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA","AndroidKeyStore");
        generator.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
            .setKeySize(2048).setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512)
            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,KeyProperties.SIGNATURE_PADDING_RSA_PSS)
            // Conscrypt performs TLS signature encoding before its raw RSA keystore operation.
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setCertificateSubject(new X500Principal("CN=INAIR Pod Toolkit"))
            .setCertificateSerialNumber(BigInteger.ONE).setCertificateNotBefore(new Date(1577836800000L))
            .setCertificateNotAfter(new Date(2524608000000L)).build());
        generator.generateKeyPair();return alias;
    }
    static void deleteIdentity(String alias){try{KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);k.deleteEntry(alias);}catch(Exception ignored){}}
    static byte[] publicPin(X509Certificate certificate)throws Exception{return MessageDigest.getInstance("SHA-256").digest(certificate.getPublicKey().getEncoded());}
    static byte[] unsigned(BigInteger value){byte[] b=value.toByteArray();return b.length>1&&b[0]==0?Arrays.copyOfRange(b,1,b.length):b;}
    static final class CodeMismatch extends IOException {
        CodeMismatch() { super("Code does not match this TV; check it and try again"); }
    }
    static byte[] pairingSecret(RSAPublicKey client,RSAPublicKey server,String code)throws Exception{
        if(code==null||!code.matches("(?i)[0-9a-f]{6}"))throw new IOException("Enter the six-character code shown on the TV");
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        digest.update(unsigned(client.getModulus()));digest.update(unsigned(client.getPublicExponent()));
        digest.update(unsigned(server.getModulus()));digest.update(unsigned(server.getPublicExponent()));
        digest.update((byte)Integer.parseInt(code.substring(2,4),16));digest.update((byte)Integer.parseInt(code.substring(4,6),16));
        byte[] result=digest.digest();
        if((result[0]&255)!=Integer.parseInt(code.substring(0,2),16))throw new CodeMismatch();
        return result;
    }
    private final SSLSocket socket;
    private final X509Certificate client;
    private final InputStream in;
    private final OutputStream out;
    private static final int VOLUME_FEATURE=64;
    private volatile int features;
    private volatile int volume=-1;
    private volatile boolean muted;
    private volatile LgRemotePanel.PowerState power=LgRemotePanel.PowerState.UNKNOWN;
    private volatile Runnable observer=()->{};
    /** Volume and power as the TV last reported them. The observer runs on the reading thread after each change. */
    int volume(){return volume;}
    boolean muted(){return muted;}
    LgRemotePanel.PowerState power(){return power;}
    void observe(Runnable changed){observer=changed;}
    void pressPower()throws IOException{send(message(10,message(1,android.view.KeyEvent.KEYCODE_POWER,2,3)));}
    private int requestedFeatures=35;
    boolean hasVolumeControls(){return (features&VOLUME_FEATURE)!=0;}
    void volumeKey(int key)throws IOException{
        if(!hasVolumeControls() || key!=android.view.KeyEvent.KEYCODE_VOLUME_UP && key!=android.view.KeyEvent.KEYCODE_VOLUME_DOWN
                && key!=android.view.KeyEvent.KEYCODE_VOLUME_MUTE)throw new IOException("Volume unavailable");
        send(message(10,message(1,key,2,3)));
    }
    static TvRemoteWire forPairing(String host,int port,String alias)throws Exception{
        return new TvRemoteWire(host,port,alias,null);
    }
    static TvRemoteWire forRemote(String host,int port,String alias,byte[] pin)throws Exception{
        if(pin==null||pin.length!=32)throw new IOException("Missing saved TV identity");
        return new TvRemoteWire(host,port,alias,pin.clone());
    }
    private TvRemoteWire(String host,int port,String alias,byte[] pin)throws Exception{
        InetAddress address=InetAddress.getByName(host);
        if(!(address.isSiteLocalAddress()||address.isLinkLocalAddress())||address.isMulticastAddress())throw new IOException("Use a local network address");
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        PrivateKey key=(PrivateKey)store.getKey(alias,null);client=(X509Certificate)store.getCertificate(alias);
        if(key==null||client==null)throw new IOException("Pair this TV again");
        X509KeyManager km=new X509KeyManager(){
            public String[] getClientAliases(String t,java.security.Principal[] p){return new String[]{alias};}
            public String chooseClientAlias(String[] t,java.security.Principal[] p,Socket s){return alias;}
            public String[] getServerAliases(String t,java.security.Principal[] p){return null;}
            public String chooseServerAlias(String t,java.security.Principal[] p,Socket s){return null;}
            public X509Certificate[] getCertificateChain(String a){return new X509Certificate[]{client};}
            public PrivateKey getPrivateKey(String a){return key;}
        };
        SSLContext tls=SSLContext.getInstance("TLS");tls.init(new KeyManager[]{km},new TrustManager[]{new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException{throw new CertificateException("Client trust not supported");}
            public void checkServerTrusted(X509Certificate[] c,String a)throws CertificateException{
                if(c.length==0)throw new CertificateException("Missing TV identity");
                if(pin!=null)try{if(!MessageDigest.isEqual(pin,publicPin(c[0])))throw new CertificateException("TV identity changed; pair again");}
                    catch(CertificateException e){throw e;}catch(Exception e){throw new CertificateException(e);}
                // Only initial explicit pairing permits an unpinned local certificate.
                // The displayed code authenticates both public keys before saving it.
            }
        }},null);
        socket=(SSLSocket)tls.getSocketFactory().createSocket();
        try{socket.connect(new InetSocketAddress(address,port),3000);socket.setSoTimeout(5000);socket.startHandshake();
            in=socket.getInputStream();out=socket.getOutputStream();
        }catch(Exception e){socket.close();throw e;}
    }
    /** Checked right before every write when set (a voice command that was closed sends nothing more). */
    private volatile java.util.function.BooleanSupplier sendWhile;
    void sendOnlyWhile(java.util.function.BooleanSupplier valid){sendWhile=valid;}
    synchronized void send(byte[] data)throws IOException{if(closed)throw new IOException("Connection closed");
        java.util.function.BooleanSupplier gate=sendWhile;if(gate!=null&&!gate.getAsBoolean())throw new IOException("Stopped");varint(out,data.length);out.write(data);out.flush();}
    Message read()throws IOException{return read(integer(in));}
    private Message read(long n)throws IOException{return read(in,n);}
    private Message read(InputStream source,long n)throws IOException{
        if(n<0||n>65536)throw new IOException("Invalid frame size");
        byte[] b=new byte[(int)n];new DataInputStream(source).readFully(b);return decode(b);
    }
    private static byte[] polo(int field,byte[] body){return message(1,2,2,200,field,body);}
    private void expect(int field)throws IOException{Message m=read();if(m.number(2)!=200||!m.has(field))throw new IOException("TV rejected pairing step");}
    void beginPairing()throws Exception{
        send(polo(10,message(1,"atvremote",2,"INAIR Pod Toolkit")));expect(11);
        send(polo(20,message(1,message(1,3,2,6),3,1)));expect(20);
        send(polo(30,message(1,message(1,3,2,6),2,1)));expect(31);
    }
    byte[] finishPairing(String code)throws Exception{
        X509Certificate server=(X509Certificate)socket.getSession().getPeerCertificates()[0];
        byte[] secret=pairingSecret((RSAPublicKey)client.getPublicKey(),(RSAPublicKey)server.getPublicKey(),code);
        send(polo(40,message(1,secret)));expect(41);return publicPin(server);
    }
    void startVisibleRemote()throws Exception{
        requestedFeatures|=VOLUME_FEATURE;
        startRemote();
    }
    void startRemote()throws Exception{
        long deadline=android.os.SystemClock.elapsedRealtime()+10000;
        for(int n=0;n<32&&android.os.SystemClock.elapsedRealtime()<deadline;n++){
            Message m=read();handle(m);
            if(m.has(40)){if((features&2)==0)throw new IOException("TV does not expose remote keys");socket.setSoTimeout(16000);return;}
        }throw new IOException("TV remote did not become ready");
    }
    void handle(Message m)throws IOException{
        if(m.has(1)){features=(int)m.child(1).number(1)&requestedFeatures;
            send(message(1,message(1,features,2,message(3,1,4,"1",5,"atvremote",6,"1.0"))));}
        if(m.has(2))send(message(2,message(1,features)));
        if(m.has(8))send(message(9,message(1,m.child(8).number(1))));
        if(m.has(3))throw new IOException("TV remote reported an error");
        int level=volume;boolean silent=muted;LgRemotePanel.PowerState state=power;
        if(m.has(40))power=m.child(40).number(1)!=0?LgRemotePanel.PowerState.ON:LgRemotePanel.PowerState.STANDBY;
        if(m.has(50)){
            Message sound=m.child(50);
            // A TV that leaves volume to another device reports no scale.
            volume=sound.number(6)>0?(int)Math.max(0,Math.min(999,sound.number(7))):-1;
            muted=sound.number(8)!=0;
        }
        if(level!=volume || silent!=muted || state!=power)observer.run();
    }
    static int mediaKey(int action){return switch(action){case 1->85;case 2->88;case 3->87;case 4->89;case 5->90;case 6->86;default->0;};}
    void media(int action)throws IOException{int key=mediaKey(action);if(key==0)throw new IOException("Unsupported remote action");send(message(10,message(1,key,2,3)));}
    /** Play or pause exactly, for a voice command. */
    void playback(boolean play)throws IOException{
        send(message(10,message(1,play?android.view.KeyEvent.KEYCODE_MEDIA_PLAY:android.view.KeyEvent.KEYCODE_MEDIA_PAUSE,2,3)));
    }
    /** Reads frames until the TV has reported its sound state, for at most {@code ms}. False when it didn't. */
    boolean awaitSound(long ms)throws IOException{
        long end=android.os.SystemClock.elapsedRealtime()+ms;
        // The time left applies to every read, also inside a frame. A partly read frame ends the connection anyway.
        InputStream timed=new java.io.FilterInputStream(in){
            private void remaining()throws IOException{
                long left=end-android.os.SystemClock.elapsedRealtime();
                if(left<=0)throw new java.net.SocketTimeoutException();
                socket.setSoTimeout((int)left);
            }
            @Override public int read()throws IOException{remaining();return super.read();}
            @Override public int read(byte[] bytes,int offset,int count)throws IOException{
                remaining();return super.read(bytes,offset,count);
            }
        };
        while(volume<0){
            try{handle(read(timed,integer(timed)));}catch(java.net.SocketTimeoutException quiet){return false;}
        }
        return true;
    }
    void navigation(WebOsWire.NavKey key)throws IOException{
        int value=switch(key){
            case UP -> android.view.KeyEvent.KEYCODE_DPAD_UP; case LEFT -> android.view.KeyEvent.KEYCODE_DPAD_LEFT;
            case OK -> android.view.KeyEvent.KEYCODE_DPAD_CENTER; case RIGHT -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
            case DOWN -> android.view.KeyEvent.KEYCODE_DPAD_DOWN; case BACK -> android.view.KeyEvent.KEYCODE_BACK;
            case HOME -> android.view.KeyEvent.KEYCODE_HOME;
            case SETTINGS -> android.view.KeyEvent.KEYCODE_SETTINGS;
            case MENU -> android.view.KeyEvent.KEYCODE_MENU;
        };
        send(message(10,message(1,value,2,3)));
    }
    void holdSelect(boolean pressed)throws IOException{
        send(message(10,message(1,android.view.KeyEvent.KEYCODE_DPAD_CENTER,2,pressed?1:2)));
    }
    void readHeartbeat()throws IOException{handle(read());}
    void readVisibleRemote()throws IOException{
        // Quiet time between frames is valid. Closing the remote socket interrupts this wait.
        socket.setSoTimeout(0);
        int first=in.read();
        if(first<0)throw new EOFException();
        long end=android.os.SystemClock.elapsedRealtime()+5000;
        InputStream frame=new java.io.FilterInputStream(in){
            private void remaining()throws IOException{
                long ms=end-android.os.SystemClock.elapsedRealtime();
                if(ms<=0)throw new java.net.SocketTimeoutException();
                socket.setSoTimeout((int)ms);
            }
            @Override public int read()throws IOException{remaining();return super.read();}
            @Override public int read(byte[] bytes,int offset,int count)throws IOException{
                remaining();return super.read(bytes,offset,count);
            }
        };
        handle(read(frame,integer(frame,first)));
    }
    public void close(){
        if(closed)return;closed=true;
        Runnable close=()->{try{socket.close();}catch(Exception ignored){}};
        if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())CLOSER.execute(close);else close.run();
    }
}
