package app.inairos.toolkit;

import android.net.Network;
import com.google.crypto.tink.subtle.Ed25519Sign;
import com.google.crypto.tink.subtle.Ed25519Verify;
import com.google.crypto.tink.subtle.X25519;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * An Apple TV's remote connection. Pairing proves the code on the TV without sending it. Every later connection checks that
 * the Apple TV still has the key it paired with, then encrypts everything.
 */
final class CompanionWire implements java.io.Closeable {
    private static final int SETUP_START=3, SETUP_NEXT=4, VERIFY_START=5, VERIFY_NEXT=6, DATA=8, LARGEST=262144, LARGEST_SETUP=8192, REPLY_MS=5000;
    /** A request the Apple TV answers, and a message it doesn’t. */
    static final int REQUEST=2, MESSAGE=1;
    private static final int METHOD=0, IDENTIFIER=1, SALT=2, PUBLIC_KEY=3, PROOF=4, SEALED=5, STEP=6, ERROR=7, SIGNATURE=10, NAME=17;
    private static final int DENIED=2;
    private static final BigInteger PRIME=new BigInteger(
            "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA63B139B22514A08798E3404DDEF9519B3CD3A431B"
            +"302B0A6DF25F14374FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7EDEE386BFB5A899FA5AE9F24117C4B1FE6"
            +"49286651ECE45B3DC2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F83655D23DCA3AD961C62F356208552BB9ED529077096966D"
            +"670C354E4ABC9804F1746C08CA18217C32905E462E36CE3BE39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF695581718"
            +"3995497CEA956AE515D2261898FA051015728E5A8AAAC42DAD33170D04507A33A85521ABDF1CBA64ECFB850458DBEF0A8AEA71575D060C7D"
            +"B3970F85A6E1E4C7ABF5AE8CDB0933D71E8C94E04A25619DCEE3D2261AD2EE6BF12FFA06D98A0864D87602733EC86A64521F2B18177B200C"
            +"BBE117577A615D6C770988C0BAD946E208E24FA074E5AB3143DB5BFCE0FD108E4B82D120A93AD2CAFFFFFFFFFFFFFFFF",16);
    private static final BigInteger GENERATOR=BigInteger.valueOf(5);
    private static final String USER="Pair-Setup";
    private static final SecureRandom RANDOM=new SecureRandom();

    /** The Apple TV's identity, and this Pod's identity on it. */
    record Credentials(byte[] tvId,byte[] tvKey,String podId,byte[] podSeed){}
    static final class WrongCode extends IOException { }
    /** The Apple TV turned pairing down, for example after too many wrong codes. */
    static final class Refused extends IOException {
        Refused(){super("Apple TV is busy · Try again in a minute");}
    }
    /** This isn't the paired Apple TV, or it no longer knows this Pod. */
    static final class PairAgain extends IOException { }

    private final Socket socket=new Socket(Proxy.NO_PROXY);
    private final Map<Long,CompletableFuture<Map<?,?>>> waiting=new ConcurrentHashMap<>();
    private DataInputStream in;
    private SecretKeySpec outgoing,incoming;
    private long sent,received,requests=RANDOM.nextInt(65536);
    private byte[] salt,tvPublic;
    private volatile boolean closed;

    void connect(Network lan,InetAddress host,int port)throws IOException{
        lan.bindSocket(socket);
        socket.connect(new InetSocketAddress(host,port),3000);
        socket.setTcpNoDelay(true);socket.setKeepAlive(true);socket.setSoTimeout(REPLY_MS);
        in=new DataInputStream(new java.io.BufferedInputStream(socket.getInputStream()));
    }
    boolean open(){return !closed;}
    @Override public void close(){
        closed=true;
        try{socket.close();}catch(IOException ignored){ /* Already closed. */ }
        for(CompletableFuture<Map<?,?>> request:waiting.values())request.completeExceptionally(new IOException());
    }

    // ---- Frames ----

    private synchronized void send(int type,Object content)throws Exception{
        byte[] body=Opack.pack(content);
        int size=body.length+(outgoing==null?0:16);
        byte[] head={(byte)type,(byte)(size>>16),(byte)(size>>8),(byte)size};
        if(outgoing!=null)body=crypt(Cipher.ENCRYPT_MODE,outgoing,counter(sent++),body,head);
        byte[] frame=Arrays.copyOf(head,4+body.length);
        System.arraycopy(body,0,frame,4,body.length);
        socket.getOutputStream().write(frame);
    }
    private Map<?,?> receive(int wanted)throws Exception{
        for(;;){
            byte[] head=new byte[4];in.readFully(head);
            int size=(head[1]&0xff)<<16|(head[2]&0xff)<<8|head[3]&0xff;
            if(size>(incoming==null?LARGEST_SETUP:LARGEST))throw new IOException();
            byte[] body=new byte[size];in.readFully(body);
            if(incoming!=null && size>0)body=crypt(Cipher.DECRYPT_MODE,incoming,counter(received++),body,head);
            if(head[0]==wanted)return Opack.unpack(body);
        }
    }
    private static byte[] counter(long count){
        return ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putLong(count).array();
    }
    private static byte[] named(String nonce){
        return ("\0\0\0\0"+nonce).getBytes(StandardCharsets.US_ASCII);
    }
    private static byte[] crypt(int mode,SecretKeySpec key,byte[] nonce,byte[] data,byte[] header)throws GeneralSecurityException{
        Cipher cipher=Cipher.getInstance("ChaCha20/Poly1305/NoPadding");
        cipher.init(mode,key,new IvParameterSpec(nonce));
        if(header!=null)cipher.updateAAD(header);
        return cipher.doFinal(data);
    }
    private static SecretKeySpec derive(byte[] secret,String salt,String info)throws GeneralSecurityException{
        return new SecretKeySpec(hkdf(secret,salt,info),"ChaCha20");
    }
    private static byte[] hkdf(byte[] secret,String salt,String info)throws GeneralSecurityException{
        Mac mac=Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(salt.isEmpty()?new byte[64]:ascii(salt),"HmacSHA512"));
        byte[] key=mac.doFinal(secret);
        mac.init(new SecretKeySpec(key,"HmacSHA512"));
        mac.update(ascii(info));mac.update((byte)1);
        return Arrays.copyOf(mac.doFinal(),32);
    }
    private static byte[] ascii(String text){return text.getBytes(StandardCharsets.US_ASCII);}
    private static byte[] join(byte[]... parts){
        ByteArrayOutputStream all=new ByteArrayOutputStream();
        for(byte[] part:parts)all.write(part,0,part.length);
        return all.toByteArray();
    }

    // ---- Pairing messages ----

    private static byte[] fields(Object... pairs){
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int i=0;i<pairs.length;i+=2){
            byte[] value=(byte[])pairs[i+1];
            for(int at=0;at<value.length || at==0;at+=255){
                int size=Math.min(255,value.length-at);
                out.write((int)pairs[i]);out.write(size);out.write(value,at,size);
            }
        }
        return out.toByteArray();
    }
    private static Map<Integer,byte[]> read(byte[] data)throws IOException{
        Map<Integer,byte[]> fields=new HashMap<>();
        for(int at=0;at+2<=data.length;){
            int type=data[at]&0xff,size=data[at+1]&0xff;
            if(at+2+size>data.length)throw new IOException();
            byte[] part=Arrays.copyOfRange(data,at+2,at+2+size);
            fields.merge(type,part,CompanionWire::join);
            at+=2+size;
        }
        return fields;
    }
    private static byte[] need(Map<Integer,byte[]> fields,int type)throws IOException{
        byte[] value=fields.get(type);
        if(value==null)throw new IOException("Unexpected reply");
        return value;
    }
    private Map<Integer,byte[]> exchange(int type,int answer,byte[] fields,String option,int value)throws Exception{
        send(type,option==null?Opack.map("_pd",fields):Opack.map("_pd",fields,option,value));
        if(!(receive(answer).get("_pd") instanceof byte[] reply))throw new IOException("Unexpected reply");
        return read(reply);
    }
    private static int error(Map<Integer,byte[]> fields){
        byte[] error=fields.get(ERROR);
        return error==null?0:error.length==0?1:error[0];
    }

    /** Makes the Apple TV show its code. */
    void requestCode()throws Exception{
        Map<Integer,byte[]> reply=exchange(SETUP_START,SETUP_NEXT,fields(METHOD,new byte[]{0},STEP,new byte[]{1}),"_pwTy",1);
        if(error(reply)!=0)throw new Refused();
        salt=need(reply,SALT);tvPublic=need(reply,PUBLIC_KEY);
    }
    Credentials pair(String code,String name)throws Exception{
        Secret secret=new Secret(code,salt,tvPublic);
        Map<Integer,byte[]> reply=exchange(SETUP_NEXT,SETUP_NEXT,fields(STEP,new byte[]{3},PUBLIC_KEY,secret.podPublic,PROOF,secret.proof),"_pwTy",1);
        if(error(reply)==DENIED)throw new WrongCode();
        if(error(reply)!=0)throw new Refused();
        if(!MessageDigest.isEqual(secret.expected,need(reply,PROOF)))throw new WrongCode();
        byte[] seed=new byte[32];RANDOM.nextBytes(seed);
        Ed25519Sign.KeyPair pod=Ed25519Sign.KeyPair.newKeyPairFromSeed(seed);
        String podId=java.util.UUID.randomUUID().toString();
        byte[] mine=join(hkdf(secret.key,"Pair-Setup-Controller-Sign-Salt","Pair-Setup-Controller-Sign-Info"),ascii(podId),pod.getPublicKey());
        SecretKeySpec seal=derive(secret.key,"Pair-Setup-Encrypt-Salt","Pair-Setup-Encrypt-Info");
        byte[] identity=fields(IDENTIFIER,ascii(podId),PUBLIC_KEY,pod.getPublicKey(),SIGNATURE,new Ed25519Sign(seed).sign(mine),
                NAME,Opack.pack(Opack.map("name",name)));
        reply=exchange(SETUP_NEXT,SETUP_NEXT,fields(STEP,new byte[]{5},SEALED,
                crypt(Cipher.ENCRYPT_MODE,seal,named("PS-Msg05"),identity,null)),"_pwTy",1);
        if(error(reply)!=0)throw new Refused();
        Map<Integer,byte[]> tv=read(crypt(Cipher.DECRYPT_MODE,seal,named("PS-Msg06"),need(reply,SEALED),null));
        byte[] tvId=need(tv,IDENTIFIER),tvKey=need(tv,PUBLIC_KEY);
        new Ed25519Verify(tvKey).verify(need(tv,SIGNATURE),
                join(hkdf(secret.key,"Pair-Setup-Accessory-Sign-Salt","Pair-Setup-Accessory-Sign-Info"),tvId,tvKey));
        return new Credentials(tvId,tvKey,podId,seed);
    }
    /** SRP-6a: both sides prove that they know the code, and agree on a key, without sending either. */
    private static final class Secret {
        final byte[] podPublic,proof,expected,key;
        Secret(String code,byte[] salt,byte[] tvPublic)throws Exception{
            BigInteger tv=new BigInteger(1,tvPublic);
            if(tv.mod(PRIME).signum()==0 || tvPublic.length>384)throw new IOException();
            BigInteger multiplier=number(hash(bytes(PRIME),padded(GENERATOR)));
            BigInteger password=number(hash(salt,hash(ascii(USER+":"+code))));
            for(int tries=0;tries<20;tries++){
                BigInteger pod=new BigInteger(512,RANDOM),shown=GENERATOR.modPow(pod,PRIME);
                BigInteger mix=number(hash(padded(shown),padded(tv)));
                BigInteger shared=tv.subtract(multiplier.multiply(GENERATOR.modPow(password,PRIME))).modPow(pod.add(mix.multiply(password)),PRIME);
                // Implementations differ in how they hash a number that starts with a zero byte.
                if(bytes(shown).length<384 || bytes(shared).length<384)continue;
                podPublic=bytes(shown);key=hash(bytes(shared));
                byte[] group=hash(bytes(PRIME)),generator=hash(bytes(GENERATOR));
                for(int i=0;i<group.length;i++)group[i]^=generator[i];
                proof=hash(group,hash(ascii(USER)),salt,podPublic,tvPublic,key);
                expected=hash(podPublic,proof,key);
                return;
            }
            throw new IOException();
        }
        private static BigInteger number(byte[] data){return new BigInteger(1,data);}
        private static byte[] hash(byte[]... parts)throws GeneralSecurityException{
            MessageDigest digest=MessageDigest.getInstance("SHA-512");
            for(byte[] part:parts)digest.update(part);
            return digest.digest();
        }
        private static byte[] bytes(BigInteger value){
            byte[] data=value.toByteArray();
            return data[0]==0?Arrays.copyOfRange(data,1,data.length):data;
        }
        private static byte[] padded(BigInteger value){
            byte[] data=bytes(value),full=new byte[384];
            System.arraycopy(data,0,full,384-data.length,data.length);
            return full;
        }
    }

    // ---- The paired connection ----

    /** Checks that this is the paired Apple TV, proves this Pod, and encrypts what follows. */
    void unlock(Credentials saved)throws Exception{
        byte[] secret=X25519.generatePrivateKey(),mine=X25519.publicFromPrivate(secret);
        Map<Integer,byte[]> reply=exchange(VERIFY_START,VERIFY_NEXT,fields(STEP,new byte[]{1},PUBLIC_KEY,mine),"_auTy",4);
        if(error(reply)!=0)throw error(reply)==DENIED?new PairAgain():new Refused();
        byte[] theirs=need(reply,PUBLIC_KEY),shared=X25519.computeSharedSecret(secret,theirs);
        SecretKeySpec seal=derive(shared,"Pair-Verify-Encrypt-Salt","Pair-Verify-Encrypt-Info");
        try{
            Map<Integer,byte[]> tv=read(crypt(Cipher.DECRYPT_MODE,seal,named("PV-Msg02"),need(reply,SEALED),null));
            if(!Arrays.equals(saved.tvId(),need(tv,IDENTIFIER)))throw new PairAgain();
            new Ed25519Verify(saved.tvKey()).verify(need(tv,SIGNATURE),join(theirs,saved.tvId(),mine));
        }catch(GeneralSecurityException other){throw new PairAgain();}
        byte[] signature=new Ed25519Sign(saved.podSeed()).sign(join(mine,ascii(saved.podId()),theirs));
        reply=exchange(VERIFY_NEXT,VERIFY_NEXT,fields(STEP,new byte[]{3},SEALED,crypt(Cipher.ENCRYPT_MODE,seal,named("PV-Msg03"),
                fields(IDENTIFIER,ascii(saved.podId()),SIGNATURE,signature),null)),null,0);
        if(error(reply)!=0)throw error(reply)==DENIED?new PairAgain():new Refused();
        outgoing=derive(shared,"","ClientEncrypt-main");incoming=derive(shared,"","ServerEncrypt-main");
    }
    /** Reads replies and events until the connection ends. */
    void listen(BiConsumer<String,Map<?,?>> event,Runnable ended)throws IOException{
        socket.setSoTimeout(0);
        Thread reader=new Thread(()->{
            try{
                for(;;){
                    Map<?,?> message=receive(DATA);
                    if(message.get("_x") instanceof Long id && Long.valueOf(3).equals(message.get("_t"))){
                        CompletableFuture<Map<?,?>> request=waiting.remove(id);
                        if(request!=null)request.complete(message);
                    }else if(message.get("_i") instanceof String name && message.get("_c") instanceof Map<?,?> content)event.accept(name,content);
                }
            }catch(Exception lost){ /* Reported below. */ }
            boolean byTv=!closed;
            close();
            if(byTv)ended.run();
        },"Apple TV remote");
        reader.setDaemon(true);reader.start();
    }
    /** Sends without waiting for an answer. */
    synchronized void tell(int kind,String name,Map<String,Object> content)throws Exception{
        if(closed)throw new IOException();
        send(DATA,Opack.map("_i",name,"_t",kind,"_c",content,"_x",++requests));
    }
    synchronized CompletableFuture<Map<?,?>> ask(String name,Map<String,Object> content)throws Exception{
        CompletableFuture<Map<?,?>> answer=new CompletableFuture<>();
        long id=requests+1;
        waiting.put(id,answer);
        answer.whenComplete((reply,lost)->waiting.remove(id));
        try{tell(REQUEST,name,content);}catch(Exception failed){answer.cancel(false);throw failed;}
        return answer;
    }
    Map<?,?> request(String name,Map<String,Object> content)throws Exception{return request(name,content,REPLY_MS);}
    Map<?,?> request(String name,Map<String,Object> content,int wait)throws Exception{
        CompletableFuture<Map<?,?>> request=ask(name,content);
        Map<?,?> answer;
        try{answer=request.get(wait,TimeUnit.MILLISECONDS);}
        catch(java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException lost){request.cancel(false);throw new IOException(lost);}
        if(answer.containsKey("_em"))throw new UnsupportedOperationException();
        return answer.get("_c") instanceof Map<?,?> reply?reply:Map.of();
    }
}
